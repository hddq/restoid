@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.HistoryToggleOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.LocalAppBarActions
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.OperationAction
import io.github.hddq.restoid.data.OperationLogEntry
import io.github.hddq.restoid.data.OperationStatus
import io.github.hddq.restoid.data.OperationTrigger
import io.github.hddq.restoid.data.OperationType
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.ui.components.ExpressiveLabel
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.ExpressiveSwipeActionRow
import io.github.hddq.restoid.ui.components.SwipeAction
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.operation.OperationLogFilterState
import io.github.hddq.restoid.ui.operation.OperationLogsViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Calendar

private val LOG_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val LOG_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@Composable
fun OperationLogsScreen(
    viewModel: OperationLogsViewModel,
    initialSelectedLogId: String? = null,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var selectedLogId by rememberSaveable { mutableStateOf<String?>(null) }
    var handledInitialSelectedLogId by rememberSaveable(initialSelectedLogId) { mutableStateOf<String?>(null) }
    var showFilterSheet by rememberSaveable { mutableStateOf(false) }
    var showRetentionSheet by rememberSaveable { mutableStateOf(false) }
    var showClearDialog by rememberSaveable { mutableStateOf(false) }

    val selectedLog = remember(selectedLogId, uiState.allLogs) {
        selectedLogId?.let { id -> uiState.allLogs.firstOrNull { it.id == id } }
    }

    LaunchedEffect(initialSelectedLogId, uiState.allLogs) {
        if (initialSelectedLogId != null && handledInitialSelectedLogId != initialSelectedLogId) {
            if (uiState.allLogs.any { it.id == initialSelectedLogId }) {
                selectedLogId = initialSelectedLogId
                handledInitialSelectedLogId = initialSelectedLogId
            }
        }
    }

    val appBarActions = LocalAppBarActions.current
    val hasAnyLogs = uiState.allLogs.isNotEmpty()
    val hasActiveFilters = uiState.filterState.hasActiveFilters
    DisposableEffect(hasAnyLogs, hasActiveFilters) {
        appBarActions.value = {
            if (hasAnyLogs) {
                if (hasActiveFilters) {
                    FilledTonalIconButton(
                        onClick = { showFilterSheet = true },
                        shapes = IconButtonDefaults.shapes()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FilterList,
                            contentDescription = stringResource(R.string.operation_logs_filters)
                        )
                    }
                } else {
                    IconButton(
                        onClick = { showFilterSheet = true },
                        shapes = IconButtonDefaults.shapes()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FilterList,
                            contentDescription = stringResource(R.string.operation_logs_filters)
                        )
                    }
                }
            }
            IconButton(
                onClick = { showRetentionSheet = true },
                shapes = IconButtonDefaults.shapes()
            ) {
                Icon(
                    imageVector = Icons.Outlined.HistoryToggleOff,
                    contentDescription = stringResource(R.string.operation_logs_retention_action)
                )
            }
            if (hasAnyLogs) {
                IconButton(
                    onClick = { showClearDialog = true },
                    shapes = IconButtonDefaults.shapes()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = stringResource(R.string.operation_logs_clear)
                    )
                }
            }
        }

        onDispose {
            appBarActions.value = null
        }
    }

    if (showClearDialog) {
        val clearMatchingOnly = uiState.filterState.hasActiveFilters &&
            uiState.filteredLogs.isNotEmpty() &&
            uiState.filteredLogs.size < uiState.allLogs.size

        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = {
                Text(
                    stringResource(
                        if (clearMatchingOnly) {
                            R.string.operation_logs_clear_filtered_confirm_title
                        } else {
                            R.string.operation_logs_clear_confirm_title
                        }
                    )
                )
            },
            text = {
                Text(
                    if (clearMatchingOnly) {
                        pluralStringResource(
                            R.plurals.operation_logs_clear_filtered_confirm_desc,
                            uiState.filteredLogs.size,
                            uiState.filteredLogs.size
                        )
                    } else {
                        stringResource(R.string.operation_logs_clear_confirm_desc)
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        if (clearMatchingOnly) {
                            viewModel.clearFilteredLogs()
                        } else {
                            viewModel.clearAllLogs()
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_clear))
                }
            },
            dismissButton = {
                if (clearMatchingOnly) {
                    TextButton(
                        onClick = {
                            showClearDialog = false
                            viewModel.clearAllLogs()
                        },
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(stringResource(R.string.operation_logs_clear_all_action))
                    }
                } else {
                    TextButton(
                        onClick = { showClearDialog = false },
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        )
    }

    val groupedLogs = remember(uiState.filteredLogs) {
        groupLogsByDay(uiState.filteredLogs)
    }

    val hasIntentLogs = remember(uiState.allLogs) {
        uiState.allLogs.any { it.trigger == OperationTrigger.EXTERNAL_INTENT }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (uiState.allLogs.isNotEmpty()) {
            OperationLogQuickFilterBar(
                filterState = uiState.filterState,
                showIntentChip = hasIntentLogs,
                onToggleStatus = viewModel::toggleStatusFilter,
                onToggleTrigger = viewModel::toggleTriggerFilter,
                onToggleAction = viewModel::toggleActionFilter,
                onClearFilters = viewModel::clearFilters
            )
        }

        when {
            uiState.allLogs.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(bottom = contentPadding.calculateBottomPadding()),
                    contentAlignment = Alignment.Center
                ) {
                    ExpressiveEmptyState(
                        icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                        title = stringResource(R.string.operation_logs_empty),
                        subtitle = stringResource(R.string.operation_logs_empty_desc)
                    )
                }
            }

            uiState.filteredLogs.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(bottom = contentPadding.calculateBottomPadding()),
                    contentAlignment = Alignment.Center
                ) {
                    ExpressiveEmptyState(
                        icon = Icons.Outlined.FilterAltOff,
                        title = stringResource(R.string.operation_logs_no_matching_title),
                        subtitle = stringResource(R.string.operation_logs_no_matching_desc),
                        action = {
                            val buttonHeight = ButtonDefaults.MediumContainerHeight
                            Button(
                                onClick = viewModel::clearFilters,
                                shapes = ButtonDefaults.shapesFor(buttonHeight),
                                contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                                modifier = Modifier.heightIn(min = buttonHeight)
                            ) {
                                Text(
                                    text = stringResource(R.string.action_clear_filters),
                                    style = ButtonDefaults.textStyleFor(buttonHeight)
                                )
                            }
                        }
                    )
                }
            }

            else -> {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        top = 8.dp,
                        end = 16.dp,
                        bottom = 16.dp + contentPadding.calculateBottomPadding()
                    ),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    groupedLogs.forEachIndexed { groupIndex, group ->
                        item(key = "day_${group.dayStartMillis}", contentType = "day_header") {
                            ExpressiveSectionHeader(
                                title = formatDayGroupTitle(context, group.dayStartMillis),
                                modifier = if (groupIndex > 0) {
                                    Modifier.padding(top = 14.dp)
                                } else {
                                    Modifier
                                }
                            )
                        }
                        itemsIndexed(
                            items = group.entries,
                            key = { _, log -> log.id },
                            contentType = { _, _ -> "log_row" }
                        ) { index, log ->
                            OperationLogListRow(
                                log = log,
                                shapes = ListItemDefaults.segmentedShapes(
                                    index = index,
                                    count = group.entries.size
                                ),
                                onClick = { selectedLogId = log.id },
                                onDelete = {
                                    if (selectedLogId == log.id) {
                                        selectedLogId = null
                                    }
                                    viewModel.deleteLog(log.id)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    selectedLog?.let { log ->
        OperationLogDetailSheet(
            log = log,
            onDismiss = { selectedLogId = null },
            onCopyLog = {
                copyLogToClipboard(context, log)
            },
            onDeleteLog = {
                selectedLogId = null
                viewModel.deleteLog(log.id)
            }
        )
    }

    if (showFilterSheet) {
        OperationLogFilterSheet(
            initialFilter = uiState.filterState,
            allLogs = uiState.allLogs,
            availableSources = uiState.availableSources,
            availableRepositories = uiState.availableRepositories,
            onApply = { updated ->
                viewModel.applyFilters(updated)
                showFilterSheet = false
            },
            onDismiss = { showFilterSheet = false }
        )
    }

    if (showRetentionSheet) {
        OperationLogRetentionSheet(
            currentMaxEntries = uiState.maxLogEntries,
            onSave = { limit ->
                viewModel.setMaxLogEntries(limit)
                showRetentionSheet = false
            },
            onDismiss = { showRetentionSheet = false }
        )
    }
}

@Composable
private fun OperationLogQuickFilterBar(
    filterState: OperationLogFilterState,
    showIntentChip: Boolean,
    onToggleStatus: (OperationStatus) -> Unit,
    onToggleTrigger: (OperationTrigger) -> Unit,
    onToggleAction: (OperationAction) -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item(key = "quick_failed") {
            QuickFilterChip(
                label = stringResource(R.string.operation_status_failed),
                selected = OperationStatus.FAILED in filterState.statuses,
                onClick = { onToggleStatus(OperationStatus.FAILED) }
            )
        }

        item(key = "quick_scheduled") {
            QuickFilterChip(
                label = stringResource(R.string.operation_trigger_scheduled),
                selected = OperationTrigger.SCHEDULED in filterState.triggers,
                onClick = { onToggleTrigger(OperationTrigger.SCHEDULED) }
            )
        }

        item(key = "quick_manual") {
            QuickFilterChip(
                label = stringResource(R.string.operation_trigger_manual),
                selected = OperationTrigger.MANUAL in filterState.triggers,
                onClick = { onToggleTrigger(OperationTrigger.MANUAL) }
            )
        }

        if (showIntentChip || OperationTrigger.EXTERNAL_INTENT in filterState.triggers) {
            item(key = "quick_intent") {
                QuickFilterChip(
                    label = stringResource(R.string.operation_trigger_external_intent),
                    selected = OperationTrigger.EXTERNAL_INTENT in filterState.triggers,
                    onClick = { onToggleTrigger(OperationTrigger.EXTERNAL_INTENT) }
                )
            }
        }

        item(key = "quick_backup") {
            QuickFilterChip(
                label = stringResource(R.string.operation_backup),
                selected = OperationAction.BACKUP in filterState.actions,
                onClick = { onToggleAction(OperationAction.BACKUP) }
            )
        }

        item(key = "quick_restore") {
            QuickFilterChip(
                label = stringResource(R.string.operation_restore),
                selected = OperationAction.RESTORE in filterState.actions,
                onClick = { onToggleAction(OperationAction.RESTORE) }
            )
        }

        if (filterState.hasActiveFilters) {
            item(key = "quick_clear") {
                TextButton(
                    onClick = onClearFilters,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_clear_filters))
                }
            }
        }
    }
}

