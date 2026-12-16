package io.github.hddq.restoid.ui.shared

import android.app.Application
import android.content.Context
import android.widget.Toast
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AppInfoRepository
import io.github.hddq.restoid.data.CalendarBackupRepository
import io.github.hddq.restoid.data.CallLogsBackupRepository
import io.github.hddq.restoid.data.ContactsBackupRepository
import io.github.hddq.restoid.data.MessagesBackupRepository
import io.github.hddq.restoid.data.ForgetDryRunResult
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
import io.github.hddq.restoid.work.anyEnabled
import io.github.hddq.restoid.work.withoutRoot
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
        appBackupTypes = targetApps.fold(state.appBackupTypes) { acc, app ->
            if (acc.containsKey(app.packageName)) acc else acc + (app.packageName to state.backupTypes)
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
    val maintenance: MaintenanceConfig = MaintenanceConfig(),
    val customDirectoriesBackupEnabled: Boolean = false,
    val deviceDataBackupEnabled: Boolean = false,
    val contactsBackupEnabled: Boolean = true,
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

data class SkippedTaskItem(
    val itemLabel: String,
    val reason: String
)

data class TaskPermissionSnapshot(
    val hasRoot: Boolean,
    val hasShizuku: Boolean,
    val hasAllFilesAccess: Boolean,
    val hasObbAccess: Boolean = true,
    val hasReadContacts: Boolean,
    val hasReadCallLog: Boolean,
    val hasReadSms: Boolean = true,
    val hasReadCalendar: Boolean,
    val supportsHealthConnectSdk: Boolean = true,
    val supportsHealthConnectEnv: Boolean = true,
    val supportsAndroidSettingsSdk: Boolean = true
)

data class TaskExecutionPreflight(
    val blockedItems: List<SkippedTaskItem>,
    val filteredConfig: RunTasksConfig,
    val hasRunnableTasks: Boolean
)

fun inspectTaskExecutionPermissions(
    config: RunTasksConfig,
    permissions: TaskPermissionSnapshot,
    stringFor: (Int) -> String
): TaskExecutionPreflight {
    val hasPrivilegedAccess = permissions.hasRoot || permissions.hasShizuku
    val blocked = mutableListOf<SkippedTaskItem>()

    val appTypes = if (config.backupEnabled) listOf(config.backupTypes) + config.appBackupTypes.values else emptyList()
    val limitAppTypes = { types: io.github.hddq.restoid.work.BackupTypeSelection ->
        if (permissions.hasRoot) types else types.withoutRoot(permissions.hasShizuku, permissions.hasObbAccess)
    }
    val filteredBackupTypes = limitAppTypes(config.backupTypes)
    val filteredAppBackupTypes = config.appBackupTypes.mapValues { limitAppTypes(it.value) }
    if (!permissions.hasRoot && !permissions.hasObbAccess && appTypes.any { it.obb }) {
        blocked += SkippedTaskItem(
            itemLabel = stringFor(R.string.backup_type_obb_data),
            reason = stringFor(R.string.obb_install_access_required)
        )
    }
    val appsBlocked = config.backupEnabled && !permissions.hasRoot &&
        (listOf(filteredBackupTypes) + filteredAppBackupTypes.values).none { it.anyEnabled() }

    val customDirsBlocked = config.customDirectories.isNotEmpty() && !permissions.hasRoot && !permissions.hasAllFilesAccess
    if (customDirsBlocked) {
        blocked += SkippedTaskItem(
            itemLabel = stringFor(R.string.run_tasks_custom_directories),
            reason = stringFor(R.string.permission_reason_all_files_access)
        )
    }

    val contactsBlocked = config.deviceData.contacts && !permissions.hasReadContacts
    if (contactsBlocked) {
        blocked += SkippedTaskItem(
            itemLabel = stringFor(R.string.device_data_contacts),
            reason = stringFor(R.string.device_data_contacts_permission_required)
        )
    }

    val callLogsBlocked = config.deviceData.callLogs && !permissions.hasReadCallLog
    if (callLogsBlocked) {
        blocked += SkippedTaskItem(
            itemLabel = stringFor(R.string.device_data_call_logs),
            reason = stringFor(R.string.device_data_call_logs_permission_required)
        )
    }

    val messagesBlocked = config.deviceData.messages && !permissions.hasReadSms
    if (messagesBlocked) {
        blocked += SkippedTaskItem(
            itemLabel = stringFor(R.string.device_data_messages),
            reason = stringFor(R.string.device_data_sms_permission_required)
        )
    }

    val calendarBlocked = config.deviceData.calendar && !permissions.hasReadCalendar
    if (calendarBlocked) {
        blocked += SkippedTaskItem(
            itemLabel = stringFor(R.string.device_data_calendar),
            reason = stringFor(R.string.device_data_calendar_permission_required)
        )
    }

    val healthConnectReasonRes = when {
        !config.deviceData.healthConnect -> null
        !permissions.supportsHealthConnectSdk -> R.string.device_data_health_connect_android_16_required
        !permissions.supportsHealthConnectEnv -> R.string.device_data_health_connect_primary_user_required
        !hasPrivilegedAccess -> R.string.device_data_privileged_access_required
        else -> null
    }
    if (healthConnectReasonRes != null) {
        blocked += SkippedTaskItem(
            itemLabel = stringFor(R.string.device_data_health_connect),
            reason = stringFor(healthConnectReasonRes)
        )
    }

    val androidSettingsReasonRes = when {
        !config.deviceData.androidSettings -> null
        !permissions.supportsAndroidSettingsSdk -> R.string.device_data_android_settings_android_11_required
        !hasPrivilegedAccess -> R.string.device_data_privileged_access_required
        else -> null
    }
    if (androidSettingsReasonRes != null) {
        blocked += SkippedTaskItem(
            itemLabel = stringFor(R.string.device_data_android_settings),
            reason = stringFor(androidSettingsReasonRes)
        )
    }

    val wifiNetworksBlocked = config.deviceData.wifiNetworks && !hasPrivilegedAccess
    if (wifiNetworksBlocked) {
        blocked += SkippedTaskItem(
            itemLabel = stringFor(R.string.device_data_wifi_networks),
            reason = stringFor(R.string.device_data_privileged_access_required)
        )
    }

    val filteredConfig = if (blocked.isEmpty() && permissions.hasRoot) {
        config
    } else {
        config.copy(
            backupEnabled = config.backupEnabled && !appsBlocked,
            selectedPackageNames = if (appsBlocked) emptyList() else config.selectedPackageNames,
            selectAllApps = config.selectAllApps && !appsBlocked,
            excludedPackageNames = if (appsBlocked) emptyList() else config.excludedPackageNames,
            backupTypes = filteredBackupTypes,
            appBackupTypes = if (appsBlocked) emptyMap() else filteredAppBackupTypes,
            appExcludedPaths = if (appsBlocked) emptyMap() else config.appExcludedPaths,
            customDirectories = if (customDirsBlocked) emptyList() else config.customDirectories,
            excludedCustomDirectories = if (customDirsBlocked) emptyList() else config.excludedCustomDirectories,
            deviceData = config.deviceData.copy(
                contacts = config.deviceData.contacts && !contactsBlocked,
                callLogs = config.deviceData.callLogs && !callLogsBlocked,
                messages = config.deviceData.messages && !messagesBlocked,
                calendar = config.deviceData.calendar && !calendarBlocked,
                healthConnect = config.deviceData.healthConnect && healthConnectReasonRes == null,
                androidSettings = config.deviceData.androidSettings && androidSettingsReasonRes == null,
                wifiNetworks = config.deviceData.wifiNetworks && !wifiNetworksBlocked
            )
        )
    }

    val hasRunnableTasks = filteredConfig.backupEnabled ||
        filteredConfig.customDirectories.isNotEmpty() ||
        filteredConfig.deviceData.anyEnabled() ||
        filteredConfig.unlockRepo ||
        filteredConfig.forgetSnapshots ||
        filteredConfig.pruneRepo ||
        filteredConfig.checkRepo

    return TaskExecutionPreflight(
        blockedItems = blocked,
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
    return RunTasksConfig(
        backupEnabled = actualBackupEnabled,
        backupTypes = defaultSelection,
        selectedPackageNames = if (actualBackupEnabled && !effectiveSelectAllApps) selectedApps.map { it.packageName } else emptyList(),
        selectAllApps = effectiveSelectAllApps,
        excludedPackageNames = effectiveExcluded,
        appBackupTypes = selectedAppTypes,
        appExcludedPaths = selectedAppExcludedPaths,
        customDirectories = if (customDirectoriesBackupEnabled) customDirectories.filter { it.isSelected }.map { it.uri } else emptyList(),
        excludedCustomDirectories = if (customDirectoriesBackupEnabled) excludedCustomDirectories.filter { it.isSelected }.map { it.uri } else emptyList(),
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
            wifiNetworks = deviceDataBackupEnabled && wifiNetworksBackupEnabled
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
        deviceDataBackupEnabled = config.deviceData.anyEnabled(),
        contactsBackupEnabled = if (config.deviceData.anyEnabled()) config.deviceData.contacts else true,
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
        customDirectories = config.customDirectories.map { CustomDirectory(it, true) },
        excludedCustomDirectories = config.excludedCustomDirectories.map { CustomDirectory(it, true) },
        backupTags = BackupTagRules.sanitizeBackupTags(config.backupTags)
    )
}

fun hasTaskConfigChanges(
    current: TaskConfigEditorState,
    initial: TaskConfigEditorState
): Boolean {
    return current.backupEnabled != initial.backupEnabled ||
        current.selectAllApps != initial.selectAllApps ||
        current.excludedPackageNames != initial.excludedPackageNames ||
        current.backupTypes != initial.backupTypes ||
        current.appBackupTypes != initial.appBackupTypes ||
        current.appExcludedPaths != initial.appExcludedPaths ||
        current.apps.associate { it.packageName to it.isSelected } != initial.apps.associate { it.packageName to it.isSelected } ||
        current.maintenance != initial.maintenance ||
        current.customDirectoriesBackupEnabled != initial.customDirectoriesBackupEnabled ||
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
            onAppsLoaded = onAppsLoaded
        )
    }

    fun applyRunTasksConfig(
        config: RunTasksConfig,
        reloadApps: Boolean = false,
        onAppsLoaded: ((List<AppInfo>, Map<String, BackupTypes>) -> Unit)? = null
    ) {
        val sessionId = ++appsLoadSessionId
        ++contactAccountsRefreshRequestId
        ++calendarRefreshRequestId
        forgetDryRunJob?.cancel()
        forgetDryRunJob = null
        val normalizedHosts = normalizeForgetHosts(config.forgetHosts)
        val existingApps = if (reloadApps) emptyList() else readState().apps
        updateState { state ->
            recomputeConflicts(
                state.withAppliedRunTasksConfig(config, existingApps = existingApps).copy(
                    isLoadingApps = existingApps.isEmpty(),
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

    fun loadInstalledApps(
        selectedPackageNames: List<String>? = null,
        selectAllDefault: Boolean? = null,
        excludedPackageNames: Set<String>? = null,
        savedAppBackupTypes: Map<String, BackupTypes> = emptyMap(),
        sessionId: Long = ++appsLoadSessionId,
        onAppsLoaded: ((List<AppInfo>, Map<String, BackupTypes>) -> Unit)? = null
    ) {
        scope.launch {
            updateState { it.copy(isLoadingApps = true) }
            val installedApps = appInfoRepository.getInstalledUserApps()
            if (appsLoadSessionId != sessionId) return@launch

            val stateSnapshot = readState()
            val currentSelection = stateSnapshot.apps.associate { it.packageName to it.isSelected }
            val currentBackupTypes = stateSnapshot.appBackupTypes
            val defaultBackupTypes = stateSnapshot.backupTypes
            val effectiveExcluded = excludedPackageNames ?: stateSnapshot.excludedPackageNames

            val mappedApps = installedApps.map { app ->
                val selected = when {
                    selectedPackageNames != null -> selectedPackageNames.contains(app.packageName)
                    selectAllDefault != null -> selectAllDefault && app.packageName !in effectiveExcluded
                    stateSnapshot.selectAllApps -> app.packageName !in effectiveExcluded
                    stateSnapshot.apps.isNotEmpty() -> currentSelection[app.packageName] ?: false
                    else -> false
                }
                app.copy(isSelected = selected)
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

    fun setCustomDirectoriesBackupEnabled(enabled: Boolean) {
        mutateConfig { recomputeConflicts(it.copy(customDirectoriesBackupEnabled = enabled)) }
    }

    fun setDeviceDataBackupEnabled(enabled: Boolean) {
        mutateConfig { it.copy(deviceDataBackupEnabled = enabled) }
    }

    private fun TaskConfigEditorState.hasAnyDeviceDataEnabled(): Boolean =
        (contactsBackupEnabled && (selectAllContactAccounts || selectedContactAccountKeys.isNotEmpty())) ||
            callLogsBackupEnabled ||
            messagesBackupEnabled ||
            (calendarBackupEnabled && (selectAllCalendars || selectedCalendarKeys.isNotEmpty())) ||
            healthConnectBackupEnabled ||
            androidSettingsBackupEnabled ||
            wifiNetworksBackupEnabled

    private fun MaintenanceConfig.hasValidForgetSelection(): Boolean =
        (keepLast > 0 || keepDaily > 0 || keepWeekly > 0 || keepMonthly > 0 || keepYearly > 0) &&
            (forgetAllHosts || forgetHosts.isNotEmpty())

    private fun TaskConfigEditorState.hasEffectiveAppBackupSelection(): Boolean {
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

    fun setContactsBackupEnabled(enabled: Boolean) {
        mutateConfig { state ->
            val updated = state.copy(contactsBackupEnabled = enabled)
            updated.copy(deviceDataBackupEnabled = updated.hasAnyDeviceDataEnabled())
        }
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
        mutateConfig { state ->
            val allSelected = state.selectAllContactAccounts ||
                (state.availableContactAccounts.isNotEmpty() && state.availableContactAccounts.all { it.selectionKey in state.selectedContactAccountKeys })
            val newSelectAll = !allSelected
            val updated = state.copy(
                selectAllContactAccounts = newSelectAll,
                selectedContactAccountKeys = emptySet()
            )
            updated.copy(deviceDataBackupEnabled = updated.hasAnyDeviceDataEnabled())
        }
    }

    fun toggleContactAccount(selectionKey: String) {
        mutateConfig { state ->
            val allKeys = state.availableContactAccounts.map { it.selectionKey }.toSet()
            val currentKeys = if (state.selectAllContactAccounts) allKeys else state.selectedContactAccountKeys
            val updatedKeys = if (selectionKey in currentKeys) currentKeys - selectionKey else currentKeys + selectionKey
            val newSelectAll = allKeys.isNotEmpty() && allKeys.all { it in updatedKeys }
            val persistedKeys = if (newSelectAll) emptySet() else updatedKeys
            val updated = state.copy(
                selectAllContactAccounts = newSelectAll,
                selectedContactAccountKeys = persistedKeys
            )
            updated.copy(deviceDataBackupEnabled = updated.hasAnyDeviceDataEnabled())
        }
    }

    fun setCallLogsBackupEnabled(enabled: Boolean) {
        mutateConfig { state ->
            val updated = state.copy(callLogsBackupEnabled = enabled)
            updated.copy(deviceDataBackupEnabled = updated.hasAnyDeviceDataEnabled())
        }
    }

    fun setMessagesBackupEnabled(enabled: Boolean) {
        mutateConfig { state ->
            val updated = state.copy(messagesBackupEnabled = enabled)
            updated.copy(deviceDataBackupEnabled = updated.hasAnyDeviceDataEnabled())
        }
    }

    fun setMessagesIncludeMms(includeMms: Boolean) {
        mutateConfig { state ->
            state.copy(
                messagesIncludeMms = includeMms,
                deviceDataBackupEnabled = state.deviceDataBackupEnabled || state.hasAnyDeviceDataEnabled()
            )
        }
    }

    fun setCalendarBackupEnabled(enabled: Boolean) {
        mutateConfig { state ->
            val updated = state.copy(calendarBackupEnabled = enabled)
            updated.copy(deviceDataBackupEnabled = updated.hasAnyDeviceDataEnabled())
        }
        if (enabled) {
            refreshCalendars()
        }
    }

    fun setHealthConnectBackupEnabled(enabled: Boolean) {
        mutateConfig { state ->
            val updated = state.copy(healthConnectBackupEnabled = enabled)
            updated.copy(deviceDataBackupEnabled = updated.hasAnyDeviceDataEnabled())
        }
    }

    fun setAndroidSettingsBackupEnabled(enabled: Boolean) {
        mutateConfig { state ->
            val updated = state.copy(androidSettingsBackupEnabled = enabled)
            updated.copy(deviceDataBackupEnabled = updated.hasAnyDeviceDataEnabled())
        }
    }

    fun setWifiNetworksBackupEnabled(enabled: Boolean) {
        mutateConfig { state ->
            val updated = state.copy(wifiNetworksBackupEnabled = enabled)
            updated.copy(deviceDataBackupEnabled = updated.hasAnyDeviceDataEnabled())
        }
    }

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
        mutateConfig { state ->
            val allSelected = state.selectAllCalendars ||
                (state.availableCalendars.isNotEmpty() && state.availableCalendars.all { it.selectionKey in state.selectedCalendarKeys })
            val newSelectAll = !allSelected
            val updated = state.copy(
                selectAllCalendars = newSelectAll,
                selectedCalendarKeys = emptySet()
            )
            updated.copy(deviceDataBackupEnabled = updated.hasAnyDeviceDataEnabled())
        }
    }

    fun toggleCalendar(selectionKey: String) {
        mutateConfig { state ->
            val allKeys = state.availableCalendars.map { it.selectionKey }.toSet()
            val currentKeys = if (state.selectAllCalendars) allKeys else state.selectedCalendarKeys
            val updatedKeys = if (selectionKey in currentKeys) currentKeys - selectionKey else currentKeys + selectionKey
            val newSelectAll = allKeys.isNotEmpty() && allKeys.all { it in updatedKeys }
            val persistedKeys = if (newSelectAll) emptySet() else updatedKeys
            val updated = state.copy(
                selectAllCalendars = newSelectAll,
                selectedCalendarKeys = persistedKeys
            )
            updated.copy(deviceDataBackupEnabled = updated.hasAnyDeviceDataEnabled())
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

        mutateConfig { state ->
            recomputeConflicts(
                state.copy(
                    customDirectories = state.customDirectories + CustomDirectory(uriString, true),
                    customDirectoriesBackupEnabled = true
                )
            )
        }
    }

    fun toggleCustomDirectory(uriString: String) {
        mutateConfig { state ->
            val updated = state.customDirectories.map {
                if (it.uri == uriString) it.copy(isSelected = !it.isSelected) else it
            }
            recomputeConflicts(
                state.copy(
                    customDirectories = updated,
                    customDirectoriesBackupEnabled = updated.any { it.isSelected } || state.excludedCustomDirectories.any { it.isSelected }
                )
            )
        }
    }

    fun removeCustomDirectory(uriString: String) {
        mutateConfig { state ->
            val updated = state.customDirectories.filter { it.uri != uriString }
            recomputeConflicts(
                state.copy(
                    customDirectories = updated,
                    customDirectoriesBackupEnabled = updated.any { it.isSelected } || state.excludedCustomDirectories.any { it.isSelected }
                )
            )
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

        mutateConfig { state ->
            recomputeConflicts(
                state.copy(
                    excludedCustomDirectories = state.excludedCustomDirectories + CustomDirectory(uriString, true),
                    customDirectoriesBackupEnabled = true
                )
            )
        }
    }

    fun toggleExcludedCustomDirectory(uriString: String) {
        mutateConfig { state ->
            val updated = state.excludedCustomDirectories.map {
                if (it.uri == uriString) it.copy(isSelected = !it.isSelected) else it
            }
            recomputeConflicts(
                state.copy(
                    excludedCustomDirectories = updated,
                    customDirectoriesBackupEnabled = state.customDirectories.any { it.isSelected } || updated.any { it.isSelected }
                )
            )
        }
    }

    fun removeExcludedCustomDirectory(uriString: String) {
        mutateConfig { state ->
            val updated = state.excludedCustomDirectories.filter { it.uri != uriString }
            recomputeConflicts(
                state.copy(
                    excludedCustomDirectories = updated,
                    customDirectoriesBackupEnabled = state.customDirectories.any { it.isSelected } || updated.any { it.isSelected }
                )
            )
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
        mutateConfig { state ->
            val current = state.appExcludedPaths[packageName].orEmpty()
            val updated = state.copy(
                appExcludedPaths = state.appExcludedPaths + (packageName to (current + CustomDirectory(canonicalPath, true)))
            )
            recomputeConflicts(updated.copy(backupEnabled = updated.hasEffectiveAppBackupSelection()))
        }
    }

    fun toggleAppExcludedPath(packageName: String, uriString: String) {
        mutateConfig { state ->
            val current = state.appExcludedPaths[packageName].orEmpty()
            if (current.isEmpty()) return@mutateConfig state
            val updatedPaths = current.map {
                if (it.uri == uriString) it.copy(isSelected = !it.isSelected) else it
            }
            val updated = state.copy(appExcludedPaths = state.appExcludedPaths + (packageName to updatedPaths))
            recomputeConflicts(updated.copy(backupEnabled = updated.hasEffectiveAppBackupSelection()))
        }
    }

    fun removeAppExcludedPath(packageName: String, uriString: String) {
        mutateConfig { state ->
            val current = state.appExcludedPaths[packageName].orEmpty()
            if (current.isEmpty()) return@mutateConfig state
            val updatedPaths = current.filter { it.uri != uriString }
            val updatedMap = if (updatedPaths.isEmpty()) {
                state.appExcludedPaths - packageName
            } else {
                state.appExcludedPaths + (packageName to updatedPaths)
            }
            val updated = state.copy(appExcludedPaths = updatedMap)
            recomputeConflicts(updated.copy(backupEnabled = updated.hasEffectiveAppBackupSelection()))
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

    fun toggleAllForgetHosts() {
        clearForgetDryRun()
        forgetHostsController.toggleAll()
        mutateConfig { it.copy(maintenance = it.maintenance.copy(forgetSnapshots = it.maintenance.hasValidForgetSelection())) }
    }

    fun toggleForgetHost(hostname: String) {
        clearForgetDryRun()
        forgetHostsController.toggleHost(hostname)
        mutateConfig { it.copy(maintenance = it.maintenance.copy(forgetSnapshots = it.maintenance.hasValidForgetSelection())) }
    }

    fun addCustomForgetHost(hostname: String) {
        clearForgetDryRun()
        forgetHostsController.addCustomHost(hostname)
        mutateConfig { it.copy(maintenance = it.maintenance.copy(forgetSnapshots = it.maintenance.hasValidForgetSelection())) }
    }

    fun removeCustomForgetHost(hostname: String) {
        clearForgetDryRun()
        forgetHostsController.removeCustomHost(hostname)
        mutateConfig { it.copy(maintenance = it.maintenance.copy(forgetSnapshots = it.maintenance.hasValidForgetSelection())) }
    }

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
        mutateConfig { state ->
            if (state.selectAllApps == enabled) return@mutateConfig state
            val updatedExcluded = if (enabled) {
                state.apps.filterNot { it.isSelected }.map { it.packageName }.toSet()
            } else {
                emptySet()
            }
            val updated = state.copy(
                selectAllApps = enabled,
                excludedPackageNames = updatedExcluded
            )
            recomputeConflicts(updated.copy(backupEnabled = updated.hasEffectiveAppBackupSelection()))
        }
    }

    fun toggleAppSelection(packageName: String) {
        mutateConfig { state ->
            val updatedApps = state.apps.map { app ->
                if (app.packageName == packageName) app.copy(isSelected = !app.isSelected) else app
            }
            val updatedExcluded = if (state.selectAllApps) {
                val isNowSelected = updatedApps.firstOrNull { it.packageName == packageName }?.isSelected ?: true
                if (isNowSelected) state.excludedPackageNames - packageName else state.excludedPackageNames + packageName
            } else {
                emptySet()
            }
            val updated = state.copy(
                apps = updatedApps,
                excludedPackageNames = updatedExcluded,
                appBackupTypes = state.appBackupTypes.ensurePackage(packageName, state.backupTypes)
            )
            recomputeConflicts(updated.copy(backupEnabled = updated.hasEffectiveAppBackupSelection()))
        }
    }

    fun toggleAllApps(targetPackageNames: Set<String>? = null) {
        mutateConfig { state ->
            val toggled = toggleBackupAppsSelectionInState(state, targetPackageNames)
            recomputeConflicts(toggled.copy(backupEnabled = toggled.hasEffectiveAppBackupSelection()))
        }
    }

    fun setAppBackupTypes(packageName: String, backupTypes: BackupTypes) {
        mutateConfig { state ->
            val updated = state.copy(appBackupTypes = state.appBackupTypes + (packageName to backupTypes))
            recomputeConflicts(updated.copy(backupEnabled = updated.hasEffectiveAppBackupSelection()))
        }
    }

    fun setSelectedAppsBackupTypes(
        backupTypes: BackupTypes,
        targetPackageNames: Set<String>? = null
    ) {
        mutateConfig { state ->
            val updated = setSelectedBackupAppsTypesInState(state, backupTypes, targetPackageNames)
            recomputeConflicts(updated.copy(backupEnabled = updated.hasEffectiveAppBackupSelection()))
        }
    }

    private fun mutateDefaultBackupTypes(transform: (BackupTypes) -> BackupTypes) {
        mutateConfig { state ->
            val updated = state.copy(backupTypes = transform(state.backupTypes))
            recomputeConflicts(updated.copy(backupEnabled = updated.hasEffectiveAppBackupSelection()))
        }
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
        val hasAllFilesAccess = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            android.os.Environment.isExternalStorageManager()
        } else {
            true
        }
        return inspectTaskExecutionPermissions(
            config = config,
            permissions = TaskPermissionSnapshot(
                hasRoot = hasRoot,
                hasShizuku = hasShizuku,
                hasAllFilesAccess = hasAllFilesAccess,
                hasObbAccess = DeviceUtils.hasObbAccess(),
                hasReadContacts = contactsBackupRepository.hasReadContactsPermission(),
                hasReadCallLog = CallLogsBackupRepository(application).hasReadCallLogPermission(),
                hasReadSms = MessagesBackupRepository(application).hasReadSmsPermission(),
                hasReadCalendar = calendarBackupRepository.hasReadCalendarPermission(),
                supportsHealthConnectSdk = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedSdk(),
                supportsHealthConnectEnv = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedEnvironment(),
                supportsAndroidSettingsSdk = io.github.hddq.restoid.data.AndroidSettingsBackupRepository.isSupportedSdk()
            ),
            stringFor = application::getString
        )
    }

    fun validateForExecution(
        config: RunTasksConfig,
        hasRoot: Boolean = rootRepository.hasRoot.value,
        hasShizuku: Boolean = false,
        repoKeyOverride: String? = null
    ): OperationProgress? {
        val hasMaintenanceTask = config.unlockRepo || config.forgetSnapshots || config.pruneRepo || config.checkRepo
        val hasCustomDirs = config.customDirectories.isNotEmpty()
        val hasContactsBackup = config.deviceData.contacts
        val hasCallLogsBackup = config.deviceData.callLogs
        val hasMessagesBackup = config.deviceData.messages
        val hasCalendarBackup = config.deviceData.calendar
        val hasHealthConnectBackup = config.deviceData.healthConnect
        val hasAndroidSettingsBackup = config.deviceData.androidSettings
        val hasWifiNetworksBackup = config.deviceData.wifiNetworks
        val hasDeviceData = config.deviceData.anyEnabled()
        val backupAppsEnabled = config.backupEnabled

        if (!backupAppsEnabled && !hasCustomDirs && !hasDeviceData && !hasMaintenanceTask) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.maintenance_error_no_tasks),
                finalSummary = application.getString(R.string.maintenance_summary_no_tasks)
            )
        }

        if (hasContactsBackup && !contactsBackupRepository.hasReadContactsPermission()) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_contacts_read_permission_required),
                finalSummary = application.getString(R.string.summary_contacts_read_permission_required)
            )
        }

        if (hasContactsBackup && !config.deviceData.selectAllContactAccounts && config.deviceData.selectedContactAccountKeys.isEmpty()) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_contacts_none_selected),
                finalSummary = application.getString(R.string.summary_contacts_none_selected)
            )
        }

        if (hasCallLogsBackup && !CallLogsBackupRepository(application).hasReadCallLogPermission()) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_call_logs_read_permission_required),
                finalSummary = application.getString(R.string.summary_call_logs_read_permission_required)
            )
        }

        if (hasMessagesBackup && !MessagesBackupRepository(application).hasReadSmsPermission()) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_sms_read_permission_required),
                finalSummary = application.getString(R.string.summary_sms_read_permission_required)
            )
        }

        if (hasCalendarBackup && !calendarBackupRepository.hasReadCalendarPermission()) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_calendar_read_permission_required),
                finalSummary = application.getString(R.string.summary_calendar_read_permission_required)
            )
        }

        if (hasCalendarBackup && !config.deviceData.selectAllCalendars && config.deviceData.selectedCalendarKeys.isEmpty()) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_calendar_none_selected),
                finalSummary = application.getString(R.string.summary_calendar_none_selected)
            )
        }

        if (hasHealthConnectBackup && !hasRoot && !hasShizuku) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_privileged_access_required),
                finalSummary = application.getString(R.string.summary_privileged_access_required)
            )
        }

        if ((hasAndroidSettingsBackup || hasWifiNetworksBackup) && !hasRoot && !hasShizuku) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_privileged_access_required),
                finalSummary = application.getString(R.string.summary_privileged_access_required)
            )
        }

        if (config.forgetSnapshots && !config.forgetAllHosts && normalizeForgetHosts(config.forgetHosts).isEmpty()) {
            return OperationProgress(
                isFinished = true,
                error = application.getString(R.string.error_no_forget_hosts_selected),
                finalSummary = application.getString(R.string.summary_no_forget_hosts_selected)
            )
        }

        if (backupAppsEnabled) {
            val hasSelectedApps = config.selectAllApps || config.selectedPackageNames.isNotEmpty()
            if (!hasSelectedApps && !hasCustomDirs && !hasDeviceData) {
                return OperationProgress(
                    isFinished = true,
                    error = application.getString(R.string.error_no_items_selected),
                    finalSummary = application.getString(R.string.summary_no_items_selected)
                )
            }
            val hasSelectedBackupType = if (config.selectAllApps) {
                config.backupTypes.toUiModel().anyEnabled() ||
                    config.appBackupTypes.values.any { it.toUiModel().anyEnabled() }
            } else {
                config.selectedPackageNames.any { pkg ->
                    (config.appBackupTypes[pkg] ?: config.backupTypes).toUiModel().anyEnabled()
                }
            } || hasCustomDirs || hasDeviceData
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
        val selectedApps = if (state.backupEnabled) {
            state.apps.filter { it.isSelected }
        } else {
            emptyList()
        }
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
            selectedPackageNames = selectedApps.map { it.packageName },
            appBackupTypes = appBackupTypes,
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
