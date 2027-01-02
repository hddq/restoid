package io.github.hddq.restoid.ui.shared

import io.github.hddq.restoid.data.ForgetDryRunResult
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.model.CalendarInfo
import io.github.hddq.restoid.model.ContactAccountInfo
import io.github.hddq.restoid.model.CustomDirectory
import io.github.hddq.restoid.model.ExcludePattern
import io.github.hddq.restoid.model.MaintenanceConfig
import io.github.hddq.restoid.util.DeviceUtils
import io.github.hddq.restoid.util.StorageUtils
import io.github.hddq.restoid.work.ExclusionConflict
import io.github.hddq.restoid.work.anyEnabled
import io.github.hddq.restoid.work.forSystemApp

enum class BackupSelectionFilter {
    SELECTED,
    NOT_SELECTED
}

data class BackupAppFilter(
    val selection: BackupSelectionFilter? = null,
    val customSettingsOnly: Boolean = false
) {
    val isActive: Boolean
        get() = selection != null || customSettingsOnly

    fun toggleSelection(value: BackupSelectionFilter): BackupAppFilter {
        val nextSelection = if (selection == value) null else value
        return copy(selection = nextSelection)
    }

    fun toggleCustomSettingsOnly(): BackupAppFilter {
        return copy(customSettingsOnly = !customSettingsOnly)
    }
}

internal fun filterBackupApps(
    apps: List<AppInfo>,
    filter: BackupAppFilter,
    appBackupTypes: Map<String, BackupTypes>,
    defaultBackupTypes: BackupTypes,
    appExcludedPaths: Map<String, List<CustomDirectory>>
): List<AppInfo> {
    if (!filter.isActive) return apps
    return apps.filter { app ->
        val matchesSelection = when (filter.selection) {
            null -> true
            BackupSelectionFilter.SELECTED -> app.isSelected
            BackupSelectionFilter.NOT_SELECTED -> !app.isSelected
        }
        val customTypes = appBackupTypes[app.packageName]
        val hasCustomSettings = (customTypes != null && customTypes != defaultBackupTypes) ||
            !appExcludedPaths[app.packageName].isNullOrEmpty()
        val matchesCustomSettings = !filter.customSettingsOnly || hasCustomSettings
        matchesSelection && matchesCustomSettings
    }
}

internal fun toggleBackupAppsSelectionInState(
    state: TaskConfigEditorState,
    targetPackageNames: Set<String>? = null
): TaskConfigEditorState {
    val targetApps = if (targetPackageNames == null) {
        state.apps
    } else {
        state.apps.filter { it.packageName in targetPackageNames }
    }
    if (targetApps.isEmpty()) return state
    val shouldSelectAll = targetApps.any { !it.isSelected }
    val targetPackages = targetApps.mapTo(mutableSetOf()) { it.packageName }
    val updatedApps = state.apps.map { app ->
        if (app.packageName in targetPackages) app.copy(isSelected = shouldSelectAll) else app
    }
    val updatedExcluded = if (state.selectAllApps) {
        if (targetPackageNames == null) {
            if (shouldSelectAll) emptySet() else state.excludedPackageNames + targetPackages
        } else {
            if (shouldSelectAll) state.excludedPackageNames - targetPackages else state.excludedPackageNames + targetPackages
        }
    } else {
        emptySet()
    }
    return state.copy(
        apps = updatedApps,
        excludedPackageNames = updatedExcluded,
        // Toggled apps now keep their choice in [apps]; deselecting every app also drops the ones not installed right now.
        pendingSelectedPackages = if (targetPackageNames == null && !shouldSelectAll) emptySet() else state.pendingSelectedPackages - targetPackages,
        appBackupTypes = buildMap(state.appBackupTypes.size + targetApps.size) {
            putAll(state.appBackupTypes)
            for (app in targetApps) {
                putIfAbsent(app.packageName, state.backupTypes)
            }
        }
    )
}

internal fun setSelectedBackupAppsTypesInState(
    state: TaskConfigEditorState,
    backupTypes: BackupTypes,
    targetPackageNames: Set<String>? = null
): TaskConfigEditorState {
    // Without a filter the change applies to every selected app, including ones that are not installed right now.
    val selectedPackageNames = if (targetPackageNames == null) {
        state.effectiveSelectedPackageNames()
    } else {
        state.apps.filter { it.isSelected && it.packageName in targetPackageNames }.map { it.packageName }
    }
    return state.copy(
        backupTypes = if (targetPackageNames == null) backupTypes else state.backupTypes,
        appBackupTypes = state.appBackupTypes + selectedPackageNames.associateWith { backupTypes }
    )
}

