package io.github.hddq.restoid.ui.shared

import android.app.Application
import android.content.Context
import android.widget.Toast
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AppInfoRepository
import io.github.hddq.restoid.data.CalendarBackupRepository
import io.github.hddq.restoid.data.ContactsBackupRepository
import io.github.hddq.restoid.data.ForgetDryRunResult
import io.github.hddq.restoid.data.KeystoreScanner
import io.github.hddq.restoid.data.Softkeystore
import io.github.hddq.restoid.data.PreferencesRepository
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.ResticBinaryManager
import io.github.hddq.restoid.data.ResticRepository
import io.github.hddq.restoid.data.RootRepository
import io.github.hddq.restoid.data.TagRepository
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.model.BackupTagRules
import io.github.hddq.restoid.model.CalendarInfo
import io.github.hddq.restoid.model.ContactAccountInfo
import io.github.hddq.restoid.model.CustomDirectory
import io.github.hddq.restoid.model.MaintenanceConfig
import io.github.hddq.restoid.util.DeviceUtils
import io.github.hddq.restoid.util.StorageUtils
import io.github.hddq.restoid.work.BackupWorkRequest
import io.github.hddq.restoid.work.DeviceDataBackupSelection
import io.github.hddq.restoid.work.ExclusionConflict
import io.github.hddq.restoid.work.RunTasksConfig
import io.github.hddq.restoid.work.findConflictingExclusions
import io.github.hddq.restoid.work.AccessSnapshot
import io.github.hddq.restoid.work.missingAccess
import io.github.hddq.restoid.work.without
import io.github.hddq.restoid.work.anyEnabled
import io.github.hddq.restoid.work.forSystemApp
import io.github.hddq.restoid.work.resolveExclusionPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val selectedPackageNames = state.apps
        .filter { app ->
            app.isSelected &&
                (targetPackageNames == null || app.packageName in targetPackageNames)
        }
        .map { it.packageName }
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
    customDirectories.any { it.isSelected } || excludedCustomDirectories.any { it.isSelected }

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
    if (!selectAllApps) return false
    if (backupTypes.anyEnabled()) return true
    val installedPackages = apps.mapTo(mutableSetOf()) { it.packageName }
    return appBackupTypes.any { (pkg, types) ->
        pkg !in installedPackages && pkg !in excludedPackageNames && types.anyEnabled()
    }
}

data class SkippedTaskItem(
    val itemLabel: String,
    val reason: String
)

data class TaskExecutionPreflight(
    val blockedItems: List<SkippedTaskItem>,
    val filteredConfig: RunTasksConfig,
    val hasRunnableTasks: Boolean
)

fun inspectTaskExecutionPermissions(
    config: RunTasksConfig,
    access: AccessSnapshot,
    installedPackageNames: List<String>,
    stringFor: (Int) -> String
): TaskExecutionPreflight {
    val missing = config.missingAccess(access, installedPackageNames)
    val filteredConfig = config.without(missing, installedPackageNames)
    val hasRunnableTasks = filteredConfig.backupEnabled ||
        filteredConfig.systemAppsBackupEnabled ||
        filteredConfig.softkeystoreIdentity ||
        filteredConfig.customDirectories.isNotEmpty() ||
        filteredConfig.deviceData.anyEnabled() ||
        filteredConfig.unlockRepo ||
        filteredConfig.forgetSnapshots ||
        filteredConfig.pruneRepo ||
        filteredConfig.checkRepo

    return TaskExecutionPreflight(
        blockedItems = missing.map { SkippedTaskItem(stringFor(it.item.labelRes), stringFor(it.reasonRes)) },
        filteredConfig = filteredConfig,
        hasRunnableTasks = hasRunnableTasks
    )
}

fun TaskConfigEditorState.toRunTasksConfig(): RunTasksConfig {
    val actualBackupEnabled = backupEnabled
    val effectiveSelectAllApps = actualBackupEnabled && selectAllApps
    val selectedApps = apps.filter { it.isSelected }
    val defaultSelection = backupTypes.toSelection()
    val effectiveExcluded = if (effectiveSelectAllApps) {
        if (apps.isNotEmpty()) {
            val installedPackages = apps.mapTo(mutableSetOf()) { it.packageName }
            val preservedUninstalled = excludedPackageNames.filterNot { it in installedPackages }
            val excludedInstalled = apps.filterNot { it.isSelected }.map { it.packageName }
            (excludedInstalled + preservedUninstalled).distinct().sorted()
        } else {
            excludedPackageNames.distinct().sorted()
        }
    } else {
        emptyList()
    }
    val selectedAppTypes = when {
        !actualBackupEnabled -> emptyMap()
        effectiveSelectAllApps -> {
            val excludedSet = effectiveExcluded.toSet()
            val source = if (apps.isNotEmpty()) {
                val installedPackages = apps.mapTo(mutableSetOf()) { it.packageName }
                val preservedUninstalled = appBackupTypes
                    .filterKeys { it !in installedPackages && it !in excludedSet }
                    .mapValues { it.value.toSelection() }
                val selectedInstalled = selectedApps.associate { app ->
                    app.packageName to (appBackupTypes[app.packageName] ?: backupTypes).toSelection()
                }
                preservedUninstalled + selectedInstalled
            } else {
                appBackupTypes
                    .filterKeys { it !in excludedSet }
                    .mapValues { it.value.toSelection() }
            }
            source.filterValues { it != defaultSelection }
        }
        else -> {
            selectedApps.associate { app ->
                app.packageName to (appBackupTypes[app.packageName] ?: backupTypes).toSelection()
            }
        }
    }
    val selectedAppExcludedPaths = if (actualBackupEnabled) {
        appExcludedPaths
            .mapValues { (_, entries) -> entries.filter { it.isSelected }.map { it.uri } }
            .filterValues { it.isNotEmpty() }
    } else {
        emptyMap()
    }
    val actualSystemAppsEnabled = systemAppsBackupEnabled
    val selectedSystemPackages = if (actualSystemAppsEnabled) {
        effectiveSelectedSystemPackageNames().sorted()
    } else {
        emptyList()
    }
    val defaultSystemSelection = systemAppsBackupTypes.forSystemApp().toSelection()
    val selectedSystemAppTypes = if (actualSystemAppsEnabled) {
        selectedSystemPackages.associateWith { pkg ->
            (systemAppBackupTypes[pkg] ?: systemAppsBackupTypes).forSystemApp().toSelection()
        }
    } else {
        emptyMap()
    }
    val selectedSystemPackageSet = selectedSystemPackages.toSet()
    val selectedSystemAppExcludedPaths = if (actualSystemAppsEnabled) {
        systemAppExcludedPaths
            .filterKeys { it in selectedSystemPackageSet }
            .mapValues { (_, entries) -> entries.filter { it.isSelected }.map { it.uri } }
            .filterValues { it.isNotEmpty() }
    } else {
        emptyMap()
    }
    return RunTasksConfig(
        backupEnabled = actualBackupEnabled,
        backupTypes = defaultSelection,
        selectedPackageNames = if (actualBackupEnabled && !effectiveSelectAllApps) selectedApps.map { it.packageName } else emptyList(),
        selectAllApps = effectiveSelectAllApps,
        excludedPackageNames = effectiveExcluded,
        appBackupTypes = selectedAppTypes,
        appExcludedPaths = selectedAppExcludedPaths,
        systemAppsBackupEnabled = actualSystemAppsEnabled,
        systemAppsBackupTypes = defaultSystemSelection,
        selectedSystemPackageNames = selectedSystemPackages,
        systemAppBackupTypes = selectedSystemAppTypes,
        systemAppExcludedPaths = selectedSystemAppExcludedPaths,
        customDirectories = if (customDirectoriesBackupEnabled) customDirectories.filter { it.isSelected }.map { it.uri } else emptyList(),
        excludedCustomDirectories = if (customDirectoriesBackupEnabled) excludedCustomDirectories.filter { it.isSelected }.map { it.uri } else emptyList(),
        softkeystoreIdentity = softkeystoreIdentityBackupEnabled,
        deviceData = DeviceDataBackupSelection(
            contacts = deviceDataBackupEnabled && contactsBackupEnabled,
            selectAllContactAccounts = selectAllContactAccounts,
            selectedContactAccountKeys = selectedContactAccountKeys,
            callLogs = deviceDataBackupEnabled && callLogsBackupEnabled,
            messages = deviceDataBackupEnabled && messagesBackupEnabled,
            includeMms = messagesIncludeMms,
            calendar = deviceDataBackupEnabled && calendarBackupEnabled,
            selectAllCalendars = selectAllCalendars,
            selectedCalendarKeys = selectedCalendarKeys,
            healthConnect = deviceDataBackupEnabled && healthConnectBackupEnabled,
            androidSettings = deviceDataBackupEnabled && androidSettingsBackupEnabled,
            wifiNetworks = deviceDataBackupEnabled && wifiNetworksBackupEnabled,
            wallpaper = deviceDataBackupEnabled && wallpaperBackupEnabled
        ),
        unlockRepo = maintenance.unlockRepo,
        forgetSnapshots = maintenance.forgetSnapshots,
        pruneRepo = maintenance.pruneRepo,
        checkRepo = maintenance.checkRepo,
        readData = maintenance.readData,
        keepLast = maintenance.keepLast,
        keepDaily = maintenance.keepDaily,
        keepWeekly = maintenance.keepWeekly,
        keepMonthly = maintenance.keepMonthly,
        keepYearly = maintenance.keepYearly,
        forgetAllHosts = maintenance.forgetAllHosts,
        forgetHosts = if (maintenance.forgetAllHosts) emptyList() else normalizeForgetHosts(maintenance.forgetHosts),
        forgetTags = BackupTagRules.sanitizeBackupTags(maintenance.forgetTags),
        forgetGroupByHost = maintenance.forgetGroupByHost,
        forgetGroupByTags = maintenance.forgetGroupByTags,
        backupTags = BackupTagRules.sanitizeBackupTags(backupTags)
    )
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
    selectAllApps: Boolean,
    excludedPackageNames: Set<String>
): Map<String, BackupTypes> {
    if (apps.isEmpty()) return existingBackupTypes
    val installedPackages = apps.mapTo(mutableSetOf()) { it.packageName }
    val installedTypes = apps.associate { app ->
        app.packageName to (existingBackupTypes[app.packageName] ?: defaultBackupTypes)
    }
    if (!selectAllApps) return installedTypes
    val preservedUninstalledOverrides = existingBackupTypes.filter { (pkg, types) ->
        pkg !in installedPackages &&
            pkg !in excludedPackageNames &&
            types != defaultBackupTypes
    }
    return preservedUninstalledOverrides + installedTypes
}

