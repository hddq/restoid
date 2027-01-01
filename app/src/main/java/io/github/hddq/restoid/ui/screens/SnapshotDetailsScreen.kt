package io.github.hddq.restoid.ui.screens

import android.content.ClipData
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavController
import io.github.hddq.restoid.LocalAppBarActions
import io.github.hddq.restoid.R
import io.github.hddq.restoid.RestoidApplication
import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.model.BackupTagRules
import io.github.hddq.restoid.model.CalendarBackupMetadata
import io.github.hddq.restoid.model.CallLogsBackupMetadata
import io.github.hddq.restoid.model.MessagesBackupMetadata
import io.github.hddq.restoid.model.HealthConnectBackupMetadata
import io.github.hddq.restoid.model.ContactsBackupMetadata
import io.github.hddq.restoid.ui.components.AppSortMenuButton
import io.github.hddq.restoid.ui.shared.AppSortOrder
import io.github.hddq.restoid.ui.components.BackupTagPickerSheet
import io.github.hddq.restoid.ui.components.ExpressiveLabel
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.ExpressiveTagChip
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import coil.compose.AsyncImage
import io.github.hddq.restoid.ui.snapshot.ForgetResult
import io.github.hddq.restoid.ui.snapshot.SnapshotDetailsViewModel
import io.github.hddq.restoid.ui.snapshot.snapshotBrowserRoute

internal const val SNAPSHOT_FORGOTTEN_RESULT_KEY = "snapshot_forgotten"

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SnapshotDetailsScreen(
    navController: NavController,
    snapshotId: String?,
    onSnapshotIdChanged: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val application = LocalContext.current.applicationContext as RestoidApplication
    val viewModel: SnapshotDetailsViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                SnapshotDetailsViewModel(
                    application,
                    application.repositoriesRepository,
                    application.resticRepository,
                    application.appInfoRepository,
                    application.metadataRepository,
                    application.tagRepository
                )
            }
        }
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snapshot = uiState.snapshot
    val metadata = uiState.metadata
    val backupDetails = uiState.backupDetails
    val availableTags = uiState.availableTags
    val sortOrder = uiState.sortOrder
    val isLoading = uiState.isLoading
    val error = uiState.error
    val showConfirmDialog = uiState.showConfirmForgetDialog
    val isForgetting = uiState.isForgetting
    val forgetResult = uiState.forgetResult
    val isUpdatingTags = uiState.isUpdatingTags
    val updateTagsError = uiState.updateTagsError

    var showTagPickerSheet by rememberSaveable { mutableStateOf(false) }
    // Tags come from the repository, so only small drafts go into the saved-instance Bundle; a larger one
    // restores as null and the sheet falls back to the snapshot's current tags.
    var savedDraftTags by rememberSaveable(stateSaver = cappedTagDraftSaver) { mutableStateOf<List<String>?>(null) }

    val appBarActions = LocalAppBarActions.current
    val hasBackedUpApps = backupDetails.isNotEmpty()
    val hasSnapshot = snapshot != null
    val currentSnapshot by rememberUpdatedState(snapshot)
    val currentSortOrder by rememberUpdatedState(sortOrder)
    DisposableEffect(snapshotId, hasSnapshot, isForgetting, isUpdatingTags, hasBackedUpApps, viewModel) {
        appBarActions.value = {
            SnapshotDetailsTopBarActions(
                sortOrder = if (hasBackedUpApps) currentSortOrder else null,
                onSortOrderChange = viewModel::setSortOrder,
                onEditTags = if (hasSnapshot) {
                    {
                        currentSnapshot?.let { snap ->
                            savedDraftTags = BackupTagRules.filterUserTags(snap.tags)
                            viewModel.clearUpdateTagsError()
                            showTagPickerSheet = true
                        }
                    }
                } else {
                    null
                },
                onForget = viewModel::onForgetSnapshot,
                onBrowseFiles = currentSnapshot?.id?.let { id ->
                    { navController.navigate(snapshotBrowserRoute(id, "/")) }
                },
                enabled = !isForgetting && !isUpdatingTags
            )
        }
        onDispose { appBarActions.value = null }
    }

    LaunchedEffect(forgetResult) {
        if (forgetResult is ForgetResult.Success) {
            navController.previousBackStackEntry?.savedStateHandle?.set(SNAPSHOT_FORGOTTEN_RESULT_KEY, true)
            navController.popBackStack()
        }
    }

    LaunchedEffect(snapshotId) {
        if (snapshotId != null) {
            viewModel.loadSnapshotDetails(snapshotId)
        }
    }

    LaunchedEffect(snapshot?.id) {
        snapshot?.id?.let(onSnapshotIdChanged)
    }

    if (showConfirmDialog) {
        ConfirmForgetDialog(
            isForgetting = isForgetting,
            onConfirm = {
                viewModel.confirmForgetSnapshot()
            },
            onDismiss = { viewModel.cancelForgetSnapshot() }
        )
    }

    if (forgetResult is ForgetResult.Error) {
        ForgetErrorDialog(
            errorMessage = (forgetResult as ForgetResult.Error).message,
            onDismiss = { viewModel.dismissForgetError() }
        )
    }

    if (showTagPickerSheet && snapshot != null) {
        val currentUserTags = remember(snapshot) {
            BackupTagRules.filterUserTags(snapshot!!.tags)
        }
        fun currentDraft() = savedDraftTags ?: currentUserTags
        val draftTags = currentDraft()
        val hasTagChanges = remember(draftTags, currentUserTags) {
            draftTags.map { it.lowercase() }.toSet() != currentUserTags.map { it.lowercase() }.toSet()
        }
        BackupTagPickerSheet(
            availableTags = availableTags,
            selectedTags = draftTags,
            onToggleTag = { tagName ->
                savedDraftTags = if (currentDraft().any { it.equals(tagName, ignoreCase = true) }) {
                    currentDraft().filterNot { it.equals(tagName, ignoreCase = true) }
                } else {
                    currentDraft() + tagName
                }
            },
            onCreateTag = { name, colorArgb ->
                val result = viewModel.createTag(name, colorArgb)
                result.onSuccess { created ->
                    if (currentDraft().none { it.equals(created.name, ignoreCase = true) }) {
                        savedDraftTags = currentDraft() + created.name
                    }
                }
                result
            },
            onUpdateTagColor = viewModel::updateTagColor,
            onDeleteTag = { name, removeFromSnapshots ->
                val result = viewModel.deleteTag(name, removeFromSnapshots)
                if (result.isSuccess && removeFromSnapshots) {
                    savedDraftTags = currentDraft().filterNot { it.equals(name, ignoreCase = true) }
                }
                result
            },
            onDismissRequest = {
                viewModel.clearUpdateTagsError()
                showTagPickerSheet = false
            },
            confirmLabel = stringResource(R.string.action_save),
            confirmEnabled = hasTagChanges,
            isConfirming = isUpdatingTags,
            confirmError = updateTagsError,
            onConfirmSelection = {
                viewModel.updateSnapshotTags(currentDraft()) {
                    showTagPickerSheet = false
                }
            }
        )
    }

    SnapshotDetailsContent(
        snapshot = snapshot,
        metadata = metadata,
        backupDetails = backupDetails,
        availableTags = availableTags,
        isLoading = isLoading,
        error = error,
        modifier = modifier,
        contentPadding = contentPadding
    )
}

