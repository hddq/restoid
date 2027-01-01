package io.github.hddq.restoid.ui.screens

import android.Manifest
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.RestoidApplication
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.restore.RestoreTypes
import io.github.hddq.restoid.ui.restore.RestoreUiEvent
import io.github.hddq.restoid.ui.restore.RestoreUiState
import io.github.hddq.restoid.ui.restore.RestoreViewModel
import io.github.hddq.restoid.ui.shared.SoftkeystoreIdentityTaskRow
import io.github.hddq.restoid.ui.shared.MissingPermissionsDialog
import io.github.hddq.restoid.ui.shared.TaskRow
import io.github.hddq.restoid.ui.shared.buildDeviceDataSubtitle
import io.github.hddq.restoid.ui.shared.rememberPermissionsMap

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreScreen(
    viewModel: RestoreViewModel,
    onNavigateToOperationProgress: () -> Unit,
    onNavigateToAppsConfig: () -> Unit,
    onNavigateToSystemAppsConfig: () -> Unit,
    onNavigateToCustomDirectoriesConfig: () -> Unit,
    onNavigateToDeviceDataConfig: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val application = LocalContext.current.applicationContext as RestoidApplication
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val shizukuAccessState by viewModel.shizukuAccessState.collectAsStateWithLifecycle()
    val hasShizuku = shizukuAccessState == io.github.hddq.restoid.data.ShizukuAccessState.Granted

    val context = LocalContext.current
    var pendingStartRestore by rememberSaveable { mutableStateOf(false) }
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
            viewModel.continueRestoreAfterSmsRole()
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

    LaunchedEffect(uiState.navigateToOperationProgress) {
        if (uiState.navigateToOperationProgress) {
            viewModel.consumeNavigateToOperationProgress()
            onNavigateToOperationProgress()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.uiEvents.collect { event ->
            when (event) {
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

    RestoreContent(
        uiState = uiState,
        hasRoot = hasRoot,
        hasShizuku = hasShizuku,
        hasContactsPermissions = hasContactsPermissions,
        hasCallLogsPermissions = hasCallLogsPermissions,
        hasCalendarPermissions = hasCalendarPermissions,
        onRestoreAppsEnabledChange = viewModel::setRestoreAppsEnabled,
        onRestoreSystemAppsEnabledChange = viewModel::setRestoreSystemAppsEnabled,
        onRestoreCustomDirectoriesEnabledChange = viewModel::setRestoreCustomDirectoriesEnabled,
        onRestoreSoftkeystoreIdentityEnabledChange = viewModel::setRestoreSoftkeystoreIdentityEnabled,
        onRestoreDeviceDataEnabledChange = { enabled ->
            viewModel.setRestoreDeviceDataEnabled(enabled)
            if (enabled) {
                val missing = buildList {
                    if (uiState.contactsMetadata != null && uiState.restoreContactsEnabled && !hasContactsPermissions) {
                        add(Manifest.permission.READ_CONTACTS)
                        add(Manifest.permission.WRITE_CONTACTS)
                    }
                    if (uiState.callLogsMetadata != null && uiState.restoreCallLogsEnabled && !hasCallLogsPermissions) {
                        add(Manifest.permission.READ_CALL_LOG)
                        add(Manifest.permission.WRITE_CALL_LOG)
                    }
                    if (uiState.calendarMetadata != null && uiState.restoreCalendarEnabled && !hasCalendarPermissions) {
                        add(Manifest.permission.READ_CALENDAR)
                        add(Manifest.permission.WRITE_CALENDAR)
                    }
                }
                if (missing.isNotEmpty()) {
                    requestDeviceDataPermissions(missing.toTypedArray())
                }
            }
        },
        onNavigateToAppsConfig = onNavigateToAppsConfig,
        onNavigateToSystemAppsConfig = onNavigateToSystemAppsConfig,
        onNavigateToCustomDirectoriesConfig = onNavigateToCustomDirectoriesConfig,
        onNavigateToDeviceDataConfig = onNavigateToDeviceDataConfig,
        modifier = modifier,
        contentPadding = contentPadding
    )

    if (uiState.showSystemAppsRestoreConfirmDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissSystemAppsRestoreConfirmDialog,
            title = { Text(text = stringResource(R.string.dialog_restore_system_apps_title)) },
            text = { Text(text = stringResource(R.string.dialog_restore_system_apps_message)) },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmSystemAppsRestore,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(text = stringResource(R.string.action_restore_anyway))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissSystemAppsRestoreConfirmDialog,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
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
internal fun RestoreContent(
    uiState: RestoreUiState,
    hasRoot: Boolean,
    hasShizuku: Boolean,
    hasContactsPermissions: Boolean,
    hasCallLogsPermissions: Boolean,
    hasCalendarPermissions: Boolean,
    onRestoreAppsEnabledChange: (Boolean) -> Unit,
    onRestoreSystemAppsEnabledChange: (Boolean) -> Unit = {},
    onRestoreCustomDirectoriesEnabledChange: (Boolean) -> Unit,
    onRestoreSoftkeystoreIdentityEnabledChange: (Boolean) -> Unit,
    onRestoreDeviceDataEnabledChange: (Boolean) -> Unit,
    onNavigateToAppsConfig: () -> Unit,
    onNavigateToSystemAppsConfig: () -> Unit = {},
    onNavigateToCustomDirectoriesConfig: () -> Unit,
    onNavigateToDeviceDataConfig: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    if (uiState.isLoading) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(contentPadding),
            contentAlignment = Alignment.Center
        ) {
            LoadingIndicator()
        }
        return
    }

    val context = LocalContext.current
    val hasAppsInSnapshot = uiState.hasAppsInSnapshot
    val appsAvailable = hasAppsInSnapshot
    val selectableBackupDetails = uiState.backupDetails.filter { uiState.allowDowngrade || !it.isDowngrade }
    val hasCustomDirectoriesInSnapshot = uiState.hasCustomDirectoriesInSnapshot
    val customDirsList = uiState.customDirectories.map { io.github.hddq.restoid.model.CustomDirectory(it.key, it.value) }
    val hasDeviceDataInSnapshot = uiState.hasDeviceDataInSnapshot
    val contactsActive = uiState.contactsMetadata != null && uiState.restoreContactsEnabled
    val callLogsActive = uiState.callLogsMetadata != null && uiState.restoreCallLogsEnabled
    val messagesActive = uiState.messagesMetadata != null && uiState.restoreMessagesEnabled
    val calendarActive = uiState.calendarMetadata != null && uiState.restoreCalendarEnabled
    val healthConnectActive = uiState.healthConnectMetadata != null && uiState.restoreHealthConnectEnabled
    val androidSettingsActive = uiState.androidSettingsMetadata != null && uiState.restoreAndroidSettingsEnabled
    val wifiNetworksActive = uiState.wifiNetworksMetadata != null && uiState.restoreWifiNetworksEnabled
    val wallpaperActive = uiState.wallpaperMetadata != null && uiState.restoreWallpaperEnabled
    val deviceDataSubtitle = if (!hasDeviceDataInSnapshot) {
        stringResource(R.string.device_data_not_in_snapshot)
    } else {
        buildDeviceDataSubtitle(
            contactsEnabled = contactsActive,
            callLogsEnabled = callLogsActive,
            messagesEnabled = messagesActive,
            calendarEnabled = calendarActive,
            healthConnectEnabled = healthConnectActive,
            androidSettingsEnabled = androidSettingsActive,
            wifiNetworksEnabled = wifiNetworksActive,
            wallpaperEnabled = wallpaperActive,
            deviceDataBackupEnabled = uiState.restoreDeviceDataEnabled,
            hasReadContactsPermission = hasContactsPermissions,
            hasReadCallLogPermission = hasCallLogsPermissions,
            hasReadSmsPermission = true,
            hasReadCalendarPermission = hasCalendarPermissions,
            hasRoot = hasRoot,
            hasShizuku = hasShizuku,
            context = context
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
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.operation_restore))
                ExpressiveCardGroup {
                    TaskRow(
                        title = stringResource(R.string.run_tasks_applications),
                        subtitle = when {
                            !hasAppsInSnapshot -> stringResource(R.string.device_data_not_in_snapshot)
                            else -> buildRestoreAppsRowSubtitle(selectableBackupDetails, uiState.appRestoreTypes, uiState.restoreTypes, context)
                        },
                        icon = Icons.Outlined.Apps,
                        checked = if (hasAppsInSnapshot) uiState.restoreAppsEnabled else false,
                        onCheckedChange = { enabled ->
                            if (!enabled || appsAvailable) {
                                onRestoreAppsEnabledChange(enabled)
                            }
                        },
                        onNavigate = if (appsAvailable) onNavigateToAppsConfig else null,
                        enabled = appsAvailable || (hasAppsInSnapshot && uiState.restoreAppsEnabled),
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 5)
                    )
                    val hasSystemAppsInSnapshot = uiState.hasSystemAppsInSnapshot
                    val selectableSystemDetails = uiState.systemAppBackupDetails.filter { it.isInstalled }
                    TaskRow(
                        title = stringResource(R.string.run_tasks_system_apps),
                        subtitle = when {
                            !hasSystemAppsInSnapshot -> stringResource(R.string.device_data_not_in_snapshot)
                            selectableSystemDetails.isEmpty() -> stringResource(R.string.restore_system_apps_none_installed)
                            else -> buildRestoreAppsRowSubtitle(
                                selectableSystemDetails,
                                uiState.systemAppRestoreTypes,
                                uiState.systemAppsRestoreTypes,
                                context
                            )
                        },
                        icon = Icons.Outlined.Android,
                        checked = if (hasSystemAppsInSnapshot) uiState.restoreSystemAppsEnabled else false,
                        onCheckedChange = { enabled ->
                            if (!enabled || selectableSystemDetails.isNotEmpty()) {
                                onRestoreSystemAppsEnabledChange(enabled)
                            }
                        },
                        onNavigate = if (hasSystemAppsInSnapshot) onNavigateToSystemAppsConfig else null,
                        enabled = hasSystemAppsInSnapshot,
                        switchEnabled = selectableSystemDetails.isNotEmpty() || (hasSystemAppsInSnapshot && uiState.restoreSystemAppsEnabled),
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 5)
                    )
                    SoftkeystoreIdentityTaskRow(
                        checked = uiState.restoreSoftkeystoreIdentityEnabled,
                        onCheckedChange = onRestoreSoftkeystoreIdentityEnabledChange,
                        shapes = ListItemDefaults.segmentedShapes(index = 2, count = 5),
                        inSnapshot = uiState.hasSoftkeystoreIdentityInSnapshot
                    )
                    TaskRow(
                        title = stringResource(R.string.run_tasks_custom_directories),
                        subtitle = if (hasCustomDirectoriesInSnapshot) {
                            buildRestoreCustomDirectoriesSubtitle(
                                directories = customDirsList,
                                destinations = uiState.customDirectoryDestinations,
                                context = context
                            )
                        } else {
                            stringResource(R.string.device_data_not_in_snapshot)
                        },
                        icon = Icons.Outlined.Folder,
                        checked = if (hasCustomDirectoriesInSnapshot) uiState.restoreCustomDirectoriesEnabled else false,
                        onCheckedChange = { enabled ->
                            if (!enabled || hasCustomDirectoriesInSnapshot) {
                                onRestoreCustomDirectoriesEnabledChange(enabled)
                            }
                        },
                        onNavigate = if (hasCustomDirectoriesInSnapshot) onNavigateToCustomDirectoriesConfig else null,
                        enabled = hasCustomDirectoriesInSnapshot,
                        shapes = ListItemDefaults.segmentedShapes(index = 3, count = 5)
                    )
                    TaskRow(
                        title = stringResource(R.string.run_tasks_device_data),
                        subtitle = deviceDataSubtitle,
                        icon = Icons.Outlined.Smartphone,
                        checked = if (hasDeviceDataInSnapshot) uiState.restoreDeviceDataEnabled else false,
                        onCheckedChange = { enabled ->
                            if (!enabled || hasDeviceDataInSnapshot) {
                                onRestoreDeviceDataEnabledChange(enabled)
                            }
                        },
                        onNavigate = if (hasDeviceDataInSnapshot) onNavigateToDeviceDataConfig else null,
                        enabled = hasDeviceDataInSnapshot,
                        shapes = ListItemDefaults.segmentedShapes(index = 4, count = 5)
                    )
                }
            }
        }
    }
}

