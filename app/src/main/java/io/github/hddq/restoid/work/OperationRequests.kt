package io.github.hddq.restoid.work

import io.github.hddq.restoid.data.OperationTrigger
import io.github.hddq.restoid.model.BackupTagRules
import io.github.hddq.restoid.model.trimForgetHosts
import kotlinx.serialization.Serializable

@Serializable
data class BackupTypeSelection(
    val apk: Boolean = true,
    val data: Boolean = true,
    val deviceProtectedData: Boolean = true,
    val noBackupData: Boolean = false,
    val externalData: Boolean = false,
    val obb: Boolean = false,
    val media: Boolean = false,
    val permissions: Boolean = true,
    val specialAccess: Boolean = true,
    val accessibility: Boolean = true,
    // Backwards compatibility: existing serialized presets/schedules omit this field and must not
    // suddenly require Root/Shizuku on rootless setups. New UI selections default to true via BackupTypes.
    val networkPolicy: Boolean = false,
    val ssaid: Boolean = true,
    // Off unless chosen: it needs the optional softkeystore module, and older saved selections lack it.
    val softwareKeys: Boolean = false
)

@Serializable
data class RestoreTypeSelection(
    val apk: Boolean = true,
    /** Without an APK, installs an app that is not on the device as archived (Android 15+). */
    val archivedApp: Boolean = true,
    val data: Boolean = true,
    val deviceProtectedData: Boolean = true,
    val noBackupData: Boolean = false,
    val externalData: Boolean = false,
    val obb: Boolean = false,
    val media: Boolean = false,
    val permissions: Boolean = true,
    val specialAccess: Boolean = true,
    val accessibility: Boolean = true,
    val networkPolicy: Boolean = true,
    val ssaid: Boolean = false,
    val softwareKeys: Boolean = false
)

fun BackupTypeSelection.anyEnabled() =
    apk || data || deviceProtectedData || externalData || obb || media || permissions || specialAccess || accessibility || networkPolicy || ssaid || softwareKeys

fun BackupTypeSelection.forSystemApp() =
    if (apk || ssaid || softwareKeys) copy(apk = false, ssaid = false, softwareKeys = false) else this

fun RestoreTypeSelection.anyEnabled() =
    apk || archivedApp || data || deviceProtectedData || externalData || obb || media || permissions || specialAccess || accessibility || networkPolicy || ssaid || softwareKeys

fun RestoreTypeSelection.forSystemApp() =
    if (apk || archivedApp || ssaid || softwareKeys) copy(apk = false, archivedApp = false, ssaid = false, softwareKeys = false) else this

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
    val wifiNetworks: Boolean = false,
    val wallpaper: Boolean = false
) {
    fun anyEnabled(): Boolean =
        contacts || callLogs || messages || calendar || healthConnect || androidSettings || wifiNetworks || wallpaper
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
    val wifiNetworks: Boolean = false,
    val wallpaper: Boolean = false
) {
    fun anyEnabled(): Boolean =
        contacts || callLogs || messages || calendar || healthConnect || androidSettings || wifiNetworks || wallpaper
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
    val selectedSystemPackageNames: List<String> = emptyList(),
    val systemAppsBackupTypes: BackupTypeSelection = BackupTypeSelection(apk = false, ssaid = false, softwareKeys = false),
    val systemAppBackupTypes: Map<String, BackupTypeSelection> = emptyMap(),
    val systemAppExcludedPaths: Map<String, List<String>> = emptyMap(),
    val customDirectories: List<String> = emptyList(),
    val excludedCustomDirectories: List<String> = emptyList(),
    val excludedCustomPatterns: List<String> = emptyList(),
    val deviceData: DeviceDataBackupSelection = DeviceDataBackupSelection(),
    val backupTags: List<String> = emptyList(),
    val requireUnmeteredNetwork: Boolean = false,
    val softkeystoreIdentity: Boolean = false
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
    val preserveCustomDirectoryPaths: Boolean = false,
    val deviceData: DeviceDataRestoreSelection = DeviceDataRestoreSelection(),
    val softkeystoreIdentity: Boolean = false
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
    val systemAppsBackupEnabled: Boolean = false,
    val systemAppsBackupTypes: BackupTypeSelection = BackupTypeSelection(apk = false, ssaid = false, softwareKeys = false),
    val selectedSystemPackageNames: List<String> = emptyList(),
    val systemAppBackupTypes: Map<String, BackupTypeSelection> = emptyMap(),
    val systemAppExcludedPaths: Map<String, List<String>> = emptyMap(),
    val customDirectories: List<String> = emptyList(),
    val excludedCustomDirectories: List<String> = emptyList(),
    val excludedCustomPatterns: List<String> = emptyList(),
    val deviceData: DeviceDataBackupSelection = DeviceDataBackupSelection(),
    val softkeystoreIdentity: Boolean = false,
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
    val selectedSystemPackageNames: List<String> = emptyList(),
    val systemAppsBackupTypes: BackupTypeSelection = BackupTypeSelection(apk = false, ssaid = false, softwareKeys = false),
    val systemAppBackupTypes: Map<String, BackupTypeSelection> = emptyMap(),
    val systemAppExcludedPaths: Map<String, List<String>> = emptyMap(),
    val customDirectories: List<String> = emptyList(),
    val excludedCustomDirectories: List<String> = emptyList(),
    val excludedCustomPatterns: List<String> = emptyList(),
    val deviceData: DeviceDataBackupSelection = DeviceDataBackupSelection(),
    val softkeystoreIdentity: Boolean = false,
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
    val requireUnmeteredNetwork: Boolean = false,
    val trigger: OperationTrigger = OperationTrigger.MANUAL
)

