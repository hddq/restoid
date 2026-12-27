package io.github.hddq.restoid.data

import android.content.pm.PackageInfo
import android.graphics.drawable.ColorDrawable
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.ui.restore.RestoreAppFilter
import io.github.hddq.restoid.ui.restore.RestoreInstallFilter
import io.github.hddq.restoid.ui.restore.RestoreUiState
import io.github.hddq.restoid.ui.restore.applyLoadedSnapshotToState
import io.github.hddq.restoid.ui.restore.filterRestoreBackupDetails
import io.github.hddq.restoid.ui.restore.toRestoreRequest
import io.github.hddq.restoid.ui.restore.RestoreTypes
import io.github.hddq.restoid.util.LenientJson
import io.github.hddq.restoid.work.BackupTypeSelection
import io.github.hddq.restoid.work.generateFilePathsForApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AppInfoRepositoryArchivedTest {

    @Test
    fun matchesCachedApkState_tracksInstalledAndArchivedTransitions() {
        val installedApk = "/data/app/~~abc/com.example.app/base.apk"

        assertTrue(matchesCachedApkState(listOf(installedApk), installedApk))
        assertTrue(matchesCachedApkState(emptyList(), null))

        // Installed -> archived and archived -> installed must invalidate cache.
        assertFalse(matchesCachedApkState(listOf(installedApk), null))
        assertFalse(matchesCachedApkState(emptyList(), installedApk))
    }

    @Test
    fun generateFilePathsForApp_skipsApksWhenArchivedAppHasNoApkPaths() {
        val archivedApp = AppInfo(
            name = "Archived App",
            packageName = "com.example.archived",
            versionName = "1.0",
            versionCode = 1L,
            icon = ColorDrawable(),
            apkPaths = emptyList(),
            firstInstallTime = 123L,
            isArchived = true
        )

        val paths = generateFilePathsForApp(
            app = archivedApp,
            backupTypes = BackupTypeSelection(apk = true, data = true, deviceProtectedData = true),
            currentUserId = 0
        )

        assertEquals(
            listOf(
                "/data/user/0/com.example.archived",
                "/data/user_de/0/com.example.archived"
            ),
            paths
        )
    }

    @Test
    fun mixedSnapshot_disablesApkRestoreOnlyForAppsWithoutApkBackup() {
        val archivedDetail = BackupDetail(
            appInfo = AppInfo(
                name = "Archived App",
                packageName = "com.example.archived",
                versionName = "1.0",
                versionCode = 1L,
                icon = ColorDrawable(),
                apkPaths = emptyList(),
                firstInstallTime = 123L,
                isArchived = true
            ),
            backedUpItems = listOf("Data"),
            versionName = "1.0",
            versionCode = 1L,
            backupSize = 100L,
            isDowngrade = false,
            isInstalled = false,
            hasApkBackup = false
        )
        val installedDetail = BackupDetail(
            appInfo = AppInfo(
                name = "Installed App",
                packageName = "com.example.installed",
                versionName = "2.0",
                versionCode = 2L,
                icon = ColorDrawable(),
                apkPaths = listOf("/data/app/base.apk"),
                firstInstallTime = 456L,
                isArchived = false
            ),
            backedUpItems = listOf("APK", "Data"),
            versionName = "2.0",
            versionCode = 2L,
            backupSize = 200L,
            isDowngrade = false,
            isInstalled = true,
            hasApkBackup = true
        )

        val loaded = applyLoadedSnapshotToState(
            state = RestoreUiState(restoreTypes = RestoreTypes(apk = true, data = true)),
            metadata = null,
            details = listOf(archivedDetail, installedDetail)
        )
        val request = loaded.toRestoreRequest(repositoryKey = "repo", snapshotId = "snap1")

        assertFalse(request.appRestoreTypes.getValue("com.example.archived").apk)
        assertTrue(request.appRestoreTypes.getValue("com.example.archived").data)
        assertTrue(request.appRestoreTypes.getValue("com.example.installed").apk)
        assertTrue(request.appRestoreTypes.getValue("com.example.installed").data)

        val notInstalled = filterRestoreBackupDetails(
            details = loaded.backupDetails,
            filter = RestoreAppFilter(install = RestoreInstallFilter.NOT_INSTALLED),
            allowDowngrade = false
        )
        assertEquals(listOf("com.example.archived"), notInstalled.map { it.appInfo.packageName })
    }

    @Test
    fun filterGrantedDangerousPermissions_cachesLookupAcrossPackagesAndSkipsUngranted() {
        val cache = mutableMapOf<String, Boolean>()
        val lookupCounts = mutableMapOf<String, Int>()
        val dangerous = setOf(
            "android.permission.CAMERA",
            "android.permission.READ_CONTACTS"
        )
        val transientErrorPerm = "com.example.TRANSIENT"
        var failTransient = true

        fun lookup(perm: String): Boolean? {
            lookupCounts[perm] = (lookupCounts[perm] ?: 0) + 1
            if (perm == transientErrorPerm && failTransient) return null
            return perm in dangerous || perm == transientErrorPerm
        }

        val granted = PackageInfo.REQUESTED_PERMISSION_GRANTED
        val app1Perms = filterGrantedDangerousPermissions(
            requestedPermissions = arrayOf(
                "android.permission.INTERNET",
                "android.permission.CAMERA",
                "android.permission.READ_CONTACTS",
                transientErrorPerm
            ),
            requestedPermissionFlags = intArrayOf(granted, granted, 0, granted),
            dangerousPermissionCache = cache,
            lookupIsDangerous = ::lookup
        )
        assertEquals(listOf("android.permission.CAMERA"), app1Perms)
        // Ungranted READ_CONTACTS must not be looked up at all
        assertFalse("android.permission.READ_CONTACTS" in lookupCounts)

        failTransient = false
        val app2Perms = filterGrantedDangerousPermissions(
            requestedPermissions = arrayOf(
                "android.permission.INTERNET",
                "android.permission.CAMERA",
                "android.permission.READ_CONTACTS",
                transientErrorPerm
            ),
            requestedPermissionFlags = intArrayOf(granted, granted, granted, granted),
            dangerousPermissionCache = cache,
            lookupIsDangerous = ::lookup
        )
        assertEquals(
            listOf(
                "android.permission.CAMERA",
                "android.permission.READ_CONTACTS",
                transientErrorPerm
            ),
            app2Perms
        )
        // INTERNET and CAMERA were cached after app1; transient error was not cached and retried on app2
        assertEquals(1, lookupCounts["android.permission.INTERNET"])
        assertEquals(1, lookupCounts["android.permission.CAMERA"])
        assertEquals(1, lookupCounts["android.permission.READ_CONTACTS"])
        assertEquals(2, lookupCounts[transientErrorPerm])
    }

    @Test
    fun cachedAppInfo_serializesLightweightMetadataWithoutBase64Icons() {
        val original = AppInfo(
            name = "Demo App",
            packageName = "com.example.demo",
            versionName = "2.1.0",
            versionCode = 42L,
            icon = ColorDrawable(),
            apkPaths = listOf("/data/app/~~abc/com.example.demo/base.apk"),
            firstInstallTime = 1700000000000L,
            isSystemApp = false,
            isLaunchable = true,
            isArchived = false
        )
        val cached = original.toCachedAppInfo()
        val encoded = LenientJson.encodeToString(mapOf(cached.packageName to cached))

        assertFalse(encoded.contains("iconBase64"))
        val decoded = LenientJson.decodeFromString<Map<String, CachedAppInfo>>(encoded)
        val restored = decoded.getValue("com.example.demo").toAppInfo(icon = ColorDrawable())
        assertEquals(original.name, restored.name)
        assertEquals(original.packageName, restored.packageName)
        assertEquals(original.versionName, restored.versionName)
        assertEquals(original.versionCode, restored.versionCode)
        assertEquals(original.apkPaths, restored.apkPaths)
        assertEquals(original.firstInstallTime, restored.firstInstallTime)
        assertEquals(original.isSystemApp, restored.isSystemApp)
        assertEquals(original.isLaunchable, restored.isLaunchable)
        assertEquals(original.isArchived, restored.isArchived)
    }

    @Test
    fun appIconFile_validatesPackageNameAndLegacyCleanupDeletesOldFileOnly() {
        val tempRoot = Files.createTempDirectory("restoid-appinfo-cache-test").toFile()
        try {
            val iconDir = File(tempRoot, APP_ICONS_CACHE_DIR)
            assertNotNull(appIconFile(iconDir, "com.example.valid_app1"))
            assertNull(appIconFile(iconDir, ""))
            assertNull(appIconFile(iconDir, "../escape"))
            assertNull(appIconFile(iconDir, "a/b"))
            assertNull(appIconFile(iconDir, "a\\b"))

            val legacyFile = File(tempRoot, LEGACY_APP_INFO_CACHE_FILE).apply { writeText("{\"old\":1}") }
            val v2File = File(tempRoot, APP_INFO_CACHE_FILE).apply { writeText("{}") }

            cleanupLegacyAppInfoCache(tempRoot)

            assertFalse(legacyFile.exists())
            assertTrue(v2File.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
