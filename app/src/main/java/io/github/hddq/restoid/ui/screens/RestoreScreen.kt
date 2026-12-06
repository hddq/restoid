package io.github.hddq.restoid.ui.screens

import android.Manifest
import android.content.Context
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import io.github.hddq.restoid.R
import io.github.hddq.restoid.RestoidApplication
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.model.CalendarBackupMetadata
import io.github.hddq.restoid.model.CalendarInfo
import io.github.hddq.restoid.model.CallLogsBackupMetadata
import io.github.hddq.restoid.model.HealthConnectBackupMetadata
import io.github.hddq.restoid.model.MessagesBackupMetadata
import io.github.hddq.restoid.model.ContactAccountInfo
import io.github.hddq.restoid.model.ContactsBackupMetadata
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.restore.RestoreTypes
import io.github.hddq.restoid.ui.restore.RestoreUiEvent
import io.github.hddq.restoid.ui.restore.RestoreViewModel
import io.github.hddq.restoid.ui.shared.AndroidSettingsOptionsBottomSheet
import io.github.hddq.restoid.ui.shared.CalendarOptionsBottomSheet
import io.github.hddq.restoid.ui.shared.ContactsOptionsBottomSheet
import io.github.hddq.restoid.ui.shared.MessagesOptionsBottomSheet
import io.github.hddq.restoid.ui.shared.MissingPermissionsDialog
import io.github.hddq.restoid.ui.shared.TaskRow
import io.github.hddq.restoid.ui.shared.rememberPermissionsMap
import io.github.hddq.restoid.ui.shared.rememberPermissionsState

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreScreen(
    viewModel: RestoreViewModel,
    onNavigateToOperationProgress: () -> Unit,
    onNavigateToAppsConfig: () -> Unit,
    onNavigateToCustomDirectoriesConfig: () -> Unit,
    onNavigateToDeviceDataConfig: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val application = LocalContext.current.applicationContext as RestoidApplication
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val shizukuAccessState by viewModel.shizukuAccessState.collectAsStateWithLifecycle()
    val hasShizuku = shizukuAccessState == io.github.hddq.restoid.data.ShizukuAccessState.Granted

    val context = LocalContext.current
    var pendingStartRestore by remember { mutableStateOf(false) }
    val (deviceDataPermissions, requestDeviceDataPermissions) = rememberPermissionsMap(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG,
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
        onResult = {
            if (pendingStartRestore) {
                pendingStartRestore = false
                viewModel.startRestore(afterPermissionPrompt = true)
            }
        }
    )
    val hasContactsPermissions =
        deviceDataPermissions[Manifest.permission.READ_CONTACTS] == true &&
            deviceDataPermissions[Manifest.permission.WRITE_CONTACTS] == true
    val hasCallLogsPermissions =
        deviceDataPermissions[Manifest.permission.READ_CALL_LOG] == true &&
            deviceDataPermissions[Manifest.permission.WRITE_CALL_LOG] == true
    val hasCalendarPermissions =
        deviceDataPermissions[Manifest.permission.READ_CALENDAR] == true &&
            deviceDataPermissions[Manifest.permission.WRITE_CALENDAR] == true

    val smsRoleManager = remember(context) { io.github.hddq.restoid.data.SmsRoleManager(context) }
    val defaultSmsRequiredError = stringResource(R.string.error_sms_default_app_required)
    var showDefaultSmsRoleDialog by rememberSaveable { mutableStateOf(false) }
    val defaultSmsRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (smsRoleManager.isDefaultSmsApp()) {
            viewModel.startRestore()
        } else {
            Toast.makeText(context, defaultSmsRequiredError, Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(uiState.operationBlocked) {
        if (uiState.operationBlocked) {
            Toast.makeText(application, application.getString(R.string.error_operation_already_running), Toast.LENGTH_SHORT).show()
            viewModel.consumeOperationBlocked()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.uiEvents.collect { event ->
            when (event) {
                RestoreUiEvent.NavigateToOperationProgress -> onNavigateToOperationProgress()
                is RestoreUiEvent.RequestDeviceDataPermissions -> {
                    pendingStartRestore = true
                    requestDeviceDataPermissions(event.permissions.toTypedArray())
                }
                RestoreUiEvent.RequestDefaultSmsRole -> {
                    showDefaultSmsRoleDialog = true
                }
                is RestoreUiEvent.ShowError -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    if (showDefaultSmsRoleDialog) {
        AlertDialog(
            onDismissRequest = { showDefaultSmsRoleDialog = false },
            title = { Text(text = stringResource(R.string.dialog_default_sms_restore_title)) },
            text = { Text(text = stringResource(R.string.dialog_default_sms_restore_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDefaultSmsRoleDialog = false
                        smsRoleManager.savePreviousDefaultSmsPackageIfNeeded()
                        val roleIntent = smsRoleManager.createRequestRoleIntent()
                        if (roleIntent != null) {
                            defaultSmsRoleLauncher.launch(roleIntent)
                        } else {
                            Toast.makeText(context, defaultSmsRequiredError, Toast.LENGTH_LONG).show()
                        }
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(text = stringResource(R.string.action_continue))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDefaultSmsRoleDialog = false },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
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
        item {
            val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
            val selectableBackupDetails = uiState.backupDetails.filter { uiState.allowDowngrade || !it.isDowngrade }
            val customDirsList = uiState.customDirectories.map { io.github.hddq.restoid.model.CustomDirectory(it.key, it.value) }
            val hasContactsInSnapshot = uiState.contactsMetadata != null
            val hasCallLogsInSnapshot = uiState.callLogsMetadata != null
            val hasMessagesInSnapshot = uiState.messagesMetadata != null
            val hasCalendarInSnapshot = uiState.calendarMetadata != null
            val hasHealthConnectInSnapshot = uiState.healthConnectMetadata != null
            val hasAndroidSettingsInSnapshot = uiState.androidSettingsMetadata != null
            val hasWifiNetworksInSnapshot = uiState.wifiNetworksMetadata != null
            val hasDeviceDataInSnapshot = hasContactsInSnapshot ||
                hasCallLogsInSnapshot ||
                hasMessagesInSnapshot ||
                hasCalendarInSnapshot ||
                hasHealthConnectInSnapshot ||
                hasAndroidSettingsInSnapshot ||
                hasWifiNetworksInSnapshot
            val hasPrivilegedAccess = hasRoot || hasShizuku
            val isHealthConnectSupportedSdk = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedSdk()
            val isHealthConnectSupportedEnv = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedEnvironment()
            val contactsActive = hasContactsInSnapshot && uiState.restoreContactsEnabled
            val callLogsActive = hasCallLogsInSnapshot && uiState.restoreCallLogsEnabled
            val messagesActive = hasMessagesInSnapshot && uiState.restoreMessagesEnabled
            val calendarActive = hasCalendarInSnapshot && uiState.restoreCalendarEnabled
            val healthConnectActive = hasHealthConnectInSnapshot && uiState.restoreHealthConnectEnabled
            val androidSettingsActive = hasAndroidSettingsInSnapshot && uiState.restoreAndroidSettingsEnabled
            val wifiNetworksActive = hasWifiNetworksInSnapshot && uiState.restoreWifiNetworksEnabled
            val missingContacts = contactsActive && !hasContactsPermissions
            val missingCallLogs = callLogsActive && !hasCallLogsPermissions
            val missingCalendar = calendarActive && !hasCalendarPermissions
            val missingHealthConnectSdk = healthConnectActive && !isHealthConnectSupportedSdk
            val missingHealthConnectPrimaryUser = healthConnectActive && isHealthConnectSupportedSdk && !isHealthConnectSupportedEnv
            val missingPrivileged = (
                androidSettingsActive ||
                    wifiNetworksActive ||
                    (healthConnectActive && isHealthConnectSupportedEnv)
                ) && !hasPrivilegedAccess
            val missingPermissionsCount = listOf(
                missingContacts,
                missingCallLogs,
                missingCalendar,
                missingHealthConnectSdk,
                missingHealthConnectPrimaryUser,
                missingPrivileged
            ).count { it }
            val deviceDataSubtitle = when {
                !hasDeviceDataInSnapshot -> stringResource(R.string.device_data_not_in_snapshot)
                !contactsActive && !callLogsActive && !messagesActive && !calendarActive && !healthConnectActive && !androidSettingsActive && !wifiNetworksActive -> stringResource(R.string.device_data_none_selected)
                uiState.restoreDeviceDataEnabled && missingPermissionsCount > 1 -> stringResource(R.string.device_data_permissions_required)
                uiState.restoreDeviceDataEnabled && missingContacts -> stringResource(R.string.device_data_contacts_permission_required)
                uiState.restoreDeviceDataEnabled && missingCallLogs -> stringResource(R.string.device_data_call_logs_permission_required)
                uiState.restoreDeviceDataEnabled && missingCalendar -> stringResource(R.string.device_data_calendar_permission_required)
                uiState.restoreDeviceDataEnabled && missingHealthConnectSdk -> stringResource(R.string.device_data_health_connect_android_16_required)
                uiState.restoreDeviceDataEnabled && missingHealthConnectPrimaryUser -> stringResource(R.string.device_data_health_connect_primary_user_required)
                uiState.restoreDeviceDataEnabled && missingPrivileged -> stringResource(R.string.device_data_privileged_access_required)
                else -> buildList {
                    if (contactsActive) {
                        val contactsSummary = formatRestoreContactsSubtitle(
                            context = context,
                            metadata = uiState.contactsMetadata!!,
                            selectAllContactAccounts = uiState.contactAccounts.selectAll,
                            selectedContactAccountKeys = uiState.contactAccounts.selectedKeys,
                            availableContactAccounts = uiState.contactAccounts.available
                        )
                        add(
                            if (uiState.contactAccounts.selectAll) {
                                contactsSummary
                            } else {
                                "${context.getString(R.string.device_data_contacts)}: $contactsSummary"
                            }
                        )
                    }
                    if (callLogsActive) add(formatCallLogsSummary(context, uiState.callLogsMetadata!!))
                    if (messagesActive) add(formatMessagesSummary(context, uiState.messagesMetadata!!, uiState.restoreIncludeMms))
                    if (calendarActive) {
                        add(
                            formatRestoreCalendarSubtitle(
                                context = context,
                                metadata = uiState.calendarMetadata!!,
                                selectAllCalendars = uiState.calendars.selectAll,
                                selectedCalendarKeys = uiState.calendars.selectedKeys,
                                availableCalendars = uiState.calendars.available
                            )
                        )
                    }
                    if (healthConnectActive) add(formatHealthConnectSummary(context, uiState.healthConnectMetadata!!))
                    if (androidSettingsActive) add(formatAndroidSettingsSummary(context, uiState.androidSettingsMetadata!!))
                    if (wifiNetworksActive) add(formatWifiNetworksSummary(context, uiState.wifiNetworksMetadata!!))
                }.joinToString(" • ")
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.operation_restore))
                ExpressiveCardGroup {
                    TaskRow(
                        title = stringResource(R.string.run_tasks_applications),
                        subtitle = if (hasRoot) buildSelectedRestoreTypesSummary(selectableBackupDetails, uiState.appRestoreTypes, uiState.restoreTypes, context) else stringResource(R.string.root_access_denied),
                        icon = Icons.Outlined.Apps,
                        checked = uiState.restoreAppsEnabled,
                        onCheckedChange = { enabled ->
                            if (!enabled || hasRoot) {
                                viewModel.setRestoreAppsEnabled(enabled)
                            }
                        },
                        onNavigate = if (hasRoot) onNavigateToAppsConfig else null,
                        enabled = hasRoot || uiState.restoreAppsEnabled,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 3)
                    )
                    TaskRow(
                        title = stringResource(R.string.run_tasks_custom_directories),
                        subtitle = io.github.hddq.restoid.ui.shared.buildCustomDirectoriesSubtitle(customDirsList, context),
                        icon = Icons.Outlined.Folder,
                        checked = uiState.restoreCustomDirectoriesEnabled,
                        onCheckedChange = viewModel::setRestoreCustomDirectoriesEnabled,
                        onNavigate = onNavigateToCustomDirectoriesConfig,
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 3)
                    )
                    TaskRow(
                        title = stringResource(R.string.run_tasks_device_data),
                        subtitle = deviceDataSubtitle,
                        icon = Icons.Outlined.Smartphone,
                        checked = if (hasDeviceDataInSnapshot) uiState.restoreDeviceDataEnabled else false,
                        onCheckedChange = { enabled ->
                            viewModel.setRestoreDeviceDataEnabled(enabled)
                            if (enabled) {
                                val missing = buildList {
                                    if (contactsActive && !hasContactsPermissions) {
                                        add(Manifest.permission.READ_CONTACTS)
                                        add(Manifest.permission.WRITE_CONTACTS)
                                    }
                                    if (callLogsActive && !hasCallLogsPermissions) {
                                        add(Manifest.permission.READ_CALL_LOG)
                                        add(Manifest.permission.WRITE_CALL_LOG)
                                    }
                                    if (calendarActive && !hasCalendarPermissions) {
                                        add(Manifest.permission.READ_CALENDAR)
                                        add(Manifest.permission.WRITE_CALENDAR)
                                    }
                                }
                                if (missing.isNotEmpty()) {
                                    requestDeviceDataPermissions(missing.toTypedArray())
                                }
                            }
                        },
                        onNavigate = if (hasDeviceDataInSnapshot) onNavigateToDeviceDataConfig else null,
                        enabled = hasDeviceDataInSnapshot,
                        shapes = ListItemDefaults.segmentedShapes(index = 2, count = 3)
                    )
                }
            }
        }

        if (uiState.isLoading) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    contentAlignment = Alignment.Center
                ) {
                    LoadingIndicator()
                }
            }
        }
    }

    uiState.pendingPermissionPreflight?.let { preflight ->
        MissingPermissionsDialog(
            blockedItems = preflight.blockedItems,
            canRunWithoutSkipped = preflight.hasRunnableItems,
            onDismiss = viewModel::dismissPermissionPreflight,
            onConfirmSkipAndRun = viewModel::confirmRestoreWithoutSkipped,
            confirmLabel = stringResource(R.string.action_skip_and_restore)
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreAppsConfigScreen(
    viewModel: RestoreViewModel,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()

    if (!hasRoot) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.root_access_denied))
        }
        return
    }

    val selectableBackupDetails = uiState.backupDetails.filter { uiState.allowDowngrade || !it.isDowngrade }
    val isAllSelected = selectableBackupDetails.isNotEmpty() && selectableBackupDetails.all { it.appInfo.isSelected }
    var selectedAppPackageName by remember { mutableStateOf<String?>(null) }
    var showBulkRestoreTypesSheet by remember { mutableStateOf(false) }
    val context = LocalContext.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 88.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        item(key = "options_section") {
            Column(modifier = Modifier.padding(bottom = 14.dp)) {
                ExpressiveSectionHeader(title = stringResource(R.string.restore_options_title))
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    TaskRow(
                        title = stringResource(R.string.allow_downgrade),
                        icon = Icons.Outlined.History,
                        checked = uiState.allowDowngrade,
                        onCheckedChange = viewModel::setAllowDowngrade,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2)
                    )
                    TaskRow(
                        title = stringResource(R.string.restore_install_source),
                        icon = Icons.Outlined.Storefront,
                        checked = uiState.restoreInstallSource,
                        onCheckedChange = viewModel::setRestoreInstallSource,
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2)
                    )
                }
            }
        }

        if (uiState.backupDetails.isEmpty() && !uiState.isLoading) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.no_app_data_found_in_snapshot),
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            val totalAppRows = uiState.backupDetails.size + 1
            item(key = "apps_header") {
                ExpressiveSectionHeader(title = stringResource(R.string.apps_to_restore_title))
            }
            item(key = "apps_select_all") {
                io.github.hddq.restoid.ui.shared.SelectAllListItem(
                    isChecked = isAllSelected,
                    subtitle = buildSelectedRestoreTypesSummary(selectableBackupDetails, uiState.appRestoreTypes, uiState.restoreTypes, context),
                    onClick = { showBulkRestoreTypesSheet = true },
                    onToggle = viewModel::toggleAllRestoreSelection,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalAppRows)
                )
            }
            itemsIndexed(uiState.backupDetails, key = { _, detail -> detail.appInfo.packageName }) { index, detail ->
                RestoreAppListItem(
                    detail = detail,
                    allowDowngrade = uiState.allowDowngrade,
                    restoreTypes = uiState.appRestoreTypes[detail.appInfo.packageName] ?: uiState.restoreTypes,
                    onClick = { selectedAppPackageName = detail.appInfo.packageName },
                    onToggle = { viewModel.toggleRestoreAppSelection(detail.appInfo.packageName) },
                    shapes = ListItemDefaults.segmentedShapes(index = index + 1, count = totalAppRows),
                    modifier = Modifier.animateItem()
                )
            }
        }
    }

    if (showBulkRestoreTypesSheet) {
        RestoreTypesBottomSheet(
            title = stringResource(R.string.toggle_all),
            restoreTypes = selectedBulkRestoreTypes(selectableBackupDetails, uiState.appRestoreTypes, uiState.restoreTypes),
            onRestoreTypesChange = viewModel::setSelectedAppsRestoreTypes,
            onDismissRequest = { showBulkRestoreTypesSheet = false }
        )
    }

    selectedAppPackageName?.let { packageName ->
        val detail = uiState.backupDetails.firstOrNull { it.appInfo.packageName == packageName }
        if (detail != null) {
            RestoreTypesBottomSheet(
                title = detail.appInfo.name,
                restoreTypes = uiState.appRestoreTypes[packageName] ?: uiState.restoreTypes,
                onRestoreTypesChange = { viewModel.setAppRestoreTypes(packageName, it) },
                onDismissRequest = { selectedAppPackageName = null }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreCustomDirectoriesConfigScreen(
    viewModel: RestoreViewModel,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val customDirectoriesList = uiState.customDirectories.toList()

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
        if (customDirectoriesList.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.run_tasks_custom_directories_subtitle_none),
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            item {
                val isAllCustomDirsSelected = customDirectoriesList.all { it.second }
                val selectedCount = customDirectoriesList.count { it.second }
                val totalRows = customDirectoriesList.size + 1

                ExpressiveCardGroup {
                    io.github.hddq.restoid.ui.shared.SelectAllListItem(
                        isChecked = isAllCustomDirsSelected,
                        subtitle = if (selectedCount > 0) "$selectedCount selected" else "None selected",
                        onClick = null,
                        onToggle = viewModel::toggleAllCustomDirectoriesSelection,
                        iconSize = 24.dp,
                        iconPadding = 0.dp,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalRows)
                    )
                    customDirectoriesList.forEachIndexed { index, (path, isSelected) ->
                        RestoreCustomDirListItem(
                            path = path,
                            savedIsDirectory = uiState.customDirectoryMetadata[path]?.isDirectory,
                            isSelected = isSelected,
                            onToggle = { viewModel.toggleCustomDirectory(path) },
                            shapes = ListItemDefaults.segmentedShapes(index = index + 1, count = totalRows)
                        )
                    }
                }
            }
        }
    }
}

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
        selectAllSettingsCategories = uiState.selectAllSettingsCategories,
        selectedSettingsCategoryKeys = uiState.selectedSettingsCategoryKeys,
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
        onToggleAllSettingsCategories = viewModel::toggleAllSettingsCategories,
        onToggleSettingsCategory = viewModel::toggleSettingsCategory,
        onWifiNetworksEnabledChange = viewModel::setRestoreWifiNetworksEnabled,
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
    selectAllSettingsCategories: Boolean = true,
    selectedSettingsCategoryKeys: Set<String> = emptySet(),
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
    onToggleAllSettingsCategories: (Set<String>) -> Unit = {},
    onToggleSettingsCategory: (String, Set<String>) -> Unit = { _, _ -> },
    onWifiNetworksEnabledChange: (Boolean) -> Unit = {},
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
    var showAndroidSettingsOptionsSheet by rememberSaveable { mutableStateOf(false) }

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
    val snapshotSettingsCategories = remember(androidSettingsMetadata) {
        val raw = androidSettingsMetadata?.categories
        if (!raw.isNullOrEmpty()) {
            raw.mapNotNull { io.github.hddq.restoid.data.AndroidSettingsCategory.fromKey(it) }
        } else {
            io.github.hddq.restoid.data.AndroidSettingsCategory.entries
        }
    }
    val snapshotSettingsCategoryKeys = remember(snapshotSettingsCategories) {
        snapshotSettingsCategories.mapTo(linkedSetOf()) { it.key }
    }
    val androidSettingsAvailable = androidSettingsMetadata != null && hasPrivilegedAccess
    val androidSettingsChecked = androidSettingsMetadata != null && restoreAndroidSettingsEnabled
    val androidSettingsSubtitle = when {
        androidSettingsMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        !hasPrivilegedAccess -> stringResource(R.string.device_data_privileged_access_required)
        selectAllSettingsCategories -> formatAndroidSettingsSummary(context, androidSettingsMetadata)
        else -> {
            val selectedCount = snapshotSettingsCategoryKeys.count { it in selectedSettingsCategoryKeys }
            if (selectedCount == 0) {
                stringResource(R.string.device_data_android_settings_none_selected)
            } else {
                pluralStringResource(
                    R.plurals.device_data_android_settings_categories_selected_count,
                    selectedCount,
                    selectedCount
                )
            }
        }
    }

    val wifiNetworksAvailable = wifiNetworksMetadata != null && hasPrivilegedAccess
    val wifiNetworksChecked = wifiNetworksMetadata != null && restoreWifiNetworksEnabled
    val wifiNetworksSubtitle = when {
        wifiNetworksMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        !hasPrivilegedAccess -> stringResource(R.string.device_data_privileged_access_required)
        else -> formatWifiNetworksSummary(context, wifiNetworksMetadata)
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
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 7)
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
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = 7)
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
                    shapes = ListItemDefaults.segmentedShapes(index = 2, count = 7)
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
                    shapes = ListItemDefaults.segmentedShapes(index = 3, count = 7)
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
                    shapes = ListItemDefaults.segmentedShapes(index = 4, count = 7)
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
                    onNavigate = if (androidSettingsAvailable) {
                        { showAndroidSettingsOptionsSheet = true }
                    } else {
                        null
                    },
                    enabled = androidSettingsAvailable || androidSettingsChecked,
                    shapes = ListItemDefaults.segmentedShapes(index = 5, count = 7)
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
                    shapes = ListItemDefaults.segmentedShapes(index = 6, count = 7)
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
            subtitle = pluralStringResource(
                R.plurals.device_data_mms_count,
                messagesMetadata.mmsCount,
                messagesMetadata.mmsCount
            )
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

    if (showAndroidSettingsOptionsSheet && androidSettingsAvailable) {
        AndroidSettingsOptionsBottomSheet(
            categories = snapshotSettingsCategories,
            selectAllCategories = selectAllSettingsCategories,
            selectedCategoryKeys = selectedSettingsCategoryKeys,
            onToggleAllCategories = { onToggleAllSettingsCategories(snapshotSettingsCategoryKeys) },
            onToggleCategory = { key -> onToggleSettingsCategory(key, snapshotSettingsCategoryKeys) },
            onDismissRequest = { showAndroidSettingsOptionsSheet = false },
            categoryCounts = androidSettingsMetadata.categoryCounts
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
    includeMms: Boolean = true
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreTypeToggle(
    label: String,
    description: String,
    icon: ImageVector? = null,
    checked: Boolean,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit
) {
    SegmentedListItem(
        onClick = { onCheckedChange(!checked) },
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = icon?.let {
            {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        supportingContent = {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall
            )
        },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                thumbContent = if (checked) {
                    {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                } else {
                    null
                }
            )
        },
        content = { Text(text = label) }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreAppListItem(
    detail: BackupDetail,
    allowDowngrade: Boolean,
    restoreTypes: RestoreTypes,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier
) {
    val app = detail.appInfo
    val isEnabled = allowDowngrade || !detail.isDowngrade
    val context = LocalContext.current

    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        modifier = modifier,
        enabled = isEnabled,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Image(
                painter = rememberAsyncImagePainter(model = app.icon),
                contentDescription = app.name,
                alpha = if (isEnabled) 1f else 0.38f,
                modifier = Modifier.size(48.dp)
            )
        },
        supportingContent = {
            Column {
                val versionColor = if (detail.isDowngrade) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                val versionText = if (detail.isInstalled) {
                    stringResource(
                        R.string.restore_backup_version_with_installed,
                        detail.versionName ?: stringResource(R.string.not_available),
                        app.versionName
                    )
                } else {
                    stringResource(
                        R.string.restore_backup_version_only,
                        detail.versionName ?: stringResource(R.string.not_available)
                    )
                }

                Text(
                    text = versionText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isEnabled) versionColor else versionColor.copy(alpha = 0.38f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildRestoreTypesSummary(restoreTypes, context),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null
                )
                Spacer(Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .height(24.dp)
                        .width(1.dp)
                        .background(
                            if (isEnabled) {
                                MaterialTheme.colorScheme.outlineVariant
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f)
                            }
                        )
                )
                Spacer(Modifier.width(16.dp))
                Switch(
                    checked = app.isSelected,
                    onCheckedChange = { onToggle() },
                    enabled = isEnabled,
                    thumbContent = if (app.isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        }
                    } else {
                        null
                    }
                )
            }
        },
        content = {
            Text(
                text = app.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreTypesBottomSheet(
    title: String,
    restoreTypes: RestoreTypes,
    onRestoreTypesChange: (RestoreTypes) -> Unit,
    onDismissRequest: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 32.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            ExpressiveCardGroup {
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_apk),
                    description = stringResource(R.string.backup_type_apk_desc),
                    icon = Icons.Outlined.Android,
                    checked = restoreTypes.apk,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 10)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(apk = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_data),
                    description = stringResource(R.string.backup_type_data_desc),
                    icon = Icons.Outlined.Storage,
                    checked = restoreTypes.data,
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = 10)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(data = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_device_protected_data),
                    description = stringResource(R.string.backup_type_device_protected_data_desc),
                    icon = Icons.Outlined.Shield,
                    checked = restoreTypes.deviceProtectedData,
                    shapes = ListItemDefaults.segmentedShapes(index = 2, count = 10)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(deviceProtectedData = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_external_data),
                    description = stringResource(R.string.backup_type_external_data_desc),
                    icon = Icons.Outlined.SdCard,
                    checked = restoreTypes.externalData,
                    shapes = ListItemDefaults.segmentedShapes(index = 3, count = 10)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(externalData = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_obb_data),
                    description = stringResource(R.string.backup_type_obb_data_desc),
                    icon = Icons.Outlined.Inventory2,
                    checked = restoreTypes.obb,
                    shapes = ListItemDefaults.segmentedShapes(index = 4, count = 10)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(obb = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_media_data),
                    description = stringResource(R.string.backup_type_media_data_desc),
                    icon = Icons.Outlined.PermMedia,
                    checked = restoreTypes.media,
                    shapes = ListItemDefaults.segmentedShapes(index = 5, count = 10)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(media = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_permissions),
                    description = stringResource(R.string.backup_type_permissions_desc),
                    icon = Icons.Outlined.Key,
                    checked = restoreTypes.permissions,
                    shapes = ListItemDefaults.segmentedShapes(index = 6, count = 10)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(permissions = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_special_access),
                    description = stringResource(R.string.backup_type_special_access_desc),
                    icon = Icons.Outlined.AdminPanelSettings,
                    checked = restoreTypes.specialAccess,
                    shapes = ListItemDefaults.segmentedShapes(index = 7, count = 10)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(specialAccess = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_accessibility),
                    description = stringResource(R.string.backup_type_accessibility_desc),
                    icon = Icons.Outlined.AccessibilityNew,
                    checked = restoreTypes.accessibility,
                    shapes = ListItemDefaults.segmentedShapes(index = 8, count = 10)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(accessibility = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_ssaid),
                    description = stringResource(R.string.restore_type_ssaid_desc),
                    icon = Icons.Outlined.Fingerprint,
                    checked = restoreTypes.ssaid,
                    shapes = ListItemDefaults.segmentedShapes(index = 9, count = 10)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(ssaid = it))
                }
            }
        }
    }
}

