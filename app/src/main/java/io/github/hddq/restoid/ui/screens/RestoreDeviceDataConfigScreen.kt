package io.github.hddq.restoid.ui.screens

import android.Manifest
import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.CalendarBackupMetadata
import io.github.hddq.restoid.model.CalendarInfo
import io.github.hddq.restoid.model.CallLogsBackupMetadata
import io.github.hddq.restoid.model.HealthConnectBackupMetadata
import io.github.hddq.restoid.model.MessagesBackupMetadata
import io.github.hddq.restoid.model.ContactAccountInfo
import io.github.hddq.restoid.model.ContactsBackupMetadata
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.restore.RestoreViewModel
import io.github.hddq.restoid.ui.shared.CalendarOptionsBottomSheet
import io.github.hddq.restoid.ui.shared.ContactsOptionsBottomSheet
import io.github.hddq.restoid.ui.shared.MessagesOptionsBottomSheet
import io.github.hddq.restoid.ui.shared.TaskRow
import io.github.hddq.restoid.ui.shared.rememberPermissionsState

@Composable
fun RestoreDeviceDataConfigScreen(
    viewModel: RestoreViewModel,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val shizukuAccessState by viewModel.shizukuAccessState.collectAsStateWithLifecycle()
    val hasShizuku = shizukuAccessState == io.github.hddq.restoid.data.ShizukuAccessState.Granted

    val (hasWriteContactsPermission, requestContactsPermissions) = rememberPermissionsState(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        onGranted = { viewModel.setRestoreContactsEnabled(true) }
    )
    val (hasWriteCallLogPermission, requestCallLogsPermissions) = rememberPermissionsState(
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG,
        onGranted = { viewModel.setRestoreCallLogsEnabled(true) }
    )
    val (hasWriteCalendarPermission, requestCalendarPermissions) = rememberPermissionsState(
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
        onGranted = { viewModel.setRestoreCalendarEnabled(true) }
    )

    RestoreDeviceDataConfigContent(
        contactsMetadata = uiState.contactsMetadata,
        callLogsMetadata = uiState.callLogsMetadata,
        messagesMetadata = uiState.messagesMetadata,
        calendarMetadata = uiState.calendarMetadata,
        healthConnectMetadata = uiState.healthConnectMetadata,
        androidSettingsMetadata = uiState.androidSettingsMetadata,
        wifiNetworksMetadata = uiState.wifiNetworksMetadata,
        wallpaperMetadata = uiState.wallpaperMetadata,
        hasRoot = hasRoot,
        hasShizuku = hasShizuku,
        restoreContactsEnabled = uiState.restoreContactsEnabled,
        restoreCallLogsEnabled = uiState.restoreCallLogsEnabled,
        restoreMessagesEnabled = uiState.restoreMessagesEnabled,
        restoreIncludeMms = uiState.restoreIncludeMms,
        restoreCalendarEnabled = uiState.restoreCalendarEnabled,
        restoreHealthConnectEnabled = uiState.restoreHealthConnectEnabled,
        restoreAndroidSettingsEnabled = uiState.restoreAndroidSettingsEnabled,
        restoreWifiNetworksEnabled = uiState.restoreWifiNetworksEnabled,
        restoreWallpaperEnabled = uiState.restoreWallpaperEnabled,
        hasContactsPermission = hasWriteContactsPermission,
        hasCallLogsPermission = hasWriteCallLogPermission,
        hasCalendarPermission = hasWriteCalendarPermission,
        selectAllContactAccounts = uiState.contactAccounts.selectAll,
        selectedContactAccountKeys = uiState.contactAccounts.selectedKeys,
        availableContactAccounts = uiState.contactAccounts.available,
        isLoadingContactAccounts = uiState.contactAccounts.isLoading,
        contactAccountsError = uiState.contactAccounts.error,
        selectAllCalendars = uiState.calendars.selectAll,
        selectedCalendarKeys = uiState.calendars.selectedKeys,
        availableCalendars = uiState.calendars.available,
        isLoadingCalendars = uiState.calendars.isLoading,
        calendarsError = uiState.calendars.error,
        onContactsEnabledChange = viewModel::setRestoreContactsEnabled,
        onCallLogsEnabledChange = viewModel::setRestoreCallLogsEnabled,
        onMessagesEnabledChange = viewModel::setRestoreMessagesEnabled,
        onIncludeMmsChange = viewModel::setRestoreIncludeMms,
        onCalendarEnabledChange = viewModel::setRestoreCalendarEnabled,
        onHealthConnectEnabledChange = viewModel::setRestoreHealthConnectEnabled,
        onAndroidSettingsEnabledChange = viewModel::setRestoreAndroidSettingsEnabled,
        onWifiNetworksEnabledChange = viewModel::setRestoreWifiNetworksEnabled,
        onWallpaperEnabledChange = viewModel::setRestoreWallpaperEnabled,
        onRequestContactsPermission = requestContactsPermissions,
        onRequestCallLogsPermission = requestCallLogsPermissions,
        onRequestCalendarPermission = requestCalendarPermissions,
        onLoadSnapshotContactAccounts = { viewModel.loadSnapshotContactAccounts() },
        onRetrySnapshotContactAccounts = { viewModel.loadSnapshotContactAccounts(force = true) },
        onToggleAllContactAccounts = viewModel::toggleAllContactAccounts,
        onToggleContactAccount = viewModel::toggleContactAccount,
        onLoadSnapshotCalendars = { viewModel.loadSnapshotCalendars() },
        onRetrySnapshotCalendars = { viewModel.loadSnapshotCalendars(force = true) },
        onToggleAllCalendars = viewModel::toggleAllCalendars,
        onToggleCalendar = viewModel::toggleCalendar,
        modifier = modifier,
        contentPadding = contentPadding
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RestoreDeviceDataConfigContent(
    contactsMetadata: ContactsBackupMetadata?,
    callLogsMetadata: CallLogsBackupMetadata?,
    messagesMetadata: MessagesBackupMetadata? = null,
    calendarMetadata: CalendarBackupMetadata?,
    healthConnectMetadata: HealthConnectBackupMetadata? = null,
    androidSettingsMetadata: io.github.hddq.restoid.model.AndroidSettingsBackupMetadata? = null,
    wifiNetworksMetadata: io.github.hddq.restoid.model.WifiNetworksBackupMetadata? = null,
    wallpaperMetadata: io.github.hddq.restoid.model.WallpaperBackupMetadata? = null,
    hasRoot: Boolean = true,
    hasShizuku: Boolean = false,
    restoreContactsEnabled: Boolean,
    restoreCallLogsEnabled: Boolean,
    restoreMessagesEnabled: Boolean = false,
    restoreIncludeMms: Boolean = true,
    restoreCalendarEnabled: Boolean,
    restoreHealthConnectEnabled: Boolean = false,
    restoreAndroidSettingsEnabled: Boolean = false,
    restoreWifiNetworksEnabled: Boolean = false,
    restoreWallpaperEnabled: Boolean = false,
    hasContactsPermission: Boolean = true,
    hasCallLogsPermission: Boolean = true,
    hasCalendarPermission: Boolean = true,
    selectAllContactAccounts: Boolean = true,
    selectedContactAccountKeys: Set<String> = emptySet(),
    availableContactAccounts: List<ContactAccountInfo> = emptyList(),
    isLoadingContactAccounts: Boolean = false,
    contactAccountsError: String? = null,
    selectAllCalendars: Boolean = true,
    selectedCalendarKeys: Set<String> = emptySet(),
    availableCalendars: List<CalendarInfo> = emptyList(),
    isLoadingCalendars: Boolean = false,
    calendarsError: String? = null,
    onContactsEnabledChange: (Boolean) -> Unit = {},
    onCallLogsEnabledChange: (Boolean) -> Unit = {},
    onMessagesEnabledChange: (Boolean) -> Unit = {},
    onIncludeMmsChange: (Boolean) -> Unit = {},
    onCalendarEnabledChange: (Boolean) -> Unit = {},
    onHealthConnectEnabledChange: (Boolean) -> Unit = {},
    onAndroidSettingsEnabledChange: (Boolean) -> Unit = {},
    onWifiNetworksEnabledChange: (Boolean) -> Unit = {},
    onWallpaperEnabledChange: (Boolean) -> Unit = {},
    onRequestContactsPermission: () -> Unit = {},
    onRequestCallLogsPermission: () -> Unit = {},
    onRequestCalendarPermission: () -> Unit = {},
    onLoadSnapshotContactAccounts: () -> Unit = {},
    onRetrySnapshotContactAccounts: () -> Unit = {},
    onToggleAllContactAccounts: () -> Unit = {},
    onToggleContactAccount: (String) -> Unit = {},
    onLoadSnapshotCalendars: () -> Unit = {},
    onRetrySnapshotCalendars: () -> Unit = {},
    onToggleAllCalendars: () -> Unit = {},
    onToggleCalendar: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    var showContactsOptionsSheet by rememberSaveable { mutableStateOf(false) }
    var showMessagesOptionsSheet by rememberSaveable { mutableStateOf(false) }
    var showCalendarOptionsSheet by rememberSaveable { mutableStateOf(false) }

    val latestLoadSnapshotContactAccounts by rememberUpdatedState(onLoadSnapshotContactAccounts)
    val latestLoadSnapshotCalendars by rememberUpdatedState(onLoadSnapshotCalendars)

    val contactsAvailable = contactsMetadata != null
    val contactsChecked = contactsAvailable && restoreContactsEnabled
    val contactsSubtitle = when {
        contactsMetadata == null -> stringResource(R.string.device_data_contacts_not_in_snapshot)
        restoreContactsEnabled && !hasContactsPermission -> stringResource(R.string.device_data_contacts_permission_required)
        else -> formatRestoreContactsSubtitle(
            context = context,
            metadata = contactsMetadata,
            selectAllContactAccounts = selectAllContactAccounts,
            selectedContactAccountKeys = selectedContactAccountKeys,
            availableContactAccounts = availableContactAccounts
        )
    }

    val callLogsAvailable = callLogsMetadata != null
    val callLogsChecked = callLogsAvailable && restoreCallLogsEnabled
    val callLogsSubtitle = when {
        callLogsMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        restoreCallLogsEnabled && !hasCallLogsPermission -> stringResource(R.string.device_data_call_logs_permission_required)
        else -> formatCallLogsSummary(context, callLogsMetadata)
    }

    val messagesAvailable = messagesMetadata != null
    val messagesChecked = messagesAvailable && restoreMessagesEnabled
    val hasMmsInSnapshot = (messagesMetadata?.mmsCount ?: 0) > 0
    val messagesSubtitle = when {
        messagesMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        else -> formatMessagesSummary(context, messagesMetadata, restoreIncludeMms && hasMmsInSnapshot)
    }

    val calendarAvailable = calendarMetadata != null
    val calendarChecked = calendarAvailable && restoreCalendarEnabled
    val calendarSubtitle = when {
        calendarMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        restoreCalendarEnabled && !hasCalendarPermission -> stringResource(R.string.device_data_calendar_permission_required)
        else -> formatRestoreCalendarSubtitle(
            context = context,
            metadata = calendarMetadata,
            selectAllCalendars = selectAllCalendars,
            selectedCalendarKeys = selectedCalendarKeys,
            availableCalendars = availableCalendars
        )
    }

    val hasPrivilegedAccess = hasRoot || hasShizuku
    val isHealthConnectSupportedSdk = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedSdk()
    val isHealthConnectSupportedEnv = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedEnvironment()
    val healthConnectAvailable = healthConnectMetadata != null && hasPrivilegedAccess && isHealthConnectSupportedEnv
    val healthConnectChecked = healthConnectMetadata != null && restoreHealthConnectEnabled
    val healthConnectSubtitle = when {
        healthConnectMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        !isHealthConnectSupportedSdk -> stringResource(R.string.device_data_health_connect_android_16_required)
        !isHealthConnectSupportedEnv -> stringResource(R.string.device_data_health_connect_primary_user_required)
        !hasPrivilegedAccess -> stringResource(R.string.device_data_privileged_access_required)
        else -> formatHealthConnectSummary(context, healthConnectMetadata)
    }
    val isAndroidSettingsSupportedSdk = io.github.hddq.restoid.data.AndroidSettingsBackupRepository.isSupportedSdk()
    val androidSettingsAvailable = androidSettingsMetadata != null && hasPrivilegedAccess && isAndroidSettingsSupportedSdk
    val androidSettingsChecked = androidSettingsMetadata != null && restoreAndroidSettingsEnabled
    val androidSettingsSubtitle = when {
        androidSettingsMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        !isAndroidSettingsSupportedSdk -> stringResource(R.string.device_data_android_settings_android_11_required)
        !hasPrivilegedAccess -> stringResource(R.string.device_data_privileged_access_required)
        else -> formatAndroidSettingsSummary(context, androidSettingsMetadata)
    }

    val wifiNetworksAvailable = wifiNetworksMetadata != null && hasPrivilegedAccess
    val wifiNetworksChecked = wifiNetworksMetadata != null && restoreWifiNetworksEnabled
    val wifiNetworksSubtitle = when {
        wifiNetworksMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        !hasPrivilegedAccess -> stringResource(R.string.device_data_privileged_access_required)
        else -> formatWifiNetworksSummary(context, wifiNetworksMetadata)
    }

    val wallpaperAvailable = wallpaperMetadata != null
    val wallpaperChecked = wallpaperAvailable && restoreWallpaperEnabled
    val wallpaperSubtitle = when {
        wallpaperMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        else -> formatWallpaperSummary(context, wallpaperMetadata)
    }

    LaunchedEffect(showContactsOptionsSheet, contactsAvailable) {
        if (showContactsOptionsSheet && contactsAvailable) {
            latestLoadSnapshotContactAccounts()
        }
    }

    LaunchedEffect(showCalendarOptionsSheet, calendarAvailable) {
        if (showCalendarOptionsSheet && calendarAvailable) {
            latestLoadSnapshotCalendars()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 88.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "restore_device_data_items") {
            ExpressiveCardGroup {
                TaskRow(
                    title = stringResource(R.string.device_data_contacts),
                    subtitle = contactsSubtitle,
                    icon = Icons.Outlined.Contacts,
                    checked = contactsChecked,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasContactsPermission) {
                            onRequestContactsPermission()
                        } else {
                            onContactsEnabledChange(enabled)
                        }
                    },
                    // Opening the snapshot account picker does not require device contacts permissions.
                    onNavigate = if (contactsAvailable) {
                        { showContactsOptionsSheet = true }
                    } else {
                        null
                    },
                    enabled = contactsAvailable,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_call_logs),
                    subtitle = callLogsSubtitle,
                    icon = Icons.Outlined.Call,
                    checked = callLogsChecked,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasCallLogsPermission) {
                            onRequestCallLogsPermission()
                        } else {
                            onCallLogsEnabledChange(enabled)
                        }
                    },
                    enabled = callLogsAvailable,
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_messages),
                    subtitle = messagesSubtitle,
                    icon = Icons.Outlined.Sms,
                    checked = messagesChecked,
                    onCheckedChange = onMessagesEnabledChange,
                    onNavigate = if (messagesAvailable && hasMmsInSnapshot) {
                        { showMessagesOptionsSheet = true }
                    } else {
                        null
                    },
                    enabled = messagesAvailable,
                    shapes = ListItemDefaults.segmentedShapes(index = 2, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_calendar),
                    subtitle = calendarSubtitle,
                    icon = Icons.Outlined.CalendarMonth,
                    checked = calendarChecked,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasCalendarPermission) {
                            onRequestCalendarPermission()
                        } else {
                            onCalendarEnabledChange(enabled)
                        }
                    },
                    // Opening the snapshot calendar picker does not require device calendar permissions.
                    onNavigate = if (calendarAvailable) {
                        { showCalendarOptionsSheet = true }
                    } else {
                        null
                    },
                    enabled = calendarAvailable,
                    shapes = ListItemDefaults.segmentedShapes(index = 3, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_health_connect),
                    subtitle = healthConnectSubtitle,
                    icon = Icons.Outlined.MonitorHeart,
                    checked = healthConnectChecked,
                    onCheckedChange = { enabled ->
                        if (!enabled || healthConnectAvailable) {
                            onHealthConnectEnabledChange(enabled)
                        }
                    },
                    enabled = healthConnectAvailable || healthConnectChecked,
                    shapes = ListItemDefaults.segmentedShapes(index = 4, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_android_settings),
                    subtitle = androidSettingsSubtitle,
                    icon = Icons.Outlined.Tune,
                    checked = androidSettingsChecked,
                    onCheckedChange = { enabled ->
                        if (!enabled || androidSettingsAvailable) {
                            onAndroidSettingsEnabledChange(enabled)
                        }
                    },
                    enabled = androidSettingsAvailable || androidSettingsChecked,
                    shapes = ListItemDefaults.segmentedShapes(index = 5, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_wifi_networks),
                    subtitle = wifiNetworksSubtitle,
                    icon = Icons.Outlined.Wifi,
                    checked = wifiNetworksChecked,
                    onCheckedChange = { enabled ->
                        if (!enabled || wifiNetworksAvailable) {
                            onWifiNetworksEnabledChange(enabled)
                        }
                    },
                    enabled = wifiNetworksAvailable || wifiNetworksChecked,
                    shapes = ListItemDefaults.segmentedShapes(index = 6, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_wallpaper),
                    subtitle = wallpaperSubtitle,
                    icon = Icons.Outlined.Wallpaper,
                    checked = wallpaperChecked,
                    onCheckedChange = onWallpaperEnabledChange,
                    enabled = wallpaperAvailable,
                    shapes = ListItemDefaults.segmentedShapes(index = 7, count = 8)
                )
            }
        }
    }

    if (showContactsOptionsSheet && contactsAvailable) {
        ContactsOptionsBottomSheet(
            selectAllContactAccounts = selectAllContactAccounts,
            selectedContactAccountKeys = selectedContactAccountKeys,
            availableContactAccounts = availableContactAccounts,
            isLoadingContactAccounts = isLoadingContactAccounts,
            hasReadContactsPermission = true,
            onRequestPermission = {},
            onToggleAllContactAccounts = onToggleAllContactAccounts,
            onToggleContactAccount = onToggleContactAccount,
            onDismissRequest = { showContactsOptionsSheet = false },
            errorMessage = contactAccountsError,
            onRetry = onRetrySnapshotContactAccounts,
            emptyMessage = stringResource(R.string.device_data_contacts_accounts_snapshot_empty)
        )
    }

    if (showMessagesOptionsSheet && messagesAvailable && hasMmsInSnapshot) {
        MessagesOptionsBottomSheet(
            includeMms = restoreIncludeMms,
            onIncludeMmsChange = onIncludeMmsChange,
            onDismissRequest = { showMessagesOptionsSheet = false },
            subtitle = stringResource(R.string.device_data_messages_restore_include_mms_description)
        )
    }

    if (showCalendarOptionsSheet && calendarAvailable) {
        CalendarOptionsBottomSheet(
            selectAllCalendars = selectAllCalendars,
            selectedCalendarKeys = selectedCalendarKeys,
            availableCalendars = availableCalendars,
            isLoadingCalendars = isLoadingCalendars,
            hasReadCalendarPermission = true,
            onRequestPermission = {},
            onToggleAllCalendars = onToggleAllCalendars,
            onToggleCalendar = onToggleCalendar,
            onDismissRequest = { showCalendarOptionsSheet = false },
            errorMessage = calendarsError,
            onRetry = onRetrySnapshotCalendars,
            emptyMessage = stringResource(R.string.device_data_calendar_snapshot_empty)
        )
    }
}