/** Pass null [sortOrder] / [onEditTags] / [onBrowseFiles] to hide the sort menu / tag editor / file browser button. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SnapshotDetailsTopBarActions(
    sortOrder: AppSortOrder?,
    onSortOrderChange: (AppSortOrder) -> Unit,
    onEditTags: (() -> Unit)?,
    onForget: () -> Unit,
    onBrowseFiles: (() -> Unit)? = null,
    enabled: Boolean = true
) {
    if (sortOrder != null) {
        AppSortMenuButton(sortOrder = sortOrder, onSortOrderChange = onSortOrderChange)
    }
    if (onBrowseFiles != null) {
        IconButton(onClick = onBrowseFiles, shapes = IconButtonDefaults.shapes(), enabled = enabled) {
            Icon(
                imageVector = Icons.Outlined.FolderOpen,
                contentDescription = stringResource(R.string.cd_browse_snapshot_files)
            )
        }
    }
    if (onEditTags != null) {
        IconButton(onClick = onEditTags, shapes = IconButtonDefaults.shapes(), enabled = enabled) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Label,
                contentDescription = stringResource(R.string.cd_edit_snapshot_tags)
            )
        }
    }
    IconButton(onClick = onForget, shapes = IconButtonDefaults.shapes(), enabled = enabled) {
        Icon(
            Icons.Outlined.Delete,
            contentDescription = stringResource(R.string.cd_forget_snapshot),
            tint = if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SnapshotDetailsContent(
    snapshot: SnapshotInfo?,
    metadata: io.github.hddq.restoid.model.RestoidMetadata?,
    backupDetails: List<BackupDetail>,
    availableTags: List<BackupTag> = emptyList(),
    isLoading: Boolean = false,
    error: String? = null,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        when {
            isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            error != null -> Text(stringResource(R.string.error_with_message, error), color = MaterialTheme.colorScheme.error)
            snapshot != null -> {
                val customDirs = metadata?.customDirectories ?: emptyMap()
                val dirsList = customDirs.toList()
                val hasSoftkeystoreIdentity = metadata?.softkeystoreIdentity != null
                val contactsMeta = metadata?.deviceData?.contacts
                val callLogsMeta = metadata?.deviceData?.callLogs
                val messagesMeta = metadata?.deviceData?.messages
                val calendarMeta = metadata?.deviceData?.calendar
                val healthConnectMeta = metadata?.deviceData?.healthConnect
                val androidSettingsMeta = metadata?.deviceData?.androidSettings
                val wifiNetworksMeta = metadata?.deviceData?.wifiNetworks
                val wallpaperMeta = metadata?.deviceData?.wallpaper
                val deviceDataItemsCount =
                    (if (contactsMeta != null) 1 else 0) +
                        (if (callLogsMeta != null) 1 else 0) +
                        (if (messagesMeta != null) 1 else 0) +
                        (if (calendarMeta != null) 1 else 0) +
                        (if (healthConnectMeta != null) 1 else 0) +
                        (if (androidSettingsMeta != null) 1 else 0) +
                        (if (wifiNetworksMeta != null) 1 else 0) +
                        (if (wallpaperMeta != null) 1 else 0)

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(
                        bottom = 88.dp + contentPadding.calculateBottomPadding(),
                        top = 8.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
                ) {
                    item(key = "header", contentType = "header") {
                        SnapshotDetailsHeader(
                            snapshot = snapshot,
                            availableTags = availableTags,
                            // Snapshots made before restoid.json recorded the version.
                            restoidVersion = metadata?.let { it.restoidVersion ?: "<1.5.0" },
                            modifier = Modifier.padding(bottom = 14.dp)
                        )
                    }
                    if (backupDetails.isNotEmpty()) {
                        item(key = "apps_header", contentType = "apps_header") {
                            ExpressiveSectionHeader(
                                title = pluralStringResource(
                                    R.plurals.snapshot_backed_up_apps_count,
                                    backupDetails.size,
                                    backupDetails.size
                                )
                            )
                        }
                        itemsIndexed(
                            items = backupDetails,
                            key = { _, detail -> "app_${detail.appInfo.packageName}" },
                            contentType = { _, _ -> "backed_up_app" }
                        ) { index, detail ->
                            BackedUpAppItem(
                                detail = detail,
                                shapes = ListItemDefaults.segmentedShapes(index = index, count = backupDetails.size),
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                    if (hasSoftkeystoreIdentity) {
                        item(key = "softkeystore_identity_header", contentType = "softkeystore_identity_header") {
                            ExpressiveSectionHeader(
                                title = stringResource(R.string.run_tasks_softkeystore_identity),
                                modifier = Modifier.padding(top = if (backupDetails.isNotEmpty()) 14.dp else 0.dp)
                            )
                        }
                        item(key = "softkeystore_identity", contentType = "softkeystore_identity") {
                            BackedUpSoftkeystoreIdentityItem()
                        }
                    }
                    if (dirsList.isNotEmpty()) {
                        item(key = "dirs_header", contentType = "dirs_header") {
                            ExpressiveSectionHeader(
                                title = pluralStringResource(
                                    R.plurals.snapshot_backed_up_custom_directories_count,
                                    dirsList.size,
                                    dirsList.size
                                ),
                                modifier = Modifier.padding(top = if (backupDetails.isNotEmpty() || hasSoftkeystoreIdentity) 14.dp else 0.dp)
                            )
                        }
                        itemsIndexed(
                            items = dirsList,
                            key = { _, (path, _) -> "dir_$path" },
                            contentType = { _, _ -> "backed_up_dir" }
                        ) { index, (path, dirMetadata) ->
                            BackedUpCustomDirItem(
                                path = path,
                                metadata = dirMetadata,
                                shapes = ListItemDefaults.segmentedShapes(index = index, count = dirsList.size)
                            )
                        }
                    }
                    if (deviceDataItemsCount > 0) {
                        item(key = "device_data_header", contentType = "device_data_header") {
                            ExpressiveSectionHeader(
                                title = stringResource(R.string.snapshot_backed_up_device_data),
                                modifier = Modifier.padding(
                                    top = if (backupDetails.isNotEmpty() || hasSoftkeystoreIdentity || dirsList.isNotEmpty()) 14.dp else 0.dp
                                )
                            )
                        }
                        var deviceDataIndex = 0
                        if (contactsMeta != null) {
                            val currentIndex = deviceDataIndex++
                            item(key = "device_data_contacts", contentType = "device_data_contacts") {
                                BackedUpContactsItem(
                                    metadata = contactsMeta,
                                    shapes = ListItemDefaults.segmentedShapes(index = currentIndex, count = deviceDataItemsCount)
                                )
                            }
                        }
                        if (callLogsMeta != null) {
                            val currentIndex = deviceDataIndex++
                            item(key = "device_data_call_logs", contentType = "device_data_call_logs") {
                                BackedUpCallLogsItem(
                                    metadata = callLogsMeta,
                                    shapes = ListItemDefaults.segmentedShapes(index = currentIndex, count = deviceDataItemsCount)
                                )
                            }
                        }
                        if (messagesMeta != null) {
                            val currentIndex = deviceDataIndex++
                            item(key = "device_data_messages", contentType = "device_data_messages") {
                                BackedUpMessagesItem(
                                    metadata = messagesMeta,
                                    shapes = ListItemDefaults.segmentedShapes(index = currentIndex, count = deviceDataItemsCount)
                                )
                            }
                        }
                        if (calendarMeta != null) {
                            val currentIndex = deviceDataIndex++
                            item(key = "device_data_calendar", contentType = "device_data_calendar") {
                                BackedUpCalendarItem(
                                    metadata = calendarMeta,
                                    shapes = ListItemDefaults.segmentedShapes(index = currentIndex, count = deviceDataItemsCount)
                                )
                            }
                        }
                        if (healthConnectMeta != null) {
                            val currentIndex = deviceDataIndex++
                            item(key = "device_data_health_connect", contentType = "device_data_health_connect") {
                                BackedUpHealthConnectItem(
                                    metadata = healthConnectMeta,
                                    shapes = ListItemDefaults.segmentedShapes(index = currentIndex, count = deviceDataItemsCount)
                                )
                            }
                        }
                        if (androidSettingsMeta != null) {
                            val currentIndex = deviceDataIndex++
                            item(key = "device_data_android_settings", contentType = "device_data_android_settings") {
                                BackedUpAndroidSettingsItem(
                                    metadata = androidSettingsMeta,
                                    shapes = ListItemDefaults.segmentedShapes(index = currentIndex, count = deviceDataItemsCount)
                                )
                            }
                        }
                        if (wifiNetworksMeta != null) {
                            val currentIndex = deviceDataIndex++
                            item(key = "device_data_wifi_networks", contentType = "device_data_wifi_networks") {
                                BackedUpWifiNetworksItem(
                                    metadata = wifiNetworksMeta,
                                    shapes = ListItemDefaults.segmentedShapes(index = currentIndex, count = deviceDataItemsCount)
                                )
                            }
                        }
                        if (wallpaperMeta != null) {
                            val currentIndex = deviceDataIndex++
                            item(key = "device_data_wallpaper", contentType = "device_data_wallpaper") {
                                BackedUpWallpaperItem(
                                    metadata = wallpaperMeta,
                                    shapes = ListItemDefaults.segmentedShapes(index = currentIndex, count = deviceDataItemsCount)
                                )
                            }
                        }
                    }

                    if (backupDetails.isEmpty() && !hasSoftkeystoreIdentity && customDirs.isEmpty() && contactsMeta == null && callLogsMeta == null && messagesMeta == null && calendarMeta == null && healthConnectMeta == null && androidSettingsMeta == null && wifiNetworksMeta == null && wallpaperMeta == null && !isLoading) {
                        item(key = "empty_metadata", contentType = "empty_metadata") {
                            if (metadata == null) {
                                Text(
                                    stringResource(R.string.metadata_missing_or_corrupted),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.error
                                )
                            } else {
                                Text(
                                    stringResource(R.string.no_backup_info_for_snapshot),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            else -> if (!isLoading) Text(stringResource(R.string.snapshot_not_found))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SnapshotDetailsHeader(
    snapshot: SnapshotInfo,
    availableTags: List<BackupTag> = emptyList(),
    restoidVersion: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copiedText = stringResource(R.string.snapshot_id_copied_to_clipboard)
    val shortId = remember(snapshot.id) { snapshot.id.take(8) }
    val parsedTime = remember(snapshot.time) { parseSnapshotHeaderTime(snapshot.time) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val now by produceState(
        initialValue = java.time.Instant.now(),
        key1 = parsedTime.instant,
        key2 = lifecycleOwner
    ) {
        if (parsedTime.instant == null) return@produceState
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = java.time.Instant.now()
                delay(60_000L)
            }
        }
    }
    val relativeTime = remember(parsedTime.instant, now, context) {
        parsedTime.instant?.let { formatRelativeSnapshotTime(it, now, context) }
    }
    val hostname = snapshot.hostname?.takeIf { it.isNotBlank() }
    val userTags = remember(snapshot.tags) { BackupTagRules.filterUserTags(snapshot.tags) }
    val tagColorsByName = remember(availableTags) {
        availableTags.associate { it.name.lowercase() to it.colorArgb }
    }

    val copySnapshotId: () -> Unit = {
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Snapshot ID", snapshot.id)))
            Toast.makeText(context, copiedText, Toast.LENGTH_SHORT).show()
        }
    }

    val cardShape = MaterialTheme.shapes.large

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = cardShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = parsedTime.localDateTime,
                        style = MaterialTheme.typography.headlineSmallEmphasized
                    )
                    val subtitle = when {
                        relativeTime != null && restoidVersion != null ->
                            stringResource(R.string.snapshot_relative_time_on_restoid_version, relativeTime, restoidVersion)
                        restoidVersion != null -> stringResource(R.string.snapshot_restoid_version, restoidVersion)
                        else -> relativeTime
                    }
                    subtitle?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                onClick = copySnapshotId,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                shape = cardShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tag,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp)
                        )
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.cd_copy_snapshot_id),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = shortId,
                            style = MaterialTheme.typography.titleLargeEmphasized,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.snapshot_label_id),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            if (hostname != null) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    shape = cardShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Smartphone,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = hostname,
                                style = MaterialTheme.typography.titleLargeEmphasized,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.snapshot_label_device),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }
        }

        if (userTags.isNotEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                userTags.forEach { tagName ->
                    ExpressiveTagChip(
                        label = tagName,
                        selected = false,
                        tagColorArgb = tagColorsByName[tagName.lowercase()]
                    )
                }
            }
        }
    }
}

private data class ParsedSnapshotTime(
    val instant: java.time.Instant?,
    val localDateTime: String
)

private fun parseSnapshotHeaderTime(rawTime: String): ParsedSnapshotTime {
    return try {
        val instant = try {
            java.time.OffsetDateTime.parse(rawTime).toInstant()
        } catch (_: Exception) {
            java.time.Instant.parse(rawTime)
        }
        val localZoned = instant.atZone(java.time.ZoneId.systemDefault())
        val formatter = java.time.format.DateTimeFormatter.ofLocalizedDateTime(
            java.time.format.FormatStyle.MEDIUM,
            java.time.format.FormatStyle.SHORT
        )
        ParsedSnapshotTime(instant = instant, localDateTime = formatter.format(localZoned))
    } catch (_: Exception) {
        ParsedSnapshotTime(instant = null, localDateTime = rawTime)
    }
}

private fun formatRelativeSnapshotTime(
    instant: java.time.Instant,
    now: java.time.Instant,
    context: android.content.Context
): String? {
    val duration = java.time.Duration.between(instant, now)
    if (duration.isNegative) return null
    return when {
        duration.toMinutes() < 1 -> context.getString(R.string.time_just_now)
        duration.toHours() < 1 -> {
            val mins = duration.toMinutes().toInt()
            context.resources.getQuantityString(R.plurals.time_mins_ago, mins, mins)
        }
        duration.toDays() < 1 -> {
            val hours = duration.toHours().toInt()
            context.resources.getQuantityString(R.plurals.time_hours_ago, hours, hours)
        }
        duration.toDays() < 30 -> {
            val days = duration.toDays().toInt()
            context.resources.getQuantityString(R.plurals.time_days_ago, days, days)
        }
        duration.toDays() < 365 -> {
            val months = (duration.toDays() / 30).toInt()
            context.resources.getQuantityString(R.plurals.time_months_ago, months, months)
        }
        else -> {
            val years = (duration.toDays() / 365).toInt()
            context.resources.getQuantityString(R.plurals.time_years_ago, years, years)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackedUpAppItem(
    detail: BackupDetail,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
) {
    val context = LocalContext.current
    val notAvailable = stringResource(R.string.not_available)
    val apkLabel = stringResource(R.string.backup_type_apk)
    val dataLabel = stringResource(R.string.backup_type_data)
    val deDataLabel = stringResource(R.string.backup_type_device_protected_data)
    val extDataLabel = stringResource(R.string.backup_type_external_data)
    val obbLabel = stringResource(R.string.backup_item_obb)
    val mediaLabel = stringResource(R.string.backup_item_media)

    val badges = remember(detail, context, apkLabel, dataLabel, deDataLabel, extDataLabel, obbLabel, mediaLabel) {
        detail.backedUpItems.map { item ->
            val sizeKey = when (item) {
                apkLabel -> "apk"
                dataLabel -> "data"
                deDataLabel -> "user_de"
                extDataLabel -> "external_data"
                obbLabel -> "obb"
                mediaLabel -> "media"
                else -> null
            }
            val size = sizeKey?.let { detail.detailedSizes[it] }
            if (size != null) {
                "$item (${Formatter.formatShortFileSize(context, size)})"
            } else {
                item
            }
        }
    }

    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        colors = expressiveListItemColors(),
        verticalAlignment = Alignment.Top,
        leadingContent = {
            AsyncImage(
                model = detail.appInfo.icon,
                contentDescription = null,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
        },
        supportingContent = {
            Column {
                val versionInfo = detail.versionName ?: notAvailable
                val sizeInfo = detail.backupSize?.let { Formatter.formatShortFileSize(context, it) } ?: notAvailable
                Text(
                    text = stringResource(R.string.snapshot_version_size, versionInfo, sizeInfo),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (badges.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        badges.forEach { labelText ->
                            ExpressiveLabel(text = labelText)
                        }
                    }
                }
            }
        },
        content = {
            Text(
                text = detail.appInfo.name,
                style = MaterialTheme.typography.titleMediumEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConfirmForgetDialog(
    isForgetting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int = 1
) {
    val forgettingDescription = stringResource(R.string.snapshot_forgetting)
    val titleText = if (count > 1) {
        pluralStringResource(R.plurals.dialog_forget_snapshots_title, count, count)
    } else {
        stringResource(R.string.dialog_forget_snapshot_title)
    }
    val messageText = if (count > 1) {
        pluralStringResource(R.plurals.dialog_forget_snapshots_message, count, count)
    } else {
        stringResource(R.string.dialog_forget_snapshot_message)
    }

    AlertDialog(
        onDismissRequest = {
            if (!isForgetting) {
                onDismiss()
            }
        },
        title = { Text(titleText) },
        text = { Text(messageText) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shapes = ButtonDefaults.shapes(),
                enabled = !isForgetting,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = if (isForgetting) {
                    Modifier.semantics { contentDescription = forgettingDescription }
                } else {
                    Modifier
                }
            ) {
                if (isForgetting) {
                    LoadingIndicator(
                        modifier = Modifier
                            .size(24.dp)
                            .semantics { contentDescription = forgettingDescription },
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(stringResource(R.string.action_forget))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
                enabled = !isForgetting
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ForgetErrorDialog(
    errorMessage: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_forget_snapshot_failed_title)) },
        text = {
            SelectionContainer {
                Text(
                    text = errorMessage,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes()
            ) {
                Text(stringResource(R.string.action_ok))
            }
        },
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackedUpCustomDirItem(
    path: String,
    metadata: io.github.hddq.restoid.model.CustomDirectoryMetadata,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
) {
    val context = LocalContext.current
    metadata.isDirectory?.let { isDirectory ->
        BackedUpCustomDirItemContent(path, metadata, isDirectory, context, shapes, modifier)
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
    BackedUpCustomDirItemContent(path, metadata, isDirectory, context, shapes, modifier)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BackedUpCustomDirItemContent(
    path: String,
    metadata: io.github.hddq.restoid.model.CustomDirectoryMetadata,
    isDirectory: Boolean,
    context: android.content.Context,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier
) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    var titleOverflows by remember(path) { mutableStateOf(false) }
    var subtitleOverflows by remember(path, metadata.size) { mutableStateOf(false) }
    val canExpand = titleOverflows || subtitleOverflows
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copiedText = stringResource(R.string.path_copied_to_clipboard)
    val copyPath: () -> Unit = {
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Path", path)))
            Toast.makeText(context, copiedText, Toast.LENGTH_SHORT).show()
        }
    }
    val leadingSlot: @Composable () -> Unit = {
        Icon(
            if (isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
    }
    val supportingSlot: @Composable () -> Unit = {
        val sizeInfo = Formatter.formatShortFileSize(context, metadata.size)
        Text(
            stringResource(R.string.progress_size) + ": " + sizeInfo + " • " + path,
            style = MaterialTheme.typography.bodySmall,
            maxLines = if (isExpanded) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!isExpanded) {
                    subtitleOverflows = result.hasVisualOverflow
                }
            }
        )
    }
    val trailingSlot: (@Composable () -> Unit)? = if (canExpand || isExpanded) {
        {
            Icon(
                imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (isExpanded) stringResource(R.string.action_collapse) else stringResource(R.string.action_expand),
                modifier = Modifier.size(20.dp)
            )
        }
    } else {
        null
    }
    val contentSlot: @Composable () -> Unit = {
        Text(
            path.substringAfterLast("/").ifEmpty { path },
            style = MaterialTheme.typography.titleMediumEmphasized,
            maxLines = if (isExpanded) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!isExpanded) {
                    titleOverflows = result.hasVisualOverflow
                }
            }
        )
    }

    SegmentedListItem(
        onClick = {
            if (canExpand || isExpanded) {
                isExpanded = !isExpanded
            }
        },
        onLongClick = copyPath,
        shapes = shapes,
        modifier = modifier.animateContentSize(),
        colors = expressiveListItemColors(),
        verticalAlignment = if (isExpanded) Alignment.Top else Alignment.CenterVertically,
        leadingContent = leadingSlot,
        supportingContent = supportingSlot,
        trailingContent = trailingSlot,
        content = contentSlot
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackedUpContactsItem(
    metadata: ContactsBackupMetadata,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
) {
    val context = LocalContext.current
    val countText = pluralStringResource(R.plurals.device_data_contacts_count, metadata.count, metadata.count)
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                Icons.Outlined.Contacts,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        supportingContent = {
            Text(
                stringResource(R.string.device_data_contacts_count_size, countText, sizeText),
                style = MaterialTheme.typography.bodySmall
            )
        },
        content = {
            Text(
                stringResource(R.string.device_data_contacts),
                style = MaterialTheme.typography.titleMediumEmphasized
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackedUpCallLogsItem(
    metadata: CallLogsBackupMetadata,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
) {
    val context = LocalContext.current
    val countText = pluralStringResource(R.plurals.device_data_call_logs_count, metadata.count, metadata.count)
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                Icons.Outlined.Call,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        supportingContent = {
            Text(
                stringResource(R.string.device_data_call_logs_count_size, countText, sizeText),
                style = MaterialTheme.typography.bodySmall
            )
        },
        content = {
            Text(
                stringResource(R.string.device_data_call_logs),
                style = MaterialTheme.typography.titleMediumEmphasized
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackedUpMessagesItem(
    metadata: MessagesBackupMetadata,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
) {
    val context = LocalContext.current
    val smsText = pluralStringResource(R.plurals.device_data_sms_count, metadata.smsCount, metadata.smsCount)
    val countText = if (metadata.mmsCount > 0) {
        val mmsText = pluralStringResource(R.plurals.device_data_mms_count, metadata.mmsCount, metadata.mmsCount)
        stringResource(R.string.device_data_messages_sms_mms_count, smsText, mmsText)
    } else {
        smsText
    }
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                Icons.Outlined.Sms,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        supportingContent = {
            Text(
                stringResource(R.string.device_data_sms_count_size, countText, sizeText),
                style = MaterialTheme.typography.bodySmall
            )
        },
        content = {
            Text(
                stringResource(R.string.device_data_messages),
                style = MaterialTheme.typography.titleMediumEmphasized
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackedUpHealthConnectItem(
    metadata: HealthConnectBackupMetadata,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
) {
    val context = LocalContext.current
    val countText = pluralStringResource(R.plurals.device_data_health_connect_records_count, metadata.count, metadata.count)
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                Icons.Outlined.MonitorHeart,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        supportingContent = {
            Text(
                stringResource(R.string.device_data_health_connect_count_size, countText, sizeText),
                style = MaterialTheme.typography.bodySmall
            )
        },
        content = {
            Text(
                stringResource(R.string.device_data_health_connect),
                style = MaterialTheme.typography.titleMediumEmphasized
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackedUpSoftkeystoreIdentityItem(
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
) {
    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                Icons.Outlined.Key,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        content = {
            Text(
                stringResource(R.string.run_tasks_softkeystore_identity_subtitle),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackedUpAndroidSettingsItem(
    metadata: io.github.hddq.restoid.model.AndroidSettingsBackupMetadata,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
) {
    val context = LocalContext.current
    val countText = pluralStringResource(R.plurals.device_data_android_settings_count, metadata.count, metadata.count)
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                Icons.Outlined.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        supportingContent = {
            Text(
                stringResource(R.string.device_data_android_settings_count_size, countText, sizeText),
                style = MaterialTheme.typography.bodySmall
            )
        },
        content = {
            Text(
                stringResource(R.string.device_data_android_settings),
                style = MaterialTheme.typography.titleMediumEmphasized
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackedUpWifiNetworksItem(
    metadata: io.github.hddq.restoid.model.WifiNetworksBackupMetadata,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
) {
    val context = LocalContext.current
    val countText = pluralStringResource(R.plurals.device_data_wifi_networks_count, metadata.count, metadata.count)
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    val baseSummary = stringResource(R.string.device_data_wifi_networks_count_size, countText, sizeText)
    val summaryText = if (metadata.skippedCount > 0) {
        val skippedText = pluralStringResource(
            R.plurals.device_data_wifi_networks_skipped_count,
            metadata.skippedCount,
            metadata.skippedCount
        )
        "$baseSummary • $skippedText"
    } else {
        baseSummary
    }
    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                Icons.Outlined.Wifi,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        supportingContent = {
            Text(
                summaryText,
                style = MaterialTheme.typography.bodySmall
            )
        },
        content = {
            Text(
                stringResource(R.string.device_data_wifi_networks),
                style = MaterialTheme.typography.titleMediumEmphasized
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackedUpWallpaperItem(
    metadata: io.github.hddq.restoid.model.WallpaperBackupMetadata,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
) {
    val context = LocalContext.current
    val targetText = when {
        metadata.hasHome && (metadata.hasLock || metadata.lockSharesHome) -> stringResource(R.string.device_data_wallpaper_home_and_lock)
        metadata.hasLock -> stringResource(R.string.device_data_wallpaper_lock)
        else -> stringResource(R.string.device_data_wallpaper_home)
    }
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    val summaryText = stringResource(R.string.device_data_wallpaper_summary_size, targetText, sizeText)
    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                Icons.Outlined.Wallpaper,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        supportingContent = {
            Text(
                summaryText,
                style = MaterialTheme.typography.bodySmall
            )
        },
        content = {
            Text(
                stringResource(R.string.device_data_wallpaper),
                style = MaterialTheme.typography.titleMediumEmphasized
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackedUpCalendarItem(
    metadata: CalendarBackupMetadata,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
) {
    val context = LocalContext.current
    val eventsText = pluralStringResource(R.plurals.device_data_calendar_events_count, metadata.count, metadata.count)
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    val summaryText = metadata.calendarCount?.let { calCount ->
        val calendarsText = pluralStringResource(R.plurals.device_data_calendar_calendars_count, calCount, calCount)
        stringResource(R.string.device_data_calendar_calendars_events_size, calendarsText, eventsText, sizeText)
    } ?: stringResource(R.string.device_data_calendar_count_size, eventsText, sizeText)
    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                Icons.Outlined.CalendarMonth,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        supportingContent = {
            Text(
                summaryText,
                style = MaterialTheme.typography.bodySmall
            )
        },
        content = {
            Text(
                stringResource(R.string.device_data_calendar),
                style = MaterialTheme.typography.titleMediumEmphasized
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Preview(name = "Snapshot Details Apps Preview", showBackground = true)
@Composable
private fun BackedUpAppItemPreview() {
    io.github.hddq.restoid.ui.theme.RestoidTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SnapshotDetailsHeader(
                    snapshot = SnapshotInfo(
                        id = "a1b2c3d4e5f67890",
                        time = "2026-11-10T14:30:00Z",
                        paths = listOf("/data/app/org.fdroid.fdroid"),
                        tags = emptyList(),
                        hostname = "Pixel-8"
                    )
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
                ) {
                    BackedUpAppItem(
                        detail = BackupDetail(
                            appInfo = io.github.hddq.restoid.model.AppInfo(
                                name = "F-Droid",
                                packageName = "org.fdroid.fdroid",
                                versionName = "1.20.0",
                                versionCode = 1020050,
                                icon = android.graphics.drawable.ColorDrawable(0xFF1E88E5.toInt()),
                                apkPaths = emptyList(),
                                isSelected = true,
                                firstInstallTime = 0L
                            ),
                            backedUpItems = listOf("APK", "Data", "Device Protected Data", "External Data"),
                            versionName = "1.20.0",
                            versionCode = 1020050,
                            backupSize = 42_500_000L,
                            isDowngrade = false,
                            isInstalled = true,
                            detailedSizes = mapOf(
                                "apk" to 12_500_000L,
                                "data" to 28_000_000L,
                                "user_de" to 4_096L,
                                "external_data" to 1_995_904L
                            )
                        ),
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2)
                    )
                    BackedUpAppItem(
                        detail = BackupDetail(
                            appInfo = io.github.hddq.restoid.model.AppInfo(
                                name = "K-9 Mail",
                                packageName = "com.fsck.k9",
                                versionName = "6.802",
                                versionCode = 39002,
                                icon = android.graphics.drawable.ColorDrawable(0xFF43A047.toInt()),
                                apkPaths = emptyList(),
                                isSelected = true,
                                firstInstallTime = 0L
                            ),
                            backedUpItems = listOf("APK", "Data"),
                            versionName = "6.802",
                            versionCode = 39002,
                            backupSize = 85_200_000L,
                            isDowngrade = false,
                            isInstalled = true,
                            detailedSizes = mapOf(
                                "apk" to 32_000_000L,
                                "data" to 53_200_000L
                            )
                        ),
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2)
                    )
                }
            }
        }
    }
}

// Keeps a hostile snapshot's tag list out of the saved-instance Bundle (TransactionTooLargeException).
private const val MAX_SAVED_TAG_DRAFT_CHARS = 16_384

private val cappedTagDraftSaver = Saver<List<String>?, ArrayList<String>>(
    save = { draft -> draft?.takeIf { it.sumOf(String::length) <= MAX_SAVED_TAG_DRAFT_CHARS }?.let(::ArrayList) },
    restore = { it }
)
