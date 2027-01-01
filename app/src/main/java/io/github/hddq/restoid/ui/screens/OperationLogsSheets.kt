@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class
)

package io.github.hddq.restoid.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.OperationAction
import io.github.hddq.restoid.data.OperationLogEntry
import io.github.hddq.restoid.data.OperationLogRepository
import io.github.hddq.restoid.data.OperationStatus
import io.github.hddq.restoid.data.OperationTrigger
import io.github.hddq.restoid.ui.components.ExpressiveCallout
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveInfoFooter
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.operation.OperationLogDateRange
import io.github.hddq.restoid.ui.operation.OperationLogFilterState
import io.github.hddq.restoid.ui.operation.filterOperationLogs
import java.text.DateFormat
import java.util.Date

@Composable
internal fun OperationLogDetailSheet(
    log: OperationLogEntry,
    onDismiss: () -> Unit,
    onCopyLog: () -> Unit,
    onDeleteLog: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    val title = remember(log) { resolveLogTitle(context, log) }
    val formattedStart = remember(log.startTimeMillis) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(log.startTimeMillis))
    }
    val formattedDuration = remember(log.durationSeconds) {
        DateUtils.formatElapsedTime(log.durationSeconds)
    }
    val actionsText = remember(log) {
        log.actions.joinToString(", ") { actionDisplayLabel(context, it) }
    }

    val statusText = statusDisplayLabel(log.status)
    val triggerText = triggerDisplayLabel(log.trigger)

    val metadataRows = buildList<Pair<String, String>> {
        add(stringResource(R.string.operation_logs_meta_status) to statusText)
        add(stringResource(R.string.operation_logs_meta_trigger) to triggerText)
        if (!log.repositoryName.isNullOrBlank()) {
            add(stringResource(R.string.operation_logs_meta_repository) to log.repositoryName)
        }
        if (!log.scheduleName.isNullOrBlank()) {
            add(stringResource(R.string.operation_logs_meta_schedule) to log.scheduleName)
        }
        if (!log.presetName.isNullOrBlank()) {
            add(stringResource(R.string.operation_logs_meta_preset) to log.presetName)
        }
        if (actionsText.isNotBlank()) {
            add(stringResource(R.string.operation_logs_meta_operations) to actionsText)
        }
        add(stringResource(R.string.operation_logs_meta_started) to formattedStart)
        add(stringResource(R.string.operation_logs_meta_duration) to formattedDuration)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = statusIcon(log.status),
                    contentDescription = null,
                    tint = statusTint(log.status),
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDeleteLog,
                    shapes = IconButtonDefaults.shapes()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ExpressiveSectionHeader(title = stringResource(R.string.operation_logs_section_details))
                    ExpressiveCardGroup {
                        metadataRows.forEachIndexed { index, (label, value) ->
                            SegmentedListItem(
                                shapes = ListItemDefaults.segmentedShapes(index = index, count = metadataRows.size),
                                colors = expressiveListItemColors(),
                                trailingContent = {
                                    Text(
                                        text = value,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                content = {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            )
                        }
                    }
                }

                if (!log.error.isNullOrBlank()) {
                    ExpressiveCallout(
                        icon = Icons.Filled.Error,
                        headline = log.stageTitle.ifBlank { stringResource(R.string.operation_status_failed) },
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ) {
                        SelectionContainer {
                            Text(text = log.error.trim())
                        }
                    }
                }

                if (log.summary.isNotBlank()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ExpressiveSectionHeader(
                            title = if (log.error.isNullOrBlank() && log.stageTitle.isNotBlank()) {
                                log.stageTitle
                            } else {
                                stringResource(R.string.operation_logs_section_summary)
                            }
                        )
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SelectionContainer {
                                Text(
                                    text = log.summary.trim(),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            PinnedSheetButton(
                sheetState = sheetState,
                onClick = onCopyLog
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.action_copy_log),
                    style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight)
                )
            }
        }
    }
}

