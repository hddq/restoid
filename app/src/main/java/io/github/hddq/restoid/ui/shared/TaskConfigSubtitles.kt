package io.github.hddq.restoid.ui.shared

import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupTagRules

fun buildSystemAppsBackupSubtitle(
    editor: TaskConfigEditorState,
    context: android.content.Context
): String {
    val selectedPackages = editor.effectiveSelectedSystemPackageNames()
    val defaultTypes = editor.systemAppsBackupTypes.forSystemApp()
    var firstType: BackupTypes? = null
    var isMixed = false
    for (pkg in selectedPackages) {
        val type = (editor.systemAppBackupTypes[pkg] ?: defaultTypes).forSystemApp()
        if (firstType == null) {
            firstType = type
        } else if (firstType != type) {
            isMixed = true
            break
        }
    }
    val typesSummary = if (isMixed) {
        context.getString(R.string.backup_types_mixed)
    } else {
        buildBackupTypesSummary(firstType ?: defaultTypes, context)
    }
    return context.getString(
        R.string.run_tasks_backup_subtitle,
        selectedPackages.size,
        typesSummary
    )
}

fun buildBackupSubtitle(
    apps: List<AppInfo>,
    appBackupTypes: Map<String, BackupTypes>,
    defaultBackupTypes: BackupTypes,
    context: android.content.Context,
    selectAllApps: Boolean = false,
    excludedCount: Int = 0
): String {
    val typesSummary = buildSelectedBackupTypesSummary(apps, appBackupTypes, defaultBackupTypes, context)
    if (apps.isEmpty() && selectAllApps) {
        val appsLabel = if (excludedCount == 0) {
            context.getString(R.string.preset_summary_all_apps)
        } else {
            context.resources.getQuantityString(
                R.plurals.preset_summary_all_apps_except_count,
                excludedCount,
                excludedCount
            )
        }
        return context.getString(R.string.run_tasks_backup_subtitle_all_apps, appsLabel, typesSummary)
    }
    val selectedCount = apps.count { it.isSelected }
    return context.getString(
        R.string.run_tasks_backup_subtitle,
        selectedCount,
        typesSummary
    )
}

fun buildBackupTypesSummary(backupTypes: BackupTypes, context: android.content.Context): String {
    val types = buildList {
        if (backupTypes.apk) add(context.getString(R.string.backup_type_apk))
        if (backupTypes.data) add(context.getString(R.string.backup_type_data))
        if (backupTypes.deviceProtectedData) add(context.getString(R.string.backup_type_device_protected_data))
        if (backupTypes.noBackupData && (backupTypes.data || backupTypes.deviceProtectedData)) {
            add(context.getString(R.string.backup_type_no_backup_data))
        }
        if (backupTypes.externalData) add(context.getString(R.string.backup_type_external_data))
        if (backupTypes.obb) add(context.getString(R.string.backup_type_obb_data))
        if (backupTypes.media) add(context.getString(R.string.backup_type_media_data))
        if (backupTypes.permissions) add(context.getString(R.string.backup_type_permissions))
        if (backupTypes.specialAccess) add(context.getString(R.string.backup_type_special_access))
        if (backupTypes.accessibility) add(context.getString(R.string.backup_type_accessibility))
        if (backupTypes.networkPolicy) add(context.getString(R.string.backup_type_network_policy))
        if (backupTypes.ssaid) add(context.getString(R.string.backup_type_ssaid))
        if (backupTypes.softwareKeys) add(context.getString(R.string.backup_type_software_keys))
    }.joinToString(", ")

    return types.ifBlank { context.getString(R.string.backup_types_none) }
}

fun buildSelectedBackupTypesSummary(
    apps: List<AppInfo>,
    appBackupTypes: Map<String, BackupTypes>,
    defaultBackupTypes: BackupTypes,
    context: android.content.Context
): String {
    var firstType: BackupTypes? = null
    for (app in apps) {
        if (!app.isSelected) continue
        val type = appBackupTypes[app.packageName] ?: defaultBackupTypes
        if (firstType == null) {
            firstType = type
        } else if (firstType != type) {
            return context.getString(R.string.backup_types_mixed)
        }
    }
    return buildBackupTypesSummary(firstType ?: defaultBackupTypes, context)
}

