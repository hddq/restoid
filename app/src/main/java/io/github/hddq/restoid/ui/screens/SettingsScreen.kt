@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.widget.Toast
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.RestrictedSettingsManager
import io.github.hddq.restoid.ui.shared.rememberRestrictedSettingsGate
import io.github.hddq.restoid.ui.screens.settings.*
import io.github.hddq.restoid.ui.settings.SettingsViewModel
import io.github.hddq.restoid.updater.AppUpdateManager
import io.github.hddq.restoid.updater.AppUpdateProvider
import io.github.hddq.restoid.util.StorageUtils

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel, // Passed directly
    updateManager: AppUpdateManager,
    onNavigateToLicenses: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val addRepoUiState by viewModel.addRepoUiState.collectAsStateWithLifecycle()
    val hasStorageAccess by viewModel.hasStorageAccess.collectAsStateWithLifecycle()
    val showMetadataWarning by viewModel.showMetadataWarning.collectAsStateWithLifecycle()
    val metadataRestoreSuccess by viewModel.metadataRestoreSuccess.collectAsStateWithLifecycle()
    val showRcloneConfigDialog by viewModel.showRcloneConfigDialog.collectAsStateWithLifecycle()
    val hasRcloneConfig by viewModel.hasRcloneConfig.collectAsStateWithLifecycle()
    val rcloneRemotes by viewModel.rcloneRemotes.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(metadataRestoreSuccess) {
        val message = metadataRestoreSuccess ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        viewModel.consumeMetadataRestoreSuccess()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var showRepoFolderPicker by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { viewModel.checkNotificationPermission() }
    )

    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { viewModel.updateLocalNetworkPermissionStatus() }
    )

    val restrictedSettingsGate = rememberRestrictedSettingsGate()
    var pendingDeviceDataPermissionCheck by remember { mutableStateOf<Pair<Array<String>, Boolean>?>(null) }
    val activity = context as? Activity
    val deviceDataPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.refreshDeviceDataPermissions()
        val allGranted = results.isNotEmpty() && results.values.all { it }
        val pending = pendingDeviceDataPermissionCheck
        pendingDeviceDataPermissionCheck = null
        if (!allGranted && pending != null && activity != null) {
            val (requestedPermissions, hadRationaleBefore) = pending
            val hasRationaleAfter = requestedPermissions.any { permission ->
                ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
            }
            if (!hadRationaleBefore && !hasRationaleAfter) {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                try {
                    context.startActivity(intent)
                } catch (_: Exception) {
                }
            }
        }
    }

    if (showMetadataWarning != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissMetadataWarning() },
            title = { Text(stringResource(R.string.repo_warning_metadata_restore_failed_title)) },
            text = { Text(showMetadataWarning ?: stringResource(R.string.repo_warning_metadata_restore_failed)) },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissMetadataWarning() }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.action_ok))
                }
            }
        )
    }

    if (addRepoUiState.showDialog) {
        RepositoryFormSheet(
            uiState = addRepoUiState,
            hasRcloneConfig = hasRcloneConfig,
            rcloneRemotes = rcloneRemotes,
            onConfigureRclone = { viewModel.onShowRcloneConfigDialog() },
            onDismiss = { viewModel.onNewRepoDialogDismiss() },
            onBackendTypeChange = { viewModel.onNewRepoBackendTypeChanged(it) },
            onPathChange = { viewModel.onNewRepoPathChanged(it) },
            onSftpHostChange = { viewModel.onNewRepoSftpHostChanged(it) },
            onSftpPortChange = { viewModel.onNewRepoSftpPortChanged(it) },
            onSftpUsernameChange = { viewModel.onNewRepoSftpUsernameChanged(it) },
            onSftpPathChange = { viewModel.onNewRepoSftpPathChanged(it) },
            onPasswordChange = { viewModel.onNewRepoPasswordChanged(it) },
            onSftpPasswordChange = { viewModel.onNewRepoSftpPasswordChanged(it) },
            onSftpKeyChange = { viewModel.onNewRepoSftpKeyChanged(it) },
            onSftpKeyImportError = { viewModel.onNewRepoSftpKeyImportError(it) },
            onSftpKeyPassphraseChange = { viewModel.onNewRepoSftpKeyPassphraseChanged(it) },
            onSftpAuthMethodChange = { viewModel.onNewRepoSftpAuthMethodChanged(it) },
            onS3AccessKeyIdChange = { viewModel.onNewRepoS3AccessKeyIdChanged(it) },
            onS3SecretAccessKeyChange = { viewModel.onNewRepoS3SecretAccessKeyChanged(it) },
            onRestUsernameChange = { viewModel.onNewRepoRestUsernameChanged(it) },
            onRestPasswordChange = { viewModel.onNewRepoRestPasswordChanged(it) },
            onEnvironmentVariablesChange = { viewModel.onNewRepoEnvironmentVariablesChanged(it) },
            onSavePasswordChange = { viewModel.onSavePasswordChanged(it) },
            onConfirm = { viewModel.saveRepository() },
            onSelectPath = { showRepoFolderPicker = true },
            hasStorageAccess = hasStorageAccess
        )
    }

    if (showRepoFolderPicker) {
        io.github.hddq.restoid.ui.components.FolderPickerSheet(
            initialPath = addRepoUiState.path.takeIf { it.isNotBlank() },
            onSelectPath = { path ->
                showRepoFolderPicker = false
                viewModel.onNewRepoPathChanged(path)
            },
            onDismissRequest = { showRepoFolderPicker = false }
        )
    }

    addRepoUiState.sftpServerTrustInfo?.let { trustInfo ->
        SftpServerTrustDialog(
            trustInfo = trustInfo,
            onConfirm = { viewModel.onSftpTrustDialogConfirm() },
            onDismiss = { viewModel.onSftpTrustDialogDismiss() }
        )
    }

    if (showRcloneConfigDialog) {
        io.github.hddq.restoid.ui.screens.settings.dialogs.RcloneConfigDialog(
            viewModel = viewModel,
            onDismiss = { viewModel.onDismissRcloneConfigDialog() }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 16.dp,
            end = 16.dp,
            bottom = 16.dp + contentPadding.calculateBottomPadding()
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SystemSettings(
                viewModel = viewModel,
                notificationPermissionLauncher = { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                localNetworkPermissionLauncher = { localNetworkPermissionLauncher.launch("android.permission.ACCESS_LOCAL_NETWORK") },
                onRequestDeviceDataPermissions = { permissions ->
                    restrictedSettingsGate(permissions) {
                        val hadRationaleBefore = activity != null && permissions.any { permission ->
                            ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
                        }
                        // Restricted SMS denials are explained by the restricted settings gate instead of opening App info.
                        val gatedBySmsRestriction = Manifest.permission.READ_SMS in permissions &&
                            RestrictedSettingsManager(context).isRestrictedInstall()
                        pendingDeviceDataPermissionCheck = if (gatedBySmsRestriction) null else permissions to hadRationaleBefore
                        deviceDataPermissionLauncher.launch(permissions)
                    }
                },
                onOpenSettings = {
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                    context.startActivity(intent)
                }
            )
        }
        item { DependencySettings(viewModel = viewModel) }
        item { RepositorySettings(viewModel = viewModel) }
        item { OptionsSettings(viewModel = viewModel) }
        if (updateManager.isSupported) {
            item { AppUpdateProvider.UpdateSettingsSection(updateManager = updateManager) }
        }
        item { AboutSettings(onNavigateToLicenses = onNavigateToLicenses) }
    }
}
