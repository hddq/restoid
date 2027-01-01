package io.github.hddq.restoid.data

import io.github.hddq.restoid.model.BackupTagRules
import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.work.OperationWorkRepository
import io.github.hddq.restoid.work.RunTasksWorkRequest
import io.github.hddq.restoid.work.toWorkRequest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class TaskPresetRepository internal constructor(
    private val metadataRepository: MetadataRepository,
    private val scheduleRepository: ScheduleRepository,
    private val enqueueRunTasks: suspend (RunTasksWorkRequest) -> Boolean
) {
    private val mutationMutex = Mutex()

    constructor(
        metadataRepository: MetadataRepository,
        scheduleRepository: ScheduleRepository,
        operationWorkRepository: OperationWorkRepository
    ) : this(
        metadataRepository = metadataRepository,
        scheduleRepository = scheduleRepository,
        enqueueRunTasks = operationWorkRepository::enqueueRunTasks
    )

    /** Read-only view: an unreadable presets.json shows as empty. Mutations read via [metadataRepository] instead. */
    suspend fun getPresets(repoId: String): List<TaskPreset> {
        return metadataRepository.getTaskPresets(repoId).orEmpty()
    }

    suspend fun getPresetById(repoId: String, presetId: String): TaskPreset? {
        return getPresets(repoId).firstOrNull { it.id == presetId }
    }

    suspend fun savePreset(repoId: String, preset: TaskPreset): TaskPreset? =
        mutationMutex.upsertItemLocked(
            load = { metadataRepository.getTaskPresets(repoId) },
            save = { metadataRepository.saveTaskPresets(repoId, it) },
            matches = { it.id == preset.id },
            buildItem = { existing ->
                if (existing != null) preset.copy(lastRunTimestamp = existing.lastRunTimestamp) else preset
            }
        )

    suspend fun deletePreset(repoId: String, presetId: String): Int? = mutationMutex.withLock {
        val remaining = metadataRepository.getTaskPresets(repoId)?.filterNot { it.id == presetId }
            ?: return@withLock null
        // Linked schedules are deleted below; fail before touching presets.json if schedules.json is unreadable.
        if (metadataRepository.getSchedules(repoId) == null) return@withLock null
        if (!metadataRepository.saveTaskPresets(repoId, remaining)) {
            return@withLock null
        }
        scheduleRepository.deleteSchedulesForPreset(repoId, presetId) ?: 0
    }

    suspend fun updateLastRunTimestamp(
        repoId: String,
        presetId: String,
        timestamp: Long = System.currentTimeMillis()
    ) {
        mutationMutex.updateItemLocked(
            load = { metadataRepository.getTaskPresets(repoId) },
            save = { metadataRepository.saveTaskPresets(repoId, it) },
            matches = { it.id == presetId },
            transform = { it.copy(lastRunTimestamp = timestamp) }
        )
    }

    suspend fun removeTagFromAllPresets(repoId: String, tagName: String): Int? = mutationMutex.withLock {
        val normalizedTagName = BackupTagRules.normalizeTagName(tagName)
        val presets = metadataRepository.getTaskPresets(repoId) ?: return@withLock null
        var updatedCount = 0
        val updatedPresets = presets.map { preset ->
            val filteredTags = preset.config.backupTags.filterNot {
                BackupTagRules.normalizeTagName(it).equals(normalizedTagName, ignoreCase = true)
            }
            if (filteredTags.size != preset.config.backupTags.size) {
                updatedCount++
                preset.copy(config = preset.config.copy(backupTags = filteredTags))
            } else {
                preset
            }
        }
        if (updatedCount > 0 && !metadataRepository.saveTaskPresets(repoId, updatedPresets)) {
            return@withLock null
        }
        updatedCount
    }

    suspend fun runPresetNow(
        repoKey: String,
        repoId: String,
        preset: TaskPreset
    ): Boolean {
        val workRequest = preset.config.toWorkRequest(
            repositoryKey = repoKey,
            presetName = preset.name
        )
        val enqueued = enqueueRunTasks(workRequest)
        if (enqueued) {
            updateLastRunTimestamp(repoId, preset.id)
        }
        return enqueued
    }
}
