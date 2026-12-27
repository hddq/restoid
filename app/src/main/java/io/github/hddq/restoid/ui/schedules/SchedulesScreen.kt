@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.schedules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EventRepeat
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.Schedule
import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.ui.components.ExpressiveInfoFooter
import io.github.hddq.restoid.ui.components.ExpressiveLabel
import io.github.hddq.restoid.ui.components.ExpressiveSwipeActionRow
import io.github.hddq.restoid.ui.components.SwipeAction
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.components.swipeActionHint
import io.github.hddq.restoid.ui.shared.ConfirmActionDialog
import io.github.hddq.restoid.ui.shared.formatIntervalHours
import io.github.hddq.restoid.ui.shared.formatLastRunTimestamp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SchedulesScreen(
    viewModel: SchedulesViewModel,
    onEditSchedule: (Schedule) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var scheduleToDelete by remember { mutableStateOf<Schedule?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.loadSchedules()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (uiState.isLoading) {
            LoadingIndicator(modifier = Modifier.align(Alignment.Center))
        } else if (uiState.schedules.isEmpty()) {
            ExpressiveEmptyState(
                icon = Icons.Outlined.EventRepeat,
                title = stringResource(R.string.no_schedules_configured),
                subtitle = stringResource(R.string.no_schedules_configured_hint),
                modifier = Modifier.align(Alignment.Center)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
            ) {
                val schedules = uiState.schedules
                ExpressiveCardGroup {
                    schedules.forEachIndexed { index, schedule ->
                        key(schedule.id) {
                            ScheduleItem(
                                schedule = schedule,
                                preset = uiState.presetsById[schedule.presetId],
                                canRunNow = !uiState.isOperationRunning,
                                shapes = ListItemDefaults.segmentedShapes(index = index, count = schedules.size),
                                onEdit = { onEditSchedule(schedule) },
                                onDelete = { scheduleToDelete = schedule },
                                onToggleEnabled = { viewModel.toggleScheduleEnabled(schedule) },
                                onRunNow = { viewModel.runNow(schedule) }
                            )
                        }
                    }
                }
                ExpressiveInfoFooter(
                    text = swipeActionHint(R.string.schedules_swipe_hint)
                )
                Spacer(Modifier.height(88.dp + contentPadding.calculateBottomPadding()))
            }
        }
    }

    scheduleToDelete?.let { schedule ->
        ConfirmActionDialog(
            title = stringResource(R.string.dialog_delete_schedule_title),
            message = stringResource(R.string.dialog_delete_schedule_message),
            confirmLabel = stringResource(R.string.action_delete),
            isDestructive = true,
            onConfirm = {
                viewModel.deleteSchedule(schedule.id)
                scheduleToDelete = null
            },
            onDismiss = { scheduleToDelete = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ScheduleItem(
    schedule: Schedule,
    preset: TaskPreset?,
    canRunNow: Boolean,
    shapes: ListItemShapes,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: () -> Unit,
    onRunNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val customLabel = schedule.name?.takeIf { it.isNotBlank() }
    val displayTitle = customLabel ?: preset?.name ?: stringResource(R.string.schedule_missing_preset)
    val intervalText = formatIntervalHours(schedule.intervalHours)
    val lastRunText = formatLastRunTimestamp(schedule.lastRunTimestamp)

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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                colors = expressiveListItemColors(),
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.EventRepeat,
                        contentDescription = null,
                        tint = if (schedule.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                        Spacer(Modifier.width(16.dp))
                        Switch(
                            checked = schedule.isEnabled,
                            onCheckedChange = { onToggleEnabled() },
                            thumbContent = if (schedule.isEnabled) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            } else {
                                null
                            }
                        )
                    }
                },
                content = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        val metaLine = buildList {
                            if (customLabel != null && preset != null && !customLabel.equals(preset.name, ignoreCase = true)) {
                                add(preset.name)
                            }
                            add(stringResource(R.string.schedule_interval_every, intervalText))
                        }.joinToString(" · ")

                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        val conditions = buildList {
                            if (schedule.triggerConditions.requireUnmeteredNetwork) {
                                add(stringResource(R.string.condition_chip_wifi))
                            }
                            if (schedule.triggerConditions.requireCharging) {
                                add(stringResource(R.string.condition_chip_charging))
                            }
                            if (schedule.triggerConditions.requireBatteryNotLow) {
                                add(stringResource(R.string.condition_chip_battery))
                            }
                        }
                        if (conditions.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(top = 2.dp)
                            ) {
                                conditions.forEach { label ->
                                    ExpressiveLabel(text = label)
                                }
                            }
                        }

                        Text(
                            text = lastRunText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            )
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            DropdownMenuItem(
                text = { Text(text = stringResource(R.string.action_run_now)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null
                    )
                },
                onClick = {
                    menuExpanded = false
                    onRunNow()
                }
            )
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