fun RunTasksConfig.toWorkRequest(
    repositoryKey: String,
    presetName: String? = null,
    scheduleName: String? = null,
    requireUnmeteredNetwork: Boolean = false,
    trigger: OperationTrigger = OperationTrigger.MANUAL
): RunTasksWorkRequest {
    val backupAppsEnabled = backupEnabled
    val effectiveSelectAllApps = backupAppsEnabled && selectAllApps
    val systemAppsEnabled = systemAppsBackupEnabled && selectedSystemPackageNames.isNotEmpty()
    val hasCustomDirectories = customDirectories.isNotEmpty()
    val hasDeviceData = deviceData.anyEnabled()
    val normalizedForgetHosts = if (forgetAllHosts) {
        emptyList()
    } else {
        trimForgetHosts(forgetHosts)
    }
    return RunTasksWorkRequest(
        repositoryKey = repositoryKey,
        backupEnabled = backupAppsEnabled || systemAppsEnabled || hasCustomDirectories || hasDeviceData || softkeystoreIdentity,
        backupTypes = backupTypes,
        selectedPackageNames = if (backupAppsEnabled && !effectiveSelectAllApps) selectedPackageNames else emptyList(),
        selectAllApps = effectiveSelectAllApps,
        excludedPackageNames = if (effectiveSelectAllApps) excludedPackageNames.distinct() else emptyList(),
        appBackupTypes = if (backupAppsEnabled) appBackupTypes else emptyMap(),
        appExcludedPaths = if (backupAppsEnabled) appExcludedPaths else emptyMap(),
        selectedSystemPackageNames = if (systemAppsEnabled) selectedSystemPackageNames.distinct() else emptyList(),
        systemAppsBackupTypes = systemAppsBackupTypes.forSystemApp(),
        systemAppBackupTypes = if (systemAppsEnabled) {
            systemAppBackupTypes.mapValues { it.value.forSystemApp() }
        } else {
            emptyMap()
        },
        systemAppExcludedPaths = if (systemAppsEnabled) systemAppExcludedPaths else emptyMap(),
        customDirectories = customDirectories,
        excludedCustomDirectories = excludedCustomDirectories,
        excludedCustomPatterns = excludedCustomPatterns,
        deviceData = deviceData,
        softkeystoreIdentity = softkeystoreIdentity,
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
        requireUnmeteredNetwork = requireUnmeteredNetwork,
        trigger = trigger
    )
}

/**
 * Backup types of the apps a backup actually targets: with "all apps" the installed apps that are not excluded,
 * otherwise the selected packages that are installed, so unused defaults and overrides of untargeted or uninstalled
 * apps are ignored. Selected packages that are not installed are skipped and reported by the backup runner.
 */
internal fun selectedAppBackupTypes(
    selectAllApps: Boolean,
    selectedPackageNames: List<String>,
    excludedPackageNames: List<String>,
    installedPackageNames: List<String>,
    backupTypes: BackupTypeSelection,
    appBackupTypes: Map<String, BackupTypeSelection>,
    selectedSystemPackageNames: List<String> = emptyList(),
    systemAppsBackupTypes: BackupTypeSelection = BackupTypeSelection(apk = false),
    systemAppBackupTypes: Map<String, BackupTypeSelection> = emptyMap()
): List<BackupTypeSelection> {
    val installed = installedPackageNames.toSet()
    val targets = if (selectAllApps) {
        installedPackageNames - excludedPackageNames.toSet()
    } else {
        selectedPackageNames.filter { it in installed }
    }
    val userTypes = targets.map { appBackupTypes[it] ?: backupTypes }
    val systemTypes = selectedSystemPackageNames.map {
        (systemAppBackupTypes[it] ?: systemAppsBackupTypes).forSystemApp()
    }
    return userTypes + systemTypes
}
