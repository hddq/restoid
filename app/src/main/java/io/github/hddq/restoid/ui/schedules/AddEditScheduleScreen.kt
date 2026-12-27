@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.schedules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.LocalAppBarActions
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.TriggerConditionStatusSnapshot
import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.ExpressiveTagChip
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.shared.ConfirmActionDialog
import io.github.hddq.restoid.ui.shared.formatIntervalHours
import io.github.hddq.restoid.ui.shared.formatLastRunTimestamp
import io.github.hddq.restoid.ui.shared.summarizeTaskConfig

private val ScheduleIntervalPresets = listOf(6, 12, 24, 48, 168, 720)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddEditScheduleScreen(
    viewModel: SchedulesViewModel,
    onNavigateBack: () -> Unit,
    onCreatePreset: (() -> Unit)? = null,
    onEditPreset: ((TaskPreset) -> Unit)? = null,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val state by viewModel.addEditState.collectAsStateWithLifecycle()
    val conditionStatus by viewModel.conditionStatus.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    var showPresetPickerSheet by remember { mutableStateOf(false) }
    val appBarActions = LocalAppBarActions.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val hasUnsavedChanges = remember(state) { viewModel.hasChanges(state) }

    BackHandler(enabled = hasUnsavedChanges) {
        viewModel.onBackPress()
    }

    DisposableEffect(lifecycleOwner) {
        // startAddSchedule/startEditSchedule (and onNavigateBack from AddEditPresetScreen)
        // already trigger a refresh before this screen enters composition; skip the immediate
        // catch-up ON_RESUME to avoid a duplicate disk read while still refreshing on app resume.
        var skipInitialResume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (skipInitialResume) {
                    skipInitialResume = false
                } else {
                    viewModel.refreshPresets()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(state.id) {
        appBarActions.value = {
            if (state.id != null) {
                EditScheduleTopBarActions(
                    onRunNow = viewModel::runCurrentScheduleNow,
                    onDelete = viewModel::onDeleteScheduleClick
                )
            }
        }
        onDispose { appBarActions.value = null }
    }

    LaunchedEffect(viewModel) {
        viewModel.uiEvents.collect { event ->
            when (event) {
                SchedulesUiEvent.NavigateBack -> onNavigateBack()
            }
        }
    }

    AddEditScheduleContent(
        state = state,
        conditionStatus = conditionStatus,
        hasRoot = hasRoot,
        onSelectPresetClick = { showPresetPickerSheet = true },
        onCreatePreset = onCreatePreset,
        onEditPreset = onEditPreset,
        onNameChange = viewModel::setName,
        onIntervalHoursChange = viewModel::setIntervalHours,
        onRequireBatteryNotLowChange = viewModel::setRequireBatteryNotLow,
        onRequireChargingChange = viewModel::setRequireCharging,
        onRequireUnmeteredNetworkChange = viewModel::setRequireUnmeteredNetwork,
        modifier = modifier,
        contentPadding = contentPadding
    )

    if (showPresetPickerSheet) {
        TaskPresetPickerBottomSheet(
            presets = state.availablePresets,
            selectedPresetId = state.presetId,
            hasRoot = hasRoot,
            onSelectPreset = { presetId ->
                viewModel.setPresetId(presetId)
                showPresetPickerSheet = false
            },
            onCreatePreset = onCreatePreset?.let { create ->
                {
                    showPresetPickerSheet = false
                    create()
                }
            },
            onDismissRequest = { showPresetPickerSheet = false }
        )
    }

    if (state.showConfirmDeleteDialog) {
        ConfirmActionDialog(
            title = stringResource(R.string.dialog_delete_schedule_title),
            message = stringResource(R.string.dialog_delete_schedule_message),
            confirmLabel = stringResource(R.string.action_delete),
            isDestructive = true,
            onConfirm = viewModel::confirmDeleteSchedule,
            onDismiss = viewModel::onCancelDeleteSchedule
        )
    }

    if (state.showDiscardChangesDialog) {
        ConfirmActionDialog(
            title = stringResource(R.string.dialog_discard_changes_title),
            message = stringResource(R.string.dialog_discard_changes_message),
            confirmLabel = stringResource(R.string.action_discard),
            isDestructive = true,
            onConfirm = viewModel::onConfirmDiscard,
            onDismiss = viewModel::onDismissDiscard
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun EditScheduleTopBarActions(onRunNow: () -> Unit, onDelete: () -> Unit) {
    IconButton(onClick = onRunNow, shapes = IconButtonDefaults.shapes()) {
        Icon(
            Icons.Outlined.PlayArrow,
            contentDescription = stringResource(R.string.action_run_now),
            tint = MaterialTheme.colorScheme.primary
        )
    }
    IconButton(onClick = onDelete, shapes = IconButtonDefaults.shapes()) {
        Icon(
            Icons.Outlined.Delete,
            contentDescription = stringResource(R.string.action_delete),
            tint = MaterialTheme.colorScheme.error
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AddEditScheduleContent(
    state: AddEditScheduleUiState,
    conditionStatus: TriggerConditionStatusSnapshot,
    hasRoot: Boolean,
    onSelectPresetClick: () -> Unit = {},
    onCreatePreset: (() -> Unit)? = null,
    onEditPreset: ((TaskPreset) -> Unit)? = null,
    onNameChange: (String) -> Unit = {},
    onIntervalHoursChange: (Int) -> Unit = {},
    onRequireBatteryNotLowChange: (Boolean) -> Unit = {},
    onRequireChargingChange: (Boolean) -> Unit = {},
    onRequireUnmeteredNetworkChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    var intervalText by remember(state.intervalHours) { mutableStateOf(state.intervalHours.toString()) }
    val selectedPreset = remember(state.presetId, state.availablePresets) {
        state.availablePresets.find { it.id == state.presetId }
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
                ExpressiveSectionHeader(title = stringResource(R.string.section_task_preset))
                if (state.availablePresets.isEmpty()) {
                    ExpressiveCardGroup {
                        SegmentedListItem(
                            shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                            colors = expressiveListItemColors()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Bookmarks,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Column {
                                        Text(
                                            text = stringResource(R.string.schedule_no_presets_title),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = stringResource(R.string.schedule_no_presets_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (onCreatePreset != null) {
                                    FilledTonalButton(
                                        onClick = onCreatePreset,
                                        modifier = Modifier.padding(top = 4.dp),
                                        shapes = ButtonDefaults.shapes()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.action_create_new_preset))
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val showPresetActions = (selectedPreset != null && onEditPreset != null) || onCreatePreset != null
                    val cardCount = if (showPresetActions) 2 else 1
                    ExpressiveCardGroup {
                        SegmentedListItem(
                            onClick = onSelectPresetClick,
                            shapes = ListItemDefaults.segmentedShapes(index = 0, count = cardCount),
                            verticalAlignment = Alignment.CenterVertically,
                            colors = expressiveListItemColors(),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Outlined.Bookmarks,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            supportingContent = selectedPreset?.let { preset ->
                                {
                                    Text(
                                        text = summarizeTaskConfig(context, preset.config),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = Icons.Outlined.UnfoldMore,
                                    contentDescription = stringResource(R.string.schedule_select_preset)
                                )
                            },
                            content = {
                                Text(
                                    text = selectedPreset?.name ?: stringResource(R.string.schedule_select_preset),
                                    color = if (selectedPreset != null) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                        if (showPresetActions) {
                            SegmentedListItem(
                                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
                                verticalAlignment = Alignment.CenterVertically,
                                colors = expressiveListItemColors(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (selectedPreset != null && onEditPreset != null) {
                                        TextButton(onClick = { onEditPreset(selectedPreset) }, shapes = ButtonDefaults.shapes()) {
                                            Icon(
                                                imageVector = Icons.Outlined.Edit,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(R.string.action_edit_preset))
                                        }
                                    }
                                    if (onCreatePreset != null) {
                                        TextButton(onClick = onCreatePreset, shapes = ButtonDefaults.shapes()) {
                                            Icon(
                                                imageVector = Icons.Outlined.Add,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(R.string.action_create_new_preset))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.section_schedule))
                ExpressiveCardGroup {
                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
                        colors = expressiveListItemColors()
                    ) {
                        OutlinedTextField(
                            value = state.name,
                            onValueChange = onNameChange,
                            label = { Text(stringResource(R.string.schedule_label_optional)) },
                            placeholder = {
                                Text(
                                    text = selectedPreset?.name ?: stringResource(R.string.schedule_label_placeholder),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.Label,
                                    contentDescription = null
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
                        colors = expressiveListItemColors()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            val isError = intervalText.toIntOrNull()?.let { it !in 1..720 } ?: true
                            Text(
                                text = stringResource(R.string.schedule_interval_label),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            OutlinedTextField(
                                value = intervalText,
                                onValueChange = { input ->
                                    intervalText = input.filter { it.isDigit() }
                                    intervalText.toIntOrNull()?.let { parsed ->
                                        if (parsed in 1..720) onIntervalHoursChange(parsed)
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Update,
                                        contentDescription = null
                                    )
                                },
                                suffix = { Text(stringResource(R.string.unit_hours)) },
                                isError = isError,
                                supportingText = if (isError) {
                                    { Text(stringResource(R.string.schedule_interval_range_hint)) }
                                } else null,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ScheduleIntervalPresets.forEach { preset ->
                                    ExpressiveTagChip(
                                        label = formatIntervalHours(preset),
                                        selected = state.intervalHours == preset,
                                        onClick = {
                                            onIntervalHoursChange(preset)
                                            intervalText = preset.toString()
                                        }
                                    )
                                }
                            }

                            if (state.id != null) {
                                Spacer(Modifier.height(16.dp))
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

        item {
            ScheduleConditionsSection(
                triggerConditions = state.triggerConditions,
                conditionStatus = conditionStatus,
                onRequireBatteryNotLowChange = onRequireBatteryNotLowChange,
                onRequireChargingChange = onRequireChargingChange,
                onRequireUnmeteredNetworkChange = onRequireUnmeteredNetworkChange
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TaskPresetPickerBottomSheet(
    presets: List<TaskPreset>,
    selectedPresetId: String?,
    hasRoot: Boolean,
    onSelectPreset: (String) -> Unit,
    onCreatePreset: (() -> Unit)?,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.statusBarsPadding(),
        contentWindowInsets = {
            WindowInsets.safeDrawing
                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                .union(WindowInsets(bottom = 12.dp))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.schedule_select_preset),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            ExpressiveCardGroup(modifier = Modifier.selectableGroup()) {
                presets.forEachIndexed { index, preset ->
                    val isSelected = preset.id == selectedPresetId
                    SegmentedListItem(
                        selected = isSelected,
                        onClick = { onSelectPreset(preset.id) },
                        shapes = ListItemDefaults.segmentedShapes(index = index, count = presets.size),
                        verticalAlignment = Alignment.CenterVertically,
                        colors = expressiveListItemColors(),
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Outlined.Bookmarks,
                                contentDescription = null
                            )
                        },
                        supportingContent = {
                            Text(
                                text = summarizeTaskConfig(context, preset.config),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailingContent = {
                            RadioButton(
                                selected = isSelected,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        },
                        content = {
                            Text(
                                text = preset.name,
                                style = if (isSelected) {
                                    MaterialTheme.typography.bodyLargeEmphasized
                                } else {
                                    MaterialTheme.typography.bodyLarge
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
            if (onCreatePreset != null) {
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(
                    onClick = onCreatePreset,
                    modifier = Modifier.fillMaxWidth(),
                    shapes = ButtonDefaults.shapes()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_create_new_preset))
                }
            }
        }
    }
}
