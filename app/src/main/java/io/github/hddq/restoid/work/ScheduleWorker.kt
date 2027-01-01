package io.github.hddq.restoid.work

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import io.github.hddq.restoid.R
import io.github.hddq.restoid.RestoidApplication
import io.github.hddq.restoid.data.LocalRepository
import io.github.hddq.restoid.data.OperationStatus
import io.github.hddq.restoid.data.OperationTrigger
import io.github.hddq.restoid.data.OperationType
import io.github.hddq.restoid.model.Schedule
import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.ui.shared.OperationProgress
import kotlinx.coroutines.CancellationException

class ScheduleWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    private val app = applicationContext as RestoidApplication

    override suspend fun doWork(): Result {
        app.repositoriesRepository.loadRepositories()

        // Show an initial foreground notification for the schedule worker itself
        val initialProgress = OperationProgress(stageTitle = applicationContext.getString(R.string.progress_initializing))
        setForeground(createForegroundInfo(initialProgress))

        val repoKey = inputData.getString(KEY_REPO_KEY) ?: return Result.failure()
        val scheduleId = inputData.getString(KEY_SCHEDULE_ID) ?: return Result.failure()

        val repository = app.repositoriesRepository.getRepositoryByKey(repoKey)
        val resolution = resolveScheduleRun(
            repository = repository,
            scheduleId = scheduleId,
            loadSchedules = app.metadataRepository::getSchedules,
            loadPresets = app.metadataRepository::getTaskPresets
        )
        val (repoId, schedule, preset) = when (resolution) {
            is ScheduleRunResolution.Ready -> resolution
            ScheduleRunResolution.Disabled -> return Result.success()
            ScheduleRunResolution.RepositoryNotFound -> {
                reportFailure(
                    applicationContext.getString(R.string.schedule_error_repository_not_found, repoKey),
                    repoKey,
                    repository
                )
                // Reconcile only visits existing repositories, so stop this job here or it keeps firing.
                app.scheduleRepository.cancelWork(scheduleId)
                return Result.failure()
            }
            ScheduleRunResolution.ScheduleNotFound -> {
                reportFailure(applicationContext.getString(R.string.schedule_error_schedule_not_found), repoKey, repository)
                return Result.failure()
            }
            is ScheduleRunResolution.PresetNotFound -> {
                reportFailure(
                    applicationContext.getString(R.string.schedule_error_preset_not_found),
                    repoKey,
                    repository,
                    resolution.schedule.name
                )
                return Result.failure()
            }
        }

        val effectiveScheduleName = schedule.name?.takeIf { it.isNotBlank() } ?: preset.name
        val workRequest = preset.config.toWorkRequest(
            repositoryKey = repoKey,
            presetName = preset.name,
            scheduleName = effectiveScheduleName,
            requireUnmeteredNetwork = schedule.triggerConditions.requireUnmeteredNetwork,
            trigger = OperationTrigger.SCHEDULED
        )
        val enqueued = app.operationWorkRepository.enqueueRunTasks(workRequest)
        if (!enqueued) {
            return Result.retry()
        }

        // Update last run timestamp on both schedule and linked preset
        val now = System.currentTimeMillis()
        app.scheduleRepository.updateLastRunTimestamp(repoId, schedule.id, now)
        app.taskPresetRepository.updateLastRunTimestamp(repoId, preset.id, now)
        try {
            app.appUpdateManager.checkForUpdatesInBackgroundIfDue()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        return Result.success()
    }

    private fun reportFailure(
        summary: String,
        repoKey: String,
        repository: LocalRepository?,
        scheduleName: String? = null
    ) {
        val operationName = applicationContext.getString(R.string.operation_run_tasks)
        val logEntry = app.operationLogRepository.addLog(
            operationType = OperationType.RUN_TASKS,
            trigger = OperationTrigger.SCHEDULED,
            status = OperationStatus.FAILED,
            scheduleName = scheduleName,
            repositoryName = repository?.name,
            repositoryKey = repoKey,
            stageTitle = applicationContext.getString(R.string.progress_operation_failed, operationName),
            summary = summary,
            error = summary
        )
        // Same rule as PresetIntentWorker: don't replace the progress notification of a running operation.
        if (app.operationRuntimeRepository.state.value.isRunning) return
        app.notificationRepository.showOperationFinishedNotification(
            operationName = operationName,
            success = false,
            summary = summary,
            logId = logEntry.id
        )
    }

    private fun createForegroundInfo(progress: OperationProgress): ForegroundInfo {
        val notification = app.notificationRepository.buildOperationProgressNotification(
            applicationContext.getString(R.string.operation_run_tasks),
            progress
        )
        return ForegroundInfo(
            io.github.hddq.restoid.data.NotificationRepository.PROGRESS_NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    companion object {
        const val KEY_REPO_KEY = "repo_key"
        const val KEY_SCHEDULE_ID = "schedule_id"
    }
}

internal sealed interface ScheduleRunResolution {
    data class Ready(val repoId: String, val schedule: Schedule, val preset: TaskPreset) : ScheduleRunResolution
    data object Disabled : ScheduleRunResolution
    data object RepositoryNotFound : ScheduleRunResolution
    data object ScheduleNotFound : ScheduleRunResolution
    data class PresetNotFound(val schedule: Schedule) : ScheduleRunResolution
}

internal suspend fun resolveScheduleRun(
    repository: LocalRepository?,
    scheduleId: String,
    loadSchedules: suspend (String) -> List<Schedule>?,
    loadPresets: suspend (String) -> List<TaskPreset>?
): ScheduleRunResolution {
    val repoId = repository?.id ?: return ScheduleRunResolution.RepositoryNotFound
    // An unreadable schedules.json or presets.json (null) is reported like a missing entry.
    val schedule = loadSchedules(repoId)?.firstOrNull { it.id == scheduleId }
        ?: return ScheduleRunResolution.ScheduleNotFound
    if (!schedule.isEnabled) return ScheduleRunResolution.Disabled
    val preset = loadPresets(repoId)?.firstOrNull { it.id == schedule.presetId }
        ?: return ScheduleRunResolution.PresetNotFound(schedule)
    return ScheduleRunResolution.Ready(repoId, schedule, preset)
}
