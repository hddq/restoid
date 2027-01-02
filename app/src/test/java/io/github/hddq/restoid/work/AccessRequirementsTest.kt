package io.github.hddq.restoid.work

import android.Manifest
import android.os.Build
import io.github.hddq.restoid.R
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessRequirementsTest {

    private val allPermissions = setOf(
        Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG,
        Manifest.permission.READ_SMS, Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR
    )

    private val everything = DeviceDataBackupSelection(
        contacts = true, callLogs = true, messages = true, calendar = true,
        healthConnect = true, androidSettings = true, wifiNetworks = true, wallpaper = true
    )

    private val allBackupTypes = BackupTypeSelection(externalData = true, obb = true, media = true, networkPolicy = true, softwareKeys = true)
    private val allRestoreTypes = RestoreTypeSelection(externalData = true, obb = true, media = true, ssaid = true, softwareKeys = true)

    private val backupConfig = RunTasksConfig(
        backupEnabled = true,
        selectAllApps = true,
        backupTypes = allBackupTypes,
        customDirectories = listOf("/storage/emulated/0/DCIM"),
        deviceData = everything,
        softkeystoreIdentity = true,
        checkRepo = true
    )

    private val restoreRequest = RestoreWorkRequest(
        repositoryKey = "repo",
        snapshotId = "snapshot",
        restoreTypes = allRestoreTypes,
        allowDowngrade = false,
        selectedApps = listOf(RestoreAppSelection("a", "A")),
        selectedCustomDirectories = listOf("/storage/emulated/0/DCIM"),
        softkeystoreIdentity = true,
        deviceData = DeviceDataRestoreSelection(
            contacts = true, callLogs = true, messages = true, calendar = true,
            healthConnect = true, androidSettings = true, wifiNetworks = true, wallpaper = true
        )
    )

    /** Every combination of the boolean access fields, with and without runtime permissions. */
    private val snapshots = (0 until 128).flatMap { bits ->
        fun on(bit: Int) = bits and (1 shl bit) != 0
        listOf(emptySet(), allPermissions).map { granted ->
            AccessSnapshot(
                root = on(0), shizuku = on(1), obbAccess = on(2), allFilesAccess = on(3),
                defaultSmsApp = on(4), primaryUser = on(5), softkeystore = on(6), sdk = 36, grantedPermissions = granted
            )
        }
    }

    @Test
    fun `full access misses nothing`() {
        val access = AccessSnapshot(
            root = true, shizuku = false, primaryUser = true, softkeystore = true, sdk = 36, grantedPermissions = allPermissions
        )
        assertEquals(emptyList<MissingAccess>(), backupConfig.missingAccess(access, listOf("a")))
        assertEquals(emptyList<MissingAccess>(), restoreRequest.missingAccess(access))
    }

    @Test
    fun `confirmed skips leave nothing missing for any access`() {
        snapshots.forEach { access ->
            val backupMissing = backupConfig.missingAccess(access, listOf("a"))
            val backupFiltered = backupConfig.without(backupMissing, listOf("a"))
            assertEquals(access.toString(), emptyList<MissingAccess>(), backupFiltered.missingAccess(access, listOf("a")))
            val restoreMissing = restoreRequest.missingAccess(access)
            assertEquals(access.toString(), emptyList<MissingAccess>(), restoreRequest.without(restoreMissing).missingAccess(access))
        }
    }

    @Test
    fun `missing items are exactly the unavailable ones the toggles disable`() {
        snapshots.forEach { access ->
            val backupUnavailable = AccessItem.entries.filterNot { it.isAvailable(AccessOp.Backup, access) }
            assertEquals(access.toString(), backupUnavailable, backupConfig.missingAccess(access, listOf("a")).map { it.item })
            val restoreUnavailable = AccessItem.entries.filterNot { it.isAvailable(AccessOp.Restore, access) }
            assertEquals(access.toString(), restoreUnavailable, restoreRequest.missingAccess(access).map { it.item })
        }
    }

    @Test
    fun `apps whose types all need missing access are dropped`() {
        val access = AccessSnapshot(root = false, shizuku = false)
        val dataOnly = RestoreTypeSelection(apk = false, permissions = false, specialAccess = false, accessibility = false)
        val request = RestoreWorkRequest(
            repositoryKey = "repo", snapshotId = "snapshot", restoreTypes = dataOnly, allowDowngrade = false,
            selectedApps = listOf(RestoreAppSelection("a", "A"))
        )
        val filtered = request.without(request.missingAccess(access))
        assertTrue(filtered.selectedApps.isEmpty())
        assertTrue(filtered.appRestoreTypes.isEmpty())
    }

    @Test
    fun `obb uses legacy storage permission on Android 10 and ext_obb_rw on Android 11+`() {
        val a10WithStorage = AccessSnapshot(
            root = false, shizuku = false, obbAccess = false, allFilesAccess = true, sdk = Build.VERSION_CODES.Q
        )
        assertTrue(AccessItem.Obb.isAvailable(AccessOp.Backup, a10WithStorage))
        assertTrue(AccessItem.Obb.isAvailable(AccessOp.Restore, a10WithStorage))

        val a10WithoutStorage = a10WithStorage.copy(allFilesAccess = false)
        assertFalse(AccessItem.Obb.isAvailable(AccessOp.Backup, a10WithoutStorage))
        val obbOnlyBackup = RunTasksConfig(
            backupEnabled = true,
            selectedPackageNames = listOf("a"),
            backupTypes = BackupTypeSelection(apk = false, data = false, deviceProtectedData = false, permissions = false, specialAccess = false, accessibility = false, ssaid = false, obb = true)
        )
        assertEquals(
            listOf(MissingAccess(AccessItem.Obb, R.string.permission_reason_all_files_access)),
            obbOnlyBackup.missingAccess(a10WithoutStorage, listOf("a"))
        )

        val a11WithoutObbGid = a10WithStorage.copy(sdk = Build.VERSION_CODES.R)
        assertFalse(AccessItem.Obb.isAvailable(AccessOp.Backup, a11WithoutObbGid))
        assertEquals(
            listOf(MissingAccess(AccessItem.Obb, R.string.obb_install_access_required)),
            obbOnlyBackup.missingAccess(a11WithoutObbGid, listOf("a"))
        )
    }

    @Test
    fun `missing items match pinned rows of the access table`() {
        fun missing(reason: Int, vararg items: AccessItem) = items.map { MissingAccess(it, reason) }
        fun row(vararg groups: List<MissingAccess>) = groups.flatMap { it }.sortedBy { it.item }
        val root = R.string.device_data_health_connect_root_required
        val privileged = R.string.device_data_privileged_access_required
        val module = R.string.softkeystore_module_required
        val allFiles = R.string.permission_reason_all_files_access
        val obb = R.string.obb_install_access_required
        val readPermissions = missing(R.string.device_data_contacts_permission_required, AccessItem.Contacts) +
            missing(R.string.device_data_call_logs_permission_required, AccessItem.CallLogs) +
            missing(R.string.device_data_calendar_permission_required, AccessItem.Calendar)
        val rootItems = arrayOf(AccessItem.Data, AccessItem.DeviceProtectedData, AccessItem.ExternalData, AccessItem.Media, AccessItem.Ssaid)

        assertEquals(
            row(
                missing(root, *rootItems), missing(obb, AccessItem.Obb), missing(module, AccessItem.SoftwareKeys, AccessItem.SoftkeystoreIdentity),
                missing(privileged, AccessItem.SpecialAccess, AccessItem.Accessibility, AccessItem.NetworkPolicy, AccessItem.AndroidSettings, AccessItem.WifiNetworks),
                missing(allFiles, AccessItem.CustomFolders, AccessItem.Wallpaper), readPermissions,
                missing(R.string.device_data_sms_permission_required, AccessItem.Messages),
                missing(R.string.device_data_health_connect_primary_user_required, AccessItem.HealthConnect)
            ),
            backupConfig.missingAccess(AccessSnapshot(root = false, shizuku = false, sdk = 36), listOf("a"))
        )
        assertEquals(
            row(
                missing(module, AccessItem.SoftwareKeys, AccessItem.SoftkeystoreIdentity), readPermissions,
                missing(R.string.device_data_sms_permission_required, AccessItem.Messages),
                missing(R.string.device_data_health_connect_android_16_required, AccessItem.HealthConnect),
                missing(R.string.device_data_android_settings_android_11_required, AccessItem.AndroidSettings)
            ),
            backupConfig.missingAccess(AccessSnapshot(root = true, shizuku = false, primaryUser = true, sdk = Build.VERSION_CODES.Q), listOf("a"))
        )
        // Restore needs write permissions, and Shizuku is enough for messages but not for app data or folders.
        val shizukuWithReadPermissions = AccessSnapshot(
            root = false, shizuku = true, primaryUser = true, sdk = 36,
            grantedPermissions = setOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_CALENDAR)
        )
        assertEquals(
            row(
                missing(root, *rootItems), missing(obb, AccessItem.Obb), missing(module, AccessItem.SoftwareKeys, AccessItem.SoftkeystoreIdentity),
                missing(allFiles, AccessItem.CustomFolders), readPermissions
            ),
            restoreRequest.missingAccess(shizukuWithReadPermissions)
        )
    }

    private val noAppTypes = BackupTypeSelection(
        apk = false, data = false, deviceProtectedData = false, permissions = false,
        specialAccess = false, accessibility = false, ssaid = false
    )

    private val singleAppTypes = listOf<(BackupTypeSelection) -> BackupTypeSelection>(
        { it.copy(apk = true) }, { it.copy(data = true) }, { it.copy(deviceProtectedData = true) },
        { it.copy(externalData = true) }, { it.copy(obb = true) }, { it.copy(media = true) },
        { it.copy(permissions = true) }, { it.copy(specialAccess = true) }, { it.copy(accessibility = true) },
        { it.copy(networkPolicy = true) }, { it.copy(ssaid = true) }, { it.copy(softwareKeys = true) }
    ).map { it(noAppTypes) }

    private val singleDeviceData = listOf<(DeviceDataBackupSelection) -> DeviceDataBackupSelection>(
        { it.copy(contacts = true) }, { it.copy(callLogs = true) }, { it.copy(messages = true) }, { it.copy(calendar = true) },
        { it.copy(healthConnect = true) }, { it.copy(androidSettings = true) }, { it.copy(wifiNetworks = true) }, { it.copy(wallpaper = true) }
    ).map { it(DeviceDataBackupSelection()) }

    private val installed = listOf("a", "b", "c")

    private val parityConfigs: List<RunTasksConfig> = buildList {
        add(backupConfig)
        singleAppTypes.forEach { types ->
            add(RunTasksConfig(backupEnabled = true, selectedPackageNames = listOf("a"), backupTypes = types))
            // The selected but uninstalled "gone" is skipped by the runner, so its override must not count.
            add(RunTasksConfig(
                backupEnabled = true, selectedPackageNames = listOf("a", "gone"), backupTypes = types,
                appBackupTypes = mapOf("gone" to allBackupTypes)
            ))
            // Default, excluded and uninstalled overrides must not count; only the override of the included "b" does.
            add(RunTasksConfig(
                backupEnabled = true, selectAllApps = true, excludedPackageNames = listOf("c"), backupTypes = noAppTypes,
                appBackupTypes = mapOf("b" to types, "c" to allBackupTypes, "gone" to allBackupTypes)
            ))
            add(RunTasksConfig(
                systemAppsBackupEnabled = true, selectedSystemPackageNames = listOf("s1", "s2"), systemAppsBackupTypes = noAppTypes,
                systemAppBackupTypes = mapOf("s2" to types)
            ))
        }
        add(RunTasksConfig(backupEnabled = false, selectedPackageNames = listOf("a"), backupTypes = allBackupTypes))
        add(RunTasksConfig(systemAppsBackupEnabled = false, selectedSystemPackageNames = listOf("s1"), systemAppsBackupTypes = allBackupTypes))
        add(RunTasksConfig(customDirectories = listOf("/storage/emulated/0/DCIM"), excludedCustomDirectories = listOf("/storage/emulated/0/DCIM/x")))
        add(RunTasksConfig(softkeystoreIdentity = true))
        singleDeviceData.forEach { add(RunTasksConfig(deviceData = it)) }
    }

    private fun RunTasksConfig.runnerGate(access: AccessSnapshot) =
        toWorkRequest("repo").toBackupWorkRequest().missingAccess(access, installed)

    @Test
    fun `selected apps that are not installed add no access requirements`() {
        val apkOnly = BackupTypeSelection(
            apk = true, data = false, deviceProtectedData = false,
            permissions = false, specialAccess = false, accessibility = false, networkPolicy = false, ssaid = false
        )
        val config = RunTasksConfig(
            backupEnabled = true, selectedPackageNames = listOf("a", "gone"), backupTypes = apkOnly,
            appBackupTypes = mapOf("gone" to allBackupTypes)
        )
        val noRoot = AccessSnapshot(root = false, shizuku = false, allFilesAccess = true, sdk = 36)
        assertEquals(emptyList<MissingAccess>(), config.missingAccess(noRoot, installed))
        assertEquals(emptyList<MissingAccess>(), config.runnerGate(noRoot))
    }

    @Test
    fun `a selected app installed as a system app still adds access requirements`() {
        val dataOnly = BackupTypeSelection(
            apk = false, deviceProtectedData = false,
            permissions = false, specialAccess = false, accessibility = false, networkPolicy = false, ssaid = false
        )
        val config = RunTasksConfig(backupEnabled = true, selectedPackageNames = listOf("sys"), backupTypes = dataOnly)
        // With an explicit selection the callers pass every installed app, system apps included.
        val installedWithSystem = installed + "sys"
        val noRoot = AccessSnapshot(root = false, shizuku = false, allFilesAccess = true, sdk = 36)
        assertEquals(listOf(AccessItem.Data), config.missingAccess(noRoot, installedWithSystem).map { it.item })
        assertEquals(
            config.missingAccess(noRoot, installedWithSystem),
            config.toWorkRequest("repo").toBackupWorkRequest().missingAccess(noRoot, installedWithSystem)
        )
    }

    @Test
    fun `runner gate reports what the UI preflight reports and nothing after confirmed skips`() {
        parityConfigs.forEach { config ->
            snapshots.forEach { access ->
                val message = "$config\n$access"
                val uiMissing = config.missingAccess(access, installed)
                assertEquals(message, uiMissing, config.runnerGate(access))
                assertEquals(message, emptyList<MissingAccess>(), config.without(uiMissing, installed).runnerGate(access))
            }
        }
    }

    /**
     * Reflection over the declared properties, so a field that is added to the requests later fails here until it
     * is classified below, set to a non-default value in the fixture, and copied by [toBackupWorkRequest].
     */
    @Test
    fun `run tasks request reaches the backup runner with every backup field`() {
        val request = RunTasksWorkRequest(
            repositoryKey = "repo", backupEnabled = true, backupTypes = allBackupTypes,
            selectedPackageNames = listOf("a"), selectAllApps = true, excludedPackageNames = listOf("b"),
            appBackupTypes = mapOf("a" to noAppTypes), appExcludedPaths = mapOf("a" to listOf("/data/user/0/a/cache")),
            selectedSystemPackageNames = listOf("s1"), systemAppsBackupTypes = noAppTypes.copy(media = true),
            systemAppBackupTypes = mapOf("s1" to noAppTypes), systemAppExcludedPaths = mapOf("s1" to listOf("/data/user/0/s1/cache")),
            customDirectories = listOf("/storage/emulated/0/DCIM"), excludedCustomDirectories = listOf("/storage/emulated/0/DCIM/x"),
            excludedCustomPatterns = listOf(".stversions/", "*.img"),
            deviceData = everything, softkeystoreIdentity = true, backupTags = listOf("weekly"),
            unlockRepo = true, forgetSnapshots = true, pruneRepo = true, checkRepo = true, readData = true,
            keepLast = 1, keepDaily = 2, keepWeekly = 3, keepMonthly = 4, keepYearly = 5,
            presetName = "preset", scheduleName = "schedule", requireUnmeteredNetwork = true
        )
        val runTasksOnly = setOf(
            "backupEnabled", "unlockRepo", "forgetSnapshots", "pruneRepo", "checkRepo", "readData", "keepLast", "keepDaily",
            "keepWeekly", "keepMonthly", "keepYearly", "forgetAllHosts", "forgetHosts", "forgetTags", "forgetGroupByHost",
            "forgetGroupByTags", "presetName", "scheduleName", "trigger"
        )
        val backupFields = propertyNames(BackupWorkRequest::class.java)
        assertEquals(propertyNames(RunTasksWorkRequest::class.java) - runTasksOnly, backupFields)

        val defaults = BackupWorkRequest(repositoryKey = "", backupTypes = BackupTypeSelection(), selectedPackageNames = emptyList())
        val backup = request.toBackupWorkRequest()
        backupFields.forEach { name ->
            assertNotEquals("fixture must set $name", property(defaults, name), property(request, name))
            assertEquals(name, property(request, name), property(backup, name))
        }
    }

    private fun propertyNames(type: Class<*>) =
        type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }.mapTo(sortedSetOf()) { it.name }

    private fun property(owner: Any, name: String): Any? =
        owner.javaClass.getMethod("get" + name.replaceFirstChar { it.uppercase() }).invoke(owner)
}
