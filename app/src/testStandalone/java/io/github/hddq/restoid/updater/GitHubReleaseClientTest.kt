package io.github.hddq.restoid.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleaseClientTest {

    @Test
    fun semanticVersion_comparesStableAndPrereleaseCorrectly() {
        val v090 = SemanticVersion.parse("v0.9.0")!!
        val v0100Beta1 = SemanticVersion.parse("v0.10.0-beta.1")!!
        val v0100Beta2 = SemanticVersion.parse("v0.10.0-beta.2")!!
        val v0100Beta10 = SemanticVersion.parse("v0.10.0-beta.10")!!
        val v0100Rc1 = SemanticVersion.parse("v0.10.0-rc.1")!!
        val v0100 = SemanticVersion.parse("0.10.0")!!
        val v0100Debug = SemanticVersion.parse("0.10.0-debug")!!

        assertTrue(v090 < v0100Beta1)
        assertTrue(v0100Beta1 < v0100Beta2)
        assertTrue(v0100Beta2 < v0100Beta10)
        assertTrue(v0100Beta10 < v0100Rc1)
        assertTrue(v0100Rc1 < v0100)
        assertEquals(0, v0100.compareTo(v0100Debug))
    }

    @Test
    fun selectStandaloneApkAsset_prefersMatchingAbiAndIgnoresStandardFlavor() {
        val assets = listOf(
            GitHubAssetDto("app-standard-arm64-v8a-release.apk", "https://example/std-arm64.apk", 10),
            GitHubAssetDto("app-standalone-x86_64-release.apk", "https://example/sta-x86_64.apk", 11),
            GitHubAssetDto("app-standalone-arm64-v8a-release.apk", "https://example/sta-arm64.apk", 12),
            GitHubAssetDto("app-standalone-universal-release.apk", "https://example/sta-univ.apk", 20),
            GitHubAssetDto("SHA256SUMS.txt", "https://example/SHA256SUMS.txt", 1)
        )

        val arm64 = GitHubReleaseClient.selectStandaloneApkAsset(assets, listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals("app-standalone-arm64-v8a-release.apk", arm64?.name)

        val fallback = GitHubReleaseClient.selectStandaloneApkAsset(assets, listOf("armeabi-v7a"))
        assertEquals("app-standalone-universal-release.apk", fallback?.name)
    }

    @Test
    fun selectStandaloneApkAsset_returnsNullWhenOnlyIncompatibleAbisExist() {
        val assets = listOf(
            GitHubAssetDto("app-standard-arm64-v8a-release.apk", "https://example/std-arm64.apk", 10),
            GitHubAssetDto("app-standalone-x86_64-release.apk", "https://example/sta-x86_64.apk", 11)
        )

        val selected = GitHubReleaseClient.selectStandaloneApkAsset(assets, listOf("arm64-v8a"))
        assertNull(selected)
    }

    @Test
    fun selectBestUpdate_respectsPrereleaseToggle() {
        val assets = listOf(
            GitHubAssetDto("app-standalone-arm64-v8a-release.apk", "https://example/apk", 100),
            GitHubAssetDto("SHA256SUMS.txt", "https://example/sums", 10)
        )
        val releases = listOf(
            GitHubReleaseDto(tagName = "v0.11.0-beta.1", prerelease = true, body = "## Highlights\n- Beta feature", assets = assets),
            GitHubReleaseDto(tagName = "v0.10.1", prerelease = false, body = "## Highlights\n- Bug fix", assets = assets),
            GitHubReleaseDto(tagName = "v0.10.0", prerelease = false, body = "## Highlights\n- Current", assets = assets)
        )

        val stableOnly = GitHubReleaseClient.selectBestUpdate(
            releases = releases,
            currentVersionName = "0.10.0",
            includePrereleases = false,
            supportedAbis = listOf("arm64-v8a")
        )
        assertNotNull(stableOnly)
        assertEquals("v0.10.1", stableOnly?.tagName)
        assertEquals(listOf("Bug fix"), stableOnly?.highlights)

        val withPre = GitHubReleaseClient.selectBestUpdate(
            releases = releases,
            currentVersionName = "0.10.0",
            includePrereleases = true,
            supportedAbis = listOf("arm64-v8a")
        )
        assertNotNull(withPre)
        assertEquals("v0.11.0-beta.1", withPre?.tagName)
        assertTrue(withPre?.isPrerelease == true)

        val upToDate = GitHubReleaseClient.selectBestUpdate(
            releases = releases,
            currentVersionName = "0.11.0",
            includePrereleases = true,
            supportedAbis = listOf("arm64-v8a")
        )
        assertNull(upToDate)
    }

    @Test
    fun extractHighlights_stripsDetailsAndFlavorFooter() {
        val body = """
            ## Highlights

            - Added built-in updater for standalone builds
            - Improved backup reliability

            <details>
            <summary>What's Changed</summary>

            * feat: something by @user

            </details>

            ---

            ### Which APK should I download?

            - standalone: ...
        """.trimIndent()

        val items = GitHubReleaseClient.extractHighlights(body)
        assertEquals(
            listOf(
                "Added built-in updater for standalone builds",
                "Improved backup reliability"
            ),
            items
        )
    }

    @Test
    fun extractFullChangelog_extractsSectionAndStopsBeforeDetailsAndFooter() {
        val body = """
            ## Highlights

            - Short highlight

            ## Full Changelog

            ### New Features & Improvements

            - **Per-repository shell** – Run `restic` directly.

            ### Bug Fixes

            - **Fixed restore** – Works across UIDs.

            <details>
            <summary>What's Changed</summary>

            * feat: something by @user

            </details>

            ---

            ### Which APK should I download?

            - standalone: ...
        """.trimIndent()

        val full = GitHubReleaseClient.extractFullChangelog(body)
        assertEquals(
            """
            ### New Features & Improvements

            - **Per-repository shell** – Run `restic` directly.

            ### Bug Fixes

            - **Fixed restore** – Works across UIDs.
            """.trimIndent(),
            full
        )
    }

    @Test
    fun extractFullChangelog_returnsEmptyWhenSectionMissing() {
        val body = """
            ## Highlights

            - Only highlights here
        """.trimIndent()

        assertEquals("", GitHubReleaseClient.extractFullChangelog(body))
    }

    @Test
    fun extractHighlights_doesNotDuplicateFullChangelogWhenHighlightsMissing() {
        val body = """
            ## Full Changelog

            - First change

            <details>
            <summary>What's Changed</summary>
            </details>
        """.trimIndent()

        assertEquals(emptyList<String>(), GitHubReleaseClient.extractHighlights(body))
        assertEquals("- First change", GitHubReleaseClient.extractFullChangelog(body))
    }

    @Test
    fun extractFullChangelog_preservesInternalHorizontalRuleAndStripsFooterRule() {
        val body = """
            ## Full Changelog

            ### Features

            - First change

            ---

            ### Bug Fixes

            - Second change

            ---

            ### Which APK should I download?

            - standalone: ...
        """.trimIndent()

        assertEquals(
            """
            ### Features

            - First change

            ---

            ### Bug Fixes

            - Second change
            """.trimIndent(),
            GitHubReleaseClient.extractFullChangelog(body)
        )
    }

    @Test
    fun parseSha256Sums_parsesStandardFormat() {
        val hash1 = "a".repeat(64)
        val hash2 = "b".repeat(64)
        val content = """
            $hash1  app-standalone-arm64-v8a-release.apk
            $hash2 *app-standard-arm64-v8a-release.apk
            invalid line
        """.trimIndent()

        val parsed = GitHubReleaseClient.parseSha256Sums(content)
        assertEquals(hash1, parsed["app-standalone-arm64-v8a-release.apk"])
        assertEquals(hash2, parsed["app-standard-arm64-v8a-release.apk"])
        assertEquals(2, parsed.size)
    }
}
