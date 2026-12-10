package io.github.hddq.restoid.ui.restore

import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.AndroidSettingsBackupMetadata
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.model.ContactsBackupMetadata
import io.github.hddq.restoid.model.CustomDirectoryMetadata
import io.github.hddq.restoid.model.DeviceDataMetadata
import io.github.hddq.restoid.model.HealthConnectBackupMetadata
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.model.WifiNetworksBackupMetadata
import io.github.hddq.restoid.ui.shared.SkippedTaskItem
import io.github.hddq.restoid.work.findConflictingCustomDirectoryRestoreTarget
import io.github.hddq.restoid.work.resolveCustomDirectoryRestoreTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreSnapshotSelectionTest {

    private val testStrings = mapOf(
        R.string.run_tasks_applications to "Applications",
        R.string.run_tasks_custom_directories to "Custom Files and Folders",
        R.string.device_data_contacts to "Contacts",
        R.string.device_data_call_logs to "Call Logs",
        R.string.device_data_calendar to "Calendar",
        R.string.device_data_health_connect to "Health Connect",
        R.string.device_data_android_settings to "Android settings",
        R.string.device_data_wifi_networks to "Wi-Fi networks",
        R.string.device_data_health_connect_root_required to "Root access required",
        R.string.permission_reason_all_files_access to "All files access required",
        R.string.device_data_contacts_permission_required to "Contacts permission required",
        R.string.device_data_call_logs_permission_required to "Call logs permission required",
        R.string.device_data_calendar_permission_required to "Calendar permission required",
        R.string.device_data_health_connect_android_16_required to "Requires Android 16 or newer",
        R.string.device_data_health_connect_primary_user_required to "Primary user required",
        R.string.device_data_privileged_access_required to "Root or Shizuku access required"
    )

    private fun stringFor(resId: Int): String = testStrings.getValue(resId)

    private fun sampleBackupDetail(packageName: String = "com.example.sample"): BackupDetail =
        BackupDetail(
            appInfo = AppInfo(
                name = "Sample",
                packageName = packageName,
                versionName = "1.0",
                versionCode = 1L,
                icon = android.graphics.drawable.ColorDrawable(),
                apkPaths = emptyList(),
                isSelected = true,
                firstInstallTime = 0L
            ),
            backedUpItems = listOf("APK"),
            versionName = "1.0",
            versionCode = 1L,
            backupSize = 1024L,
            isDowngrade = false,
            isInstalled = false
        )

    @Test
    fun `loading snapshot selects all present sections by default and surfaces skip warnings without privileged access`() {
        val metadata = RestoidMetadata(
            apps = emptyMap(),
            customDirectories = mapOf(
                "/storage/emulated/0/Documents" to CustomDirectoryMetadata(size = 2048L, isDirectory = true)
            ),
            deviceData = DeviceDataMetadata(
                contacts = ContactsBackupMetadata(count = 10, size = 1024L, path = "/staging/contacts"),
                healthConnect = HealthConnectBackupMetadata(count = 5, size = 512L, path = "/staging/hc"),
                androidSettings = AndroidSettingsBackupMetadata(count = 20, size = 256L, path = "/staging/settings"),
                wifiNetworks = WifiNetworksBackupMetadata(count = 3, size = 128L, path = "/staging/wifi")
            )
        )

        val loaded = applyLoadedSnapshotToState(
            state = RestoreUiState(),
            metadata = metadata,
            details = listOf(sampleBackupDetail())
        )

        assertTrue(loaded.restoreAppsEnabled)
        assertTrue(loaded.restoreCustomDirectoriesEnabled)
        assertTrue(loaded.restoreDeviceDataEnabled)
        assertTrue(loaded.restoreContactsEnabled)
        assertTrue(loaded.restoreHealthConnectEnabled)
        assertTrue(loaded.restoreAndroidSettingsEnabled)
        assertTrue(loaded.restoreWifiNetworksEnabled)

        val preflight = evaluateRestorePermissionPreflight(
            state = loaded,
            hasRoot = false,
            hasShizuku = false,
            hasAllFilesAccess = true,
            hasContactsPerm = true,
            hasCallLogsPerm = false,
            hasCalendarPerm = false,
            isHealthConnectSupportedSdk = true,
            isHealthConnectSupportedEnv = true,
            stringFor = ::stringFor
        )

        assertEquals(
            listOf(
                SkippedTaskItem("Applications", "Root access required"),
                SkippedTaskItem("Health Connect", "Root or Shizuku access required"),
                SkippedTaskItem("Android settings", "Root or Shizuku access required"),
                SkippedTaskItem("Wi-Fi networks", "Root or Shizuku access required")
            ),
            preflight.blockedItems
        )
        assertTrue(preflight.hasRunnableItems)
        assertEquals(listOf("/storage/emulated/0/Documents"), preflight.selectedCustomDirectories)
        assertTrue(preflight.restoreContacts)
        assertFalse(preflight.restoreHealthConnect)
        assertFalse(preflight.restoreAndroidSettings)
        assertFalse(preflight.restoreWifiNetworks)
    }

    @Test
    fun `snapshot with only unavailable privileged device data selects it by default and blocks restore`() {
        val metadata = RestoidMetadata(
            apps = emptyMap(),
            deviceData = DeviceDataMetadata(
                healthConnect = HealthConnectBackupMetadata(count = 5, size = 512L, path = "/staging/hc"),
                androidSettings = AndroidSettingsBackupMetadata(count = 20, size = 256L, path = "/staging/settings"),
                wifiNetworks = WifiNetworksBackupMetadata(count = 3, size = 128L, path = "/staging/wifi")
            )
        )

        val loaded = applyLoadedSnapshotToState(
            state = RestoreUiState(),
            metadata = metadata,
            details = emptyList()
        )

        assertFalse(loaded.restoreAppsEnabled)
        assertFalse(loaded.restoreCustomDirectoriesEnabled)
        assertTrue(loaded.restoreDeviceDataEnabled)
        assertTrue(loaded.restoreHealthConnectEnabled)
        assertTrue(loaded.restoreAndroidSettingsEnabled)
        assertTrue(loaded.restoreWifiNetworksEnabled)

        val preflight = evaluateRestorePermissionPreflight(
            state = loaded,
            hasRoot = false,
            hasShizuku = false,
            hasAllFilesAccess = false,
            hasContactsPerm = false,
            hasCallLogsPerm = false,
            hasCalendarPerm = false,
            isHealthConnectSupportedSdk = false,
            isHealthConnectSupportedEnv = false,
            stringFor = ::stringFor
        )

        assertEquals(
            listOf(
                SkippedTaskItem("Health Connect", "Requires Android 16 or newer"),
                SkippedTaskItem("Android settings", "Root or Shizuku access required"),
                SkippedTaskItem("Wi-Fi networks", "Root or Shizuku access required")
            ),
            preflight.blockedItems
        )
        assertFalse(preflight.hasRunnableItems)
    }

    @Test
    fun `resolveCustomDirectoryRestoreTarget preserves original path or appends entry name inside custom folder`() {
        assertEquals(
            "/storage/emulated/0/DCIM/Camera",
            resolveCustomDirectoryRestoreTarget("/storage/emulated/0/DCIM/Camera", null)
        )
        assertEquals(
            "/storage/emulated/0/DCIM/Camera",
            resolveCustomDirectoryRestoreTarget("/storage/emulated/0/DCIM/Camera", "   ")
        )
        assertEquals(
            "/storage/emulated/0/Restored/Camera",
            resolveCustomDirectoryRestoreTarget("/storage/emulated/0/DCIM/Camera", "/storage/emulated/0/Restored")
        )
        assertEquals(
            "/storage/emulated/0/Restored/notes.txt",
            resolveCustomDirectoryRestoreTarget("/storage/emulated/0/Documents/notes.txt", "/storage/emulated/0/Restored/")
        )
        assertEquals(
            "/Camera",
            resolveCustomDirectoryRestoreTarget("/storage/emulated/0/DCIM/Camera/", "/")
        )
        assertEquals(
            "/data/local/tmp/Restored /notes.txt",
            resolveCustomDirectoryRestoreTarget("/storage/emulated/0/Documents/notes.txt", "/data/local/tmp/Restored ")
        )
    }

    @Test
    fun `findConflictingCustomDirectoryRestoreTarget detects duplicate targets and permits distinct ones`() {
        assertEquals(
            "/storage/emulated/0/Restored/notes.txt",
            findConflictingCustomDirectoryRestoreTarget(
                selectedPaths = listOf(
                    "/storage/emulated/0/A/notes.txt",
                    "/storage/emulated/0/B/notes.txt"
                ),
                destinations = mapOf(
                    "/storage/emulated/0/A/notes.txt" to "/storage/emulated/0/Restored",
                    "/storage/emulated/0/B/notes.txt" to "/storage/emulated/0/Restored"
                )
            )
        )
        assertEquals(
            "/storage/emulated/0/Restored/notes.txt",
            findConflictingCustomDirectoryRestoreTarget(
                selectedPaths = listOf(
                    "/storage/emulated/0/Restored/notes.txt",
                    "/storage/emulated/0/B/notes.txt"
                ),
                destinations = mapOf(
                    "/storage/emulated/0/B/notes.txt" to "/storage/emulated/0/Restored"
                )
            )
        )
        assertEquals(
            null,
            findConflictingCustomDirectoryRestoreTarget(
                selectedPaths = listOf(
                    "/storage/emulated/0/A/notes.txt",
                    "/storage/emulated/0/B/photos"
                ),
                destinations = mapOf(
                    "/storage/emulated/0/A/notes.txt" to "/storage/emulated/0/Restored",
                    "/storage/emulated/0/B/photos" to "/storage/emulated/0/Restored"
                )
            )
        )
    }
}
