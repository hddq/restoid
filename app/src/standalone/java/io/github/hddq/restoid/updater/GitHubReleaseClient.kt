package io.github.hddq.restoid.updater

import io.github.hddq.restoid.ui.components.parseChangelogItems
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

internal data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val prerelease: List<String> = emptyList()
) : Comparable<SemanticVersion> {

    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        val thisIsStable = prerelease.isEmpty()
        val otherIsStable = other.prerelease.isEmpty()
        if (thisIsStable && otherIsStable) return 0
        if (thisIsStable) return 1
        if (otherIsStable) return -1

        val count = maxOf(prerelease.size, other.prerelease.size)
        for (i in 0 until count) {
            val a = prerelease.getOrNull(i) ?: return -1
            val b = other.prerelease.getOrNull(i) ?: return 1
            if (a == b) continue
            val aInt = a.toIntOrNull()
            val bInt = b.toIntOrNull()
            return when {
                aInt != null && bInt != null -> aInt.compareTo(bInt)
                aInt != null -> -1
                bInt != null -> 1
                else -> a.compareTo(b)
            }
        }
        return 0
    }

    companion object {
        private val VERSION_REGEX = Regex("""^[vV]?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?$""")

        fun parse(raw: String): SemanticVersion? {
            val cleaned = raw.trim()
                .removeSuffix("-debug")
                .removeSuffix("-benchmark")
            val match = VERSION_REGEX.matchEntire(cleaned) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            val prereleasePart = match.groupValues[4]
                .takeIf { it.isNotBlank() }
                ?.split('.')
                ?.filter { it.isNotBlank() }
                ?: emptyList()
            return SemanticVersion(major, minor, patch, prereleasePart)
        }
    }
}

internal object GitHubReleaseClient {
    private const val REPO_PATH = "hddq/restoid"
    private const val LATEST_RELEASE_URL = "https://api.github.com/repos/$REPO_PATH/releases/latest"
    private const val RELEASES_LIST_URL = "https://api.github.com/repos/$REPO_PATH/releases?per_page=10"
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
        selectBestUpdate(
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
    ): UpdateInfo? {
        val currentVersion = SemanticVersion.parse(currentVersionName) ?: return null

        val bestCandidate = releases
            .asSequence()
            .filter { !it.draft }
            .filter { includePrereleases || !it.prerelease }
            .mapNotNull { release ->
                val version = SemanticVersion.parse(release.tagName) ?: return@mapNotNull null
                if (version <= currentVersion) return@mapNotNull null
                val apkAsset = selectStandaloneApkAsset(release.assets, supportedAbis) ?: return@mapNotNull null
                Triple(version, release, apkAsset)
            }
            .maxByOrNull { it.first }
            ?: return null

        val (_, release, apkAsset) = bestCandidate
        val sha256Asset = release.assets.firstOrNull { it.name.equals("SHA256SUMS.txt", ignoreCase = true) }
        return UpdateInfo(
            tagName = release.tagName,
            versionName = release.tagName.removePrefix("v").removePrefix("V"),
            isPrerelease = release.prerelease,
            highlights = extractHighlights(release.body.orEmpty()),
            fullChangelog = extractFullChangelog(release.body.orEmpty()),
            apkName = apkAsset.name,
            apkUrl = apkAsset.browserDownloadUrl,
            apkSizeBytes = apkAsset.size,
            sha256Url = sha256Asset?.browserDownloadUrl,
            releaseUrl = release.htmlUrl.ifBlank { "https://github.com/$REPO_PATH/releases/tag/${release.tagName}" }
        )
    }

    internal fun selectStandaloneApkAsset(
        assets: List<GitHubAssetDto>,
        supportedAbis: List<String>
    ): GitHubAssetDto? {
        val standaloneApks = assets.filter { asset ->
            val lower = asset.name.lowercase()
            lower.startsWith("app-standalone-") &&
                lower.endsWith(".apk") &&
                !lower.contains("unsigned")
        }
        if (standaloneApks.isEmpty()) return null

        for (abi in supportedAbis) {
            val token = "-${abi.lowercase()}-"
            standaloneApks.firstOrNull { it.name.lowercase().contains(token) }?.let { return it }
        }
        return standaloneApks.firstOrNull { it.name.lowercase().contains("-universal-") }
    }

    internal fun extractHighlights(releaseBody: String): List<String> {
        if (releaseBody.isBlank()) return emptyList()
        val lines = releaseBody.replace("\r\n", "\n").replace("\r", "\n").lines()
        val highlightsHeaderIndex = lines.indexOfFirst {
            it.trim().equals("## Highlights", ignoreCase = true)
        }

        val sectionLines = if (highlightsHeaderIndex >= 0) {
            lines.drop(highlightsHeaderIndex + 1).takeWhile { line ->
                val trimmed = line.trim()
                !trimmed.startsWith("## ") &&
                    !trimmed.startsWith("### ") &&
                    !trimmed.startsWith("<details", ignoreCase = true) &&
                    trimmed != "---"
            }
        } else {
            lines.takeWhile { line ->
                val trimmed = line.trim()
                !trimmed.equals("## Full Changelog", ignoreCase = true) &&
                    !trimmed.startsWith("<details", ignoreCase = true) &&
                    !trimmed.startsWith("### Which APK", ignoreCase = true) &&
                    trimmed != "---"
            }
        }
        return parseChangelogItems(sectionLines.joinToString("\n"))
    }

    internal fun extractFullChangelog(releaseBody: String): String {
        if (releaseBody.isBlank()) return ""
        val lines = releaseBody.replace("\r\n", "\n").replace("\r", "\n").lines()
        val fullChangelogHeaderIndex = lines.indexOfFirst {
            it.trim().equals("## Full Changelog", ignoreCase = true)
        }
        if (fullChangelogHeaderIndex < 0) return ""

        return lines.drop(fullChangelogHeaderIndex + 1)
            .takeWhile { line ->
                val trimmed = line.trim()
                !trimmed.startsWith("## ") &&
                    !trimmed.startsWith("<details", ignoreCase = true) &&
                    !trimmed.startsWith("### Which APK", ignoreCase = true)
            }
            .dropLastWhile { line ->
                val trimmed = line.trim()
                trimmed.isEmpty() || trimmed == "---"
            }
            .joinToString("\n")
            .trim()
    }

    internal fun parseSha256Sums(content: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val parts = line.split(Regex("""\s+"""), limit = 2)
            if (parts.size == 2) {
                val hash = parts[0].lowercase()
                val fileName = parts[1].removePrefix("*").trim()
                if (hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' } && fileName.isNotEmpty()) {
                    result[fileName] = hash
                }
            }
        }
        return result
    }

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
            val expectedHash = parseSha256Sums(sumsText)[apkName] ?: return@withContext false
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
