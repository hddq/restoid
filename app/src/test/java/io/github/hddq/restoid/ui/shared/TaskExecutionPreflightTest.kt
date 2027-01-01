package io.github.hddq.restoid.ui.shared

import android.Manifest
import io.github.hddq.restoid.R
import io.github.hddq.restoid.work.AccessSnapshot
import io.github.hddq.restoid.work.BackupTypeSelection
import io.github.hddq.restoid.work.DeviceDataBackupSelection
import io.github.hddq.restoid.work.RunTasksConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskExecutionPreflightTest {

    private val testStrings = mapOf(
        R.string.run_tasks_applications to "Applications",
        R.string.run_tasks_custom_directories to "Custom folders",
        R.string.device_data_contacts to "Contacts",
        R.string.device_data_call_logs to "Call logs",
        R.string.device_data_calendar to "Calendar",
        R.string.device_data_health_connect to "Health Connect",
        R.string.device_data_android_settings to "Android settings",
        R.string.device_data_wifi_networks to "Wi-Fi networks",
        R.string.device_data_health_connect_root_required to "Root access required",
        R.string.backup_type_obb_data to "OBB",
        R.string.backup_type_data to "Data",
        R.string.backup_type_device_protected_data to "Device protected data",
        R.string.backup_type_special_access to "Special access",
        R.string.backup_type_accessibility to "Accessibility",
        R.string.backup_type_network_policy to "Network policy",
        R.string.backup_type_ssaid to "SSAID",
        R.string.obb_install_access_required to "Install unknown apps access required",
        R.string.permission_reason_all_files_access to "All files access required",
        R.string.device_data_contacts_permission_required to "Contacts permission required",
        R.string.device_data_call_logs_permission_required to "Call logs permission required",
        R.string.device_data_calendar_permission_required to "Calendar permission required",
        R.string.device_data_health_connect_android_16_required to "Requires Android 16 or newer",
        R.string.device_data_health_connect_primary_user_required to "Primary user required",
        R.string.device_data_privileged_access_required to "Root or Shizuku access required"
    )

    private fun stringFor(resId: Int): String = testStrings.getValue(resId)

    @Test
    fun `all permissions granted returns empty blocked list and preserves config`() {
        val config = RunTasksConfig(
            backupEnabled = true,
            selectAllApps = true,
            customDirectories = listOf("/storage/emulated/0/Documents"),
            deviceData = DeviceDataBackupSelection(
                contacts = true,
                callLogs = true,
                calendar = true,
                healthConnect = true,
                androidSettings = true,
                wifiNetworks = true,
                wallpaper = true
            )
        )

        val preflight = inspectTaskExecutionPermissions(
            config = config,
            access = AccessSnapshot(
                root = true, shizuku = false, obbAccess = true, allFilesAccess = false,
                primaryUser = true, sdk = 36,
                grantedPermissions = setOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_SMS, Manifest.permission.READ_CALENDAR)
            ),
            installedPackageNames = listOf("com.example.app"),
            stringFor = ::stringFor
        )

        assertTrue(preflight.blockedItems.isEmpty())
        assertTrue(preflight.hasRunnableTasks)
        assertEquals(config, preflight.filteredConfig)
    }

    @Test
    fun `missing privileged access filters only privileged items and keeps runnable contacts`() {
        val config = RunTasksConfig(
            backupEnabled = true,
            selectAllApps = true,
            backupTypes = BackupTypeSelection(networkPolicy = true),
            deviceData = DeviceDataBackupSelection(
                contacts = true,
                androidSettings = true,
                wifiNetworks = true
            )
        )

        val preflight = inspectTaskExecutionPermissions(
            config = config,
            access = AccessSnapshot(
                root = false, shizuku = false, obbAccess = true, allFilesAccess = true,
                primaryUser = true, sdk = 36,
                grantedPermissions = setOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_SMS)
            ),
            installedPackageNames = listOf("com.example.app"),
            stringFor = ::stringFor
        )

        assertEquals(
            listOf(
                SkippedTaskItem("Data", "Root access required"),
                SkippedTaskItem("Device protected data", "Root access required"),
                SkippedTaskItem("Special access", "Root or Shizuku access required"),
                SkippedTaskItem("Accessibility", "Root or Shizuku access required"),
                SkippedTaskItem("Network policy", "Root or Shizuku access required"),
                SkippedTaskItem("SSAID", "Root access required"),
                SkippedTaskItem("Android settings", "Root or Shizuku access required"),
                SkippedTaskItem("Wi-Fi networks", "Root or Shizuku access required")
            ),
            preflight.blockedItems
        )
        assertTrue(preflight.hasRunnableTasks)
        assertTrue(preflight.filteredConfig.selectAllApps)
        assertEquals(
            BackupTypeSelection(
                apk = true, data = false, deviceProtectedData = false, permissions = true,
                specialAccess = false, accessibility = false, networkPolicy = false, ssaid = false
            ),
            preflight.filteredConfig.backupTypes
        )
        assertTrue(preflight.filteredConfig.deviceData.contacts)
        assertFalse(preflight.filteredConfig.deviceData.androidSettings)
        assertFalse(preflight.filteredConfig.deviceData.wifiNetworks)
    }

    @Test
    fun `shizuku satisfies settings wifi and health connect while limiting apps to APK`() {
        val config = RunTasksConfig(
            backupEnabled = true,
            selectedPackageNames = listOf("com.example.app"),
            deviceData = DeviceDataBackupSelection(
                healthConnect = true,
                androidSettings = true,
                wifiNetworks = true,
                wallpaper = true
            )
        )

        val preflight = inspectTaskExecutionPermissions(
            config = config,
            access = AccessSnapshot(
                root = false, shizuku = true, obbAccess = true, allFilesAccess = true,
                primaryUser = true, sdk = 36, grantedPermissions = setOf(Manifest.permission.READ_SMS)
            ),
            installedPackageNames = listOf("com.example.app"),
            stringFor = ::stringFor
        )

        assertEquals(
            listOf(
                SkippedTaskItem("Data", "Root access required"),
                SkippedTaskItem("Device protected data", "Root access required"),
                SkippedTaskItem("SSAID", "Root access required")
            ),
            preflight.blockedItems
        )
        assertTrue(preflight.hasRunnableTasks)
        assertEquals(
            BackupTypeSelection(apk = true, data = false, deviceProtectedData = false, ssaid = false),
            preflight.filteredConfig.backupTypes
        )
        assertTrue(preflight.filteredConfig.backupEnabled)
        assertTrue(preflight.filteredConfig.deviceData.healthConnect)
        assertTrue(preflight.filteredConfig.deviceData.androidSettings)
        assertTrue(preflight.filteredConfig.deviceData.wifiNetworks)
    }

    @Test
    fun `all selected items blocked reports hasRunnableTasks false`() {
        val config = RunTasksConfig(
            backupEnabled = false,
            customDirectories = listOf("/storage/emulated/0/DCIM"),
            deviceData = DeviceDataBackupSelection(
                healthConnect = true,
                androidSettings = true
            )
        )

        val preflight = inspectTaskExecutionPermissions(
            config = config,
            access = AccessSnapshot(
                root = false, shizuku = false, obbAccess = true, allFilesAccess = false,
                primaryUser = false, sdk = 35, grantedPermissions = setOf(Manifest.permission.READ_SMS)
            ),
            installedPackageNames = listOf("com.example.app"),
            stringFor = ::stringFor
        )

        assertEquals(
            listOf(
                SkippedTaskItem("Custom folders", "All files access required"),
                SkippedTaskItem("Health Connect", "Requires Android 16 or newer"),
                SkippedTaskItem("Android settings", "Root or Shizuku access required")
            ),
            preflight.blockedItems
        )
        assertFalse(preflight.hasRunnableTasks)
    }

    @Test
    fun `without root and obb access an obb-only app backup is skipped`() {
        val config = RunTasksConfig(
            backupEnabled = true,
            selectAllApps = true,
            backupTypes = BackupTypeSelection(
                apk = false, data = false, deviceProtectedData = false, obb = true,
                permissions = false, specialAccess = false, accessibility = false, networkPolicy = false, ssaid = false
            )
        )

        val preflight = inspectTaskExecutionPermissions(
            config = config,
            access = AccessSnapshot(
                root = false, shizuku = false, obbAccess = false, allFilesAccess = true,
                primaryUser = true, sdk = 36, grantedPermissions = setOf(Manifest.permission.READ_SMS)
            ),
            installedPackageNames = listOf("com.example.app"),
            stringFor = ::stringFor
        )

        assertEquals(listOf(SkippedTaskItem("OBB", "Install unknown apps access required")), preflight.blockedItems)
        assertFalse(preflight.filteredConfig.backupEnabled)
        assertFalse(preflight.hasRunnableTasks)
    }

    @Test
    fun `unused default types do not block or keep selected apps runnable`() {
        val apkOnly = BackupTypeSelection(
            apk = true, data = false, deviceProtectedData = false,
            permissions = false, specialAccess = false, accessibility = false, networkPolicy = false, ssaid = false
        )
        val dataOnly = apkOnly.copy(apk = false, data = true)
        val access = AccessSnapshot(
            root = false, shizuku = false, obbAccess = false, allFilesAccess = true,
            primaryUser = true, sdk = 36, grantedPermissions = setOf(Manifest.permission.READ_SMS)
        )
        val obbDefault = BackupTypeSelection(obb = true)

        val apkOverride = inspectTaskExecutionPermissions(
            config = RunTasksConfig(
                backupEnabled = true, selectedPackageNames = listOf("a"), backupTypes = obbDefault,
                appBackupTypes = mapOf("a" to apkOnly)
            ),
            access = access,
            installedPackageNames = listOf("a"),
            stringFor = ::stringFor
        )
        assertTrue(apkOverride.blockedItems.isEmpty())
        assertTrue(apkOverride.filteredConfig.backupEnabled)

        val dataOverride = inspectTaskExecutionPermissions(
            config = RunTasksConfig(
                backupEnabled = true, selectedPackageNames = listOf("a"), backupTypes = apkOnly,
                appBackupTypes = mapOf("a" to dataOnly), checkRepo = true
            ),
            access = access,
            installedPackageNames = listOf("a"),
            stringFor = ::stringFor
        )
        assertFalse(dataOverride.filteredConfig.backupEnabled)
        assertTrue(dataOverride.hasRunnableTasks)

        val dormantOverride = inspectTaskExecutionPermissions(
            config = RunTasksConfig(
                backupEnabled = true, selectAllApps = true, backupTypes = apkOnly,
                appBackupTypes = mapOf("uninstalled" to dataOnly)
            ),
            access = access,
            installedPackageNames = listOf("a"),
            stringFor = ::stringFor
        )
        assertTrue(dormantOverride.blockedItems.isEmpty())
        assertTrue(dormantOverride.filteredConfig.backupEnabled)

        val uninstalledSelected = inspectTaskExecutionPermissions(
            config = RunTasksConfig(
                backupEnabled = true, selectedPackageNames = listOf("a", "gone"), backupTypes = apkOnly,
                appBackupTypes = mapOf("gone" to dataOnly)
            ),
            access = access,
            installedPackageNames = listOf("a"),
            stringFor = ::stringFor
        )
        assertTrue(uninstalledSelected.blockedItems.isEmpty())
        assertEquals(listOf("a", "gone"), uninstalledSelected.filteredConfig.selectedPackageNames)
    }

    @Test
    fun `root-only types that are on are reported instead of silently dropped`() {
        val preflight = inspectTaskExecutionPermissions(
            config = RunTasksConfig(backupEnabled = true, selectedPackageNames = listOf("a"), backupTypes = BackupTypeSelection()),
            access = AccessSnapshot(
                root = false, shizuku = true, obbAccess = true, allFilesAccess = true,
                primaryUser = true, sdk = 36, grantedPermissions = setOf(Manifest.permission.READ_SMS)
            ),
            installedPackageNames = listOf("a"),
            stringFor = ::stringFor
        )
        assertEquals(
            listOf(
                SkippedTaskItem("Data", "Root access required"),
                SkippedTaskItem("Device protected data", "Root access required"),
                SkippedTaskItem("SSAID", "Root access required")
            ),
            preflight.blockedItems
        )
        assertTrue(preflight.filteredConfig.backupEnabled)
        assertFalse(preflight.filteredConfig.backupTypes.data)
    }
}
