package io.github.hddq.restoid.data

import android.content.Context
import io.github.hddq.restoid.ui.shared.BackupTypes
import io.github.hddq.restoid.ui.shared.TaskConfigEditorState
import io.github.hddq.restoid.model.MaintenanceConfig
import io.github.hddq.restoid.ui.restore.RestoreTypes
import io.github.hddq.restoid.util.DeviceUtils
import io.github.hddq.restoid.util.LenientJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

class PreferencesRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("user_preferences", Context.MODE_PRIVATE)
        .also(LegacyContentUriMigration::migratePreferences) // LEGACY_CONTENT_URI_MIGRATION
    private val defaultEditorState = TaskConfigEditorState()
    private val defaultMaintenance = defaultEditorState.maintenance
    private val _allowExternalIntents = MutableStateFlow(loadAllowExternalIntents())
    val allowExternalIntents: StateFlow<Boolean> = _allowExternalIntents.asStateFlow()
    private val _requireAppUnlock = MutableStateFlow(loadRequireAppUnlock())
    val requireAppUnlock: StateFlow<Boolean> = _requireAppUnlock.asStateFlow()
    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private companion object {
        const val KEY_REQUIRE_APP_UNLOCK = "require_app_unlock"
        const val KEY_ALLOW_EXTERNAL_INTENTS = "allow_external_intents"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_DEVICE_HOSTNAME = "device_hostname"
        const val KEY_HAS_ROOT = "has_root"
        const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        const val KEY_LAST_SEEN_CHANGELOG_VERSION_CODE = "last_seen_changelog_version_code"
        const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
        const val KEY_INCLUDE_PRERELEASE_UPDATES = "include_prerelease_updates"
        const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
        const val KEY_DISMISSED_UPDATE_TAG = "dismissed_update_tag"
        const val KEY_NOTIFIED_UPDATE_TAG = "notified_update_tag"
    }

    // Maintenance Preferences
    fun saveMaintenanceState(state: MaintenanceConfig) {
        prefs.edit().putMaintenanceState(state).apply()
    }

    private fun android.content.SharedPreferences.Editor.putMaintenanceState(
        state: MaintenanceConfig
    ): android.content.SharedPreferences.Editor {
        putBoolean("maintenance_checkRepo", state.checkRepo)
        putBoolean("maintenance_pruneRepo", state.pruneRepo)
        putBoolean("maintenance_unlockRepo", state.unlockRepo)
        putBoolean("maintenance_readData", state.readData)
        putBoolean("maintenance_forgetSnapshots", state.forgetSnapshots)
        putInt("maintenance_keepLast", state.keepLast)
        putInt("maintenance_keepDaily", state.keepDaily)
        putInt("maintenance_keepWeekly", state.keepWeekly)
        putInt("maintenance_keepMonthly", state.keepMonthly)
        putInt("maintenance_keepYearly", state.keepYearly)
        putBoolean("maintenance_forgetAllHosts", state.forgetAllHosts)
        putStringSet(
            "maintenance_forgetHosts",
            state.forgetHosts.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        )
        putString(
            "maintenance_forgetTags",
            io.github.hddq.restoid.model.BackupTagRules.sanitizeBackupTags(state.forgetTags).joinToString(",")
        )
        putBoolean("maintenance_forgetGroupByHost", state.forgetGroupByHost)
        putBoolean("maintenance_forgetGroupByTags", state.forgetGroupByTags)
        return this
    }

    fun loadMaintenanceState(): MaintenanceConfig {
        val hasSavedForgetAllHosts = prefs.contains("maintenance_forgetAllHosts")
        val hasSavedForgetHosts = prefs.contains("maintenance_forgetHosts")
        val forgetAllHosts = if (hasSavedForgetAllHosts) {
            prefs.getBoolean("maintenance_forgetAllHosts", false)
        } else {
            false
        }
        val forgetHosts = if (hasSavedForgetHosts) {
            (prefs.getStringSet("maintenance_forgetHosts", emptySet()) ?: emptySet())
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .sorted()
        } else if (!forgetAllHosts) {
            listOf(getDeviceHostname())
        } else {
            emptyList()
        }
        val rawForgetTags = prefs.getString("maintenance_forgetTags", null).orEmpty()
        val forgetTags = if (rawForgetTags.isBlank()) {
            emptyList()
        } else {
            io.github.hddq.restoid.model.BackupTagRules.sanitizeBackupTags(rawForgetTags.split(","))
        }
        return MaintenanceConfig(
            checkRepo = prefs.getBoolean("maintenance_checkRepo", defaultMaintenance.checkRepo),
            pruneRepo = prefs.getBoolean("maintenance_pruneRepo", defaultMaintenance.pruneRepo),
            unlockRepo = prefs.getBoolean("maintenance_unlockRepo", defaultMaintenance.unlockRepo),
            readData = prefs.getBoolean("maintenance_readData", defaultMaintenance.readData),
            forgetSnapshots = prefs.getBoolean("maintenance_forgetSnapshots", defaultMaintenance.forgetSnapshots),
            keepLast = prefs.getInt("maintenance_keepLast", defaultMaintenance.keepLast),
            keepDaily = prefs.getInt("maintenance_keepDaily", defaultMaintenance.keepDaily),
            keepWeekly = prefs.getInt("maintenance_keepWeekly", defaultMaintenance.keepWeekly),
            keepMonthly = prefs.getInt("maintenance_keepMonthly", defaultMaintenance.keepMonthly),
            keepYearly = prefs.getInt("maintenance_keepYearly", defaultMaintenance.keepYearly),
            forgetAllHosts = forgetAllHosts,
            forgetHosts = forgetHosts,
            forgetTags = forgetTags,
            forgetGroupByHost = prefs.getBoolean("maintenance_forgetGroupByHost", defaultMaintenance.forgetGroupByHost),
            forgetGroupByTags = prefs.getBoolean("maintenance_forgetGroupByTags", defaultMaintenance.forgetGroupByTags)
        )
    }

    // Run Tasks Backup Preferences
    fun saveRunTasksBackupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_backup_enabled", enabled).apply()
    }

    fun loadRunTasksBackupEnabled(defaultValue: Boolean = defaultEditorState.backupEnabled): Boolean {
        return prefs.getBoolean("runtasks_backup_enabled", defaultValue)
    }

    fun saveRunTasksSelectedApps(
        selectAll: Boolean,
        packageNames: Set<String>,
        excludedPackageNames: Set<String> = emptySet()
    ) {
        with(prefs.edit()) {
            putBoolean("runtasks_select_all_apps", selectAll)
            putStringSet("runtasks_selected_packages", packageNames)
            putStringSet("runtasks_excluded_packages", excludedPackageNames)
            apply()
        }
    }

    fun loadRunTasksSelectAllApps(): Boolean {
        return prefs.getBoolean("runtasks_select_all_apps", defaultEditorState.selectAllApps)
    }

    fun loadRunTasksSelectedPackages(): Set<String> {
        return prefs.getStringSet("runtasks_selected_packages", emptySet()) ?: emptySet()
    }

    fun loadRunTasksExcludedPackages(): Set<String> {
        return prefs.getStringSet("runtasks_excluded_packages", emptySet())?.toSet() ?: emptySet()
    }

    fun saveRunTasksAppBackupTypes(types: Map<String, BackupTypes>) {
        prefs.edit()
            .putString("runtasks_app_backup_types", LenientJson.encodeToString(types))
            .apply()
    }

    fun loadRunTasksAppBackupTypes(): Map<String, BackupTypes> {
        val serialized = prefs.getString("runtasks_app_backup_types", null) ?: return emptyMap()
        return try {
            LenientJson.decodeFromString<Map<String, BackupTypes>>(serialized)
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun saveRunTasksAppExcludedPaths(paths: Map<String, List<io.github.hddq.restoid.model.CustomDirectory>>) {
        val cleaned = paths.filterValues { it.isNotEmpty() }
        prefs.edit()
            .putString("runtasks_app_excluded_paths", LenientJson.encodeToString(cleaned))
            .apply()
    }

    fun loadRunTasksAppExcludedPaths(): Map<String, List<io.github.hddq.restoid.model.CustomDirectory>> {
        val serialized = prefs.getString("runtasks_app_excluded_paths", null) ?: return emptyMap()
        return try {
            LenientJson.decodeFromString<Map<String, List<io.github.hddq.restoid.model.CustomDirectory>>>(serialized)
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun saveRunTasksSystemAppsBackupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_system_apps_enabled", enabled).apply()
    }

    fun loadRunTasksSystemAppsBackupEnabled(defaultValue: Boolean = defaultEditorState.systemAppsBackupEnabled): Boolean {
        return prefs.getBoolean("runtasks_system_apps_enabled", defaultValue)
    }

    fun saveRunTasksSystemSelectedPackages(packageNames: Set<String>) {
        prefs.edit().putStringSet("runtasks_system_selected_packages", packageNames).apply()
    }

    fun loadRunTasksSystemSelectedPackages(): Set<String> {
        return prefs.getStringSet("runtasks_system_selected_packages", emptySet())?.toSet() ?: emptySet()
    }

    fun saveRunTasksSystemAppsBackupTypes(types: BackupTypes) {
        prefs.edit()
            .putString("runtasks_system_apps_backup_types", LenientJson.encodeToString(types.forSystemApp()))
            .apply()
    }

    fun loadRunTasksSystemAppsBackupTypes(): BackupTypes {
        val serialized = prefs.getString("runtasks_system_apps_backup_types", null)
            ?: return BackupTypes(apk = false, ssaid = false, softwareKeys = false)
        return try {
            LenientJson.decodeFromString<BackupTypes>(serialized).forSystemApp()
        } catch (e: Exception) {
            BackupTypes(apk = false, ssaid = false, softwareKeys = false)
        }
    }

    fun saveRunTasksSystemAppBackupTypes(types: Map<String, BackupTypes>) {
        prefs.edit()
            .putString("runtasks_system_app_backup_types", LenientJson.encodeToString(types.mapValues { it.value.forSystemApp() }))
            .apply()
    }

    fun loadRunTasksSystemAppBackupTypes(): Map<String, BackupTypes> {
        val serialized = prefs.getString("runtasks_system_app_backup_types", null) ?: return emptyMap()
        return try {
            LenientJson.decodeFromString<Map<String, BackupTypes>>(serialized).mapValues { it.value.forSystemApp() }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun saveRunTasksSystemAppExcludedPaths(paths: Map<String, List<io.github.hddq.restoid.model.CustomDirectory>>) {
        val cleaned = paths.filterValues { it.isNotEmpty() }
        prefs.edit()
            .putString("runtasks_system_app_excluded_paths", LenientJson.encodeToString(cleaned))
            .apply()
    }

    fun loadRunTasksSystemAppExcludedPaths(): Map<String, List<io.github.hddq.restoid.model.CustomDirectory>> {
        val serialized = prefs.getString("runtasks_system_app_excluded_paths", null) ?: return emptyMap()
        return try {
            LenientJson.decodeFromString<Map<String, List<io.github.hddq.restoid.model.CustomDirectory>>>(serialized)
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun saveRunTasksLastPresetId(repoId: String, presetId: String?) {
        val key = "runtasks_last_preset_id_$repoId"
        prefs.edit().apply {
            if (presetId == null) remove(key) else putString(key, presetId)
        }.apply()
    }

    fun loadRunTasksLastPresetId(repoId: String): String? {
        return prefs.getString("runtasks_last_preset_id_$repoId", null)
    }

    // Custom Directories Backup Preferences
    fun saveCustomDirectoriesBackupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_custom_directories_enabled", enabled).apply()
    }

    fun loadCustomDirectoriesBackupEnabled(): Boolean {
        return prefs.getBoolean("runtasks_custom_directories_enabled", defaultEditorState.customDirectoriesBackupEnabled)
    }

    fun saveSoftkeystoreIdentityBackupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_softkeystore_identity_enabled", enabled).apply()
    }

    fun loadSoftkeystoreIdentityBackupEnabled(): Boolean {
        return prefs.getBoolean("runtasks_softkeystore_identity_enabled", defaultEditorState.softkeystoreIdentityBackupEnabled)
    }

    // Device Data Backup Preferences
    fun saveDeviceDataBackupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_device_data_enabled", enabled).apply()
    }

    fun loadDeviceDataBackupEnabled(): Boolean {
        return prefs.getBoolean("runtasks_device_data_enabled", defaultEditorState.deviceDataBackupEnabled)
    }

    fun saveDeviceDataContactsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_device_data_contacts_enabled", enabled).apply()
    }

    fun loadDeviceDataContactsEnabled(): Boolean {
        return prefs.getBoolean("runtasks_device_data_contacts_enabled", defaultEditorState.contactsBackupEnabled)
    }

    fun saveDeviceDataContactAccountSelection(selectAll: Boolean, selectedKeys: Set<String>) {
        with(prefs.edit()) {
            putBoolean("runtasks_device_data_select_all_contact_accounts", selectAll)
            putStringSet("runtasks_device_data_selected_contact_account_keys", selectedKeys.toSet())
            apply()
        }
    }

    fun loadDeviceDataSelectAllContactAccounts(): Boolean {
        return prefs.getBoolean("runtasks_device_data_select_all_contact_accounts", defaultEditorState.selectAllContactAccounts)
    }

    fun loadDeviceDataSelectedContactAccountKeys(): Set<String> {
        return prefs.getStringSet("runtasks_device_data_selected_contact_account_keys", emptySet())?.toSet() ?: emptySet()
    }

    fun saveDeviceDataCallLogsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_device_data_call_logs_enabled", enabled).apply()
    }

    fun loadDeviceDataCallLogsEnabled(): Boolean {
        return prefs.getBoolean("runtasks_device_data_call_logs_enabled", defaultEditorState.callLogsBackupEnabled)
    }

    fun saveDeviceDataCalendarEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_device_data_calendar_enabled", enabled).apply()
    }

    fun loadDeviceDataCalendarEnabled(): Boolean {
        return prefs.getBoolean("runtasks_device_data_calendar_enabled", defaultEditorState.calendarBackupEnabled)
    }

    fun saveDeviceDataHealthConnectEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_device_data_health_connect_enabled", enabled).apply()
    }

    fun loadDeviceDataHealthConnectEnabled(): Boolean {
        return prefs.getBoolean("runtasks_device_data_health_connect_enabled", defaultEditorState.healthConnectBackupEnabled)
    }

    fun saveDeviceDataAndroidSettingsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_device_data_android_settings_enabled", enabled).apply()
    }

    fun loadDeviceDataAndroidSettingsEnabled(): Boolean {
        return prefs.getBoolean("runtasks_device_data_android_settings_enabled", defaultEditorState.androidSettingsBackupEnabled)
    }

    fun saveDeviceDataWifiNetworksEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_device_data_wifi_networks_enabled", enabled).apply()
    }

    fun loadDeviceDataWifiNetworksEnabled(): Boolean {
        return prefs.getBoolean("runtasks_device_data_wifi_networks_enabled", defaultEditorState.wifiNetworksBackupEnabled)
    }

    fun saveDeviceDataWallpaperEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_device_data_wallpaper_enabled", enabled).apply()
    }

    fun loadDeviceDataWallpaperEnabled(): Boolean {
        return prefs.getBoolean("runtasks_device_data_wallpaper_enabled", defaultEditorState.wallpaperBackupEnabled)
    }

    fun saveDeviceDataMessagesEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("runtasks_device_data_messages_enabled", enabled).apply()
    }

    fun loadDeviceDataMessagesEnabled(): Boolean {
        return prefs.getBoolean("runtasks_device_data_messages_enabled", defaultEditorState.messagesBackupEnabled)
    }

    fun saveDeviceDataMessagesIncludeMms(includeMms: Boolean) {
        prefs.edit().putBoolean("runtasks_device_data_messages_include_mms", includeMms).apply()
    }

    fun loadDeviceDataMessagesIncludeMms(): Boolean {
        return prefs.getBoolean("runtasks_device_data_messages_include_mms", defaultEditorState.messagesIncludeMms)
    }

    fun saveDeviceDataCalendarSelection(selectAll: Boolean, selectedKeys: Set<String>) {
        with(prefs.edit()) {
            putBoolean("runtasks_device_data_select_all_calendars", selectAll)
            putStringSet("runtasks_device_data_selected_calendar_keys", selectedKeys.toSet())
            apply()
        }
    }

    fun loadDeviceDataSelectAllCalendars(): Boolean {
        return prefs.getBoolean("runtasks_device_data_select_all_calendars", defaultEditorState.selectAllCalendars)
    }

    fun loadDeviceDataSelectedCalendarKeys(): Set<String> {
        return prefs.getStringSet("runtasks_device_data_selected_calendar_keys", emptySet())?.toSet() ?: emptySet()
    }

    fun saveCustomDirectories(allUris: Set<String>, selectedUris: Set<String>) {
        with(prefs.edit()) {
            putStringSet("runtasks_custom_directories_all", allUris)
            putStringSet("runtasks_custom_directories_selected", selectedUris)
            apply()
        }
    }

    fun loadCustomDirectoriesAll(): Set<String> {
        return prefs.getStringSet("runtasks_custom_directories_all", emptySet()) ?: emptySet()
    }

    fun loadCustomDirectoriesSelected(): Set<String> {
        return prefs.getStringSet("runtasks_custom_directories_selected", emptySet()) ?: emptySet()
    }

    fun saveExcludedCustomDirectories(allUris: Set<String>, selectedUris: Set<String>) {
        with(prefs.edit()) {
            putStringSet("runtasks_excluded_custom_directories_all", allUris)
            putStringSet("runtasks_excluded_custom_directories_selected", selectedUris)
            apply()
        }
    }

    fun loadExcludedCustomDirectoriesAll(): Set<String> {
        return prefs.getStringSet("runtasks_excluded_custom_directories_all", emptySet()) ?: emptySet()
    }

    fun loadExcludedCustomDirectoriesSelected(): Set<String> {
        return prefs.getStringSet("runtasks_excluded_custom_directories_selected", emptySet()) ?: emptySet()
    }

    fun loadExcludedCustomPatterns(): List<io.github.hddq.restoid.model.ExcludePattern> {
        val serialized = prefs.getString("runtasks_excluded_custom_patterns", null) ?: return emptyList()
        return try {
            LenientJson.decodeFromString<List<io.github.hddq.restoid.model.ExcludePattern>>(serialized)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveRunTasksBackupTags(tags: List<String>) {
        val sanitized = io.github.hddq.restoid.model.BackupTagRules.sanitizeBackupTags(tags)
        prefs.edit().putString("runtasks_backup_tags", sanitized.joinToString(",")).apply()
    }

    fun loadRunTasksBackupTags(): List<String> {
        val raw = prefs.getString("runtasks_backup_tags", null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return io.github.hddq.restoid.model.BackupTagRules.sanitizeBackupTags(raw.split(","))
    }

    // Backup Preferences
    fun saveBackupTypes(types: BackupTypes) {
        prefs.edit().putBackupTypes(types).apply()
    }

    private fun android.content.SharedPreferences.Editor.putBackupTypes(
        types: BackupTypes
    ): android.content.SharedPreferences.Editor {
        putBoolean("backup_apk", types.apk)
        putBoolean("backup_data", types.data)
        putBoolean("backup_deviceProtectedData", types.deviceProtectedData)
        putBoolean("backup_noBackupData", types.noBackupData)
        putBoolean("backup_externalData", types.externalData)
        putBoolean("backup_obb", types.obb)
        putBoolean("backup_media", types.media)
        putBoolean("backup_permissions", types.permissions)
        putBoolean("backup_specialAccess", types.specialAccess)
        putBoolean("backup_accessibility", types.accessibility)
        putBoolean("backup_networkPolicy", types.networkPolicy)
        putBoolean("backup_ssaid", types.ssaid)
        if (types.softwareKeys || Softkeystore.available.value) {
            putBoolean("backup_softwareKeys", types.softwareKeys)
        }
        return this
    }

    /** Persists all Run Tasks custom editor preferences in one atomic SharedPreferences transaction. */
    fun saveRunTasksCustomEditor(
        editor: TaskConfigEditorState,
        selectedSystemPackages: Set<String>,
        selectedUserPackages: Set<String>,
        excludedUserPackages: Set<String>,
        saveAppBackupTypes: Boolean,
        allCustomDirs: Set<String>,
        selectedCustomDirs: Set<String>,
        allExcludedDirs: Set<String>,
        selectedExcludedDirs: Set<String>
    ) {
        val cleanedAppExclusions = editor.appExcludedPaths.filterValues { it.isNotEmpty() }
        val cleanedSystemExclusions = editor.systemAppExcludedPaths.filterValues { it.isNotEmpty() }
        val sanitizedSystemAppTypes = editor.systemAppBackupTypes.mapValues { it.value.forSystemApp() }
        val sanitizedTags = io.github.hddq.restoid.model.BackupTagRules.sanitizeBackupTags(editor.backupTags)

        with(prefs.edit()) {
            putBackupTypes(editor.backupTypes)
            putMaintenanceState(editor.maintenance)
            putBoolean("runtasks_backup_enabled", editor.backupEnabled)
            putString("runtasks_app_excluded_paths", LenientJson.encodeToString(cleanedAppExclusions))
            putBoolean("runtasks_system_apps_enabled", editor.systemAppsBackupEnabled)
            putString("runtasks_system_apps_backup_types", LenientJson.encodeToString(editor.systemAppsBackupTypes.forSystemApp()))
            putString("runtasks_system_app_backup_types", LenientJson.encodeToString(sanitizedSystemAppTypes))
            putString("runtasks_system_app_excluded_paths", LenientJson.encodeToString(cleanedSystemExclusions))
            putStringSet("runtasks_system_selected_packages", selectedSystemPackages)

            if (saveAppBackupTypes) {
                putString("runtasks_app_backup_types", LenientJson.encodeToString(editor.appBackupTypes))
            }
            putBoolean("runtasks_select_all_apps", editor.selectAllApps)
            putStringSet("runtasks_selected_packages", selectedUserPackages)
            putStringSet("runtasks_excluded_packages", excludedUserPackages)

            putBoolean("runtasks_custom_directories_enabled", editor.customDirectoriesBackupEnabled)
            putBoolean("runtasks_softkeystore_identity_enabled", editor.softkeystoreIdentityBackupEnabled)
            putBoolean("runtasks_device_data_enabled", editor.deviceDataBackupEnabled)
            putBoolean("runtasks_device_data_contacts_enabled", editor.contactsBackupEnabled)
            putBoolean("runtasks_device_data_select_all_contact_accounts", editor.selectAllContactAccounts)
            putStringSet("runtasks_device_data_selected_contact_account_keys", editor.selectedContactAccountKeys.toSet())
            putBoolean("runtasks_device_data_call_logs_enabled", editor.callLogsBackupEnabled)
            putBoolean("runtasks_device_data_messages_enabled", editor.messagesBackupEnabled)
            putBoolean("runtasks_device_data_messages_include_mms", editor.messagesIncludeMms)
            putBoolean("runtasks_device_data_calendar_enabled", editor.calendarBackupEnabled)
            putBoolean("runtasks_device_data_select_all_calendars", editor.selectAllCalendars)
            putStringSet("runtasks_device_data_selected_calendar_keys", editor.selectedCalendarKeys.toSet())
            putBoolean("runtasks_device_data_health_connect_enabled", editor.healthConnectBackupEnabled)
            putBoolean("runtasks_device_data_android_settings_enabled", editor.androidSettingsBackupEnabled)
            putBoolean("runtasks_device_data_wifi_networks_enabled", editor.wifiNetworksBackupEnabled)
            putBoolean("runtasks_device_data_wallpaper_enabled", editor.wallpaperBackupEnabled)

            putStringSet("runtasks_custom_directories_all", allCustomDirs)
            putStringSet("runtasks_custom_directories_selected", selectedCustomDirs)
            putStringSet("runtasks_excluded_custom_directories_all", allExcludedDirs)
            putStringSet("runtasks_excluded_custom_directories_selected", selectedExcludedDirs)
            putString("runtasks_excluded_custom_patterns", LenientJson.encodeToString(editor.excludedCustomPatterns))
            putString("runtasks_backup_tags", sanitizedTags.joinToString(","))
            apply()
        }
    }

    fun hasSavedBackupSoftwareKeys(): Boolean = prefs.contains("backup_softwareKeys")

    fun loadBackupTypes(): BackupTypes {
        return BackupTypes(
            apk = prefs.getBoolean("backup_apk", true),
            data = prefs.getBoolean("backup_data", true),
            deviceProtectedData = prefs.getBoolean("backup_deviceProtectedData", true),
            noBackupData = prefs.getBoolean("backup_noBackupData", false),
            externalData = prefs.getBoolean("backup_externalData", false),
            obb = prefs.getBoolean("backup_obb", false),
            media = prefs.getBoolean("backup_media", false),
            permissions = prefs.getBoolean("backup_permissions", true),
            specialAccess = prefs.getBoolean("backup_specialAccess", true),
            accessibility = prefs.getBoolean("backup_accessibility", true),
            networkPolicy = prefs.getBoolean("backup_networkPolicy", true),
            ssaid = prefs.getBoolean("backup_ssaid", true),
            softwareKeys = prefs.getBoolean("backup_softwareKeys", false)
        )
    }

    // Restore Preferences
    fun saveRestoreTypes(types: RestoreTypes) {
        with(prefs.edit()) {
            putBoolean("restore_apk", types.apk)
            putBoolean("restore_archivedApp", types.archivedApp)
            putBoolean("restore_data", types.data)
            putBoolean("restore_deviceProtectedData", types.deviceProtectedData)
            putBoolean("restore_noBackupData", types.noBackupData)
            putBoolean("restore_externalData", types.externalData)
            putBoolean("restore_obb", types.obb)
            putBoolean("restore_media", types.media)
            putBoolean("restore_permissions", types.permissions)
            putBoolean("restore_specialAccess", types.specialAccess)
            putBoolean("restore_accessibility", types.accessibility)
            putBoolean("restore_networkPolicy", types.networkPolicy)
            putBoolean("restore_ssaid", types.ssaid)
            if (types.softwareKeys || Softkeystore.available.value) {
                putBoolean("restore_softwareKeys", types.softwareKeys)
            }
            apply()
        }
    }

    fun hasSavedRestoreSoftwareKeys(): Boolean = prefs.contains("restore_softwareKeys")

    fun loadRestoreTypes(): RestoreTypes {
        return RestoreTypes(
            apk = prefs.getBoolean("restore_apk", true),
            archivedApp = prefs.getBoolean("restore_archivedApp", true),
            data = prefs.getBoolean("restore_data", true),
            deviceProtectedData = prefs.getBoolean("restore_deviceProtectedData", true),
            noBackupData = prefs.getBoolean("restore_noBackupData", false),
            externalData = prefs.getBoolean("restore_externalData", false),
            obb = prefs.getBoolean("restore_obb", false),
            media = prefs.getBoolean("restore_media", false),
            permissions = prefs.getBoolean("restore_permissions", true),
            specialAccess = prefs.getBoolean("restore_specialAccess", true),
            accessibility = prefs.getBoolean("restore_accessibility", true),
            networkPolicy = prefs.getBoolean("restore_networkPolicy", true),
            ssaid = prefs.getBoolean("restore_ssaid", false),
            softwareKeys = prefs.getBoolean("restore_softwareKeys", false)
        )
    }

    fun saveAllowDowngrade(allow: Boolean) {
        prefs.edit().putBoolean("restore_allowDowngrade", allow).apply()
    }

    fun loadAllowDowngrade(): Boolean {
        return prefs.getBoolean("restore_allowDowngrade", false)
    }

    fun saveRestoreInstallSource(restore: Boolean) {
        prefs.edit().putBoolean("restore_installSource", restore).apply()
    }

    fun loadRestoreInstallSource(): Boolean {
        return prefs.getBoolean("restore_installSource", true)
    }

    fun saveRequireAppUnlock(required: Boolean) {
        prefs.edit().putBoolean(KEY_REQUIRE_APP_UNLOCK, required).apply()
        _requireAppUnlock.value = required
    }

    fun loadRequireAppUnlock(): Boolean {
        return prefs.getBoolean(KEY_REQUIRE_APP_UNLOCK, false)
    }

    fun saveAllowExternalIntents(allowed: Boolean) {
        prefs.edit().putBoolean(KEY_ALLOW_EXTERNAL_INTENTS, allowed).apply()
        _allowExternalIntents.value = allowed
    }

    fun loadAllowExternalIntents(): Boolean {
        return prefs.getBoolean(KEY_ALLOW_EXTERNAL_INTENTS, false)
    }

    fun saveThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    fun loadThemeMode(): AppThemeMode {
        val stored = prefs.getString(KEY_THEME_MODE, null) ?: return AppThemeMode.SYSTEM
        return AppThemeMode.entries.firstOrNull { it.name == stored } ?: AppThemeMode.SYSTEM
    }

    fun loadHasRoot(): Boolean {
        return prefs.getBoolean(KEY_HAS_ROOT, false)
    }

    fun saveHasRoot(granted: Boolean) {
        prefs.edit().putBoolean(KEY_HAS_ROOT, granted).apply()
    }

    fun loadOnboardingCompleted(): Boolean {
        return prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
    }

    fun saveOnboardingCompleted(completed: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, completed).apply()
    }

    fun loadLastSeenChangelogVersionCode(): Int {
        return prefs.getInt(KEY_LAST_SEEN_CHANGELOG_VERSION_CODE, -1)
    }

    fun saveLastSeenChangelogVersionCode(versionCode: Int) {
        prefs.edit().putInt(KEY_LAST_SEEN_CHANGELOG_VERSION_CODE, versionCode).apply()
    }

    fun getCustomDeviceHostname(): String? {
        return prefs.getString(KEY_DEVICE_HOSTNAME, null)?.trim()?.takeIf { it.isNotBlank() }
    }

    fun getDeviceHostname(): String {
        return getCustomDeviceHostname() ?: getDefaultDeviceHostname()
    }

    fun getDefaultDeviceHostname(): String {
        return DeviceUtils.getDefaultDeviceHostname(context)
    }

    fun saveDeviceHostname(hostname: String?) {
        val sanitized = hostname?.let { DeviceUtils.sanitizeHostname(it) }?.takeIf { it.isNotBlank() }
        if (sanitized == null) {
            prefs.edit().remove(KEY_DEVICE_HOSTNAME).apply()
        } else {
            prefs.edit().putString(KEY_DEVICE_HOSTNAME, sanitized).apply()
        }
    }

    fun loadAutoCheckUpdates(): Boolean {
        return prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)
    }

    fun saveAutoCheckUpdates(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, enabled).apply()
    }

    fun loadIncludePrereleaseUpdates(): Boolean {
        return prefs.getBoolean(KEY_INCLUDE_PRERELEASE_UPDATES, false)
    }

    fun saveIncludePrereleaseUpdates(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_INCLUDE_PRERELEASE_UPDATES, enabled).apply()
    }

    fun loadLastUpdateCheckMs(): Long {
        return prefs.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
    }

    fun saveLastUpdateCheckMs(timestampMs: Long) {
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_MS, timestampMs).apply()
    }

    fun loadDismissedUpdateTag(): String? {
        return prefs.getString(KEY_DISMISSED_UPDATE_TAG, null)
    }

    fun saveDismissedUpdateTag(tag: String?) {
        prefs.edit().apply {
            if (tag == null) remove(KEY_DISMISSED_UPDATE_TAG) else putString(KEY_DISMISSED_UPDATE_TAG, tag)
        }.apply()
    }

    fun loadNotifiedUpdateTag(): String? {
        return prefs.getString(KEY_NOTIFIED_UPDATE_TAG, null)
    }

    fun saveNotifiedUpdateTag(tag: String?) {
        prefs.edit().apply {
            if (tag == null) remove(KEY_NOTIFIED_UPDATE_TAG) else putString(KEY_NOTIFIED_UPDATE_TAG, tag)
        }.apply()
    }
}