fun TaskConfigEditorState.withAppliedRunTasksConfig(
    config: RunTasksConfig,
    existingApps: List<AppInfo> = apps
): TaskConfigEditorState {
    val normalizedHosts = normalizeForgetHosts(config.forgetHosts)
    val defaultTypes = config.backupTypes.toUiModel()
    val configAppTypes = config.appBackupTypes.mapValues { it.value.toUiModel() }
    val selectedPkgSet = config.selectedPackageNames.toSet()
    val excludedPkgSet = if (config.selectAllApps) config.excludedPackageNames.toSet() else emptySet()
    val updatedApps = if (existingApps.isNotEmpty()) {
        sortApps(
            existingApps.map { app ->
                val isSelected = if (config.selectAllApps) {
                    app.packageName !in excludedPkgSet
                } else {
                    app.packageName in selectedPkgSet
                }
                app.copy(isSelected = isSelected)
            },
            appSortOrder
        )
    } else {
        emptyList()
    }
    val updatedAppBackupTypes = resolveEditorAppBackupTypes(
        apps = updatedApps,
        defaultBackupTypes = defaultTypes,
        existingBackupTypes = configAppTypes,
        selectAllApps = config.selectAllApps,
        excludedPackageNames = excludedPkgSet
    )
    val defaultSystemTypes = config.systemAppsBackupTypes.toUiModel().forSystemApp()
    val configSystemAppTypes = config.systemAppBackupTypes.mapValues { it.value.toUiModel().forSystemApp() }
    val selectedSystemPkgSet = config.selectedSystemPackageNames.toSet()
    val updatedSystemApps = if (hasLoadedSystemApps) {
        sortApps(
            systemApps.map { app -> app.copy(isSelected = app.packageName in selectedSystemPkgSet) },
            systemAppSortOrder
        )
    } else {
        emptyList()
    }
    return copy(
        apps = updatedApps,
        backupEnabled = config.backupEnabled,
        selectAllApps = config.selectAllApps,
        excludedPackageNames = excludedPkgSet,
        backupTypes = defaultTypes,
        appBackupTypes = updatedAppBackupTypes,
        appExcludedPaths = config.appExcludedPaths
            .mapValues { (_, paths) -> paths.map { CustomDirectory(it, true) } }
            .filterValues { it.isNotEmpty() },
        systemApps = updatedSystemApps,
        systemAppsBackupEnabled = config.systemAppsBackupEnabled,
        systemAppsBackupTypes = defaultSystemTypes,
        systemAppBackupTypes = configSystemAppTypes,
        systemAppExcludedPaths = config.systemAppExcludedPaths
            .mapValues { (_, paths) -> paths.map { CustomDirectory(it, true) } }
            .filterValues { it.isNotEmpty() },
        pendingSelectedSystemPackages = selectedSystemPkgSet,
        maintenance = MaintenanceConfig(
            unlockRepo = config.unlockRepo,
            forgetSnapshots = config.forgetSnapshots,
            pruneRepo = config.pruneRepo,
            checkRepo = config.checkRepo,
            readData = config.readData,
            keepLast = config.keepLast,
            keepDaily = config.keepDaily,
            keepWeekly = config.keepWeekly,
            keepMonthly = config.keepMonthly,
            keepYearly = config.keepYearly,
            forgetAllHosts = config.forgetAllHosts,
            forgetHosts = normalizedHosts,
            forgetTags = BackupTagRules.sanitizeBackupTags(config.forgetTags),
            forgetGroupByHost = config.forgetGroupByHost,
            forgetGroupByTags = config.forgetGroupByTags
        ),
        customDirectoriesBackupEnabled = config.customDirectories.isNotEmpty() || config.excludedCustomDirectories.isNotEmpty(),
        softkeystoreIdentityBackupEnabled = config.softkeystoreIdentity,
        deviceDataBackupEnabled = config.deviceData.anyEnabled(),
        contactsBackupEnabled = config.deviceData.contacts,
        selectAllContactAccounts = config.deviceData.selectAllContactAccounts,
        selectedContactAccountKeys = config.deviceData.selectedContactAccountKeys,
        callLogsBackupEnabled = config.deviceData.callLogs,
        messagesBackupEnabled = config.deviceData.messages,
        messagesIncludeMms = config.deviceData.includeMms,
        calendarBackupEnabled = config.deviceData.calendar,
        selectAllCalendars = config.deviceData.selectAllCalendars,
        selectedCalendarKeys = config.deviceData.selectedCalendarKeys,
        healthConnectBackupEnabled = config.deviceData.healthConnect,
        androidSettingsBackupEnabled = config.deviceData.androidSettings,
        wifiNetworksBackupEnabled = config.deviceData.wifiNetworks,
        wallpaperBackupEnabled = config.deviceData.wallpaper,
        customDirectories = config.customDirectories.map { CustomDirectory(it, true) },
        excludedCustomDirectories = config.excludedCustomDirectories.map { CustomDirectory(it, true) },
        backupTags = BackupTagRules.sanitizeBackupTags(config.backupTags)
    )
}

private fun hasAppSelectionChanges(
    currentApps: List<AppInfo>,
    initialApps: List<AppInfo>
): Boolean {
    if (currentApps === initialApps) return false
    if (currentApps.size != initialApps.size) return true
    var sameOrder = true
    for (i in currentApps.indices) {
        val currentApp = currentApps[i]
        val initialApp = initialApps[i]
        if (currentApp.packageName != initialApp.packageName) {
            sameOrder = false
            break
        }
        if (currentApp.isSelected != initialApp.isSelected) return true
    }
    if (sameOrder) return false
    return currentApps.associate { it.packageName to it.isSelected } !=
        initialApps.associate { it.packageName to it.isSelected }
}

private fun hasSystemAppSelectionChanges(
    current: TaskConfigEditorState,
    initial: TaskConfigEditorState
): Boolean {
    if (
        current.hasLoadedSystemApps == initial.hasLoadedSystemApps &&
        current.systemApps === initial.systemApps &&
        current.pendingSelectedSystemPackages === initial.pendingSelectedSystemPackages
    ) {
        return false
    }
    return current.effectiveSelectedSystemPackageNames() != initial.effectiveSelectedSystemPackageNames()
}

fun hasTaskConfigChanges(
    current: TaskConfigEditorState,
    initial: TaskConfigEditorState
): Boolean {
    if (current === initial) return false
    return current.backupEnabled != initial.backupEnabled ||
        current.selectAllApps != initial.selectAllApps ||
        current.excludedPackageNames != initial.excludedPackageNames ||
        current.backupTypes != initial.backupTypes ||
        current.appBackupTypes != initial.appBackupTypes ||
        current.appExcludedPaths != initial.appExcludedPaths ||
        hasAppSelectionChanges(current.apps, initial.apps) ||
        current.systemAppsBackupEnabled != initial.systemAppsBackupEnabled ||
        current.systemAppsBackupTypes != initial.systemAppsBackupTypes ||
        current.systemAppBackupTypes != initial.systemAppBackupTypes ||
        current.systemAppExcludedPaths != initial.systemAppExcludedPaths ||
        hasSystemAppSelectionChanges(current, initial) ||
        current.maintenance != initial.maintenance ||
        current.customDirectoriesBackupEnabled != initial.customDirectoriesBackupEnabled ||
        current.softkeystoreIdentityBackupEnabled != initial.softkeystoreIdentityBackupEnabled ||
        current.deviceDataBackupEnabled != initial.deviceDataBackupEnabled ||
        current.contactsBackupEnabled != initial.contactsBackupEnabled ||
        current.selectAllContactAccounts != initial.selectAllContactAccounts ||
        current.selectedContactAccountKeys != initial.selectedContactAccountKeys ||
        current.callLogsBackupEnabled != initial.callLogsBackupEnabled ||
        current.messagesBackupEnabled != initial.messagesBackupEnabled ||
        current.messagesIncludeMms != initial.messagesIncludeMms ||
        current.calendarBackupEnabled != initial.calendarBackupEnabled ||
        current.selectAllCalendars != initial.selectAllCalendars ||
        current.selectedCalendarKeys != initial.selectedCalendarKeys ||
        current.healthConnectBackupEnabled != initial.healthConnectBackupEnabled ||
        current.androidSettingsBackupEnabled != initial.androidSettingsBackupEnabled ||
        current.wifiNetworksBackupEnabled != initial.wifiNetworksBackupEnabled ||
        current.wallpaperBackupEnabled != initial.wallpaperBackupEnabled ||
        current.customDirectories != initial.customDirectories ||
        current.excludedCustomDirectories != initial.excludedCustomDirectories ||
        current.backupTags != initial.backupTags
}

