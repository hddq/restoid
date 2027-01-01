@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.shared

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.RestrictedSettingsManager
import io.github.hddq.restoid.data.Softkeystore
import io.github.hddq.restoid.work.AccessSnapshot

@Composable
fun rememberPermissionsState(
    vararg permissions: String,
    onGranted: () -> Unit = {},
    onDenied: () -> Unit = {}
): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    fun checkAll() = permissions.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    var granted by remember { mutableStateOf(checkAll()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = checkAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        granted = checkAll()
        if (granted) onGranted() else onDenied()
    }

    val restrictedSettingsGate = rememberRestrictedSettingsGate()
    return granted to {
        val toRequest = arrayOf(*permissions)
        restrictedSettingsGate(toRequest) { launcher.launch(toRequest) }
    }
}

/** Refreshed on every ON_RESUME, so access granted in system Settings shows when the user returns. */
@Composable
fun rememberAccessSnapshot(hasRoot: Boolean, hasShizuku: Boolean): AccessSnapshot {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val softkeystoreAvailable by Softkeystore.available.collectAsStateWithLifecycle()
    fun current() = AccessSnapshot.current(context, root = hasRoot, shizuku = hasShizuku)
    var access by remember(hasRoot, hasShizuku, softkeystoreAvailable) { mutableStateOf(current()) }

    DisposableEffect(lifecycleOwner, hasRoot, hasShizuku, softkeystoreAvailable) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                access = current()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return access
}

/**
 * Wraps a permission request that includes READ_SMS. When Android blocks it because the app was
 * sideloaded, allows restricted settings through Root/Shizuku. Otherwise requests normally so
 * Android shows its "Restricted setting" dialog (which unlocks "Allow restricted settings" in
 * App info), and if READ_SMS is still denied afterwards explains how to allow it manually.
 */
@Composable
fun rememberRestrictedSettingsGate(): (permissions: Array<String>, request: (gateHandlesDenial: Boolean) -> Unit) -> Unit {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { RestrictedSettingsManager(context.applicationContext) }
    var dialogRequest by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    var awaitingReturn by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    var checkAfterRequest by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                checkAfterRequest?.let { request ->
                    checkAfterRequest = null
                    val smsGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
                        PackageManager.PERMISSION_GRANTED
                    if (!smsGranted) dialogRequest = request
                }
                val request = awaitingReturn ?: return@LifecycleEventObserver
                awaitingReturn = null
                request(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    dialogRequest?.let { request ->
        AlertDialog(
            onDismissRequest = { dialogRequest = null },
            title = { Text(stringResource(R.string.restricted_settings_dialog_title)) },
            text = { Text(stringResource(R.string.restricted_settings_dialog_message)) },
            confirmButton = {
                TextButton(onClick = {
                    dialogRequest = null
                    awaitingReturn = request
                    context.startActivity(
                        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    )
                }) { Text(stringResource(R.string.restricted_settings_dialog_open_app_info)) }
            },
            dismissButton = {
                TextButton(onClick = { dialogRequest = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    return { permissions, request ->
        if (Manifest.permission.READ_SMS !in permissions || !manager.isRestrictedInstall()) {
            request(false)
        } else {
            scope.launch {
                val gateHandlesDenial = !manager.allowWithPrivilegedAccess()
                if (gateHandlesDenial) checkAfterRequest = request
                request(gateHandlesDenial)
            }
        }
    }
}

@Composable
fun rememberPermissionsMap(
    vararg permissions: String,
    onResult: (Map<String, Boolean>) -> Unit = {}
): Pair<Map<String, Boolean>, (Array<String>) -> Unit> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    fun checkAll(): Map<String, Boolean> = permissions.associateWith {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    var statuses by remember { mutableStateOf(checkAll()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                statuses = checkAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val updated = checkAll()
        statuses = updated
        onResult(updated)
    }

    val restrictedSettingsGate = rememberRestrictedSettingsGate()
    return statuses to { toRequest ->
        if (toRequest.isNotEmpty()) {
            restrictedSettingsGate(toRequest) { launcher.launch(toRequest) }
        } else {
            val updated = checkAll()
            statuses = updated
            onResult(updated)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MissingPermissionsDialog(
    blockedItems: List<SkippedTaskItem>,
    canRunWithoutSkipped: Boolean,
    onDismiss: () -> Unit,
    onConfirmSkipAndRun: () -> Unit,
    confirmLabel: String = stringResource(R.string.action_skip_and_run)
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_missing_permissions_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(
                        if (canRunWithoutSkipped) {
                            R.string.dialog_missing_permissions_skip_message
                        } else {
                            R.string.dialog_missing_permissions_blocked_message
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    blockedItems.forEach { item ->
                        Text(
                            text = stringResource(
                                R.string.dialog_missing_permissions_item_format,
                                item.itemLabel,
                                item.reason
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (canRunWithoutSkipped) {
                TextButton(
                    onClick = onConfirmSkipAndRun,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(confirmLabel)
                }
            } else {
                TextButton(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_ok))
                }
            }
        },
        dismissButton = if (canRunWithoutSkipped) {
            {
                TextButton(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        } else {
            null
        }
    )
}
