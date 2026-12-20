package io.github.hddq.restoid.ui.shared

import io.github.hddq.restoid.model.AppMetadata
import io.github.hddq.restoid.model.SpecialAccessMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotBackedUpItemsTest {

    private fun createResolver(paths: List<String>) = SnapshotBackedUpItemsResolver(
        paths = paths,
        apkLabel = "APK",
        dataLabel = "Data",
        deviceProtectedDataLabel = "Device Protected Data",
        externalDataLabel = "External Data",
        obbLabel = "OBB",
        mediaLabel = "Media",
        permissionsLabel = "Permissions",
        specialAccessLabel = "Special Access",
        accessibilityLabel = "Accessibility",
        networkPolicyLabel = "Network Policy",
        ssaidLabel = "SSAID",
        softwareKeysLabel = "Software keys",
        unknownLabel = "Unknown"
    )

    private fun emptyAppMeta(
        permissions: List<String> = emptyList(),
        specialAccess: SpecialAccessMetadata? = null,
        accessibility: List<String> = emptyList(),
        networkPolicies: List<String> = emptyList(),
        ssaid: String? = null
    ) = AppMetadata(
        size = 0L,
        types = emptyList(),
        versionCode = 1L,
        versionName = "1.0",
        grantedRuntimePermissions = permissions,
        specialAccess = specialAccess,
        enabledAccessibilityServices = accessibility,
        networkPolicies = networkPolicies,
        ssaid = ssaid
    )

    @Test
    fun indexSnapshotPathsByPackage_classifiesAllSupportedPathFormats() {
        val paths = listOf(
            "/data/app/~~a-b_c==/com.example.modern-x-y==/base.apk",
            "/data/app/~~hash-with-dash==/com.example.modern-xyz==",
            "/data/app/com.example.legacy-1",
            "/data/data/com.example.legacy",
            "/data/user/0/com.example.modern",
            "/data/user_de/0/com.example.modern",
            "/storage/emulated/0/Android/data/com.example.modern",
            "/storage/emulated/10/Android/obb/com.example.modern",
            "/storage/emulated/0/Android/media/com.example.modern"
        )

        val indexed = indexSnapshotPathsByPackage(paths)

        assertEquals(
            listOf(
                SnapshotPathItemType.APK,
                SnapshotPathItemType.DATA,
                SnapshotPathItemType.DEVICE_PROTECTED_DATA,
                SnapshotPathItemType.EXTERNAL_DATA,
                SnapshotPathItemType.OBB,
                SnapshotPathItemType.MEDIA
            ),
            indexed["com.example.modern"]?.toList()
        )
        assertEquals(
            listOf(SnapshotPathItemType.APK, SnapshotPathItemType.DATA),
            indexed["com.example.legacy"]?.toList()
        )
    }

    @Test
    fun indexSnapshotPathsByPackage_ignoresInvalidOrNestedPaths() {
        val paths = listOf(
            "/data/user/0/com.example.app/files",
            "/data/user/abc/com.example.app",
            "/data/user_de/0/com.example.app/sub",
            "/storage/emulated/abc/Android/data/com.example.app",
            "/storage/emulated/0/Android/data/com.example.app/cache",
            "/data/app/com.example.nodash",
            "/data/app/~~onlyouter==",
            "/data/data/",
            "/storage/emulated/0/DCIM/Camera",
            "/data/user/0/io.github.hddq.restoid/cache/restoid.json"
        )

        val indexed = indexSnapshotPathsByPackage(paths)

        assertTrue(indexed.isEmpty())
    }

    @Test
    fun resolve_combinesPathItemsAndMetadataFlagsWithoutDuplicates() {
        val resolver = createResolver(
            listOf(
                "/data/user/0/com.example.app",
                "/data/data/com.example.app",
                "/data/app/~~rnd==/com.example.app-hash=="
            )
        )
        val meta = emptyAppMeta(
            permissions = listOf("android.permission.CAMERA"),
            specialAccess = SpecialAccessMetadata(ignoringBatteryOptimizations = true),
            accessibility = listOf("com.example.app/.Service"),
            networkPolicies = listOf("POLICY_REJECT_ALL"),
            ssaid = "0123456789abcdef"
        )

        val items = resolver.resolve("com.example.app", meta)

        assertEquals(
            listOf("Data", "APK", "Permissions", "Special Access", "Accessibility", "Network Policy", "SSAID"),
            items
        )
    }

    @Test
    fun resolve_recognizesCapturedZeroNetworkPolicyFromRecordedType() {
        val resolver = createResolver(emptyList())
        val capturedZero = AppMetadata(
            size = 0L,
            types = listOf("network_policy"),
            versionCode = 1L,
            versionName = "1.0"
        )
        val uncaptured = emptyAppMeta()

        assertEquals(listOf("Network Policy"), resolver.resolve("com.example.app", capturedZero))
        assertEquals(listOf("Unknown"), resolver.resolve("com.example.app", uncaptured))
    }

    @Test
    fun resolve_fallsBackToUnknownWhenNothingMatches() {
        val resolver = createResolver(listOf("/storage/emulated/0/Documents"))

        val items = resolver.resolve("com.example.missing", emptyAppMeta())

        assertEquals(listOf("Unknown"), items)
    }

    @Test
    fun resolve_handlesLargeSnapshotCorrectly() {
        val appCount = 300
        val paths = buildList {
            for (i in 0 until appCount) {
                val pkg = "com.example.app$i"
                add("/data/app/~~dir-$i==/$pkg-hash$i==")
                add("/data/user/0/$pkg")
                add("/data/user_de/0/$pkg")
                add("/storage/emulated/0/Android/data/$pkg")
                add("/storage/emulated/0/Android/obb/$pkg")
                add("/storage/emulated/0/Android/media/$pkg")
            }
        }
        val resolver = createResolver(paths)

        val expected = listOf("APK", "Data", "Device Protected Data", "External Data", "OBB", "Media")
        for (i in 0 until appCount) {
            assertEquals(expected, resolver.resolve("com.example.app$i", emptyAppMeta()))
        }
    }
}
