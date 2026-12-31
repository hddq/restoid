@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.shared

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.ManageSearch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.LocalAppBarActions
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.ForgetDryRunResult
import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.ui.components.ForgetGuideBottomSheet
import io.github.hddq.restoid.ui.home.SnapshotWithMetadata
import io.github.hddq.restoid.ui.screens.SnapshotItem
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.model.BackupTagRules
import io.github.hddq.restoid.ui.components.BackupTagPickerSheet
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveCallout
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.PullToRefreshBox
import io.github.hddq.restoid.ui.components.expressiveListItemColors

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ForgetConfigScreen(
    maintenance: io.github.hddq.restoid.model.MaintenanceConfig,
    onKeepLastChange: (Int) -> Unit,
    onKeepDailyChange: (Int) -> Unit,
    onKeepWeeklyChange: (Int) -> Unit,
    onKeepMonthlyChange: (Int) -> Unit,
    onKeepYearlyChange: (Int) -> Unit = {},
    availableHosts: List<ForgetHostOption>,
    areRepoSnapshotsLoaded: Boolean,
    isLoadingHosts: Boolean,
    hostsError: String?,
    onToggleAllHosts: () -> Unit,
    onToggleHost: (String) -> Unit,
    onAddHost: (String) -> Unit,
    onRemoveHost: (String) -> Unit,
    onRefreshHosts: () -> Unit,
    onAutoLoadHosts: () -> Unit,
    availableTags: List<BackupTag>,
    onToggleForgetTag: (String) -> Unit,
    onForgetGroupByHostChange: (Boolean) -> Unit = {},
    onForgetGroupByTagsChange: (Boolean) -> Unit = {},
    onCreateForgetTag: suspend (name: String, colorArgb: Int) -> Result<BackupTag>,
    onUpdateTagColor: suspend (name: String, colorArgb: Int) -> Result<BackupTag>,
    onDeleteTag: suspend (name: String, removeFromSnapshots: Boolean) -> Result<Unit>,
    onOpenDryRun: () -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    var showHostsSheet by rememberSaveable { mutableStateOf(false) }
    var showTagsSheet by rememberSaveable { mutableStateOf(false) }
    var showGuideSheet by rememberSaveable { mutableStateOf(false) }
    val appBarActions = LocalAppBarActions.current

    DisposableEffect(Unit) {
        appBarActions.value = {
            IconButton(onClick = { showGuideSheet = true }, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                    contentDescription = stringResource(R.string.cd_help)
                )
            }
        }
        onDispose {
            appBarActions.value = null
        }
    }

    LaunchedEffect(Unit) {
        if (!areRepoSnapshotsLoaded) {
            onAutoLoadHosts()
        }
    }

    val selectedHosts = remember(maintenance.forgetHosts) {
        normalizeForgetHosts(maintenance.forgetHosts)
    }
    val selectedHostSet = remember(selectedHosts) {
        selectedHosts.toSet()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 24.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "retention_policy_section", contentType = "retention_policy") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.forget_section_retention_policy))
                ExpressiveCardGroup {
                    PolicySlider(
                        label = stringResource(R.string.maintenance_keep_last),
                        value = maintenance.keepLast,
                        range = 0..20,
                        icon = Icons.Outlined.History,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 5),
                        onValueChange = onKeepLastChange
                    )
                    PolicySlider(
                        label = stringResource(R.string.maintenance_keep_daily),
                        value = maintenance.keepDaily,
                        range = 0..30,
                        icon = Icons.Outlined.Today,
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 5),
                        onValueChange = onKeepDailyChange
                    )
                    PolicySlider(
                        label = stringResource(R.string.maintenance_keep_weekly),
                        value = maintenance.keepWeekly,
                        range = 0..12,
                        icon = Icons.Outlined.DateRange,
                        shapes = ListItemDefaults.segmentedShapes(index = 2, count = 5),
                        onValueChange = onKeepWeeklyChange
                    )
                    PolicySlider(
                        label = stringResource(R.string.maintenance_keep_monthly),
                        value = maintenance.keepMonthly,
                        range = 0..24,
                        icon = Icons.Outlined.CalendarMonth,
                        shapes = ListItemDefaults.segmentedShapes(index = 3, count = 5),
                        onValueChange = onKeepMonthlyChange
                    )
                    PolicySlider(
                        label = stringResource(R.string.maintenance_keep_yearly),
                        value = maintenance.keepYearly,
                        range = 0..10,
                        icon = Icons.Outlined.Event,
                        shapes = ListItemDefaults.segmentedShapes(index = 4, count = 5),
                        onValueChange = onKeepYearlyChange
                    )
                }
            }
        }

        item(key = "hosts_mode_section", contentType = "hosts_mode") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.forget_section_hosts))

                val isEmptySelection = !maintenance.forgetAllHosts && selectedHosts.isEmpty()
                val containerColor by animateColorAsState(
                    targetValue = if (isEmptySelection) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    label = "ForgetHostsPickerContainerColor"
                )
                val contentColor by animateColorAsState(
                    targetValue = if (isEmptySelection) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    label = "ForgetHostsPickerContentColor"
                )
                val secondaryColor by animateColorAsState(
                    targetValue = if (isEmptySelection) {
                        MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    label = "ForgetHostsPickerSecondaryColor"
                )
                val pickerSubtitle = when {
                    maintenance.forgetAllHosts -> stringResource(R.string.forget_hosts_all_title)
                    isEmptySelection -> stringResource(R.string.forget_hosts_empty_warning)
                    else -> selectedHosts.joinToString(", ")
                }

                SegmentedListItem(
                    onClick = { showHostsSheet = true },
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                    verticalAlignment = Alignment.CenterVertically,
                    colors = expressiveListItemColors(
                        containerColor = containerColor,
                        contentColor = contentColor,
                        supportingContentColor = secondaryColor,
                        trailingContentColor = secondaryColor
                    ),
                    modifier = Modifier.animateContentSize(
                        animationSpec = tween(220, easing = FastOutSlowInEasing)
                    ),
                    leadingContent = {
                        Icon(
                            imageVector = if (isEmptySelection) Icons.Outlined.WarningAmber else Icons.Outlined.Dns,
                            contentDescription = null,
                            tint = if (isEmptySelection) contentColor else MaterialTheme.colorScheme.primary
                        )
                    },
                    supportingContent = {
                        Text(
                            text = pickerSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!isEmptySelection && !maintenance.forgetAllHosts) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ) {
                                    Text(text = selectedHosts.size.toString())
                                }
                                Spacer(Modifier.width(8.dp))
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = null
                            )
                        }
                    },
                    content = { Text(text = stringResource(R.string.forget_hosts_picker_title)) }
                )
            }
        }

        item(key = "tags_filter_section", contentType = "tags_filter") {
            val selectedTags = remember(maintenance.forgetTags) {
                BackupTagRules.sanitizeBackupTags(maintenance.forgetTags)
            }
            val tagsSubtitle = if (selectedTags.isEmpty()) {
                stringResource(R.string.forget_tags_all)
            } else {
                selectedTags.joinToString(", ")
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.run_tasks_tags))
                SegmentedListItem(
                    onClick = { showTagsSheet = true },
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                    verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Label,
                            contentDescription = null,
                            tint = if (selectedTags.isNotEmpty()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    },
                    supportingContent = {
                        Text(
                            text = tagsSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (selectedTags.isNotEmpty()) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ) {
                                    Text(text = selectedTags.size.toString())
                                }
                                Spacer(Modifier.width(8.dp))
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = null
                            )
                        }
                    },
                    content = { Text(text = stringResource(R.string.forget_tags_picker_title)) }
                )
            }
        }

        item(key = "grouping_section", contentType = "grouping") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.forget_section_grouping))
                ExpressiveCardGroup {
                    SegmentedListItem(
                        onClick = { onForgetGroupByHostChange(!maintenance.forgetGroupByHost) },
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
                        verticalAlignment = Alignment.CenterVertically,
                        colors = expressiveListItemColors(),
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Outlined.Dns,
                                contentDescription = null,
                                tint = if (maintenance.forgetGroupByHost) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        },
                        supportingContent = {
                            Text(
                                text = stringResource(R.string.forget_group_by_host_desc),
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = maintenance.forgetGroupByHost,
                                onCheckedChange = onForgetGroupByHostChange,
                                thumbContent = if (maintenance.forgetGroupByHost) {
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
                        },
                        content = { Text(text = stringResource(R.string.forget_group_by_host_title)) }
                    )
                    SegmentedListItem(
                        onClick = { onForgetGroupByTagsChange(!maintenance.forgetGroupByTags) },
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
                        verticalAlignment = Alignment.CenterVertically,
                        colors = expressiveListItemColors(),
                        leadingContent = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Label,
                                contentDescription = null,
                                tint = if (maintenance.forgetGroupByTags) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        },
                        supportingContent = {
                            Text(
                                text = stringResource(R.string.forget_group_by_tags_desc),
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = maintenance.forgetGroupByTags,
                                onCheckedChange = onForgetGroupByTagsChange,
                                thumbContent = if (maintenance.forgetGroupByTags) {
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
                        },
                        content = { Text(text = stringResource(R.string.forget_group_by_tags_title)) }
                    )
                }
            }
        }

        item(key = "dry_run_action", contentType = "dry_run_action") {
            FilledTonalButton(
                onClick = onOpenDryRun,
                modifier = Modifier.fillMaxWidth(),
                shapes = ButtonDefaults.shapes()
            ) {
                Icon(
                    imageVector = Icons.Outlined.Visibility,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.forget_dry_run_action))
            }
        }
    }

    if (showHostsSheet) {
        ForgetHostsBottomSheet(
            availableHosts = availableHosts,
            selectedHostSet = selectedHostSet,
            selectedCount = selectedHosts.size,
            forgetAllHosts = maintenance.forgetAllHosts,
            areRepoSnapshotsLoaded = areRepoSnapshotsLoaded,
            isLoadingHosts = isLoadingHosts,
            hostsError = hostsError,
            onToggleAllHosts = onToggleAllHosts,
            onToggleHost = onToggleHost,
            onAddHost = onAddHost,
            onRemoveHost = onRemoveHost,
            onRefreshHosts = onRefreshHosts,
            onDismissRequest = { showHostsSheet = false }
        )
    }

    if (showTagsSheet) {
        BackupTagPickerSheet(
            availableTags = availableTags,
            selectedTags = maintenance.forgetTags,
            onToggleTag = onToggleForgetTag,
            onCreateTag = onCreateForgetTag,
            onUpdateTagColor = onUpdateTagColor,
            onDeleteTag = onDeleteTag,
            onDismissRequest = { showTagsSheet = false },
            title = stringResource(R.string.forget_tags_picker_title)
        )
    }

    if (showGuideSheet) {
        ForgetGuideBottomSheet(
            onDismissRequest = { showGuideSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ForgetDryRunScreen(
    isRunning: Boolean,
    result: ForgetDryRunResult?,
    error: String?,
    snapshotsWithMetadata: List<SnapshotWithMetadata>,
    appInfoMap: Map<String, List<AppInfo>>,
    repoTagsByName: Map<String, BackupTag>,
    onRunDryRun: () -> Unit,
    onSnapshotClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    LaunchedEffect(Unit) {
        if (!isRunning && result == null && error == null) {
            onRunDryRun()
        }
    }

    val isRefreshing = isRunning && result != null
    val snapshotsById = remember(snapshotsWithMetadata) {
        snapshotsWithMetadata.associateBy { it.snapshotInfo.id }
    }
    val snapshotsByShortId = remember(snapshotsWithMetadata) {
        snapshotsWithMetadata.associateBy { it.snapshotInfo.id.take(8) }
    }
    val preparedGroups = remember(result) {
        result?.groups.orEmpty().map { group ->
            val userTags = BackupTagRules.filterUserTags(group.tags)
            val orderedRows = buildList(group.remove.size + group.keep.size) {
                group.remove.forEach { add(Triple(it, true, parseSnapshotTimeInstant(it.time) ?: java.time.Instant.MIN)) }
                group.keep.forEach { add(Triple(it, false, parseSnapshotTimeInstant(it.time) ?: java.time.Instant.MIN)) }
            }.sortedByDescending { it.third }.map { it.first to it.second }
            Triple(group, userTags, orderedRows)
        }
    }
    val fallbackColorArgb = MaterialTheme.colorScheme.outline.toArgb()

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxIconsPossible = remember(maxWidth) {
            val contentWidth = (maxWidth - 64.dp).coerceAtLeast(32.dp)
            val iconSize = 32.dp
            val spacing = 8.dp
            ((contentWidth + spacing) / (iconSize + spacing)).toInt().coerceAtLeast(1)
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                if (!isRunning) {
                    onRunDryRun()
                }
            },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 8.dp,
                    end = 16.dp,
                    bottom = 24.dp + contentPadding.calculateBottomPadding()
                )
            ) {
                when {
                    isRunning && result == null -> {
                        item(key = "dry_run_loading", contentType = "dry_run_loading") {
                            Box(
                                modifier = Modifier.fillParentMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    LoadingIndicator()
                                    Text(
                                        text = stringResource(R.string.forget_dry_run_running),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    error != null -> {
                        item(key = "dry_run_error", contentType = "dry_run_error") {
                            Column(
                                modifier = Modifier
                                    .fillParentMaxWidth()
                                    .padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ExpressiveCallout(
                                    icon = Icons.Outlined.WarningAmber,
                                    headline = error,
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                                FilledTonalButton(
                                    onClick = onRunDryRun,
                                    modifier = Modifier.fillMaxWidth(),
                                    shapes = ButtonDefaults.shapes()
                                ) {
                                    Text(stringResource(R.string.action_retry))
                                }
                            }
                        }
                    }

                    result == null || result.groups.isEmpty() -> {
                        item(key = "dry_run_empty", contentType = "dry_run_empty") {
                            Box(
                                modifier = Modifier.fillParentMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                ExpressiveEmptyState(
                                    icon = Icons.Outlined.History,
                                    title = stringResource(R.string.forget_dry_run_empty)
                                )
                            }
                        }
                    }

                    else -> {
                        item(key = "dry_run_summary", contentType = "dry_run_summary") {
                            val summaryText = if (result.totalRemove == 0) {
                                stringResource(R.string.forget_dry_run_no_removals, result.totalKeep)
                            } else {
                                stringResource(R.string.forget_dry_run_summary, result.totalKeep, result.totalRemove)
                            }
                            Text(
                                text = summaryText,
                                style = MaterialTheme.typography.bodyMediumEmphasized,
                                color = if (result.totalRemove > 0) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(bottom = 12.dp)
                            )
                        }

                        preparedGroups.forEachIndexed { groupIdx, (group, userTags, orderedRows) ->
                            item(key = "group_header_$groupIdx", contentType = "dry_run_header") {
                                val groupTitle = when {
                                    group.host.isNotBlank() && userTags.isNotEmpty() ->
                                        "${group.host} · ${userTags.joinToString(", ")}"
                                    group.host.isNotBlank() -> group.host
                                    userTags.isNotEmpty() -> userTags.joinToString(", ")
                                    group.tags.isNotEmpty() -> stringResource(R.string.forget_dry_run_group_untagged)
                                    else -> stringResource(R.string.forget_dry_run_group_all)
                                }
                                ExpressiveSectionHeader(
                                    title = groupTitle,
                                    modifier = if (groupIdx > 0) Modifier.padding(top = 12.dp) else Modifier
                                )
                            }

                            itemsIndexed(
                                items = orderedRows,
                                key = { idx, (snapshot, isRemove) ->
                                    "group_${groupIdx}_${if (isRemove) "rm" else "keep"}_${snapshot.id}_$idx"
                                },
                                contentType = { _, _ -> "dry_run_snapshot" }
                            ) { idx, (snapshot, isRemove) ->
                                val matched = snapshotsById[snapshot.id] ?: snapshotsByShortId[snapshot.shortId]
                                val effectiveSnapshotWithMetadata = matched ?: SnapshotWithMetadata(
                                    snapshotInfo = SnapshotInfo(
                                        id = snapshot.id,
                                        time = snapshot.time,
                                        paths = emptyList(),
                                        tags = snapshot.tags,
                                        hostname = snapshot.hostname ?: group.host.takeIf { it.isNotBlank() }
                                    ),
                                    metadata = null
                                )
                                val userTagColors = remember(
                                    effectiveSnapshotWithMetadata.snapshotInfo.tags,
                                    repoTagsByName,
                                    fallbackColorArgb
                                ) {
                                    BackupTagRules.filterUserTags(effectiveSnapshotWithMetadata.snapshotInfo.tags).map { tagName ->
                                        repoTagsByName[tagName]?.colorArgb ?: fallbackColorArgb
                                    }
                                }
                                val containerColor = if (isRemove) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                }
                                val contentColor = if (isRemove) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                                val secondaryColor = if (isRemove) {
                                    MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }

                                SnapshotItem(
                                    snapshotWithMetadata = effectiveSnapshotWithMetadata,
                                    apps = matched?.let { appInfoMap[it.snapshotInfo.id] },
                                    tagColors = userTagColors,
                                    maxIconsPossible = maxIconsPossible,
                                    onClick = { onSnapshotClick(matched?.snapshotInfo?.id ?: snapshot.id) },
                                    shapes = ListItemDefaults.segmentedShapes(index = idx, count = orderedRows.size),
                                    colors = expressiveListItemColors(
                                        containerColor = containerColor,
                                        contentColor = contentColor,
                                        supportingContentColor = secondaryColor
                                    ),
                                    modifier = Modifier
                                        .animateItem()
                                        .padding(bottom = if (idx < orderedRows.size - 1) ListItemDefaults.SegmentedGap else 0.dp),
                                    showMetadataStatusWhenMissing = matched != null,
                                    secondaryContentColor = secondaryColor,
                                    statusContent = {
                                        ForgetDryRunStatusRow(
                                            isRemove = isRemove,
                                            keepReasons = snapshot.keepReasons
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun parseSnapshotTimeInstant(time: String): java.time.Instant? =
    runCatching { java.time.OffsetDateTime.parse(time).toInstant() }.getOrNull()

internal fun formatForgetKeepReason(reason: String): String {
    val cleaned = reason.trim().removeSuffix(" snapshot").trim()
    if (cleaned.isEmpty()) return ""
    return cleaned.replaceFirstChar { it.uppercase() }
}

@Composable
private fun ForgetDryRunStatusRow(
    isRemove: Boolean,
    keepReasons: List<String>
) {
    val formattedReasons = remember(keepReasons) {
        keepReasons.mapNotNull { formatForgetKeepReason(it).takeIf(String::isNotEmpty) }.distinct()
    }
    val statusText = when {
        isRemove -> stringResource(R.string.forget_dry_run_status_remove)
        formattedReasons.isNotEmpty() -> stringResource(
            R.string.forget_dry_run_status_keep_with_reasons,
            formattedReasons.joinToString(", ")
        )
        else -> stringResource(R.string.forget_dry_run_status_keep)
    }
    val statusColor = if (isRemove) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.primary
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = if (isRemove) Icons.Outlined.DeleteOutline else Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint = statusColor,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelMedium,
            color = statusColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CheckConfigScreen(
    maintenance: io.github.hddq.restoid.model.MaintenanceConfig,
    onReadDataChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 24.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        )
    ) {
        item {
            TaskRow(
                title = stringResource(R.string.maintenance_read_all_data),
                subtitle = stringResource(R.string.run_tasks_check_read_all_data_description),
                icon = Icons.AutoMirrored.Outlined.ManageSearch,
                checked = maintenance.readData,
                onCheckedChange = onReadDataChange,
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
            )
        }
    }
}
