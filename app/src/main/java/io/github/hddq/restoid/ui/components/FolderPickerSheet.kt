@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.R
import io.github.hddq.restoid.util.StorageUtils
import io.github.hddq.restoid.util.StorageEntryItem
import io.github.hddq.restoid.util.StorageVolumeItem
import io.github.hddq.restoid.util.shellQuote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class FolderBrowserViewState(
    val atRoots: Boolean,
    val path: String,
    val entries: List<StorageEntryItem>?,
    val isLoading: Boolean,
    val depth: Int
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FolderPickerSheet(
    initialPath: String? = null,
    allowSystemPaths: Boolean = false,
    allowFiles: Boolean = false,
    onSelectPath: (String) -> Unit,
    onDismissRequest: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var storageVolumes by remember { mutableStateOf<List<StorageVolumeItem>>(emptyList()) }
    val normalizedInitial = remember(initialPath) {
        initialPath
            ?.let { StorageUtils.resolveCustomDirectoryPath(it) }
            ?.takeIf { File(it).isDirectory }
    }

    var targetPath by remember { mutableStateOf(normalizedInitial ?: "/storage/emulated/0") }
    var targetAtRoots by remember { mutableStateOf(normalizedInitial == null) }
    var showHidden by remember { mutableStateOf(false) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    var viewState by remember {
        mutableStateOf(
            FolderBrowserViewState(
                atRoots = normalizedInitial == null,
                path = normalizedInitial ?: "/storage/emulated/0",
                entries = emptyList(),
                isLoading = true,
                depth = if (normalizedInitial == null) 0 else normalizedInitial.count { it == '/' }
            )
        )
    }

    var showManualPathField by remember { mutableStateOf(false) }
    var manualPathInput by remember { mutableStateOf(targetPath) }
    var manualPathError by remember { mutableStateOf<String?>(null) }

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var newFolderError by remember { mutableStateOf<String?>(null) }

    val invalidPathMsg = stringResource(R.string.custom_directories_typed_path_invalid)
    val notFoundTemplate = stringResource(R.string.custom_directories_typed_path_not_found)
    val createFailedMsg = stringResource(R.string.folder_browser_create_failed)

    LaunchedEffect(Unit) {
        val loadedVolumes = withContext(Dispatchers.IO) {
            StorageUtils.listStorageVolumes().let { volumes ->
                if (allowSystemPaths && runCatching { Shell.getShell().isRoot }.getOrDefault(false)) {
                    listOf(StorageVolumeItem(path = "/", name = "", isPrimary = false)) + volumes
                } else {
                    volumes
                }
            }
        }
        storageVolumes = loadedVolumes

        val resolvedRootInitial = if (normalizedInitial == null && initialPath != null && allowSystemPaths) {
            withContext(Dispatchers.IO) {
                StorageUtils.resolveCustomDirectoryPath(initialPath)?.let { path ->
                    if (StorageUtils.isDirectoryPath(path)) {
                        path
                    } else {
                        File(path).parent?.takeIf { StorageUtils.isDirectoryPath(it) }
                    }
                }
            }
        } else {
            normalizedInitial
        }

        if (resolvedRootInitial != null) {
            targetPath = resolvedRootInitial
            targetAtRoots = false
            manualPathInput = resolvedRootInitial
        } else if (normalizedInitial == null) {
            if (loadedVolumes.size == 1) {
                targetPath = loadedVolumes.first().path
                targetAtRoots = false
            } else if (loadedVolumes.isNotEmpty()) {
                targetPath = loadedVolumes.first().path
                targetAtRoots = true
            }
        }
    }

    LaunchedEffect(targetPath, showHidden, targetAtRoots, refreshTrigger, storageVolumes) {
        if (targetAtRoots) {
            viewState = FolderBrowserViewState(
                atRoots = true,
                path = targetPath,
                entries = emptyList(),
                isLoading = storageVolumes.isEmpty(),
                depth = 0
            )
            return@LaunchedEffect
        }

        val loadingJob = launch {
            delay(180)
            viewState = viewState.copy(
                atRoots = false,
                path = targetPath,
                isLoading = true,
                depth = targetPath.count { it == '/' }
            )
        }

        val loadedEntries = withContext(Dispatchers.IO) {
            StorageUtils.listChildEntries(targetPath, showHidden, allowFiles)
        }
        loadingJob.cancel()

        viewState = FolderBrowserViewState(
            atRoots = false,
            path = targetPath,
            entries = loadedEntries,
            isLoading = false,
            depth = targetPath.count { it == '/' }
        )
    }

    val currentPath = viewState.path
    val atRoots = viewState.atRoots

    val navigateToManualPath = {
        val normalized = StorageUtils.normalizeDirectoryPath(manualPathInput)
        if (normalized == null) {
            manualPathError = invalidPathMsg
        } else {
            scope.launch {
                val pathType = withContext(Dispatchers.IO) {
                    val isRoot = runCatching { Shell.getShell().isRoot }.getOrDefault(false)
                    val isDirectory = File(normalized).isDirectory ||
                        (isRoot && Shell.cmd("[ -d ${shellQuote(normalized)} ]").exec().isSuccess)
                    val isFile = allowFiles && (File(normalized).isFile ||
                        (isRoot && Shell.cmd("[ -f ${shellQuote(normalized)} ]").exec().isSuccess))
                    when {
                        isDirectory -> "directory"
                        isFile -> "file"
                        else -> null
                    }
                }
                if (pathType == null) {
                    manualPathError = notFoundTemplate.format(normalized)
                } else if (pathType == "file") {
                    onSelectPath(normalized)
                } else {
                    manualPathError = null
                    targetPath = normalized
                    targetAtRoots = false
                    showManualPathField = false
                }
            }
        }
    }

    val motionScheme = MaterialTheme.motionScheme

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = motionScheme.defaultSpatialSpec()
                )
                .padding(start = 16.dp, end = 16.dp, bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (atRoots) {
                            stringResource(R.string.folder_browser_roots_title)
                        } else {
                            currentPath.substringAfterLast('/').ifEmpty { currentPath }
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    AnimatedVisibility(
                        visible = !atRoots,
                        enter = fadeIn(motionScheme.defaultEffectsSpec()) + expandVertically(motionScheme.defaultSpatialSpec()),
                        exit = fadeOut(motionScheme.fastEffectsSpec()) + shrinkVertically(motionScheme.fastSpatialSpec())
                    ) {
                        Text(
                            text = currentPath,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AnimatedVisibility(
                        visible = !atRoots,
                        enter = fadeIn(motionScheme.defaultEffectsSpec()),
                        exit = fadeOut(motionScheme.fastEffectsSpec())
                    ) {
                        IconButton(
                            onClick = {
                                newFolderName = ""
                                newFolderError = null
                                showNewFolderDialog = true
                            },
                            shapes = IconButtonDefaults.shapes()
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CreateNewFolder,
                                contentDescription = stringResource(R.string.folder_browser_new_folder),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (!showManualPathField) {
                                manualPathInput = if (atRoots) {
                                    storageVolumes.firstOrNull()?.path ?: "/storage/emulated/0"
                                } else {
                                    currentPath
                                }
                                manualPathError = null
                            }
                            showManualPathField = !showManualPathField
                        },
                        shapes = IconButtonDefaults.shapes()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = stringResource(R.string.folder_browser_edit_path),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = showManualPathField,
                enter = fadeIn(motionScheme.defaultEffectsSpec()) + expandVertically(motionScheme.defaultSpatialSpec()),
                exit = fadeOut(motionScheme.fastEffectsSpec()) + shrinkVertically(motionScheme.fastSpatialSpec())
            ) {
                Column {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = manualPathInput,
                            onValueChange = {
                                manualPathInput = it
                                manualPathError = null
                            },
                            modifier = Modifier.weight(1f),
                            label = { Text(stringResource(R.string.custom_directories_typed_path_label)) },
                            placeholder = { Text(stringResource(R.string.custom_directories_typed_path_hint)) },
                            supportingText = manualPathError?.let { err -> { Text(err) } },
                            isError = manualPathError != null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { navigateToManualPath() })
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(onClick = { navigateToManualPath() }, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(R.string.action_go))
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = !atRoots,
                enter = fadeIn(motionScheme.defaultEffectsSpec()) + expandVertically(motionScheme.defaultSpatialSpec()),
                exit = fadeOut(motionScheme.fastEffectsSpec()) + shrinkVertically(motionScheme.fastSpatialSpec())
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showHidden = !showHidden }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val showHiddenLabel = stringResource(
                            if (allowFiles) R.string.folder_browser_show_hidden_items else R.string.folder_browser_show_hidden
                        )
                        Text(
                            text = showHiddenLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = showHidden,
                            onCheckedChange = { showHidden = it },
                            modifier = Modifier.semantics {
                                contentDescription = showHiddenLabel
                            }
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            if (atRoots) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            val isAtStorageRoot = storageVolumes.any { it.path == currentPath }
            val parentPath = remember(currentPath) { File(currentPath).parent }
            val canNavigateUp = !atRoots && (isAtStorageRoot || parentPath != null || storageVolumes.isNotEmpty())

            AnimatedVisibility(
                visible = canNavigateUp,
                enter = fadeIn(motionScheme.defaultEffectsSpec()) + expandVertically(motionScheme.defaultSpatialSpec()),
                exit = fadeOut(motionScheme.fastEffectsSpec()) + shrinkVertically(motionScheme.fastSpatialSpec())
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (isAtStorageRoot && storageVolumes.size > 1) {
                                    targetAtRoots = true
                                } else if (parentPath != null) {
                                    scope.launch {
                                        val parentListable = withContext(Dispatchers.IO) {
                                            StorageUtils.listChildDirectories(parentPath, showHidden) != null
                                        }
                                        if (parentListable) {
                                            targetPath = parentPath
                                        } else if (storageVolumes.isNotEmpty()) {
                                            targetAtRoots = true
                                        }
                                    }
                                } else if (storageVolumes.isNotEmpty()) {
                                    targetAtRoots = true
                                }
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ArrowUpward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = if (isAtStorageRoot && storageVolumes.size > 1) {
                                stringResource(R.string.folder_browser_roots_title)
                            } else {
                                stringResource(R.string.folder_browser_up)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            AnimatedContent(
                targetState = viewState,
                transitionSpec = {
                    val goingDeeper = targetState.depth > initialState.depth
                    val enterSlide = slideInHorizontally(
                        animationSpec = motionScheme.defaultSpatialSpec(),
                        initialOffsetX = { fullWidth -> if (goingDeeper) fullWidth / 5 else -fullWidth / 5 }
                    ) + fadeIn(motionScheme.defaultEffectsSpec())
                    val exitSlide = slideOutHorizontally(
                        animationSpec = motionScheme.fastSpatialSpec(),
                        targetOffsetX = { fullWidth -> if (goingDeeper) -fullWidth / 5 else fullWidth / 5 }
                    ) + fadeOut(motionScheme.fastEffectsSpec())

                    (enterSlide togetherWith exitSlide).using(
                        SizeTransform(
                            clip = true,
                            sizeAnimationSpec = { _, _ ->
                                motionScheme.defaultSpatialSpec()
                            }
                        )
                    )
                },
                label = "FolderBrowserListTransition"
            ) { state ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    when {
                        state.isLoading -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                LoadingIndicator()
                            }
                        }

                        state.atRoots -> {
                            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                                itemsIndexed(storageVolumes, key = { _, item -> item.path }) { index, volume ->
                                    val title = if (volume.isPrimary) {
                                        stringResource(R.string.folder_browser_internal_storage)
                                    } else if (volume.path == "/") {
                                        stringResource(R.string.folder_browser_system_root)
                                    } else {
                                        stringResource(R.string.folder_browser_external_storage, volume.name)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                targetPath = volume.path
                                                targetAtRoots = false
                                            }
                                            .padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                            imageVector = when {
                                volume.isPrimary -> Icons.Outlined.Smartphone
                                volume.path == "/" -> Icons.Outlined.Folder
                                else -> Icons.Outlined.SdStorage
                            },
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.width(16.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = title,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                text = volume.path,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (index < storageVolumes.size - 1) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                }
                            }
                        }

                        state.entries == null -> {
                            Text(
                                text = stringResource(R.string.folder_browser_cannot_list),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp)
                            )
                        }

                        state.entries.isEmpty() -> {
                            Text(
                                text = stringResource(
                                    if (allowFiles) R.string.folder_browser_empty_items else R.string.folder_browser_empty
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp)
                            )
                        }

                        else -> {
                            val currentEntries = state.entries
                            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                                itemsIndexed(currentEntries, key = { _, entry -> entry.name }) { index, entry ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                val childPath = File(state.path, entry.name).absolutePath
                                                if (entry.isDirectory) {
                                                    targetPath = childPath
                                                } else {
                                                    onSelectPath(childPath)
                                                }
                                            }
                                            .padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (entry.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(modifier = Modifier.width(16.dp))
                                        Text(
                                            text = entry.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (index < currentEntries.size - 1) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = !atRoots,
                enter = fadeIn(motionScheme.defaultEffectsSpec()) + expandVertically(motionScheme.defaultSpatialSpec()),
                exit = fadeOut(motionScheme.fastEffectsSpec()) + shrinkVertically(motionScheme.fastSpatialSpec())
            ) {
                Column {
                    Spacer(modifier = Modifier.height(16.dp))
                    val selectButtonHeight = ButtonDefaults.MediumContainerHeight
                    Button(
                        onClick = { onSelectPath(currentPath) },
                        shapes = ButtonDefaults.shapesFor(selectButtonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(selectButtonHeight),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = selectButtonHeight)
                    ) {
                        Text(
                            text = stringResource(R.string.folder_browser_select_this_folder),
                            style = ButtonDefaults.textStyleFor(selectButtonHeight)
                        )
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text(stringResource(R.string.folder_browser_new_folder)) },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = {
                        newFolderName = it
                        newFolderError = null
                    },
                    label = { Text(stringResource(R.string.folder_browser_new_folder_name)) },
                    supportingText = newFolderError?.let { err -> { Text(err) } },
                    isError = newFolderError != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = newFolderName.trim().isNotEmpty() && !newFolderName.contains('/'),
                    onClick = {
                        val trimmed = newFolderName.trim()
                        val targetDir = File(currentPath, trimmed)
                        scope.launch {
                            val created = withContext(Dispatchers.IO) {
                                runCatching { targetDir.mkdirs() || targetDir.isDirectory }.getOrDefault(false) ||
                                    runCatching {
                                        Shell.getShell().isRoot &&
                                            Shell.cmd("mkdir -p ${shellQuote(targetDir.absolutePath)}").exec().isSuccess
                                    }.getOrDefault(false)
                            }
                            if (created) {
                                showNewFolderDialog = false
                                targetPath = targetDir.absolutePath
                                refreshTrigger++
                            } else {
                                newFolderError = createFailedMsg
                            }
                        }
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_create))
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