private fun buildRestoreAppsRowSubtitle(
    details: List<BackupDetail>,
    appRestoreTypes: Map<String, RestoreTypes>,
    defaultRestoreTypes: RestoreTypes,
    context: android.content.Context
): String {
    val selectedCount = details.count { it.appInfo.isSelected }
    if (selectedCount == 0) {
        return context.getString(R.string.restore_apps_none_selected)
    }
    val typesSummary = buildSelectedRestoreTypesSummary(details, appRestoreTypes, defaultRestoreTypes, context)
    return context.resources.getQuantityString(
        R.plurals.restore_apps_selected_summary,
        selectedCount,
        selectedCount,
        typesSummary
    )
}

private fun buildRestoreCustomDirectoriesSubtitle(
    directories: List<io.github.hddq.restoid.model.CustomDirectory>,
    destinations: Map<String, String>,
    context: android.content.Context
): String {
    val selected = directories.filter { it.isSelected }
    if (selected.isEmpty()) {
        return context.getString(R.string.run_tasks_custom_directories_subtitle_none)
    }
    val customTargets = selected.mapNotNull { dir ->
        destinations[dir.uri]?.takeIf { it.isNotBlank() }
    }
    return when {
        customTargets.isEmpty() -> context.resources.getQuantityString(
            R.plurals.restore_custom_paths_original,
            selected.size,
            selected.size
        )
        selected.size == 1 -> {
            val dest = customTargets.first()
            val folderName = java.io.File(dest).name.ifBlank { dest }
            context.getString(R.string.restore_custom_path_to_folder, folderName)
        }
        else -> context.resources.getQuantityString(
            R.plurals.restore_custom_paths_with_custom,
            selected.size,
            selected.size,
            customTargets.size
        )
    }
}