fun summarizeTaskConfig(
    context: Context,
    config: RunTasksConfig
): String {
    val parts = mutableListOf<String>()
    if (config.backupEnabled) {
        if (config.selectAllApps) {
            val excludedCount = config.excludedPackageNames.distinct().size
            if (excludedCount == 0) {
                parts.add(context.getString(R.string.preset_summary_all_apps))
            } else {
                parts.add(
                    context.resources.getQuantityString(
                        R.plurals.preset_summary_all_apps_except_count,
                        excludedCount,
                        excludedCount
                    )
                )
            }
        } else {
            val appCount = config.selectedPackageNames.size
            parts.add(context.resources.getQuantityString(R.plurals.preset_summary_apps_count, appCount, appCount))
        }
    }
    if (config.systemAppsBackupEnabled && config.selectedSystemPackageNames.isNotEmpty()) {
        val sysCount = config.selectedSystemPackageNames.size
        parts.add(context.resources.getQuantityString(R.plurals.preset_summary_system_apps_count, sysCount, sysCount))
    }
    if (config.customDirectories.isNotEmpty()) {
        parts.add(context.getString(R.string.preset_summary_custom_folders))
    }
    if (config.deviceData.anyEnabled()) {
        parts.add(context.getString(R.string.preset_summary_device_data))
    }
    if (config.unlockRepo) {
        parts.add(context.getString(R.string.task_unlock))
    }
    if (config.forgetSnapshots) {
        parts.add(context.getString(R.string.task_forget))
    }
    if (config.pruneRepo) {
        parts.add(context.getString(R.string.task_prune))
    }
    if (config.checkRepo) {
        parts.add(context.getString(R.string.task_check))
    }
    return if (parts.isEmpty()) {
        context.getString(R.string.preset_summary_no_tasks)
    } else {
        parts.joinToString(" · ")
    }
}

