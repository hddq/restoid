package io.github.hddq.restoid.work

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import io.github.hddq.restoid.R
import io.github.hddq.restoid.util.DeviceUtils

/**
 * The single source of what each backup or restore item needs. UI preflights, runners and type toggles all ask
 * this file, so an item can never be dropped silently: background runs fail with [missingAccess], and foreground
 * runs list it in the skip prompt and only then remove it with `without`.
 */
enum class AccessOp { Backup, Restore }

enum class AccessItem(val labelRes: Int) {
    Apk(R.string.backup_type_apk),
    ArchivedApp(R.string.backup_type_archived_app),
    Data(R.string.backup_type_data),
    DeviceProtectedData(R.string.backup_type_device_protected_data),
    ExternalData(R.string.backup_type_external_data),
    Obb(R.string.backup_type_obb_data),
    Media(R.string.backup_type_media_data),
    Permissions(R.string.backup_type_permissions),
    SpecialAccess(R.string.backup_type_special_access),
    Accessibility(R.string.backup_type_accessibility),
    NetworkPolicy(R.string.backup_type_network_policy),
    Ssaid(R.string.backup_type_ssaid),
    SoftwareKeys(R.string.backup_type_software_keys),
    SoftkeystoreIdentity(R.string.run_tasks_softkeystore_identity),
    CustomFolders(R.string.run_tasks_custom_directories),
    Contacts(R.string.device_data_contacts),
    CallLogs(R.string.device_data_call_logs),
    Messages(R.string.device_data_messages),
    Calendar(R.string.device_data_calendar),
    HealthConnect(R.string.device_data_health_connect),
    AndroidSettings(R.string.device_data_android_settings),
    WifiNetworks(R.string.device_data_wifi_networks),
    Wallpaper(R.string.device_data_wallpaper)
}

/** Unset fields count as missing, so a partial snapshot can only report too much, never too little. */
data class AccessSnapshot(
    val root: Boolean,
    val shizuku: Boolean,
    val obbAccess: Boolean = false,
    val allFilesAccess: Boolean = false,
    val grantedPermissions: Set<String> = emptySet(),
    val defaultSmsApp: Boolean = false,
    val primaryUser: Boolean = false,
    /** The softkeystore module is installed and enabled (see [io.github.hddq.restoid.data.Softkeystore]). */
    val softkeystore: Boolean = false,
    val sdk: Int = Build.VERSION.SDK_INT
) {
    companion object {
        private val RUNTIME_PERMISSIONS = listOf(
            Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.READ_SMS, Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR
        )

        /** Root and Shizuku come from the caller: runners ask libsu directly, the UI its state flows (libsu can block the main thread). */
        fun current(context: Context, root: Boolean, shizuku: Boolean) = AccessSnapshot(
            root = root,
            shizuku = shizuku,
            obbAccess = DeviceUtils.hasObbAccess(),
            allFilesAccess = io.github.hddq.restoid.data.StoragePermissionRepository(context).hasStoragePermission(),
            grantedPermissions = RUNTIME_PERMISSIONS.filterTo(mutableSetOf()) {
                context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
            },
            defaultSmsApp = context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_SMS) == true,
            primaryUser = DeviceUtils.currentUserId() == 0,
            // Cached: checking needs a root shell, which must not run on the main thread.
            softkeystore = root && io.github.hddq.restoid.data.Softkeystore.available.value
        )
    }
}

class Need(val reasonRes: Int, val isMet: (AccessSnapshot) -> Boolean)

private val Root = Need(R.string.device_data_health_connect_root_required) { it.root }
private val RootOrShizuku = Need(R.string.device_data_privileged_access_required) { it.root || it.shizuku }
private val RootOrObbAccess = Need(R.string.obb_install_access_required) { it.root || it.sdk < Build.VERSION_CODES.R || it.obbAccess }
private val RootOrObbLegacyStorage = Need(R.string.permission_reason_all_files_access) { it.root || it.sdk >= Build.VERSION_CODES.R || it.allFilesAccess }
private val RootOrAllFiles = Need(R.string.permission_reason_all_files_access) { it.root || it.allFilesAccess }
private val SmsWrite = Need(R.string.reason_default_sms_app_required) { it.root || it.shizuku || it.defaultSmsApp }
private val PrimaryUser = Need(R.string.device_data_health_connect_primary_user_required) { it.primaryUser }
private val SoftkeystoreModule = Need(R.string.softkeystore_module_required) { it.root && it.softkeystore }
private fun minSdk(sdk: Int, reasonRes: Int) = Need(reasonRes) { it.sdk >= sdk }
private fun granted(reasonRes: Int, vararg names: String) = Need(reasonRes) { access -> names.all { it in access.grantedPermissions } }