private fun buildRestoreTypesSummary(restoreTypes: RestoreTypes, context: android.content.Context): String {
    val types = buildList {
        if (restoreTypes.apk) add(context.getString(R.string.backup_type_apk))
        if (restoreTypes.data) add(context.getString(R.string.backup_type_data))
        if (restoreTypes.deviceProtectedData) add(context.getString(R.string.backup_type_device_protected_data))
        if (restoreTypes.externalData) add(context.getString(R.string.backup_type_external_data))
        if (restoreTypes.obb) add(context.getString(R.string.backup_type_obb_data))
        if (restoreTypes.media) add(context.getString(R.string.backup_type_media_data))
        if (restoreTypes.permissions) add(context.getString(R.string.backup_type_permissions))
        if (restoreTypes.specialAccess) add(context.getString(R.string.backup_type_special_access))
        if (restoreTypes.accessibility) add(context.getString(R.string.backup_type_accessibility))
        if (restoreTypes.ssaid) add(context.getString(R.string.backup_type_ssaid))
    }.joinToString(", ")

    return types.ifBlank { context.getString(R.string.backup_types_none) }
}

private fun buildSelectedRestoreTypesSummary(
    details: List<BackupDetail>,
    appRestoreTypes: Map<String, RestoreTypes>,
    defaultRestoreTypes: RestoreTypes,
    context: android.content.Context
): String {
    val selectedTypes = details
        .filter { it.appInfo.isSelected }
        .map { appRestoreTypes[it.appInfo.packageName] ?: defaultRestoreTypes }
        .distinct()

    return when (selectedTypes.size) {
        0 -> buildRestoreTypesSummary(defaultRestoreTypes, context)
        1 -> buildRestoreTypesSummary(selectedTypes.first(), context)
        else -> context.getString(R.string.backup_types_mixed)
    }
}

