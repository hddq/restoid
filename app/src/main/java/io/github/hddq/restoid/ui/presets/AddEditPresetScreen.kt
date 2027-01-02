@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.presets

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.LocalAppBarActions
import io.github.hddq.restoid.R
import io.github.hddq.restoid.RestoidApplication
import io.github.hddq.restoid.data.ShizukuAccessState
import io.github.hddq.restoid.data.StoragePermissionRepository
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.model.Schedule
import io.github.hddq.restoid.ui.components.BackupTagPickerSheet
import io.github.hddq.restoid.ui.components.BackupTagsRow
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.TasksGuideBottomSheet
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.shared.ConfirmActionDialog
import io.github.hddq.restoid.ui.shared.ExclusionConflictWarningCard
import io.github.hddq.restoid.ui.shared.MissingPermissionsDialog
import io.github.hddq.restoid.ui.shared.SoftkeystoreIdentityTaskRow
import io.github.hddq.restoid.ui.shared.TaskRow
import io.github.hddq.restoid.ui.shared.buildBackupSubtitle
import io.github.hddq.restoid.ui.shared.buildCheckSubtitle
import io.github.hddq.restoid.ui.shared.buildCustomDirectoriesSubtitle
import io.github.hddq.restoid.ui.shared.buildDeviceDataSubtitle
import io.github.hddq.restoid.ui.shared.buildForgetSubtitle
import io.github.hddq.restoid.ui.shared.buildSystemAppsBackupSubtitle
import io.github.hddq.restoid.ui.shared.formatIntervalHours
import io.github.hddq.restoid.ui.shared.formatLastRunTimestamp
import io.github.hddq.restoid.ui.shared.rememberPermissionsMap

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddEditPresetScreen(
    viewModel: PresetsViewModel,
    onNavigateBack: (savedPresetId: String?) -> Unit,
    onNavigateToOperationProgress: () -> Unit,
    onNavigateToBackupConfig: () -> Unit,
    onNavigateToSystemAppsConfig: () -> Unit,
    onNavigateToCustomDirectoriesConfig: () -> Unit,
    onNavigateToDeviceDataConfig: () -> Unit,
    onNavigateToForgetConfig: () -> Unit,
    onNavigateToCheckConfig: () -> Unit,
    onAddScheduleForPreset: ((presetId: String) -> Unit)? = null,
    onEditSchedule: ((Schedule) -> Unit)? = null,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val state by viewModel.addEditState.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val shizukuAccessState by viewModel.shizukuAccessState.collectAsStateWithLifecycle()
    val hasShizuku = shizukuAccessState == ShizukuAccessState.Granted
    val allowExternalIntents by viewModel.allowExternalIntents.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val appBarActions = LocalAppBarActions.current
    var showGuideSheet by remember { mutableStateOf(false) }
    var showTagPickerSheet by remember { mutableStateOf(false) }
    var showIntentSheet by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current

    val storagePermissionRepository = remember(context) {
        (context.applicationContext as? RestoidApplication)?.storagePermissionRepository
            ?: StoragePermissionRepository(context.applicationContext)
    }
    var hasStorageAccess by remember(storagePermissionRepository) {
        mutableStateOf(storagePermissionRepository.hasStoragePermission())
    }

    val (deviceDataPermissions, requestDeviceDataPermissions) = rememberPermissionsMap(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG,
        Manifest.permission.READ_SMS,
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR
    )

    val hasUnsavedChanges = remember(state) { viewModel.hasChanges(state) }

    BackHandler(enabled = hasUnsavedChanges) {
        viewModel.onBackPress()
    }

    DisposableEffect(lifecycleOwner, state.id, storagePermissionRepository) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasStorageAccess = storagePermissionRepository.hasStoragePermission()
                viewModel.refreshLinkedSchedules()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(state.id, allowExternalIntents) {
        appBarActions.value = {
            IconButton(onClick = { showGuideSheet = true }, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    Icons.AutoMirrored.Outlined.HelpOutline,
                    contentDescription = stringResource(R.string.cd_help)
                )
            }
            if (state.id != null) {
                if (allowExternalIntents) {
                    IconButton(onClick = { showIntentSheet = true }, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            Icons.Outlined.Bolt,
                            contentDescription = stringResource(R.string.action_intent_details)
                        )
                    }
                }
                IconButton(onClick = { viewModel.runCurrentPresetNow() }, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        Icons.Outlined.PlayArrow,
                        contentDescription = stringResource(R.string.action_run_now),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = { viewModel.onDeletePresetClick() }, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        onDispose { appBarActions.value = null }
    }

    LaunchedEffect(viewModel) {
        viewModel.uiEvents.collect { event ->
            when (event) {
                is PresetsUiEvent.NavigateBack -> onNavigateBack(event.savedPresetId)
                PresetsUiEvent.NavigateToOperationProgress -> onNavigateToOperationProgress()
            }
        }
    }

    AddEditPresetContent(
        state = state,
        hasRoot = hasRoot,
        hasShizuku = hasShizuku,
        hasStorageAccess = hasStorageAccess,
        deviceDataPermissions = deviceDataPermissions,
        onRequestDeviceDataPermissions = requestDeviceDataPermissions,
        onNameChange = viewModel::setName,
        onBackupEnabledChange = viewModel::setBackupEnabled,
        onSystemAppsBackupEnabledChange = viewModel::setSystemAppsBackupEnabled,
        onSoftkeystoreIdentityBackupEnabledChange = viewModel::setSoftkeystoreIdentityBackupEnabled,
        onCustomDirectoriesBackupEnabledChange = viewModel::setCustomDirectoriesBackupEnabled,
        onDeviceDataBackupEnabledChange = viewModel::setDeviceDataBackupEnabled,
        onOpenTagPicker = { showTagPickerSheet = true },
        onUnlockRepoChange = viewModel::setUnlockRepo,
        onForgetSnapshotsChange = viewModel::setForgetSnapshots,
        onPruneRepoChange = viewModel::setPruneRepo,
        onCheckRepoChange = viewModel::setCheckRepo,
        onNavigateToBackupConfig = onNavigateToBackupConfig,
        onNavigateToSystemAppsConfig = onNavigateToSystemAppsConfig,
        onNavigateToCustomDirectoriesConfig = onNavigateToCustomDirectoriesConfig,
        onNavigateToDeviceDataConfig = onNavigateToDeviceDataConfig,
        onNavigateToForgetConfig = onNavigateToForgetConfig,
        onNavigateToCheckConfig = onNavigateToCheckConfig,
        onAddScheduleForPreset = onAddScheduleForPreset,
        onEditSchedule = onEditSchedule,
        onToggleLinkedScheduleEnabled = viewModel::toggleLinkedScheduleEnabled,
        modifier = modifier,
        contentPadding = contentPadding
    )

    AddEditPresetDialogs(
        state = state,
        uiState = uiState,
        allowExternalIntents = allowExternalIntents,
        showGuideSheet = showGuideSheet,
        showIntentSheet = showIntentSheet,
        showTagPickerSheet = showTagPickerSheet,
        onDismissGuideSheet = { showGuideSheet = false },
        onDismissIntentSheet = { showIntentSheet = false },
        onDismissTagPickerSheet = { showTagPickerSheet = false },
        onConfirmDeletePreset = viewModel::confirmDeletePreset,
        onCancelDeletePreset = viewModel::onCancelDeletePreset,
        onConfirmDiscard = viewModel::onConfirmDiscard,
        onDismissDiscard = viewModel::onDismissDiscard,
        onConfirmSharedTags = viewModel::onConfirmSharedTags,
        onDismissSharedTags = viewModel::onDismissSharedTags,
        onDismissPermissionPreflight = viewModel::dismissAddEditPermissionPreflight,
        onConfirmRunWithoutSkipped = viewModel::confirmRunCurrentPresetWithoutSkipped,
        onToggleBackupTag = viewModel::toggleBackupTag,
        onCreateTag = viewModel::createTag,
        onUpdateTagColor = viewModel::updateTagColor,
        onDeleteTag = viewModel::deleteTag
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AddEditPresetContent(
    state: AddEditPresetUiState,
    hasRoot: Boolean,
    hasShizuku: Boolean,
    hasStorageAccess: Boolean,
    deviceDataPermissions: Map<String, Boolean>,
    onRequestDeviceDataPermissions: (Array<String>) -> Unit,
    onNameChange: (String) -> Unit,
    onBackupEnabledChange: (Boolean) -> Unit,
    onSystemAppsBackupEnabledChange: (Boolean) -> Unit,
    onSoftkeystoreIdentityBackupEnabledChange: (Boolean) -> Unit,
    onCustomDirectoriesBackupEnabledChange: (Boolean) -> Unit,
    onDeviceDataBackupEnabledChange: (Boolean) -> Unit,
    onOpenTagPicker: () -> Unit,
    onUnlockRepoChange: (Boolean) -> Unit,
    onForgetSnapshotsChange: (Boolean) -> Unit,
    onPruneRepoChange: (Boolean) -> Unit,
    onCheckRepoChange: (Boolean) -> Unit,
    onNavigateToBackupConfig: () -> Unit,
    onNavigateToSystemAppsConfig: () -> Unit,
    onNavigateToCustomDirectoriesConfig: () -> Unit,
    onNavigateToDeviceDataConfig: () -> Unit,
    onNavigateToForgetConfig: () -> Unit,
    onNavigateToCheckConfig: () -> Unit,
    onAddScheduleForPreset: ((presetId: String) -> Unit)?,
    onEditSchedule: ((Schedule) -> Unit)?,
    onToggleLinkedScheduleEnabled: (Schedule) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    val editor = state.editor
    val hasReadContactsPermission = deviceDataPermissions[Manifest.permission.READ_CONTACTS] == true
    val hasReadCallLogPermission = deviceDataPermissions[Manifest.permission.READ_CALL_LOG] == true
    val hasReadSmsPermission = deviceDataPermissions[Manifest.permission.READ_SMS] == true
    val hasReadCalendarPermission = deviceDataPermissions[Manifest.permission.READ_CALENDAR] == true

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
        item(key = "general") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.section_general))
                ExpressiveCardGroup {
                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                        colors = expressiveListItemColors()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = state.name,
                                onValueChange = onNameChange,
                                label = { Text(stringResource(R.string.preset_name_label)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Label,
                                        contentDescription = null
                                    )
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (state.id != null) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = formatLastRunTimestamp(state.lastRunTimestamp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "backup") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExclusionConflictWarningCard(conflicts = editor.exclusionConflicts)
                ExpressiveSectionHeader(title = stringResource(R.string.operation_backup))
                val hasBackupTaskEnabled = editor.backupEnabled ||
                    editor.systemAppsBackupEnabled ||
                    editor.customDirectoriesBackupEnabled ||
                    editor.softkeystoreIdentityBackupEnabled ||
                    editor.deviceDataBackupEnabled
                ExpressiveCardGroup {
                    TaskRow(
                        title = stringResource(R.string.run_tasks_applications),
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
                        onCheckedChange = onBackupEnabledChange,
                        onNavigate = onNavigateToBackupConfig,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 6)
                    )
                    TaskRow(
                        title = stringResource(R.string.run_tasks_system_apps),
                        subtitle = buildSystemAppsBackupSubtitle(editor = editor, context = context),
                        icon = Icons.Outlined.Android,
                        checked = editor.systemAppsBackupEnabled,
                        onCheckedChange = onSystemAppsBackupEnabledChange,
                        onNavigate = onNavigateToSystemAppsConfig,
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 6)
                    )
                    SoftkeystoreIdentityTaskRow(
                        checked = editor.softkeystoreIdentityBackupEnabled,
                        onCheckedChange = onSoftkeystoreIdentityBackupEnabledChange,
                        shapes = ListItemDefaults.segmentedShapes(index = 2, count = 6)
                    )
                    TaskRow(
                        title = stringResource(R.string.run_tasks_custom_directories),
                        subtitle = buildCustomDirectoriesSubtitle(
                            directories = editor.customDirectories,
                            excludedDirectories = editor.excludedCustomDirectories,
                            context = context,
                            excludedPatterns = editor.excludedCustomPatterns
                        ),
                        icon = Icons.Outlined.Folder,
                        checked = editor.customDirectoriesBackupEnabled,
                        onCheckedChange = onCustomDirectoriesBackupEnabledChange,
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
                        onCheckedChange = { enabled ->
                            onDeviceDataBackupEnabledChange(enabled)
                            if (enabled) {
                                val missing = buildList {
                                    if (editor.contactsBackupEnabled) {
                                        addAll(listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS))
                                    }
                                    if (editor.callLogsBackupEnabled) {
                                        addAll(listOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG))
                                    }
                                    if (editor.messagesBackupEnabled && !hasReadSmsPermission) {
                                        add(Manifest.permission.READ_SMS)
                                    }
                                    if (editor.calendarBackupEnabled) {
                                        addAll(listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                                    }
                                }.filter { deviceDataPermissions[it] != true }
                                if (missing.isNotEmpty()) {
                                    onRequestDeviceDataPermissions(missing.toTypedArray())
                                }
                            }
                        },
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

        item(key = "maintenance") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.operation_maintenance))
                ExpressiveCardGroup {
                    TaskRow(
                        title = stringResource(R.string.maintenance_task_unlock_repository),
                        icon = Icons.Outlined.LockOpen,
                        checked = editor.maintenance.unlockRepo,
                        onCheckedChange = onUnlockRepoChange,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 4)
                    )
                    TaskRow(
                        title = stringResource(R.string.run_tasks_forget_snapshots),
                        subtitle = buildForgetSubtitle(editor.maintenance, context),
                        icon = Icons.Outlined.AutoDelete,
                        checked = editor.maintenance.forgetSnapshots,
                        onCheckedChange = onForgetSnapshotsChange,
                        onNavigate = onNavigateToForgetConfig,
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 4)
                    )
                    TaskRow(
                        title = stringResource(R.string.maintenance_task_prune_repository),
                        icon = Icons.Outlined.CleaningServices,
                        checked = editor.maintenance.pruneRepo,
                        onCheckedChange = onPruneRepoChange,
                        shapes = ListItemDefaults.segmentedShapes(index = 2, count = 4)
                    )
                    TaskRow(
                        title = stringResource(R.string.run_tasks_check_integrity),
                        subtitle = buildCheckSubtitle(editor.maintenance, context),
                        icon = Icons.AutoMirrored.Outlined.FactCheck,
                        checked = editor.maintenance.checkRepo,
                        onCheckedChange = onCheckRepoChange,
                        onNavigate = onNavigateToCheckConfig,
                        shapes = ListItemDefaults.segmentedShapes(index = 3, count = 4)
                    )
                }
            }
        }

        if (onAddScheduleForPreset != null && onEditSchedule != null) {
            item(key = "linked_schedules") {
                LinkedSchedulesSection(
                    presetId = state.id,
                    presetName = state.name,
                    linkedSchedules = state.linkedSchedules,
                    onAddScheduleForPreset = onAddScheduleForPreset,
                    onEditSchedule = onEditSchedule,
                    onToggleLinkedScheduleEnabled = onToggleLinkedScheduleEnabled
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LinkedSchedulesSection(
    presetId: String?,
    presetName: String,
    linkedSchedules: List<Schedule>,
    onAddScheduleForPreset: (presetId: String) -> Unit,
    onEditSchedule: (Schedule) -> Unit,
    onToggleLinkedScheduleEnabled: (Schedule) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        ExpressiveSectionHeader(title = stringResource(R.string.section_schedules))
        if (presetId == null) {
            ExpressiveCardGroup {
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                    verticalAlignment = Alignment.CenterVertically,
                    colors = expressiveListItemColors(),
                    content = {
                        Text(
                            text = stringResource(R.string.preset_schedules_save_first_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
            }
        } else {
            val totalRows = (if (linkedSchedules.isEmpty()) 1 else linkedSchedules.size) + 1
            ExpressiveCardGroup {
                if (linkedSchedules.isEmpty()) {
                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalRows),
                        verticalAlignment = Alignment.CenterVertically,
                        colors = expressiveListItemColors(),
                        content = {
                            Text(
                                text = stringResource(R.string.preset_schedules_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                } else {
                    val fallbackName = presetName.ifBlank { stringResource(R.string.preset_default_name) }
                    linkedSchedules.forEachIndexed { idx, schedule ->
                        LinkedScheduleRow(
                            schedule = schedule,
                            fallbackName = fallbackName,
                            shapes = ListItemDefaults.segmentedShapes(index = idx, count = totalRows),
                            onClick = { onEditSchedule(schedule) },
                            onToggleEnabled = { onToggleLinkedScheduleEnabled(schedule) }
                        )
                    }
                }

                SegmentedListItem(
                    onClick = { onAddScheduleForPreset(presetId) },
                    shapes = ListItemDefaults.segmentedShapes(index = totalRows - 1, count = totalRows),
                    verticalAlignment = Alignment.CenterVertically,
                    colors = expressiveListItemColors(
                        contentColor = MaterialTheme.colorScheme.primary,
                        leadingContentColor = MaterialTheme.colorScheme.primary
                    ),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null
                        )
                    },
                    content = {
                        Text(
                            text = stringResource(R.string.action_add_schedule),
                            style = MaterialTheme.typography.bodyLargeEmphasized
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun AddEditPresetDialogs(
    state: AddEditPresetUiState,
    uiState: PresetsUiState,
    allowExternalIntents: Boolean,
    showGuideSheet: Boolean,
    showIntentSheet: Boolean,
    showTagPickerSheet: Boolean,
    onDismissGuideSheet: () -> Unit,
    onDismissIntentSheet: () -> Unit,
    onDismissTagPickerSheet: () -> Unit,
    onConfirmDeletePreset: () -> Unit,
    onCancelDeletePreset: () -> Unit,
    onConfirmDiscard: () -> Unit,
    onDismissDiscard: () -> Unit,
    onConfirmSharedTags: () -> Unit,
    onDismissSharedTags: () -> Unit,
    onDismissPermissionPreflight: () -> Unit,
    onConfirmRunWithoutSkipped: () -> Unit,
    onToggleBackupTag: (String) -> Unit,
    onCreateTag: suspend (String, Int) -> Result<BackupTag>,
    onUpdateTagColor: suspend (String, Int) -> Result<BackupTag>,
    onDeleteTag: suspend (String, Boolean) -> Result<Unit>
) {
    if (state.showConfirmDeleteDialog) {
        val linkedCount = state.linkedSchedules.size
        ConfirmActionDialog(
            title = stringResource(R.string.dialog_delete_preset_title),
            message = if (linkedCount > 0) {
                pluralStringResource(
                    R.plurals.dialog_delete_preset_message_with_schedules,
                    linkedCount,
                    linkedCount
                )
            } else {
                stringResource(R.string.dialog_delete_preset_message)
            },
            confirmLabel = stringResource(R.string.action_delete),
            isDestructive = true,
            onConfirm = onConfirmDeletePreset,
            onDismiss = onCancelDeletePreset
        )
    }

    if (state.showDiscardChangesDialog) {
        ConfirmActionDialog(
            title = stringResource(R.string.dialog_discard_changes_title),
            message = stringResource(R.string.dialog_discard_changes_message),
            confirmLabel = stringResource(R.string.action_discard),
            isDestructive = true,
            onConfirm = onConfirmDiscard,
            onDismiss = onDismissDiscard
        )
    }

    if (state.pendingSharedTagsAction != null) {
        val isUntaggedConflict = state.pendingSharedTagsIsUntagged
        ConfirmActionDialog(
            title = stringResource(
                if (isUntaggedConflict) R.string.dialog_preset_untagged_conflict_title
                else R.string.dialog_preset_shared_tags_title
            ),
            message = stringResource(
                if (isUntaggedConflict) R.string.dialog_preset_untagged_conflict_message
                else R.string.dialog_preset_shared_tags_message
            ),
            confirmLabel = stringResource(R.string.action_continue_anyway),
            onConfirm = onConfirmSharedTags,
            onDismiss = onDismissSharedTags
        )
    }

    state.pendingPermissionPreflight?.let { preflight ->
        MissingPermissionsDialog(
            blockedItems = preflight.blockedItems,
            canRunWithoutSkipped = preflight.hasRunnableTasks,
            onDismiss = onDismissPermissionPreflight,
            onConfirmSkipAndRun = onConfirmRunWithoutSkipped
        )
    }

    if (showGuideSheet) {
        TasksGuideBottomSheet(onDismissRequest = onDismissGuideSheet)
    }

    val savedPresetId = state.id
    if (showIntentSheet && allowExternalIntents && savedPresetId != null) {
        val savedPresetName = uiState.presets.firstOrNull { it.id == savedPresetId }?.name ?: state.name.trim()
        PresetIntentSheet(
            presetId = savedPresetId,
            presetName = savedPresetName,
            repositoryName = uiState.selectedRepoName,
            onDismissRequest = onDismissIntentSheet
        )
    }

    if (showTagPickerSheet) {
        BackupTagPickerSheet(
            availableTags = state.editor.availableTags,
            selectedTags = state.editor.backupTags,
            onToggleTag = onToggleBackupTag,
            onCreateTag = onCreateTag,
            onUpdateTagColor = onUpdateTagColor,
            onDeleteTag = onDeleteTag,
            onDismissRequest = onDismissTagPickerSheet
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LinkedScheduleRow(
    schedule: Schedule,
    fallbackName: String,
    shapes: ListItemShapes,
    onClick: () -> Unit,
    onToggleEnabled: () -> Unit,
    modifier: Modifier = Modifier
) {
    val conditionChips = buildList {
        if (schedule.triggerConditions.requireUnmeteredNetwork) add(stringResource(R.string.condition_chip_wifi))
        if (schedule.triggerConditions.requireCharging) add(stringResource(R.string.condition_chip_charging))
        if (schedule.triggerConditions.requireBatteryNotLow) add(stringResource(R.string.condition_chip_battery))
    }
    val intervalText = formatIntervalHours(schedule.intervalHours)
    val subtitle = buildList {
        add(intervalText)
        if (conditionChips.isNotEmpty()) add(conditionChips.joinToString(" · "))
    }.joinToString(" · ")

    TaskRow(
        title = schedule.name?.takeIf { it.isNotBlank() } ?: fallbackName,
        subtitle = subtitle,
        icon = Icons.Outlined.EventRepeat,
        checked = schedule.isEnabled,
        onCheckedChange = { onToggleEnabled() },
        onNavigate = onClick,
        shapes = shapes,
        modifier = modifier
    )
}