@Composable
internal fun OperationLogFilterSheet(
    initialFilter: OperationLogFilterState,
    allLogs: List<OperationLogEntry>,
    availableSources: List<String>,
    availableRepositories: List<String>,
    onApply: (OperationLogFilterState) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    var draft by rememberSaveable(initialFilter) { mutableStateOf(initialFilter) }
    val matchingCount = remember(allLogs, draft) {
        filterOperationLogs(allLogs, draft).size
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.operation_logs_filters),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (draft.hasActiveFilters) {
                    TextButton(
                        onClick = { draft = OperationLogFilterState() },
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(stringResource(R.string.action_reset))
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                FilterChipSection(title = stringResource(R.string.operation_logs_meta_status)) {
                    OperationStatus.entries.forEach { status ->
                        QuickFilterChip(
                            label = statusDisplayLabel(status),
                            selected = status in draft.statuses,
                            onClick = {
                                draft = draft.copy(
                                    statuses = if (status in draft.statuses) {
                                        draft.statuses - status
                                    } else {
                                        draft.statuses + status
                                    }
                                )
                            }
                        )
                    }
                }

                FilterChipSection(title = stringResource(R.string.operation_logs_meta_trigger)) {
                    OperationTrigger.entries.forEach { trigger ->
                        QuickFilterChip(
                            label = triggerDisplayLabel(trigger),
                            selected = trigger in draft.triggers,
                            onClick = {
                                draft = draft.copy(
                                    triggers = if (trigger in draft.triggers) {
                                        draft.triggers - trigger
                                    } else {
                                        draft.triggers + trigger
                                    }
                                )
                            }
                        )
                    }
                }

                FilterChipSection(title = stringResource(R.string.operation_logs_meta_operations)) {
                    OperationAction.entries.forEach { action ->
                        QuickFilterChip(
                            label = actionDisplayLabel(context, action),
                            selected = action in draft.actions,
                            onClick = {
                                draft = draft.copy(
                                    actions = if (action in draft.actions) {
                                        draft.actions - action
                                    } else {
                                        draft.actions + action
                                    }
                                )
                            }
                        )
                    }
                }

                FilterChipSection(title = stringResource(R.string.operation_logs_filter_date_range)) {
                    OperationLogDateRange.entries.forEach { range ->
                        QuickFilterChip(
                            label = dateRangeLabel(range),
                            selected = draft.dateRange == range,
                            onClick = { draft = draft.copy(dateRange = range) }
                        )
                    }
                }

                if (availableSources.isNotEmpty()) {
                    FilterChipSection(title = stringResource(R.string.operation_logs_filter_source)) {
                        availableSources.forEach { source ->
                            QuickFilterChip(
                                label = source,
                                selected = source in draft.sourceNames,
                                onClick = {
                                    draft = draft.copy(
                                        sourceNames = if (source in draft.sourceNames) {
                                            draft.sourceNames - source
                                        } else {
                                            draft.sourceNames + source
                                        }
                                    )
                                }
                            )
                        }
                    }
                }

                if (availableRepositories.size > 1) {
                    FilterChipSection(title = stringResource(R.string.operation_logs_meta_repository)) {
                        availableRepositories.forEach { repoName ->
                            QuickFilterChip(
                                label = repoName,
                                selected = repoName in draft.repositoryNames,
                                onClick = {
                                    draft = draft.copy(
                                        repositoryNames = if (repoName in draft.repositoryNames) {
                                            draft.repositoryNames - repoName
                                        } else {
                                            draft.repositoryNames + repoName
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
            }

            PinnedSheetButton(
                sheetState = sheetState,
                onClick = { onApply(draft) }
            ) {
                Text(
                    text = pluralStringResource(
                        R.plurals.operation_logs_show_results,
                        matchingCount,
                        matchingCount
                    ),
                    style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight)
                )
            }
        }
    }
}

@Composable
internal fun OperationLogRetentionSheet(
    currentMaxEntries: Int,
    onSave: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    var selectedLimit by rememberSaveable(currentMaxEntries) { mutableIntStateOf(currentMaxEntries) }
    val options = OperationLogRepository.RETENTION_OPTIONS

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.statusBarsPadding(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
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
                text = stringResource(R.string.operation_logs_retention_title),
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(Modifier.height(12.dp))

            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.operation_logs_retention_section))
                ExpressiveCardGroup {
                    options.forEachIndexed { index, count ->
                        val isSelected = selectedLimit == count
                        SegmentedListItem(
                            onClick = { selectedLimit = count },
                            selected = isSelected,
                            shapes = ListItemDefaults.segmentedShapes(index = index, count = options.size),
                            colors = expressiveListItemColors(),
                            trailingContent = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null
                                    )
                                }
                            } else {
                                null
                            },
                            content = {
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.operation_logs_retention_entries,
                                        count,
                                        count
                                    ),
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        )
                    }
                }
                ExpressiveInfoFooter(text = stringResource(R.string.operation_logs_retention_desc))
            }

            Spacer(Modifier.height(16.dp))

            val ctaHeight = ButtonDefaults.MediumContainerHeight
            Button(
                onClick = { onSave(selectedLimit) },
                shapes = ButtonDefaults.shapesFor(ctaHeight),
                contentPadding = ButtonDefaults.contentPaddingFor(ctaHeight),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = ctaHeight)
            ) {
                Text(
                    text = stringResource(R.string.action_save),
                    style = ButtonDefaults.textStyleFor(ctaHeight)
                )
            }
        }
    }
}

@Composable
private fun FilterChipSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ExpressiveSectionHeader(title = title)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy((-4).dp)
        ) {
            content()
        }
    }
}

@Composable
private fun PinnedSheetButton(
    sheetState: SheetState,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val ctaHeight = ButtonDefaults.MediumContainerHeight
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = -sheetState.offsetOrZero() }
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .windowInsetsPadding(
                WindowInsets.navigationBars.exclude(WindowInsets.ime).union(WindowInsets(bottom = 12.dp))
            )
            .padding(top = 8.dp)
    ) {
        Button(
            onClick = onClick,
            shapes = ButtonDefaults.shapesFor(ctaHeight),
            contentPadding = ButtonDefaults.contentPaddingFor(ctaHeight),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ctaHeight)
        ) {
            content()
        }
    }
}

@Composable
private fun dateRangeLabel(range: OperationLogDateRange): String = when (range) {
    OperationLogDateRange.ALL -> stringResource(R.string.operation_logs_date_all)
    OperationLogDateRange.TODAY -> stringResource(R.string.operation_logs_day_today)
    OperationLogDateRange.LAST_7_DAYS -> stringResource(R.string.operation_logs_date_last_7_days)
    OperationLogDateRange.LAST_30_DAYS -> stringResource(R.string.operation_logs_date_last_30_days)
}

private fun SheetState.offsetOrZero(): Float =
    runCatching { requireOffset() }.getOrDefault(0f).coerceAtLeast(0f)
