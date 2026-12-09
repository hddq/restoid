package io.github.hddq.restoid.data

import kotlinx.serialization.Serializable

enum class SettingsNamespace(val wireName: String, val isLineage: Boolean) {
    SYSTEM("system", false),
    SECURE("secure", false),
    GLOBAL("global", false),
    LINEAGE_SYSTEM("lineage_system", true),
    LINEAGE_SECURE("lineage_secure", true),
    LINEAGE_GLOBAL("lineage_global", true);

    val cliNamespace: String
        get() = wireName.removePrefix("lineage_")

    companion object {
        val aospEntries: List<SettingsNamespace> = listOf(SYSTEM, SECURE, GLOBAL)
        val lineageEntries: List<SettingsNamespace> = listOf(LINEAGE_SYSTEM, LINEAGE_SECURE, LINEAGE_GLOBAL)

        fun fromWireName(name: String): SettingsNamespace? = entries.firstOrNull { it.wireName == name }
    }
}

@Serializable
data class SettingEntry(
    val namespace: String,
    val key: String,
    val value: String
)

@Serializable
data class AndroidSettingsBackupPayload(
    val formatVersion: Int = FORMAT_VERSION,
    val sdkInt: Int = 0,
    val deviceModel: String = "",
    val lineageVersion: String? = null,
    val entries: List<SettingEntry> = emptyList()
) {
    companion object {
        const val FORMAT_VERSION = 2
    }
}

@Serializable
data class WifiNetworkEntry(
    val ssid: String,
    val securityType: String,
    val preSharedKey: String? = null,
    val hiddenSsid: Boolean = false,
    val metered: Boolean = false,
    val autoJoin: Boolean = true,
    val shared: Boolean = true,
    val macRandomization: String? = null
)

@Serializable
data class WifiNetworksBackupPayload(
    val formatVersion: Int = FORMAT_VERSION,
    val sdkInt: Int = 0,
    val deviceModel: String = "",
    val networks: List<WifiNetworkEntry> = emptyList(),
    val skippedCount: Int = 0
) {
    companion object {
        const val FORMAT_VERSION = 1
    }
}

/**
 * Minimal safety exclusions applied on top of the ROM's own backup/validator tables.
 *
 * AOSP keys come dynamically from `SettingsProvider.apk`'s
 * `android.provider.settings.backup.{System,Secure,Global}Settings.SETTINGS_TO_BACKUP`.
 * LineageOS keys come dynamically from `org.lineageos.platform.jar`'s
 * `lineageos.providers.LineageSettings.{System,Secure,Global}.VALIDATORS`.
 *
 * Keys whose AOSP validator is a component-name, package-name, accessibility-target-list,
 * autofill/credential service, or URI validator are also excluded dynamically by validator type.
 */
object AndroidSettingsExclusions {

    /**
     * AOSP keys that `SettingsBackupAgent` handles with custom translation/merging
     * or that conflict with Restoid's per-app restore / live system services.
     */
    val aospExcludedKeys: Set<String> = setOf(
        // Media content URIs (numeric IDs don't transfer across devices)
        "ringtone",
        "notification_sound",
        "alarm_alert",
        // App/component-bound lists handled per-app by Restoid or unsafe to write raw
        "enabled_accessibility_services",
        "accessibility_shortcut_target_service",
        "accessibility_button_targets",
        "accessibility_qs_targets",
        "default_input_method",
        "enabled_input_methods",
        "selected_input_method_subtype",
        "selected_spell_checker",
        "screensaver_components",
        "nfc_payment_default_component",
        "enabled_vr_listeners",
        "enabled_notification_listeners",
        "enabled_notification_policy_access_packages",
        "autofill_service",
        "credential_service",
        "voice_interaction_service",
        "assistant",
        // Device identity / active debug / provisioning safety net
        "android_id",
        "bluetooth_address",
        "device_provisioned",
        "user_setup_complete",
        "adb_enabled",
        "adb_wifi_enabled",
        "airplane_mode_on"
    )

    /**
     * LineageOS `VALIDATORS` covers every public Lineage key (not just backup-safe ones),
     * so exclude hardware-specific, security-sensitive, and test-only keys.
     */
    val lineageExcludedKeys: Set<String> = setOf(
        "force_show_navbar",
        "enable_taskbar",
        "display_picture_adjustment",
        "trust_restrict_usb",
        "__magical_test_passing_enabler"
    )

    /**
     * Static field names on `android.provider.settings.validators.SettingsValidators`
     * whose validator instances indicate component, package, accessibility target,
     * autofill/credential, or media URI values that must not be written raw via `settings put`.
     */
    val unsafeAospValidatorFieldNames: Set<String> = setOf(
        "COMPONENT_NAME_VALIDATOR",
        "NULLABLE_COMPONENT_NAME_VALIDATOR",
        "PACKAGE_NAME_VALIDATOR",
        "COLON_SEPARATED_COMPONENT_LIST_VALIDATOR",
        "COMMA_SEPARATED_COMPONENT_LIST_VALIDATOR",
        "COLON_SEPARATED_PACKAGE_LIST_VALIDATOR",
        "ACCESSIBILITY_SHORTCUT_TARGET_LIST_VALIDATOR",
        "AUTOFILL_SERVICE_VALIDATOR",
        "CREDENTIAL_SERVICE_VALIDATOR",
        "URI_VALIDATOR"
    )

    fun isExcludedKey(namespace: SettingsNamespace, key: String): Boolean {
        if (key.startsWith("volume_")) return true
        return if (namespace.isLineage) {
            key in lineageExcludedKeys
        } else {
            key in aospExcludedKeys
        }
    }
}