data class TaskConfigEditorState(
    val apps: List<AppInfo> = emptyList(),
    val isLoadingApps: Boolean = false,
    val appSortOrder: AppSortOrder = AppSortOrder.NAME_ASCENDING,
    val appFilter: BackupAppFilter = BackupAppFilter(),
    val backupEnabled: Boolean = false,
    val selectAllApps: Boolean = false,
    val excludedPackageNames: Set<String> = emptySet(),
    /** Packages explicitly selected by the loaded config; ones that are not installed right now are kept on save. */
    val pendingSelectedPackages: Set<String> = emptySet(),
    val backupTypes: BackupTypes = BackupTypes(),
    val appBackupTypes: Map<String, BackupTypes> = emptyMap(),
    val appExcludedPaths: Map<String, List<CustomDirectory>> = emptyMap(),
    val systemApps: List<AppInfo> = emptyList(),
    val isLoadingSystemApps: Boolean = false,
    val hasLoadedSystemApps: Boolean = false,
    val showAllSystemPackages: Boolean = false,
    val systemAppSortOrder: AppSortOrder = AppSortOrder.NAME_ASCENDING,
    val systemAppFilter: BackupAppFilter = BackupAppFilter(),
    val systemAppsBackupEnabled: Boolean = false,
    val systemAppsBackupTypes: BackupTypes = BackupTypes(apk = false, ssaid = false, softwareKeys = false),
    val systemAppBackupTypes: Map<String, BackupTypes> = emptyMap(),
    val systemAppExcludedPaths: Map<String, List<CustomDirectory>> = emptyMap(),
    val pendingSelectedSystemPackages: Set<String> = emptySet(),
    val maintenance: MaintenanceConfig = MaintenanceConfig(),
    val customDirectoriesBackupEnabled: Boolean = false,
    val softkeystoreIdentityBackupEnabled: Boolean = false,
    val deviceDataBackupEnabled: Boolean = false,
    val contactsBackupEnabled: Boolean = false,
    val selectAllContactAccounts: Boolean = true,
    val selectedContactAccountKeys: Set<String> = emptySet(),
    val availableContactAccounts: List<ContactAccountInfo> = emptyList(),
    val isLoadingContactAccounts: Boolean = false,
    val callLogsBackupEnabled: Boolean = false,
    val messagesBackupEnabled: Boolean = false,
    val messagesIncludeMms: Boolean = true,
    val calendarBackupEnabled: Boolean = false,
    val selectAllCalendars: Boolean = true,
    val selectedCalendarKeys: Set<String> = emptySet(),
    val availableCalendars: List<CalendarInfo> = emptyList(),
    val isLoadingCalendars: Boolean = false,
    val healthConnectBackupEnabled: Boolean = false,
    val androidSettingsBackupEnabled: Boolean = false,
    val wifiNetworksBackupEnabled: Boolean = false,
    val wallpaperBackupEnabled: Boolean = false,
    val customDirectories: List<CustomDirectory> = emptyList(),
    val excludedCustomDirectories: List<CustomDirectory> = emptyList(),
    val excludedCustomPatterns: List<ExcludePattern> = emptyList(),
    val exclusionConflicts: List<ExclusionConflict> = emptyList(),
    val availableForgetHosts: List<ForgetHostOption> = emptyList(),
    val areRepoSnapshotsLoaded: Boolean = false,
    val isLoadingForgetHosts: Boolean = false,
    val forgetHostsError: String? = null,
    val isRunningForgetDryRun: Boolean = false,
    val forgetDryRunResult: ForgetDryRunResult? = null,
    val forgetDryRunError: String? = null,
    val backupTags: List<String> = emptyList(),
    val availableTags: List<BackupTag> = emptyList()
)

internal fun TaskConfigEditorState.hasAnyDeviceDataEnabled(): Boolean =
    (contactsBackupEnabled && (selectAllContactAccounts || selectedContactAccountKeys.isNotEmpty())) ||
        callLogsBackupEnabled ||
        messagesBackupEnabled ||
        (calendarBackupEnabled && (selectAllCalendars || selectedCalendarKeys.isNotEmpty())) ||
        healthConnectBackupEnabled ||
        androidSettingsBackupEnabled ||
        wifiNetworksBackupEnabled ||
        wallpaperBackupEnabled

