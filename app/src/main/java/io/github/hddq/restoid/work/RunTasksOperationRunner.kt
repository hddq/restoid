package io.github.hddq.restoid.work

import android.content.Context
import android.os.SystemClock
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AppInfoRepository
import io.github.hddq.restoid.data.MetadataRepository
import io.github.hddq.restoid.data.OperationLockManager
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.ResticBinaryManager
import io.github.hddq.restoid.data.ResticRepository
import io.github.hddq.restoid.ui.shared.OperationProgress

class RunTasksOperationRunner(
    private val context: Context,
    private val repositoriesRepository: RepositoriesRepository,
    private val resticBinaryManager: ResticBinaryManager,
    private val resticRepository: ResticRepository,
    private val appInfoRepository: AppInfoRepository,
    private val metadataRepository: MetadataRepository,
    private val operationLockManager: OperationLockManager
) {

    private val backupRunner by lazy {
        BackupOperationRunner(
            context = context,
            repositoriesRepository = repositoriesRepository,
            resticBinaryManager = resticBinaryManager,
            resticRepository = resticRepository,
            appInfoRepository = appInfoRepository,
            operationLockManager = operationLockManager
        )
    }

    private val maintenanceRunner by lazy {
        MaintenanceOperationRunner(
            context = context,
            repositoriesRepository = repositoriesRepository,
            resticBinaryManager = resticBinaryManager,
            resticRepository = resticRepository,
            metadataRepository = metadataRepository,
            operationLockManager = operationLockManager
        )
    }

    suspend fun run(
        request: RunTasksWorkRequest,
        onProgress: (OperationProgress) -> Unit,
        shouldStop: () -> Boolean = { false }
    ): OperationRunResult {
        fun throwIfCancelled() {
            if (shouldStop()) {
                throw OperationCancelledException(context.getString(R.string.operation_interrupted))
            }
        }

        val backupStageCount = if (request.backupEnabled) 3 else 0
        val maintenanceTaskCount = listOf(
            request.unlockRepo,
            request.forgetSnapshots,
            request.pruneRepo,
            request.checkRepo
        ).count { it }
        val totalEnabledTasks = backupStageCount + maintenanceTaskCount

        if (totalEnabledTasks == 0) {
            return OperationRunResult(
                success = false,
                progress = OperationProgress(
                    isFinished = true,
                    error = context.getString(R.string.maintenance_error_no_tasks),
                    finalSummary = context.getString(R.string.maintenance_summary_no_tasks)
                )
            )
        }

        val startTime = SystemClock.elapsedRealtime()
        var completedTaskUnits = 0
        var progressState = OperationProgress(
            stageTitle = context.getString(R.string.progress_initializing),
            isStageIndeterminate = true
        )
        val summaries = mutableListOf<String>()
        val skippedPostBackupRefresh = shouldSkipPostBackupSnapshotRefresh(request)
        var overallSuccess = true
        var backupSucceeded = true
        var backupCompletedSuccessfully = false
        var maintenanceSucceeded = false
        var wasCancelled = false

        fun mapChildProgress(
            child: OperationProgress,
            spanTasks: Int,
            totalTasks: Int = totalEnabledTasks
        ): OperationProgress {
            val isSingleTask = totalTasks == 1
            val remappedOverall = (
                completedTaskUnits + (child.overallPercentage.coerceIn(0f, 1f) * spanTasks)
            ) / totalTasks.toFloat()

            return child.copy(
                overallPercentage = remappedOverall,
                isOverallIndeterminate = isSingleTask && child.isOverallIndeterminate,
                elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000,
                isFinished = false,
                error = null,
                finalSummary = ""
            )
        }

        try {
            throwIfCancelled()

            if (request.backupEnabled) {
                val backupRequest = BackupWorkRequest(
                    repositoryKey = request.repositoryKey,
                    backupTypes = request.backupTypes,
                    selectedPackageNames = request.selectedPackageNames,
                    selectAllApps = request.selectAllApps,
                    excludedPackageNames = request.excludedPackageNames,
                    appBackupTypes = request.appBackupTypes,
                    appExcludedPaths = request.appExcludedPaths,
                    selectedSystemPackageNames = request.selectedSystemPackageNames,
                    systemAppsBackupTypes = request.systemAppsBackupTypes,
                    systemAppBackupTypes = request.systemAppBackupTypes,
                    systemAppExcludedPaths = request.systemAppExcludedPaths,
                    customDirectories = request.customDirectories,
                    excludedCustomDirectories = request.excludedCustomDirectories,
                    deviceData = request.deviceData,
                    softkeystoreIdentity = request.softkeystoreIdentity,
                    backupTags = request.backupTags,
                    requireUnmeteredNetwork = request.requireUnmeteredNetwork
                )

                val result = backupRunner.run(
                    request = backupRequest,
                    onProgress = { childProgress ->
                        progressState = mapChildProgress(childProgress, backupStageCount)
                        onProgress(progressState)
                    },
                    shouldStop = shouldStop,
                    stageContext = OperationStageContext(
                        completedStagesBefore = completedTaskUnits,
                        totalStages = totalEnabledTasks
                    ),
                    refreshSnapshotsOnSuccess = !skippedPostBackupRefresh
                )

                completedTaskUnits += backupStageCount
                summaries += context.getString(
                    R.string.run_tasks_phase_summary,
                    context.getString(R.string.operation_backup),
                    result.progress.finalSummary
                )
                backupSucceeded = result.success
                backupCompletedSuccessfully = result.success
                overallSuccess = overallSuccess && result.success
                throwIfCancelled()
            }

            val maintenancePlan = buildPostBackupMaintenancePlan(request, backupSucceeded)
            if (maintenancePlan.skippedForgetDueToFailedBackup) {
                summaries += context.getString(
                    R.string.run_tasks_phase_summary,
                    context.getString(R.string.maintenance_task_forget),
                    context.getString(R.string.run_tasks_forget_skipped_backup_failed)
                )
            }

            val maintenanceRequest = maintenancePlan.request
            if (maintenanceRequest != null) {
                val effectiveTotalTasks = backupStageCount + maintenancePlan.taskCount
                val result = maintenanceRunner.run(
                    request = maintenanceRequest,
                    onProgress = { childProgress ->
                        progressState = mapChildProgress(
                            child = childProgress,
                            spanTasks = maintenancePlan.taskCount,
                            totalTasks = effectiveTotalTasks
                        )
                        onProgress(progressState)
                    },
                    shouldStop = shouldStop,
                    stageContext = OperationStageContext(
                        completedStagesBefore = completedTaskUnits,
                        totalStages = effectiveTotalTasks
                    )
                )

                completedTaskUnits += maintenancePlan.taskCount
                summaries += context.getString(
                    R.string.run_tasks_phase_summary,
                    context.getString(R.string.operation_maintenance),
                    result.progress.finalSummary
                )
                maintenanceSucceeded = result.success
                overallSuccess = overallSuccess && result.success
                throwIfCancelled()
            }
        } catch (e: OperationCancelledException) {
            overallSuccess = false
            wasCancelled = true
            summaries += context.getString(R.string.operation_interrupted)
        } catch (e: Exception) {
            overallSuccess = false
            summaries += context.getString(R.string.error_fatal_with_message, e.message ?: "")
        }

        if (shouldInvalidateDeferredSnapshotCache(
                backupCompletedSuccessfully = backupCompletedSuccessfully,
                skippedPostBackupRefresh = skippedPostBackupRefresh,
                maintenanceSucceeded = maintenanceSucceeded
            )
        ) {
            repositoriesRepository.getRepositoryByKey(request.repositoryKey)
                ?.path
                ?.let(resticRepository::clearSnapshots)
        }

        val finalSummary = summaries.joinToString("\n\n").trim()
        return OperationRunResult(
            success = overallSuccess,
            progress = progressState.copy(
                stageTitle = if (overallSuccess) {
                    context.getString(R.string.progress_operation_complete, context.getString(R.string.operation_run_tasks))
                } else {
                    context.getString(R.string.progress_operation_failed, context.getString(R.string.operation_run_tasks))
                },
                stagePercentage = 1f,
                overallPercentage = 1f,
                elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000,
                isFinished = true,
                error = if (!overallSuccess) {
                    if (wasCancelled) context.getString(R.string.operation_interrupted)
                    else context.getString(R.string.run_tasks_error_one_or_more_failed)
                } else {
                    null
                },
                finalSummary = finalSummary
            )
        )
    }
}

