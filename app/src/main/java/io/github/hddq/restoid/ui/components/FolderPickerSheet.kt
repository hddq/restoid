@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.R
import io.github.hddq.restoid.util.StorageEntryItem
import io.github.hddq.restoid.util.StorageUtils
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
    customRoots: List<StorageVolumeItem>? = null,
    onSelectPath: (String) -> Unit,
    onDismissRequest: () -> Unit
) {
    val scope = rememberCoroutineScope()

    var storageVolumes by remember { mutableStateOf<List<StorageVolumeItem>>(emptyList()) }
    var hasLoadedVolumes by remember { mutableStateOf(false) }
    var isInitialized by remember { mutableStateOf(false) }
    val resolvedInitialCandidate = remember(initialPath) {
        initialPath?.let { StorageUtils.resolveCustomDirectoryPath(it) }
    }

    var targetPath by remember { mutableStateOf(resolvedInitialCandidate ?: "/storage/emulated/0") }
    var targetAtRoots by remember { mutableStateOf(resolvedInitialCandidate == null) }
    var showHidden by remember { mutableStateOf(false) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    var viewState by remember {
        mutableStateOf(
            FolderBrowserViewState(
                atRoots = resolvedInitialCandidate == null,
                path = resolvedInitialCandidate ?: "/storage/emulated/0",
                entries = emptyList(),
                isLoading = true,
                depth = if (resolvedInitialCandidate == null) 0 else resolvedInitialCandidate.count { it == '/' }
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
    val outsideAppRootsMsg = stringResource(R.string.app_exclusion_outside_app_roots)
    val notFoundTemplate = stringResource(R.string.custom_directories_typed_path_not_found)
    val createFailedMsg = stringResource(R.string.folder_browser_create_failed)

    LaunchedEffect(customRoots, initialPath) {
        val (loadedVolumes, resolvedInitialDir) = withContext(Dispatchers.IO) {
            val isRoot = runCatching { Shell.getShell().isRoot }.getOrDefault(false)
            val volumes = if (customRoots != null) {
                customRoots.filter { StorageUtils.isDirectoryPath(it.path) }
            } else {
                StorageUtils.listStorageVolumes().let { discovered ->
                    if (allowSystemPaths && isRoot) {
                        listOf(StorageVolumeItem(path = "/", name = "", isPrimary = false)) + discovered
                    } else {
                        discovered
                    }
                }
            }

            val resolvedInitial = resolvedInitialCandidate?.let { path ->
                val fast = StorageUtils.isDirectoryFast(path)
                when {
                    fast == true -> path
                    fast == false -> File(path).parent?.takeIf { StorageUtils.isDirectoryPath(it) }
                    isRoot && StorageUtils.isDirectoryPath(path) -> path
                    isRoot -> File(path).parent?.takeIf { StorageUtils.isDirectoryPath(it) }
                    else -> null
                }
            }
            volumes to resolvedInitial
        }

        storageVolumes = loadedVolumes
        hasLoadedVolumes = true

        if (resolvedInitialDir != null) {
            targetPath = resolvedInitialDir
            targetAtRoots = false
            manualPathInput = resolvedInitialDir
        } else if (loadedVolumes.size == 1) {
            targetPath = loadedVolumes.first().path
            targetAtRoots = false
        } else if (loadedVolumes.isNotEmpty()) {
            targetPath = loadedVolumes.first().path
            targetAtRoots = true
        } else if (customRoots != null) {
            targetAtRoots = true
        }
        isInitialized = true
    }

    LaunchedEffect(isInitialized, targetPath, targetAtRoots, refreshTrigger) {
        if (!isInitialized) return@LaunchedEffect
        if (targetAtRoots) {
            viewState = FolderBrowserViewState(
                atRoots = true,
                path = targetPath,
                entries = emptyList(),
                isLoading = !hasLoadedVolumes,
                depth = 0
            )
            return@LaunchedEffect
        }

        val loadingJob = launch {
            delay(180)
            viewState = viewState.copy(
                atRoots = false,
                path = targetPath,
                entries = emptyList(),
                isLoading = true,
                depth = targetPath.count { it == '/' }
            )
        }

        val loadedEntries = withContext(Dispatchers.IO) {
            StorageUtils.listChildEntries(targetPath, showHidden = true, includeFiles = allowFiles)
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

    val navigateToManualPath: () -> Unit = {
        val normalized = StorageUtils.normalizeDirectoryPath(manualPathInput)
            ?.let(StorageUtils::canonicalizeAndroidPath)
        val outsideCustomRoots = normalized != null && customRoots != null && customRoots.none { root ->
            val r = root.path.trimEnd('/')
            normalized == r || normalized.startsWith("$r/")
        }
        if (normalized == null) {
            manualPathError = invalidPathMsg
        } else if (outsideCustomRoots) {
            manualPathError = outsideAppRootsMsg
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

    val isAtStorageRoot = storageVolumes.any { it.path == currentPath }
    val parentPath = remember(currentPath) { File(currentPath).parent }
    val upGoesToRoots = isAtStorageRoot || parentPath == null
    val canNavigateUp = !atRoots && (
        !upGoesToRoots ||
            (customRoots == null && storageVolumes.isNotEmpty()) ||
            storageVolumes.size > 1
        )

    val navigateUp: () -> Unit = {
        if (upGoesToRoots) {
            targetAtRoots = true
        } else {
            targetPath = parentPath
        }
    }

    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) }
    ) {
        BackHandler(enabled = canNavigateUp, onBack = navigateUp)
        val listContentPadding = if (atRoots) {
            PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp)
        } else {
            PaddingValues(bottom = 4.dp)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (atRoots) {
                            stringResource(R.string.folder_browser_roots_title)
                        } else {
                            currentPath.substringAfterLast('/').ifEmpty { currentPath }
                        },
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (atRoots) "" else currentPath,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis
                    )
                }
                IconButton(
                    onClick = navigateUp,
                    enabled = canNavigateUp,
                    shapes = IconButtonDefaults.shapes()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ArrowUpward,
                        contentDescription = stringResource(
                            if (upGoesToRoots) R.string.folder_browser_roots_title else R.string.folder_browser_up
                        )
                    )
                }
                IconButton(
                    onClick = {
                        newFolderName = ""
                        newFolderError = null
                        showNewFolderDialog = true
                    },
                    enabled = !atRoots,
                    shapes = IconButtonDefaults.shapes()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CreateNewFolder,
                        contentDescription = stringResource(R.string.folder_browser_new_folder)
                    )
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
                        contentDescription = stringResource(R.string.folder_browser_edit_path)
                    )
                }
            }

            AnimatedVisibility(
                visible = showManualPathField,
                enter = fadeIn(tween(150)) + expandVertically(tween(200, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(100)) + shrinkVertically(tween(200, easing = FastOutSlowInEasing))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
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

            Spacer(modifier = Modifier.height(12.dp))

            AnimatedContent(
                targetState = viewState,
                contentKey = { it.atRoots to it.path },
                transitionSpec = {
                    val direction = if (targetState.depth >= initialState.depth) 1 else -1
                    (slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { direction * it / 10 } +
                        fadeIn(tween(180, delayMillis = 40))) togetherWith
                        (slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { -direction * it / 10 } +
                            fadeOut(tween(120)))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                label = "FolderBrowserListTransition"
            ) { state ->
                when {
                    state.atRoots && state.isLoading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            LoadingIndicator()
                        }
                    }

                    state.atRoots -> {
                        if (storageVolumes.isEmpty()) {
                            ExpressiveEmptyState(
                                icon = Icons.Outlined.Folder,
                                title = stringResource(R.string.folder_browser_empty),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(vertical = 48.dp)
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = listContentPadding,
                                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
                            ) {
                                itemsIndexed(storageVolumes, key = { _, item -> item.path }) { index, volume ->
                                    SegmentedListItem(
                                        onClick = {
                                            targetPath = volume.path
                                            targetAtRoots = false
                                        },
                                        shapes = ListItemDefaults.segmentedShapes(index = index, count = storageVolumes.size),
                                        verticalAlignment = Alignment.CenterVertically,
                                        colors = expressiveListItemColors(),
                                        leadingContent = {
                                            Icon(
                                                imageVector = when {
                                                    customRoots != null -> Icons.Outlined.Folder
                                                    volume.isPrimary -> Icons.Outlined.Smartphone
                                                    volume.userId != null -> Icons.Outlined.Person
                                                    volume.path == "/" -> Icons.Outlined.Folder
                                                    else -> Icons.Outlined.SdStorage
                                                },
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        },
                                        supportingContent = { Text(volume.path) },
                                        content = {
                                            Text(
                                                when {
                                                    customRoots != null -> volume.name
                                                    volume.isPrimary -> stringResource(R.string.folder_browser_internal_storage)
                                                    volume.userId != null -> stringResource(R.string.folder_browser_user_storage, volume.userId)
                                                    volume.path == "/" -> stringResource(R.string.folder_browser_system_root)
                                                    else -> stringResource(R.string.folder_browser_external_storage, volume.name)
                                                }
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        val entries = remember(state.entries, showHidden) {
                            val all = state.entries ?: return@remember emptyList()
                            if (showHidden) all else all.filter { !it.name.startsWith(".") }
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = listContentPadding,
                            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
                        ) {
                            item(key = "show_hidden") {
                                SegmentedListItem(
                                    checked = showHidden,
                                    onCheckedChange = { showHidden = it },
                                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
                                        .let { it.copy(selectedShape = it.shape) },
                                    modifier = Modifier.padding(bottom = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    colors = expressiveListItemColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                                        selectedContentColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    leadingContent = {
                                        Icon(
                                            imageVector = if (showHidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                            contentDescription = null
                                        )
                                    },
                                    trailingContent = {
                                        Switch(
                                            checked = showHidden,
                                            onCheckedChange = null,
                                            thumbContent = if (showHidden) {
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
                                        Text(
                                            stringResource(
                                                if (allowFiles) R.string.folder_browser_show_hidden_items else R.string.folder_browser_show_hidden
                                            )
                                        )
                                    }
                                )
                            }

                            if (state.isLoading) {
                                item(key = "loading") {
                                    Box(
                                        modifier = Modifier
                                            .fillParentMaxWidth()
                                            .padding(vertical = 48.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        LoadingIndicator()
                                    }
                                }
                            } else if (entries.isEmpty()) {
                                item(key = "empty") {
                                    ExpressiveEmptyState(
                                        icon = if (state.entries == null) Icons.Outlined.FolderOff else Icons.Outlined.Folder,
                                        title = stringResource(
                                            when {
                                                state.entries == null -> R.string.folder_browser_cannot_list
                                                allowFiles -> R.string.folder_browser_empty_items
                                                else -> R.string.folder_browser_empty
                                            }
                                        ),
                                        modifier = Modifier
                                            .fillParentMaxWidth()
                                            .padding(vertical = 48.dp)
                                    )
                                }
                            }

                            itemsIndexed(entries, key = { _, entry -> "entry_${entry.name}" }) { index, entry ->
                                SegmentedListItem(
                                    onClick = {
                                        val childPath = File(state.path, entry.name).absolutePath
                                        if (entry.isDirectory) {
                                            targetPath = childPath
                                        } else {
                                            onSelectPath(childPath)
                                        }
                                    },
                                    shapes = ListItemDefaults.segmentedShapes(index = index, count = entries.size),
                                    verticalAlignment = Alignment.CenterVertically,
                                    colors = expressiveListItemColors(),
                                    leadingContent = {
                                        Icon(
                                            imageVector = if (entry.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                                            contentDescription = null,
                                            tint = if (entry.isDirectory) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    },
                                    content = {
                                        Text(
                                            text = entry.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (!atRoots) {
                val selectButtonHeight = ButtonDefaults.MediumContainerHeight
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        // Keep the bar on the visible bottom edge while the sheet is partially expanded.
                        .graphicsLayer { translationY = -sheetState.offsetOrZero() }
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.union(WindowInsets(bottom = 12.dp))
                        )
                        .padding(top = 8.dp)
                ) {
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

@OptIn(ExperimentalMaterial3Api::class)
private fun SheetState.offsetOrZero(): Float =
    runCatching { requireOffset() }.getOrDefault(0f).coerceAtLeast(0f)