/** Exhaustive on purpose: a new item does not compile until it declares what it needs. */
fun AccessItem.needs(op: AccessOp): List<Need> {
    val backup = op == AccessOp.Backup
    return when (this) {
        AccessItem.Apk, AccessItem.ArchivedApp, AccessItem.Permissions -> if (backup) emptyList() else listOf(RootOrShizuku)
        AccessItem.Data, AccessItem.DeviceProtectedData, AccessItem.ExternalData, AccessItem.Media, AccessItem.Ssaid -> listOf(Root)
        AccessItem.SoftwareKeys, AccessItem.SoftkeystoreIdentity -> listOf(SoftkeystoreModule)
        AccessItem.Obb -> listOf(RootOrObbAccess, RootOrObbLegacyStorage)
        AccessItem.SpecialAccess, AccessItem.Accessibility, AccessItem.NetworkPolicy, AccessItem.WifiNetworks -> listOf(RootOrShizuku)
        AccessItem.CustomFolders -> listOf(RootOrAllFiles)
        AccessItem.Contacts -> listOf(
            if (backup) granted(R.string.device_data_contacts_permission_required, Manifest.permission.READ_CONTACTS)
            else granted(R.string.device_data_contacts_permission_required, Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
        )
        AccessItem.CallLogs -> listOf(
            if (backup) granted(R.string.device_data_call_logs_permission_required, Manifest.permission.READ_CALL_LOG)
            else granted(R.string.device_data_call_logs_permission_required, Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG)
        )
        AccessItem.Messages -> listOf(
            if (backup) granted(R.string.device_data_sms_permission_required, Manifest.permission.READ_SMS) else SmsWrite
        )
        AccessItem.Calendar -> listOf(
            if (backup) granted(R.string.device_data_calendar_permission_required, Manifest.permission.READ_CALENDAR)
            else granted(R.string.device_data_calendar_permission_required, Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        )
        AccessItem.HealthConnect -> listOf(
            minSdk(Build.VERSION_CODES.BAKLAVA, R.string.device_data_health_connect_android_16_required), PrimaryUser, RootOrShizuku
        )
        AccessItem.AndroidSettings -> listOf(
            minSdk(Build.VERSION_CODES.R, R.string.device_data_android_settings_android_11_required), RootOrShizuku
        )
        AccessItem.Wallpaper -> if (backup) listOf(RootOrAllFiles) else emptyList()
    }
}

fun AccessItem.isAvailable(op: AccessOp, access: AccessSnapshot) = needs(op).all { it.isMet(access) }

data class MissingAccess(val item: AccessItem, val reasonRes: Int)

private fun missingAccess(items: Set<AccessItem>, op: AccessOp, access: AccessSnapshot): List<MissingAccess> =
    items.sorted().mapNotNull { item ->
        item.needs(op).firstOrNull { !it.isMet(access) }?.let { MissingAccess(item, it.reasonRes) }
    }

private fun appItems(vararg on: Boolean): List<AccessItem> = listOf(
    AccessItem.Apk, AccessItem.Data, AccessItem.DeviceProtectedData, AccessItem.ExternalData, AccessItem.Obb,
    AccessItem.Media, AccessItem.Permissions, AccessItem.SpecialAccess, AccessItem.Accessibility,
    AccessItem.NetworkPolicy, AccessItem.Ssaid, AccessItem.SoftwareKeys
).filterIndexed { index, _ -> on[index] }

private fun BackupTypeSelection.items() =
    appItems(apk, data, deviceProtectedData, externalData, obb, media, permissions, specialAccess, accessibility, networkPolicy, ssaid, softwareKeys)

private fun RestoreTypeSelection.items() =
    appItems(apk, data, deviceProtectedData, externalData, obb, media, permissions, specialAccess, accessibility, networkPolicy, ssaid, softwareKeys) +
        listOfNotNull(AccessItem.ArchivedApp.takeIf { archivedApp })

private fun BackupTypeSelection.without(items: Set<AccessItem>) = copy(
    apk = apk && AccessItem.Apk !in items, data = data && AccessItem.Data !in items,
    deviceProtectedData = deviceProtectedData && AccessItem.DeviceProtectedData !in items,
    externalData = externalData && AccessItem.ExternalData !in items, obb = obb && AccessItem.Obb !in items,
    media = media && AccessItem.Media !in items, permissions = permissions && AccessItem.Permissions !in items,
    specialAccess = specialAccess && AccessItem.SpecialAccess !in items,
    accessibility = accessibility && AccessItem.Accessibility !in items,
    networkPolicy = networkPolicy && AccessItem.NetworkPolicy !in items,
    ssaid = ssaid && AccessItem.Ssaid !in items,
    softwareKeys = softwareKeys && AccessItem.SoftwareKeys !in items
)

private fun RestoreTypeSelection.without(items: Set<AccessItem>) = copy(
    apk = apk && AccessItem.Apk !in items, archivedApp = archivedApp && AccessItem.ArchivedApp !in items,
    data = data && AccessItem.Data !in items,
    deviceProtectedData = deviceProtectedData && AccessItem.DeviceProtectedData !in items,
    externalData = externalData && AccessItem.ExternalData !in items, obb = obb && AccessItem.Obb !in items,
    media = media && AccessItem.Media !in items, permissions = permissions && AccessItem.Permissions !in items,
    specialAccess = specialAccess && AccessItem.SpecialAccess !in items,
    accessibility = accessibility && AccessItem.Accessibility !in items,
    networkPolicy = networkPolicy && AccessItem.NetworkPolicy !in items,
    ssaid = ssaid && AccessItem.Ssaid !in items,
    softwareKeys = softwareKeys && AccessItem.SoftwareKeys !in items
)

private fun DeviceDataType.item() = when (this) {
    DeviceDataType.CONTACTS -> AccessItem.Contacts
    DeviceDataType.CALL_LOGS -> AccessItem.CallLogs
    DeviceDataType.MESSAGES -> AccessItem.Messages
    DeviceDataType.CALENDAR -> AccessItem.Calendar
    DeviceDataType.HEALTH_CONNECT -> AccessItem.HealthConnect
    DeviceDataType.ANDROID_SETTINGS -> AccessItem.AndroidSettings
    DeviceDataType.WIFI_NETWORKS -> AccessItem.WifiNetworks
    DeviceDataType.WALLPAPER -> AccessItem.Wallpaper
}

private fun DeviceDataBackupSelection.without(items: Set<AccessItem>) = copy(
    contacts = contacts && AccessItem.Contacts !in items, callLogs = callLogs && AccessItem.CallLogs !in items,
    messages = messages && AccessItem.Messages !in items, calendar = calendar && AccessItem.Calendar !in items,
    healthConnect = healthConnect && AccessItem.HealthConnect !in items,
    androidSettings = androidSettings && AccessItem.AndroidSettings !in items,
    wifiNetworks = wifiNetworks && AccessItem.WifiNetworks !in items,
    wallpaper = wallpaper && AccessItem.Wallpaper !in items
)

private fun DeviceDataRestoreSelection.without(items: Set<AccessItem>) = copy(
    contacts = contacts && AccessItem.Contacts !in items, callLogs = callLogs && AccessItem.CallLogs !in items,
    messages = messages && AccessItem.Messages !in items, calendar = calendar && AccessItem.Calendar !in items,
    healthConnect = healthConnect && AccessItem.HealthConnect !in items,
    androidSettings = androidSettings && AccessItem.AndroidSettings !in items,
    wifiNetworks = wifiNetworks && AccessItem.WifiNetworks !in items,
    wallpaper = wallpaper && AccessItem.Wallpaper !in items
)

private fun backupItems(
    appTypes: List<BackupTypeSelection>,
    customFolders: List<String>,
    deviceData: DeviceDataBackupSelection,
    softkeystoreIdentity: Boolean
): Set<AccessItem> = buildSet {
    if (softkeystoreIdentity) add(AccessItem.SoftkeystoreIdentity)
    appTypes.forEach { addAll(it.items()) }
    if (customFolders.isNotEmpty()) add(AccessItem.CustomFolders)
    deviceData.enabledTypes().forEach { add(it.item()) }
}

private fun RunTasksConfig.targetUserAppTypes(installedPackageNames: List<String>) = if (backupEnabled) {
    selectedAppBackupTypes(selectAllApps, selectedPackageNames, excludedPackageNames, installedPackageNames, backupTypes, appBackupTypes)
} else {
    emptyList()
}

private fun RunTasksConfig.targetSystemAppTypes() = if (systemAppsBackupEnabled) {
    selectedSystemPackageNames.map { (systemAppBackupTypes[it] ?: systemAppsBackupTypes).forSystemApp() }
} else {
    emptyList()
}

private fun RunTasksConfig.targetAppTypes(installedPackageNames: List<String>) =
    targetUserAppTypes(installedPackageNames) + targetSystemAppTypes()

/** [installedPackageNames]: installed user apps with "all apps", otherwise every installed app, so only installed targets count. */
fun BackupWorkRequest.missingAccess(access: AccessSnapshot, installedPackageNames: List<String>): List<MissingAccess> {
    val appTypes = selectedAppBackupTypes(
        selectAllApps,
        selectedPackageNames,
        excludedPackageNames,
        installedPackageNames,
        backupTypes,
        appBackupTypes,
        selectedSystemPackageNames,
        systemAppsBackupTypes,
        systemAppBackupTypes
    )
    return missingAccess(backupItems(appTypes, customDirectories, deviceData, softkeystoreIdentity), AccessOp.Backup, access)
}

fun RunTasksConfig.missingAccess(access: AccessSnapshot, installedPackageNames: List<String>): List<MissingAccess> =
    missingAccess(backupItems(targetAppTypes(installedPackageNames), customDirectories, deviceData, softkeystoreIdentity), AccessOp.Backup, access)

/** Removes [missing] items after the user confirmed the skip prompt; apps with nothing left are not backed up. */
fun RunTasksConfig.without(missing: List<MissingAccess>, installedPackageNames: List<String>): RunTasksConfig {
    if (missing.isEmpty()) return this
    val items = missing.mapTo(mutableSetOf()) { it.item }
    var filtered = copy(
        backupTypes = backupTypes.without(items),
        appBackupTypes = appBackupTypes.mapValues { it.value.without(items) },
        systemAppsBackupTypes = systemAppsBackupTypes.without(items).forSystemApp(),
        systemAppBackupTypes = systemAppBackupTypes.mapValues { it.value.without(items).forSystemApp() },
        customDirectories = if (AccessItem.CustomFolders in items) emptyList() else customDirectories,
        excludedCustomDirectories = if (AccessItem.CustomFolders in items) emptyList() else excludedCustomDirectories,
        excludedCustomPatterns = if (AccessItem.CustomFolders in items) emptyList() else excludedCustomPatterns,
        deviceData = deviceData.without(items),
        softkeystoreIdentity = softkeystoreIdentity && AccessItem.SoftkeystoreIdentity !in items
    )
    val userAppTypes = filtered.targetUserAppTypes(installedPackageNames)
    if (userAppTypes.isNotEmpty() && userAppTypes.none { it.anyEnabled() }) {
        filtered = filtered.copy(
            backupEnabled = false, selectedPackageNames = emptyList(), selectAllApps = false,
            excludedPackageNames = emptyList(), appBackupTypes = emptyMap(), appExcludedPaths = emptyMap()
        )
    }
    val systemAppTypes = filtered.targetSystemAppTypes()
    if (systemAppTypes.isNotEmpty() && systemAppTypes.none { it.anyEnabled() }) {
        filtered = filtered.copy(
            systemAppsBackupEnabled = false,
            selectedSystemPackageNames = emptyList(),
            systemAppBackupTypes = emptyMap(),
            systemAppExcludedPaths = emptyMap()
        )
    }
    return filtered
}

private fun RestoreWorkRequest.appTypes() = selectedApps.map { appRestoreTypes[it.packageName] ?: restoreTypes }

fun RestoreWorkRequest.missingAccess(access: AccessSnapshot): List<MissingAccess> {
    val items = buildSet {
        appTypes().forEach { addAll(it.items()) }
        if (selectedCustomDirectories.isNotEmpty()) add(AccessItem.CustomFolders)
        deviceData.enabledTypes().forEach { add(it.item()) }
        if (softkeystoreIdentity) add(AccessItem.SoftkeystoreIdentity)
    }
    return missingAccess(items, AccessOp.Restore, access)
}

/** Removes [missing] items after the user confirmed the skip prompt; apps with nothing left are not restored. */
fun RestoreWorkRequest.without(missing: List<MissingAccess>): RestoreWorkRequest {
    if (missing.isEmpty()) return this
    val items = missing.mapTo(mutableSetOf()) { it.item }
    val types = selectedApps.associate { it.packageName to (appRestoreTypes[it.packageName] ?: restoreTypes).without(items) }
    val dropFolders = AccessItem.CustomFolders in items
    return copy(
        restoreTypes = restoreTypes.without(items),
        selectedApps = selectedApps.filter { types.getValue(it.packageName).anyEnabled() },
        appRestoreTypes = types.filterValues { it.anyEnabled() },
        selectedCustomDirectories = if (dropFolders) emptyList() else selectedCustomDirectories,
        customDirectoryDestinations = if (dropFolders) emptyMap() else customDirectoryDestinations,
        preserveCustomDirectoryPaths = if (dropFolders) false else preserveCustomDirectoryPaths,
        deviceData = deviceData.without(items),
        softkeystoreIdentity = softkeystoreIdentity && AccessItem.SoftkeystoreIdentity !in items
    )
}
