@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.shared

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.components.ExpressiveInfoFooter
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.expressiveListItemColors

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CustomDirectoriesConfigScreen(
    customDirectories: List<io.github.hddq.restoid.model.CustomDirectory>,
    onAddDirectory: (String) -> Unit,
    onToggleDirectory: (String) -> Unit,
    onRemoveDirectory: (String) -> Unit = {},
    excludedDirectories: List<io.github.hddq.restoid.model.CustomDirectory> = emptyList(),
    onAddExcludedDirectory: (String) -> Unit = {},
    onToggleExcludedDirectory: (String) -> Unit = {},
    onRemoveExcludedDirectory: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    var showFolderPicker by remember { mutableStateOf(false) }
    var showExcludePicker by remember { mutableStateOf(false) }
    var excludePickerInitialPath by remember { mutableStateOf<String?>(null) }
    var menuExpandedForUri by remember { mutableStateOf<String?>(null) }
    var menuExpandedForExcludedUri by remember { mutableStateOf<String?>(null) }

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
        item(key = "include_section") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(
                    title = stringResource(R.string.custom_directories_section_include)
                )

                if (customDirectories.isNotEmpty()) {
                    ExpressiveCardGroup {
                        customDirectories.forEachIndexed { index, customDir ->
                            key(customDir.uri) {
                                val resolvedPath = remember(customDir.uri) {
                                    io.github.hddq.restoid.util.StorageUtils.resolveCustomDirectoryPath(customDir.uri)
                                }
                                val displayPath = remember(customDir.uri, resolvedPath) {
                                    resolvedPath ?: runCatching {
                                        android.net.Uri.parse(customDir.uri).lastPathSegment
                                    }.getOrNull() ?: customDir.uri
                                }

                                val isDirectory by produceState(
                                    initialValue = true,
                                    key1 = customDir.uri
                                ) {
                                    value = withContext(Dispatchers.IO) {
                                        io.github.hddq.restoid.util.StorageUtils.isDirectoryPath(customDir.uri)
                                    }
                                }

                                Box(modifier = Modifier.fillMaxWidth()) {
                                    SegmentedListItem(
                                        onClick = { onToggleDirectory(customDir.uri) },
                                        onLongClick = { menuExpandedForUri = customDir.uri },
                                        shapes = ListItemDefaults.segmentedShapes(index = index, count = customDirectories.size),
                                        verticalAlignment = Alignment.CenterVertically,
                                        colors = expressiveListItemColors(),
                                        leadingContent = {
                                            Icon(
                                                imageVector = if (isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                                                contentDescription = null,
                                                tint = if (customDir.isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        supportingContent = {
                                            Text(
                                                text = displayPath,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        },
                                        trailingContent = {
                                            Switch(
                                                checked = customDir.isSelected,
                                                onCheckedChange = { onToggleDirectory(customDir.uri) },
                                                thumbContent = if (customDir.isSelected) {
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
                                        content = {
                                            val title = displayPath.substringAfterLast("/")
                                            Text(
                                                text = title.ifEmpty { displayPath },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )

                                    DropdownMenu(
                                        expanded = menuExpandedForUri == customDir.uri,
                                        onDismissRequest = { menuExpandedForUri = null }
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(text = stringResource(R.string.action_exclude_subfolder))
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.FolderOff,
                                                    contentDescription = null
                                                )
                                            },
                                            onClick = {
                                                menuExpandedForUri = null
                                                excludePickerInitialPath = resolvedPath ?: customDir.uri
                                                showExcludePicker = true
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
                                                menuExpandedForUri = null
                                                onRemoveDirectory(customDir.uri)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                FilledTonalButton(
                    onClick = { showFolderPicker = true },
                    shapes = ButtonDefaults.shapes(),
                    modifier = if (customDirectories.isNotEmpty()) Modifier.padding(top = 12.dp) else Modifier
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.action_add_directory))
                }
            }
        }

        item(key = "exclude_section") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(
                    title = stringResource(R.string.custom_directories_section_exclude)
                )

                if (excludedDirectories.isNotEmpty()) {
                    ExpressiveCardGroup {
                        excludedDirectories.forEachIndexed { index, excludedDir ->
                            key(excludedDir.uri) {
                                val resolvedPath = remember(excludedDir.uri) {
                                    io.github.hddq.restoid.util.StorageUtils.resolveCustomDirectoryPath(excludedDir.uri)
                                }
                                val displayPath = remember(excludedDir.uri, resolvedPath) {
                                    resolvedPath ?: runCatching {
                                        android.net.Uri.parse(excludedDir.uri).lastPathSegment
                                    }.getOrNull() ?: excludedDir.uri
                                }

                                val isDirectory by produceState(
                                    initialValue = true,
                                    key1 = excludedDir.uri
                                ) {
                                    value = withContext(Dispatchers.IO) {
                                        io.github.hddq.restoid.util.StorageUtils.isDirectoryPath(excludedDir.uri)
                                    }
                                }

                                Box(modifier = Modifier.fillMaxWidth()) {
                                    SegmentedListItem(
                                        onClick = { onToggleExcludedDirectory(excludedDir.uri) },
                                        onLongClick = { menuExpandedForExcludedUri = excludedDir.uri },
                                        shapes = ListItemDefaults.segmentedShapes(index = index, count = excludedDirectories.size),
                                        verticalAlignment = Alignment.CenterVertically,
                                        colors = expressiveListItemColors(),
                                        leadingContent = {
                                            Icon(
                                                imageVector = if (isDirectory) Icons.Outlined.FolderOff else Icons.Outlined.Description,
                                                contentDescription = null,
                                                tint = if (excludedDir.isSelected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        supportingContent = {
                                            Text(
                                                text = displayPath,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        },
                                        trailingContent = {
                                            Switch(
                                                checked = excludedDir.isSelected,
                                                onCheckedChange = { onToggleExcludedDirectory(excludedDir.uri) },
                                                thumbContent = if (excludedDir.isSelected) {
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
                                        content = {
                                            val title = displayPath.substringAfterLast("/")
                                            Text(
                                                text = title.ifEmpty { displayPath },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )

                                    DropdownMenu(
                                        expanded = menuExpandedForExcludedUri == excludedDir.uri,
                                        onDismissRequest = { menuExpandedForExcludedUri = null }
                                    ) {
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
                                                menuExpandedForExcludedUri = null
                                                onRemoveExcludedDirectory(excludedDir.uri)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                FilledTonalButton(
                    onClick = {
                        excludePickerInitialPath = customDirectories.firstOrNull()?.let {
                            io.github.hddq.restoid.util.StorageUtils.resolveCustomDirectoryPath(it.uri)
                        }
                        showExcludePicker = true
                    },
                    shapes = ButtonDefaults.shapes(),
                    modifier = if (excludedDirectories.isNotEmpty()) Modifier.padding(top = 12.dp) else Modifier
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.action_add_excluded_directory))
                }

                if (customDirectories.isNotEmpty() || excludedDirectories.isNotEmpty()) {
                    ExpressiveInfoFooter(
                        text = stringResource(R.string.custom_directories_long_press_hint)
                    )
                }
            }
        }
    }

    if (showFolderPicker) {
        io.github.hddq.restoid.ui.components.FolderPickerSheet(
            allowSystemPaths = true,
            allowFiles = true,
            onSelectPath = { selectedPath ->
                showFolderPicker = false
                onAddDirectory(selectedPath)
            },
            onDismissRequest = { showFolderPicker = false }
        )
    }

    if (showExcludePicker) {
        io.github.hddq.restoid.ui.components.FolderPickerSheet(
            initialPath = excludePickerInitialPath,
            allowSystemPaths = true,
            allowFiles = true,
            onSelectPath = { selectedPath ->
                showExcludePicker = false
                onAddExcludedDirectory(selectedPath)
            },
            onDismissRequest = { showExcludePicker = false }
        )
    }
}