private fun formatRestoreContactsSubtitle(
    context: Context,
    metadata: ContactsBackupMetadata,
    selectAllContactAccounts: Boolean,
    selectedContactAccountKeys: Set<String>,
    availableContactAccounts: List<ContactAccountInfo>
): String {
    if (selectAllContactAccounts) {
        return formatContactsSummary(context, metadata)
    }
    val selectedCount = if (availableContactAccounts.isNotEmpty()) {
        availableContactAccounts.count { it.selectionKey in selectedContactAccountKeys }
    } else {
        selectedContactAccountKeys.size
    }
    return if (selectedCount == 0) {
        context.getString(R.string.device_data_contacts_none_selected)
    } else {
        context.resources.getQuantityString(
            R.plurals.device_data_contacts_accounts_selected_count,
            selectedCount,
            selectedCount
        )
    }
}

private fun formatRestoreCalendarSubtitle(
    context: Context,
    metadata: CalendarBackupMetadata,
    selectAllCalendars: Boolean,
    selectedCalendarKeys: Set<String>,
    availableCalendars: List<CalendarInfo>
): String {
    if (selectAllCalendars) {
        return formatCalendarSummary(context, metadata)
    }
    val selectedCount = if (availableCalendars.isNotEmpty()) {
        availableCalendars.count { it.selectionKey in selectedCalendarKeys }
    } else {
        selectedCalendarKeys.size
    }
    return if (selectedCount == 0) {
        context.getString(R.string.device_data_calendar_none_selected)
    } else {
        context.resources.getQuantityString(
            R.plurals.device_data_calendars_selected_count,
            selectedCount,
            selectedCount
        )
    }
}