fun selectedBulkBackupTypes(
    apps: List<AppInfo>,
    appBackupTypes: Map<String, BackupTypes>,
    defaultBackupTypes: BackupTypes
): BackupTypes {
    return apps
        .firstOrNull { it.isSelected }
        ?.let { appBackupTypes[it.packageName] ?: defaultBackupTypes }
        ?: defaultBackupTypes
}

fun buildForgetSubtitle(config: io.github.hddq.restoid.model.MaintenanceConfig, context: android.content.Context): String {
    val policyText = context.getString(
        R.string.run_tasks_forget_subtitle,
        config.keepLast,
        config.keepDaily,
        config.keepWeekly,
        config.keepMonthly,
        config.keepYearly
    )
    val parts = mutableListOf(policyText)
    if (!config.forgetAllHosts) {
        val selectedHosts = normalizeForgetHosts(config.forgetHosts)
        val hostsText = when (selectedHosts.size) {
            0 -> context.getString(R.string.forget_hosts_subtitle_none)
            1 -> context.getString(R.string.forget_hosts_subtitle_single, selectedHosts.first())
            else -> context.resources.getQuantityString(
                R.plurals.forget_hosts_subtitle_count,
                selectedHosts.size,
                selectedHosts.size
            )
        }
        parts.add(hostsText)
    }
    val selectedTags = BackupTagRules.sanitizeBackupTags(config.forgetTags)
    if (selectedTags.isNotEmpty()) {
        val tagsText = if (selectedTags.size == 1) {
            selectedTags.first()
        } else {
            context.resources.getQuantityString(
                R.plurals.forget_tags_subtitle_count,
                selectedTags.size,
                selectedTags.size
            )
        }
        parts.add(tagsText)
    }
    return parts.joinToString(" · ")
}

fun buildCheckSubtitle(config: io.github.hddq.restoid.model.MaintenanceConfig, context: android.content.Context): String {
    return if (config.readData) {
        context.getString(R.string.maintenance_read_all_data)
    } else {
        context.getString(R.string.run_tasks_check_metadata_only)
    }
}

fun buildCustomDirectoriesSubtitle(directories: List<io.github.hddq.restoid.model.CustomDirectory>, context: android.content.Context): String {
    val selectedCount = directories.count { it.isSelected }
    return if (selectedCount == 0) {
        context.getString(io.github.hddq.restoid.R.string.run_tasks_custom_directories_subtitle_none)
    } else {
        context.resources.getQuantityString(
            io.github.hddq.restoid.R.plurals.run_tasks_custom_directories_subtitle_count,
            selectedCount,
            selectedCount
        )
    }
}

fun buildCustomDirectoriesSubtitle(
    directories: List<io.github.hddq.restoid.model.CustomDirectory>,
    excludedDirectories: List<io.github.hddq.restoid.model.CustomDirectory>,
    context: android.content.Context,
    excludedPatterns: List<io.github.hddq.restoid.model.ExcludePattern> = emptyList()
): String {
    val selectedCount = directories.count { it.isSelected }
    val excludedCount = excludedDirectories.count { it.isSelected } + excludedPatterns.count { it.isSelected }
    return when {
        selectedCount == 0 && excludedCount > 0 -> {
            context.getString(io.github.hddq.restoid.R.string.run_tasks_custom_directories_subtitle_exclusions_only, excludedCount)
        }
        selectedCount == 0 -> {
            context.getString(io.github.hddq.restoid.R.string.run_tasks_custom_directories_subtitle_none)
        }
        excludedCount > 0 -> {
            context.resources.getQuantityString(
                io.github.hddq.restoid.R.plurals.run_tasks_custom_directories_subtitle_with_exclusions,
                selectedCount,
                selectedCount,
                excludedCount
            )
        }
        else -> {
            context.resources.getQuantityString(
                io.github.hddq.restoid.R.plurals.run_tasks_custom_directories_subtitle_count,
                selectedCount,
                selectedCount
            )
        }
    }
}

