package io.github.hddq.restoid.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.hddq.restoid.R
import io.github.hddq.restoid.RestoidApplication
import io.github.hddq.restoid.data.OperationType
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.ui.operation.OperationProgressUiEvent
import io.github.hddq.restoid.ui.operation.OperationProgressViewModel
import io.github.hddq.restoid.ui.shared.ProgressScreenContent

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OperationProgressScreen(
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    val application = context.applicationContext as RestoidApplication
    val lifecycleOwner = LocalLifecycleOwner.current
    val viewModel: OperationProgressViewModel = viewModel(
        factory = viewModelFactory { initializer { OperationProgressViewModel(application.operationWorkRepository) } }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showStopConfirmation by remember { mutableStateOf(false) }
    val smsRoleManager = remember(context) { io.github.hddq.restoid.data.SmsRoleManager(context) }
    var isDefaultSmsApp by remember { mutableStateOf(smsRoleManager.isDefaultSmsApp()) }
    var previousDefaultSmsAppLabel by remember { mutableStateOf(smsRoleManager.getSavedPreviousDefaultSmsAppLabel()) }

    val currentIsRunning by rememberUpdatedState(state.isRunning)

    fun refreshDefaultSmsStatus() {
        val held = smsRoleManager.isDefaultSmsApp()
        isDefaultSmsApp = held
        if (held) {
            previousDefaultSmsAppLabel = smsRoleManager.getSavedPreviousDefaultSmsAppLabel()
        } else {
            previousDefaultSmsAppLabel = null
            if (!currentIsRunning) {
                smsRoleManager.clearSavedPreviousDefaultSmsPackage()
                application.notificationRepository.cancelDefaultSmsWarningNotification()
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshDefaultSmsStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(state.progress.isFinished) {
        if (state.progress.isFinished) {
            refreshDefaultSmsStatus()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.uiEvents.collect { event ->
            when (event) {
                OperationProgressUiEvent.NavigateUp -> onNavigateUp()
            }
        }
    }

    val operationTypeLabel = when (state.operationType) {
        OperationType.BACKUP -> stringResource(R.string.operation_backup)
        OperationType.RUN_TASKS -> stringResource(R.string.operation_run_tasks)
        OperationType.RESTORE -> stringResource(R.string.operation_restore)
        OperationType.MAINTENANCE -> stringResource(R.string.operation_maintenance)
        null -> ""
    }

    val showProgress = state.isRunning || state.progress.isFinished

    BackHandler(enabled = state.isRunning) {
        showStopConfirmation = true
    }

    if (showStopConfirmation) {
        AlertDialog(
            onDismissRequest = { showStopConfirmation = false },
            title = { Text(text = stringResource(R.string.dialog_stop_operation_title)) },
            text = { Text(text = stringResource(R.string.dialog_stop_operation_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showStopConfirmation = false
                        viewModel.onStopConfirmed()
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(text = stringResource(R.string.action_stop))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showStopConfirmation = false },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showProgress && operationTypeLabel.isNotBlank()) {
        val showSwitchBackCard = state.progress.isFinished &&
            state.operationType == OperationType.RESTORE &&
            isDefaultSmsApp
        ProgressScreenContent(
            progress = state.progress,
            operationType = operationTypeLabel,
            onDone = {
                viewModel.onDone()
                onNavigateUp()
            },
            modifier = modifier.fillMaxSize(),
            contentPadding = contentPadding,
            postFinishContent = if (showSwitchBackCard) {
                {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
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
                                        text = stringResource(R.string.restore_switch_back_sms_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    val body = if (!previousDefaultSmsAppLabel.isNullOrBlank()) {
                                        stringResource(R.string.restore_switch_back_sms_message_with_app, previousDefaultSmsAppLabel!!)
                                    } else {
                                        stringResource(R.string.restore_switch_back_sms_message)
                                    }
                                    Text(
                                        text = body,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = { smsRoleManager.openDefaultAppsSettings(context) },
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(text = stringResource(R.string.action_change_default_sms_app))
                            }
                        }
                    }
                }
            } else {
                null
            }
        )
    } else {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            ExpressiveEmptyState(
                icon = Icons.Outlined.HourglassEmpty,
                title = stringResource(R.string.operation_progress_no_active_operation)
            )
        }
    }
}