private fun formatContactsSummary(context: Context, metadata: ContactsBackupMetadata): String {
    val countText = context.resources.getQuantityString(
        R.plurals.device_data_contacts_count,
        metadata.count,
        metadata.count
    )
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_contacts_count_size, countText, sizeText)
}

private fun formatCallLogsSummary(context: Context, metadata: CallLogsBackupMetadata): String {
    val countText = context.resources.getQuantityString(
        R.plurals.device_data_call_logs_count,
        metadata.count,
        metadata.count
    )
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_call_logs_count_size, countText, sizeText)
}

private fun formatMessagesSummary(
    context: Context,
    metadata: MessagesBackupMetadata,
    includeMms: Boolean = metadata.mmsCount > 0
): String {
    val smsText = context.resources.getQuantityString(
        R.plurals.device_data_sms_count,
        metadata.smsCount,
        metadata.smsCount
    )
    val countText = if (includeMms && metadata.mmsCount > 0) {
        val mmsText = context.resources.getQuantityString(
            R.plurals.device_data_mms_count,
            metadata.mmsCount,
            metadata.mmsCount
        )
        context.getString(R.string.device_data_messages_sms_mms_count, smsText, mmsText)
    } else {
        smsText
    }
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_sms_count_size, countText, sizeText)
}

