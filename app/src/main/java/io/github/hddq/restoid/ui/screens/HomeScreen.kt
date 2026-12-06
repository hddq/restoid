package io.github.hddq.restoid.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Deselect
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import io.github.hddq.restoid.ui.components.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.OperationRuntimeState
import io.github.hddq.restoid.data.OperationType
import io.github.hddq.restoid.data.ResticState
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupTagRules
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.ui.components.ExpressiveInfoFooter
import io.github.hddq.restoid.ui.components.ExpressiveLabel
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.ExpressiveSwipeActionRow
import io.github.hddq.restoid.ui.components.ExpressiveTagChip
import io.github.hddq.restoid.ui.components.PasswordDialog
import io.github.hddq.restoid.ui.components.SshPrivateKeyField
import io.github.hddq.restoid.ui.components.SwipeAction
import io.github.hddq.restoid.ui.components.TagColorDot
import io.github.hddq.restoid.ui.components.UsernamePasswordDialog
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.components.swipeActionHint
import coil.compose.AsyncImage
import io.github.hddq.restoid.ui.home.HomeAuthFailure
import io.github.hddq.restoid.ui.home.CredentialPrompt
import io.github.hddq.restoid.ui.home.HomeCredentialPrompt
import io.github.hddq.restoid.ui.home.HomeUiState
import io.github.hddq.restoid.ui.home.SnapshotWithMetadata
import io.github.hddq.restoid.ui.home.extractAvailableFilterTags
import io.github.hddq.restoid.ui.home.filterSnapshotsByTags

private fun homeCredentialsSaveLabel(prompt: HomeCredentialPrompt): Int {
    return if (prompt == HomeCredentialPrompt.S3_CREDENTIALS) R.string.action_save_passwords else R.string.save_credentials
}

