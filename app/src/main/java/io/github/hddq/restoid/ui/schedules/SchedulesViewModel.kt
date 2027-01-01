package io.github.hddq.restoid.ui.schedules

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.RootRepository
import io.github.hddq.restoid.data.ScheduleConditionMonitor
import io.github.hddq.restoid.data.ScheduleRepository
import io.github.hddq.restoid.data.TaskPresetRepository
import io.github.hddq.restoid.data.TriggerConditionStatusSnapshot
import io.github.hddq.restoid.model.Schedule
import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.model.TriggerConditions
import io.github.hddq.restoid.work.OperationWorkRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class SchedulesUiState(
    val schedules: List<Schedule> = emptyList(),
    val presetsById: Map<String, TaskPreset> = emptyMap(),
    val selectedRepoKey: String? = null,
    val isLoading: Boolean = false,
    val isOperationRunning: Boolean = false
)

data class AddEditScheduleUiState(
    val id: String? = null,
    val presetId: String? = null,
    val name: String = "",
    val intervalText: String = "24",
    val isEnabled: Boolean = true,
    val triggerConditions: TriggerConditions = TriggerConditions(),
    val lastRunTimestamp: Long? = null,
    val availablePresets: List<TaskPreset> = emptyList(),
    val isSaving: Boolean = false,
    val showConfirmDeleteDialog: Boolean = false,
    val showDiscardChangesDialog: Boolean = false
) {
    val intervalHours: Int? get() = parseIntervalHours(intervalText)
}

internal fun parseIntervalHours(text: String): Int? = text.toIntOrNull()?.takeIf { it in 1..720 }

sealed interface SchedulesUiEvent {
    data object NavigateBack : SchedulesUiEvent
}

