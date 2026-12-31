@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.shared

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.components.AppSearchBar
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader

private fun appDataRoots(
    packageName: String,
    userId: Int,
    context: android.content.Context
): List<io.github.hddq.restoid.util.StorageVolumeItem> = listOf(
    io.github.hddq.restoid.util.StorageVolumeItem(
        path = "/data/user/$userId/$packageName",
        name = context.getString(R.string.backup_type_data),
        isPrimary = false
    ),
    io.github.hddq.restoid.util.StorageVolumeItem(
        path = "/data/user_de/$userId/$packageName",
        name = context.getString(R.string.backup_type_device_protected_data),
        isPrimary = false
    ),
    io.github.hddq.restoid.util.StorageVolumeItem(
        path = "/storage/emulated/$userId/Android/data/$packageName",
        name = context.getString(R.string.backup_type_external_data),
        isPrimary = false
    ),
    io.github.hddq.restoid.util.StorageVolumeItem(
        path = "/storage/emulated/$userId/Android/obb/$packageName",
        name = context.getString(R.string.backup_type_obb_data),
        isPrimary = false
    ),
    io.github.hddq.restoid.util.StorageVolumeItem(
        path = "/storage/emulated/$userId/Android/media/$packageName",
        name = context.getString(R.string.backup_type_media_data),
        isPrimary = false
    )
)