@Composable
private fun HomeCenteredStatus(
    minHeight: Dp,
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    action: (@Composable () -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = minHeight),
        contentAlignment = Alignment.Center
    ) {
        ExpressiveEmptyState(
            icon = icon,
            title = title,
            subtitle = subtitle,
            iconTint = iconTint,
            titleColor = titleColor,
            action = action
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(
    onSnapshotClick: (String) -> Unit,
    uiState: HomeUiState,
    onRefresh: () -> Unit,
    onCheckStoragePermission: () -> Unit = {},
    onPasswordEntered: (String, Boolean) -> Unit,
    onSftpPasswordEntered: (String, String, Boolean) -> Unit,
    onRestCredentialsEntered: (String, String, Boolean) -> Unit,
    onS3CredentialsEntered: (String, String, Boolean) -> Unit,
    onRetryRepositoryPasswordEntry: () -> Unit,
    onRetrySftpPasswordEntry: () -> Unit,
    onRetryRestCredentialsEntry: () -> Unit,
    onRetryS3CredentialsEntry: () -> Unit,
    onDismissCredentialPrompt: () -> Unit,
    onRestoreSnapshotClick: (String) -> Unit = {},
    onRequestForgetSnapshot: (String) -> Unit = {},
    onRequestForgetSelectedSnapshots: () -> Unit = {},
    onConfirmForgetSnapshot: () -> Unit = {},
    onDismissForgetDialog: () -> Unit = {},
    onDismissForgetErrorDialog: () -> Unit = {},
    onToggleSnapshotSelection: (String) -> Unit = {},
    onSelectAllSnapshots: (Collection<String>) -> Unit = {},
    onClearSnapshotSelection: () -> Unit = {},
    onOpenOperationProgress: () -> Unit = {},
    onForceStopOperation: () -> Unit = {},
    onToggleFilterTag: (String) -> Unit = {},
    onClearFilterTags: () -> Unit = {},
    onRefreshRepoTags: () -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    var showForceStopDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val application = context.applicationContext as io.github.hddq.restoid.RestoidApplication
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val currentOnCheckStoragePermission by rememberUpdatedState(onCheckStoragePermission)
    val currentOnRefreshRepoTags by rememberUpdatedState(onRefreshRepoTags)
    var nowEpochMinute by remember { mutableLongStateOf(System.currentTimeMillis() / 60_000L) }
    val activeOp = uiState.activeOperation
    val isOperationActive = activeOp.isRunning || activeOp.stopRequested
    val currentIsOperationActive by rememberUpdatedState(isOperationActive)
    val smsRoleManager = remember(context) { io.github.hddq.restoid.data.SmsRoleManager(context) }
    var isDefaultSmsApp by remember { mutableStateOf(smsRoleManager.isDefaultSmsApp()) }
    var previousDefaultSmsAppLabel by remember { mutableStateOf(smsRoleManager.getSavedPreviousDefaultSmsAppLabel()) }
    var canAutoRestoreDefaultSms by remember { mutableStateOf(false) }
    var isRestoringDefaultSms by remember { mutableStateOf(false) }

    fun refreshDefaultSmsStatus() {
        val held = smsRoleManager.isDefaultSmsApp()
        isDefaultSmsApp = held
        if (held) {
            previousDefaultSmsAppLabel = smsRoleManager.getSavedPreviousDefaultSmsAppLabel()
        } else {
            previousDefaultSmsAppLabel = null
            canAutoRestoreDefaultSms = false
            if (!currentIsOperationActive) {
                smsRoleManager.clearSavedPreviousDefaultSmsPackage()
                application.notificationRepository.cancelDefaultSmsWarningNotification()
            }
        }
    }

    LaunchedEffect(isDefaultSmsApp, previousDefaultSmsAppLabel) {
        canAutoRestoreDefaultSms = if (isDefaultSmsApp && smsRoleManager.getSavedPreviousDefaultSmsPackage() != null) {
            withContext(Dispatchers.IO) { smsRoleManager.canAutoSwapRole() }
        } else {
            false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nowEpochMinute = System.currentTimeMillis() / 60_000L
                currentOnCheckStoragePermission()
                currentOnRefreshRepoTags()
                refreshDefaultSmsStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                nowEpochMinute = System.currentTimeMillis() / 60_000L
                val millisIntoMinute = System.currentTimeMillis() % 60_000L
                delay((60_000L - millisIntoMinute).coerceAtLeast(1_000L))
            }
        }
    }
    val isSelectionMode = uiState.selectedSnapshotIds.isNotEmpty()
    val hapticFeedback = LocalHapticFeedback.current

    BackHandler(enabled = isSelectionMode) {
        onClearSnapshotSelection()
    }

    LaunchedEffect(isOperationActive) {
        if (!isOperationActive) {
            showForceStopDialog = false
            refreshDefaultSmsStatus()
        }
    }

    val sortedSnapshots = remember(uiState.snapshotsWithMetadata) {
        uiState.snapshotsWithMetadata.sortedByDescending { it.snapshotInfo.time }
    }
    val availableFilterTags = remember(uiState.snapshotsWithMetadata) {
        extractAvailableFilterTags(uiState.snapshotsWithMetadata)
    }
    val filteredSnapshots = remember(sortedSnapshots, uiState.selectedFilterTags) {
        filterSnapshotsByTags(sortedSnapshots, uiState.selectedFilterTags)
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (isOperationActive) {
                ActiveOperationBanner(
                    activeOp = activeOp,
                    onOpenOperationProgress = onOpenOperationProgress,
                    onForceStopClick = { showForceStopDialog = true },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
                )
            } else if (isDefaultSmsApp) {
                DefaultSmsAppWarningBanner(
                    previousAppLabel = previousDefaultSmsAppLabel,
                    canAutoRestore = canAutoRestoreDefaultSms,
                    isRestoring = isRestoringDefaultSms,
                    onActionClick = {
                        if (isRestoringDefaultSms) return@DefaultSmsAppWarningBanner
                        if (canAutoRestoreDefaultSms) {
                            isRestoringDefaultSms = true
                            coroutineScope.launch {
                                val restored = smsRoleManager.restorePreviousDefaultSmsAppPrivileged()
                                isRestoringDefaultSms = false
                                refreshDefaultSmsStatus()
                                if (!restored) {
                                    smsRoleManager.openDefaultAppsSettings(context)
                                }
                            }
                        } else {
                            smsRoleManager.openDefaultAppsSettings(context)
                        }
                    },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
                )
            }

            val fallbackColorArgb = MaterialTheme.colorScheme.outline.toArgb()

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val emptyStateMinHeight = (maxHeight - 96.dp).coerceAtLeast(0.dp)
            val maxIconsPossible = remember(maxWidth) {
                val contentWidth = (maxWidth - 64.dp).coerceAtLeast(32.dp)
                val iconSize = 32.dp
                val spacing = 8.dp
                ((contentWidth + spacing) / (iconSize + spacing)).toInt().coerceAtLeast(1)
            }

            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize()
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        top = 8.dp,
                        end = 16.dp,
                        bottom = 88.dp + contentPadding.calculateBottomPadding()
                    )
                ) {
                    when {
                    uiState.selectedRepo == null -> {
                        item(key = "no_repo_selected") {
                            HomeCenteredStatus(
                                minHeight = emptyStateMinHeight,
                                icon = Icons.Outlined.Storage,
                                title = stringResource(R.string.no_repository_selected_title),
                                subtitle = stringResource(R.string.no_repository_selected_hint)
                            )
                        }
                    }
                    uiState.resticState !is ResticState.Installed -> {
                        item(key = "restic_not_available") {
                            HomeCenteredStatus(
                                minHeight = emptyStateMinHeight,
                                icon = Icons.Outlined.ErrorOutline,
                                title = stringResource(R.string.restic_not_available_check_settings),
                                iconTint = MaterialTheme.colorScheme.error.copy(alpha = 0.75f),
                                titleColor = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    uiState.isLoading && (uiState.snapshotsWithMetadata.isEmpty() || !uiState.isRefreshing) -> {
                        item(key = "loading") {
                            Box(
                                modifier = Modifier.fillParentMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                LoadingIndicator()
                            }
                        }
                    }
                uiState.error != null -> {
                    val errorMessage = uiState.error
                    item(key = "error_content") {
                        HomeCenteredStatus(
                            minHeight = emptyStateMinHeight,
                            icon = Icons.Outlined.ErrorOutline,
                            title = stringResource(R.string.error_with_message, errorMessage),
                            iconTint = MaterialTheme.colorScheme.error.copy(alpha = 0.75f),
                            titleColor = MaterialTheme.colorScheme.error,
                            action = when {
                                uiState.isMissingLocalPermissions -> {
                                    {
                                        val buttonHeight = ButtonDefaults.MediumContainerHeight
                                        Button(
                                            onClick = {
                                                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                                        data = Uri.parse("package:${context.packageName}")
                                                    }
                                                } else {
                                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                        data = Uri.parse("package:${context.packageName}")
                                                    }
                                                }
                                                try {
                                                    context.startActivity(intent)
                                                } catch (_: Exception) {
                                                }
                                            },
                                            shapes = ButtonDefaults.shapesFor(buttonHeight),
                                            contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                                            modifier = Modifier.heightIn(min = buttonHeight)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.action_grant),
                                                style = ButtonDefaults.textStyleFor(buttonHeight)
                                            )
                                        }
                                    }
                                }
                                uiState.authFailure != null -> {
                                    val (labelRes, onClick) = when (uiState.authFailure) {
                                        HomeAuthFailure.REPOSITORY_PASSWORD ->
                                            R.string.action_enter_password_again to onRetryRepositoryPasswordEntry
                                        HomeAuthFailure.SFTP_PASSWORD ->
                                            R.string.action_enter_sftp_password_again to onRetrySftpPasswordEntry
                                        HomeAuthFailure.REST_CREDENTIALS ->
                                            R.string.action_enter_rest_credentials_again to onRetryRestCredentialsEntry
                                        HomeAuthFailure.S3_CREDENTIALS ->
                                            R.string.action_enter_s3_credentials_again to onRetryS3CredentialsEntry
                                    }
                                    {
                                        val buttonHeight = ButtonDefaults.MediumContainerHeight
                                        Button(
                                            onClick = onClick,
                                            shapes = ButtonDefaults.shapesFor(buttonHeight),
                                            contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                                            modifier = Modifier.heightIn(min = buttonHeight)
                                        ) {
                                            Text(
                                                text = stringResource(labelRes),
                                                style = ButtonDefaults.textStyleFor(buttonHeight)
                                            )
                                        }
                                    }
                                }
                                else -> null
                            }
                        )
                    }
                }
                uiState.openPrompt != null -> {
                    item(key = "open_prompt") {
                        val (labelRes, onClick) = when (uiState.openPrompt) {
                            HomeCredentialPrompt.REPOSITORY_PASSWORD ->
                                R.string.action_open_repository to onRetryRepositoryPasswordEntry
                            HomeCredentialPrompt.SFTP_PASSWORD ->
                                R.string.action_open_sftp to onRetrySftpPasswordEntry
                            HomeCredentialPrompt.REST_CREDENTIALS ->
                                R.string.action_open_rest to onRetryRestCredentialsEntry
                            HomeCredentialPrompt.S3_CREDENTIALS ->
                                R.string.action_open_s3 to onRetryS3CredentialsEntry
                        }
                        HomeCenteredStatus(
                            minHeight = emptyStateMinHeight,
                            icon = Icons.Outlined.Lock,
                            title = stringResource(R.string.home_open_needed_message),
                            action = {
                                val buttonHeight = ButtonDefaults.MediumContainerHeight
                                Button(
                                    onClick = onClick,
                                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                                    modifier = Modifier.heightIn(min = buttonHeight)
                                ) {
                                    Text(
                                        text = stringResource(labelRes),
                                        style = ButtonDefaults.textStyleFor(buttonHeight)
                                    )
                                }
                            }
                        )
                    }
                }
                uiState.snapshotsWithMetadata.isEmpty() -> {
                    item(key = "empty_snapshots") {
                        HomeCenteredStatus(
                            minHeight = emptyStateMinHeight,
                            icon = Icons.Outlined.History,
                            title = stringResource(R.string.no_snapshots_found_for_repository),
                            subtitle = stringResource(R.string.no_snapshots_found_hint)
                        )
                    }
                }
                else -> {
                    if (availableFilterTags.isNotEmpty()) {
                        item(key = "tag_filter_bar", contentType = "tag_filter_bar") {
                            LazyRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(
                                    items = availableFilterTags,
                                    key = { it }
                                ) { tagName ->
                                    ExpressiveTagChip(
                                        label = tagName,
                                        selected = tagName in uiState.selectedFilterTags,
                                        tagColorArgb = uiState.repoTagsByName[tagName]?.colorArgb,
                                        onClick = { onToggleFilterTag(tagName) }
                                    )
                                }
                            }
                        }
                    }
                    if (filteredSnapshots.isEmpty()) {
                        item(key = "empty_filtered_snapshots") {
                            HomeCenteredStatus(
                                minHeight = emptyStateMinHeight,
                                icon = Icons.Outlined.FilterAltOff,
                                title = stringResource(R.string.home_no_matching_snapshots_title),
                                action = {
                                    val buttonHeight = ButtonDefaults.MediumContainerHeight
                                    Button(
                                        onClick = onClearFilterTags,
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
                    } else {
                        item(key = "snapshots_header", contentType = "snapshots_header") {
                            ExpressiveSectionHeader(
                                title = pluralStringResource(
                                    R.plurals.snapshots_count,
                                    filteredSnapshots.size,
                                    filteredSnapshots.size
                                )
                            )
                        }
                        itemsIndexed(
                            items = filteredSnapshots,
                            key = { _, item -> item.snapshotInfo.id },
                            contentType = { _, _ -> "snapshot_item" }
                        ) { index, item ->
                            val userTagColors = remember(item.snapshotInfo.tags, uiState.repoTagsByName, fallbackColorArgb) {
                                BackupTagRules.filterUserTags(item.snapshotInfo.tags).map { tagName ->
                                    uiState.repoTagsByName[tagName]?.colorArgb ?: fallbackColorArgb
                                }
                            }
                            val isSelected = item.snapshotInfo.id in uiState.selectedSnapshotIds
                            SnapshotItem(
                                snapshotWithMetadata = item,
                                apps = uiState.appInfoMap[item.snapshotInfo.id],
                                tagColors = userTagColors,
                                nowEpochMinute = nowEpochMinute,
                                maxIconsPossible = maxIconsPossible,
                                shapes = ListItemDefaults.segmentedShapes(
                                    index = index,
                                    count = filteredSnapshots.size
                                ),
                                selected = isSelected,
                                selectionMode = isSelectionMode,
                                onClick = {
                                    if (isSelectionMode) {
                                        onToggleSnapshotSelection(item.snapshotInfo.id)
                                    } else {
                                        onSnapshotClick(item.snapshotInfo.id)
                                    }
                                },
                                onLongClick = {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onToggleSnapshotSelection(item.snapshotInfo.id)
                                },
                                onRestoreClick = { onRestoreSnapshotClick(item.snapshotInfo.id) },
                                onForgetClick = { onRequestForgetSnapshot(item.snapshotInfo.id) },
                                modifier = Modifier
                                    .animateItem()
                                    .padding(bottom = if (index < filteredSnapshots.size - 1) ListItemDefaults.SegmentedGap else 0.dp)
                            )
                        }
                        item(key = "swipe_hint_footer", contentType = "swipe_hint_footer") {
                            ExpressiveInfoFooter(
                                text = swipeActionHint(R.string.home_swipe_hint)
                            )
                        }
                    }
                }
            }
        }
    }
    }
    }

        val motionScheme = MaterialTheme.motionScheme
        val selectedCount = uiState.selectedSnapshotIds.size
        val filteredSnapshotIds = remember(filteredSnapshots) {
            filteredSnapshots.map { it.snapshotInfo.id }
        }
        val allVisibleSelected = filteredSnapshotIds.isNotEmpty() &&
            filteredSnapshotIds.all { it in uiState.selectedSnapshotIds }

        AnimatedVisibility(
            visible = isSelectionMode,
            enter = slideInVertically(animationSpec = motionScheme.fastSpatialSpec()) { it } +
                fadeIn(animationSpec = motionScheme.fastEffectsSpec()),
            exit = slideOutVertically(animationSpec = motionScheme.fastSpatialSpec()) { it } +
                fadeOut(animationSpec = motionScheme.fastEffectsSpec()),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    bottom = contentPadding.calculateBottomPadding() + 16.dp,
                    start = 16.dp,
                    end = 16.dp
                )
        ) {
            HorizontalFloatingToolbar(
                expanded = true,
                colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                floatingActionButton = {
                    FloatingToolbarDefaults.VibrantFloatingActionButton(
                        onClick = onRequestForgetSelectedSnapshots,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.action_forget)
                        )
                    }
                }
            ) {
                IconButton(
                    onClick = onClearSnapshotSelection,
                    shapes = IconButtonDefaults.shapes()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_clear_selection)
                    )
                }
                Text(
                    text = pluralStringResource(
                        R.plurals.snapshots_selected_count,
                        selectedCount,
                        selectedCount
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                IconButton(
                    onClick = {
                        if (allVisibleSelected) {
                            onClearSnapshotSelection()
                        } else {
                            onSelectAllSnapshots(filteredSnapshotIds)
                        }
                    },
                    shapes = IconButtonDefaults.shapes()
                ) {
                    Icon(
                        imageVector = if (allVisibleSelected) Icons.Outlined.Deselect else Icons.Outlined.SelectAll,
                        contentDescription = stringResource(
                            if (allVisibleSelected) R.string.action_clear_selection else R.string.action_select_all
                        )
                    )
                }
            }
        }
    }

    if (showForceStopDialog && isOperationActive) {
        AlertDialog(
            onDismissRequest = { showForceStopDialog = false },
            title = { Text(stringResource(R.string.dialog_force_stop_operation_title)) },
            text = { Text(stringResource(R.string.dialog_force_stop_operation_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showForceStopDialog = false
                        onForceStopOperation()
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(
                        text = stringResource(R.string.action_force_stop),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showForceStopDialog = false },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (uiState.snapshotsPendingForget.isNotEmpty()) {
        ConfirmForgetDialog(
            isForgetting = uiState.isForgettingSnapshot,
            onConfirm = onConfirmForgetSnapshot,
            onDismiss = onDismissForgetDialog,
            count = uiState.snapshotsPendingForget.size
        )
    }

    if (uiState.forgetSnapshotError != null) {
        ForgetErrorDialog(
            errorMessage = uiState.forgetSnapshotError,
            onDismiss = onDismissForgetErrorDialog
        )
    }

    when (val prompt = uiState.credentialPrompt) {
        null -> Unit
        is CredentialPrompt.Password -> PasswordDialog(
            title = stringResource(R.string.repository_password_required),
            message = stringResource(R.string.enter_password_for_repository, prompt.repoKey),
            onPasswordEntered = onPasswordEntered,
            onDismiss = onDismissCredentialPrompt
        )

        is CredentialPrompt.Sftp -> if (prompt.keyAuthRequired) {
            var credentials by remember { mutableStateOf("") }
            val passphraseState = rememberTextFieldState()
            var passphraseVisible by remember { mutableStateOf(false) }
            var saveCredentials by remember { mutableStateOf(false) }
            var importErrorMessage by remember { mutableStateOf<String?>(null) }

            AlertDialog(
                onDismissRequest = onDismissCredentialPrompt,
                title = { Text(stringResource(R.string.sftp_key_required)) },
                text = {
                    Column {
                        Text(stringResource(R.string.enter_sftp_credentials_for_repository, prompt.repoKey))
                        Spacer(modifier = Modifier.height(16.dp))
                        SshPrivateKeyField(
                            value = credentials,
                            onValueChange = {
                                credentials = it
                                importErrorMessage = null
                            },
                            onImportError = { importErrorMessage = it },
                            label = stringResource(R.string.label_sftp_private_key),
                            placeholder = stringResource(R.string.placeholder_sftp_private_key),
                            isError = importErrorMessage != null,
                            supportingText = importErrorMessage?.let { message -> { Text(message) } },
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (prompt.keyPassphraseRequired) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedSecureTextField(
                                state = passphraseState,
                                label = { Text(stringResource(R.string.label_sftp_key_passphrase)) },
                                textObfuscationMode = if (passphraseVisible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                                trailingIcon = {
                                    val image = if (passphraseVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility
                                    val description = if (passphraseVisible) stringResource(R.string.cd_hide_password) else stringResource(R.string.cd_show_password)
                                    IconButton(
                                        onClick = { passphraseVisible = !passphraseVisible },
                                        shapes = IconButtonDefaults.shapes()
                                    ) {
                                        Icon(imageVector = image, contentDescription = description)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = saveCredentials,
                                onCheckedChange = { saveCredentials = it }
                            )
                            Text(stringResource(R.string.save_credentials))
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val passphrase = passphraseState.text.toString()
                            if (credentials.isNotBlank() && (!prompt.keyPassphraseRequired || passphrase.isNotBlank())) {
                                onSftpPasswordEntered(credentials, passphrase, saveCredentials)
                            }
                        },
                        shapes = ButtonDefaults.shapes(),
                        enabled = credentials.isNotBlank() && (!prompt.keyPassphraseRequired || passphraseState.text.isNotBlank())
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismissCredentialPrompt,
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            )
        } else {
            PasswordDialog(
                title = stringResource(R.string.sftp_password_required),
                message = stringResource(R.string.enter_sftp_password_for_repository, prompt.repoKey),
                onPasswordEntered = { password, save -> onSftpPasswordEntered(password, "", save) },
                onDismiss = onDismissCredentialPrompt
            )
        }

        is CredentialPrompt.Rest -> UsernamePasswordDialog(
            title = stringResource(R.string.rest_credentials_required),
            message = stringResource(R.string.enter_rest_credentials_for_repository, prompt.repoKey),
            usernameLabel = stringResource(R.string.label_rest_username),
            passwordLabel = stringResource(R.string.label_rest_password),
            onCredentialsEntered = onRestCredentialsEntered,
            onDismiss = onDismissCredentialPrompt,
            saveCredentialsLabel = stringResource(homeCredentialsSaveLabel(HomeCredentialPrompt.REST_CREDENTIALS))
        )

        is CredentialPrompt.S3 -> UsernamePasswordDialog(
            title = stringResource(R.string.s3_credentials_required),
            message = stringResource(R.string.enter_s3_credentials_for_repository, prompt.repoKey),
            usernameLabel = stringResource(R.string.label_s3_access_key_id),
            passwordLabel = stringResource(R.string.label_s3_secret_access_key),
            onCredentialsEntered = onS3CredentialsEntered,
            onDismiss = onDismissCredentialPrompt,
            saveCredentialsLabel = stringResource(homeCredentialsSaveLabel(HomeCredentialPrompt.S3_CREDENTIALS))
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DefaultSmsAppWarningBanner(
    previousAppLabel: String?,
    canAutoRestore: Boolean,
    isRestoring: Boolean,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bodyText = if (!previousAppLabel.isNullOrBlank()) {
        stringResource(R.string.home_default_sms_warning_message_with_app, previousAppLabel)
    } else {
        stringResource(R.string.home_default_sms_warning_message)
    }
    val actionLabel = if (canAutoRestore && !previousAppLabel.isNullOrBlank()) {
        stringResource(R.string.action_restore_default_sms_app)
    } else {
        stringResource(R.string.action_change_default_sms_app)
    }

    Card(
        onClick = onActionClick,
        enabled = !isRestoring,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Sms,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Column {
                    Text(
                        text = stringResource(R.string.home_default_sms_warning_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Text(
                        text = bodyText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
                onClick = onActionClick,
                enabled = !isRestoring,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            ) {
                Text(text = actionLabel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActiveOperationBanner(
    activeOp: OperationRuntimeState,
    onOpenOperationProgress: () -> Unit,
    onForceStopClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val opLabel = when (activeOp.operationType) {
        OperationType.BACKUP -> stringResource(R.string.operation_backup)
        OperationType.RUN_TASKS -> stringResource(R.string.operation_run_tasks)
        OperationType.RESTORE -> stringResource(R.string.operation_restore)
        OperationType.MAINTENANCE -> stringResource(R.string.operation_maintenance)
        null -> null
    }
    val cardTitle = if (opLabel != null) {
        stringResource(R.string.home_operation_running_title, opLabel)
    } else {
        stringResource(R.string.home_operation_running_default_title)
    }
    val stageSubtitle = activeOp.progress.stageTitle.takeIf { it.isNotBlank() }

    Card(
        onClick = onOpenOperationProgress,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LoadingIndicator(
                    modifier = Modifier.size(24.dp),
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Column {
                    Text(
                        text = cardTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    if (stageSubtitle != null) {
                        Text(
                            text = stageSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                        )
                    }
                    Text(
                        text = stringResource(R.string.home_operation_running_tap_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                    )
                }
            }
            TextButton(
                onClick = onForceStopClick,
                shapes = ButtonDefaults.shapes()
            ) {
                Text(
                    text = stringResource(R.string.action_force_stop),
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SnapshotItem(
    snapshotWithMetadata: SnapshotWithMetadata,
    apps: List<AppInfo>?,
    tagColors: List<Int> = emptyList(),
    nowEpochMinute: Long = System.currentTimeMillis() / 60_000L,
    maxIconsPossible: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
    colors: ListItemColors = expressiveListItemColors(),
    selected: Boolean = false,
    selectionMode: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onRestoreClick: (() -> Unit)? = null,
    onForgetClick: (() -> Unit)? = null,
    showMetadataStatusWhenMissing: Boolean = true,
    secondaryContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    statusContent: (@Composable () -> Unit)? = null
) {
    val snapshot = snapshotWithMetadata.snapshotInfo
    val context = androidx.compose.ui.platform.LocalContext.current

    val timeText = remember(snapshot.time, nowEpochMinute, context) {
        try {
            val instant = java.time.Instant.parse(snapshot.time)
            val now = java.time.Instant.now()
            val duration = java.time.Duration.between(instant, now)

            val relativeTime = when {
                duration.isNegative -> snapshot.time.take(10)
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
            relativeTime
        } catch (e: Exception) {
            snapshot.time.take(10)
        }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        ExpressiveSwipeActionRow(
            shape = shapes.shape,
            startToEndAction = if (!selectionMode) {
                onRestoreClick?.let { onRestore ->
                    SwipeAction(
                        icon = Icons.Outlined.Restore,
                        label = stringResource(R.string.screen_restore),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onTrigger = onRestore
                    )
                }
            } else {
                null
            },
            endToStartAction = if (!selectionMode) {
                onForgetClick?.let { onForget ->
                    SwipeAction(
                        icon = Icons.Outlined.Delete,
                        label = stringResource(R.string.action_forget),
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        onTrigger = onForget
                    )
                }
            } else {
                null
            }
        ) {
            SegmentedListItem(
                selected = selected,
                onClick = onClick,
                onLongClick = onLongClick,
                shapes = shapes,
                colors = colors,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
            SnapshotHeader(
                snapshotId = snapshot.id,
                hostname = snapshot.hostname,
                timeText = timeText,
                tagColors = tagColors,
                secondaryContentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else secondaryContentColor,
                selectionMode = selectionMode,
                selected = selected
            )

            statusContent?.invoke()

            val appCount = snapshotWithMetadata.metadata?.apps?.size ?: 0
            val customDirCount = snapshotWithMetadata.metadata?.customDirectories?.size ?: 0
            val hasContacts = snapshotWithMetadata.metadata?.deviceData?.contacts != null
            val hasCallLogs = snapshotWithMetadata.metadata?.deviceData?.callLogs != null
            val hasMessages = snapshotWithMetadata.metadata?.deviceData?.messages != null
            val hasCalendar = snapshotWithMetadata.metadata?.deviceData?.calendar != null
            val hasHealthConnect = snapshotWithMetadata.metadata?.deviceData?.healthConnect != null
            val hasAndroidSettings = snapshotWithMetadata.metadata?.deviceData?.androidSettings != null
            val hasWifiNetworks = snapshotWithMetadata.metadata?.deviceData?.wifiNetworks != null
            val totalCount = appCount + customDirCount +
                (if (hasContacts) 1 else 0) +
                (if (hasCallLogs) 1 else 0) +
                (if (hasMessages) 1 else 0) +
                (if (hasCalendar) 1 else 0) +
                (if (hasHealthConnect) 1 else 0) +
                (if (hasAndroidSettings) 1 else 0) +
                (if (hasWifiNetworks) 1 else 0)

            if (totalCount > 0 && maxIconsPossible > 0) {
                val iconSize = 32.dp
                val spacing = 8.dp
                val fixedBadges = buildList<@Composable () -> Unit> {
                    if (customDirCount > 0) {
                        add {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(iconSize)) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    tint = MaterialTheme.colorScheme.secondaryContainer
                                )
                                Text(
                                    text = customDirCount.toString(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    fun addDeviceBadge(icon: androidx.compose.ui.graphics.vector.ImageVector, descRes: Int) {
                        add {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(iconSize)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondaryContainer)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = stringResource(descRes),
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                    if (hasContacts) addDeviceBadge(Icons.Outlined.Contacts, R.string.device_data_contacts)
                    if (hasCallLogs) addDeviceBadge(Icons.Outlined.Call, R.string.device_data_call_logs)
                    if (hasMessages) addDeviceBadge(Icons.Outlined.Sms, R.string.device_data_messages)
                    if (hasCalendar) addDeviceBadge(Icons.Outlined.CalendarMonth, R.string.device_data_calendar)
                    if (hasHealthConnect) addDeviceBadge(Icons.Outlined.MonitorHeart, R.string.device_data_health_connect)
                    if (hasAndroidSettings) addDeviceBadge(Icons.Outlined.Tune, R.string.device_data_android_settings)
                    if (hasWifiNetworks) addDeviceBadge(Icons.Outlined.Wifi, R.string.device_data_wifi_networks)
                }

                val indicatorSlots = computeSnapshotIndicatorSlots(
                    maxIconsPossible = maxIconsPossible,
                    fixedBadgeCount = fixedBadges.size,
                    appCount = appCount,
                    availableAppIconCount = apps?.size ?: 0
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (apps != null && indicatorSlots.shownAppsCount > 0) {
                        apps.take(indicatorSlots.shownAppsCount).forEach { app ->
                            AsyncImage(
                                model = app.icon,
                                contentDescription = app.name,
                                modifier = Modifier.size(iconSize)
                            )
                        }
                    }
                    fixedBadges.take(indicatorSlots.shownFixedCount).forEach { badge ->
                        badge()
                    }
                    if (indicatorSlots.overflowCount > 0) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(iconSize)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                        ) {
                            Text(
                                text = "+${indicatorSlots.overflowCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            } else if (showMetadataStatusWhenMissing && snapshotWithMetadata.metadata == null) {
                Text(
                    text = stringResource(R.string.metadata_missing_or_corrupted),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else if (showMetadataStatusWhenMissing) {
                Text(
                    text = stringResource(R.string.no_app_info_for_snapshot),
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryContentColor
                )
            }
            }
        }
        }
    }
}

internal data class SnapshotIndicatorSlots(
    val shownFixedCount: Int,
    val shownAppsCount: Int,
    val overflowCount: Int
)

internal fun computeSnapshotIndicatorSlots(
    maxIconsPossible: Int,
    fixedBadgeCount: Int,
    appCount: Int,
    availableAppIconCount: Int
): SnapshotIndicatorSlots {
    if (maxIconsPossible <= 0) {
        return SnapshotIndicatorSlots(shownFixedCount = 0, shownAppsCount = 0, overflowCount = 0)
    }
    val clampedFixedCount = fixedBadgeCount.coerceAtLeast(0)
    val clampedAppCount = appCount.coerceAtLeast(0)
    val clampedAvailableAppIcons = availableAppIconCount.coerceIn(0, clampedAppCount)
    val unshownInstalledOrMissingApps = clampedAppCount - clampedAvailableAppIcons
    val hasOverflow = clampedFixedCount + clampedAvailableAppIcons > maxIconsPossible ||
        unshownInstalledOrMissingApps > 0
    val visibleSlots = if (hasOverflow) (maxIconsPossible - 1).coerceAtLeast(0) else maxIconsPossible
    val shownFixedCount = clampedFixedCount.coerceAtMost(visibleSlots)
    val shownAppsCount = clampedAvailableAppIcons.coerceAtMost((visibleSlots - shownFixedCount).coerceAtLeast(0))
    val overflowCount = (clampedAppCount - shownAppsCount) + (clampedFixedCount - shownFixedCount)
    return SnapshotIndicatorSlots(
        shownFixedCount = shownFixedCount,
        shownAppsCount = shownAppsCount,
        overflowCount = overflowCount
    )
}

internal const val SNAPSHOT_HEADER_ID_ROW_TAG = "snapshot_header_id_row"
internal const val SNAPSHOT_HEADER_CHEVRON_TAG = "snapshot_header_chevron"

internal data class SnapshotHeaderPlacement(
    val placeOnSingleLine: Boolean,
    val layoutWidth: Int,
    val layoutHeight: Int,
    val idRowX: Int,
    val idRowY: Int,
    val timeX: Int,
    val timeY: Int,
    val chevronX: Int,
    val chevronY: Int
)

internal fun computeSnapshotHeaderPlacement(
    maxWidth: Int,
    minHeight: Int,
    hasBoundedWidth: Boolean,
    idRowWidth: Int,
    idRowHeight: Int,
    singleLineTimeWidth: Int,
    timeWidth: Int,
    timeHeight: Int,
    chevronWidth: Int,
    chevronHeight: Int,
    minHorizontalGapPx: Int,
    chevronGapPx: Int,
    lineGapPx: Int
): SnapshotHeaderPlacement {
    val contentMaxWidth = if (hasBoundedWidth) {
        (maxWidth - chevronWidth - chevronGapPx).coerceAtLeast(0)
    } else {
        Int.MAX_VALUE
    }
    val placeOnSingleLine = !hasBoundedWidth || (
        idRowWidth.toLong() + minHorizontalGapPx + singleLineTimeWidth <= contentMaxWidth &&
            idRowWidth.toLong() + minHorizontalGapPx + timeWidth <= contentMaxWidth
        )
    val layoutWidth = if (hasBoundedWidth) {
        maxWidth
    } else {
        idRowWidth + minHorizontalGapPx + timeWidth + chevronGapPx + chevronWidth
    }
    val resolvedContentMaxWidth = (layoutWidth - chevronWidth - chevronGapPx).coerceAtLeast(0)

    return if (placeOnSingleLine) {
        val layoutHeight = maxOf(minHeight, idRowHeight, timeHeight, chevronHeight)
        SnapshotHeaderPlacement(
            placeOnSingleLine = true,
            layoutWidth = layoutWidth,
            layoutHeight = layoutHeight,
            idRowX = 0,
            idRowY = (layoutHeight - idRowHeight) / 2,
            timeX = (resolvedContentMaxWidth - timeWidth)
                .coerceAtLeast(idRowWidth + minHorizontalGapPx),
            timeY = (layoutHeight - timeHeight) / 2,
            chevronX = (layoutWidth - chevronWidth).coerceAtLeast(0),
            chevronY = (layoutHeight - chevronHeight) / 2
        )
    } else {
        val contentHeight = idRowHeight + lineGapPx + timeHeight
        val layoutHeight = maxOf(minHeight, contentHeight, chevronHeight)
        val contentTop = (layoutHeight - contentHeight) / 2
        SnapshotHeaderPlacement(
            placeOnSingleLine = false,
            layoutWidth = layoutWidth,
            layoutHeight = layoutHeight,
            idRowX = 0,
            idRowY = contentTop,
            timeX = 0,
            timeY = contentTop + idRowHeight + lineGapPx,
            chevronX = (layoutWidth - chevronWidth).coerceAtLeast(0),
            chevronY = (layoutHeight - chevronHeight) / 2
        )
    }
}

@Composable
internal fun SnapshotHeader(
    snapshotId: String,
    hostname: String?,
    timeText: String,
    tagColors: List<Int> = emptyList(),
    modifier: Modifier = Modifier,
    secondaryContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    selectionMode: Boolean = false,
    selected: Boolean = false
) {
    val density = LocalDensity.current
    val minHorizontalGapPx = with(density) { 8.dp.roundToPx() }
    val chevronGapPx = with(density) { 4.dp.roundToPx() }
    val lineGapPx = with(density) { 2.dp.roundToPx() }

    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Row(
                modifier = Modifier.testTag(SNAPSHOT_HEADER_ID_ROW_TAG),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = snapshotId.take(8),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    softWrap = false
                )
                hostname?.takeIf { it.isNotBlank() }?.let { host ->
                    Spacer(modifier = Modifier.width(6.dp))
                    ExpressiveLabel(
                        text = host,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .widthIn(max = 120.dp)
                    )
                }
                if (tagColors.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        tagColors.take(4).forEach { color ->
                            TagColorDot(colorArgb = color, size = 12.dp)
                        }
                        if (tagColors.size > 4) {
                            Text(
                                text = "+${tagColors.size - 4}",
                                style = MaterialTheme.typography.labelSmall,
                                color = secondaryContentColor
                            )
                        }
                    }
                }
            }
            Text(
                text = timeText,
                style = MaterialTheme.typography.bodyMedium,
                color = secondaryContentColor
            )
            if (selectionMode) {
                Icon(
                    imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary else secondaryContentColor,
                    modifier = Modifier
                        .size(20.dp)
                        .testTag(SNAPSHOT_HEADER_CHEVRON_TAG)
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = secondaryContentColor,
                    modifier = Modifier
                        .size(18.dp)
                        .testTag(SNAPSHOT_HEADER_CHEVRON_TAG)
                )
            }
        }
    ) { measurables, constraints ->
        val idRowMeasurable = measurables[0]
        val timeMeasurable = measurables[1]
        val chevronMeasurable = measurables[2]

        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val chevronPlaceable = chevronMeasurable.measure(looseConstraints)
        val contentMaxWidth = if (constraints.hasBoundedWidth) {
            (constraints.maxWidth - chevronPlaceable.width - chevronGapPx).coerceAtLeast(0)
        } else {
            Constraints.Infinity
        }
        val contentConstraints = looseConstraints.copy(maxWidth = contentMaxWidth)

        val idRowPlaceable = idRowMeasurable.measure(contentConstraints)
        val singleLineTimeWidth = timeMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val timePlaceable = timeMeasurable.measure(contentConstraints)

        val placement = computeSnapshotHeaderPlacement(
            maxWidth = constraints.maxWidth,
            minHeight = constraints.minHeight,
            hasBoundedWidth = constraints.hasBoundedWidth,
            idRowWidth = idRowPlaceable.width,
            idRowHeight = idRowPlaceable.height,
            singleLineTimeWidth = singleLineTimeWidth,
            timeWidth = timePlaceable.width,
            timeHeight = timePlaceable.height,
            chevronWidth = chevronPlaceable.width,
            chevronHeight = chevronPlaceable.height,
            minHorizontalGapPx = minHorizontalGapPx,
            chevronGapPx = chevronGapPx,
            lineGapPx = lineGapPx
        )

        layout(placement.layoutWidth, placement.layoutHeight) {
            idRowPlaceable.placeRelative(x = placement.idRowX, y = placement.idRowY)
            timePlaceable.placeRelative(x = placement.timeX, y = placement.timeY)
            chevronPlaceable.placeRelative(x = placement.chevronX, y = placement.chevronY)
        }
    }
}


