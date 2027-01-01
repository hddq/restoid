package io.github.hddq.restoid.ui.restore

import android.Manifest
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.AndroidSettingsBackupMetadata
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.model.ContactsBackupMetadata
import io.github.hddq.restoid.model.CustomDirectoryMetadata
import io.github.hddq.restoid.model.DeviceDataMetadata
import io.github.hddq.restoid.model.HealthConnectBackupMetadata
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.model.WallpaperBackupMetadata
import io.github.hddq.restoid.model.WifiNetworksBackupMetadata
import io.github.hddq.restoid.ui.shared.SkippedTaskItem
import io.github.hddq.restoid.work.AccessSnapshot
import io.github.hddq.restoid.work.missingAccess
import io.github.hddq.restoid.work.without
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
        R.string.backup_type_apk to "APK",
        R.string.backup_type_data to "Data",
        R.string.backup_type_device_protected_data to "Device protected data",
        R.string.backup_type_permissions to "Permissions",
        R.string.backup_type_special_access to "Special access",
        R.string.backup_type_accessibility to "Accessibility",
        R.string.backup_type_network_policy to "Network policy",
        R.string.permission_reason_all_files_access to "All files access required",
        R.string.device_data_contacts_permission_required to "Contacts permission required",
        R.string.device_data_call_logs_permission_required to "Call logs permission required",
        R.string.device_data_calendar_permission_required to "Calendar permission required",
        R.string.device_data_health_connect_android_16_required to "Requires Android 16 or newer",
        R.string.device_data_health_connect_primary_user_required to "Primary user required",
        R.string.device_data_privileged_access_required to "Root or Shizuku access required"
    )

    private fun stringFor(resId: Int): String = testStrings.getValue(resId)

    private fun sampleBackupDetail(
        packageName: String = "com.example.sample",
        isInstalled: Boolean = false,
        isDowngrade: Boolean = false,
        isSelected: Boolean = true
    ): BackupDetail =
        BackupDetail(
            appInfo = AppInfo(
                name = "Sample",
                packageName = packageName,
                versionName = "1.0",
                versionCode = 1L,
                icon = android.graphics.drawable.ColorDrawable(),
                apkPaths = emptyList(),
                isSelected = isSelected,
                firstInstallTime = 0L
            ),
            backedUpItems = listOf("APK"),
            versionName = "1.0",
            versionCode = 1L,
            backupSize = 1024L,
            isDowngrade = isDowngrade,
            isInstalled = isInstalled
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
                wifiNetworks = WifiNetworksBackupMetadata(count = 3, size = 128L, path = "/staging/wifi"),
                wallpaper = WallpaperBackupMetadata(hasHome = true, hasLock = true, size = 4096L, path = "/staging/wallpaper")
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
        assertTrue(loaded.restoreWallpaperEnabled)

        val access = AccessSnapshot(
            root = false, shizuku = false, allFilesAccess = true, primaryUser = true, sdk = 36,
            grantedPermissions = setOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
        )
        val selected = loaded.toRestoreRequest("repo", "snapshot")
        val missing = selected.missingAccess(access)
        val request = selected.without(missing)

        assertEquals(
            listOf(
                SkippedTaskItem("APK", "Root or Shizuku access required"),
                SkippedTaskItem("Data", "Root access required"),
                SkippedTaskItem("Device protected data", "Root access required"),
                SkippedTaskItem("Permissions", "Root or Shizuku access required"),
                SkippedTaskItem("Special access", "Root or Shizuku access required"),
                SkippedTaskItem("Accessibility", "Root or Shizuku access required"),
                SkippedTaskItem("Network policy", "Root or Shizuku access required"),
                SkippedTaskItem("Health Connect", "Root or Shizuku access required"),
                SkippedTaskItem("Android settings", "Root or Shizuku access required"),
                SkippedTaskItem("Wi-Fi networks", "Root or Shizuku access required")
            ),
            missing.map { SkippedTaskItem(stringFor(it.item.labelRes), stringFor(it.reasonRes)) }
        )
        assertTrue(request.selectedApps.isEmpty())
        assertTrue(request.hasItems())
        assertEquals(listOf("/storage/emulated/0/Documents"), request.selectedCustomDirectories)
        assertTrue(request.deviceData.contacts)
        assertFalse(request.deviceData.healthConnect)
        assertFalse(request.deviceData.androidSettings)
        assertFalse(request.deviceData.wifiNetworks)
        assertTrue(request.deviceData.wallpaper)
        assertTrue(request.missingAccess(access).isEmpty())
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

        val selected = loaded.toRestoreRequest("repo", "snapshot")
        val missing = selected.missingAccess(AccessSnapshot(root = false, shizuku = false, primaryUser = false, sdk = 35))

        assertEquals(
            listOf(
                SkippedTaskItem("Health Connect", "Requires Android 16 or newer"),
                SkippedTaskItem("Android settings", "Root or Shizuku access required"),
                SkippedTaskItem("Wi-Fi networks", "Root or Shizuku access required")
            ),
            missing.map { SkippedTaskItem(stringFor(it.item.labelRes), stringFor(it.reasonRes)) }
        )
        assertFalse(selected.without(missing).hasItems())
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

    @Test
    fun `resolveCustomDirectoryRestoreTarget preserves full directory tree when preserveFullPath is true`() {
        assertEquals(
            "/storage/emulated/0/Download/data/misc_de",
            resolveCustomDirectoryRestoreTarget("/data/misc_de/", "/storage/emulated/0/Download/", preserveFullPath = true)
        )
        assertEquals(
            "/storage/emulated/0/Download/storage/emulated/0/AppManager",
            resolveCustomDirectoryRestoreTarget("/storage/emulated/0/AppManager/", "/storage/emulated/0/Download", preserveFullPath = true)
        )
        assertEquals(
            "/storage/emulated/0/Restored/storage/emulated/0/Documents/notes.txt",
            resolveCustomDirectoryRestoreTarget("/storage/emulated/0/Documents/notes.txt", "/storage/emulated/0/Restored/", preserveFullPath = true)
        )
        assertEquals(
            "/storage/emulated/0/DCIM/Camera",
            resolveCustomDirectoryRestoreTarget("/storage/emulated/0/DCIM/Camera/", "/", preserveFullPath = true)
        )
        assertEquals(
            "/storage/emulated/0/DCIM/Camera",
            resolveCustomDirectoryRestoreTarget("/storage/emulated/0/DCIM/Camera", null, preserveFullPath = true)
        )
        assertEquals(
            "/storage/emulated/0/Download/x",
            resolveCustomDirectoryRestoreTarget("/data/../../x", "/storage/emulated/0/Download", preserveFullPath = true)
        )
        assertEquals(
            "/storage/emulated/0/Download/data/misc_de",
            resolveCustomDirectoryRestoreTarget("/data/./foo/../misc_de/", "/storage/emulated/0/Download", preserveFullPath = true)
        )
        assertEquals(
            "/storage/emulated/0/Download/data",
            resolveCustomDirectoryRestoreTarget("/data/misc_de/..", "/storage/emulated/0/Download", preserveFullPath = false)
        )
    }

    @Test
    fun `findConflictingCustomDirectoryRestoreTarget avoids basename collisions when preserveFullPath is true`() {
        assertEquals(
            null,
            findConflictingCustomDirectoryRestoreTarget(
                selectedPaths = listOf(
                    "/storage/emulated/0/A/notes.txt",
                    "/storage/emulated/0/B/notes.txt"
                ),
                destinations = mapOf(
                    "/storage/emulated/0/A/notes.txt" to "/storage/emulated/0/Restored",
                    "/storage/emulated/0/B/notes.txt" to "/storage/emulated/0/Restored"
                ),
                preserveFullPath = true
            )
        )
        assertEquals(
            "/storage/emulated/0/Restored/data/misc_de",
            findConflictingCustomDirectoryRestoreTarget(
                selectedPaths = listOf(
                    "/data/misc_de",
                    "/storage/emulated/0/Restored/data/misc_de"
                ),
                destinations = mapOf(
                    "/data/misc_de" to "/storage/emulated/0/Restored"
                ),
                preserveFullPath = true
            )
        )
    }

    @Test
    fun `app filter combines install, selection, and downgrade criteria`() {
        val details = listOf(
            sampleBackupDetail("com.notinstalled.selected", isInstalled = false, isSelected = true),
            sampleBackupDetail("com.notinstalled.unselected", isInstalled = false, isSelected = false),
            sampleBackupDetail("com.installed.selected", isInstalled = true, isSelected = true),
            sampleBackupDetail("com.installed.downgrade", isInstalled = true, isDowngrade = true, isSelected = true)
        )

        val notInstalled = filterRestoreBackupDetails(
            details = details,
            filter = RestoreAppFilter(install = RestoreInstallFilter.NOT_INSTALLED),
            allowDowngrade = false
        )
        assertEquals(
            listOf("com.notinstalled.selected", "com.notinstalled.unselected"),
            notInstalled.map { it.appInfo.packageName }
        )

        val installedSelected = filterRestoreBackupDetails(
            details = details,
            filter = RestoreAppFilter(
                install = RestoreInstallFilter.INSTALLED,
                selection = RestoreSelectionFilter.SELECTED
            ),
            allowDowngrade = false
        )
        assertEquals(
            listOf("com.installed.selected"),
            installedSelected.map { it.appInfo.packageName }
        )

        val notSelectedWithoutDowngrade = filterRestoreBackupDetails(
            details = details,
            filter = RestoreAppFilter(selection = RestoreSelectionFilter.NOT_SELECTED),
            allowDowngrade = false
        )
        assertEquals(
            listOf("com.notinstalled.unselected", "com.installed.downgrade"),
            notSelectedWithoutDowngrade.map { it.appInfo.packageName }
        )

        val downgradesOnly = filterRestoreBackupDetails(
            details = details,
            filter = RestoreAppFilter(downgradesOnly = true),
            allowDowngrade = true
        )
        assertEquals(
            listOf("com.installed.downgrade"),
            downgradesOnly.map { it.appInfo.packageName }
        )
    }

    @Test
    fun `downgrades and not-installed filters clear each other`() {
        val withNotInstalled = RestoreAppFilter().toggleInstall(RestoreInstallFilter.NOT_INSTALLED)
        assertEquals(RestoreInstallFilter.NOT_INSTALLED, withNotInstalled.install)

        val withDowngrades = withNotInstalled.toggleDowngradesOnly()
        assertEquals(null, withDowngrades.install)
        assertTrue(withDowngrades.downgradesOnly)

        val backToNotInstalled = withDowngrades.toggleInstall(RestoreInstallFilter.NOT_INSTALLED)
        assertEquals(RestoreInstallFilter.NOT_INSTALLED, backToNotInstalled.install)
        assertFalse(backToNotInstalled.downgradesOnly)
    }

    @Test
    fun `apps left with nothing to restore are not part of the request`() {
        val archivedOnly = RestoreTypes(
            apk = false, data = false, deviceProtectedData = false,
            permissions = false, specialAccess = false, accessibility = false, networkPolicy = false
        )
        val state = RestoreUiState(
            restoreAppsEnabled = true,
            backupDetails = listOf(
                sampleBackupDetail("com.data.app", isInstalled = true),
                sampleBackupDetail("com.archived.installed", isInstalled = true)
            ),
            appRestoreTypes = mapOf(
                "com.data.app" to archivedOnly.copy(data = true),
                "com.archived.installed" to archivedOnly
            )
        )

        val request = state.toRestoreRequest("repo", "snapshot")
        assertEquals(listOf("com.data.app"), request.selectedApps.map { it.packageName })
        assertEquals(setOf("com.data.app"), request.appRestoreTypes.keys)

        val nothing = state.copy(appRestoreTypes = state.appRestoreTypes.mapValues { archivedOnly })
            .toRestoreRequest("repo", "snapshot")
        assertEquals(2, nothing.selectedApps.size)
    }

    @Test
    fun `toggle all restore selection scoped to filtered apps preserves hidden selection`() {
        val state = RestoreUiState(
            backupDetails = listOf(
                sampleBackupDetail("com.notinstalled.a", isInstalled = false, isSelected = true),
                sampleBackupDetail("com.notinstalled.b", isInstalled = false, isSelected = false),
                sampleBackupDetail("com.installed.c", isInstalled = true, isSelected = true)
            )
        )

        val filteredPackages = setOf("com.notinstalled.a", "com.notinstalled.b")
        val afterSelectFiltered = toggleRestoreSelectionInState(state, filteredPackages)
        assertEquals(
            mapOf(
                "com.notinstalled.a" to true,
                "com.notinstalled.b" to true,
                "com.installed.c" to true
            ),
            afterSelectFiltered.backupDetails.associate { it.appInfo.packageName to it.appInfo.isSelected }
        )

        val afterDeselectFiltered = toggleRestoreSelectionInState(afterSelectFiltered, filteredPackages)
        assertEquals(
            mapOf(
                "com.notinstalled.a" to false,
                "com.notinstalled.b" to false,
                "com.installed.c" to true
            ),
            afterDeselectFiltered.backupDetails.associate { it.appInfo.packageName to it.appInfo.isSelected }
        )
    }

    @Test
    fun `system apps in snapshot default to disabled on restore, exclude uninstalled, and force apk false`() {
        val userApp = sampleBackupDetail("com.example.user", isInstalled = true, isSelected = true)
        val installedSystemApp = sampleBackupDetail("com.android.launcher3", isInstalled = true, isSelected = true)
            .copy(isSystemApp = true)
        val uninstalledSystemApp = sampleBackupDetail("com.oem.missing", isInstalled = false, isSelected = true)
            .copy(isSystemApp = true)

        val loaded = applyLoadedSnapshotToState(
            state = RestoreUiState(),
            metadata = RestoidMetadata(apps = emptyMap()),
            details = listOf(userApp, installedSystemApp, uninstalledSystemApp)
        )

        assertTrue(loaded.restoreAppsEnabled)
        assertFalse(loaded.restoreSystemAppsEnabled)
        assertEquals(listOf("com.example.user"), loaded.backupDetails.map { it.appInfo.packageName })
        assertEquals(2, loaded.systemAppBackupDetails.size)
        assertTrue(loaded.systemAppBackupDetails.first { it.appInfo.packageName == "com.android.launcher3" }.appInfo.isSelected)
        assertFalse(loaded.systemAppBackupDetails.first { it.appInfo.packageName == "com.oem.missing" }.appInfo.isSelected)

        // When user explicitly enables system apps restore, only installed system apps are included and apk/ssaid/softwareKeys are forced false
        val enabled = loaded.copy(
            restoreSystemAppsEnabled = true,
            systemAppsRestoreTypes = RestoreTypes(apk = true, data = true, ssaid = true, softwareKeys = true)
        )
        val request = enabled.toRestoreRequest("repo", "snapshot")
        assertEquals(
            listOf("com.example.user", "com.android.launcher3"),
            request.selectedApps.map { it.packageName }
        )
        assertTrue(request.appRestoreTypes.getValue("com.example.user").apk)
        val launcherRestore = request.appRestoreTypes.getValue("com.android.launcher3")
        assertFalse(launcherRestore.apk)
        assertFalse(launcherRestore.ssaid)
        assertFalse(launcherRestore.softwareKeys)
        assertTrue(launcherRestore.data)
    }

    @Test
    fun `toggle all restore selection populates missing types and preserves per-app overrides`() {
        val defaultTypes = RestoreTypes(apk = true, data = true)
        val customTypes = RestoreTypes(apk = false, data = true, externalData = true)
        val details = listOf(
            sampleBackupDetail("com.app.override", isSelected = false),
            sampleBackupDetail("com.app.withapk", isSelected = false),
            sampleBackupDetail("com.app.noapk", isSelected = false).copy(hasApkBackup = false)
        )
        val state = RestoreUiState(
            restoreTypes = defaultTypes,
            appRestoreTypes = mapOf("com.app.override" to customTypes),
            backupDetails = details
        )

        val updated = toggleRestoreSelectionInState(state)
        assertTrue(updated.backupDetails.all { it.appInfo.isSelected })
        assertEquals(customTypes, updated.appRestoreTypes["com.app.override"])
        assertEquals(defaultTypes, updated.appRestoreTypes["com.app.withapk"])
        assertEquals(defaultTypes.copy(apk = false), updated.appRestoreTypes["com.app.noapk"])
    }
}
