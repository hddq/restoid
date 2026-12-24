package io.github.hddq.restoid.data

import android.graphics.drawable.ColorDrawable
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.work.BackupTypeSelection
import io.github.hddq.restoid.work.generateFilePathsForApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
            firstInstallTime = 123L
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
}
