package io.github.hddq.restoid.updater

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

@Serializable
internal data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String,
    val name: String? = null,
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<GitHubAssetDto> = emptyList()
)

@Serializable
internal data class GitHubAssetDto(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long = 0L
)

internal object GitHubReleaseClient {
    private const val LATEST_RELEASE_URL = "https://api.github.com/repos/$GITHUB_REPO_PATH/releases/latest"
    private const val RELEASES_LIST_URL = "https://api.github.com/repos/$GITHUB_REPO_PATH/releases?per_page=10"
    private const val USER_AGENT = "Restoid-Android-Updater"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 30_000

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchLatestUpdate(
        currentVersionName: String,
        includePrereleases: Boolean,
        supportedAbis: List<String>
    ): UpdateInfo? = withContext(Dispatchers.IO) {
        val releases = if (includePrereleases) {
            val body = httpGetString(RELEASES_LIST_URL)
            json.decodeFromString<List<GitHubReleaseDto>>(body)
        } else {
            val body = httpGetString(LATEST_RELEASE_URL)
            listOf(json.decodeFromString<GitHubReleaseDto>(body))
        }
        ReleaseSelector.selectBestUpdate(
            releases = releases,
            currentVersionName = currentVersionName,
            includePrereleases = includePrereleases,
            supportedAbis = supportedAbis
        )
    }

    internal fun selectBestUpdate(
        releases: List<GitHubReleaseDto>,
        currentVersionName: String,
        includePrereleases: Boolean,
        supportedAbis: List<String>
    ): UpdateInfo? = ReleaseSelector.selectBestUpdate(
        releases = releases,
        currentVersionName = currentVersionName,
        includePrereleases = includePrereleases,
        supportedAbis = supportedAbis
    )

    internal fun selectStandaloneApkAsset(
        assets: List<GitHubAssetDto>,
        supportedAbis: List<String>
    ): GitHubAssetDto? = ReleaseSelector.selectStandaloneApkAsset(assets, supportedAbis)

    internal fun extractHighlights(releaseBody: String): List<String> =
        ReleaseSelector.extractHighlights(releaseBody)

    internal fun extractFullChangelog(releaseBody: String): String =
        ReleaseSelector.extractFullChangelog(releaseBody)

    internal fun parseSha256Sums(content: String): Map<String, String> =
        ReleaseSelector.parseSha256Sums(content)

    suspend fun downloadFile(
        url: String,
        destination: File,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val connection = openConnection(url, readTimeoutMs = DOWNLOAD_READ_TIMEOUT_MS, acceptJson = false)
        var tempFile: File? = null
        try {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw IOException("HTTP $responseCode")
            }
            val totalBytes = connection.contentLengthLong.coerceAtLeast(0L)
            destination.parentFile?.mkdirs()
            val partFile = File(destination.parentFile, "${destination.name}.part")
            tempFile = partFile
            if (partFile.exists()) partFile.delete()

            connection.inputStream.use { input ->
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var lastReportTime = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastReportTime >= 100L || (totalBytes > 0L && downloaded >= totalBytes)) {
                            onProgress(downloaded, totalBytes)
                            lastReportTime = now
                        }
                    }
                    onProgress(downloaded, totalBytes)
                }
            }

            if (destination.exists()) destination.delete()
            if (!partFile.renameTo(destination)) {
                partFile.copyTo(destination, overwrite = true)
                partFile.delete()
            }
        } finally {
            if (tempFile?.exists() == true) {
                tempFile.delete()
            }
            connection.disconnect()
        }
    }

    suspend fun verifySha256(apkFile: File, apkName: String, sha256Url: String): Boolean =
        withContext(Dispatchers.IO) {
            val sumsText = httpGetString(sha256Url, acceptJson = false)
            val expectedHash = ReleaseSelector.parseSha256Sums(sumsText)[apkName] ?: return@withContext false
            val actualHash = computeSha256(apkFile)
            actualHash.equals(expectedHash, ignoreCase = true)
        }

    internal fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun httpGetString(url: String, acceptJson: Boolean = true): String {
        val connection = openConnection(url, readTimeoutMs = READ_TIMEOUT_MS, acceptJson = acceptJson)
        try {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw IOException("HTTP $responseCode")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(
        url: String,
        readTimeoutMs: Int,
        acceptJson: Boolean
    ): HttpURLConnection {
        var currentUrl = url
        var redirects = 0
        while (redirects < 5) {
            val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                if (acceptJson) {
                    setRequestProperty("Accept", "application/vnd.github+json")
                }
            }
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("HTTP $code without Location header")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
            } else {
                return connection
            }
        }
        throw IOException("Too many redirects")
    }
}
