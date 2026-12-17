package io.github.hddq.restoid.work

import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.BackupTagRules
import kotlinx.serialization.Serializable

@Serializable
data class BackupTypeSelection(
    val apk: Boolean = true,
    val data: Boolean = true,
    val deviceProtectedData: Boolean = true,
    val externalData: Boolean = false,
    val obb: Boolean = false,
    val media: Boolean = false,
    val permissions: Boolean = true,
    val specialAccess: Boolean = true,
    val accessibility: Boolean = true,
    val ssaid: Boolean = true
)

@Serializable
data class RestoreTypeSelection(
    val apk: Boolean = true,
    val data: Boolean = true,
    val deviceProtectedData: Boolean = true,
    val externalData: Boolean = false,
    val obb: Boolean = false,
    val media: Boolean = false,
    val permissions: Boolean = true,
    val specialAccess: Boolean = true,
    val accessibility: Boolean = true,
    val ssaid: Boolean = false
)

/**
 * Types reachable without root: APKs, OBBs through the ext_obb_rw group granted with "Install unknown apps",
 * runtime permissions through PackageManager, and special access and accessibility through Shizuku.
 */
fun BackupTypeSelection.withoutRoot(hasShizuku: Boolean, hasObbAccess: Boolean) = BackupTypeSelection(
    apk = apk, data = false, deviceProtectedData = false, obb = obb && hasObbAccess, permissions = permissions,
    specialAccess = specialAccess && hasShizuku, accessibility = accessibility && hasShizuku, ssaid = false
)

/** Without root, OBBs are copied with "Install unknown apps" access and the rest goes through Shizuku. */
fun RestoreTypeSelection.withoutRoot(hasShizuku: Boolean, hasObbAccess: Boolean) = RestoreTypeSelection(
    apk = apk && hasShizuku, data = false, deviceProtectedData = false, obb = obb && hasObbAccess,
    permissions = permissions && hasShizuku, specialAccess = specialAccess && hasShizuku,
    accessibility = accessibility && hasShizuku, ssaid = false
)

fun BackupTypeSelection.anyEnabled() =
    apk || data || deviceProtectedData || externalData || obb || media || permissions || specialAccess || accessibility || ssaid

fun RestoreTypeSelection.anyEnabled() =
    apk || data || deviceProtectedData || externalData || obb || media || permissions || specialAccess || accessibility || ssaid

@Serializable
data class DeviceDataBackupSelection(
    val contacts: Boolean = false,
    val selectAllContactAccounts: Boolean = true,
    val selectedContactAccountKeys: Set<String> = emptySet(),
    val callLogs: Boolean = false,
    val messages: Boolean = false,
    val includeMms: Boolean = true,
    val calendar: Boolean = false,
    val selectAllCalendars: Boolean = true,
    val selectedCalendarKeys: Set<String> = emptySet(),
    val healthConnect: Boolean = false,
    val androidSettings: Boolean = false,
    val wifiNetworks: Boolean = false
) {
    fun anyEnabled(): Boolean =
        contacts || callLogs || messages || calendar || healthConnect || androidSettings || wifiNetworks
}

@Serializable
data class DeviceDataRestoreSelection(
    val contacts: Boolean = false,
    // Backwards compatibility: older serialized restore requests omit these fields and expect all accounts/calendars to be restored.
    val selectAllContactAccounts: Boolean = true,
    val selectedContactAccountKeys: Set<String> = emptySet(),
    val callLogs: Boolean = false,
    val messages: Boolean = false,
    val includeMms: Boolean = true,
    val calendar: Boolean = false,
    // Backwards compatibility: older serialized restore requests omit these fields and expect all calendars to be restored.
    val selectAllCalendars: Boolean = true,
    val selectedCalendarKeys: Set<String> = emptySet(),
    val healthConnect: Boolean = false,
    val androidSettings: Boolean = false,
    val wifiNetworks: Boolean = false
) {
    fun anyEnabled(): Boolean =
        contacts || callLogs || messages || calendar || healthConnect || androidSettings || wifiNetworks
}

@Serializable
data class RestoreAppSelection(
    val packageName: String,
    val appName: String
)

@Serializable
data class BackupWorkRequest(
    val repositoryKey: String,
    val backupTypes: BackupTypeSelection,
    val selectedPackageNames: List<String>,
    val selectAllApps: Boolean = false,
    val excludedPackageNames: List<String> = emptyList(),
    val appBackupTypes: Map<String, BackupTypeSelection> = emptyMap(),
    val appExcludedPaths: Map<String, List<String>> = emptyMap(),
    val customDirectories: List<String> = emptyList(),
    val excludedCustomDirectories: List<String> = emptyList(),
    val deviceData: DeviceDataBackupSelection = DeviceDataBackupSelection(),
    val backupTags: List<String> = emptyList(),
    val requireUnmeteredNetwork: Boolean = false
)