private data class BulkBackupTypesSheetScope(
    val targetPackageNames: Set<String>?
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackupConfigScreen(
    isLoadingApps: Boolean,
    apps: List<AppInfo>,
    appBackupTypes: Map<String, BackupTypes>,
    backupTypes: BackupTypes,
    onRefreshApps: () -> Unit,
    onToggleAllApps: (Set<String>?) -> Unit,
    onToggleAppSelection: (String) -> Unit,
    onSetSelectedAppsBackupTypes: (BackupTypes, Set<String>?) -> Unit,
    onSetAppBackupTypes: (String, BackupTypes) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    selectAllApps: Boolean = false,
    onSetSelectAllApps: (Boolean) -> Unit = {},
    appExcludedPaths: Map<String, List<io.github.hddq.restoid.model.CustomDirectory>> = emptyMap(),
    onAddAppExcludedPath: (String, String) -> Unit = { _, _ -> },
    onToggleAppExcludedPath: (String, String) -> Unit = { _, _ -> },
    onRemoveAppExcludedPath: (String, String) -> Unit = { _, _ -> },
    appFilter: BackupAppFilter = BackupAppFilter(),
    onToggleSelectionFilter: (BackupSelectionFilter) -> Unit = {},
    onToggleCustomSettingsOnly: () -> Unit = {},
    hasRoot: Boolean = true,
    hasShizuku: Boolean = false,
    isSystemAppsMode: Boolean = false,
    showAllSystemPackages: Boolean = false,
    onToggleShowAllSystemPackages: () -> Unit = {}
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var selectedAppPackageName by remember { mutableStateOf<String?>(null) }
    var excludePickerApp by remember { mutableStateOf<AppInfo?>(null) }
    var bulkBackupTypesSheetScope by remember { mutableStateOf<BulkBackupTypesSheetScope?>(null) }
    val searchState = rememberTextFieldState()
    val searchQuery = searchState.text.toString()
    val isSearching = searchQuery.isNotBlank()
    val isFiltering = appFilter.isActive
    val context = LocalContext.current
    val currentUserId = remember { io.github.hddq.restoid.util.DeviceUtils.currentUserId() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshApps()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val filteredByAppFilter = remember(apps, appFilter, appBackupTypes, backupTypes, appExcludedPaths) {
        filterBackupApps(
            apps = apps,
            filter = appFilter,
            appBackupTypes = appBackupTypes,
            defaultBackupTypes = backupTypes,
            appExcludedPaths = appExcludedPaths
        )
    }
    val displayedApps = remember(filteredByAppFilter, searchQuery) {
        filterAppsByQuery(filteredByAppFilter, searchQuery)
    }
    val isAllSelected = remember(displayedApps) {
        displayedApps.isNotEmpty() && displayedApps.all { it.isSelected }
    }
    val canBulkEditBackupTypes = remember(isFiltering, displayedApps) {
        !isFiltering || displayedApps.any { it.isSelected }
    }
    val showKeystoreWarning = remember(apps, appBackupTypes, backupTypes) {
        apps.any {
            it.isSelected && (appBackupTypes[it.packageName] ?: backupTypes).let { types ->
                it.keystoreWarning(types.includesKeystoreData(), types.softwareKeys)
            }
        }
    }
    val activeFilterPackageNames = remember(isFiltering, displayedApps) {
        if (isFiltering) displayedApps.mapTo(mutableSetOf()) { it.packageName } else null
    }
    val selectAllSubtitle = remember(displayedApps, appBackupTypes, backupTypes, context, canBulkEditBackupTypes) {
        if (canBulkEditBackupTypes) {
            buildSelectedBackupTypesSummary(displayedApps, appBackupTypes, backupTypes, context)
        } else {
            null
        }
    }
    val defaultBackupTypesSummary = remember(backupTypes, context) {
        buildBackupTypesSummary(backupTypes, context)
    }
    val showSearchBar = !isLoadingApps && apps.isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        if (showSearchBar) {
            AppSearchBar(
                state = searchState,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            ActiveBackupFilterChipsRow(
                filter = appFilter,
                onRemoveSelectionFilter = { appFilter.selection?.let(onToggleSelectionFilter) },
                onRemoveCustomSettingsOnly = {
                    if (appFilter.customSettingsOnly) onToggleCustomSettingsOnly()
                },
                showAllSystemPackages = isSystemAppsMode && showAllSystemPackages,
                onRemoveShowAllSystemPackages = onToggleShowAllSystemPackages
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = 24.dp + contentPadding.calculateBottomPadding(),
                top = if (showSearchBar) 4.dp else 8.dp
            ),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            if (isLoadingApps) {
                item(key = "loading", contentType = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LoadingIndicator()
                    }
                }
            } else if ((isSearching || isFiltering) && displayedApps.isEmpty()) {
                item(key = "search_empty", contentType = "search_empty") {
                    ExpressiveEmptyState(
                        icon = Icons.Outlined.SearchOff,
                        title = stringResource(R.string.search_apps_empty),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp)
                    )
                }
            } else {
                val indexOffset = if (isSearching) 0 else 1
                val totalRows = displayedApps.size + indexOffset
                if (!isSearching) {
                    if (isSystemAppsMode) {
                        item(key = "system_apps_warning", contentType = "system_apps_warning") {
                            SystemAppsWarningCard()
                        }
                    }
                    item(key = "keystore_warning", contentType = "keystore_warning") {
                        KeystoreWarningCard(visible = showKeystoreWarning)
                    }
                    if (!isSystemAppsMode) {
                        item(key = "include_new_apps", contentType = "include_new_apps") {
                            TaskRow(
                                title = stringResource(R.string.backup_include_new_apps_title),
                                subtitle = stringResource(R.string.backup_include_new_apps_subtitle),
                                icon = Icons.Outlined.InstallMobile,
                                checked = selectAllApps,
                                onCheckedChange = onSetSelectAllApps,
                                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                                modifier = Modifier.padding(bottom = 14.dp)
                            )
                        }
                    }
                    item(key = "header", contentType = "header") {
                        ExpressiveSectionHeader(
                            title = stringResource(
                                if (isSystemAppsMode) R.string.run_tasks_system_apps else R.string.apps_title
                            )
                        )
                    }
                    item(key = "select_all", contentType = "select_all") {
                        SelectAllListItem(
                            isChecked = isAllSelected,
                            subtitle = selectAllSubtitle,
                            onClick = if (canBulkEditBackupTypes) {
                                {
                                    bulkBackupTypesSheetScope = BulkBackupTypesSheetScope(
                                        targetPackageNames = if (isFiltering) {
                                            displayedApps.filter { it.isSelected }.mapTo(mutableSetOf()) { it.packageName }
                                        } else {
                                            null
                                        }
                                    )
                                }
                            } else {
                                null
                            },
                            onToggle = { onToggleAllApps(activeFilterPackageNames) },
                            shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalRows)
                        )
                    }
                }
                itemsIndexed(
                    items = displayedApps,
                    key = { _, app -> app.packageName },
                    contentType = { _, _ -> "app_item" }
                ) { index, app ->
                    val currentAppBackupTypes = appBackupTypes[app.packageName] ?: backupTypes
                    val baseSubtitle = if (currentAppBackupTypes == backupTypes) {
                        defaultBackupTypesSummary
                    } else {
                        remember(currentAppBackupTypes, context) {
                            buildBackupTypesSummary(currentAppBackupTypes, context)
                        }
                    }
                    val activeAppExclusionsCount = appExcludedPaths[app.packageName].orEmpty().count { it.isSelected }
                    val itemSubtitle = if (activeAppExclusionsCount > 0) {
                        "$baseSubtitle · ${context.getString(R.string.backup_app_excluded_count, activeAppExclusionsCount)}"
                    } else {
                        baseSubtitle
                    }
                    AppListItem(
                        app = app,
                        subtitle = itemSubtitle,
                        showKeystoreWarning = app.keystoreWarning(currentAppBackupTypes.includesKeystoreData(), currentAppBackupTypes.softwareKeys),
                        showSoftwareKeys = app.softwareKeysBackedUp(currentAppBackupTypes.includesKeystoreData(), currentAppBackupTypes.softwareKeys),
                        onClick = { selectedAppPackageName = app.packageName },
                        onToggle = { onToggleAppSelection(app.packageName) },
                        shapes = ListItemDefaults.segmentedShapes(index = index + indexOffset, count = totalRows),
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }

    bulkBackupTypesSheetScope?.let { scope ->
        val sheetApps = if (scope.targetPackageNames == null) {
            apps
        } else {
            apps.filter { it.packageName in scope.targetPackageNames }
        }
        BackupTypesBottomSheet(
            title = stringResource(R.string.backup_types_for_selected_apps),
            backupTypes = selectedBulkBackupTypes(sheetApps, appBackupTypes, backupTypes),
            onBackupTypesChange = { onSetSelectedAppsBackupTypes(it, scope.targetPackageNames) },
            onDismissRequest = { bulkBackupTypesSheetScope = null },
            hasRoot = hasRoot,
            hasShizuku = hasShizuku,
            isSystemApp = isSystemAppsMode
        )
    }

    selectedAppPackageName?.let { packageName ->
        val app = apps.firstOrNull { it.packageName == packageName }
        if (app != null) {
            BackupTypesBottomSheet(
                title = app.name,
                backupTypes = appBackupTypes[packageName] ?: backupTypes,
                onBackupTypesChange = { onSetAppBackupTypes(packageName, it) },
                onDismissRequest = { selectedAppPackageName = null },
                hasRoot = hasRoot,
                hasShizuku = hasShizuku,
                isSystemApp = isSystemAppsMode,
                appExclusions = appExcludedPaths[packageName].orEmpty(),
                onAddExclusion = { excludePickerApp = app },
                onToggleExclusion = { uri -> onToggleAppExcludedPath(packageName, uri) },
                onRemoveExclusion = { uri -> onRemoveAppExcludedPath(packageName, uri) }
            )
        }
    }

    excludePickerApp?.let { app ->
        val roots = remember(app.packageName, currentUserId, context) {
            appDataRoots(app.packageName, currentUserId, context)
        }
        io.github.hddq.restoid.ui.components.FolderPickerSheet(
            allowSystemPaths = true,
            allowFiles = true,
            customRoots = roots,
            onSelectPath = { selectedPath ->
                excludePickerApp = null
                onAddAppExcludedPath(app.packageName, selectedPath)
            },
            onDismissRequest = { excludePickerApp = null }
        )
    }
}

private class LastBackupFilterRef<T>(var value: T)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActiveBackupFilterChipsRow(
    filter: BackupAppFilter,
    onRemoveSelectionFilter: () -> Unit,
    onRemoveCustomSettingsOnly: () -> Unit,
    showAllSystemPackages: Boolean = false,
    onRemoveShowAllSystemPackages: () -> Unit = {}
) {
    val motionScheme = MaterialTheme.motionScheme
    val isAnyActive = filter.isActive || showAllSystemPackages
    val lastActiveFilterRef = remember { LastBackupFilterRef(filter) }
    if (filter.isActive) {
        lastActiveFilterRef.value = filter
    }
    val displayedFilter = if (filter.isActive) filter else lastActiveFilterRef.value

    val lastSelectionFilterRef = remember { LastBackupFilterRef(displayedFilter.selection) }
    if (displayedFilter.selection != null) {
        lastSelectionFilterRef.value = displayedFilter.selection
    }
    val lastSelectionFilter = lastSelectionFilterRef.value

    val chipEnter = expandHorizontally(
        animationSpec = motionScheme.fastSpatialSpec(),
        expandFrom = Alignment.Start
    ) + scaleIn(
        initialScale = 0.85f,
        animationSpec = motionScheme.fastSpatialSpec()
    ) + fadeIn(
        animationSpec = motionScheme.fastEffectsSpec()
    )
    val chipExit = shrinkHorizontally(
        animationSpec = motionScheme.fastSpatialSpec(),
        shrinkTowards = Alignment.Start
    ) + scaleOut(
        targetScale = 0.85f,
        animationSpec = motionScheme.fastSpatialSpec()
    ) + fadeOut(
        animationSpec = motionScheme.fastEffectsSpec()
    )

    AnimatedVisibility(
        visible = isAnyActive,
        enter = expandVertically(animationSpec = motionScheme.fastSpatialSpec()) +
            fadeIn(animationSpec = motionScheme.fastEffectsSpec()),
        exit = shrinkVertically(animationSpec = motionScheme.fastSpatialSpec()) +
            fadeOut(animationSpec = motionScheme.fastEffectsSpec())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = filter.selection != null,
                enter = chipEnter,
                exit = chipExit
            ) {
                lastSelectionFilter?.let { selection ->
                    ActiveBackupFilterChip(
                        label = stringResource(
                            when (selection) {
                                BackupSelectionFilter.SELECTED -> R.string.filter_selected
                                BackupSelectionFilter.NOT_SELECTED -> R.string.filter_not_selected
                            }
                        ),
                        onRemove = onRemoveSelectionFilter,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            }
            AnimatedVisibility(
                visible = filter.customSettingsOnly,
                enter = chipEnter,
                exit = chipExit
            ) {
                ActiveBackupFilterChip(
                    label = stringResource(R.string.filter_custom_settings),
                    onRemove = onRemoveCustomSettingsOnly,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            AnimatedVisibility(
                visible = showAllSystemPackages,
                enter = chipEnter,
                exit = chipExit
            ) {
                ActiveBackupFilterChip(
                    label = stringResource(R.string.filter_show_all_system_packages),
                    onRemove = onRemoveShowAllSystemPackages,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActiveBackupFilterChip(
    label: String,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = true,
        onClick = onRemove,
        modifier = modifier,
        label = { Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        shapes = FilterChipDefaults.shapes(
            shape = RoundedCornerShape(16.dp),
            selectedShape = RoundedCornerShape(10.dp),
            pressedShape = RoundedCornerShape(8.dp)
        ),
        trailingIcon = {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.cd_remove_filter),
                modifier = Modifier.size(FilterChipDefaults.IconSize)
            )
        }
    )
}
