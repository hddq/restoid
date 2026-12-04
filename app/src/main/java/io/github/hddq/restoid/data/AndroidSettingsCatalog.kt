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
        fun fromWireName(name: String): SettingsNamespace? = entries.firstOrNull { it.wireName == name }
    }
}

enum class AndroidSettingsCategory(val key: String) {
    DISPLAY("display"),
    SOUND("sound"),
    NAVIGATION("navigation"),
    LOCKSCREEN_NOTIFICATIONS("lockscreen_notifications"),
    NETWORK("network"),
    DATE_TIME_INPUT("date_time_input"),
    ACCESSIBILITY("accessibility"),
    DEVELOPER("developer"),
    LINEAGE_EXTRAS("lineage_extras");

    companion object {
        fun fromKey(key: String): AndroidSettingsCategory? = entries.firstOrNull { it.key == key }
        val allKeys: Set<String> = entries.mapTo(linkedSetOf()) { it.key }
    }
}

data class SettingKeySpec(
    val namespace: SettingsNamespace,
    val key: String,
    val category: AndroidSettingsCategory
)

@Serializable
data class SettingEntry(
    val namespace: String,
    val key: String,
    val value: String,
    val category: String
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
        const val FORMAT_VERSION = 1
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
 * Curated catalog of AOSP + LineageOS settings that move safely across devices.
 *
 * Deliberately excludes device identity (`android_id`, `bluetooth_address`), setup bootstrap flags,
 * hardware-calibrated values (`display_density_forced`, raw brightness, refresh rates), active
 * connection/ADB toggles (`adb_enabled`, `adb_wifi_enabled`, `airplane_mode_on`), and app-bound
 * component lists already handled per-app by Restoid.
 */
object AndroidSettingsCatalog {

    private fun specs(
        category: AndroidSettingsCategory,
        namespace: SettingsNamespace,
        vararg keys: String
    ): List<SettingKeySpec> = keys.map { SettingKeySpec(namespace, it, category) }

    val allSpecs: List<SettingKeySpec> = buildList {
        // 1. Display & Appearance
        addAll(
            specs(
                AndroidSettingsCategory.DISPLAY,
                SettingsNamespace.SYSTEM,
                "screen_off_timeout",
                "screen_brightness_mode",
                "accelerometer_rotation",
                "user_rotation",
                "font_scale"
            )
        )
        addAll(
            specs(
                AndroidSettingsCategory.DISPLAY,
                SettingsNamespace.SECURE,
                "ui_night_mode",
                "ui_night_mode_custom_type",
                "dark_theme_custom_start_time",
                "dark_theme_custom_end_time",
                "night_display_activated",
                "night_display_auto_mode",
                "night_display_color_temperature",
                "night_display_custom_start_time",
                "night_display_custom_end_time",
                "font_weight_adjustment",
                "theme_customization_overlay_packages",
                "show_rotation_suggestions",
                "screensaver_enabled",
                "screensaver_activate_on_dock",
                "screensaver_activate_on_sleep",
                "doze_always_on",
                "doze_pulse_on_pick_up",
                "doze_tap_gesture",
                "doze_double_tap_gesture",
                "wake_gesture_enabled"
            )
        )

        // 2. Sound & Vibration
        addAll(
            specs(
                AndroidSettingsCategory.SOUND,
                SettingsNamespace.SYSTEM,
                "volume_ring_speaker",
                "volume_notification_speaker",
                "volume_alarm_speaker",
                "volume_music_speaker",
                "volume_voice_speaker",
                "vibrate_when_ringing",
                "vibrate_on",
                "apply_ramping_ringer",
                "haptic_feedback_enabled",
                "sound_effects_enabled",
                "dtmf_tone",
                "lockscreen_sounds_enabled",
                "ring_vibration_intensity",
                "notification_vibration_intensity",
                "haptic_feedback_intensity",
                "alarm_vibration_intensity",
                "media_vibration_intensity",
                "keyboard_vibration_enabled"
            )
        )
        addAll(
            specs(
                AndroidSettingsCategory.SOUND,
                SettingsNamespace.SECURE,
                "charging_sounds_enabled",
                "charging_vibration_enabled"
            )
        )

        // 3. Navigation, Gestures & System UI
        addAll(
            specs(
                AndroidSettingsCategory.NAVIGATION,
                SettingsNamespace.SYSTEM,
                "status_bar_show_battery_percent"
            )
        )
        addAll(
            specs(
                AndroidSettingsCategory.NAVIGATION,
                SettingsNamespace.SECURE,
                "navigation_mode",
                "back_gesture_inset_scale_left",
                "back_gesture_inset_scale_right",
                "sysui_qs_tiles",
                "icon_blacklist",
                "camera_double_tap_power_gesture_disabled",
                "assist_gesture_enabled",
                "one_handed_mode_enabled",
                "one_handed_mode_timeout",
                "volume_hush_gesture"
            )
        )
        addAll(
            specs(
                AndroidSettingsCategory.NAVIGATION,
                SettingsNamespace.GLOBAL,
                "power_button_long_press"
            )
        )

        // 4. Lock Screen & Notifications
        addAll(
            specs(
                AndroidSettingsCategory.LOCKSCREEN_NOTIFICATIONS,
                SettingsNamespace.SECURE,
                "lock_screen_lock_after_timeout",
                "lock_screen_show_notifications",
                "lock_screen_allow_private_notifications",
                "lock_screen_show_silent_notifications",
                "lock_screen_owner_info_enabled",
                "lock_screen_owner_info",
                "lockscreen_use_double_line_clock",
                "notification_badging",
                "notification_history_enabled",
                "show_notification_snooze"
            )
        )
        addAll(
            specs(
                AndroidSettingsCategory.LOCKSCREEN_NOTIFICATIONS,
                SettingsNamespace.GLOBAL,
                "notification_bubbles",
                "heads_up_notifications_enabled"
            )
        )

        // 5. Network & Connectivity (non-credential settings)
        addAll(
            specs(
                AndroidSettingsCategory.NETWORK,
                SettingsNamespace.GLOBAL,
                "private_dns_mode",
                "private_dns_specifier",
                "captive_portal_mode",
                "captive_portal_http_url",
                "captive_portal_https_url",
                "wifi_wakeup_enabled",
                "wifi_scan_always_enabled",
                "wifi_sleep_policy",
                "wifi_networks_available_notification_on",
                "avoid_bad_wifi",
                "ble_scan_always_enabled",
                "mobile_data_always_on",
                "data_roaming"
            )
        )

        // 6. Date, Time & Input
        addAll(
            specs(
                AndroidSettingsCategory.DATE_TIME_INPUT,
                SettingsNamespace.SYSTEM,
                "time_12_24",
                "show_password",
                "pointer_speed"
            )
        )
        addAll(
            specs(
                AndroidSettingsCategory.DATE_TIME_INPUT,
                SettingsNamespace.SECURE,
                "show_ime_with_hard_keyboard",
                "spell_checker_enabled"
            )
        )
        addAll(
            specs(
                AndroidSettingsCategory.DATE_TIME_INPUT,
                SettingsNamespace.GLOBAL,
                "auto_time",
                "auto_time_zone"
            )
        )

        // 7. Accessibility
        addAll(
            specs(
                AndroidSettingsCategory.ACCESSIBILITY,
                SettingsNamespace.SYSTEM,
                "master_mono",
                "master_balance"
            )
        )
        addAll(
            specs(
                AndroidSettingsCategory.ACCESSIBILITY,
                SettingsNamespace.SECURE,
                "high_text_contrast_enabled",
                "accessibility_display_inversion_enabled",
                "accessibility_display_daltonizer_enabled",
                "accessibility_display_daltonizer",
                "accessibility_large_pointer_icon",
                "reduce_bright_colors_activated",
                "reduce_bright_colors_level",
                "reduce_bright_colors_persist_across_reboots",
                "accessibility_captioning_enabled",
                "accessibility_captioning_font_scale",
                "accessibility_captioning_preset",
                "long_press_timeout",
                "accessibility_interactive_ui_timeout_ms",
                "accessibility_non_interactive_ui_timeout_ms"
            )
        )

        // 8. Developer Options
        addAll(
            specs(
                AndroidSettingsCategory.DEVELOPER,
                SettingsNamespace.GLOBAL,
                "development_settings_enabled",
                "window_animation_scale",
                "transition_animation_scale",
                "animator_duration_scale",
                "stay_on_while_plugged_in",
                "force_resizable_activities",
                "non_resizable_multi_window",
                "bluetooth_disable_absolute_volume",
                "wifi_verbose_logging_enabled"
            )
        )
        addAll(
            specs(
                AndroidSettingsCategory.DEVELOPER,
                SettingsNamespace.SYSTEM,
                "show_touches",
                "pointer_location"
            )
        )

        // 9. LineageOS Extras
        addAll(
            specs(
                AndroidSettingsCategory.LINEAGE_EXTRAS,
                SettingsNamespace.LINEAGE_SYSTEM,
                "status_bar_clock",
                "status_bar_am_pm",
                "status_bar_clock_seconds",
                "status_bar_battery_style",
                "status_bar_show_battery_percent",
                "status_bar_brightness_control",
                "double_tap_sleep_gesture",
                "qs_quick_pulldown",
                "volbtn_music_controls",
                "volume_wake_screen",
                "navigation_bar_arrow_keys",
                "torch_long_press_power_gesture",
                "torch_long_press_power_timeout",
                "lockscreen_rotation",
                "click_partial_screenshot",
                "display_temperature_mode",
                "display_temperature_day",
                "display_temperature_night",
                "display_color_enhance",
                "charging_control_enabled",
                "charging_control_mode",
                "charging_control_charging_limit",
                "charging_control_target_time",
                "proximity_on_wake",
                "high_touch_polling_rate_enable",
                "high_touch_sensitivity_enable"
            )
        )
        addAll(
            specs(
                AndroidSettingsCategory.LINEAGE_EXTRAS,
                SettingsNamespace.LINEAGE_SECURE,
                "advanced_reboot",
                "advanced_reboot_secured",
                "berry_black_theme",
                "kill_app_longpress_back",
                "lockscreen_visualizer",
                "network_traffic_mode",
                "network_traffic_position",
                "network_traffic_autohide",
                "network_traffic_hide_arrows",
                "qs_brightness_slider_position",
                "qs_show_auto_brightness",
                "qs_show_brightness_slider",
                "volume_panel_on_left",
                "double_tap_sleep_anywhere"
            )
        )
        addAll(
            specs(
                AndroidSettingsCategory.LINEAGE_EXTRAS,
                SettingsNamespace.LINEAGE_GLOBAL,
                "wake_when_plugged_or_unplugged"
            )
        )
    }

    private val lookupByNamespaceAndKey: Map<Pair<SettingsNamespace, String>, SettingKeySpec> =
        allSpecs.associateBy { it.namespace to it.key }

    fun findSpec(namespace: SettingsNamespace, key: String): SettingKeySpec? =
        lookupByNamespaceAndKey[namespace to key]

    fun namespacesForCategories(categories: Set<AndroidSettingsCategory>): Set<SettingsNamespace> =
        allSpecs.filter { it.category in categories }.mapTo(linkedSetOf()) { it.namespace }
}
