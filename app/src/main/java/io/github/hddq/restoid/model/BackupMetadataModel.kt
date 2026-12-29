package io.github.hddq.restoid.model

import kotlinx.serialization.Serializable

@Serializable
data class CustomDirectoryMetadata(
    val size: Long,
    /** Null for snapshots made before the item type was recorded. */
    val isDirectory: Boolean? = null
)

@Serializable
data class BackedUpContactAccountSummary(
    val selectionKey: String,
    val accountName: String = "",
    val accountType: String = "",
    val displayName: String,
    val accountTypeLabel: String? = null,
    val isLocal: Boolean = false,
    val isReadOnly: Boolean = false,
    val contactCount: Int = 0
)

@Serializable
data class BackedUpCalendarSummary(
    val selectionKey: String,
    val name: String = "",
    val displayName: String,
    val accountName: String = "",
    val accountType: String = "",
    val color: Int? = null,
    val timeZone: String? = null,
    val isReadOnly: Boolean = false,
    val eventCount: Int = 0
)

@Serializable
data class ContactsBackupMetadata(
    val count: Int,
    val size: Long,
    val path: String,
    /** Backwards compatibility: null for snapshots created before contact account summaries were stored in restoid.json. */
    val accounts: List<BackedUpContactAccountSummary>? = null
)

@Serializable
data class CallLogsBackupMetadata(
    val count: Int,
    val size: Long,
    val path: String
)

@Serializable
data class MessagesBackupMetadata(
    val smsCount: Int = 0,
    val mmsCount: Int = 0,
    val size: Long,
    val path: String
)

@Serializable
data class CalendarBackupMetadata(
    val count: Int,
    val size: Long,
    val path: String,
    /** Backwards compatibility: null for snapshots created before calendar counts were stored in restoid.json. */
    val calendarCount: Int? = null,
    /** Backwards compatibility: null for snapshots created before calendar summaries were stored in restoid.json. */
    val calendars: List<BackedUpCalendarSummary>? = null
)

@Serializable
data class HealthConnectBackupMetadata(
    val count: Int,
    val size: Long,
    val path: String
)

@Serializable
data class AndroidSettingsBackupMetadata(
    val count: Int,
    val size: Long,
    val path: String
)

@Serializable
data class WifiNetworksBackupMetadata(
    val count: Int,
    val size: Long,
    val path: String,
    val skippedCount: Int = 0
)

@Serializable
data class WallpaperBackupMetadata(
    val hasHome: Boolean = false,
    val hasLock: Boolean = false,
    val lockSharesHome: Boolean = false,
    val size: Long,
    val path: String
)

@Serializable
data class DeviceDataMetadata(
    val contacts: ContactsBackupMetadata? = null,
    val callLogs: CallLogsBackupMetadata? = null,
    val messages: MessagesBackupMetadata? = null,
    val calendar: CalendarBackupMetadata? = null,
    val healthConnect: HealthConnectBackupMetadata? = null,
    val androidSettings: AndroidSettingsBackupMetadata? = null,
    val wifiNetworks: WifiNetworksBackupMetadata? = null,
    val wallpaper: WallpaperBackupMetadata? = null
)

/**
 * Represents the top-level structure of the `restoid.json` metadata file.
 * It contains a map of applications that were included in the snapshot.
 *
 * @param apps A map where the key is the package name (e.g., "com.example.app") and
 * the value is an [AppMetadata] object containing details about the backup for that app.
 */
@Serializable
data class RestoidMetadata(
    val apps: Map<String, AppMetadata>,
    val customDirectories: Map<String, CustomDirectoryMetadata> = emptyMap(),
    val deviceData: DeviceDataMetadata? = null,
    val softkeystoreIdentity: SoftkeystoreIdentityMetadata? = null,
    /** Restoid versionName that took the snapshot; null for snapshots created before 1.5.0. */
    val restoidVersion: String? = null
)

/**
 * The softkeystore module's identity, which opens every app's backed-up software keys. Kept in its own
 * snapshot file at [path] (base64), not in restoid.json, because restoid.json is cached on the device.
 */
@Serializable
data class SoftkeystoreIdentityMetadata(
    val path: String
)

@Serializable
data class ArchivedActivityMetadata(
    val componentName: String,
    val label: String
)

/**
 * Metadata required on Android 15+ to install a missing app as an archived stub without APKs.
 */
