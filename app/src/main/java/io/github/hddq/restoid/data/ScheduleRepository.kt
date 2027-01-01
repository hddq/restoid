package io.github.hddq.restoid.data

import android.content.Context
import androidx.work.*
import io.github.hddq.restoid.model.Schedule
import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.work.OperationWorkRepository
import io.github.hddq.restoid.work.RunTasksWorkRequest
import io.github.hddq.restoid.work.ScheduleWorker
import io.github.hddq.restoid.work.toWorkRequest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

class ScheduleRepository internal constructor(
    private val metadataRepository: MetadataRepository,
    private val repositoriesRepository: RepositoriesRepository?,
    private val workManagerProvider: (() -> WorkManager)?,
    private val onCancelWorkOverride: ((String) -> Unit)? = null,
    private val enqueueRunTasks: (suspend (RunTasksWorkRequest) -> Boolean)? = null
) {
    private companion object {
        val mutationMutex = Mutex()
    }
    constructor(
        context: Context,
        metadataRepository: MetadataRepository,
        repositoriesRepository: RepositoriesRepository,
        operationWorkRepository: OperationWorkRepository
    ) : this(
        metadataRepository = metadataRepository,
        repositoriesRepository = repositoriesRepository,
        workManagerProvider = { WorkManager.getInstance(context) },
        onCancelWorkOverride = null,
        enqueueRunTasks = operationWorkRepository::enqueueRunTasks
    )

    private val workManager: WorkManager?
        get() = workManagerProvider?.invoke()

    /** Null when schedules.json can't be read; mutations and job reconciliation must then leave it untouched. */
    suspend fun getSchedules(repoId: String): List<Schedule>? {
        return metadataRepository.getSchedules(repoId)
    }

    suspend fun getSchedulesForPreset(repoId: String, presetId: String): List<Schedule> {
        return getSchedules(repoId).orEmpty().filter { it.presetId == presetId }
    }

    /** Returns false when nothing was saved, e.g. because schedules.json exists but is unreadable. */
    suspend fun saveSchedule(repoKey: String, repoId: String, schedule: Schedule): Boolean =
        mutationMutex.upsertItemLocked(
            load = { getSchedules(repoId) },
            save = { metadataRepository.saveSchedules(repoId, it) },
            matches = { it.id == schedule.id },
            buildItem = { existing ->
                if (existing != null) schedule.copy(lastRunTimestamp = existing.lastRunTimestamp) else schedule
            },
            onSaved = { updateWorkManager(repoKey, it) }
        ) != null

    suspend fun toggleSchedule(repoKey: String, repoId: String, scheduleId: String, isEnabled: Boolean) {
        mutationMutex.updateItemLocked(
            load = { getSchedules(repoId) },
            save = { metadataRepository.saveSchedules(repoId, it) },
            matches = { it.id == scheduleId },
            transform = { it.copy(isEnabled = isEnabled) },
            onSaved = { updateWorkManager(repoKey, it) }
        )
    }

    /** Returns false when nothing was deleted, e.g. because schedules.json exists but is unreadable. */
    suspend fun deleteSchedule(repoKey: String, repoId: String, scheduleId: String): Boolean = mutationMutex.withLock {
        val schedules = getSchedules(repoId)?.filter { it.id != scheduleId } ?: return@withLock false
        if (!metadataRepository.saveSchedules(repoId, schedules)) return@withLock false
        cancelWork(scheduleId)
        true
    }

    suspend fun deleteSchedulesForPreset(repoId: String, presetId: String): Int? = mutationMutex.withLock {
        val existing = getSchedules(repoId) ?: return@withLock null
        val (toDelete, remaining) = existing.partition { it.presetId == presetId }
        if (toDelete.isEmpty()) return@withLock 0

        if (!metadataRepository.saveSchedules(repoId, remaining)) {
            return@withLock null
        }
        for (schedule in toDelete) {
            cancelWork(schedule.id)
        }
        toDelete.size
    }

    suspend fun updateLastRunTimestamp(
        repoId: String,
        scheduleId: String,
        timestamp: Long = System.currentTimeMillis()
    ) {
        mutationMutex.updateItemLocked(
            load = { getSchedules(repoId) },
            save = { metadataRepository.saveSchedules(repoId, it) },
            matches = { it.id == scheduleId },
            transform = { it.copy(lastRunTimestamp = timestamp) }
        )
    }

    private fun updateWorkManager(repoKey: String, schedule: Schedule) {
        val wm = workManager ?: return
        if (schedule.isEnabled) {
            val networkType = if (schedule.triggerConditions.requireUnmeteredNetwork)
                NetworkType.UNMETERED else NetworkType.NOT_REQUIRED
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(networkType)
                .setRequiresBatteryNotLow(schedule.triggerConditions.requireBatteryNotLow)
                .setRequiresCharging(schedule.triggerConditions.requireCharging)
                .build()

            var initialDelay = 0L
            if (schedule.lastRunTimestamp != null) {
                val elapsedMillis = System.currentTimeMillis() - schedule.lastRunTimestamp
                val intervalMillis = TimeUnit.HOURS.toMillis(schedule.intervalHours.toLong())
                val remainingMillis = intervalMillis - elapsedMillis
                if (remainingMillis > 0) {
                    initialDelay = remainingMillis
                }
            }

            val workRequest = PeriodicWorkRequestBuilder<ScheduleWorker>(
                schedule.intervalHours.toLong(), TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .setInitialDelay(initialDelay, TimeUnit.MILLISECONDS)
                .setInputData(
                    workDataOf(
                        ScheduleWorker.KEY_REPO_KEY to repoKey,
                        ScheduleWorker.KEY_SCHEDULE_ID to schedule.id
                    )
                )
                .build()

            wm.enqueueUniquePeriodicWork(
                getWorkName(schedule.id),
                ExistingPeriodicWorkPolicy.UPDATE,
                workRequest
            )
        } else {
            cancelWork(schedule.id)
        }
    }

    private fun cancelWork(scheduleId: String) {
        onCancelWorkOverride?.invoke(scheduleId)
        workManager?.cancelUniqueWork(getWorkName(scheduleId))
    }

    private fun getWorkName(scheduleId: String): String = "schedule_$scheduleId"

    suspend fun runNow(
        repoKey: String,
        repoId: String,
        schedule: Schedule,
        preset: TaskPreset
    ): Boolean {
        val effectiveScheduleName = schedule.name?.takeIf { it.isNotBlank() } ?: preset.name
        val workRequest = preset.config.toWorkRequest(
            repositoryKey = repoKey,
            presetName = preset.name,
            scheduleName = effectiveScheduleName,
            requireUnmeteredNetwork = schedule.triggerConditions.requireUnmeteredNetwork,
            trigger = OperationTrigger.MANUAL
        )
        val enqueued = enqueueRunTasks?.invoke(workRequest) ?: return false
        if (enqueued) {
            updateLastRunTimestamp(repoId, schedule.id)
        }
        return enqueued
    }

    suspend fun reconcileAllSchedules(removedScheduleIds: Set<String> = emptySet()) {
        for (scheduleId in removedScheduleIds) {
            cancelWork(scheduleId)
        }
        val reposRepo = repositoriesRepository ?: return
        val reposList = reposRepo.repositories.value
        for (repository in reposList) {
            val repoKey = reposRepo.repositoryKey(repository)
            val repoId = repository.id ?: continue
            // Reading schedules before presets ensures a newly created preset + schedule pair isn't seen as orphaned.
            // Unreadable metadata must not look like "no schedules" and cancel every job.
            val schedules = getSchedules(repoId) ?: continue
            val validPresetIds = metadataRepository.getTaskPresets(repoId)
                ?.mapTo(mutableSetOf()) { it.id } ?: continue
            for (schedule in schedules) {
                if (schedule.presetId !in validPresetIds) {
                    cancelWork(schedule.id)
                } else {
                    updateWorkManager(repoKey, schedule)
                }
            }
        }
    }
}

internal suspend fun <T> Mutex.upsertItemLocked(
    load: suspend () -> List<T>?,
    save: suspend (List<T>) -> Boolean,
    matches: (T) -> Boolean,
    buildItem: (existing: T?) -> T,
    onSaved: (T) -> Unit = {}
): T? = withLock {
    val items = load()?.toMutableList() ?: return@withLock null
    val index = items.indexOfFirst(matches)
    val itemToSave = buildItem(if (index != -1) items[index] else null)
    if (index != -1) {
        items[index] = itemToSave
    } else {
        items.add(itemToSave)
    }
    if (!save(items)) return@withLock null
    onSaved(itemToSave)
    itemToSave
}

internal suspend fun <T> Mutex.updateItemLocked(
    load: suspend () -> List<T>?,
    save: suspend (List<T>) -> Boolean,
    matches: (T) -> Boolean,
    transform: (T) -> T,
    onSaved: (T) -> Unit = {}
): T? = withLock {
    val items = load()?.toMutableList() ?: return@withLock null
    val index = items.indexOfFirst(matches)
    if (index == -1) return@withLock null
    val updated = transform(items[index])
    items[index] = updated
    if (!save(items)) return@withLock null
    onSaved(updated)
    updated
}
