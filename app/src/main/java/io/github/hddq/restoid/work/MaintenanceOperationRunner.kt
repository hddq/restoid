package io.github.hddq.restoid.work

import android.content.Context
import android.os.SystemClock
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.MetadataRepository
import io.github.hddq.restoid.data.OperationLockManager
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.ResticBinaryManager
import io.github.hddq.restoid.data.ResticRepository
import io.github.hddq.restoid.ui.shared.OperationProgress
import io.github.hddq.restoid.util.MaintenanceOutputParser
import io.github.hddq.restoid.util.PrunePhase
import io.github.hddq.restoid.util.PruneProgressTracker

class MaintenanceOperationRunner(
    private val context: Context,
    private val repositoriesRepository: RepositoriesRepository,
    private val resticBinaryManager: ResticBinaryManager,
    private val resticRepository: ResticRepository,
    private val metadataRepository: MetadataRepository,
    private val operationLockManager: OperationLockManager
) {

    suspend fun run(
        request: MaintenanceWorkRequest,
        onProgress: (OperationProgress) -> Unit,
        shouldStop: () -> Boolean = { false },
        stageContext: OperationStageContext = OperationStageContext(
            completedStagesBefore = 0,
            totalStages = countEnabledStages(request)
        )
    ): OperationRunResult {
        fun throwIfCancelled() {
            if (shouldStop()) {
                throw OperationCancelledException(context.getString(R.string.operation_interrupted))
            }
        }

        val startTime = SystemClock.elapsedRealtime()
        var progressState = OperationProgress(
            stageTitle = context.getString(R.string.progress_initializing),
            isStageIndeterminate = true,
            isOverallIndeterminate = true
        )
        onProgress(progressState)
        throwIfCancelled()

        var operationLockAcquired = false
        var finalSummary = StringBuilder()
        var overallSuccess = true
        var forgetSucceeded = false
        var wasCancelled = false

        try {
            throwIfCancelled()
            val errorState = preflightChecks(request)
            if (errorState != null) {
                return OperationRunResult(success = false, progress = errorState)
            }

            val repository = repositoriesRepository.getRepositoryByKey(request.repositoryKey)
                ?: throw IllegalStateException(context.getString(R.string.summary_no_backup_repository_selected))

            operationLockManager.acquire(repository.backendType)
            operationLockAcquired = true

            val selectedRepoPath = repository.path
            val repositoryEnvironment = repositoriesRepository.getExecutionEnvironmentVariables(request.repositoryKey)
            val repositoryResticOptions = repositoriesRepository.getExecutionResticOptions(request.repositoryKey)
            val password = repositoriesRepository.getRepositoryPassword(request.repositoryKey)
                ?: throw IllegalStateException(context.getString(R.string.error_password_not_found_for_repository))

            val isSingleTask = stageContext.totalStages == 1
            val tasksToRun = mutableListOf<Pair<String, suspend (taskIndex: Int, totalTasks: Int) -> Result<String>>>()
            if (request.unlockRepo) {
                tasksToRun.add(
                    context.getString(R.string.maintenance_task_unlock) to { _, _ ->
                        resticRepository.unlock(selectedRepoPath, password, repositoryEnvironment, repositoryResticOptions)
                    }
                )
            }
            val forgetTaskName = context.getString(R.string.maintenance_task_forget)
            if (request.forgetSnapshots) {
                tasksToRun.add(
                    forgetTaskName to { _, _ ->
                        resticRepository.forget(
                            repoPath = selectedRepoPath,
                            password = password,
                            keepLast = request.keepLast,
                            keepDaily = request.keepDaily,
                            keepWeekly = request.keepWeekly,
                            keepMonthly = request.keepMonthly,
                            forgetAllHosts = request.forgetAllHosts,
                            forgetHosts = request.forgetHosts,
                            forgetTags = request.forgetTags,
                            forgetGroupByHost = request.forgetGroupByHost,
                            forgetGroupByTags = request.forgetGroupByTags,
                            environmentVariables = repositoryEnvironment,
                            resticOptions = repositoryResticOptions
                        )
                    }
                )
            }
            if (request.pruneRepo) {
                tasksToRun.add(
                    context.getString(R.string.maintenance_task_prune) to { taskIndex, totalTasks ->
                        val pruneTracker = PruneProgressTracker()
                        resticRepository.prune(
                            selectedRepoPath,
                            password,
                            repositoryEnvironment,
                            repositoryResticOptions,
                            onOutputLine = { line ->
                                val update = pruneTracker.processLine(line)
                                if (update != null) {
                                    val activity = update.rawActivity ?: update.phase?.let { phase ->
                                        context.getString(prunePhaseLabelRes(phase))
                                    }.orEmpty()
                                    progressState = progressState.copy(
                                        stagePercentage = update.stagePercentage,
                                        isStageIndeterminate = update.isStageIndeterminate,
                                        filesProcessed = update.itemsProcessed,
                                        totalFiles = update.totalItems,
                                        overallPercentage = (taskIndex + update.overallFraction) / totalTasks.toFloat(),
                                        isOverallIndeterminate = isSingleTask && !update.hasDeterminateOverall,
                                        currentActivity = activity,
                                        elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                                    )
                                    onProgress(progressState)
                                }
                            }
                        )
                    }
                )
            }
            if (request.checkRepo) {
                tasksToRun.add(
                    context.getString(R.string.maintenance_task_check) to { _, _ ->
                        resticRepository.check(
                            selectedRepoPath,
                            password,
                            request.readData,
                            repositoryEnvironment,
                            repositoryResticOptions,
                            onOutputLine = { line ->
                                val trimmed = line.trim()
                                if (trimmed.isNotBlank()) {
                                    progressState = progressState.copy(
                                        currentActivity = trimmed,
                                        elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                                    )
                                    onProgress(progressState)
                                }
                            }
                        )
                    }
                )
            }

            if (tasksToRun.isEmpty()) throw IllegalStateException(context.getString(R.string.maintenance_error_no_tasks_selected))

            tasksToRun.forEachIndexed { index, (taskName, taskAction) ->
                throwIfCancelled()
                val stageTitle = context.getString(
                    R.string.maintenance_stage_running_task,
                    stageContext.absoluteStage(index + 1),
                    stageContext.totalStages,
                    taskName
                )
                progressState = progressState.copy(
                    stageTitle = stageTitle,
                    overallPercentage = index.toFloat() / tasksToRun.size,
                    stagePercentage = 0f,
                    isStageIndeterminate = true,
                    isOverallIndeterminate = isSingleTask,
                    filesProcessed = 0,
                    totalFiles = 0,
                    bytesProcessed = 0L,
                    totalBytes = 0L,
                    currentActivity = "",
                    isFinished = false,
                    elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                )
                onProgress(progressState)

                val result = taskAction(index, tasksToRun.size)
                throwIfCancelled()

                progressState = progressState.copy(
                    overallPercentage = (index + 1f) / tasksToRun.size,
                    stagePercentage = 1f,
                    isStageIndeterminate = false,
                    isOverallIndeterminate = false,
                    filesProcessed = 0,
                    totalFiles = 0,
                    bytesProcessed = 0L,
                    totalBytes = 0L,
                    currentActivity = "",
                    elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                )
                onProgress(progressState)

                result.fold(
                    onSuccess = { output ->
                        if (taskName == forgetTaskName) {
                            forgetSucceeded = true
                        }
                        val summary = MaintenanceOutputParser.parse(taskName, output, context)
                        finalSummary.append(context.getString(R.string.maintenance_task_successful, taskName, summary))
                    },
                    onFailure = { exception ->
                        overallSuccess = false
                        finalSummary.append(context.getString(R.string.maintenance_task_failed, taskName, exception.message ?: ""))
                    }
                )
            }

            if ((request.pruneRepo || request.forgetSnapshots) && (overallSuccess || forgetSucceeded)) {
                val snapshotsResult = resticRepository.refreshSnapshotsStrict(
                    selectedRepoPath,
                    password,
                    repositoryEnvironment,
                    repositoryResticOptions
                )
                if (forgetSucceeded) {
                    val repoId = repository.id
                    val activeIds = snapshotsResult.getOrNull()?.map { it.id }?.toSet()
                    if (repoId != null && activeIds != null) {
                        metadataRepository.pruneOrphanedMetadata(repoId, activeIds)
                    }
                }
            }
        } catch (e: OperationCancelledException) {
            overallSuccess = false
            wasCancelled = true
            finalSummary.append(context.getString(R.string.operation_interrupted))
        } catch (e: Exception) {
            overallSuccess = false
            finalSummary.append(context.getString(R.string.error_fatal_with_message, e.message ?: ""))
        } finally {
            if (operationLockAcquired) {
                operationLockManager.release()
            }
        }

        val finalProgress = progressState.copy(
            isFinished = true,
            finalSummary = finalSummary.toString().trim(),
            error = if (!overallSuccess) {
                if (wasCancelled) context.getString(R.string.operation_interrupted)
                else context.getString(R.string.maintenance_error_one_or_more_failed)
            } else {
                null
            },
            elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000,
            overallPercentage = 1f,
            stagePercentage = 1f
        )

        return OperationRunResult(success = overallSuccess, progress = finalProgress)
    }

    private fun preflightChecks(request: MaintenanceWorkRequest): OperationProgress? {
        if (!request.checkRepo && !request.pruneRepo && !request.unlockRepo && !request.forgetSnapshots) {
            return OperationProgress(
                isFinished = true,
                error = context.getString(R.string.maintenance_error_no_tasks),
                finalSummary = context.getString(R.string.maintenance_summary_no_tasks)
            )
        }
        if (request.forgetSnapshots && !request.forgetAllHosts && request.forgetHosts.none { it.isNotBlank() }) {
            return OperationProgress(
                isFinished = true,
                error = context.getString(R.string.error_no_forget_hosts_selected),
                finalSummary = context.getString(R.string.summary_no_forget_hosts_selected)
            )
        }
        if (!resticBinaryManager.isInstalled) {
            return OperationProgress(
                isFinished = true,
                error = context.getString(R.string.error_restic_not_installed),
                finalSummary = context.getString(R.string.summary_restic_binary_not_installed)
            )
        }

        val repository = repositoriesRepository.getRepositoryByKey(request.repositoryKey)
        if (repository == null) {
            return OperationProgress(
                isFinished = true,
                error = context.getString(R.string.error_no_backup_repository_selected),
                finalSummary = context.getString(R.string.summary_no_backup_repository_selected)
            )
        }

        if (repositoriesRepository.getRepositoryPassword(request.repositoryKey) == null) {
            return OperationProgress(
                isFinished = true,
                error = context.getString(R.string.error_password_not_found_for_repository),
                finalSummary = context.getString(R.string.summary_password_not_found)
            )
        }

        if (repository.backendType == RepositoryBackendType.SFTP && !repositoriesRepository.hasSftpCredentials(request.repositoryKey)) {
            return OperationProgress(
                isFinished = true,
                error = context.getString(R.string.error_sftp_password_not_found_for_repository),
                finalSummary = context.getString(R.string.summary_sftp_password_not_found)
            )
        }

        if (
            repository.backendType == RepositoryBackendType.REST &&
            repository.restAuthRequired &&
            !repositoriesRepository.hasRestCredentials(request.repositoryKey)
        ) {
            return OperationProgress(
                isFinished = true,
                error = context.getString(R.string.error_rest_credentials_not_found_for_repository),
                finalSummary = context.getString(R.string.summary_rest_credentials_not_found)
            )
        }

        if (
            repository.backendType == RepositoryBackendType.S3 &&
            repository.s3AuthRequired &&
            !repositoriesRepository.hasS3Credentials(request.repositoryKey)
        ) {
            return OperationProgress(
                isFinished = true,
                error = context.getString(R.string.error_s3_credentials_not_found_for_repository),
                finalSummary = context.getString(R.string.summary_s3_credentials_not_found)
            )
        }

        return null
    }

    private companion object {
        fun countEnabledStages(request: MaintenanceWorkRequest): Int {
            return listOf(
                request.unlockRepo,
                request.forgetSnapshots,
                request.pruneRepo,
                request.checkRepo
            ).count { it }
        }

        fun prunePhaseLabelRes(phase: PrunePhase): Int {
            return when (phase) {
                PrunePhase.LOADING_INDEXES -> R.string.prune_phase_loading_indexes
                PrunePhase.LOADING_SNAPSHOTS -> R.string.prune_phase_loading_snapshots
                PrunePhase.FINDING_USED_DATA -> R.string.prune_phase_finding_used_data
                PrunePhase.SEARCHING_USED_PACKS -> R.string.prune_phase_searching_used_packs
                PrunePhase.COLLECTING_PACKS -> R.string.prune_phase_collecting_packs
                PrunePhase.DELETING_UNREFERENCED -> R.string.prune_phase_deleting_unreferenced
                PrunePhase.REPACKING_PACKS -> R.string.prune_phase_repacking_packs
                PrunePhase.REBUILDING_INDEX -> R.string.prune_phase_rebuilding_index
                PrunePhase.REMOVING_OLD_PACKS -> R.string.prune_phase_removing_old_packs
                PrunePhase.DONE -> R.string.prune_phase_done
            }
        }
    }
}