internal fun shouldSkipPostBackupSnapshotRefresh(request: RunTasksWorkRequest): Boolean =
    request.backupEnabled && (request.forgetSnapshots || request.pruneRepo)

internal fun shouldInvalidateDeferredSnapshotCache(
    backupCompletedSuccessfully: Boolean,
    skippedPostBackupRefresh: Boolean,
    maintenanceSucceeded: Boolean
): Boolean = backupCompletedSuccessfully && skippedPostBackupRefresh && !maintenanceSucceeded

internal data class PostBackupMaintenancePlan(
    val request: MaintenanceWorkRequest?,
    val taskCount: Int,
    val skippedForgetDueToFailedBackup: Boolean
)

internal fun buildPostBackupMaintenancePlan(
    request: RunTasksWorkRequest,
    backupSucceeded: Boolean
): PostBackupMaintenancePlan {
    val skipForget = request.backupEnabled && !backupSucceeded && request.forgetSnapshots
    val effectiveForget = request.forgetSnapshots && !skipForget
    val effectiveTaskCount = listOf(
        request.unlockRepo,
        effectiveForget,
        request.pruneRepo,
        request.checkRepo
    ).count { it }
    val maintenanceRequest = if (effectiveTaskCount > 0) {
        MaintenanceWorkRequest(
            repositoryKey = request.repositoryKey,
            checkRepo = request.checkRepo,
            pruneRepo = request.pruneRepo,
            unlockRepo = request.unlockRepo,
            readData = request.readData,
            forgetSnapshots = effectiveForget,
            keepLast = request.keepLast,
            keepDaily = request.keepDaily,
            keepWeekly = request.keepWeekly,
            keepMonthly = request.keepMonthly,
            keepYearly = request.keepYearly,
            forgetAllHosts = request.forgetAllHosts,
            forgetHosts = request.forgetHosts,
            forgetTags = request.forgetTags,
            forgetGroupByHost = request.forgetGroupByHost,
            forgetGroupByTags = request.forgetGroupByTags
        )
    } else {
        null
    }
    return PostBackupMaintenancePlan(
        request = maintenanceRequest,
        taskCount = effectiveTaskCount,
        skippedForgetDueToFailedBackup = skipForget
    )
}
