package io.github.hddq.restoid.ui.screens

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.FolderPickerSheet
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.restore.RestoreViewModel
import io.github.hddq.restoid.ui.shared.TaskRow
import io.github.hddq.restoid.work.resolveCustomDirectoryRestoreTarget

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreCustomDirectoriesConfigScreen(
    viewModel: RestoreViewModel,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val customDirectoriesList = remember(uiState.customDirectories) {
        uiState.customDirectories.toList()
    }
    val isAllCustomDirsSelected = remember(customDirectoriesList) {
        customDirectoriesList.all { it.second }
    }
    val bulkDestinationsSubtitle = remember(customDirectoriesList, uiState.customDirectoryDestinations, context) {
        buildSelectedCustomDestinationsSummary(
            customDirectoriesList = customDirectoriesList,
            destinations = uiState.customDirectoryDestinations,
            context = context
        )
    }

    var editingDestinationPath by rememberSaveable { mutableStateOf<String?>(null) }
    var editingBulkDestination by rememberSaveable { mutableStateOf(false) }
    var showFolderPicker by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 88.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        if (customDirectoriesList.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.run_tasks_custom_directories_subtitle_none),
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            val totalRows = customDirectoriesList.size + 1
            item(key = "preserve_full_path", contentType = "preserve_full_path") {
                TaskRow(
                    title = stringResource(R.string.restore_destination_preserve_full_path),
                    subtitle = stringResource(R.string.restore_destination_preserve_full_path_desc),
                    icon = Icons.Outlined.AccountTree,
                    checked = uiState.preserveCustomDirectoryPaths,
                    onCheckedChange = viewModel::setPreserveCustomDirectoryPaths,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                    modifier = Modifier.padding(bottom = 14.dp)
                )
            }
            item(key = "select_all_custom_dirs", contentType = "select_all") {
                io.github.hddq.restoid.ui.shared.SelectAllListItem(
                    isChecked = isAllCustomDirsSelected,
                    subtitle = bulkDestinationsSubtitle,
                    onClick = {
                        editingDestinationPath = null
                        editingBulkDestination = true
                    },
                    onToggle = viewModel::toggleAllCustomDirectoriesSelection,
                    iconSize = 24.dp,
                    iconPadding = 0.dp,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalRows)
                )
            }
            itemsIndexed(
                items = customDirectoriesList,
                key = { _, (path, _) -> path },
                contentType = { _, _ -> "custom_dir" }
            ) { index, (path, isSelected) ->
                RestoreCustomDirListItem(
                    path = path,
                    savedIsDirectory = uiState.customDirectoryMetadata[path]?.isDirectory,
                    size = uiState.customDirectoryMetadata[path]?.size,
                    destinationParent = uiState.customDirectoryDestinations[path],
                    preserveFullPath = uiState.preserveCustomDirectoryPaths,
                    isSelected = isSelected,
                    onClick = {
                        editingBulkDestination = false
                        editingDestinationPath = path
                    },
                    onToggle = { viewModel.toggleCustomDirectory(path) },
                    shapes = ListItemDefaults.segmentedShapes(index = index + 1, count = totalRows)
                )
            }
        }
    }

    val activeEditingPath = editingDestinationPath
    if ((editingBulkDestination || activeEditingPath != null) && !showFolderPicker) {
        val selectedPaths = customDirectoriesList.filter { it.second }.map { it.first }
        val distinctSelectedDestinations = selectedPaths
            .map { uiState.customDirectoryDestinations[it] }
            .distinct()
        val isMixedBulk = editingBulkDestination && distinctSelectedDestinations.size > 1
        val currentDestination = if (editingBulkDestination) {
            distinctSelectedDestinations.singleOrNull()
        } else {
            activeEditingPath?.let { uiState.customDirectoryDestinations[it] }
        }
        val title = if (editingBulkDestination) {
            stringResource(R.string.toggle_all)
        } else {
            activeEditingPath?.substringAfterLast("/")?.ifEmpty { activeEditingPath }.orEmpty()
        }
        val originalDescription = if (editingBulkDestination) {
            stringResource(R.string.restore_destination_original_bulk_desc)
        } else {
            activeEditingPath.orEmpty()
        }

        RestoreDestinationBottomSheet(
            title = title,
            originalDescription = originalDescription,
            currentDestination = currentDestination,
            isMixed = isMixedBulk,
            onSelectOriginal = {
                if (editingBulkDestination) {
                    viewModel.setSelectedCustomDirectoriesDestination(null)
                } else if (activeEditingPath != null) {
                    viewModel.setCustomDirectoryDestination(activeEditingPath, null)
                }
                editingBulkDestination = false
                editingDestinationPath = null
            },
            onSelectCustom = { showFolderPicker = true },
            onDismissRequest = {
                editingBulkDestination = false
                editingDestinationPath = null
            }
        )
    }

    if (showFolderPicker) {
        val initialPickerPath = if (editingBulkDestination) {
            customDirectoriesList
                .filter { it.second }
                .map { uiState.customDirectoryDestinations[it.first] }
                .distinct()
                .singleOrNull()
        } else {
            activeEditingPath?.let { path ->
                uiState.customDirectoryDestinations[path] ?: java.io.File(path).parent
            }
        }
        FolderPickerSheet(
            initialPath = initialPickerPath,
            allowSystemPaths = hasRoot,
            allowFiles = false,
            onSelectPath = { pickedPath ->
                if (editingBulkDestination) {
                    viewModel.setSelectedCustomDirectoriesDestination(pickedPath)
                } else if (activeEditingPath != null) {
                    viewModel.setCustomDirectoryDestination(activeEditingPath, pickedPath)
                }
                showFolderPicker = false
                editingBulkDestination = false
                editingDestinationPath = null
            },
            onDismissRequest = { showFolderPicker = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreDestinationBottomSheet(
    title: String,
    originalDescription: String,
    currentDestination: String?,
    isMixed: Boolean,
    onSelectOriginal: () -> Unit,
    onSelectCustom: () -> Unit,
    onDismissRequest: () -> Unit
) {
    val isOriginalSelected = !isMixed && currentDestination == null
    val isCustomSelected = !isMixed && currentDestination != null

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = Modifier.statusBarsPadding(),
        contentWindowInsets = {
            WindowInsets.safeDrawing
                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                .union(WindowInsets(bottom = 12.dp))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            ExpressiveCardGroup {
                SegmentedListItem(
                    onClick = onSelectOriginal,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
                    verticalAlignment = Alignment.CenterVertically,
                    colors = expressiveListItemColors(),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = null,
                            tint = if (isOriginalSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    supportingContent = {
                        Text(
                            text = originalDescription,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.StartEllipsis
                        )
                    },
                    trailingContent = {
                        RadioButton(selected = isOriginalSelected, onClick = null)
                    },
                    content = { Text(text = stringResource(R.string.restore_destination_original)) }
                )
                SegmentedListItem(
                    onClick = onSelectCustom,
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
                    verticalAlignment = Alignment.CenterVertically,
                    colors = expressiveListItemColors(),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = if (isCustomSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    supportingContent = {
                        Text(
                            text = when {
                                isMixed -> stringResource(R.string.backup_types_mixed)
                                currentDestination != null -> currentDestination
                                else -> stringResource(R.string.restore_destination_custom_desc)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.StartEllipsis
                        )
                    },
                    trailingContent = {
                        RadioButton(selected = isCustomSelected, onClick = null)
                    },
                    content = { Text(text = stringResource(R.string.restore_destination_custom)) }
                )
            }
        }
    }
}

private fun buildSelectedCustomDestinationsSummary(
    customDirectoriesList: List<Pair<String, Boolean>>,
    destinations: Map<String, String>,
    context: Context
): String {
    val selectedPaths = customDirectoriesList.filter { it.second }.map { it.first }
    if (selectedPaths.isEmpty()) {
        return context.getString(R.string.run_tasks_custom_directories_subtitle_none)
    }
    val distinctDestinations = selectedPaths.map { destinations[it] }.distinct()
    return when {
        distinctDestinations.size > 1 -> context.getString(R.string.backup_types_mixed)
        distinctDestinations.first() == null -> context.getString(R.string.restore_destination_original)
        else -> distinctDestinations.first()!!
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreCustomDirListItem(
    path: String,
    savedIsDirectory: Boolean?,
    size: Long?,
    destinationParent: String?,
    preserveFullPath: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier
) {
    savedIsDirectory?.let { isDirectory ->
        RestoreCustomDirListItemContent(path, isDirectory, size, destinationParent, preserveFullPath, isSelected, onClick, onToggle, shapes, modifier)
        return
    }
    val isDirectory by produceState(
        initialValue = true,
        key1 = path
    ) {
        value = withContext(Dispatchers.IO) {
            io.github.hddq.restoid.util.StorageUtils.isDirectoryPath(path)
        }
    }
    RestoreCustomDirListItemContent(path, isDirectory, size, destinationParent, preserveFullPath, isSelected, onClick, onToggle, shapes, modifier)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreCustomDirListItemContent(
    path: String,
    isDirectory: Boolean,
    size: Long?,
    destinationParent: String?,
    preserveFullPath: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                if (isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                contentDescription = null,
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        supportingContent = {
            Column {
                Row {
                    if (size != null && size > 0L) {
                        Text(
                            text = Formatter.formatShortFileSize(LocalContext.current, size) + " • ",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1
                        )
                    }
                    Text(
                        text = path,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis
                    )
                }
                if (destinationParent != null) {
                    Text(
                        text = stringResource(
                            R.string.restore_destination_target_arrow,
                            resolveCustomDirectoryRestoreTarget(path, destinationParent, preserveFullPath)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis
                    )
                }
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
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
                Spacer(Modifier.width(16.dp))
                Switch(
                    checked = isSelected,
                    onCheckedChange = { onToggle() },
                    thumbContent = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        }
                    } else null
                )
            }
        },
        content = {
            Text(
                text = path.substringAfterLast("/").ifEmpty { path },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    )
}
