package io.github.hddq.restoid.work

import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AndroidSettingsBackupRepository
import io.github.hddq.restoid.data.CalendarBackupRepository
import io.github.hddq.restoid.data.CallLogsBackupRepository
import io.github.hddq.restoid.data.ContactsBackupRepository
import io.github.hddq.restoid.data.HealthConnectBackupRepository
import io.github.hddq.restoid.data.MessagesBackupRepository
import io.github.hddq.restoid.data.WallpaperBackupRepository
import io.github.hddq.restoid.data.WifiNetworksBackupRepository
import io.github.hddq.restoid.model.DeviceDataMetadata

/** Order matches the historical export/import order. Paths and file names are snapshot layout. */
enum class DeviceDataType(
    val relativeStagingPath: String,
    val fileName: String,
    val labelRes: Int,
    val restoreMissingRes: Int,
    val searchSnapshotForFile: Boolean
) {
    CONTACTS(ContactsBackupRepository.CONTACTS_RELATIVE_STAGING_PATH, ContactsBackupRepository.CONTACTS_FILE_NAME, R.string.device_data_contacts, R.string.restore_failure_contacts_missing, true),
    CALL_LOGS(CallLogsBackupRepository.CALL_LOGS_RELATIVE_STAGING_PATH, CallLogsBackupRepository.CALL_LOGS_FILE_NAME, R.string.device_data_call_logs, R.string.restore_failure_call_logs_missing, true),
    MESSAGES(MessagesBackupRepository.MESSAGES_RELATIVE_STAGING_PATH, MessagesBackupRepository.MESSAGES_FILE_NAME, R.string.device_data_messages, R.string.restore_failure_messages_missing, true),
    CALENDAR(CalendarBackupRepository.CALENDAR_RELATIVE_STAGING_PATH, CalendarBackupRepository.CALENDAR_FILE_NAME, R.string.device_data_calendar, R.string.restore_failure_calendar_missing, true),
    HEALTH_CONNECT(HealthConnectBackupRepository.HEALTH_CONNECT_RELATIVE_STAGING_PATH, HealthConnectBackupRepository.HEALTH_CONNECT_MANIFEST_FILE_NAME, R.string.device_data_health_connect, R.string.restore_failure_health_connect_missing, true),
    ANDROID_SETTINGS(AndroidSettingsBackupRepository.SETTINGS_RELATIVE_STAGING_PATH, AndroidSettingsBackupRepository.SETTINGS_FILE_NAME, R.string.device_data_android_settings, R.string.restore_failure_android_settings_missing, false),
    WIFI_NETWORKS(WifiNetworksBackupRepository.WIFI_NETWORKS_RELATIVE_STAGING_PATH, WifiNetworksBackupRepository.WIFI_NETWORKS_FILE_NAME, R.string.device_data_wifi_networks, R.string.restore_failure_wifi_networks_missing, false),
    WALLPAPER(WallpaperBackupRepository.WALLPAPER_RELATIVE_STAGING_PATH, WallpaperBackupRepository.WALLPAPER_MANIFEST_FILE_NAME, R.string.device_data_wallpaper, R.string.restore_failure_wallpaper_missing, false)
}

private fun enabledTypes(vararg flags: Pair<DeviceDataType, Boolean>) =
    flags.filter { it.second }.map { it.first }

fun DeviceDataBackupSelection.enabledTypes(): List<DeviceDataType> = enabledTypes(
    DeviceDataType.CONTACTS to contacts,
    DeviceDataType.CALL_LOGS to callLogs,
    DeviceDataType.MESSAGES to messages,
    DeviceDataType.CALENDAR to calendar,
    DeviceDataType.HEALTH_CONNECT to healthConnect,
    DeviceDataType.ANDROID_SETTINGS to androidSettings,
    DeviceDataType.WIFI_NETWORKS to wifiNetworks,
    DeviceDataType.WALLPAPER to wallpaper
)

fun DeviceDataRestoreSelection.enabledTypes(): List<DeviceDataType> = enabledTypes(
    DeviceDataType.CONTACTS to contacts,
    DeviceDataType.CALL_LOGS to callLogs,
    DeviceDataType.MESSAGES to messages,
    DeviceDataType.CALENDAR to calendar,
    DeviceDataType.HEALTH_CONNECT to healthConnect,
    DeviceDataType.ANDROID_SETTINGS to androidSettings,
    DeviceDataType.WIFI_NETWORKS to wifiNetworks,
    DeviceDataType.WALLPAPER to wallpaper
)

fun DeviceDataMetadata.pathFor(type: DeviceDataType): String? = when (type) {
    DeviceDataType.CONTACTS -> contacts?.path
    DeviceDataType.CALL_LOGS -> callLogs?.path
    DeviceDataType.MESSAGES -> messages?.path
    DeviceDataType.CALENDAR -> calendar?.path
    DeviceDataType.HEALTH_CONNECT -> healthConnect?.path
    DeviceDataType.ANDROID_SETTINGS -> androidSettings?.path
    DeviceDataType.WIFI_NETWORKS -> wifiNetworks?.path
    DeviceDataType.WALLPAPER -> wallpaper?.path
}