internal fun TaskConfigEditorState.hasSelectedCustomDirectoryOrExclusion(): Boolean =
    customDirectories.any { it.isSelected } ||
        excludedCustomDirectories.any { it.isSelected } ||
        excludedCustomPatterns.any { it.isSelected }

internal fun MaintenanceConfig.hasValidForgetSelection(): Boolean =
    (keepLast > 0 || keepDaily > 0 || keepWeekly > 0 || keepMonthly > 0 || keepYearly > 0) &&
        (forgetAllHosts || forgetHosts.isNotEmpty())

internal fun TaskConfigEditorState.effectiveSelectedSystemPackageNames(): Set<String> =
    if (hasLoadedSystemApps) {
        val loadedPackages = systemApps.mapTo(mutableSetOf()) { it.packageName }
        val preservedNotLoaded = pendingSelectedSystemPackages.filterNotTo(mutableSetOf()) { it in loadedPackages }
        systemApps.filter { it.isSelected }.mapTo(preservedNotLoaded) { it.packageName }
    } else {
        pendingSelectedSystemPackages
    }

internal fun TaskConfigEditorState.effectiveSelectedPackageNames(): Set<String> {
    val installedPackages = apps.mapTo(mutableSetOf()) { it.packageName }
    val preservedNotInstalled = pendingSelectedPackages.filterNotTo(mutableSetOf()) { it in installedPackages }
    return apps.filter { it.isSelected }.mapTo(preservedNotInstalled) { it.packageName }
}

internal fun TaskConfigEditorState.hasEffectiveSystemAppBackupSelection(): Boolean {
    val selectedPackages = effectiveSelectedSystemPackageNames()
    return selectedPackages.any { pkg ->
        (systemAppBackupTypes[pkg] ?: systemAppsBackupTypes).forSystemApp().anyEnabled()
    }
}

internal fun TaskConfigEditorState.hasEffectiveAppBackupSelection(): Boolean {
    val hasSelectedAppWithType = apps.any { app ->
        app.isSelected && (appBackupTypes[app.packageName] ?: backupTypes).anyEnabled()
    }
    if (hasSelectedAppWithType) return true
    val installedPackages = apps.mapTo(mutableSetOf()) { it.packageName }
    if (!selectAllApps) {
        return pendingSelectedPackages.any { pkg ->
            pkg !in installedPackages && (appBackupTypes[pkg] ?: backupTypes).anyEnabled()
        }
    }
    if (backupTypes.anyEnabled()) return true
    return appBackupTypes.any { (pkg, types) ->
        pkg !in installedPackages && pkg !in excludedPackageNames && types.anyEnabled()
    }
}

internal fun isPathWithinAppRoots(
    path: String,
    packageName: String,
    userId: Int = runCatching { DeviceUtils.currentUserId() }.getOrDefault(0)
): Boolean {
    val normalized = (StorageUtils.resolveCustomDirectoryPath(path) ?: path).trimEnd('/')
    if (normalized.isEmpty()) return false
    val allowedRoots = listOf(
        "/data/user/$userId/$packageName",
        "/data/user_de/$userId/$packageName",
        "/storage/emulated/$userId/Android/data/$packageName",
        "/storage/emulated/$userId/Android/obb/$packageName",
        "/storage/emulated/$userId/Android/media/$packageName"
    )
    return allowedRoots.any { root -> normalized == root || normalized.startsWith("$root/") }
}

internal fun resolveEditorAppBackupTypes(
    apps: List<AppInfo>,
    defaultBackupTypes: BackupTypes,
    existingBackupTypes: Map<String, BackupTypes>,
    excludedPackageNames: Set<String>
): Map<String, BackupTypes> {
    if (apps.isEmpty()) return existingBackupTypes
    val installedPackages = apps.mapTo(mutableSetOf()) { it.packageName }
    val installedTypes = apps.associate { app ->
        app.packageName to (existingBackupTypes[app.packageName] ?: defaultBackupTypes)
    }
    val preservedUninstalledOverrides = existingBackupTypes.filter { (pkg, types) ->
        pkg !in installedPackages &&
            pkg !in excludedPackageNames &&
            types != defaultBackupTypes
    }
    return preservedUninstalledOverrides + installedTypes
}
