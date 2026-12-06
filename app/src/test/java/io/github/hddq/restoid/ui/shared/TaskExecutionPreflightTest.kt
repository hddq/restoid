package io.github.hddq.restoid.ui.shared

import io.github.hddq.restoid.R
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
                wifiNetworks = true
            )
        )

        val preflight = inspectTaskExecutionPermissions(
            config = config,
            permissions = TaskPermissionSnapshot(
                hasRoot = true,
                hasShizuku = false,
                hasAllFilesAccess = false,
                hasReadContacts = true,
                hasReadCallLog = true,
                hasReadCalendar = true,
                supportsHealthConnectSdk = true,
                supportsHealthConnectEnv = true
            ),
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
            deviceData = DeviceDataBackupSelection(
                contacts = true,
                androidSettings = true,
                wifiNetworks = true
            )
        )

        val preflight = inspectTaskExecutionPermissions(
            config = config,
            permissions = TaskPermissionSnapshot(
                hasRoot = false,
                hasShizuku = false,
                hasAllFilesAccess = true,
                hasReadContacts = true,
                hasReadCallLog = false,
                hasReadCalendar = false
            ),
            stringFor = ::stringFor
        )

        assertEquals(
            listOf(
                SkippedTaskItem("Applications", "Root access required"),
                SkippedTaskItem("Android settings", "Root or Shizuku access required"),
                SkippedTaskItem("Wi-Fi networks", "Root or Shizuku access required")
            ),
            preflight.blockedItems
        )
        assertTrue(preflight.hasRunnableTasks)
        assertFalse(preflight.filteredConfig.backupEnabled)
        assertFalse(preflight.filteredConfig.selectAllApps)
        assertTrue(preflight.filteredConfig.deviceData.contacts)
        assertFalse(preflight.filteredConfig.deviceData.androidSettings)
        assertFalse(preflight.filteredConfig.deviceData.wifiNetworks)
    }

    @Test
    fun `shizuku satisfies settings wifi and health connect while still blocking apps`() {
        val config = RunTasksConfig(
            backupEnabled = true,
            selectedPackageNames = listOf("com.example.app"),
            deviceData = DeviceDataBackupSelection(
                healthConnect = true,
                androidSettings = true,
                wifiNetworks = true
            )
        )

        val preflight = inspectTaskExecutionPermissions(
            config = config,
            permissions = TaskPermissionSnapshot(
                hasRoot = false,
                hasShizuku = true,
                hasAllFilesAccess = true,
                hasReadContacts = false,
                hasReadCallLog = false,
                hasReadCalendar = false,
                supportsHealthConnectSdk = true,
                supportsHealthConnectEnv = true
            ),
            stringFor = ::stringFor
        )

        assertEquals(
            listOf(SkippedTaskItem("Applications", "Root access required")),
            preflight.blockedItems
        )
        assertTrue(preflight.hasRunnableTasks)
        assertFalse(preflight.filteredConfig.backupEnabled)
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
            permissions = TaskPermissionSnapshot(
                hasRoot = false,
                hasShizuku = false,
                hasAllFilesAccess = false,
                hasReadContacts = false,
                hasReadCallLog = false,
                hasReadCalendar = false,
                supportsHealthConnectSdk = false,
                supportsHealthConnectEnv = false
            ),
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
}
