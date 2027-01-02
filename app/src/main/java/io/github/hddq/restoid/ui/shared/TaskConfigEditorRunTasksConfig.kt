package io.github.hddq.restoid.ui.shared

import android.content.Context
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupTagRules
import io.github.hddq.restoid.model.CustomDirectory
import io.github.hddq.restoid.model.ExcludePattern
import io.github.hddq.restoid.model.MaintenanceConfig
import io.github.hddq.restoid.work.DeviceDataBackupSelection
import io.github.hddq.restoid.work.RunTasksConfig
import io.github.hddq.restoid.work.AccessSnapshot
import io.github.hddq.restoid.work.missingAccess
import io.github.hddq.restoid.work.without
import io.github.hddq.restoid.work.anyEnabled
import io.github.hddq.restoid.work.forSystemApp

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
    val selectedPackages = if (actualBackupEnabled && !effectiveSelectAllApps) {
        effectiveSelectedPackageNames().sorted()
    } else {
        emptyList()
    }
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
        else -> selectedPackages.associateWith { (appBackupTypes[it] ?: backupTypes).toSelection() }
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
        selectedPackageNames = selectedPackages,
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
        excludedCustomPatterns = if (customDirectoriesBackupEnabled) excludedCustomPatterns.filter { it.isSelected }.map { it.pattern } else emptyList(),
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
        pendingSelectedPackages = if (config.selectAllApps) emptySet() else selectedPkgSet,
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
        customDirectoriesBackupEnabled = config.customDirectories.isNotEmpty() ||
            config.excludedCustomDirectories.isNotEmpty() ||
            config.excludedCustomPatterns.isNotEmpty(),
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
        excludedCustomPatterns = config.excludedCustomPatterns.map { ExcludePattern(it, true) },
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
        current.excludedCustomPatterns != initial.excludedCustomPatterns ||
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