private fun selectedBulkRestoreTypes(
    details: List<BackupDetail>,
    appRestoreTypes: Map<String, RestoreTypes>,
    defaultRestoreTypes: RestoreTypes
): RestoreTypes {
    return details
        .firstOrNull { it.appInfo.isSelected }
        ?.let { appRestoreTypes[it.appInfo.packageName] ?: defaultRestoreTypes }
        ?: defaultRestoreTypes
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreCustomDirListItem(
    path: String,
    savedIsDirectory: Boolean?,
    isSelected: Boolean,
    onToggle: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier
) {
    savedIsDirectory?.let { isDirectory ->
        RestoreCustomDirListItemContent(path, isDirectory, isSelected, onToggle, shapes, modifier)
        return
    }
    val initialIsDir = io.github.hddq.restoid.util.StorageUtils.isDirectoryFast(path)
    val isDirectory by produceState(
        initialValue = initialIsDir ?: true,
        key1 = path
    ) {
        if (initialIsDir == null) {
            value = withContext(Dispatchers.IO) {
                io.github.hddq.restoid.util.StorageUtils.isDirectoryPath(path)
            }
        }
    }
    RestoreCustomDirListItemContent(path, isDirectory, isSelected, onToggle, shapes, modifier)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreCustomDirListItemContent(
    path: String,
    isDirectory: Boolean,
    isSelected: Boolean,
    onToggle: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier
) {
    SegmentedListItem(
        onClick = onToggle,
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                if (isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                contentDescription = null,
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        supportingContent = {
            Text(
                text = path,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            Switch(
                checked = isSelected,
                onCheckedChange = { onToggle() },
                thumbContent = if (isSelected) {
                    {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                } else null
            )
        },
        content = {
            Text(
                text = path.substringAfterLast("/").ifEmpty { path },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    )
}