fun buildDeviceDataSubtitle(
    contactsEnabled: Boolean,
    callLogsEnabled: Boolean,
    messagesEnabled: Boolean = false,
    calendarEnabled: Boolean = false,
    healthConnectEnabled: Boolean = false,
    androidSettingsEnabled: Boolean = false,
    wifiNetworksEnabled: Boolean = false,
    wallpaperEnabled: Boolean = false,
    deviceDataBackupEnabled: Boolean,
    hasReadContactsPermission: Boolean,
    hasReadCallLogPermission: Boolean,
    hasReadSmsPermission: Boolean = true,
    hasReadCalendarPermission: Boolean = true,
    hasRoot: Boolean = true,
    hasShizuku: Boolean = false,
    hasWallpaperAccess: Boolean = true,
    context: android.content.Context
): String {
    if (!contactsEnabled &&
        !callLogsEnabled &&
        !messagesEnabled &&
        !calendarEnabled &&
        !healthConnectEnabled &&
        !androidSettingsEnabled &&
        !wifiNetworksEnabled &&
        !wallpaperEnabled
    ) {
        return context.getString(R.string.device_data_none_selected)
    }
    if (deviceDataBackupEnabled) {
        val hasPrivilegedAccess = hasRoot || hasShizuku
        val isHealthConnectSupportedSdk = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedSdk()
        val isHealthConnectSupportedEnv = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedEnvironment()
        val isAndroidSettingsSupportedSdk = io.github.hddq.restoid.data.AndroidSettingsBackupRepository.isSupportedSdk()
        val missingContacts = contactsEnabled && !hasReadContactsPermission
        val missingCallLogs = callLogsEnabled && !hasReadCallLogPermission
        val missingMessages = messagesEnabled && !hasReadSmsPermission
        val missingCalendar = calendarEnabled && !hasReadCalendarPermission
        val missingHealthConnectSdk = healthConnectEnabled && !isHealthConnectSupportedSdk
        val missingHealthConnectPrimaryUser = healthConnectEnabled && isHealthConnectSupportedSdk && !isHealthConnectSupportedEnv
        val missingAndroidSettingsSdk = androidSettingsEnabled && !isAndroidSettingsSupportedSdk
        val missingPrivileged = (
            (androidSettingsEnabled && isAndroidSettingsSupportedSdk) ||
                wifiNetworksEnabled ||
                (healthConnectEnabled && isHealthConnectSupportedEnv)
            ) && !hasPrivilegedAccess
        val missingWallpaper = wallpaperEnabled && !hasWallpaperAccess
        val missingCount = listOf(
            missingContacts,
            missingCallLogs,
            missingMessages,
            missingCalendar,
            missingHealthConnectSdk,
            missingHealthConnectPrimaryUser,
            missingAndroidSettingsSdk,
            missingPrivileged,
            missingWallpaper
        ).count { it }
        when {
            missingCount > 1 -> return context.getString(R.string.device_data_permissions_required)
            missingContacts -> return context.getString(R.string.device_data_contacts_permission_required)
            missingCallLogs -> return context.getString(R.string.device_data_call_logs_permission_required)
            missingMessages -> return context.getString(R.string.device_data_sms_permission_required)
            missingCalendar -> return context.getString(R.string.device_data_calendar_permission_required)
            missingHealthConnectSdk -> return context.getString(R.string.device_data_health_connect_android_16_required)
            missingHealthConnectPrimaryUser -> return context.getString(R.string.device_data_health_connect_primary_user_required)
            missingAndroidSettingsSdk -> return context.getString(R.string.device_data_android_settings_android_11_required)
            missingPrivileged -> return context.getString(R.string.device_data_privileged_access_required)
            missingWallpaper -> return context.getString(R.string.permission_reason_all_files_access)
        }
    }
    return buildList {
        if (contactsEnabled) add(context.getString(R.string.device_data_contacts))
        if (callLogsEnabled) add(context.getString(R.string.device_data_call_logs))
        if (messagesEnabled) add(context.getString(R.string.device_data_messages))
        if (calendarEnabled) add(context.getString(R.string.device_data_calendar))
        if (healthConnectEnabled) add(context.getString(R.string.device_data_health_connect))
        if (androidSettingsEnabled) add(context.getString(R.string.device_data_android_settings))
        if (wifiNetworksEnabled) add(context.getString(R.string.device_data_wifi_networks))
        if (wallpaperEnabled) add(context.getString(R.string.device_data_wallpaper))
    }.joinToString(", ")
}
