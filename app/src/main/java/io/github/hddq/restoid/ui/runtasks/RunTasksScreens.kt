package io.github.hddq.restoid.ui.runtasks

import android.Manifest
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.LocalAppBarActions
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.StoragePermissionRepository
import io.github.hddq.restoid.ui.components.BackupTagPickerSheet
import io.github.hddq.restoid.ui.components.BackupTagsRow
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.ExpressiveTagChip
import io.github.hddq.restoid.ui.components.TasksGuideBottomSheet
import io.github.hddq.restoid.ui.shared.ExclusionConflictWarningCard
import io.github.hddq.restoid.ui.shared.MissingPermissionsDialog
import io.github.hddq.restoid.ui.shared.SoftkeystoreIdentityTaskRow
import io.github.hddq.restoid.ui.shared.TaskRow
import io.github.hddq.restoid.ui.shared.buildBackupSubtitle
import io.github.hddq.restoid.ui.shared.buildSystemAppsBackupSubtitle
import io.github.hddq.restoid.ui.shared.buildCheckSubtitle
import io.github.hddq.restoid.ui.shared.buildCustomDirectoriesSubtitle
import io.github.hddq.restoid.ui.shared.buildDeviceDataSubtitle
import io.github.hddq.restoid.ui.shared.buildForgetSubtitle
import io.github.hddq.restoid.ui.shared.rememberPermissionsMap

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RunTasksScreen(
    viewModel: RunTasksViewModel,
    onNavigateToOperationProgress: () -> Unit,
    onNavigateToBackupConfig: () -> Unit,
    onNavigateToSystemAppsConfig: () -> Unit,
    onNavigateToCustomDirectoriesConfig: () -> Unit,
    onNavigateToDeviceDataConfig: () -> Unit,
    onNavigateToForgetConfig: () -> Unit,
    onNavigateToCheckConfig: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val operationBlocked by viewModel.operationBlocked.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val shizukuAccessState by viewModel.shizukuAccessState.collectAsStateWithLifecycle()
    val hasShizuku = shizukuAccessState == io.github.hddq.restoid.data.ShizukuAccessState.Granted
    val appBarActions = LocalAppBarActions.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showGuideSheet by remember { mutableStateOf(false) }
    var showTagPickerSheet by remember { mutableStateOf(false) }

    val (deviceDataPermissions, requestDeviceDataPermissions) = rememberPermissionsMap(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG,
        Manifest.permission.READ_SMS,
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR
    )
    val hasReadContactsPermission = deviceDataPermissions[Manifest.permission.READ_CONTACTS] == true
    val hasReadCallLogPermission = deviceDataPermissions[Manifest.permission.READ_CALL_LOG] == true
    val hasReadSmsPermission = deviceDataPermissions[Manifest.permission.READ_SMS] == true
    val hasReadCalendarPermission = deviceDataPermissions[Manifest.permission.READ_CALENDAR] == true
    var hasStorageAccess by remember { mutableStateOf(StoragePermissionRepository(context).hasStoragePermission()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasStorageAccess = StoragePermissionRepository(context).hasStoragePermission()
                viewModel.refreshPresets()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        appBarActions.value = {
            RunTasksTopBarActions(
                onSaveAsPreset = viewModel::openSaveAsPresetDialog,
                onShowHelp = { showGuideSheet = true }
            )
        }
        onDispose {
            appBarActions.value = null
        }
    }

    LaunchedEffect(operationBlocked) {
        if (operationBlocked) {
            Toast.makeText(context, context.getString(R.string.error_operation_already_running), Toast.LENGTH_SHORT).show()
            viewModel.consumeOperationBlocked()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.uiEvents.collect { event ->
            when (event) {
                RunTasksUiEvent.NavigateToOperationProgress -> onNavigateToOperationProgress()
            }
        }
    }

    RunTasksContent(
        uiState = uiState,
        hasRoot = hasRoot,
        hasShizuku = hasShizuku,
        hasReadContactsPermission = hasReadContactsPermission,
        hasReadCallLogPermission = hasReadCallLogPermission,
        hasReadSmsPermission = hasReadSmsPermission,
        hasReadCalendarPermission = hasReadCalendarPermission,
        hasStorageAccess = hasStorageAccess,
        onSelectPreset = viewModel::selectPreset,
        onSetBackupEnabled = viewModel::setBackupEnabled,
        onNavigateToBackupConfig = onNavigateToBackupConfig,
        onSetSystemAppsBackupEnabled = viewModel::setSystemAppsBackupEnabled,
        onNavigateToSystemAppsConfig = onNavigateToSystemAppsConfig,
        onSetSoftkeystoreIdentityBackupEnabled = viewModel::setSoftkeystoreIdentityBackupEnabled,
        onSetCustomDirectoriesBackupEnabled = viewModel::setCustomDirectoriesBackupEnabled,
        onNavigateToCustomDirectoriesConfig = onNavigateToCustomDirectoriesConfig,
        onSetDeviceDataBackupEnabled = { enabled ->
            viewModel.setDeviceDataBackupEnabled(enabled)
            if (enabled) {
                val missing = buildList {
                    if (uiState.editor.contactsBackupEnabled) {
                        addAll(listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS))
                    }
                    if (uiState.editor.callLogsBackupEnabled) {
                        addAll(listOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG))
                    }
                    if (uiState.editor.messagesBackupEnabled && !hasReadSmsPermission) {
                        add(Manifest.permission.READ_SMS)
                    }
                    if (uiState.editor.calendarBackupEnabled) {
                        addAll(listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                    }
                }.filter { deviceDataPermissions[it] != true }
                if (missing.isNotEmpty()) {
                    requestDeviceDataPermissions(missing.toTypedArray())
                }
            }
        },
        onNavigateToDeviceDataConfig = onNavigateToDeviceDataConfig,
        onOpenTagPicker = { showTagPickerSheet = true },
        onSetUnlockRepo = viewModel::setUnlockRepo,
        onSetForgetSnapshots = viewModel::setForgetSnapshots,
        onNavigateToForgetConfig = onNavigateToForgetConfig,
        onSetPruneRepo = viewModel::setPruneRepo,
        onSetCheckRepo = viewModel::setCheckRepo,
        onNavigateToCheckConfig = onNavigateToCheckConfig,
        modifier = modifier,
        contentPadding = contentPadding
    )

    val editor = uiState.editor

    if (uiState.showSavePresetDialog) {
        val selectedPreset = remember(uiState.selectedPresetId, uiState.availablePresets) {
            uiState.availablePresets.find { it.id == uiState.selectedPresetId }
        }
        val suggestedName = if (selectedPreset != null) {
            stringResource(R.string.preset_copy_name_format, selectedPreset.name)
        } else {
            ""
        }
        var presetName by rememberSaveable(suggestedName) {
            mutableStateOf(suggestedName)
        }
        AlertDialog(
            onDismissRequest = { viewModel.dismissSaveAsPresetDialog() },
            title = { Text(stringResource(R.string.dialog_save_as_preset_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.dialog_save_as_preset_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        label = { Text(stringResource(R.string.preset_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.saveCurrentAsPreset(presetName) },
                    shapes = ButtonDefaults.shapes(),
                    enabled = presetName.isNotBlank()
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissSaveAsPresetDialog() },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    uiState.pendingPermissionPreflight?.let { preflight ->
        MissingPermissionsDialog(
            blockedItems = preflight.blockedItems,
            canRunWithoutSkipped = preflight.hasRunnableTasks,
            onDismiss = viewModel::dismissPermissionPreflight,
            onConfirmSkipAndRun = viewModel::confirmRunWithoutSkipped
        )
    }

    if (showGuideSheet) {
        TasksGuideBottomSheet(onDismissRequest = { showGuideSheet = false })
    }

    if (showTagPickerSheet) {
        BackupTagPickerSheet(
            availableTags = editor.availableTags,
            selectedTags = editor.backupTags,
            onToggleTag = viewModel::toggleBackupTag,
            onCreateTag = viewModel::createTag,
            onUpdateTagColor = viewModel::updateTagColor,
            onDeleteTag = viewModel::deleteTag,
            onDismissRequest = { showTagPickerSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RunTasksTopBarActions(onSaveAsPreset: () -> Unit, onShowHelp: () -> Unit) {
    IconButton(onClick = onSaveAsPreset, shapes = IconButtonDefaults.shapes()) {
        Icon(
            imageVector = Icons.Outlined.BookmarkAdd,
            contentDescription = stringResource(R.string.action_save_as_preset)
        )
    }
    IconButton(onClick = onShowHelp, shapes = IconButtonDefaults.shapes()) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
            contentDescription = stringResource(R.string.cd_help)
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RunTasksContent(
    uiState: RunTasksUiState,
    hasRoot: Boolean,
    hasShizuku: Boolean = false,
    hasReadContactsPermission: Boolean = true,
    hasReadCallLogPermission: Boolean = true,
    hasReadSmsPermission: Boolean = true,
    hasReadCalendarPermission: Boolean = true,
    hasStorageAccess: Boolean = true,
    onSelectPreset: (String) -> Unit = {},
    onSetBackupEnabled: (Boolean) -> Unit = {},
    onNavigateToBackupConfig: () -> Unit = {},
    onSetSystemAppsBackupEnabled: (Boolean) -> Unit = {},
    onNavigateToSystemAppsConfig: () -> Unit = {},
    onSetSoftkeystoreIdentityBackupEnabled: (Boolean) -> Unit = {},
    onSetCustomDirectoriesBackupEnabled: (Boolean) -> Unit = {},
    onNavigateToCustomDirectoriesConfig: () -> Unit = {},
    onSetDeviceDataBackupEnabled: (Boolean) -> Unit = {},
    onNavigateToDeviceDataConfig: () -> Unit = {},
    onOpenTagPicker: () -> Unit = {},
    onSetUnlockRepo: (Boolean) -> Unit = {},
    onSetForgetSnapshots: (Boolean) -> Unit = {},
    onNavigateToForgetConfig: () -> Unit = {},
    onSetPruneRepo: (Boolean) -> Unit = {},
    onSetCheckRepo: (Boolean) -> Unit = {},
    onNavigateToCheckConfig: () -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    val editor = uiState.editor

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
        if (uiState.availablePresets.isNotEmpty()) {
            item(key = "preset_chips_strip") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(
                        items = uiState.availablePresets,
                        key = { it.id }
                    ) { preset ->
                        ExpressiveTagChip(
                            label = preset.name,
                            selected = uiState.selectedPresetId == preset.id,
                            onClick = { onSelectPreset(preset.id) }
                        )
                    }
                }
            }
        }

        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExclusionConflictWarningCard(conflicts = editor.exclusionConflicts)
                ExpressiveSectionHeader(title = context.getString(R.string.operation_backup))
                val hasBackupTaskEnabled = editor.backupEnabled ||
                    editor.systemAppsBackupEnabled ||
                    editor.customDirectoriesBackupEnabled ||
                    editor.softkeystoreIdentityBackupEnabled ||
                    editor.deviceDataBackupEnabled
                ExpressiveCardGroup {
                    TaskRow(
                        title = context.getString(R.string.run_tasks_applications),
                        subtitle = buildBackupSubtitle(
                            apps = editor.apps,
                            appBackupTypes = editor.appBackupTypes,
                            defaultBackupTypes = editor.backupTypes,
                            context = context,
                            selectAllApps = editor.selectAllApps,
                            excludedCount = editor.excludedPackageNames.size
                        ),
                        icon = Icons.Outlined.Apps,
                        checked = editor.backupEnabled,
                        onCheckedChange = onSetBackupEnabled,
                        onNavigate = onNavigateToBackupConfig,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 6)
                    )
                    TaskRow(
                        title = context.getString(R.string.run_tasks_system_apps),
                        subtitle = buildSystemAppsBackupSubtitle(editor = editor, context = context),
                        icon = Icons.Outlined.Android,
                        checked = editor.systemAppsBackupEnabled,
                        onCheckedChange = onSetSystemAppsBackupEnabled,
                        onNavigate = onNavigateToSystemAppsConfig,
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 6)
                    )
                    SoftkeystoreIdentityTaskRow(
                        checked = editor.softkeystoreIdentityBackupEnabled,
                        onCheckedChange = onSetSoftkeystoreIdentityBackupEnabled,
                        shapes = ListItemDefaults.segmentedShapes(index = 2, count = 6)
                    )
                    TaskRow(
                        title = context.getString(R.string.run_tasks_custom_directories),
                        subtitle = buildCustomDirectoriesSubtitle(
                            directories = editor.customDirectories,
                            excludedDirectories = editor.excludedCustomDirectories,
                            context = context,
                            excludedPatterns = editor.excludedCustomPatterns
                        ),
                        icon = Icons.Outlined.Folder,
                        checked = editor.customDirectoriesBackupEnabled,
                        onCheckedChange = onSetCustomDirectoriesBackupEnabled,
                        onNavigate = onNavigateToCustomDirectoriesConfig,
                        shapes = ListItemDefaults.segmentedShapes(index = 3, count = 6)
                    )
                    TaskRow(
                        title = stringResource(R.string.run_tasks_device_data),
                        subtitle = buildDeviceDataSubtitle(
                            contactsEnabled = editor.contactsBackupEnabled,
                            callLogsEnabled = editor.callLogsBackupEnabled,
                            messagesEnabled = editor.messagesBackupEnabled,
                            calendarEnabled = editor.calendarBackupEnabled,
                            healthConnectEnabled = editor.healthConnectBackupEnabled,
                            androidSettingsEnabled = editor.androidSettingsBackupEnabled,
                            wifiNetworksEnabled = editor.wifiNetworksBackupEnabled,
                            wallpaperEnabled = editor.wallpaperBackupEnabled,
                            deviceDataBackupEnabled = editor.deviceDataBackupEnabled,
                            hasReadContactsPermission = hasReadContactsPermission,
                            hasReadCallLogPermission = hasReadCallLogPermission,
                            hasReadSmsPermission = hasReadSmsPermission,
                            hasReadCalendarPermission = hasReadCalendarPermission,
                            hasRoot = hasRoot,
                            hasShizuku = hasShizuku,
                            hasWallpaperAccess = hasRoot || hasStorageAccess,
                            context = context
                        ),
                        icon = Icons.Outlined.Smartphone,
                        checked = editor.deviceDataBackupEnabled,
                        onCheckedChange = onSetDeviceDataBackupEnabled,
                        onNavigate = onNavigateToDeviceDataConfig,
                        shapes = ListItemDefaults.segmentedShapes(index = 4, count = 6)
                    )
                    BackupTagsRow(
                        selectedTags = editor.backupTags,
                        availableTags = editor.availableTags,
                        enabled = hasBackupTaskEnabled,
                        onClick = onOpenTagPicker,
                        shapes = ListItemDefaults.segmentedShapes(index = 5, count = 6)
                    )
                }
            }
        }

        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = context.getString(R.string.operation_maintenance))
                ExpressiveCardGroup {
                    TaskRow(
                        title = context.getString(R.string.maintenance_task_unlock_repository),
                        icon = Icons.Outlined.LockOpen,
                        checked = editor.maintenance.unlockRepo,
                        onCheckedChange = onSetUnlockRepo,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 4)
                    )
                    TaskRow(
                        title = context.getString(R.string.run_tasks_forget_snapshots),
                        subtitle = buildForgetSubtitle(editor.maintenance, context),
                        icon = Icons.Outlined.AutoDelete,
                        checked = editor.maintenance.forgetSnapshots,
                        onCheckedChange = onSetForgetSnapshots,
                        onNavigate = onNavigateToForgetConfig,
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 4)
                    )
                    TaskRow(
                        title = context.getString(R.string.maintenance_task_prune_repository),
                        icon = Icons.Outlined.CleaningServices,
                        checked = editor.maintenance.pruneRepo,
                        onCheckedChange = onSetPruneRepo,
                        shapes = ListItemDefaults.segmentedShapes(index = 2, count = 4)
                    )
                    TaskRow(
                        title = context.getString(R.string.run_tasks_check_integrity),
                        subtitle = buildCheckSubtitle(editor.maintenance, context),
                        icon = Icons.AutoMirrored.Outlined.FactCheck,
                        checked = editor.maintenance.checkRepo,
                        onCheckedChange = onSetCheckRepo,
                        onNavigate = onNavigateToCheckConfig,
                        shapes = ListItemDefaults.segmentedShapes(index = 3, count = 4)
                    )
                }
            }
        }
    }
}