@Serializable
data class RestoreWorkRequest(
    val repositoryKey: String,
    val snapshotId: String,
    val restoreTypes: RestoreTypeSelection,
    val allowDowngrade: Boolean,
    val restoreInstallSource: Boolean = true,
    val selectedApps: List<RestoreAppSelection>,
    val appRestoreTypes: Map<String, RestoreTypeSelection> = emptyMap(),
    val selectedCustomDirectories: List<String> = emptyList(),
    val customDirectoryDestinations: Map<String, String> = emptyMap(),
    val deviceData: DeviceDataRestoreSelection = DeviceDataRestoreSelection()
)

@Serializable
data class MaintenanceWorkRequest(
    val repositoryKey: String,
    val checkRepo: Boolean,
    val pruneRepo: Boolean,
    val unlockRepo: Boolean,
    val readData: Boolean,
    val forgetSnapshots: Boolean,
    val keepLast: Int,
    val keepDaily: Int,
    val keepWeekly: Int,
    val keepMonthly: Int,
    val keepYearly: Int = 0,
    val forgetAllHosts: Boolean = true,
    val forgetHosts: List<String> = emptyList(),
    val forgetTags: List<String> = emptyList(),
    val forgetGroupByHost: Boolean = true,
    val forgetGroupByTags: Boolean = true
)

@Serializable
data class RunTasksConfig(
    val backupEnabled: Boolean = false,
    val backupTypes: BackupTypeSelection = BackupTypeSelection(),
    val selectedPackageNames: List<String> = emptyList(),
    val selectAllApps: Boolean = false,
    val excludedPackageNames: List<String> = emptyList(),
    val appBackupTypes: Map<String, BackupTypeSelection> = emptyMap(),
    val appExcludedPaths: Map<String, List<String>> = emptyMap(),
    val customDirectories: List<String> = emptyList(),
    val excludedCustomDirectories: List<String> = emptyList(),
    val deviceData: DeviceDataBackupSelection = DeviceDataBackupSelection(),
    val backupTags: List<String> = emptyList(),
    val unlockRepo: Boolean = false,
    val forgetSnapshots: Boolean = false,
    val pruneRepo: Boolean = false,
    val checkRepo: Boolean = false,
    val readData: Boolean = false,
    val keepLast: Int = 0,
    val keepDaily: Int = 0,
    val keepWeekly: Int = 0,
    val keepMonthly: Int = 0,
    val keepYearly: Int = 0,
    val forgetAllHosts: Boolean = true,
    val forgetHosts: List<String> = emptyList(),
    val forgetTags: List<String> = emptyList(),
    val forgetGroupByHost: Boolean = true,
    val forgetGroupByTags: Boolean = true
)

@Serializable
data class RunTasksWorkRequest(
    val repositoryKey: String,
    val backupEnabled: Boolean,
    val backupTypes: BackupTypeSelection,
    val selectedPackageNames: List<String>,
    val selectAllApps: Boolean = false,
    val excludedPackageNames: List<String> = emptyList(),
    val appBackupTypes: Map<String, BackupTypeSelection> = emptyMap(),
    val appExcludedPaths: Map<String, List<String>> = emptyMap(),
    val customDirectories: List<String> = emptyList(),
    val excludedCustomDirectories: List<String> = emptyList(),
    val deviceData: DeviceDataBackupSelection = DeviceDataBackupSelection(),
    val backupTags: List<String> = emptyList(),
    val unlockRepo: Boolean,
    val forgetSnapshots: Boolean,
    val pruneRepo: Boolean,
    val checkRepo: Boolean,
    val readData: Boolean,
    val keepLast: Int,
    val keepDaily: Int,
    val keepWeekly: Int,
    val keepMonthly: Int,
    val keepYearly: Int = 0,
    val forgetAllHosts: Boolean = true,
    val forgetHosts: List<String> = emptyList(),
    val forgetTags: List<String> = emptyList(),
    val forgetGroupByHost: Boolean = true,
    val forgetGroupByTags: Boolean = true,
    val presetName: String? = null,
    val scheduleName: String? = null,
    val requireUnmeteredNetwork: Boolean = false
)

