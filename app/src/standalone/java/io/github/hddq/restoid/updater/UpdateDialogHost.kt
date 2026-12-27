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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import io.github.hddq.restoid.ui.components.ChangelogContent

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

    val currentState = state
    if (currentState is UpdateCheckState.Error) {
        UpdateErrorDialog(
            message = currentState.message,
            onDismiss = {
                waitingForInstallPermission = false
                updateManager.dismissUpdateDialog(rememberDismissedVersion = false)
            },
            onRetry = { updateManager.checkForUpdates(manual = true) }
        )
        return
    }

    val update = when (currentState) {
        is UpdateCheckState.UpdateAvailable -> currentState.update
        is UpdateCheckState.Downloading -> currentState.update
        is UpdateCheckState.Verifying -> currentState.update
        is UpdateCheckState.ReadyToInstall -> currentState.update
        else -> null
    } ?: return

    val isReadyToInstall = currentState is UpdateCheckState.ReadyToInstall
    UpdateAvailableSheet(
        state = currentState,
        update = update,
        canInstallPackages = canInstallPackages,
        onDismiss = { rememberDismissedVersion ->
            waitingForInstallPermission = false
            updateManager.dismissUpdateDialog(rememberDismissedVersion = rememberDismissedVersion)
        },
        onOpenReleaseUrl = { url ->
            try {
                uriHandler.openUri(url)
            } catch (_: Exception) {
            }
        },
        onCancelDownload = { updateManager.cancelDownload() },
        onPrimaryAction = {
            if (isReadyToInstall) {
                if (!context.packageManager.canRequestPackageInstalls()) {
                    waitingForInstallPermission = true
                }
                updateManager.launchInstaller(context)
            } else {
                updateManager.startDownloadAndInstall(update)
            }
        }
    )
}

@Composable
private fun UpdateErrorDialog(
    message: String,
    onDismiss: () -> Unit,
    onRetry: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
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
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes()
            ) {
                Text(text = stringResource(R.string.action_ok))
            }
        },
        confirmButton = {
            Button(
                onClick = onRetry,
                shapes = ButtonDefaults.shapes()
            ) {
                Text(text = stringResource(R.string.updates_check_now))
            }
        }
    )
}

@Composable
private fun UpdateAvailableSheet(
    state: UpdateCheckState,
    update: UpdateInfo,
    canInstallPackages: Boolean,
    onDismiss: (rememberDismissedVersion: Boolean) -> Unit,
    onOpenReleaseUrl: (String) -> Unit,
    onCancelDownload: () -> Unit,
    onPrimaryAction: () -> Unit
) {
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
        onDismissRequest = { onDismiss(!isInProgress) },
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

                UpdateProgressContent(
                    state = state,
                    canInstallPackages = canInstallPackages
                )

                ChangelogContent(
                    highlights = update.highlights,
                    fullChangelog = update.fullChangelog
                )
            }

            UpdateSheetFooter(
                update = update,
                isInProgress = isInProgress,
                isReadyToInstall = isReadyToInstall,
                canInstallPackages = canInstallPackages,
                sheetState = sheetState,
                onOpenReleaseUrl = onOpenReleaseUrl,
                onCancelDownload = onCancelDownload,
                onPrimaryAction = onPrimaryAction
            )
        }
    }
}

@Composable
private fun UpdateProgressContent(
    state: UpdateCheckState,
    canInstallPackages: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    when (state) {
        is UpdateCheckState.Downloading -> {
            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val hasTotal = state.totalBytes > 0L
                if (hasTotal) {
                    val fraction = (state.bytesDownloaded.toFloat() / state.totalBytes.toFloat())
                        .coerceIn(0f, 1f)
                    LinearWavyProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                val progressLabel = if (hasTotal) {
                    "${Formatter.formatFileSize(context, state.bytesDownloaded)} / ${Formatter.formatFileSize(context, state.totalBytes)}"
                } else {
                    Formatter.formatFileSize(context, state.bytesDownloaded)
                }
                Text(
                    text = progressLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        is UpdateCheckState.Verifying -> {
            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = stringResource(R.string.updates_status_verifying),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        is UpdateCheckState.ReadyToInstall -> {
            if (!canInstallPackages) {
                Text(
                    text = stringResource(R.string.updates_dialog_permission_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = modifier
                )
            }
        }

        else -> Unit
    }
}

@Composable
private fun UpdateSheetFooter(
    update: UpdateInfo,
    isInProgress: Boolean,
    isReadyToInstall: Boolean,
    canInstallPackages: Boolean,
    sheetState: SheetState,
    onOpenReleaseUrl: (String) -> Unit,
    onCancelDownload: () -> Unit,
    onPrimaryAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ctaHeight = ButtonDefaults.MediumContainerHeight
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = -sheetState.offsetOrZero() }
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (update.releaseUrl.isNotBlank()) {
            TextButton(
                onClick = { onOpenReleaseUrl(update.releaseUrl) },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(
                        if (update.fullChangelog.isNotBlank()) {
                            R.string.action_view_on_github
                        } else {
                            R.string.action_full_changelog
                        }
                    )
                )
            }
        }
        if (isInProgress) {
            OutlinedButton(
                onClick = onCancelDownload,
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
                onClick = onPrimaryAction,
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

private fun SheetState.offsetOrZero(): Float =
    runCatching { requireOffset() }.getOrDefault(0f).coerceAtLeast(0f)