class TaskConfigEditorController(
    private val application: Application,
    private val scope: CoroutineScope,
    private val rootRepository: RootRepository,
    private val repositoriesRepository: RepositoriesRepository,
    private val resticBinaryManager: ResticBinaryManager,
    private val resticRepository: ResticRepository,
    private val appInfoRepository: AppInfoRepository,
    private val preferencesRepository: PreferencesRepository,
    private val readState: () -> TaskConfigEditorState,
    private val updateState: ((TaskConfigEditorState) -> TaskConfigEditorState) -> Unit,
    private val onConfigMutated: (TaskConfigEditorState) -> Unit = {},
    private val selectedRepoKeyProvider: () -> String? = { repositoriesRepository.selectedRepository.value },
    private val tagRepository: TagRepository? = null
) {
    private val contactsBackupRepository = ContactsBackupRepository(application)
    private val calendarBackupRepository = CalendarBackupRepository(application)

    private var cachedRawExclusions: List<String> = emptyList()
    private var cachedResolvedExclusions: List<String> = emptyList()
    private var conflictResolutionJob: Job? = null
    private var appsLoadSessionId: Long = 0L
    private var systemAppsLoadSessionId: Long = 0L
    private var contactAccountsRefreshRequestId: Long = 0L
    private var calendarRefreshRequestId: Long = 0L

    private val forgetHostsController = ForgetHostsController(
        context = application,
        scope = scope,
        repositoriesRepository = repositoriesRepository,
        resticBinaryManager = resticBinaryManager,
        resticRepository = resticRepository,
        preferencesRepository = preferencesRepository,
        initialManualHosts = readState().maintenance.forgetHosts,
        readSlice = {
            val state = readState()
            ForgetHostsSlice(
                maintenance = state.maintenance,
                availableForgetHosts = state.availableForgetHosts,
                areRepoSnapshotsLoaded = state.areRepoSnapshotsLoaded,
                isLoadingForgetHosts = state.isLoadingForgetHosts,
                forgetHostsError = state.forgetHostsError
            )
        },
        updateSlice = { transform ->
            updateState { state ->
                val updated = transform(
                    ForgetHostsSlice(
                        maintenance = state.maintenance,
                        availableForgetHosts = state.availableForgetHosts,
                        areRepoSnapshotsLoaded = state.areRepoSnapshotsLoaded,
                        isLoadingForgetHosts = state.isLoadingForgetHosts,
                        forgetHostsError = state.forgetHostsError
                    )
                )
                state.copy(
                    maintenance = updated.maintenance,
                    availableForgetHosts = updated.availableForgetHosts,
                    areRepoSnapshotsLoaded = updated.areRepoSnapshotsLoaded,
                    isLoadingForgetHosts = updated.isLoadingForgetHosts,
                    forgetHostsError = updated.forgetHostsError
                )
            }
        }
    )

    init {
        scope.launch {
            rootRepository.hasRoot.collect {
                updateState { recomputeConflicts(it) }
            }
        }
    }

    fun triggerInitialExclusionResolutionIfNeeded() {
        val state = readState()
        val initialExcluded = if (state.customDirectoriesBackupEnabled) {
            state.excludedCustomDirectories.filter { it.isSelected }.map { it.uri }
        } else {
            emptyList()
        }
        if (initialExcluded.isNotEmpty()) {
            triggerBackgroundExclusionResolution(initialExcluded)
        }
    }

    fun resetForNewConfig(
        defaultBackupEnabled: Boolean = false,
        onAppsLoaded: ((List<AppInfo>, Map<String, BackupTypes>) -> Unit)? = null
    ) {
        val sessionId = ++appsLoadSessionId
        ++systemAppsLoadSessionId
        ++contactAccountsRefreshRequestId
        ++calendarRefreshRequestId
        forgetDryRunJob?.cancel()
        forgetDryRunJob = null
        val defaultHostname = preferencesRepository.getDeviceHostname()
        val newState = TaskConfigEditorState(
            backupEnabled = defaultBackupEnabled,
            maintenance = MaintenanceConfig(
                forgetAllHosts = false,
                forgetHosts = listOf(defaultHostname)
            )
        )
        updateState { newState }
        forgetHostsController.setManualHosts(listOf(defaultHostname))
        loadInstalledApps(
            selectedPackageNames = null,
            sessionId = sessionId,
            shouldDefaultSoftwareKeys = { true },
            onAppsLoaded = onAppsLoaded
        )
    }

    fun applyRunTasksConfig(
        config: RunTasksConfig,
        reloadApps: Boolean = false,
        onAppsLoaded: ((List<AppInfo>, Map<String, BackupTypes>) -> Unit)? = null
    ) {
        val sessionId = ++appsLoadSessionId
        ++systemAppsLoadSessionId
        ++contactAccountsRefreshRequestId
        ++calendarRefreshRequestId
        forgetDryRunJob?.cancel()
        forgetDryRunJob = null
        val normalizedHosts = normalizeForgetHosts(config.forgetHosts)
        val existingApps = if (reloadApps) emptyList() else readState().apps
        updateState { state ->
            val baseState = if (reloadApps) {
                state.copy(systemApps = emptyList(), hasLoadedSystemApps = false)
            } else {
                state
            }
            recomputeConflicts(
                baseState.withAppliedRunTasksConfig(config, existingApps = existingApps).copy(
                    isLoadingApps = existingApps.isEmpty(),
                    isLoadingSystemApps = false,
                    isLoadingContactAccounts = false,
                    isLoadingCalendars = false,
                    isRunningForgetDryRun = false,
                    forgetDryRunResult = null,
                    forgetDryRunError = null
                )
            )
        }
        forgetHostsController.setManualHosts(normalizedHosts)
        if (existingApps.isEmpty()) {
            loadInstalledApps(
                selectedPackageNames = if (config.selectAllApps) null else config.selectedPackageNames,
                selectAllDefault = if (config.selectAllApps) true else null,
                excludedPackageNames = if (config.selectAllApps) config.excludedPackageNames.toSet() else null,
                sessionId = sessionId,
                onAppsLoaded = onAppsLoaded
            )
        } else {
            val current = readState()
            onAppsLoaded?.invoke(current.apps, current.appBackupTypes)
        }
    }

    fun refreshAppsList() {
        val state = readState()
        if (state.isLoadingApps && state.apps.isEmpty()) return
        loadInstalledApps(selectedPackageNames = null)
    }

    fun refreshSystemAppsList() {
        val state = readState()
        if (state.isLoadingSystemApps && state.systemApps.isEmpty()) return
        loadInstalledSystemApps(showAllPackages = state.showAllSystemPackages)
    }

    fun toggleShowAllSystemPackages() {
        val nextShowAll = !readState().showAllSystemPackages
        updateState { it.copy(showAllSystemPackages = nextShowAll) }
        loadInstalledSystemApps(showAllPackages = nextShowAll)
    }

    fun loadInstalledSystemApps(
        showAllPackages: Boolean = readState().showAllSystemPackages,
        sessionId: Long = ++systemAppsLoadSessionId
    ) {
        scope.launch {
            updateState { it.copy(isLoadingSystemApps = true) }
            val currentSelected = readState().effectiveSelectedSystemPackageNames()
            val installedSystemApps = appInfoRepository.getInstalledSystemApps(
                launchableOnly = !showAllPackages,
                includePackageNames = currentSelected
            )
            var softkeystoreAvailable = false
            val keyCounts = withContext(Dispatchers.IO) {
                softkeystoreAvailable = Softkeystore.refresh()
                if (softkeystoreAvailable) {
                    runCatching { Softkeystore.keyCounts(DeviceUtils.currentUserId()) }.getOrNull()
                } else {
                    null
                }
            }
            val keystorePackages = keyCounts?.filterValues { it.hardware > 0 }?.keys ?: withContext(Dispatchers.IO) {
                KeystoreScanner.packagesWithKeys(application, DeviceUtils.currentUserId())
            }
            if (systemAppsLoadSessionId != sessionId) return@launch

            val stateSnapshot = readState()
            val selectedSet = stateSnapshot.effectiveSelectedSystemPackageNames()
            val defaultSystemTypes = stateSnapshot.systemAppsBackupTypes.forSystemApp()
            val mappedApps = installedSystemApps.map { app ->
                app.copy(
                    isSystemApp = true,
                    isSelected = app.packageName in selectedSet,
                    hasKeystoreKeys = app.packageName in keystorePackages,
                    hasSoftwareKeys = (keyCounts?.get(app.packageName)?.software ?: 0) > 0
                )
            }
            val sortedApps = sortApps(mappedApps, stateSnapshot.systemAppSortOrder)
            val sanitizedOverrides = stateSnapshot.systemAppBackupTypes.mapValues { it.value.forSystemApp() }
            updateState { state ->
                if (systemAppsLoadSessionId != sessionId) return@updateState state
                recomputeConflicts(
                    state.copy(
                        systemApps = sortedApps,
                        systemAppsBackupTypes = defaultSystemTypes,
                        systemAppBackupTypes = sanitizedOverrides,
                        isLoadingSystemApps = false,
                        hasLoadedSystemApps = true
                    )
                )
            }
        }
    }

    fun loadInstalledApps(
        selectedPackageNames: List<String>? = null,
        selectAllDefault: Boolean? = null,
        excludedPackageNames: Set<String>? = null,
        savedAppBackupTypes: Map<String, BackupTypes> = emptyMap(),
        sessionId: Long = ++appsLoadSessionId,
        shouldDefaultSoftwareKeys: () -> Boolean = { false },
        onAppsLoaded: ((List<AppInfo>, Map<String, BackupTypes>) -> Unit)? = null
    ) {
        scope.launch {
            updateState { it.copy(isLoadingApps = true) }
            val installedApps = appInfoRepository.getInstalledUserApps()
            // With the softkeystore module, tell software keys (restorable) from hardware keys.
            var softkeystoreAvailable = false
            val keyCounts = withContext(Dispatchers.IO) {
                softkeystoreAvailable = Softkeystore.refresh()
                if (softkeystoreAvailable) {
                    runCatching { Softkeystore.keyCounts(DeviceUtils.currentUserId()) }.getOrNull()
                } else {
                    null
                }
            }
            val keystorePackages = keyCounts?.filterValues { it.hardware > 0 }?.keys ?: withContext(Dispatchers.IO) {
                KeystoreScanner.packagesWithKeys(application, DeviceUtils.currentUserId())
            }
            if (appsLoadSessionId != sessionId) return@launch

            val stateSnapshot = readState()
            val currentSelection = stateSnapshot.apps.associate { it.packageName to it.isSelected }
            val currentBackupTypes = stateSnapshot.appBackupTypes
            val defaultBackupTypes = if (
                softkeystoreAvailable &&
                !stateSnapshot.backupTypes.softwareKeys &&
                shouldDefaultSoftwareKeys()
            ) {
                stateSnapshot.backupTypes.copy(softwareKeys = true)
            } else {
                stateSnapshot.backupTypes
            }
            val effectiveExcluded = excludedPackageNames ?: stateSnapshot.excludedPackageNames
            val selectedPackageSet = selectedPackageNames?.toSet()

            val mappedApps = installedApps.map { app ->
                val selected = when {
                    selectedPackageSet != null -> app.packageName in selectedPackageSet
                    selectAllDefault != null -> selectAllDefault && app.packageName !in effectiveExcluded
                    stateSnapshot.selectAllApps -> app.packageName !in effectiveExcluded
                    stateSnapshot.apps.isNotEmpty() -> currentSelection[app.packageName] ?: false
                    else -> false
                }
                app.copy(
                    isSelected = selected,
                    hasKeystoreKeys = app.packageName in keystorePackages,
                    hasSoftwareKeys = (keyCounts?.get(app.packageName)?.software ?: 0) > 0
                )
            }
            val sortedApps = sortApps(mappedApps, stateSnapshot.appSortOrder)
            val appBackupTypes = resolveEditorAppBackupTypes(
                apps = sortedApps,
                defaultBackupTypes = defaultBackupTypes,
                existingBackupTypes = savedAppBackupTypes + currentBackupTypes,
                selectAllApps = stateSnapshot.selectAllApps,
                excludedPackageNames = effectiveExcluded
            )
            var delivered = false
            updateState { state ->
                if (appsLoadSessionId != sessionId) return@updateState state
                delivered = true
                recomputeConflicts(
                    state.copy(
                        apps = sortedApps,
                        backupTypes = defaultBackupTypes,
                        appBackupTypes = appBackupTypes,
                        isLoadingApps = false
                    )
                )
            }
            if (delivered) {
                onAppsLoaded?.invoke(sortedApps, appBackupTypes)
            }
        }
    }

    private inline fun mutateConfig(crossinline transform: (TaskConfigEditorState) -> TaskConfigEditorState) {
        updateState { state -> transform(state) }
        onConfigMutated(readState())
    }

    fun setBackupEnabled(enabled: Boolean) {
        mutateConfig { recomputeConflicts(it.copy(backupEnabled = enabled)) }
    }

    fun setSystemAppsBackupEnabled(enabled: Boolean) {
        mutateConfig { recomputeConflicts(it.copy(systemAppsBackupEnabled = enabled)) }
    }

    private inline fun mutateSystemApps(crossinline transform: (TaskConfigEditorState) -> TaskConfigEditorState) {
        mutateConfig { state ->
            val updated = transform(state)
            recomputeConflicts(updated.copy(systemAppsBackupEnabled = updated.hasEffectiveSystemAppBackupSelection()))
        }
    }

    fun setCustomDirectoriesBackupEnabled(enabled: Boolean) {
        mutateConfig { recomputeConflicts(it.copy(customDirectoriesBackupEnabled = enabled)) }
    }

    fun setSoftkeystoreIdentityBackupEnabled(enabled: Boolean) {
        mutateConfig { it.copy(softkeystoreIdentityBackupEnabled = enabled) }
    }

    fun setDeviceDataBackupEnabled(enabled: Boolean) {
        mutateConfig { it.copy(deviceDataBackupEnabled = enabled) }
    }

    private inline fun mutateApps(crossinline transform: (TaskConfigEditorState) -> TaskConfigEditorState) {
        mutateConfig { state ->
            val updated = transform(state)
            recomputeConflicts(updated.copy(backupEnabled = updated.hasEffectiveAppBackupSelection()))
        }
    }

    private inline fun mutateCustomDirectories(crossinline transform: (TaskConfigEditorState) -> TaskConfigEditorState) {
        mutateConfig { state ->
            val updated = transform(state)
            recomputeConflicts(
                updated.copy(customDirectoriesBackupEnabled = updated.hasSelectedCustomDirectoryOrExclusion())
            )
        }
    }

    private inline fun mutateDeviceData(crossinline transform: (TaskConfigEditorState) -> TaskConfigEditorState) {
        mutateConfig { state ->
            val updated = transform(state)
            updated.copy(deviceDataBackupEnabled = updated.hasAnyDeviceDataEnabled())
        }
    }

    private inline fun mutateForgetHosts(crossinline action: () -> Unit) {
        clearForgetDryRun()
        action()
        mutateConfig { it.copy(maintenance = it.maintenance.copy(forgetSnapshots = it.maintenance.hasValidForgetSelection())) }
    }

    fun setContactsBackupEnabled(enabled: Boolean) {
        mutateDeviceData { it.copy(contactsBackupEnabled = enabled) }
        if (enabled) {
            refreshContactAccounts()
        }
    }

    fun refreshContactAccounts() {
        val requestId = ++contactAccountsRefreshRequestId
        if (!contactsBackupRepository.hasReadContactsPermission()) {
            updateState { it.copy(availableContactAccounts = emptyList(), isLoadingContactAccounts = false) }
            return
        }
        scope.launch {
            updateState { it.copy(isLoadingContactAccounts = true) }
            try {
                val accounts = contactsBackupRepository.queryDeviceContactAccounts()
                if (contactAccountsRefreshRequestId == requestId) {
                    updateState { it.copy(availableContactAccounts = accounts) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("TaskConfigEditor", "Failed to load device contact accounts", e)
                if (contactAccountsRefreshRequestId == requestId) {
                    updateState { it.copy(availableContactAccounts = emptyList()) }
                }
            } finally {
                if (contactAccountsRefreshRequestId == requestId) {
                    updateState { it.copy(isLoadingContactAccounts = false) }
                }
            }
        }
    }

    fun toggleAllContactAccounts() {
        mutateDeviceData { state ->
            val allSelected = state.selectAllContactAccounts ||
                (state.availableContactAccounts.isNotEmpty() && state.availableContactAccounts.all { it.selectionKey in state.selectedContactAccountKeys })
            state.copy(
                selectAllContactAccounts = !allSelected,
                selectedContactAccountKeys = emptySet()
            )
        }
    }

    fun toggleContactAccount(selectionKey: String) {
        mutateDeviceData { state ->
            val allKeys = state.availableContactAccounts.map { it.selectionKey }.toSet()
            val currentKeys = if (state.selectAllContactAccounts) allKeys else state.selectedContactAccountKeys
            val updatedKeys = if (selectionKey in currentKeys) currentKeys - selectionKey else currentKeys + selectionKey
            val newSelectAll = allKeys.isNotEmpty() && allKeys.all { it in updatedKeys }
            state.copy(
                selectAllContactAccounts = newSelectAll,
                selectedContactAccountKeys = if (newSelectAll) emptySet() else updatedKeys
            )
        }
    }

    fun setCallLogsBackupEnabled(enabled: Boolean) = mutateDeviceData { it.copy(callLogsBackupEnabled = enabled) }

    fun setMessagesBackupEnabled(enabled: Boolean) = mutateDeviceData { it.copy(messagesBackupEnabled = enabled) }

    fun setMessagesIncludeMms(includeMms: Boolean) = mutateDeviceData { it.copy(messagesIncludeMms = includeMms) }

    fun setCalendarBackupEnabled(enabled: Boolean) {
        mutateDeviceData { it.copy(calendarBackupEnabled = enabled) }
        if (enabled) {
            refreshCalendars()
        }
    }

    fun setHealthConnectBackupEnabled(enabled: Boolean) = mutateDeviceData { it.copy(healthConnectBackupEnabled = enabled) }

    fun setAndroidSettingsBackupEnabled(enabled: Boolean) = mutateDeviceData { it.copy(androidSettingsBackupEnabled = enabled) }

    fun setWifiNetworksBackupEnabled(enabled: Boolean) = mutateDeviceData { it.copy(wifiNetworksBackupEnabled = enabled) }

    fun setWallpaperBackupEnabled(enabled: Boolean) = mutateDeviceData { it.copy(wallpaperBackupEnabled = enabled) }

    fun refreshCalendars() {
        val requestId = ++calendarRefreshRequestId
        if (!calendarBackupRepository.hasReadCalendarPermission()) {
            updateState { it.copy(availableCalendars = emptyList(), isLoadingCalendars = false) }
            return
        }
        scope.launch {
            updateState { it.copy(isLoadingCalendars = true) }
            try {
                val calendars = calendarBackupRepository.queryDeviceCalendars()
                if (calendarRefreshRequestId == requestId) {
                    updateState { it.copy(availableCalendars = calendars) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("TaskConfigEditor", "Failed to load device calendars", e)
                if (calendarRefreshRequestId == requestId) {
                    updateState { it.copy(availableCalendars = emptyList()) }
                }
            } finally {
                if (calendarRefreshRequestId == requestId) {
                    updateState { it.copy(isLoadingCalendars = false) }
                }
            }
        }
    }

    fun toggleAllCalendars() {
        mutateDeviceData { state ->
            val allSelected = state.selectAllCalendars ||
                (state.availableCalendars.isNotEmpty() && state.availableCalendars.all { it.selectionKey in state.selectedCalendarKeys })
            state.copy(
                selectAllCalendars = !allSelected,
                selectedCalendarKeys = emptySet()
            )
        }
    }

    fun toggleCalendar(selectionKey: String) {
        mutateDeviceData { state ->
            val allKeys = state.availableCalendars.map { it.selectionKey }.toSet()
            val currentKeys = if (state.selectAllCalendars) allKeys else state.selectedCalendarKeys
            val updatedKeys = if (selectionKey in currentKeys) currentKeys - selectionKey else currentKeys + selectionKey
            val newSelectAll = allKeys.isNotEmpty() && allKeys.all { it in updatedKeys }
            state.copy(
                selectAllCalendars = newSelectAll,
                selectedCalendarKeys = if (newSelectAll) emptySet() else updatedKeys
            )
        }
    }

    fun addCustomDirectory(uriString: String) {
        val newKey = StorageUtils.resolveCustomDirectoryKey(uriString)
        if (readState().customDirectories.any { StorageUtils.resolveCustomDirectoryKey(it.uri) == newKey }) {
            Toast.makeText(
                application,
                application.getString(R.string.custom_directories_already_added),
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val repoKey = selectedRepoKeyProvider()
        val repository = repoKey?.let { repositoriesRepository.getRepositoryByKey(it) }
        if (repository != null && repository.backendType == RepositoryBackendType.LOCAL) {
            val repoCanonicalKey = StorageUtils.resolveCustomDirectoryKey(repository.path)
            if (repoCanonicalKey == newKey) {
                Toast.makeText(
                    application,
                    application.getString(R.string.error_cannot_backup_repo_to_itself),
                    Toast.LENGTH_LONG
                ).show()
                return
            }
        }

        mutateCustomDirectories { state ->
            state.copy(customDirectories = state.customDirectories + CustomDirectory(uriString, true))
        }
    }

    fun toggleCustomDirectory(uriString: String) {
        mutateCustomDirectories { state ->
            state.copy(
                customDirectories = state.customDirectories.map {
                    if (it.uri == uriString) it.copy(isSelected = !it.isSelected) else it
                }
            )
        }
    }

    fun removeCustomDirectory(uriString: String) {
        mutateCustomDirectories { state ->
            state.copy(customDirectories = state.customDirectories.filter { it.uri != uriString })
        }
    }

    fun addExcludedCustomDirectory(uriString: String) {
        val newKey = StorageUtils.resolveCustomDirectoryKey(uriString)
        if (readState().excludedCustomDirectories.any { StorageUtils.resolveCustomDirectoryKey(it.uri) == newKey }) {
            Toast.makeText(
                application,
                application.getString(R.string.custom_directories_already_added),
                Toast.LENGTH_LONG
            ).show()
            return
        }

        mutateCustomDirectories { state ->
            state.copy(
                excludedCustomDirectories = state.excludedCustomDirectories + CustomDirectory(uriString, true)
            )
        }
    }

    fun toggleExcludedCustomDirectory(uriString: String) {
        mutateCustomDirectories { state ->
            state.copy(
                excludedCustomDirectories = state.excludedCustomDirectories.map {
                    if (it.uri == uriString) it.copy(isSelected = !it.isSelected) else it
                }
            )
        }
    }

    fun removeExcludedCustomDirectory(uriString: String) {
        mutateCustomDirectories { state ->
            state.copy(excludedCustomDirectories = state.excludedCustomDirectories.filter { it.uri != uriString })
        }
    }

    fun addAppExcludedPath(packageName: String, uriString: String) {
        val canonicalPath = StorageUtils.resolveCustomDirectoryPath(uriString) ?: uriString
        if (!isPathWithinAppRoots(canonicalPath, packageName)) {
            Toast.makeText(
                application,
                application.getString(R.string.app_exclusion_outside_app_roots),
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val newKey = StorageUtils.resolveCustomDirectoryKey(canonicalPath)
        val existing = readState().appExcludedPaths[packageName].orEmpty()
        if (existing.any { StorageUtils.resolveCustomDirectoryKey(it.uri) == newKey }) {
            Toast.makeText(
                application,
                application.getString(R.string.custom_directories_already_added),
                Toast.LENGTH_LONG
            ).show()
            return
        }
        mutateApps { state ->
            val current = state.appExcludedPaths[packageName].orEmpty()
            state.copy(
                appExcludedPaths = state.appExcludedPaths + (packageName to (current + CustomDirectory(canonicalPath, true)))
            )
        }
    }

    fun toggleAppExcludedPath(packageName: String, uriString: String) {
        mutateApps { state ->
            val current = state.appExcludedPaths[packageName].orEmpty()
            if (current.isEmpty()) return@mutateApps state
            val updatedPaths = current.map {
                if (it.uri == uriString) it.copy(isSelected = !it.isSelected) else it
            }
            state.copy(appExcludedPaths = state.appExcludedPaths + (packageName to updatedPaths))
        }
    }

    fun removeAppExcludedPath(packageName: String, uriString: String) {
        mutateApps { state ->
            val current = state.appExcludedPaths[packageName].orEmpty()
            if (current.isEmpty()) return@mutateApps state
            val updatedPaths = current.filter { it.uri != uriString }
            val updatedMap = if (updatedPaths.isEmpty()) {
                state.appExcludedPaths - packageName
            } else {
                state.appExcludedPaths + (packageName to updatedPaths)
            }
            state.copy(appExcludedPaths = updatedMap)
        }
    }

    fun setUnlockRepo(value: Boolean) = mutateConfig { it.copy(maintenance = it.maintenance.copy(unlockRepo = value)) }
    fun setForgetSnapshots(value: Boolean) = mutateConfig { it.copy(maintenance = it.maintenance.copy(forgetSnapshots = value)) }
    fun setPruneRepo(value: Boolean) = mutateConfig { it.copy(maintenance = it.maintenance.copy(pruneRepo = value)) }
    fun setCheckRepo(value: Boolean) = mutateConfig { it.copy(maintenance = it.maintenance.copy(checkRepo = value)) }
    fun setReadData(value: Boolean) = mutateConfig { it.copy(maintenance = it.maintenance.copy(readData = value, checkRepo = true)) }
    private fun mutateForgetConfig(transform: (MaintenanceConfig) -> MaintenanceConfig) {
        clearForgetDryRun()
        mutateConfig { state ->
            val updated = transform(state.maintenance)
            state.copy(maintenance = updated.copy(forgetSnapshots = updated.hasValidForgetSelection()))
        }
    }
    fun setKeepLast(value: Int) = mutateForgetConfig { it.copy(keepLast = value) }
    fun setKeepDaily(value: Int) = mutateForgetConfig { it.copy(keepDaily = value) }
    fun setKeepWeekly(value: Int) = mutateForgetConfig { it.copy(keepWeekly = value) }
    fun setKeepMonthly(value: Int) = mutateForgetConfig { it.copy(keepMonthly = value) }
    fun setKeepYearly(value: Int) = mutateForgetConfig { it.copy(keepYearly = value) }

    fun toggleAllForgetHosts() = mutateForgetHosts { forgetHostsController.toggleAll() }

    fun toggleForgetHost(hostname: String) = mutateForgetHosts { forgetHostsController.toggleHost(hostname) }

    fun addCustomForgetHost(hostname: String) = mutateForgetHosts { forgetHostsController.addCustomHost(hostname) }

    fun removeCustomForgetHost(hostname: String) = mutateForgetHosts { forgetHostsController.removeCustomHost(hostname) }

    fun refreshForgetHosts(userInitiated: Boolean = true) {
        forgetHostsController.refreshHosts(
            selectedRepoKeyOverride = selectedRepoKeyProvider(),
            userInitiated = userInitiated
        )
    }

    private var forgetDryRunJob: Job? = null

    fun clearForgetDryRun() {
        forgetDryRunJob?.cancel()
        forgetDryRunJob = null
        updateState {
            it.copy(
                isRunningForgetDryRun = false,
                forgetDryRunResult = null,
                forgetDryRunError = null
            )
        }
    }

    fun runForgetDryRun() {
        forgetDryRunJob?.cancel()
        forgetDryRunJob = null
        val state = readState()
        val maintenance = state.maintenance
        if (maintenance.keepLast <= 0 &&
            maintenance.keepDaily <= 0 &&
            maintenance.keepWeekly <= 0 &&
            maintenance.keepMonthly <= 0 &&
            maintenance.keepYearly <= 0
        ) {
            updateState {
                it.copy(
                    isRunningForgetDryRun = false,
                    forgetDryRunResult = null,
                    forgetDryRunError = application.getString(R.string.restic_failure_no_forget_policy)
                )
            }
            return
        }
        if (!maintenance.forgetAllHosts && normalizeForgetHosts(maintenance.forgetHosts).isEmpty()) {
            updateState {
                it.copy(
                    isRunningForgetDryRun = false,
                    forgetDryRunResult = null,
                    forgetDryRunError = application.getString(R.string.error_no_forget_hosts_selected)
                )
            }
            return
        }
        if (!resticBinaryManager.isInstalled) {
            updateState {
                it.copy(
                    isRunningForgetDryRun = false,
                    forgetDryRunResult = null,
                    forgetDryRunError = application.getString(R.string.restic_not_available_check_settings)
                )
            }
            return
        }
        val selectedRepoKey = selectedRepoKeyProvider()
        val repository = selectedRepoKey?.let { repositoriesRepository.getRepositoryByKey(it) }
        if (selectedRepoKey == null || repository == null) {
            updateState {
                it.copy(
                    isRunningForgetDryRun = false,
                    forgetDryRunResult = null,
                    forgetDryRunError = application.getString(R.string.no_repository_selected)
                )
            }
            return
        }
        val password = repositoriesRepository.getRepositoryPassword(selectedRepoKey)
        if (password == null || repositoriesRepository.missingCredential(selectedRepoKey, repository, includePassword = false) != null) {
            updateState {
                it.copy(
                    isRunningForgetDryRun = false,
                    forgetDryRunResult = null,
                    forgetDryRunError = application.getString(R.string.forget_hosts_credentials_required)
                )
            }
            return
        }

        forgetDryRunJob = scope.launch {
            updateState {
                it.copy(
                    isRunningForgetDryRun = true,
                    forgetDryRunError = null
                )
            }
            val result = try {
                val (env, resticOptions) = withContext(Dispatchers.IO) {
                    repositoriesRepository.getExecutionEnvironmentVariables(selectedRepoKey) to
                        repositoriesRepository.getExecutionResticOptions(selectedRepoKey)
                }
                resticRepository.forgetDryRun(
                    repoPath = repository.path,
                    password = password,
                    keepLast = maintenance.keepLast,
                    keepDaily = maintenance.keepDaily,
                    keepWeekly = maintenance.keepWeekly,
                    keepMonthly = maintenance.keepMonthly,
                    keepYearly = maintenance.keepYearly,
                    forgetAllHosts = maintenance.forgetAllHosts,
                    forgetHosts = maintenance.forgetHosts,
                    forgetTags = maintenance.forgetTags,
                    forgetGroupByHost = maintenance.forgetGroupByHost,
                    forgetGroupByTags = maintenance.forgetGroupByTags,
                    environmentVariables = env,
                    resticOptions = resticOptions
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (!isActive) return@launch
            result.fold(
                onSuccess = { dryRunResult ->
                    updateState {
                        it.copy(
                            isRunningForgetDryRun = false,
                            forgetDryRunResult = dryRunResult,
                            forgetDryRunError = null
                        )
                    }
                },
                onFailure = { error ->
                    updateState {
                        it.copy(
                            isRunningForgetDryRun = false,
                            forgetDryRunResult = null,
                            forgetDryRunError = error.message?.takeIf { msg -> msg.isNotBlank() }
                                ?: application.getString(R.string.restic_failure_forget_snapshots)
                        )
                    }
                }
            )
        }
    }

    fun setSystemAppSortOrder(order: AppSortOrder) {
        if (readState().systemAppSortOrder == order) return
        updateState { state ->
            state.copy(
                systemAppSortOrder = order,
                systemApps = sortApps(state.systemApps, order)
            )
        }
    }

    fun toggleSystemAppSelectionFilter(filter: BackupSelectionFilter) {
        updateState { it.copy(systemAppFilter = it.systemAppFilter.toggleSelection(filter)) }
    }

    fun toggleSystemCustomSettingsFilter() {
        updateState { it.copy(systemAppFilter = it.systemAppFilter.toggleCustomSettingsOnly()) }
    }

    fun clearSystemAppFilter() {
        val needsReload = readState().showAllSystemPackages
        updateState {
            it.copy(
                systemAppFilter = BackupAppFilter(),
                showAllSystemPackages = false
            )
        }
        if (needsReload) {
            loadInstalledSystemApps(showAllPackages = false)
        }
    }

    fun toggleSystemAppSelection(packageName: String) {
        mutateSystemApps { state ->
            val updatedApps = state.systemApps.map { app ->
                if (app.packageName == packageName) app.copy(isSelected = !app.isSelected) else app
            }
            val isNowSelected = updatedApps.firstOrNull { it.packageName == packageName }?.isSelected ?: false
            val updatedPending = if (isNowSelected) {
                state.pendingSelectedSystemPackages + packageName
            } else {
                state.pendingSelectedSystemPackages - packageName
            }
            state.copy(
                systemApps = updatedApps,
                pendingSelectedSystemPackages = updatedPending,
                systemAppBackupTypes = state.systemAppBackupTypes.ensurePackage(
                    packageName,
                    state.systemAppsBackupTypes.forSystemApp()
                )
            )
        }
    }

    fun toggleAllSystemApps(targetPackageNames: Set<String>? = null) {
        mutateSystemApps { state ->
            val targetApps = if (targetPackageNames == null) {
                state.systemApps
            } else {
                state.systemApps.filter { it.packageName in targetPackageNames }
            }
            if (targetApps.isEmpty()) return@mutateSystemApps state
            val shouldSelectAll = targetApps.any { !it.isSelected }
            val targetPackages = targetApps.mapTo(mutableSetOf()) { it.packageName }
            val updatedApps = state.systemApps.map { app ->
                if (app.packageName in targetPackages) app.copy(isSelected = shouldSelectAll) else app
            }
            val updatedPending = if (shouldSelectAll) {
                state.pendingSelectedSystemPackages + targetPackages
            } else {
                state.pendingSelectedSystemPackages - targetPackages
            }
            val defaultTypes = state.systemAppsBackupTypes.forSystemApp()
            state.copy(
                systemApps = updatedApps,
                pendingSelectedSystemPackages = updatedPending,
                systemAppBackupTypes = buildMap(state.systemAppBackupTypes.size + targetApps.size) {
                    putAll(state.systemAppBackupTypes)
                    for (app in targetApps) {
                        putIfAbsent(app.packageName, defaultTypes)
                    }
                }
            )
        }
    }

    fun setSystemAppBackupTypes(packageName: String, backupTypes: BackupTypes) {
        val sanitized = backupTypes.forSystemApp()
        mutateSystemApps { state ->
            state.copy(systemAppBackupTypes = state.systemAppBackupTypes + (packageName to sanitized))
        }
    }

    fun setSelectedSystemAppsBackupTypes(
        backupTypes: BackupTypes,
        targetPackageNames: Set<String>? = null
    ) {
        val sanitized = backupTypes.forSystemApp()
        mutateSystemApps { state ->
            val selectedPackageNames = state.systemApps
                .filter { app ->
                    app.isSelected && (targetPackageNames == null || app.packageName in targetPackageNames)
                }
                .map { it.packageName }
            state.copy(
                systemAppsBackupTypes = if (targetPackageNames == null) sanitized else state.systemAppsBackupTypes,
                systemAppBackupTypes = state.systemAppBackupTypes + selectedPackageNames.associateWith { sanitized }
            )
        }
    }

    fun addSystemAppExcludedPath(packageName: String, uriString: String) {
        val canonicalPath = StorageUtils.resolveCustomDirectoryPath(uriString) ?: uriString
        if (!isPathWithinAppRoots(canonicalPath, packageName)) {
            Toast.makeText(
                application,
                application.getString(R.string.app_exclusion_outside_app_roots),
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val newKey = StorageUtils.resolveCustomDirectoryKey(canonicalPath)
        val existing = readState().systemAppExcludedPaths[packageName].orEmpty()
        if (existing.any { StorageUtils.resolveCustomDirectoryKey(it.uri) == newKey }) {
            Toast.makeText(
                application,
                application.getString(R.string.custom_directories_already_added),
                Toast.LENGTH_LONG
            ).show()
            return
        }
        mutateSystemApps { state ->
            val current = state.systemAppExcludedPaths[packageName].orEmpty()
            state.copy(
                systemAppExcludedPaths = state.systemAppExcludedPaths + (packageName to (current + CustomDirectory(canonicalPath, true)))
            )
        }
    }

    fun toggleSystemAppExcludedPath(packageName: String, uriString: String) {
        mutateSystemApps { state ->
            val current = state.systemAppExcludedPaths[packageName].orEmpty()
            if (current.isEmpty()) return@mutateSystemApps state
            val updatedPaths = current.map {
                if (it.uri == uriString) it.copy(isSelected = !it.isSelected) else it
            }
            state.copy(systemAppExcludedPaths = state.systemAppExcludedPaths + (packageName to updatedPaths))
        }
    }

    fun removeSystemAppExcludedPath(packageName: String, uriString: String) {
        mutateSystemApps { state ->
            val current = state.systemAppExcludedPaths[packageName].orEmpty()
            if (current.isEmpty()) return@mutateSystemApps state
            val updatedPaths = current.filter { it.uri != uriString }
            val updatedMap = if (updatedPaths.isEmpty()) {
                state.systemAppExcludedPaths - packageName
            } else {
                state.systemAppExcludedPaths + (packageName to updatedPaths)
            }
            state.copy(systemAppExcludedPaths = updatedMap)
        }
    }

    fun setAppSortOrder(order: AppSortOrder) {
        if (readState().appSortOrder == order) return
        updateState { state ->
            state.copy(
                appSortOrder = order,
                apps = sortApps(state.apps, order)
            )
        }
    }

    fun toggleAppSelectionFilter(filter: BackupSelectionFilter) {
        updateState { it.copy(appFilter = it.appFilter.toggleSelection(filter)) }
    }

    fun toggleCustomSettingsFilter() {
        updateState { it.copy(appFilter = it.appFilter.toggleCustomSettingsOnly()) }
    }

    fun clearAppFilter() {
        updateState { if (!it.appFilter.isActive) it else it.copy(appFilter = BackupAppFilter()) }
    }

    fun setSelectAllApps(enabled: Boolean) {
        mutateApps { state ->
            if (state.selectAllApps == enabled) return@mutateApps state
            val updatedExcluded = if (enabled) {
                state.apps.filterNot { it.isSelected }.map { it.packageName }.toSet()
            } else {
                emptySet()
            }
            state.copy(
                selectAllApps = enabled,
                excludedPackageNames = updatedExcluded
            )
        }
    }

    fun toggleAppSelection(packageName: String) {
        mutateApps { state ->
            val updatedApps = state.apps.map { app ->
                if (app.packageName == packageName) app.copy(isSelected = !app.isSelected) else app
            }
            val updatedExcluded = if (state.selectAllApps) {
                val isNowSelected = updatedApps.firstOrNull { it.packageName == packageName }?.isSelected ?: true
                if (isNowSelected) state.excludedPackageNames - packageName else state.excludedPackageNames + packageName
            } else {
                emptySet()
            }
            state.copy(
                apps = updatedApps,
                excludedPackageNames = updatedExcluded,
                appBackupTypes = state.appBackupTypes.ensurePackage(packageName, state.backupTypes)
            )
        }
    }

    fun toggleAllApps(targetPackageNames: Set<String>? = null) {
        mutateApps { state -> toggleBackupAppsSelectionInState(state, targetPackageNames) }
    }

    fun setAppBackupTypes(packageName: String, backupTypes: BackupTypes) {
        mutateApps { state -> state.copy(appBackupTypes = state.appBackupTypes + (packageName to backupTypes)) }
    }

    fun setSelectedAppsBackupTypes(
        backupTypes: BackupTypes,
        targetPackageNames: Set<String>? = null
    ) {
        mutateApps { state -> setSelectedBackupAppsTypesInState(state, backupTypes, targetPackageNames) }
    }

    private fun mutateDefaultBackupTypes(transform: (BackupTypes) -> BackupTypes) {
        mutateApps { state -> state.copy(backupTypes = transform(state.backupTypes)) }
    }

    fun setBackupApk(value: Boolean) = mutateDefaultBackupTypes { it.copy(apk = value) }
    fun setBackupData(value: Boolean) = mutateDefaultBackupTypes { it.copy(data = value) }
    fun setBackupDeviceProtectedData(value: Boolean) = mutateDefaultBackupTypes { it.copy(deviceProtectedData = value) }
    fun setBackupExternalData(value: Boolean) = mutateDefaultBackupTypes { it.copy(externalData = value) }
    fun setBackupObb(value: Boolean) = mutateDefaultBackupTypes { it.copy(obb = value) }
    fun setBackupMedia(value: Boolean) = mutateDefaultBackupTypes { it.copy(media = value) }
    fun setBackupPermissions(value: Boolean) = mutateDefaultBackupTypes { it.copy(permissions = value) }
    fun setBackupSpecialAccess(value: Boolean) = mutateDefaultBackupTypes { it.copy(specialAccess = value) }
    fun setBackupAccessibility(value: Boolean) = mutateDefaultBackupTypes { it.copy(accessibility = value) }
    fun setBackupNetworkPolicy(value: Boolean) = mutateDefaultBackupTypes { it.copy(networkPolicy = value) }
    fun setBackupSsaid(value: Boolean) = mutateDefaultBackupTypes { it.copy(ssaid = value) }

    private var loadTagsJob: Job? = null

    fun loadAvailableTags(repoId: String?) {
        loadTagsJob?.cancel()
        val repo = tagRepository
        if (repoId == null || repo == null) {
            updateState { it.copy(availableTags = emptyList()) }
            return
        }
        loadTagsJob = scope.launch {
            val tags = repo.getTags(repoId)
            updateState { it.copy(availableTags = tags) }
        }
    }

    fun toggleBackupTag(tagName: String) {
        val normalized = BackupTagRules.normalizeTagName(tagName)
        if (normalized.isEmpty()) return
        mutateConfig { state ->
            val exists = state.backupTags.any { it.equals(normalized, ignoreCase = true) }
            val updated = if (exists) {
                state.backupTags.filterNot { it.equals(normalized, ignoreCase = true) }
            } else {
                state.backupTags + normalized
            }
            state.copy(backupTags = updated)
        }
    }

    fun toggleForgetTag(tagName: String) {
        val normalized = BackupTagRules.normalizeTagName(tagName)
        if (normalized.isEmpty()) return
        mutateForgetConfig { maintenance ->
            val current = maintenance.forgetTags
            val exists = current.any { it.equals(normalized, ignoreCase = true) }
            val updated = if (exists) {
                current.filterNot { it.equals(normalized, ignoreCase = true) }
            } else {
                current + normalized
            }
            maintenance.copy(forgetTags = updated)
        }
    }

    fun setForgetGroupByHost(enabled: Boolean) = mutateForgetConfig { it.copy(forgetGroupByHost = enabled) }

    fun setForgetGroupByTags(enabled: Boolean) = mutateForgetConfig { it.copy(forgetGroupByTags = enabled) }

    suspend fun createTag(
        repoId: String,
        name: String,
        colorArgb: Int,
        selectInBackup: Boolean = true,
        selectInForget: Boolean = false
    ): Result<BackupTag> {
        val repo = tagRepository ?: return Result.failure(IllegalStateException("TagRepository not configured"))
        loadTagsJob?.cancel()
        val result = repo.createTag(repoId, name, colorArgb)
        result.onSuccess { created ->
            val tags = repo.getTags(repoId)
            if (selectInForget) {
                clearForgetDryRun()
            }
            mutateConfig { state ->
                val updatedBackupTags = if (selectInBackup && state.backupTags.none { it.equals(created.name, ignoreCase = true) }) {
                    state.backupTags + created.name
                } else {
                    state.backupTags
                }
                val updatedForgetTags = if (selectInForget && state.maintenance.forgetTags.none { it.equals(created.name, ignoreCase = true) }) {
                    state.maintenance.forgetTags + created.name
                } else {
                    state.maintenance.forgetTags
                }
                state.copy(
                    availableTags = tags,
                    backupTags = updatedBackupTags,
                    maintenance = state.maintenance.copy(forgetTags = updatedForgetTags)
                )
            }
        }
        return result
    }

    suspend fun updateTagColor(repoId: String, name: String, colorArgb: Int): Result<BackupTag> {
        val repo = tagRepository ?: return Result.failure(IllegalStateException("TagRepository not configured"))
        loadTagsJob?.cancel()
        val result = repo.updateTagColor(repoId, name, colorArgb)
        result.onSuccess {
            val tags = repo.getTags(repoId)
            updateState { it.copy(availableTags = tags) }
        }
        return result
    }

    suspend fun deleteTag(repoId: String, name: String): Result<Unit> {
        val repo = tagRepository ?: return Result.failure(IllegalStateException("TagRepository not configured"))
        loadTagsJob?.cancel()
        val result = repo.deleteTag(repoId, name)
        result.onSuccess {
            val tags = repo.getTags(repoId)
            val normalized = BackupTagRules.normalizeTagName(name)
            val hadTagSelected = readState().backupTags.any { it.equals(normalized, ignoreCase = true) }
            if (hadTagSelected) {
                mutateConfig { state ->
                    state.copy(
                        availableTags = tags,
                        backupTags = state.backupTags.filterNot { it.equals(normalized, ignoreCase = true) }
                    )
                }
            } else {
                updateState { it.copy(availableTags = tags) }
            }
        }
        return result
    }

    fun inspectExecutionPermissions(
        config: RunTasksConfig,
        hasRoot: Boolean = rootRepository.hasRoot.value,
        hasShizuku: Boolean = false
    ): TaskExecutionPreflight {
        return inspectTaskExecutionPermissions(
            config = config,
            access = AccessSnapshot.current(application, root = hasRoot, shizuku = hasShizuku),
            installedPackageNames = if (config.selectAllApps) appInfoRepository.getInstalledUserPackageNames() else emptyList(),
            stringFor = application::getString
        )
    }

    fun validateForExecution(
        config: RunTasksConfig,
        repoKeyOverride: String? = null
    ): OperationProgress? {
        val hasMaintenanceTask = config.unlockRepo || config.forgetSnapshots || config.pruneRepo || config.checkRepo
        val hasCustomDirs = config.customDirectories.isNotEmpty()
        val hasContactsBackup = config.deviceData.contacts
        val hasCalendarBackup = config.deviceData.calendar
        val hasDeviceData = config.deviceData.anyEnabled()
        val backupAppsEnabled = config.backupEnabled
        val systemAppsEnabled = config.systemAppsBackupEnabled

        if (!backupAppsEnabled && !systemAppsEnabled && !hasCustomDirs && !hasDeviceData && !config.softkeystoreIdentity && !hasMaintenanceTask) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.maintenance_error_no_tasks),
                finalSummary = application.getString(R.string.maintenance_summary_no_tasks)
            )
        }

        if (hasContactsBackup && !config.deviceData.selectAllContactAccounts && config.deviceData.selectedContactAccountKeys.isEmpty()) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_contacts_none_selected),
                finalSummary = application.getString(R.string.summary_contacts_none_selected)
            )
        }

        if (hasCalendarBackup && !config.deviceData.selectAllCalendars && config.deviceData.selectedCalendarKeys.isEmpty()) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_calendar_none_selected),
                finalSummary = application.getString(R.string.summary_calendar_none_selected)
            )
        }

        if (config.forgetSnapshots && !config.forgetAllHosts && normalizeForgetHosts(config.forgetHosts).isEmpty()) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_no_forget_hosts_selected),
                finalSummary = application.getString(R.string.summary_no_forget_hosts_selected)
            )
        }

        if (backupAppsEnabled || systemAppsEnabled) {
            val hasSelectedUserApps = backupAppsEnabled && (config.selectAllApps || config.selectedPackageNames.isNotEmpty())
            val hasSelectedSystemApps = systemAppsEnabled && config.selectedSystemPackageNames.isNotEmpty()
            if (!hasSelectedUserApps && !hasSelectedSystemApps && !hasCustomDirs && !hasDeviceData && !config.softkeystoreIdentity) {
                return OperationProgress(
                    isFinished = true,
                    error = application.getString(R.string.error_no_items_selected),
                    finalSummary = application.getString(R.string.summary_no_items_selected)
                )
            }
            val hasSelectedUserBackupType = backupAppsEnabled && if (config.selectAllApps) {
                config.backupTypes.toUiModel().anyEnabled() ||
                    config.appBackupTypes.values.any { it.toUiModel().anyEnabled() }
            } else {
                config.selectedPackageNames.any { pkg ->
                    (config.appBackupTypes[pkg] ?: config.backupTypes).toUiModel().anyEnabled()
                }
            }
            val hasSelectedSystemBackupType = systemAppsEnabled && config.selectedSystemPackageNames.any { pkg ->
                (config.systemAppBackupTypes[pkg] ?: config.systemAppsBackupTypes).forSystemApp().anyEnabled()
            }
            val hasSelectedBackupType = hasSelectedUserBackupType ||
                hasSelectedSystemBackupType ||
                hasCustomDirs ||
                hasDeviceData ||
                config.softkeystoreIdentity
            if (!hasSelectedBackupType) {
                return OperationProgress(
                    isFinished = true,
                    error = application.getString(R.string.error_no_backup_types_selected),
                    finalSummary = application.getString(R.string.summary_no_backup_types_selected)
                )
            }
        }

        if (!resticBinaryManager.isInstalled) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_restic_not_installed),
                finalSummary = application.getString(R.string.summary_restic_binary_not_installed)
            )
        }

        val selectedRepoKey = repoKeyOverride ?: selectedRepoKeyProvider()
        val repository = selectedRepoKey?.let { repositoriesRepository.getRepositoryByKey(it) }
        if (selectedRepoKey == null || repository == null) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_no_backup_repository_selected),
                finalSummary = application.getString(R.string.summary_no_backup_repository_selected)
            )
        }

        repositoriesRepository.missingCredential(selectedRepoKey, repository)?.let { missing ->
            return OperationProgress(
                isFinished = true,
                error = application.getString(missing.errorRes),
                finalSummary = application.getString(missing.summaryRes)
            )
        }

        return null
    }

    fun recomputeConflicts(state: TaskConfigEditorState): TaskConfigEditorState {
        val selectedUserApps = if (state.backupEnabled) {
            state.apps.filter { it.isSelected }
        } else {
            emptyList()
        }
        val selectedSystemApps = if (state.systemAppsBackupEnabled) {
            state.systemApps.filter { it.isSelected }
        } else {
            emptyList()
        }
        val selectedApps = selectedUserApps + selectedSystemApps
        val selectedExcluded = if (state.customDirectoriesBackupEnabled) {
            state.excludedCustomDirectories.filter { it.isSelected }.map { it.uri }
        } else {
            emptyList()
        }

        if (selectedApps.isEmpty() || selectedExcluded.isEmpty()) {
            return if (state.exclusionConflicts.isEmpty()) state else state.copy(exclusionConflicts = emptyList())
        }

        if (selectedExcluded != cachedRawExclusions) {
            triggerBackgroundExclusionResolution(selectedExcluded)
        }

        val effectiveBackupTypes = state.backupTypes.toSelection()
        val appBackupTypes = state.appBackupTypes.mapValues { it.value.toSelection() }
        val currentUserId = DeviceUtils.currentUserId()

        val dummyRequest = BackupWorkRequest(
            repositoryKey = "",
            backupTypes = effectiveBackupTypes,
            selectedPackageNames = selectedUserApps.map { it.packageName },
            appBackupTypes = appBackupTypes,
            selectedSystemPackageNames = selectedSystemApps.map { it.packageName },
            systemAppsBackupTypes = state.systemAppsBackupTypes.forSystemApp().toSelection(),
            systemAppBackupTypes = state.systemAppBackupTypes.mapValues { it.value.forSystemApp().toSelection() },
            excludedCustomDirectories = selectedExcluded
        )
        val resolved = if (selectedExcluded == cachedRawExclusions) {
            cachedResolvedExclusions
        } else {
            selectedExcluded.mapNotNull { uri ->
                (StorageUtils.resolveCustomDirectoryPath(uri) ?: uri).trimEnd('/')
            }
        }
        val conflicts = findConflictingExclusions(selectedApps, dummyRequest, currentUserId, resolved)
        return state.copy(exclusionConflicts = conflicts)
    }

    private fun triggerBackgroundExclusionResolution(selectedExcluded: List<String>) {
        conflictResolutionJob?.cancel()
        conflictResolutionJob = scope.launch {
            val resolved = resolveExclusionPaths(selectedExcluded)
            cachedRawExclusions = selectedExcluded
            cachedResolvedExclusions = resolved
            updateState { recomputeConflicts(it) }
        }
    }

    private fun Map<String, BackupTypes>.ensurePackage(
        packageName: String,
        defaultTypes: BackupTypes
    ): Map<String, BackupTypes> {
        return if (containsKey(packageName)) this else this + (packageName to defaultTypes)
    }
}
