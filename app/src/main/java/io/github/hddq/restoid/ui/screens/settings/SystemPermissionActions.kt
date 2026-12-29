@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.settings.SettingsViewModel
import io.github.hddq.restoid.ui.shared.rememberRestrictedSettingsGate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map

internal class SystemPermissionActions(
    val requestStorage: () -> Unit,
    val requestNotification: () -> Unit,
    val openNotificationSettings: () -> Unit,
    val requestBatteryUnrestricted: () -> Unit,
    val requestLocalNetwork: () -> Unit,
    val requestDeviceDataPermissions: (Array<String>) -> Unit
)

@Composable
internal fun rememberSystemPermissionActions(
    viewModel: SettingsViewModel,
    fallbackNotificationToSettings: Boolean = false
): SystemPermissionActions {
    val context = LocalContext.current
    val activity = context as? Activity
    val restrictedSettingsGate = rememberRestrictedSettingsGate()
    var pendingNotificationRationaleBefore by remember { mutableStateOf<Boolean?>(null) }
    var pendingDeviceDataPermissionCheck by remember { mutableStateOf<Pair<Array<String>, Boolean>?>(null) }

    val openNotificationSettings = {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        runCatching { context.startActivity(intent) }
        Unit
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.checkNotificationPermission()
        val hadRationaleBefore = pendingNotificationRationaleBefore
        pendingNotificationRationaleBefore = null
        if (
            fallbackNotificationToSettings &&
            !granted &&
            hadRationaleBefore != null &&
            activity != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            val hasRationaleAfter = ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            )
            if (!hadRationaleBefore && !hasRationaleAfter) {
                openNotificationSettings()
            }
        }
    }

    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { viewModel.updateLocalNetworkPermissionStatus() }
    )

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
                runCatching { context.startActivity(intent) }
            }
        }
    }

    return SystemPermissionActions(
        requestStorage = {
            val action = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
            } else {
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS
            }
            val intent = Intent(action).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            runCatching { context.startActivity(intent) }
        },
        requestNotification = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (fallbackNotificationToSettings) {
                    pendingNotificationRationaleBefore = activity?.let {
                        ActivityCompat.shouldShowRequestPermissionRationale(
                            it,
                            Manifest.permission.POST_NOTIFICATIONS
                        )
                    }
                }
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        openNotificationSettings = openNotificationSettings,
        requestBatteryUnrestricted = {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            runCatching { context.startActivity(intent) }.onFailure {
                runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }
        },
        requestLocalNetwork = {
            localNetworkPermissionLauncher.launch("android.permission.ACCESS_LOCAL_NETWORK")
        },
        requestDeviceDataPermissions = { permissions ->
            restrictedSettingsGate(permissions) { gateHandlesDenial ->
                val hadRationaleBefore = activity != null && permissions.any { permission ->
                    ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
                }
                pendingDeviceDataPermissionCheck = if (gateHandlesDenial) null else permissions to hadRationaleBefore
                deviceDataPermissionLauncher.launch(permissions)
            }
        }
    )
}

@Composable
internal fun SettingsCommonEffects(
    viewModel: SettingsViewModel,
    onOpenRepositoryForm: () -> Unit
) {
    val showMetadataWarning by viewModel.showMetadataWarning.collectAsStateWithLifecycle()
    val metadataRestoreSuccess by viewModel.metadataRestoreSuccess.collectAsStateWithLifecycle()
    val configTransferMessage by viewModel.configTransferMessage.collectAsStateWithLifecycle()
    val importConfigSheetState by viewModel.importConfigSheetState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(metadataRestoreSuccess) {
        val message = metadataRestoreSuccess ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        viewModel.consumeMetadataRestoreSuccess()
    }

    LaunchedEffect(configTransferMessage) {
        val message = configTransferMessage ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        viewModel.consumeConfigTransferMessage()
    }

    importConfigSheetState?.let { sheetState ->
        ImportConfigSheet(
            state = sheetState,
            onUnlock = viewModel::decryptPendingConfigImport,
            onUpdateSelection = viewModel::updateImportConfigSelection,
            onConfirmImport = viewModel::confirmConfigImport,
            onDismiss = viewModel::dismissImportConfigSheet
        )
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

    // Open the form only when it changes from closed to open. Reacting to the current value would
    // reopen it when this screen reappears during the form's predictive back gesture.
    val currentOnOpenRepositoryForm by rememberUpdatedState(onOpenRepositoryForm)
    LaunchedEffect(viewModel) {
        viewModel.addRepoUiState.map { it.showDialog }.distinctUntilChanged().drop(1)
            .collect { if (it) currentOnOpenRepositoryForm() }
    }

    if (showMetadataWarning != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissMetadataWarning() },
            title = { Text(stringResource(R.string.repo_warning_metadata_restore_failed_title)) },
            text = { Text(showMetadataWarning ?: stringResource(R.string.repo_warning_metadata_restore_failed)) },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.dismissMetadataWarning() },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_ok))
                }
            }
        )
    }
}
