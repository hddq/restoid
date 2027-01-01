package io.github.hddq.restoid.ui.operation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hddq.restoid.data.OperationAction
import io.github.hddq.restoid.data.OperationLogEntry
import io.github.hddq.restoid.data.OperationLogRepository
import io.github.hddq.restoid.data.OperationStatus
import io.github.hddq.restoid.data.OperationTrigger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.Serializable
import java.util.Calendar

enum class OperationLogDateRange {
    ALL,
    TODAY,
    LAST_7_DAYS,
    LAST_30_DAYS
}

// Serializable so the filter sheet's draft can be kept with rememberSaveable.
data class OperationLogFilterState(
    val statuses: Set<OperationStatus> = emptySet(),
    val triggers: Set<OperationTrigger> = emptySet(),
    val actions: Set<OperationAction> = emptySet(),
    val sourceNames: Set<String> = emptySet(),
    val repositoryNames: Set<String> = emptySet(),
    val dateRange: OperationLogDateRange = OperationLogDateRange.ALL
) : Serializable {
    val activeFilterCount: Int
        get() = statuses.size +
            triggers.size +
            actions.size +
            sourceNames.size +
            repositoryNames.size +
            if (dateRange != OperationLogDateRange.ALL) 1 else 0

    val hasActiveFilters: Boolean
        get() = activeFilterCount > 0
}

data class OperationLogsUiState(
    val allLogs: List<OperationLogEntry> = emptyList(),
    val filteredLogs: List<OperationLogEntry> = emptyList(),
    val filterState: OperationLogFilterState = OperationLogFilterState(),
    val availableSources: List<String> = emptyList(),
    val availableRepositories: List<String> = emptyList(),
    val maxLogEntries: Int = OperationLogRepository.DEFAULT_MAX_LOG_ENTRIES
)

internal data class LogsWithFacets(
    val allLogs: List<OperationLogEntry>,
    val availableSources: List<String>,
    val availableRepositories: List<String>
)

internal fun computeLogsWithFacets(allLogs: List<OperationLogEntry>): LogsWithFacets {
    val sources = allLogs
        .flatMap { listOfNotNull(it.scheduleName?.takeIf(String::isNotBlank), it.presetName?.takeIf(String::isNotBlank)) }
        .distinct()
        .sorted()
    val repositories = allLogs
        .mapNotNull { it.repositoryName?.takeIf(String::isNotBlank) }
        .distinct()
        .sorted()
    return LogsWithFacets(
        allLogs = allLogs,
        availableSources = sources,
        availableRepositories = repositories
    )
}

class OperationLogsViewModel(
    private val operationLogRepository: OperationLogRepository,
    private val nowMillisProvider: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val _filterState = MutableStateFlow(OperationLogFilterState())

    private val logsWithFacets = operationLogRepository.logs.map(::computeLogsWithFacets)

    val uiState: StateFlow<OperationLogsUiState> = combine(
        logsWithFacets,
        _filterState,
        operationLogRepository.maxLogEntries
    ) { facets, filterState, maxLogEntries ->
        OperationLogsUiState(
            allLogs = facets.allLogs,
            filteredLogs = filterOperationLogs(facets.allLogs, filterState, nowMillisProvider()),
            filterState = filterState,
            availableSources = facets.availableSources,
            availableRepositories = facets.availableRepositories,
            maxLogEntries = maxLogEntries
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = OperationLogsUiState(
            allLogs = operationLogRepository.logs.value,
            filteredLogs = operationLogRepository.logs.value,
            maxLogEntries = operationLogRepository.maxLogEntries.value
        )
    )

    fun toggleStatusFilter(status: OperationStatus) {
        _filterState.update { state ->
            state.copy(statuses = state.statuses.toggle(status))
        }
    }

    fun toggleTriggerFilter(trigger: OperationTrigger) {
        _filterState.update { state ->
            state.copy(triggers = state.triggers.toggle(trigger))
        }
    }

    fun toggleActionFilter(action: OperationAction) {
        _filterState.update { state ->
            state.copy(actions = state.actions.toggle(action))
        }
    }

    fun applyFilters(filterState: OperationLogFilterState) {
        _filterState.value = filterState
    }

    fun clearFilters() {
        _filterState.value = OperationLogFilterState()
    }

    fun deleteLog(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            operationLogRepository.deleteLog(id)
        }
    }

    fun clearAllLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            operationLogRepository.clearLogs()
        }
    }

    fun clearFilteredLogs() {
        val ids = uiState.value.filteredLogs.mapTo(mutableSetOf()) { it.id }
        viewModelScope.launch(Dispatchers.IO) {
            operationLogRepository.deleteLogs(ids)
        }
    }

    fun setMaxLogEntries(limit: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            operationLogRepository.setMaxLogEntries(limit)
        }
    }

    private fun <T> Set<T>.toggle(item: T): Set<T> =
        if (item in this) this - item else this + item
}

internal fun filterOperationLogs(
    logs: List<OperationLogEntry>,
    filter: OperationLogFilterState,
    nowMillis: Long = System.currentTimeMillis()
): List<OperationLogEntry> {
    if (!filter.hasActiveFilters) return logs

    val minStartTimeMillis = when (filter.dateRange) {
        OperationLogDateRange.ALL -> null
        OperationLogDateRange.TODAY -> startOfDayMillis(nowMillis)
        OperationLogDateRange.LAST_7_DAYS -> nowMillis - 7L * DAY_IN_MILLIS
        OperationLogDateRange.LAST_30_DAYS -> nowMillis - 30L * DAY_IN_MILLIS
    }

    return logs.filter { entry ->
        if (filter.statuses.isNotEmpty() && entry.status !in filter.statuses) {
            return@filter false
        }
        if (filter.triggers.isNotEmpty() && entry.trigger !in filter.triggers) {
            return@filter false
        }
        if (filter.actions.isNotEmpty() && entry.actions.none { it in filter.actions }) {
            return@filter false
        }
        if (filter.sourceNames.isNotEmpty()) {
            val matchesSchedule = !entry.scheduleName.isNullOrBlank() && entry.scheduleName in filter.sourceNames
            val matchesPreset = !entry.presetName.isNullOrBlank() && entry.presetName in filter.sourceNames
            if (!matchesSchedule && !matchesPreset) return@filter false
        }
        if (filter.repositoryNames.isNotEmpty()) {
            val repoName = entry.repositoryName
            if (repoName.isNullOrBlank() || repoName !in filter.repositoryNames) return@filter false
        }
        if (minStartTimeMillis != null && entry.startTimeMillis < minStartTimeMillis) {
            return@filter false
        }
        true
    }
}

private const val DAY_IN_MILLIS = 86_400_000L

private fun startOfDayMillis(timestampMillis: Long): Long {
    val calendar = Calendar.getInstance().apply {
        timeInMillis = timestampMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return calendar.timeInMillis
}
