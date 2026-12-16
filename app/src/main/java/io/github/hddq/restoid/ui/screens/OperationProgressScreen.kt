package io.github.hddq.restoid.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
    onNavigateHome: () -> Unit = onNavigateUp,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val application = LocalContext.current.applicationContext as RestoidApplication
    val viewModel: OperationProgressViewModel = viewModel(
        factory = viewModelFactory { initializer { OperationProgressViewModel(application.operationWorkRepository) } }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showStopConfirmation by remember { mutableStateOf(false) }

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
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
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
        ProgressScreenContent(
            progress = state.progress,
            operationType = operationTypeLabel,
            onDone = {
                viewModel.onDone()
                onNavigateHome()
            },
            onStop = if (state.isRunning) ({ showStopConfirmation = true }) else null,
            modifier = modifier.fillMaxSize(),
            contentPadding = contentPadding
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