@Composable
internal fun QuickFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val motionScheme = MaterialTheme.motionScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        shapes = FilterChipDefaults.shapes(
            shape = RoundedCornerShape(16.dp),
            selectedShape = RoundedCornerShape(10.dp),
            pressedShape = RoundedCornerShape(8.dp)
        ),
        modifier = modifier.animateContentSize(motionScheme.fastSpatialSpec()),
        leadingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                )
            }
        } else {
            null
        },
        label = { Text(label) }
    )
}

@Composable
private fun OperationLogListRow(
    log: OperationLogEntry,
    shapes: ListItemShapes,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val title = remember(log) { resolveLogTitle(context, log) }
    val formattedTime = remember(log.startTimeMillis) {
        Instant.ofEpochMilli(log.startTimeMillis)
            .atZone(ZoneId.systemDefault())
            .format(LOG_TIME_FORMATTER)
    }
    val formattedDuration = remember(log.durationSeconds) {
        DateUtils.formatElapsedTime(log.durationSeconds)
    }
    val triggerLabel = triggerDisplayLabel(log.trigger)
    val subtitle = remember(formattedTime, formattedDuration, log.repositoryName) {
        listOfNotNull(
            formattedTime,
            formattedDuration,
            log.repositoryName?.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
    }

    ExpressiveSwipeActionRow(
        shape = shapes.shape,
        modifier = modifier,
        endToStartAction = SwipeAction(
            icon = Icons.Outlined.Delete,
            label = stringResource(R.string.action_delete),
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            onTrigger = onDelete
        )
    ) {
        SegmentedListItem(
            onClick = onClick,
            shapes = shapes,
            verticalAlignment = Alignment.CenterVertically,
            colors = expressiveListItemColors(),
            leadingContent = {
                Icon(
                    imageVector = statusIcon(log.status),
                    contentDescription = statusDisplayLabel(log.status),
                    tint = statusTint(log.status)
                )
            },
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ExpressiveLabel(text = triggerLabel)
                        if (log.status == OperationStatus.FAILED) {
                            ExpressiveLabel(
                                text = stringResource(R.string.operation_status_failed),
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        } else if (log.status == OperationStatus.CANCELLED) {
                            ExpressiveLabel(
                                text = stringResource(R.string.operation_status_cancelled),
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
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
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        )
    }
}

internal data class LogDayGroup(
    val dayStartMillis: Long,
    val entries: List<OperationLogEntry>
)

internal fun groupLogsByDay(logs: List<OperationLogEntry>): List<LogDayGroup> {
    if (logs.isEmpty()) return emptyList()
    val grouped = LinkedHashMap<Long, MutableList<OperationLogEntry>>()
    val calendar = Calendar.getInstance()
    for (entry in logs) {
        calendar.timeInMillis = entry.startTimeMillis
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        val dayKey = calendar.timeInMillis
        grouped.getOrPut(dayKey) { mutableListOf() }.add(entry)
    }
    return grouped.map { (dayStart, entries) -> LogDayGroup(dayStart, entries) }
}

private fun formatDayGroupTitle(context: Context, dayStartMillis: Long): String {
    val today = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val yesterday = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    return when (dayStartMillis) {
        today.timeInMillis -> context.getString(R.string.operation_logs_day_today)
        yesterday.timeInMillis -> context.getString(R.string.operation_logs_day_yesterday)
        else -> Instant.ofEpochMilli(dayStartMillis)
            .atZone(ZoneId.systemDefault())
            .format(LOG_DATE_FORMATTER)
    }
}

internal fun resolveLogTitle(context: Context, log: OperationLogEntry): String {
    val scheduleName = log.scheduleName?.takeIf { it.isNotBlank() }
    val presetName = log.presetName?.takeIf { it.isNotBlank() }
    return when {
        scheduleName != null && presetName != null && scheduleName != presetName -> {
            context.getString(R.string.operation_schedule_with_preset_name, scheduleName, presetName)
        }
        scheduleName != null -> {
            context.getString(R.string.operation_schedule_name, scheduleName)
        }
        presetName != null -> {
            context.getString(R.string.operation_preset_name, presetName)
        }
        log.actions.size == 1 -> {
            actionDisplayLabel(context, log.actions.first())
        }
        else -> {
            when (log.operationType) {
                OperationType.BACKUP -> context.getString(R.string.operation_backup)
                OperationType.RUN_TASKS -> context.getString(R.string.operation_run_tasks)
                OperationType.RESTORE -> context.getString(R.string.operation_restore)
                OperationType.MAINTENANCE -> context.getString(R.string.operation_maintenance)
            }
        }
    }
}

internal fun actionDisplayLabel(context: Context, action: OperationAction): String = when (action) {
    OperationAction.BACKUP -> context.getString(R.string.operation_backup)
    OperationAction.RESTORE -> context.getString(R.string.operation_restore)
    OperationAction.UNLOCK -> context.getString(R.string.operation_action_unlock)
    OperationAction.FORGET -> context.getString(R.string.operation_action_forget)
    OperationAction.PRUNE -> context.getString(R.string.operation_action_prune)
    OperationAction.CHECK -> context.getString(R.string.operation_action_check)
    OperationAction.FORGET_SNAPSHOT -> context.getString(R.string.operation_action_forget_snapshot)
    OperationAction.CHANGE_PASSWORD -> context.getString(R.string.operation_action_change_password)
}

@Composable
internal fun statusDisplayLabel(status: OperationStatus): String = when (status) {
    OperationStatus.SUCCESS -> stringResource(R.string.operation_status_success)
    OperationStatus.FAILED -> stringResource(R.string.operation_status_failed)
    OperationStatus.CANCELLED -> stringResource(R.string.operation_status_cancelled)
}

@Composable
internal fun triggerDisplayLabel(trigger: OperationTrigger): String = when (trigger) {
    OperationTrigger.MANUAL -> stringResource(R.string.operation_trigger_manual)
    OperationTrigger.SCHEDULED -> stringResource(R.string.operation_trigger_scheduled)
    OperationTrigger.EXTERNAL_INTENT -> stringResource(R.string.operation_trigger_external_intent)
}

internal fun statusIcon(status: OperationStatus): ImageVector = when (status) {
    OperationStatus.SUCCESS -> Icons.Filled.CheckCircle
    OperationStatus.FAILED -> Icons.Filled.Error
    OperationStatus.CANCELLED -> Icons.Outlined.Cancel
}

@Composable
internal fun statusTint(status: OperationStatus): Color = when (status) {
    OperationStatus.SUCCESS -> MaterialTheme.colorScheme.primary
    OperationStatus.FAILED -> MaterialTheme.colorScheme.error
    OperationStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
}

internal fun copyLogToClipboard(context: Context, log: OperationLogEntry) {
    val textToCopy = buildString {
        appendLine(resolveLogTitle(context, log))
        if (!log.repositoryName.isNullOrBlank()) {
            appendLine("${context.getString(R.string.operation_logs_meta_repository)}: ${log.repositoryName}")
        }
        appendLine(log.stageTitle)
        if (log.summary.isNotBlank()) {
            appendLine(log.summary)
        }
        if (!log.error.isNullOrBlank()) {
            appendLine("Error: ${log.error}")
        }
    }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Operation Log", textToCopy))
    Toast.makeText(context, context.getString(R.string.operation_logs_copied), Toast.LENGTH_SHORT).show()
}
