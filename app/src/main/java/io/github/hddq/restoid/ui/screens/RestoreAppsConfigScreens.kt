package io.github.hddq.restoid.ui.screens

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.ui.components.AppSearchBar
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.restore.RestoreAppFilter
import io.github.hddq.restoid.ui.restore.RestoreInstallFilter
import io.github.hddq.restoid.ui.restore.RestoreSelectionFilter
import io.github.hddq.restoid.ui.restore.RestoreTypes
import io.github.hddq.restoid.ui.restore.RestoreViewModel
import io.github.hddq.restoid.ui.restore.archivedAppAppliesTo
import io.github.hddq.restoid.ui.restore.effectiveForBackupDetail
import io.github.hddq.restoid.ui.restore.filterRestoreBackupDetails
import io.github.hddq.restoid.ui.shared.AppNameText
import io.github.hddq.restoid.ui.shared.KeystoreWarningCard
import io.github.hddq.restoid.ui.shared.SystemAppsWarningCard
import io.github.hddq.restoid.ui.shared.TaskRow
import io.github.hddq.restoid.ui.shared.filterBackupDetailsByQuery

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreAppsConfigScreen(
    viewModel: RestoreViewModel,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val hasShizuku = viewModel.shizukuAccessState.collectAsStateWithLifecycle().value == io.github.hddq.restoid.data.ShizukuAccessState.Granted

    var selectedAppPackageName by remember { mutableStateOf<String?>(null) }
    var showBulkRestoreTypesSheet by remember { mutableStateOf(false) }
    val searchState = rememberTextFieldState()
    val searchQuery = searchState.text.toString()
    val isSearching = searchQuery.isNotBlank()
    val isFiltering = uiState.appFilter.isActive
    val filteredByAppFilter = remember(uiState.backupDetails, uiState.appFilter, uiState.allowDowngrade) {
        filterRestoreBackupDetails(uiState.backupDetails, uiState.appFilter, uiState.allowDowngrade)
    }
    val displayedDetails = remember(filteredByAppFilter, searchQuery) {
        filterBackupDetailsByQuery(filteredByAppFilter, searchQuery)
    }
    val displayedSelectableDetails = remember(displayedDetails, uiState.allowDowngrade) {
        displayedDetails.filter { uiState.allowDowngrade || !it.isDowngrade }
    }
    val context = LocalContext.current
    val isAllSelected = remember(displayedSelectableDetails) {
        displayedSelectableDetails.isNotEmpty() && displayedSelectableDetails.all { it.appInfo.isSelected }
    }
    val canBulkEditRestoreTypes = remember(isFiltering, displayedSelectableDetails) {
        !isFiltering || displayedSelectableDetails.any { it.appInfo.isSelected }
    }
    val activeFilterPackageNames = remember(isFiltering, displayedDetails) {
        if (isFiltering) displayedDetails.mapTo(mutableSetOf()) { it.appInfo.packageName } else null
    }
    val showKeystoreWarning = remember(uiState.backupDetails, uiState.appRestoreTypes, uiState.restoreTypes, uiState.allowDowngrade) {
        uiState.backupDetails.any { detail ->
            val types = uiState.appRestoreTypes[detail.appInfo.packageName] ?: uiState.restoreTypes
            detail.appInfo.isSelected && (uiState.allowDowngrade || !detail.isDowngrade) &&
                detail.appInfo.keystoreWarning(types.data || types.deviceProtectedData, types.softwareKeys)
        }
    }
    val selectAllSubtitle = remember(displayedSelectableDetails, uiState.appRestoreTypes, uiState.restoreTypes, context, canBulkEditRestoreTypes) {
        if (canBulkEditRestoreTypes) {
            buildSelectedRestoreTypesSummary(displayedSelectableDetails, uiState.appRestoreTypes, uiState.restoreTypes, context)
        } else {
            null
        }
    }
    val showSearchBar = !uiState.isLoading && uiState.backupDetails.isNotEmpty()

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
            ActiveRestoreFilterChipsRow(
                filter = uiState.appFilter,
                onRemoveInstallFilter = { uiState.appFilter.install?.let(viewModel::toggleInstallFilter) },
                onRemoveSelectionFilter = { uiState.appFilter.selection?.let(viewModel::toggleSelectionFilter) },
                onRemoveDowngradesOnly = {
                    if (uiState.appFilter.downgradesOnly) viewModel.toggleDowngradesOnlyFilter()
                }
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = 88.dp + contentPadding.calculateBottomPadding(),
                top = if (showSearchBar) 4.dp else 8.dp
            ),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            if (!isSearching) {
                item(key = "options_section") {
                    Column(modifier = Modifier.padding(bottom = 14.dp)) {
                        ExpressiveSectionHeader(title = stringResource(R.string.restore_options_title))
                        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                            TaskRow(
                                title = stringResource(R.string.allow_downgrade),
                                icon = Icons.Outlined.History,
                                checked = uiState.allowDowngrade,
                                onCheckedChange = viewModel::setAllowDowngrade,
                                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2)
                            )
                            TaskRow(
                                title = stringResource(R.string.restore_install_source),
                                subtitle = stringResource(R.string.restore_install_source_subtitle),
                                icon = Icons.Outlined.Storefront,
                                checked = uiState.restoreInstallSource,
                                onCheckedChange = viewModel::setRestoreInstallSource,
                                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2)
                            )
                        }
                    }
                }
            }

            if (uiState.backupDetails.isEmpty() && !uiState.isLoading) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.no_app_data_found_in_snapshot),
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else if ((isSearching || isFiltering) && displayedDetails.isEmpty()) {
                item(key = "search_empty") {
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
                val totalAppRows = displayedDetails.size + indexOffset
                if (!isSearching) {
                    item(key = "keystore_warning") {
                        KeystoreWarningCard(visible = showKeystoreWarning)
                    }
                    item(key = "apps_header") {
                        ExpressiveSectionHeader(title = stringResource(R.string.apps_to_restore_title))
                    }
                    item(key = "apps_select_all") {
                        io.github.hddq.restoid.ui.shared.SelectAllListItem(
                            isChecked = isAllSelected,
                            subtitle = selectAllSubtitle,
                            onClick = if (canBulkEditRestoreTypes) {
                                { showBulkRestoreTypesSheet = true }
                            } else {
                                null
                            },
                            onToggle = { viewModel.toggleAllRestoreSelection(activeFilterPackageNames) },
                            shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalAppRows)
                        )
                    }
                }
                itemsIndexed(displayedDetails, key = { _, detail -> detail.appInfo.packageName }) { index, detail ->
                    RestoreAppListItem(
                        detail = detail,
                        allowDowngrade = uiState.allowDowngrade,
                        restoreTypes = uiState.appRestoreTypes[detail.appInfo.packageName] ?: uiState.restoreTypes,
                        onClick = { selectedAppPackageName = detail.appInfo.packageName },
                        onToggle = { viewModel.toggleRestoreAppSelection(detail.appInfo.packageName) },
                        shapes = ListItemDefaults.segmentedShapes(index = index + indexOffset, count = totalAppRows),
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }

    if (showBulkRestoreTypesSheet && canBulkEditRestoreTypes) {
        val bulkRestoreTypes = selectedBulkRestoreTypes(displayedSelectableDetails, uiState.appRestoreTypes, uiState.restoreTypes)
        RestoreTypesBottomSheet(
            title = stringResource(R.string.toggle_all),
            restoreTypes = bulkRestoreTypes,
            onRestoreTypesChange = { viewModel.setSelectedAppsRestoreTypes(it, activeFilterPackageNames) },
            onDismissRequest = { showBulkRestoreTypesSheet = false },
            hasRoot = hasRoot,
            hasShizuku = hasShizuku,
            apkAvailableInSnapshot = displayedSelectableDetails.any { it.appInfo.isSelected && it.hasApkBackup },
            isApkInstalledOnDevice = displayedSelectableDetails.any { it.appInfo.isSelected && it.isInstalled },
            canInstallArchived = displayedSelectableDetails.any { it.appInfo.isSelected && bulkRestoreTypes.archivedAppAppliesTo(it) }
        )
    }

    selectedAppPackageName?.let { packageName ->
        val detail = uiState.backupDetails.firstOrNull { it.appInfo.packageName == packageName }
        if (detail != null) {
            val appRestoreTypes = uiState.appRestoreTypes[packageName] ?: uiState.restoreTypes
            RestoreTypesBottomSheet(
                title = detail.appInfo.name,
                restoreTypes = appRestoreTypes,
                onRestoreTypesChange = { viewModel.setAppRestoreTypes(packageName, it) },
                onDismissRequest = { selectedAppPackageName = null },
                hasRoot = hasRoot,
                hasShizuku = hasShizuku,
                apkAvailableInSnapshot = detail.hasApkBackup,
                isApkInstalledOnDevice = detail.isInstalled,
                canInstallArchived = appRestoreTypes.archivedAppAppliesTo(detail)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreSystemAppsConfigScreen(
    viewModel: RestoreViewModel,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val hasShizuku = viewModel.shizukuAccessState.collectAsStateWithLifecycle().value == io.github.hddq.restoid.data.ShizukuAccessState.Granted

    var selectedAppPackageName by remember { mutableStateOf<String?>(null) }
    var showBulkRestoreTypesSheet by remember { mutableStateOf(false) }
    val searchState = rememberTextFieldState()
    val searchQuery = searchState.text.toString()
    val isSearching = searchQuery.isNotBlank()
    val isFiltering = uiState.systemAppFilter.isActive
    val filteredByAppFilter = remember(uiState.systemAppBackupDetails, uiState.systemAppFilter) {
        filterRestoreBackupDetails(uiState.systemAppBackupDetails, uiState.systemAppFilter, allowDowngrade = true)
    }
    val displayedDetails = remember(filteredByAppFilter, searchQuery) {
        filterBackupDetailsByQuery(filteredByAppFilter, searchQuery)
    }
    val displayedSelectableDetails = remember(displayedDetails) {
        displayedDetails.filter { it.isInstalled }
    }
    val context = LocalContext.current
    val isAllSelected = remember(displayedSelectableDetails) {
        displayedSelectableDetails.isNotEmpty() && displayedSelectableDetails.all { it.appInfo.isSelected }
    }
    val canBulkEditRestoreTypes = remember(isFiltering, displayedSelectableDetails) {
        displayedSelectableDetails.isNotEmpty() &&
            (!isFiltering || displayedSelectableDetails.any { it.appInfo.isSelected })
    }
    val activeFilterPackageNames = remember(isFiltering, displayedDetails) {
        if (isFiltering) displayedDetails.mapTo(mutableSetOf()) { it.appInfo.packageName } else null
    }
    val showKeystoreWarning = remember(uiState.systemAppBackupDetails, uiState.systemAppRestoreTypes, uiState.systemAppsRestoreTypes) {
        uiState.systemAppBackupDetails.any { detail ->
            val types = uiState.systemAppRestoreTypes[detail.appInfo.packageName] ?: uiState.systemAppsRestoreTypes
            detail.appInfo.isSelected && detail.isInstalled &&
                detail.appInfo.keystoreWarning(types.data || types.deviceProtectedData, types.softwareKeys)
        }
    }
    val selectAllSubtitle = remember(displayedSelectableDetails, uiState.systemAppRestoreTypes, uiState.systemAppsRestoreTypes, context, canBulkEditRestoreTypes) {
        if (canBulkEditRestoreTypes) {
            buildSelectedRestoreTypesSummary(
                displayedSelectableDetails,
                uiState.systemAppRestoreTypes,
                uiState.systemAppsRestoreTypes,
                context
            )
        } else {
            null
        }
    }
    val showSearchBar = !uiState.isLoading && uiState.systemAppBackupDetails.isNotEmpty()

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
            ActiveRestoreFilterChipsRow(
                filter = uiState.systemAppFilter,
                onRemoveInstallFilter = { uiState.systemAppFilter.install?.let(viewModel::toggleSystemAppInstallFilter) },
                onRemoveSelectionFilter = { uiState.systemAppFilter.selection?.let(viewModel::toggleSystemAppSelectionFilter) },
                onRemoveDowngradesOnly = {}
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = 88.dp + contentPadding.calculateBottomPadding(),
                top = if (showSearchBar) 4.dp else 8.dp
            ),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            if (!isSearching) {
                item(key = "system_apps_warning") {
                    SystemAppsWarningCard()
                }
            }

            if (uiState.systemAppBackupDetails.isEmpty() && !uiState.isLoading) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.no_app_data_found_in_snapshot),
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else if ((isSearching || isFiltering) && displayedDetails.isEmpty()) {
                item(key = "search_empty") {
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
                val totalAppRows = displayedDetails.size + indexOffset
                if (!isSearching) {
                    item(key = "keystore_warning") {
                        KeystoreWarningCard(visible = showKeystoreWarning)
                    }
                    item(key = "apps_header") {
                        ExpressiveSectionHeader(title = stringResource(R.string.system_apps_to_restore_title))
                    }
                    item(key = "apps_select_all") {
                        io.github.hddq.restoid.ui.shared.SelectAllListItem(
                            isChecked = isAllSelected,
                            subtitle = selectAllSubtitle,
                            onClick = if (canBulkEditRestoreTypes) {
                                { showBulkRestoreTypesSheet = true }
                            } else {
                                null
                            },
                            onToggle = { viewModel.toggleAllRestoreSystemAppsSelection(activeFilterPackageNames) },
                            shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalAppRows)
                        )
                    }
                }
                itemsIndexed(displayedDetails, key = { _, detail -> detail.appInfo.packageName }) { index, detail ->
                    RestoreAppListItem(
                        detail = detail,
                        allowDowngrade = true,
                        restoreTypes = (uiState.systemAppRestoreTypes[detail.appInfo.packageName] ?: uiState.systemAppsRestoreTypes).forSystemApp(),
                        onClick = { selectedAppPackageName = detail.appInfo.packageName },
                        onToggle = { viewModel.toggleRestoreSystemAppSelection(detail.appInfo.packageName) },
                        shapes = ListItemDefaults.segmentedShapes(index = index + indexOffset, count = totalAppRows),
                        requireInstalled = true,
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }

    if (showBulkRestoreTypesSheet && canBulkEditRestoreTypes) {
        RestoreTypesBottomSheet(
            title = stringResource(R.string.toggle_all),
            restoreTypes = selectedBulkRestoreTypes(
                displayedSelectableDetails,
                uiState.systemAppRestoreTypes,
                uiState.systemAppsRestoreTypes
            ).forSystemApp(),
            onRestoreTypesChange = { viewModel.setSelectedSystemAppsRestoreTypes(it, activeFilterPackageNames) },
            onDismissRequest = { showBulkRestoreTypesSheet = false },
            hasRoot = hasRoot,
            hasShizuku = hasShizuku,
            isSystemApp = true
        )
    }

    selectedAppPackageName?.let { packageName ->
        val detail = uiState.systemAppBackupDetails.firstOrNull { it.appInfo.packageName == packageName }
        if (detail != null) {
            RestoreTypesBottomSheet(
                title = detail.appInfo.name,
                restoreTypes = (uiState.systemAppRestoreTypes[packageName] ?: uiState.systemAppsRestoreTypes).forSystemApp(),
                onRestoreTypesChange = { viewModel.setSystemAppRestoreTypes(packageName, it) },
                onDismissRequest = { selectedAppPackageName = null },
                hasRoot = hasRoot,
                hasShizuku = hasShizuku,
                isSystemApp = true
            )
        }
    }
}

private class LastRestoreFilterRef<T>(var value: T)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActiveRestoreFilterChipsRow(
    filter: RestoreAppFilter,
    onRemoveInstallFilter: () -> Unit,
    onRemoveSelectionFilter: () -> Unit,
    onRemoveDowngradesOnly: () -> Unit
) {
    val motionScheme = MaterialTheme.motionScheme
    val lastActiveFilterRef = remember { LastRestoreFilterRef(filter) }
    if (filter.isActive) {
        lastActiveFilterRef.value = filter
    }
    val displayedFilter = if (filter.isActive) filter else lastActiveFilterRef.value

    val lastInstallFilterRef = remember { LastRestoreFilterRef(displayedFilter.install) }
    if (displayedFilter.install != null) {
        lastInstallFilterRef.value = displayedFilter.install
    }
    val lastSelectionFilterRef = remember { LastRestoreFilterRef(displayedFilter.selection) }
    if (displayedFilter.selection != null) {
        lastSelectionFilterRef.value = displayedFilter.selection
    }
    val lastInstallFilter = lastInstallFilterRef.value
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
        visible = filter.isActive,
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
                visible = displayedFilter.install != null,
                enter = chipEnter,
                exit = chipExit
            ) {
                lastInstallFilter?.let { install ->
                    ActiveFilterChip(
                        label = stringResource(
                            when (install) {
                                RestoreInstallFilter.NOT_INSTALLED -> R.string.filter_not_installed
                                RestoreInstallFilter.INSTALLED -> R.string.filter_installed
                            }
                        ),
                        onRemove = onRemoveInstallFilter,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            }
            AnimatedVisibility(
                visible = displayedFilter.selection != null,
                enter = chipEnter,
                exit = chipExit
            ) {
                lastSelectionFilter?.let { selection ->
                    ActiveFilterChip(
                        label = stringResource(
                            when (selection) {
                                RestoreSelectionFilter.SELECTED -> R.string.filter_selected
                                RestoreSelectionFilter.NOT_SELECTED -> R.string.filter_not_selected
                            }
                        ),
                        onRemove = onRemoveSelectionFilter,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            }
            AnimatedVisibility(
                visible = displayedFilter.downgradesOnly,
                enter = chipEnter,
                exit = chipExit
            ) {
                ActiveFilterChip(
                    label = stringResource(R.string.filter_downgrades),
                    onRemove = onRemoveDowngradesOnly,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActiveFilterChip(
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreAppListItem(
    detail: BackupDetail,
    allowDowngrade: Boolean,
    restoreTypes: RestoreTypes,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier,
    requireInstalled: Boolean = false
) {
    val app = detail.appInfo
    val isEnabled = (allowDowngrade || !detail.isDowngrade) && (!requireInstalled || detail.isInstalled)
    val context = LocalContext.current
    val sizeText = remember(detail.detailedSizes, detail.backupSize, restoreTypes, context) {
        val restoreSize = restoreSizeBytes(detail, restoreTypes)
        if (restoreSize > 0L) Formatter.formatShortFileSize(context, restoreSize) else null
    }
    val typesSummaryText = remember(
        detail.isSystemApp,
        detail.hasApkBackup,
        detail.isInstalled,
        restoreTypes,
        requireInstalled,
        context
    ) {
        if (requireInstalled && !detail.isInstalled) {
            context.getString(R.string.restore_system_apps_not_installed_hint)
        } else {
            val effectiveTypes = if (detail.isSystemApp) restoreTypes else restoreTypes.effectiveForBackupDetail(detail)
            buildRestoreTypesSummary(effectiveTypes, context)
        }
    }

    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        modifier = modifier,
        enabled = isEnabled,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            AsyncImage(
                model = app.icon,
                contentDescription = app.name,
                alpha = if (isEnabled) 1f else 0.38f,
                modifier = Modifier.size(48.dp)
            )
        },
        supportingContent = {
            Column {
                val versionColor = if (detail.isDowngrade) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                val backupVersion = detail.versionName ?: stringResource(R.string.not_available)
                val versionText = when {
                    !detail.isInstalled -> backupVersion
                    detail.versionCode != app.versionCode ->
                        stringResource(R.string.restore_version_change, app.versionName, backupVersion)
                    else -> null
                }

                if (sizeText != null || versionText != null) {
                    Text(
                        text = buildAnnotatedString {
                            sizeText?.let { append(it) }
                            if (sizeText != null && versionText != null) append(" • ")
                            versionText?.let {
                                withStyle(SpanStyle(color = if (isEnabled) versionColor else versionColor.copy(alpha = 0.38f))) {
                                    append(it)
                                }
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = typesSummaryText,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
                        .background(
                            if (isEnabled) {
                                MaterialTheme.colorScheme.outlineVariant
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f)
                            }
                        )
                )
                Spacer(Modifier.width(16.dp))
                Switch(
                    checked = app.isSelected,
                    onCheckedChange = { onToggle() },
                    enabled = isEnabled,
                    thumbContent = if (app.isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        }
                    } else {
                        null
                    }
                )
            }
        },
        content = {
            AppNameText(
                name = app.name,
                showKeystoreWarning = app.keystoreWarning(restoreTypes.data || restoreTypes.deviceProtectedData, restoreTypes.softwareKeys),
                enabled = isEnabled,
                showSoftwareKeys = app.softwareKeysBackedUp(restoreTypes.data || restoreTypes.deviceProtectedData, restoreTypes.softwareKeys)
            )
        }
    )
}