fun RunTasksConfig.toWorkRequest(
    repositoryKey: String,
    presetName: String? = null,
    scheduleName: String? = null,
    requireUnmeteredNetwork: Boolean = false
): RunTasksWorkRequest {
    val backupAppsEnabled = backupEnabled
    val effectiveSelectAllApps = backupAppsEnabled && selectAllApps
    val hasCustomDirectories = customDirectories.isNotEmpty()
    val hasDeviceData = deviceData.anyEnabled()
    val normalizedForgetHosts = if (forgetAllHosts) {
        emptyList()
    } else {
        forgetHosts.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
    return RunTasksWorkRequest(
        repositoryKey = repositoryKey,
        backupEnabled = backupAppsEnabled || hasCustomDirectories || hasDeviceData,
        backupTypes = backupTypes,
        selectedPackageNames = if (backupAppsEnabled && !effectiveSelectAllApps) selectedPackageNames else emptyList(),
        selectAllApps = effectiveSelectAllApps,
        excludedPackageNames = if (effectiveSelectAllApps) excludedPackageNames.distinct() else emptyList(),
        appBackupTypes = if (backupAppsEnabled) appBackupTypes else emptyMap(),
        appExcludedPaths = if (backupAppsEnabled) appExcludedPaths else emptyMap(),
        customDirectories = customDirectories,
        excludedCustomDirectories = excludedCustomDirectories,
        deviceData = deviceData,
        backupTags = BackupTagRules.sanitizeBackupTags(backupTags),
        unlockRepo = unlockRepo,
        forgetSnapshots = forgetSnapshots,
        pruneRepo = pruneRepo,
        checkRepo = checkRepo,
        readData = readData,
        keepLast = keepLast,
        keepDaily = keepDaily,
        keepWeekly = keepWeekly,
        keepMonthly = keepMonthly,
        keepYearly = keepYearly,
        forgetAllHosts = forgetAllHosts,
        forgetHosts = normalizedForgetHosts,
        forgetTags = BackupTagRules.sanitizeBackupTags(forgetTags),
        forgetGroupByHost = forgetGroupByHost,
        forgetGroupByTags = forgetGroupByTags,
        presetName = presetName,
        scheduleName = scheduleName,
        requireUnmeteredNetwork = requireUnmeteredNetwork
    )
}

/**
 * Backup types of the apps a backup actually targets: with "all apps" the installed apps that are not excluded,
 * otherwise the selected packages, so unused defaults and overrides of untargeted or uninstalled apps are ignored.
 */
internal fun selectedAppBackupTypes(
    selectAllApps: Boolean,
    selectedPackageNames: List<String>,
    excludedPackageNames: List<String>,
    installedPackageNames: List<String>,
    backupTypes: BackupTypeSelection,
    appBackupTypes: Map<String, BackupTypeSelection>
): List<BackupTypeSelection> {
    val targets = if (selectAllApps) installedPackageNames - excludedPackageNames.toSet() else selectedPackageNames
    return targets.map { appBackupTypes[it] ?: backupTypes }
}

private fun BackupTypeSelection.typeLabels(): Set<Int> = typeLabels(
    apk, data, deviceProtectedData, externalData, obb, media, permissions, specialAccess, accessibility, ssaid
)

private fun RestoreTypeSelection.typeLabels(): Set<Int> = typeLabels(
    apk, data, deviceProtectedData, externalData, obb, media, permissions, specialAccess, accessibility, ssaid
)

private fun typeLabels(vararg on: Boolean): Set<Int> = listOf(
    R.string.backup_type_apk, R.string.backup_type_data, R.string.backup_type_device_protected_data,
    R.string.backup_type_external_data, R.string.backup_type_obb_data, R.string.backup_type_media_data,
    R.string.backup_type_permissions, R.string.backup_type_special_access, R.string.backup_type_accessibility,
    R.string.backup_type_ssaid
).filterIndexedTo(LinkedHashSet()) { index, _ -> on[index] }

/** A type the selected apps have on but cannot run without root, as (type label, reason) string resources. */
internal data class SkippedAppType(val labelRes: Int, val reasonRes: Int)

private fun skippedAppTypes(apps: List<Triple<Set<Int>, Set<Int>, Set<Int>>>): List<SkippedAppType> =
    apps.flatMap { (on, runnable, runnableWithAccess) ->
        (on - runnable).map { label ->
            val reason = when {
                label !in runnableWithAccess -> R.string.device_data_health_connect_root_required
                label == R.string.backup_type_obb_data -> R.string.obb_install_access_required
                else -> R.string.device_data_privileged_access_required
            }
            SkippedAppType(label, reason)
        }
    }.distinct()

/** Backup types that [selected] apps have on but that are dropped without root. */
internal fun skippedBackupTypes(selected: List<BackupTypeSelection>, hasShizuku: Boolean, hasObbAccess: Boolean) =
    skippedAppTypes(selected.map {
        Triple(it.typeLabels(), it.withoutRoot(hasShizuku, hasObbAccess).typeLabels(), it.withoutRoot(true, true).typeLabels())
    })

/** Restore types that [selected] apps have on but that are dropped without root. */
internal fun skippedRestoreTypes(selected: List<RestoreTypeSelection>, hasShizuku: Boolean, hasObbAccess: Boolean) =
    skippedAppTypes(selected.map {
        Triple(it.typeLabels(), it.withoutRoot(hasShizuku, hasObbAccess).typeLabels(), it.withoutRoot(true, true).typeLabels())
    })
