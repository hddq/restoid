package io.github.hddq.restoid.updater

import io.github.hddq.restoid.ui.components.parseChangelogItems

internal const val GITHUB_REPO_PATH = "hddq/restoid"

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

internal object ReleaseSelector {
    fun selectBestUpdate(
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
            releaseUrl = release.htmlUrl.ifBlank { "https://github.com/$GITHUB_REPO_PATH/releases/tag/${release.tagName}" }
        )
    }

    fun selectStandaloneApkAsset(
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

    fun extractHighlights(releaseBody: String): List<String> {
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

    fun extractFullChangelog(releaseBody: String): String {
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

    fun parseSha256Sums(content: String): Map<String, String> {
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
}
