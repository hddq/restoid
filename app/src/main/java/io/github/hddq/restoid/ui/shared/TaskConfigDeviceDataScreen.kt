@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.shared

import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.CalendarInfo
import io.github.hddq.restoid.model.ContactAccountInfo
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DeviceDataConfigScreen(
    contactsEnabled: Boolean,
    selectAllContactAccounts: Boolean = true,
    selectedContactAccountKeys: Set<String> = emptySet(),
    availableContactAccounts: List<ContactAccountInfo> = emptyList(),
    isLoadingContactAccounts: Boolean = false,
    callLogsEnabled: Boolean,
    messagesEnabled: Boolean = false,
    includeMms: Boolean = true,
    calendarEnabled: Boolean = false,
    selectAllCalendars: Boolean = true,
    selectedCalendarKeys: Set<String> = emptySet(),
    availableCalendars: List<CalendarInfo> = emptyList(),
    isLoadingCalendars: Boolean = false,
    healthConnectEnabled: Boolean = false,
    androidSettingsEnabled: Boolean = false,
    wifiNetworksEnabled: Boolean = false,
    wallpaperEnabled: Boolean = false,
    hasRoot: Boolean = false,
    hasShizuku: Boolean = false,
    onContactsEnabledChange: (Boolean) -> Unit,
    onToggleAllContactAccounts: () -> Unit = {},
    onToggleContactAccount: (String) -> Unit = {},
    onRefreshContactAccounts: () -> Unit = {},
    onCallLogsEnabledChange: (Boolean) -> Unit,
    onMessagesEnabledChange: (Boolean) -> Unit = {},
    onIncludeMmsChange: (Boolean) -> Unit = {},
    onCalendarEnabledChange: (Boolean) -> Unit = {},
    onToggleAllCalendars: () -> Unit = {},
    onToggleCalendar: (String) -> Unit = {},
    onRefreshCalendars: () -> Unit = {},
    onHealthConnectEnabledChange: (Boolean) -> Unit = {},
    onAndroidSettingsEnabledChange: (Boolean) -> Unit = {},
    onWifiNetworksEnabledChange: (Boolean) -> Unit = {},
    onWallpaperEnabledChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val (hasReadPermission, requestReadPermission) = rememberPermissionsState(
        Manifest.permission.READ_CONTACTS,
        onGranted = {
            onContactsEnabledChange(true)
            onRefreshContactAccounts()
        }
    )
    val (hasReadCallLogPermission, requestReadCallLogPermission) = rememberPermissionsState(
        Manifest.permission.READ_CALL_LOG,
        onGranted = { onCallLogsEnabledChange(true) }
    )
    val (hasReadSmsPermission, requestReadSmsPermission) = rememberPermissionsState(
        Manifest.permission.READ_SMS,
        onGranted = { onMessagesEnabledChange(true) }
    )
    val (hasReadCalendarPermission, requestReadCalendarPermission) = rememberPermissionsState(
        Manifest.permission.READ_CALENDAR,
        onGranted = {
            onCalendarEnabledChange(true)
            onRefreshCalendars()
        }
    )
    var showContactsOptionsSheet by rememberSaveable { mutableStateOf(false) }
    var showMessagesOptionsSheet by rememberSaveable { mutableStateOf(false) }
    var showCalendarOptionsSheet by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val hasPrivilegedAccess = hasRoot || hasShizuku
    var hasStorageAccess by remember {
        mutableStateOf(io.github.hddq.restoid.data.StoragePermissionRepository(context).hasStoragePermission())
    }
    val storageLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(storageLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasStorageAccess = io.github.hddq.restoid.data.StoragePermissionRepository(context).hasStoragePermission()
            }
        }
        storageLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { storageLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val hasWallpaperAccess = hasRoot || hasStorageAccess

    LaunchedEffect(hasReadPermission) {
        if (hasReadPermission) {
            onRefreshContactAccounts()
        }
    }

    LaunchedEffect(hasReadCalendarPermission) {
        if (hasReadCalendarPermission) {
            onRefreshCalendars()
        }
    }

    val contactsSubtitle = when {
        contactsEnabled && !hasReadPermission -> stringResource(R.string.device_data_contacts_permission_required)
        selectAllContactAccounts -> stringResource(R.string.device_data_contacts_all_accounts)
        else -> {
            val selectedCount = if (availableContactAccounts.isNotEmpty()) {
                availableContactAccounts.count { it.selectionKey in selectedContactAccountKeys }
            } else {
                selectedContactAccountKeys.size
            }
            if (selectedCount == 0) {
                stringResource(R.string.device_data_contacts_none_selected)
            } else {
                pluralStringResource(R.plurals.device_data_contacts_accounts_selected_count, selectedCount, selectedCount)
            }
        }
    }

    val calendarSubtitle = when {
        calendarEnabled && !hasReadCalendarPermission -> stringResource(R.string.device_data_calendar_permission_required)
        selectAllCalendars -> stringResource(R.string.device_data_calendar_all)
        else -> {
            val selectedCount = if (availableCalendars.isNotEmpty()) {
                availableCalendars.count { it.selectionKey in selectedCalendarKeys }
            } else {
                selectedCalendarKeys.size
            }
            if (selectedCount == 0) {
                stringResource(R.string.device_data_calendar_none_selected)
            } else {
                pluralStringResource(R.plurals.device_data_calendars_selected_count, selectedCount, selectedCount)
            }
        }
    }

    val isAndroidSettingsSupportedSdk = io.github.hddq.restoid.data.AndroidSettingsBackupRepository.isSupportedSdk()
    val androidSettingsAvailable = hasPrivilegedAccess && isAndroidSettingsSupportedSdk
    val androidSettingsSubtitle = when {
        !isAndroidSettingsSupportedSdk -> stringResource(R.string.device_data_android_settings_android_11_required)
        !hasPrivilegedAccess -> stringResource(R.string.device_data_privileged_access_required)
        else -> null
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 24.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "device_data_items") {
            ExpressiveCardGroup {
                TaskRow(
                    title = stringResource(R.string.device_data_contacts),
                    subtitle = contactsSubtitle,
                    icon = Icons.Outlined.Contacts,
                    checked = contactsEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasReadPermission) requestReadPermission() else onContactsEnabledChange(enabled)
                    },
                    onNavigate = {
                        if (hasReadPermission) {
                            onRefreshContactAccounts()
                        }
                        showContactsOptionsSheet = true
                    },
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_call_logs),
                    subtitle = if (callLogsEnabled && !hasReadCallLogPermission) {
                        stringResource(R.string.device_data_call_logs_permission_required)
                    } else {
                        null
                    },
                    icon = Icons.Outlined.Call,
                    checked = callLogsEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasReadCallLogPermission) requestReadCallLogPermission() else onCallLogsEnabledChange(enabled)
                    },
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_messages),
                    subtitle = when {
                        messagesEnabled && !hasReadSmsPermission -> stringResource(R.string.device_data_sms_permission_required)
                        includeMms -> stringResource(R.string.device_data_messages_include_mms_subtitle)
                        else -> stringResource(R.string.device_data_messages_sms_only_subtitle)
                    },
                    icon = Icons.Outlined.Sms,
                    checked = messagesEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasReadSmsPermission) requestReadSmsPermission() else onMessagesEnabledChange(enabled)
                    },
                    onNavigate = { showMessagesOptionsSheet = true },
                    shapes = ListItemDefaults.segmentedShapes(index = 2, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_calendar),
                    subtitle = calendarSubtitle,
                    icon = Icons.Outlined.CalendarMonth,
                    checked = calendarEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasReadCalendarPermission) {
                            requestReadCalendarPermission()
                        } else {
                            onCalendarEnabledChange(enabled)
                        }
                    },
                    onNavigate = {
                        if (hasReadCalendarPermission) {
                            onRefreshCalendars()
                        }
                        showCalendarOptionsSheet = true
                    },
                    shapes = ListItemDefaults.segmentedShapes(index = 3, count = 8)
                )
                val isHealthConnectSupportedSdk = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedSdk()
                val isHealthConnectSupportedEnv = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedEnvironment()
                val healthConnectAvailable = hasPrivilegedAccess && isHealthConnectSupportedEnv
                TaskRow(
                    title = stringResource(R.string.device_data_health_connect),
                    subtitle = when {
                        !isHealthConnectSupportedSdk -> stringResource(R.string.device_data_health_connect_android_16_required)
                        !isHealthConnectSupportedEnv -> stringResource(R.string.device_data_health_connect_primary_user_required)
                        !hasPrivilegedAccess -> stringResource(R.string.device_data_privileged_access_required)
                        else -> null
                    },
                    icon = Icons.Outlined.MonitorHeart,
                    checked = healthConnectEnabled,
                    onCheckedChange = { enabled ->
                        if (!enabled || healthConnectAvailable) {
                            onHealthConnectEnabledChange(enabled)
                        }
                    },
                    enabled = healthConnectAvailable || healthConnectEnabled,
                    shapes = ListItemDefaults.segmentedShapes(index = 4, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_android_settings),
                    subtitle = androidSettingsSubtitle,
                    icon = Icons.Outlined.Tune,
                    checked = androidSettingsEnabled,
                    onCheckedChange = { enabled ->
                        if (!enabled || androidSettingsAvailable) {
                            onAndroidSettingsEnabledChange(enabled)
                        }
                    },
                    enabled = androidSettingsAvailable || androidSettingsEnabled,
                    shapes = ListItemDefaults.segmentedShapes(index = 5, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_wifi_networks),
                    subtitle = if (!hasPrivilegedAccess) {
                        stringResource(R.string.device_data_privileged_access_required)
                    } else {
                        null
                    },
                    icon = Icons.Outlined.Wifi,
                    checked = wifiNetworksEnabled,
                    onCheckedChange = { enabled ->
                        if (!enabled || hasPrivilegedAccess) {
                            onWifiNetworksEnabledChange(enabled)
                        }
                    },
                    enabled = hasPrivilegedAccess || wifiNetworksEnabled,
                    shapes = ListItemDefaults.segmentedShapes(index = 6, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_wallpaper),
                    subtitle = if (!hasWallpaperAccess) {
                        stringResource(R.string.permission_reason_all_files_access)
                    } else {
                        null
                    },
                    icon = Icons.Outlined.Wallpaper,
                    checked = wallpaperEnabled,
                    onCheckedChange = { enabled ->
                        if (!enabled || hasWallpaperAccess) {
                            onWallpaperEnabledChange(enabled)
                        }
                    },
                    enabled = hasWallpaperAccess || wallpaperEnabled,
                    shapes = ListItemDefaults.segmentedShapes(index = 7, count = 8)
                )
            }
        }
    }

    if (showContactsOptionsSheet) {
        ContactsOptionsBottomSheet(
            selectAllContactAccounts = selectAllContactAccounts,
            selectedContactAccountKeys = selectedContactAccountKeys,
            availableContactAccounts = availableContactAccounts,
            isLoadingContactAccounts = isLoadingContactAccounts,
            hasReadContactsPermission = hasReadPermission,
            onRequestPermission = requestReadPermission,
            onToggleAllContactAccounts = onToggleAllContactAccounts,
            onToggleContactAccount = onToggleContactAccount,
            onDismissRequest = { showContactsOptionsSheet = false }
        )
    }

    if (showMessagesOptionsSheet) {
        MessagesOptionsBottomSheet(
            includeMms = includeMms,
            onIncludeMmsChange = onIncludeMmsChange,
            onDismissRequest = { showMessagesOptionsSheet = false }
        )
    }

    if (showCalendarOptionsSheet) {
        CalendarOptionsBottomSheet(
            selectAllCalendars = selectAllCalendars,
            selectedCalendarKeys = selectedCalendarKeys,
            availableCalendars = availableCalendars,
            isLoadingCalendars = isLoadingCalendars,
            hasReadCalendarPermission = hasReadCalendarPermission,
            onRequestPermission = requestReadCalendarPermission,
            onToggleAllCalendars = onToggleAllCalendars,
            onToggleCalendar = onToggleCalendar,
            onDismissRequest = { showCalendarOptionsSheet = false }
        )
    }
}
