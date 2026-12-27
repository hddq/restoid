package io.github.hddq.restoid.ui.operation

import androidx.lifecycle.ViewModel
import io.github.hddq.restoid.data.OperationRuntimeState
import io.github.hddq.restoid.work.OperationWorkRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow

sealed interface OperationProgressUiEvent {
    data object NavigateUp : OperationProgressUiEvent
}

class OperationProgressViewModel(
    private val operationWorkRepository: OperationWorkRepository
) : ViewModel() {

    val state: StateFlow<OperationRuntimeState> = operationWorkRepository.operationState
    private val _uiEvents = MutableSharedFlow<OperationProgressUiEvent>(extraBufferCapacity = 1)
    val uiEvents: SharedFlow<OperationProgressUiEvent> = _uiEvents.asSharedFlow()

    fun onDone() {
        operationWorkRepository.clearFinished(state.value.operationType)
    }

    fun onStopConfirmed() {
        operationWorkRepository.cancelCurrentOperation()
        _uiEvents.tryEmit(OperationProgressUiEvent.NavigateUp)
    }
}