@Serializable
data class AppArchiveMetadata(
    val signingSchemeVersion: Int,
    val apkContentsSigners: List<String>,
    val signingCertificateHistory: List<String> = emptyList(),
    val targetSdkVersion: Int,
    val launcherActivities: List<ArchivedActivityMetadata> = emptyList(),
    val defaultToDeviceProtectedStorage: String? = null,
    val requestLegacyExternalStorage: String? = null,
    val userDataFragile: String? = null
)

@Serializable
data class InstallArchivedPackagePayload(
    val userId: Int = 0,
    val packageName: String,
    val installerPackageName: String,
    val packageSource: Int? = null,
    val versionCode: Long = 0L,
    val archiveInfo: AppArchiveMetadata
)

@Serializable
data class AppOpPermission(
    val op: String,
    val isUidMode: Boolean = false
)

/**
 * Special app access and privileged OS grants recorded per application at backup time.
 */
@Serializable
data class SpecialAccessMetadata(
    val allowedAppOps: List<AppOpPermission> = emptyList(),
    val activeDeviceAdmins: List<String> = emptyList(),
    val enabledNotificationListeners: List<String> = emptyList(),
    val notificationPolicyAccess: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false
) {
    fun isEmpty(): Boolean =
        allowedAppOps.isEmpty() &&
            activeDeviceAdmins.isEmpty() &&
            enabledNotificationListeners.isEmpty() &&
            !notificationPolicyAccess &&
            !ignoringBatteryOptimizations
}

/**
 * Contains metadata for a single application within a snapshot.
 * This information helps in understanding what was backed up for each app.
 *
 * @param size The total calculated size of the backed-up files for this app in bytes.
 * @param types A list of strings indicating which parts of the app were backed up
 * (e.g., "apk", "data", "user_de").
 * @param versionCode The version code of the app at the time of backup.
 * @param versionName The version name of the app at the time of backup.
 * @param installerPackageName The package name of the installer that originally installed this app
 * (e.g., "com.android.vending", "org.fdroid.fdroid"), or null if unavailable.
 * @param packageSource The Android 13+ PackageInstaller.PACKAGE_SOURCE_* value recorded at backup time,
 * or null if unavailable/unspecified.
 * @param grantedRuntimePermissions A list of dangerous/runtime permissions that were granted
 * for this app at backup time (e.g., camera, location).
 * @param specialAccess Special app access grants (AppOps, device admin, notification listeners,
 * DND policy access, unrestricted battery) recorded for this app at backup time.
 * @param enabledAccessibilityServices Enabled accessibility service components belonging to this app.
 * @param ssaid Per-app Settings Secure Android ID (SSAID) recorded at backup time.
 * @param detailedSizes A map detailing the specific sizes of backed up components (e.g. "apk" to bytes)
 * calculated from the restic snapshot.
 */
@Serializable
data class AppMetadata(
    val size: Long,
    val types: List<String>,
    val versionCode: Long,
    val versionName: String,
    val appName: String? = null,
    val installerPackageName: String? = null,
    val packageSource: Int? = null,
    val grantedRuntimePermissions: List<String> = emptyList(),
    val specialAccess: SpecialAccessMetadata? = null,
    val enabledAccessibilityServices: List<String> = emptyList(),
    val networkPolicies: List<String> = emptyList(),
    val ssaid: String? = null,
    /**
     * True if the app owned Android Keystore keys at backup time whose data may not survive a restore:
     * hardware keys, or software keys (softkeystore module) that were not backed up.
     */
    val hasKeystoreKeys: Boolean = false,
    /** The app's software keys from the softkeystore module, in the module's keys file format. */
    val softwareKeys: String? = null,
    val isSystemApp: Boolean = false,
    val archiveInfo: AppArchiveMetadata? = null,
    val detailedSizes: Map<String, Long> = emptyMap()
) {
    fun hasSpecialAccessBackup(): Boolean = specialAccess?.isEmpty() == false

    fun hasAccessibilityBackup(): Boolean = enabledAccessibilityServices.isNotEmpty()

    fun hasNetworkPolicyBackup(): Boolean = "network_policy" in types || networkPolicies.isNotEmpty()

    fun hasSsaidBackup(): Boolean = !ssaid.isNullOrBlank()

    fun hasSoftwareKeysBackup(): Boolean = !softwareKeys.isNullOrBlank()

    companion object {
        val METADATA_ONLY_BACKUP_TYPES = setOf(
            "permissions",
            "special_access",
            "accessibility",
            "network_policy",
            "ssaid",
            "software_keys"
        )
    }
}