private fun formatHealthConnectSummary(context: Context, metadata: HealthConnectBackupMetadata): String {
    val countText = context.resources.getQuantityString(
        R.plurals.device_data_health_connect_records_count,
        metadata.count,
        metadata.count
    )
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_health_connect_count_size, countText, sizeText)
}

private fun formatAndroidSettingsSummary(
    context: Context,
    metadata: io.github.hddq.restoid.model.AndroidSettingsBackupMetadata
): String {
    val countText = context.resources.getQuantityString(
        R.plurals.device_data_android_settings_count,
        metadata.count,
        metadata.count
    )
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_android_settings_count_size, countText, sizeText)
}

private fun formatWifiNetworksSummary(
    context: Context,
    metadata: io.github.hddq.restoid.model.WifiNetworksBackupMetadata
): String {
    val countText = context.resources.getQuantityString(
        R.plurals.device_data_wifi_networks_count,
        metadata.count,
        metadata.count
    )
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_wifi_networks_count_size, countText, sizeText)
}

private fun formatWallpaperSummary(
    context: Context,
    metadata: io.github.hddq.restoid.model.WallpaperBackupMetadata
): String {
    val targetText = when {
        metadata.hasHome && (metadata.hasLock || metadata.lockSharesHome) -> context.getString(R.string.device_data_wallpaper_home_and_lock)
        metadata.hasLock -> context.getString(R.string.device_data_wallpaper_lock)
        else -> context.getString(R.string.device_data_wallpaper_home)
    }
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_wallpaper_summary_size, targetText, sizeText)
}

private fun formatCalendarSummary(context: Context, metadata: CalendarBackupMetadata): String {
    val eventsText = context.resources.getQuantityString(
        R.plurals.device_data_calendar_events_count,
        metadata.count,
        metadata.count
    )
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    val calCount = metadata.calendarCount ?: return context.getString(
        R.string.device_data_calendar_count_size,
        eventsText,
        sizeText
    )
    val calendarsText = context.resources.getQuantityString(
        R.plurals.device_data_calendar_calendars_count,
        calCount,
        calCount
    )
    return context.getString(
        R.string.device_data_calendar_calendars_events_size,
        calendarsText,
        eventsText,
        sizeText
    )
}
