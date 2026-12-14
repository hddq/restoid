@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.updater

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.BuildConfig
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.screens.settings.components.SettingsToggleRow

@Composable
internal fun UpdateSettingsSectionContent(
    updateManager: AppUpdateManager,
    modifier: Modifier = Modifier
) {
    val state by updateManager.state.collectAsStateWithLifecycle()
    val autoCheckEnabled by updateManager.autoCheckEnabled.collectAsStateWithLifecycle()
    val includePrereleases by updateManager.includePrereleases.collectAsStateWithLifecycle()

    val isBusy = state is UpdateCheckState.Checking ||
        state is UpdateCheckState.Downloading ||
        state is UpdateCheckState.Verifying

    val statusText: String? = when (val current = state) {
        UpdateCheckState.Idle -> null
        UpdateCheckState.Checking -> stringResource(R.string.updates_status_checking)
        UpdateCheckState.UpToDate -> stringResource(R.string.updates_status_up_to_date)
        is UpdateCheckState.UpdateAvailable -> stringResource(
            R.string.updates_status_available,
            current.update.versionName
        )
        is UpdateCheckState.Downloading -> stringResource(R.string.updates_status_downloading)
        is UpdateCheckState.Verifying -> stringResource(R.string.updates_status_verifying)
        is UpdateCheckState.ReadyToInstall -> stringResource(
            R.string.updates_status_ready,
            current.update.versionName
        )
        is UpdateCheckState.Error -> current.message
    }

    val isError = state is UpdateCheckState.Error

    Column(modifier = modifier.fillMaxWidth()) {
        ExpressiveSectionHeader(title = stringResource(R.string.updates_section_title))
        ExpressiveCardGroup {
            SegmentedListItem(
                onClick = { updateManager.checkForUpdates(manual = true) },
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 3),
                verticalAlignment = Alignment.CenterVertically,
                colors = expressiveListItemColors(),
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdate,
                        contentDescription = null,
                        tint = when {
                            isError -> MaterialTheme.colorScheme.error
                            state is UpdateCheckState.UpdateAvailable ||
                                state is UpdateCheckState.ReadyToInstall -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                },
                trailingContent = if (isBusy) {
                    {
                        LoadingIndicator(modifier = Modifier.size(24.dp))
                    }
                } else {
                    null
                },
                supportingContent = statusText?.let { text ->
                    {
                        Text(
                            text = text,
                            color = if (isError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                },
                content = { Text(stringResource(R.string.updates_check_now)) }
            )

            SettingsToggleRow(
                title = stringResource(R.string.updates_auto_check),
                icon = Icons.Outlined.Update,
                enabled = autoCheckEnabled,
                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 3),
                onCheckedChange = updateManager::setAutoCheckEnabled
            )

            SettingsToggleRow(
                title = stringResource(R.string.updates_include_prereleases),
                icon = Icons.Outlined.Science,
                enabled = includePrereleases,
                shapes = ListItemDefaults.segmentedShapes(index = 2, count = 3),
                onCheckedChange = updateManager::setIncludePrereleases
            )
        }
    }
}

@Composable
internal fun UpdateDialogHostContent(
    updateManager: AppUpdateManager,
    allowShowing: Boolean
) {
    val showDialog by updateManager.showDialog.collectAsStateWithLifecycle()
    val state by updateManager.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var waitingForInstallPermission by remember { mutableStateOf(false) }
    var canInstallPackages by remember {
        mutableStateOf(context.packageManager.canRequestPackageInstalls())
    }

    DisposableEffect(lifecycleOwner, state) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val allowed = context.packageManager.canRequestPackageInstalls()
                canInstallPackages = allowed
                if (allowed && waitingForInstallPermission && state is UpdateCheckState.ReadyToInstall) {
                    waitingForInstallPermission = false
                    updateManager.launchInstaller(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!showDialog || !allowShowing) return

    if (state is UpdateCheckState.Error) {
        val errorState = state as UpdateCheckState.Error
        AlertDialog(
            onDismissRequest = {
                waitingForInstallPermission = false
                updateManager.dismissUpdateDialog(rememberDismissedVersion = false)
            },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(text = stringResource(R.string.updates_section_title))
            },
            text = {
                Text(
                    text = errorState.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        waitingForInstallPermission = false
                        updateManager.dismissUpdateDialog(rememberDismissedVersion = false)
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(text = stringResource(R.string.action_ok))
                }
            },
            confirmButton = {
                Button(
                    onClick = { updateManager.checkForUpdates(manual = true) },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(text = stringResource(R.string.updates_check_now))
                }
            }
        )
        return
    }

    val update = when (val current = state) {
        is UpdateCheckState.UpdateAvailable -> current.update
        is UpdateCheckState.Downloading -> current.update
        is UpdateCheckState.Verifying -> current.update
        is UpdateCheckState.ReadyToInstall -> current.update
        else -> null
    } ?: return

    val currentVersionClean = remember {
        BuildConfig.VERSION_NAME
            .removeSuffix("-debug")
            .removeSuffix("-benchmark")
    }

    val isDownloading = state is UpdateCheckState.Downloading
    val isVerifying = state is UpdateCheckState.Verifying
    val isReadyToInstall = state is UpdateCheckState.ReadyToInstall
    val isInProgress = isDownloading || isVerifying

    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

    ModalBottomSheet(
        onDismissRequest = {
            waitingForInstallPermission = false
            updateManager.dismissUpdateDialog(rememberDismissedVersion = !isInProgress)
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.NewReleases,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.updates_dialog_title),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            R.string.updates_dialog_version_transition,
                            currentVersionClean,
                            update.versionName
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (update.isPrerelease) {
                        Text(
                            text = "• ${stringResource(R.string.updates_dialog_prerelease_badge)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }

                if (update.highlights.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        update.highlights.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "•",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                when (val current = state) {
                    is UpdateCheckState.Downloading -> {
                        val hasTotal = current.totalBytes > 0L
                        if (hasTotal) {
                            val fraction = (current.bytesDownloaded.toFloat() / current.totalBytes.toFloat())
                                .coerceIn(0f, 1f)
                            LinearWavyProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        val progressLabel = if (hasTotal) {
                            "${Formatter.formatFileSize(context, current.bytesDownloaded)} / ${Formatter.formatFileSize(context, current.totalBytes)}"
                        } else {
                            Formatter.formatFileSize(context, current.bytesDownloaded)
                        }
                        Text(
                            text = progressLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    is UpdateCheckState.Verifying -> {
                        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = stringResource(R.string.updates_status_verifying),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    is UpdateCheckState.ReadyToInstall -> {
                        if (!canInstallPackages) {
                            Text(
                                text = stringResource(R.string.updates_dialog_permission_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    else -> Unit
                }
            }

            val ctaHeight = ButtonDefaults.MediumContainerHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationY = -sheetState.offsetOrZero() }
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(top = 8.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (update.releaseUrl.isNotBlank()) {
                    TextButton(
                        onClick = {
                            try {
                                uriHandler.openUri(update.releaseUrl)
                            } catch (_: Exception) {
                            }
                        },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(R.string.action_full_changelog))
                    }
                }
                if (isInProgress) {
                    OutlinedButton(
                        onClick = { updateManager.cancelDownload() },
                        shapes = ButtonDefaults.shapesFor(ctaHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(ctaHeight),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = ctaHeight)
                    ) {
                        Text(
                            text = stringResource(R.string.action_cancel),
                            style = ButtonDefaults.textStyleFor(ctaHeight)
                        )
                    }
                } else {
                    Button(
                        onClick = {
                            if (isReadyToInstall) {
                                if (!context.packageManager.canRequestPackageInstalls()) {
                                    waitingForInstallPermission = true
                                }
                                updateManager.launchInstaller(context)
                            } else {
                                updateManager.startDownloadAndInstall(update)
                            }
                        },
                        shapes = ButtonDefaults.shapesFor(ctaHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(ctaHeight),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = ctaHeight)
                    ) {
                        Text(
                            text = when {
                                isReadyToInstall && !canInstallPackages ->
                                    stringResource(R.string.updates_dialog_action_grant_permission)
                                isReadyToInstall ->
                                    stringResource(R.string.updates_dialog_action_install)
                                else ->
                                    stringResource(R.string.updates_dialog_action_update)
                            },
                            style = ButtonDefaults.textStyleFor(ctaHeight)
                        )
                    }
                }
            }
        }
    }
}

private fun SheetState.offsetOrZero(): Float =
    runCatching { requireOffset() }.getOrDefault(0f).coerceAtLeast(0f)