class SchedulesViewModel(
    private val application: Application,
    private val scheduleRepository: ScheduleRepository,
    private val taskPresetRepository: TaskPresetRepository,
    private val repositoriesRepository: RepositoriesRepository,
    private val rootRepository: RootRepository,
    private val operationWorkRepository: OperationWorkRepository
) : ViewModel() {

    private val conditionMonitor = ScheduleConditionMonitor(application)

    val hasRoot = rootRepository.hasRoot

    val conditionStatus: StateFlow<TriggerConditionStatusSnapshot> = conditionMonitor.observeStatus()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = conditionMonitor.readCurrentStatus()
        )

    private val _uiState = MutableStateFlow(SchedulesUiState())
    val uiState = _uiState.asStateFlow()

    private val _addEditState = MutableStateFlow(AddEditScheduleUiState())
    val addEditState = _addEditState.asStateFlow()

    private var initialState: AddEditScheduleUiState? = null
    private var addEditSessionId: Long = 0L
    private var refreshPresetsJob: Job? = null

    private val _uiEvents = MutableSharedFlow<SchedulesUiEvent>(extraBufferCapacity = 1)
    val uiEvents: SharedFlow<SchedulesUiEvent> = _uiEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            repositoriesRepository.selectedRepository.collect { repoKey ->
                _uiState.update { it.copy(selectedRepoKey = repoKey) }
                loadSchedules()
            }
        }
        viewModelScope.launch {
            operationWorkRepository.operationState.collect { opState ->
                _uiState.update { it.copy(isOperationRunning = opState.isRunning || opState.stopRequested) }
            }
        }
    }

    fun loadSchedules() {
        val repoKey = _uiState.value.selectedRepoKey ?: repositoriesRepository.selectedRepository.value
        val repository = repoKey?.let { repositoriesRepository.getRepositoryByKey(it) }
        val repoId = repository?.id
        if (repoId == null) {
            _uiState.update {
                it.copy(
                    schedules = emptyList(),
                    presetsById = emptyMap(),
                    isLoading = false
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val schedules = scheduleRepository.getSchedules(repoId).orEmpty()
            val presets = taskPresetRepository.getPresets(repoId)
            _uiState.update {
                it.copy(
                    schedules = schedules,
                    presetsById = presets.associateBy { preset -> preset.id },
                    isLoading = false
                )
            }
            _addEditState.update { it.copy(availablePresets = presets) }
        }
    }

    fun refreshPresets(selectPresetId: String? = null) {
        refreshPresetsInternal(
            sessionId = addEditSessionId,
            preferredPresetId = selectPresetId,
            forceSelectPreferred = selectPresetId != null,
            reloadSchedules = true
        )
    }

    private fun refreshPresetsInternal(
        sessionId: Long,
        preferredPresetId: String?,
        forceSelectPreferred: Boolean,
        reloadSchedules: Boolean
    ) {
        val repoKey = _uiState.value.selectedRepoKey ?: repositoriesRepository.selectedRepository.value ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        val repoId = repository.id ?: return

        refreshPresetsJob?.cancel()
        refreshPresetsJob = viewModelScope.launch {
            val presets = taskPresetRepository.getPresets(repoId)
            val schedules = if (reloadSchedules) scheduleRepository.getSchedules(repoId) else null
            _uiState.update { state ->
                state.copy(
                    schedules = schedules ?: state.schedules,
                    presetsById = presets.associateBy { preset -> preset.id }
                )
            }
            if (addEditSessionId != sessionId) return@launch

            val currentEditId = _addEditState.value.id
            if (schedules != null && currentEditId != null && schedules.none { it.id == currentEditId }) {
                _uiEvents.tryEmit(SchedulesUiEvent.NavigateBack)
                return@launch
            }

            _addEditState.update { current ->
                val currentInitial = initialState
                val userChangedPreset = currentInitial?.let { current.presetId != it.presetId } == true
                val canApplyPreferred = preferredPresetId != null &&
                    (forceSelectPreferred || !userChangedPreset) &&
                    presets.any { it.id == preferredPresetId }
                val resolvedPresetId = when {
                    canApplyPreferred -> preferredPresetId
                    current.presetId != null && presets.any { it.id == current.presetId } -> current.presetId
                    else -> presets.firstOrNull()?.id
                }
                val updated = current.copy(
                    availablePresets = presets,
                    presetId = resolvedPresetId
                )
                val shouldSyncInitial = currentInitial != null &&
                    !forceSelectPreferred &&
                    !hasScheduleChanges(current, currentInitial) &&
                    (!reloadSchedules || (currentInitial.presetId == null && resolvedPresetId != null))
                if (shouldSyncInitial) {
                    initialState = currentInitial.copy(
                        availablePresets = presets,
                        presetId = resolvedPresetId
                    )
                }
                updated
            }
        }
    }

    fun deleteSchedule(scheduleId: String) {
        val repoKey = _uiState.value.selectedRepoKey ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        val repoId = repository.id ?: return

        viewModelScope.launch {
            if (!scheduleRepository.deleteSchedule(repoKey, repoId, scheduleId)) showScheduleDeleteFailed()
            loadSchedules()
        }
    }

    fun toggleScheduleEnabled(schedule: Schedule) {
        val repoKey = _uiState.value.selectedRepoKey ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        val repoId = repository.id ?: return

        viewModelScope.launch {
            scheduleRepository.toggleSchedule(repoKey, repoId, schedule.id, !schedule.isEnabled)
            loadSchedules()
        }
    }

    private fun isOperationActive(): Boolean {
        val opState = operationWorkRepository.operationState.value
        return opState.isRunning || opState.stopRequested
    }

    fun runNow(schedule: Schedule) {
        val repoKey = _uiState.value.selectedRepoKey ?: return
        val repoId = repositoriesRepository.getRepositoryByKey(repoKey)?.id ?: return
        if (isOperationActive()) {
            Toast.makeText(
                application,
                application.getString(R.string.error_operation_already_running),
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        viewModelScope.launch {
            enqueueScheduleRun(repoKey, repoId, schedule)
        }
    }

    private suspend fun enqueueScheduleRun(
        repoKey: String,
        repoId: String,
        schedule: Schedule
    ) {
        val preset = taskPresetRepository.getPresetById(repoId, schedule.presetId)
        if (preset == null) {
            Toast.makeText(
                application,
                application.getString(R.string.schedule_error_preset_required),
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val enqueued = withContext(Dispatchers.IO) {
            scheduleRepository.runNow(repoKey, repoId, schedule, preset)
        }
        if (enqueued) {
            taskPresetRepository.updateLastRunTimestamp(repoId, preset.id)
            loadSchedules()
            Toast.makeText(
                application,
                application.getString(R.string.toast_schedule_triggered),
                Toast.LENGTH_SHORT
            ).show()
        } else {
            Toast.makeText(
                application,
                application.getString(R.string.error_operation_already_running),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun startAddSchedule(preselectedPresetId: String? = null) {
        val sessionId = ++addEditSessionId
        val cachedPresets = _uiState.value.presetsById.values.toList()
        val initialPresetId = preselectedPresetId ?: cachedPresets.firstOrNull()?.id
        val newState = AddEditScheduleUiState(
            presetId = initialPresetId,
            availablePresets = cachedPresets
        )
        _addEditState.value = newState
        initialState = newState
        refreshPresetsInternal(
            sessionId = sessionId,
            preferredPresetId = preselectedPresetId,
            forceSelectPreferred = false,
            reloadSchedules = false
        )
    }

    fun startEditSchedule(schedule: Schedule) {
        val sessionId = ++addEditSessionId
        val cachedPresets = _uiState.value.presetsById.values.toList()
        val editState = AddEditScheduleUiState(
            id = schedule.id,
            presetId = schedule.presetId,
            name = schedule.name.orEmpty(),
            intervalText = schedule.intervalHours.toString(),
            isEnabled = schedule.isEnabled,
            triggerConditions = schedule.triggerConditions,
            lastRunTimestamp = schedule.lastRunTimestamp,
            availablePresets = cachedPresets
        )
        _addEditState.value = editState
        initialState = editState
        refreshPresetsInternal(
            sessionId = sessionId,
            preferredPresetId = schedule.presetId,
            forceSelectPreferred = false,
            reloadSchedules = false
        )
    }

    fun hasChanges(current: AddEditScheduleUiState = _addEditState.value): Boolean {
        val initial = initialState ?: return false
        return hasScheduleChanges(current, initial)
    }

    fun onBackPress() {
        if (hasChanges()) {
            _addEditState.update { it.copy(showDiscardChangesDialog = true) }
        } else {
            _uiEvents.tryEmit(SchedulesUiEvent.NavigateBack)
        }
    }

    fun onConfirmDiscard() {
        _addEditState.update { it.copy(showDiscardChangesDialog = false) }
        _uiEvents.tryEmit(SchedulesUiEvent.NavigateBack)
    }

    fun onDismissDiscard() {
        _addEditState.update { it.copy(showDiscardChangesDialog = false) }
    }

    private fun buildScheduleFromState(state: AddEditScheduleUiState): Schedule? {
        val intervalHours = state.intervalHours ?: return null
        val selectedPresetId = state.presetId?.takeIf { id ->
            id.isNotBlank() && state.availablePresets.any { it.id == id }
        } ?: return null

        return Schedule(
            id = state.id ?: UUID.randomUUID().toString(),
            presetId = selectedPresetId,
            name = state.name.trim().ifBlank { null },
            intervalHours = intervalHours,
            triggerConditions = state.triggerConditions,
            lastRunTimestamp = state.lastRunTimestamp,
            isEnabled = state.isEnabled
        )
    }

    fun runCurrentScheduleNow() {
        val repoKey = _uiState.value.selectedRepoKey ?: repositoriesRepository.selectedRepository.value ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        val repoId = repository.id ?: return
        if (isOperationActive()) {
            Toast.makeText(
                application,
                application.getString(R.string.error_operation_already_running),
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val sessionId = addEditSessionId
        val state = _addEditState.value
        if (state.intervalHours == null) return
        val schedule = buildScheduleFromState(state)
        if (schedule == null) {
            Toast.makeText(
                application,
                application.getString(R.string.schedule_error_preset_required),
                Toast.LENGTH_LONG
            ).show()
            return
        }

        viewModelScope.launch {
            if (hasChanges(state) || state.id == null) {
                _addEditState.update { current ->
                    if (addEditSessionId == sessionId) {
                        current.copy(id = schedule.id, isSaving = true)
                    } else {
                        current
                    }
                }
                if (!scheduleRepository.saveSchedule(repoKey, repoId, schedule)) {
                    if (addEditSessionId == sessionId) {
                        _addEditState.update { it.copy(id = state.id, isSaving = false) }
                    }
                    showScheduleSaveFailed()
                    return@launch
                }
                if (addEditSessionId == sessionId) {
                    val synced = _addEditState.value.copy(id = schedule.id, isSaving = false)
                    _addEditState.value = synced
                    initialState = synced
                }
                loadSchedules()
            }
            enqueueScheduleRun(repoKey, repoId, schedule)
        }
    }

    fun saveSchedule() {
        val repoKey = _uiState.value.selectedRepoKey ?: repositoriesRepository.selectedRepository.value ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        val repoId = repository.id ?: return

        val state = _addEditState.value
        if (state.isSaving || state.intervalHours == null) return
        val schedule = buildScheduleFromState(state)
        if (schedule == null) {
            Toast.makeText(
                application,
                application.getString(R.string.schedule_error_preset_required),
                Toast.LENGTH_LONG
            ).show()
            return
        }

        _addEditState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val saved = scheduleRepository.saveSchedule(repoKey, repoId, schedule)
            _addEditState.update { it.copy(isSaving = false) }
            if (!saved) {
                showScheduleSaveFailed()
                return@launch
            }
            loadSchedules()
            _uiEvents.emit(SchedulesUiEvent.NavigateBack)
        }
    }

    private fun showScheduleSaveFailed() {
        Toast.makeText(
            application,
            application.getString(R.string.toast_schedule_save_failed),
            Toast.LENGTH_LONG
        ).show()
    }

    private fun showScheduleDeleteFailed() {
        Toast.makeText(
            application,
            application.getString(R.string.toast_schedule_delete_failed),
            Toast.LENGTH_LONG
        ).show()
    }

    fun setPresetId(presetId: String) = _addEditState.update { it.copy(presetId = presetId) }
    fun setName(name: String) = _addEditState.update { it.copy(name = name) }
    fun setIntervalText(text: String) = _addEditState.update { it.copy(intervalText = text.filter(Char::isDigit)) }
    fun setRequireBatteryNotLow(value: Boolean) =
        _addEditState.update { it.copy(triggerConditions = it.triggerConditions.copy(requireBatteryNotLow = value)) }
    fun setRequireCharging(value: Boolean) =
        _addEditState.update { it.copy(triggerConditions = it.triggerConditions.copy(requireCharging = value)) }
    fun setRequireUnmeteredNetwork(value: Boolean) =
        _addEditState.update { it.copy(triggerConditions = it.triggerConditions.copy(requireUnmeteredNetwork = value)) }

    fun onDeleteScheduleClick() = _addEditState.update { it.copy(showConfirmDeleteDialog = true) }
    fun onCancelDeleteSchedule() = _addEditState.update { it.copy(showConfirmDeleteDialog = false) }

    fun confirmDeleteSchedule() {
        val scheduleId = _addEditState.value.id ?: return
        _addEditState.update { it.copy(showConfirmDeleteDialog = false) }

        val repoKey = _uiState.value.selectedRepoKey ?: repositoriesRepository.selectedRepository.value ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        val repoId = repository.id ?: return

        viewModelScope.launch {
            if (!scheduleRepository.deleteSchedule(repoKey, repoId, scheduleId)) {
                showScheduleDeleteFailed()
                return@launch
            }
            loadSchedules()
            _uiEvents.emit(SchedulesUiEvent.NavigateBack)
        }
    }
}

internal fun hasScheduleChanges(
    current: AddEditScheduleUiState,
    initial: AddEditScheduleUiState
): Boolean {
    return current.presetId != initial.presetId ||
        current.name != initial.name ||
        current.intervalHours != initial.intervalHours ||
        current.isEnabled != initial.isEnabled ||
        current.triggerConditions != initial.triggerConditions
}
