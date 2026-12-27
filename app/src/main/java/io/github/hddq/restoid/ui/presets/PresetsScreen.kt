@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.ui.components.ExpressiveInfoFooter
import io.github.hddq.restoid.ui.components.ExpressiveSwipeActionRow
import io.github.hddq.restoid.ui.components.SwipeAction
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.components.swipeActionHint
import io.github.hddq.restoid.ui.shared.ConfirmActionDialog
import io.github.hddq.restoid.ui.shared.MissingPermissionsDialog
import io.github.hddq.restoid.ui.shared.formatLastRunTimestamp
import io.github.hddq.restoid.ui.shared.summarizeTaskConfig

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PresetsScreen(
    viewModel: PresetsViewModel,
    onEditPreset: (TaskPreset) -> Unit,
    onDuplicatePreset: (TaskPreset) -> Unit,
    onNavigateToOperationProgress: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val allowExternalIntents by viewModel.allowExternalIntents.collectAsStateWithLifecycle()
    var presetToDelete by remember { mutableStateOf<TaskPreset?>(null) }
    var presetForIntentDetails by remember { mutableStateOf<TaskPreset?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.loadPresets()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.uiEvents.collect { event ->
            if (event is PresetsUiEvent.NavigateToOperationProgress) {
                onNavigateToOperationProgress()
            }
        }
    }

    PresetsContent(
        uiState = uiState,
        hasRoot = hasRoot,
        allowExternalIntents = allowExternalIntents,
        onEditPreset = onEditPreset,
        onRunPresetNow = viewModel::runPresetNow,
        onDuplicatePreset = onDuplicatePreset,
        onShowIntentDetails = { presetForIntentDetails = it },
        onRequestDeletePreset = { presetToDelete = it },
        modifier = modifier,
        contentPadding = contentPadding
    )

    uiState.pendingPermissionPreflight?.let { pending ->
        MissingPermissionsDialog(
            blockedItems = pending.preflight.blockedItems,
            canRunWithoutSkipped = pending.preflight.hasRunnableTasks,
            onDismiss = viewModel::dismissPresetPermissionPreflight,
            onConfirmSkipAndRun = viewModel::confirmRunPresetWithoutSkipped
        )
    }

    presetForIntentDetails?.let { preset ->
        PresetIntentSheet(
            presetId = preset.id,
            presetName = preset.name,
            repositoryName = uiState.selectedRepoName,
            onDismissRequest = { presetForIntentDetails = null }
        )
    }

    presetToDelete?.let { preset ->
        val linkedCount = uiState.schedulesByPresetId[preset.id]?.size ?: 0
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
            onConfirm = {
                viewModel.deletePreset(preset.id)
                presetToDelete = null
            },
            onDismiss = { presetToDelete = null }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PresetsContent(
    uiState: PresetsUiState,
    hasRoot: Boolean,
    allowExternalIntents: Boolean = false,
    onEditPreset: (TaskPreset) -> Unit = {},
    onRunPresetNow: (TaskPreset) -> Unit = {},
    onDuplicatePreset: (TaskPreset) -> Unit = {},
    onShowIntentDetails: (TaskPreset) -> Unit = {},
    onRequestDeletePreset: (TaskPreset) -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    Box(modifier = modifier.fillMaxSize()) {
        if (uiState.isLoading) {
            LoadingIndicator(modifier = Modifier.align(Alignment.Center))
        } else if (uiState.presets.isEmpty()) {
            ExpressiveEmptyState(
                icon = Icons.Outlined.Bookmarks,
                title = stringResource(R.string.no_presets_configured),
                subtitle = stringResource(R.string.no_presets_configured_hint),
                modifier = Modifier.align(Alignment.Center)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
            ) {
                val presets = uiState.presets
                ExpressiveCardGroup {
                    presets.forEachIndexed { index, preset ->
                        key(preset.id) {
                            val linkedCount = uiState.schedulesByPresetId[preset.id]?.size ?: 0
                            PresetItem(
                                preset = preset,
                                linkedScheduleCount = linkedCount,
                                canRunNow = !uiState.isOperationRunning,
                                allowExternalIntents = allowExternalIntents,
                                shapes = ListItemDefaults.segmentedShapes(index = index, count = presets.size),
                                onEdit = { onEditPreset(preset) },
                                onRunNow = { onRunPresetNow(preset) },
                                onDuplicate = { onDuplicatePreset(preset) },
                                onShowIntentDetails = { onShowIntentDetails(preset) },
                                onDelete = { onRequestDeletePreset(preset) }
                            )
                        }
                    }
                }
                ExpressiveInfoFooter(
                    text = swipeActionHint(R.string.presets_swipe_hint)
                )
                Spacer(Modifier.height(88.dp + contentPadding.calculateBottomPadding()))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PresetItem(
    preset: TaskPreset,
    linkedScheduleCount: Int,
    canRunNow: Boolean,
    allowExternalIntents: Boolean,
    shapes: ListItemShapes,
    onEdit: () -> Unit,
    onRunNow: () -> Unit,
    onDuplicate: () -> Unit,
    onShowIntentDetails: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }

    val taskSummary = remember(preset.config) {
        summarizeTaskConfig(context, preset.config)
    }
    val scheduleMeta = if (linkedScheduleCount > 0) {
        pluralStringResource(R.plurals.preset_schedule_count, linkedScheduleCount, linkedScheduleCount)
    } else {
        stringResource(R.string.preset_manual_only)
    }
    val lastRunMeta = formatLastRunTimestamp(preset.lastRunTimestamp)

    Box(modifier = modifier.fillMaxWidth()) {
        ExpressiveSwipeActionRow(
            shape = shapes.shape,
            startToEndAction = SwipeAction(
                icon = Icons.Outlined.PlayArrow,
                label = stringResource(R.string.action_run_now),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                enabled = canRunNow,
                onTrigger = onRunNow
            ),
            endToStartAction = SwipeAction(
                icon = Icons.Outlined.Delete,
                label = stringResource(R.string.action_delete),
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                onTrigger = onDelete
            )
        ) {
            SegmentedListItem(
                onClick = onEdit,
                onLongClick = { menuExpanded = true },
                shapes = shapes,
                verticalAlignment = Alignment.CenterVertically,
                colors = expressiveListItemColors(),
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.Bookmarks,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                supportingContent = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = taskSummary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$scheduleMeta · $lastRunMeta",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                trailingContent = {
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null
                    )
                },
                content = {
                    Text(
                        text = preset.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_run_now)) },
                leadingIcon = { Icon(Icons.Outlined.PlayArrow, contentDescription = null) },
                onClick = {
                    menuExpanded = false
                    onRunNow()
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_duplicate)) },
                leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                onClick = {
                    menuExpanded = false
                    onDuplicate()
                }
            )
            if (allowExternalIntents) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_intent_details)) },
                    leadingIcon = { Icon(Icons.Outlined.Bolt, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onShowIntentDetails()
                    }
                )
            }
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                },
                onClick = {
                    menuExpanded = false
                    onDelete()
                }
            )
        }
    }
}
