package io.github.hddq.restoid.work

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.BuildConfig
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AndroidSettingsBackupRepository
import io.github.hddq.restoid.data.AppInfoRepository
import io.github.hddq.restoid.data.CalendarBackupRepository
import io.github.hddq.restoid.data.CallLogsBackupRepository
import io.github.hddq.restoid.data.CommandResult
import io.github.hddq.restoid.data.CommandRunner
import io.github.hddq.restoid.data.ContactsBackupRepository
import io.github.hddq.restoid.data.DefaultPrivilegedBridgeClient
import io.github.hddq.restoid.data.HealthConnectBackupRepository
import io.github.hddq.restoid.data.MessagesBackupRepository
import io.github.hddq.restoid.data.NetworkPolicyManagerHelper
import io.github.hddq.restoid.data.OperationLockManager
import io.github.hddq.restoid.data.PreferencesRepository
import io.github.hddq.restoid.data.PrivilegedBridgeClient
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.ResticBinaryManager
import io.github.hddq.restoid.data.ResticRepository
import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.data.SpecialPermissionsManager
import io.github.hddq.restoid.data.KeystoreScanner
import io.github.hddq.restoid.data.Softkeystore
import io.github.hddq.restoid.data.SsaidManager
import io.github.hddq.restoid.data.WallpaperBackupRepository
import io.github.hddq.restoid.data.WifiNetworksBackupRepository
import io.github.hddq.restoid.data.bridgeCommandRunner
import io.github.hddq.restoid.data.rootCommandRunner
import io.github.hddq.restoid.model.AndroidSettingsBackupMetadata
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.AppMetadata
import io.github.hddq.restoid.model.SoftkeystoreIdentityMetadata
import io.github.hddq.restoid.model.BackupTagRules
import io.github.hddq.restoid.model.CalendarBackupMetadata
import io.github.hddq.restoid.model.CallLogsBackupMetadata
import io.github.hddq.restoid.model.ContactsBackupMetadata
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.model.CustomDirectoryMetadata
import io.github.hddq.restoid.model.DeviceDataMetadata
import io.github.hddq.restoid.model.HealthConnectBackupMetadata
import io.github.hddq.restoid.model.MessagesBackupMetadata
import io.github.hddq.restoid.model.WallpaperBackupMetadata
import io.github.hddq.restoid.model.WifiNetworksBackupMetadata
import io.github.hddq.restoid.ui.shared.OperationProgress
import io.github.hddq.restoid.util.ApkSnapshotPaths
import io.github.hddq.restoid.util.DeviceUtils
import io.github.hddq.restoid.util.ResticOutputParser
import io.github.hddq.restoid.util.StorageUtils
import io.github.hddq.restoid.util.buildResticCommand
import io.github.hddq.restoid.util.buildResticExcludeFlags
import io.github.hddq.restoid.util.escapeResticPattern
import io.github.hddq.restoid.util.expandScopedExcludePatterns
import io.github.hddq.restoid.util.chownResticDirsToApp
import io.github.hddq.restoid.util.resticCacheDir
import io.github.hddq.restoid.util.shellQuote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

class BackupOperationRunner(
    private val context: Context,
    private val repositoriesRepository: RepositoriesRepository,
    private val resticBinaryManager: ResticBinaryManager,
    private val resticRepository: ResticRepository,
    private val appInfoRepository: AppInfoRepository,
    private val operationLockManager: OperationLockManager,
    private val preferencesRepository: PreferencesRepository = PreferencesRepository(context),
    private val contactsBackupRepository: ContactsBackupRepository = ContactsBackupRepository(context),
    private val callLogsBackupRepository: CallLogsBackupRepository = CallLogsBackupRepository(context),
    private val messagesBackupRepository: MessagesBackupRepository = MessagesBackupRepository(context),
    private val calendarBackupRepository: CalendarBackupRepository = CalendarBackupRepository(context),
    private val healthConnectBackupRepository: HealthConnectBackupRepository = HealthConnectBackupRepository(context),
    private val androidSettingsBackupRepository: AndroidSettingsBackupRepository = AndroidSettingsBackupRepository(context),
    private val wifiNetworksBackupRepository: WifiNetworksBackupRepository = WifiNetworksBackupRepository(context),
    private val wallpaperBackupRepository: WallpaperBackupRepository = WallpaperBackupRepository(context),
    private val privilegedBridgeClient: PrivilegedBridgeClient = DefaultPrivilegedBridgeClient(context)
) {

    suspend fun run(
        request: BackupWorkRequest,
        onProgress: (OperationProgress) -> Unit,
        shouldStop: () -> Boolean = { false },
        stageContext: OperationStageContext = OperationStageContext(
            completedStagesBefore = 0,
            totalStages = 3
        ),
        refreshSnapshotsOnSuccess: Boolean = true
    ): OperationRunResult {
        val hasRoot = Shell.getShell().isRoot
        Softkeystore.refresh()
        val access = AccessSnapshot.current(context, root = hasRoot, shizuku = !hasRoot && privilegedBridgeClient.isAvailable())
        val installed = appInfoRepository.getInstalledPackageNamesForBackup(request.selectAllApps)
        val missing = request.missingAccess(access, installed)
        if (missing.isNotEmpty()) return missingAccessResult(context, missing)
        val installedForSelectAll = if (request.selectAllApps) installed else null
        if (hasRoot) {
            return runEffective(
                request = request,
                onProgress = onProgress,
                shouldStop = shouldStop,
                stageContext = stageContext,
                bridge = null,
                installedUserPackageNames = installedForSelectAll,
                refreshSnapshotsOnSuccess = refreshSnapshotsOnSuccess
            )
        }
        val needsShizuku = with(request) {
            selectedAppBackupTypes(
                selectAllApps,
                selectedPackageNames,
                excludedPackageNames,
                installed,
                backupTypes,
                appBackupTypes,
                selectedSystemPackageNames,
                systemAppsBackupTypes,
                systemAppBackupTypes
            )
        }.any { it.specialAccess || it.accessibility || it.networkPolicy }
        return if (needsShizuku) {
            withShizukuBridge(context, privilegedBridgeClient) { bridge ->
                runEffective(
                    request = request,
                    onProgress = onProgress,
                    shouldStop = shouldStop,
                    stageContext = stageContext,
                    bridge = bridge,
                    installedUserPackageNames = installedForSelectAll,
                    refreshSnapshotsOnSuccess = refreshSnapshotsOnSuccess
                )
            }
        } else {
            runEffective(
                request = request,
                onProgress = onProgress,
                shouldStop = shouldStop,
                stageContext = stageContext,
                bridge = null,
                installedUserPackageNames = installedForSelectAll,
                refreshSnapshotsOnSuccess = refreshSnapshotsOnSuccess
            )
        }
    }

    private suspend fun runEffective(
        request: BackupWorkRequest,
        onProgress: (OperationProgress) -> Unit,
        shouldStop: () -> Boolean,
        stageContext: OperationStageContext,
        bridge: IPrivilegedBridge?,
        installedUserPackageNames: List<String>? = null,
        refreshSnapshotsOnSuccess: Boolean = true
    ): OperationRunResult {
        val commandRunner = bridge?.let(::bridgeCommandRunner) ?: rootCommandRunner
        fun throwIfCancelled() {
            if (shouldStop()) {
                throw OperationCancelledException(context.getString(R.string.operation_interrupted))
            }
        }

        val startTime = SystemClock.elapsedRealtime()
        var progressState = OperationProgress(stageTitle = context.getString(R.string.progress_initializing))
        onProgress(progressState)
        throwIfCancelled()

        var operationLockAcquired = false
        var fileList: File? = null
        var restoidMetadataFile: File? = null
        var stagingRoot: File? = null
        var deviceDataStagingDirs: List<File> = emptyList()
        var identityStagingFile: File? = null
        var isSuccess = false
        var summary = ""
        var finalSummaryProgress: OperationProgress? = null
        var repoPath: String? = null
        var repositoryEnvironment: Map<String, String> = emptyMap()
        var repositoryResticOptions: Map<String, String> = emptyMap()
        var password: String? = null
        var snapshotId: String? = null
        var repositoryId: String? = null
        val totalStages = 3
        var currentStage = 1

        try {
            throwIfCancelled()
            val selectedApps = resolveBackupTargetApps(
                request = request,
                getInstalledUserApps = appInfoRepository::getInstalledUserApps,
                getAppInfoForPackages = { packages ->
                    appInfoRepository.getAppInfoForPackages(packages, includeIcons = false)
                },
                installedUserPackageNames = installedUserPackageNames
            )
            val notInstalledWarning = notInstalledTargetPackages(request, selectedApps).takeIf { it.isNotEmpty() }?.let {
                context.getString(R.string.backup_warning_apps_not_installed, it.joinToString(", "))
            }
            val shellPathResolver = StorageUtils.ShellPathResolver()
            val resolvedExcludedCustomDirectories = request.excludedCustomDirectories.map { dirUriStr ->
                throwIfCancelled()
                val realPath = StorageUtils.resolveCustomDirectoryPath(dirUriStr) ?: dirUriStr
                shellPathResolver.resolve(realPath)
            }
            val errorState = preflightChecks(request, selectedApps, resolvedExcludedCustomDirectories, notInstalledWarning)
            if (errorState != null) {
                return OperationRunResult(success = false, progress = errorState)
            }

            val repository = repositoriesRepository.getRepositoryByKey(request.repositoryKey)
                ?: throw IllegalStateException(context.getString(R.string.error_no_backup_repository_selected))

            operationLockManager.acquire(repository.backendType)
            operationLockAcquired = true

            val resticPath = resticBinaryManager.getBinaryPath()
                ?: throw IllegalStateException(context.getString(R.string.error_restic_not_installed))
            repositoryId = repository.id
            if (repositoryId == null) throw IllegalStateException(context.getString(R.string.backup_error_repository_id_not_found))

            val currentRepoPath = repository.path
            repositoryEnvironment = repositoriesRepository.getExecutionEnvironmentVariables(request.repositoryKey)
            repositoryResticOptions = repositoriesRepository.getExecutionResticOptions(request.repositoryKey)
            val currentPassword = repositoriesRepository.getRepositoryPassword(request.repositoryKey)
                ?: throw IllegalStateException(context.getString(R.string.error_password_not_found_for_repository))
            repoPath = currentRepoPath
            password = currentPassword

            val emitStageProgress: (String, Float, Float, Boolean) -> Unit = { stageTitle, stagePercentage, overallPercentage, isStageIndeterminate ->
                progressState = progressState.copy(
                    stageTitle = stageTitle,
                    stagePercentage = stagePercentage,
                    overallPercentage = overallPercentage,
                    isStageIndeterminate = isStageIndeterminate,
                    elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000,
                    isFinished = false
                )
                onProgress(progressState)
            }

            emitStageProgress(
                context.getString(
                    R.string.backup_stage_preparing,
                    stageContext.absoluteStage(currentStage),
                    stageContext.totalStages
                ),
                0f,
                0f,
                true
            )
            throwIfCancelled()

            val stagingBaseDir = prepareCleanStagingBaseDir(context)
            val backupWarnings = mutableListOf<String>()
            notInstalledWarning?.let { backupWarnings += it }
            deviceDataStagingDirs = request.deviceData.enabledTypes().map { File(stagingBaseDir, it.relativeStagingPath) }
            val (pathsToBackup, excludePatterns, preparedMetadata) = prepareBackupData(
                selectedApps,
                request,
                stagingBaseDir,
                shouldStop,
                commandRunner,
                bridge,
                shellPathResolver,
                resolvedExcludedCustomDirectories,
                backupWarnings
            )
            // The identity gets its own staged file: restoid.json is cached on the device, the identity must not be.
            val identityMetadata = if (request.softkeystoreIdentity) {
                val identityFile = File(stagingBaseDir, SOFTKEYSTORE_IDENTITY_STAGING_PATH)
                identityStagingFile = identityFile
                identityFile.parentFile?.mkdirs()
                identityFile.writeText(Softkeystore.exportIdentity(context))
                pathsToBackup.add(identityFile.absolutePath)
                SoftkeystoreIdentityMetadata(path = identityFile.absolutePath)
            } else {
                null
            }
            val metadata = preparedMetadata.copy(softkeystoreIdentity = identityMetadata)
            restoidMetadataFile = File(stagingBaseDir, "restoid.json")
            val json = Json { prettyPrint = true }
            restoidMetadataFile.writeText(json.encodeToString(metadata))
            pathsToBackup.add(0, restoidMetadataFile.absolutePath)

            val hasDeviceDataBackup = metadata.deviceData != null
            if (pathsToBackup.size <= 1 &&
                metadata.apps.values.none { it.types.any { type -> type in AppMetadata.METADATA_ONLY_BACKUP_TYPES } } &&
                metadata.customDirectories.isEmpty() &&
                !hasDeviceDataBackup &&
                identityMetadata == null
            ) {
                throw IllegalStateException(context.getString(R.string.backup_error_no_files_selected_for_items))
            }

            currentStage = 2
            val stage2Title = context.getString(
                R.string.backup_stage_running,
                stageContext.absoluteStage(currentStage),
                stageContext.totalStages
            )
            emitStageProgress(stage2Title, 0f, (currentStage - 1f) / totalStages, false)
            throwIfCancelled()

            val existingPathSet = pathsToBackup.toSet()
            val apkPathsByPackage = linkedMapOf<String, List<String>>()
            selectedApps.forEach { app ->
                val effectiveTypes = request.appBackupTypes[app.packageName] ?: request.backupTypes
                if (effectiveTypes.apk) {
                    val existingApks = app.apkPaths.distinct().filter { it in existingPathSet }
                    if (existingApks.isNotEmpty()) {
                        apkPathsByPackage[app.packageName] = existingApks
                    }
                }
            }
            val (apkDirSymlinks, apkSourceToRelativePath) =
                ApkSnapshotPaths.buildStagedApkRelativePaths(apkPathsByPackage)

            val mediaRwRegex = Regex("^/mnt/media_rw/([A-Fa-f0-9-]+)(?:/(.*))?$")
            val needsMediaRwStaging = !Shell.getShell().isRoot && pathsToBackup.any { mediaRwRegex.matches(it) }
            val needsApkStaging = apkSourceToRelativePath.isNotEmpty()
            val effectivePathsToBackup = if (needsMediaRwStaging || needsApkStaging) {
                val root = File(stagingBaseDir, ApkSnapshotPaths.STAGING_DIR_NAME)
                Shell.cmd("rm -rf ${shellQuote(root.absolutePath)}").exec()
                root.mkdirs()
                stagingRoot = root

                apkDirSymlinks.forEach { (relativeLinkPath, targetDir) ->
                    val linkFile = File(root, relativeLinkPath)
                    createReadableStagingParents(root, linkFile.parentFile)
                    android.system.Os.symlink(targetDir, linkFile.absolutePath)
                }

                val mediaRwDir = if (needsMediaRwStaging) File(root, "mnt/media_rw").also { it.mkdirs() } else null
                val linkedUuids = mutableSetOf<String>()
                pathsToBackup.distinct().flatMap { path ->
                    val stagedApkPath = apkSourceToRelativePath[path]
                    if (stagedApkPath != null) {
                        listOf(stagedApkPath)
                    } else if (needsMediaRwStaging) {
                        val match = mediaRwRegex.matchEntire(path)
                        if (match != null) {
                            val uuid = match.groupValues[1]
                            val subPath = match.groupValues[2].trim('/')
                            if (linkedUuids.add(uuid)) {
                                val linkTarget = "/mnt/media_rw/$uuid"
                                val linkFile = File(mediaRwDir!!, uuid)
                                android.system.Os.symlink(linkTarget, linkFile.absolutePath)
                            }
                            if (subPath.isNotEmpty()) {
                                listOf("mnt/media_rw/$uuid/$subPath")
                            } else {
                                val entries = File("/mnt/media_rw/$uuid").list()
                                    ?: throw IllegalStateException("Failed to read directory contents of /mnt/media_rw/$uuid")
                                entries.map { entry -> "mnt/media_rw/$uuid/$entry" }
                            }
                        } else {
                            listOf(path)
                        }
                    } else {
                        listOf(path)
                    }
                }
            } else {
                pathsToBackup.distinct()
            }

            fileList = File.createTempFile("restic-files-", ".raw", stagingBaseDir)
            fileList.writeText(
                effectivePathsToBackup.distinct().joinToString(separator = "\u0000", postfix = "\u0000")
            )

            val tags = (listOf("restoid", "backup") + BackupTagRules.sanitizeBackupTags(request.backupTags)).distinct()
            val tagFlags = tags.joinToString(" ") { "--tag ${shellQuote(it)}" }
            val effectiveExcludePatterns = if (needsMediaRwStaging) {
                excludePatterns.flatMap { pattern ->
                    val match = mediaRwRegex.matchEntire(pattern)
                    if (match != null) {
                        val uuid = match.groupValues[1]
                        val subPath = match.groupValues[2].trim('/')
                        if (subPath.isNotEmpty()) {
                            listOf(pattern, "mnt/media_rw/$uuid/$subPath")
                        } else {
                            listOf(pattern, "mnt/media_rw/$uuid")
                        }
                    } else {
                        listOf(pattern)
                    }
                }
            } else {
                excludePatterns
            }
            val excludeFlags = buildResticExcludeFlags(effectiveExcludePatterns)

            val deviceHostname = preferencesRepository.getDeviceHostname()
            val preBackupSnapshots = resticRepository.getSnapshots(
                currentRepoPath,
                currentPassword,
                repositoryEnvironment,
                repositoryResticOptions
            ).getOrNull()
            val parentSnapshotId = preBackupSnapshots?.let { snapshots ->
                val absoluteTargets = effectivePathsToBackup.map { path ->
                    stagingRoot?.takeUnless { path.startsWith("/") }?.let { File(it, path).path } ?: File(path).path
                }
                selectParentSnapshot(snapshots, deviceHostname, absoluteTargets)
            }
            val parentFlag = parentSnapshotId?.let { " --parent ${shellQuote(it)}" }.orEmpty()

            val command = buildString {
                stagingRoot?.let { root ->
                    append("cd ").append(shellQuote(root.absolutePath)).append(" && ")
                }
                append(
                    buildResticCommand(
                        resticPath = resticPath,
                        repoPath = currentRepoPath,
                        password = password,
                        cacheDir = resticCacheDir(context.cacheDir),
                        subcommand = "backup --files-from-raw ${shellQuote(fileList.absolutePath)}" +
                            " --host ${shellQuote(deviceHostname)} --json --verbose=2 $tagFlags$parentFlag",
                        environmentVariables = repositoryEnvironment,
                        resticOptions = repositoryResticOptions
                    )
                )
                if (excludeFlags.isNotEmpty()) {
                    append(' ')
                    append(excludeFlags)
                }
            }

            val outcome = BackupOutcomeClassifier()
            val errorMessages = outcome.errorMessages

            val stdoutCallback = object : CallbackList<String>(Runnable::run) {
                override fun onAddElement(line: String) {
                    outcome.onLine(line, isStderr = false)

                    ResticOutputParser.parse(line, context)?.let { progressUpdate ->
                        if (progressUpdate.isFinished) {
                            finalSummaryProgress = progressUpdate
                            snapshotId = progressUpdate.snapshotId
                        }
                        progressState = progressUpdate.copy(
                            isFinished = false,
                            stageTitle = stage2Title,
                            isStageIndeterminate = false,
                            overallPercentage = (currentStage - 1 + progressUpdate.stagePercentage) / totalStages,
                            elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                        )
                        onProgress(progressState)
                    }
                }
            }
            val stderr = mutableListOf<String>()
            val stderrCallback = object : CallbackList<String>(Runnable::run) {
                override fun onAddElement(line: String) {
                    stderr.add(line)
                    outcome.onLine(line, isStderr = true)
                }
            }
            throwIfCancelled()
            val result = Shell.cmd(command).to(stdoutCallback, stderrCallback).exec()

            // Cancel stops restic with pkill, which can miss a restic that was just starting. Treat a run that
            // finished after cancel like a failed one, so its snapshot is discarded and the run reports cancelled.
            if (!outcome.isSuccess(result.code) || shouldStop()) {
                val cleanup = withContext(NonCancellable) {
                    cleanupIncompleteSnapshotIfNeeded(snapshotId) { failedSnapshotId ->
                        resticRepository.forgetSnapshot(
                            repoPath = currentRepoPath,
                            password = currentPassword,
                            snapshotId = failedSnapshotId,
                            environmentVariables = repositoryEnvironment,
                            resticOptions = repositoryResticOptions
                        )
                    }
                }
                throwIfCancelled()
                val baseError = if (errorMessages.isNotEmpty()) {
                    errorMessages.joinToString("\n")
                } else {
                    stderr.joinToString("\n")
                }.ifEmpty {
                    context.getString(R.string.backup_error_command_failed_with_code, result.code)
                }
                val cleanupNote = when (cleanup.outcome) {
                    IncompleteSnapshotCleanupOutcome.NOT_NEEDED -> null
                    IncompleteSnapshotCleanupOutcome.DISCARDED -> context.getString(
                        R.string.backup_error_incomplete_snapshot_discarded,
                        cleanup.snapshotShortId.orEmpty()
                    )
                    IncompleteSnapshotCleanupOutcome.FAILED -> context.getString(
                        R.string.backup_error_incomplete_snapshot_discard_failed,
                        cleanup.snapshotShortId.orEmpty(),
                        cleanup.errorMessage.orEmpty()
                    )
                }
                throw IllegalStateException(listOfNotNull(baseError, cleanupNote).joinToString("\n"))
            }
            throwIfCancelled()
            if (snapshotId == null) {
                val baseError = if (errorMessages.isNotEmpty()) {
                    errorMessages.joinToString("\n")
                } else {
                    stderr.joinToString("\n")
                }.ifEmpty {
                    context.getString(R.string.backup_error_command_failed_with_code, result.code)
                }
                throw IllegalStateException(baseError)
            }

            currentStage = 3
            val stage3Title = context.getString(
                R.string.backup_stage_finalizing,
                stageContext.absoluteStage(currentStage),
                stageContext.totalStages
            )
            emitStageProgress(stage3Title, 0f, (currentStage - 1f) / totalStages, true)
            throwIfCancelled()

            try {
                val metadataDir = File(context.filesDir, "metadata/$repositoryId")
                if (!metadataDir.exists()) metadataDir.mkdirs()
                val destFile = File(metadataDir, "$snapshotId.json")

                val apkDirByPackage = selectedApps.mapNotNull { app ->
                    val apkDir = app.apkPaths.firstOrNull()?.let { File(it).parentFile?.absolutePath }
                    if (apkDir != null) app.packageName to apkDir else null
                }.toMap()

                val finalMetadata = resticRepository.populateMetadataSizes(
                    repoPath = currentRepoPath,
                    password = currentPassword,
                    snapshotId = snapshotId!!,
                    metadata = metadata,
                    apkDirByPackage = apkDirByPackage,
                    environmentVariables = repositoryEnvironment,
                    resticOptions = repositoryResticOptions
                ).getOrDefault(metadata)

                val jsonPretty = Json { prettyPrint = true }
                destFile.writeText(jsonPretty.encodeToString(finalMetadata))
            } catch (_: Exception) {
                backupWarnings += context.getString(R.string.backup_warning_metadata_not_saved)
            }

            resticRepository.backupMetadata(
                repositoryId = repositoryId,
                repoPath = currentRepoPath,
                password = currentPassword,
                deviceHostname = deviceHostname,
                environmentVariables = repositoryEnvironment,
                resticOptions = repositoryResticOptions,
                existingSnapshots = preBackupSnapshots
            )
            throwIfCancelled()
            emitStageProgress(stage3Title, 1f, 1f, false)

            isSuccess = true
            summary = finalSummaryProgress?.finalSummary
                ?: context.resources.getQuantityString(
                    R.plurals.backup_summary_success_items,
                    selectedApps.size,
                    selectedApps.size
                )
            if (backupWarnings.isNotEmpty()) {
                summary += "\n" + backupWarnings.joinToString("\n")
            }
        } catch (e: OperationCancelledException) {
            isSuccess = false
            summary = context.getString(R.string.operation_interrupted)
        } catch (e: Exception) {
            isSuccess = false
            summary = appendLowStorageHintIfNeeded(
                context,
                context.getString(R.string.error_fatal_with_message, e.message ?: "")
            )
        } finally {
            if (operationLockAcquired) {
                operationLockManager.release()
            }
            fileList?.delete()
            restoidMetadataFile?.delete()
            identityStagingFile?.let { it.delete(); it.parentFile?.delete() }
            stagingRoot?.let(::removeStagingDir)
            deviceDataStagingDirs.forEach(::removeStagingDir)
            chownResticDirsToApp(
                appCacheDir = context.cacheDir,
                appFilesDir = context.filesDir,
                includeRcloneConfig = !repositoryEnvironment["RCLONE_CONFIG"].isNullOrBlank()
            )
        }

        val finalProgress = progressState.copy(
            isFinished = true,
            error = if (!isSuccess) summary else null,
            finalSummary = summary,
            filesNew = finalSummaryProgress?.filesNew ?: 0,
            filesChanged = finalSummaryProgress?.filesChanged ?: 0,
            dataAdded = finalSummaryProgress?.dataAdded ?: 0,
            totalDuration = finalSummaryProgress?.totalDuration ?: ((SystemClock.elapsedRealtime() - startTime) / 1000.0),
            elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
        )

        if (isSuccess && refreshSnapshotsOnSuccess && repoPath != null && password != null) {
            resticRepository.refreshSnapshots(
                repoPath,
                password,
                repositoryEnvironment,
                repositoryResticOptions
            )
        }

        return OperationRunResult(success = isSuccess, progress = finalProgress)
    }

    private suspend fun prepareBackupData(
        selectedApps: List<AppInfo>,
        request: BackupWorkRequest,
        stagingBaseDir: File,
        shouldStop: () -> Boolean,
        commandRunner: CommandRunner,
        bridge: IPrivilegedBridge?,
        shellPathResolver: StorageUtils.ShellPathResolver,
        resolvedExcludedCustomDirectories: List<String>,
        warnings: MutableList<String> = mutableListOf()
    ): Triple<MutableList<String>, List<String>, RestoidMetadata> {
        val customDirectories = request.customDirectories
        val deviceData = request.deviceData
        val systemPackageSet = request.selectedSystemPackageNames.toSet()
        fun isSystemTarget(app: AppInfo): Boolean = app.isSystemApp || app.packageName in systemPackageSet
        fun effectiveTypesFor(app: AppInfo): BackupTypeSelection = request.effectiveBackupTypesFor(app)
        fun excludedPathsFor(app: AppInfo): List<String> =
            if (isSystemTarget(app)) request.systemAppExcludedPaths[app.packageName].orEmpty()
            else request.appExcludedPaths[app.packageName].orEmpty()
        fun throwIfCancelled() {
            if (shouldStop()) {
                throw OperationCancelledException(context.getString(R.string.operation_interrupted))
            }
        }

        val pathsToBackup = mutableListOf<String>()
        val excludePatterns = mutableListOf<String>()
        val protectedBackupPaths = mutableListOf(stagingBaseDir.absolutePath)
        val appMetadataMap = mutableMapOf<String, AppMetadata>()
        val currentUserId = DeviceUtils.currentUserId()
        val anySpecialAccess = selectedApps.any { effectiveTypesFor(it).specialAccess }
        val anyAccessibility = selectedApps.any { effectiveTypesFor(it).accessibility }
        val anyNetworkPolicy = selectedApps.any { effectiveTypesFor(it).networkPolicy }
        val anySsaid = selectedApps.any { effectiveTypesFor(it).ssaid }
        val specialPermissionsManager = if (anySpecialAccess || anyAccessibility) {
            SpecialPermissionsManager(context, commandRunner)
        } else {
            null
        }
        val accessSnapshot = specialPermissionsManager?.captureDeviceAccessSnapshot(
            userId = currentUserId,
            includeSpecialAccess = anySpecialAccess,
            includeAccessibility = anyAccessibility
        )
        var networkPolicyCaptureFailed = false
        val networkPoliciesByPackage = if (anyNetworkPolicy) {
            val networkPolicyPackages = selectedApps
                .filter { effectiveTypesFor(it).networkPolicy }
                .map { it.packageName }
            try {
                NetworkPolicyManagerHelper(
                    context = context,
                    privilegedBridgeClient = privilegedBridgeClient,
                    existingBridge = bridge
                ).captureNetworkPolicies(networkPolicyPackages)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                networkPolicyCaptureFailed = true
                Log.w("BackupOperationRunner", "Failed to capture network policies", e)
                warnings.add("Network policy backup skipped: ${e.message ?: e.javaClass.simpleName}")
                emptyMap()
            }
        } else {
            emptyMap()
        }
        val ssaidByPackage = if (anySsaid) {
            SsaidManager(context).readSsaidMap(currentUserId)
        } else {
            emptyMap()
        }
        val anyKeystoreData = selectedApps.any { effectiveTypesFor(it).let { types -> types.data || types.deviceProtectedData } }
        val anySoftwareKeys = selectedApps.any { effectiveTypesFor(it).softwareKeys }
        // With the softkeystore module, key counts tell software keys (which can be backed up) from hardware keys.
        val keyCounts = if ((anyKeystoreData || anySoftwareKeys) && Softkeystore.available.value) {
            runCatching { Softkeystore.keyCounts(currentUserId) }
                .onFailure { warnings.add(context.getString(R.string.backup_warning_softkeystore_status, it.message.orEmpty())) }
                .getOrNull()
        } else {
            null
        }
        val keystorePackages = when {
            !anyKeystoreData -> emptySet()
            keyCounts != null -> keyCounts.keys
            else -> KeystoreScanner.packagesWithKeys(context, currentUserId)
        }
        val softwareKeysByPackage = if (anySoftwareKeys && keyCounts != null) {
            val packages = selectedApps.filter { app ->
                effectiveTypesFor(app).softwareKeys && (keyCounts[app.packageName]?.software ?: 0) > 0
            }.map { it.packageName }
            runCatching { Softkeystore.exportKeys(context, packages, currentUserId) }
                .onFailure { warnings.add(context.getString(R.string.backup_warning_software_keys_export, it.message.orEmpty())) }
                .getOrDefault(emptyMap())
        } else {
            emptyMap()
        }

        val candidateAppPathsByPackage = selectedApps.associate { app ->
            app.packageName to generateFilePathsForApp(app, effectiveTypesFor(app))
        }
        val probedAppPaths = probePathsBatch(
            paths = candidateAppPathsByPackage.values.flatten(),
            throwIfCancelled = ::throwIfCancelled
        )

        selectedApps.forEach { app ->
            throwIfCancelled()
            val effectiveBackupTypes = effectiveTypesFor(app)
            val networkPolicyCaptured = effectiveBackupTypes.networkPolicy && app.packageName in networkPoliciesByPackage
            if (effectiveBackupTypes.networkPolicy && !networkPolicyCaptured && !networkPolicyCaptureFailed) {
                warnings.add("Network policy skipped for ${app.name}: package UID not eligible or unavailable")
            }
            val backupTypesList = mutableListOf<String>().apply {
                if (effectiveBackupTypes.apk && app.apkPaths.isNotEmpty()) add("apk")
                if (effectiveBackupTypes.data) add("data")
                if (effectiveBackupTypes.deviceProtectedData) add("user_de")
                if (effectiveBackupTypes.externalData) add("external_data")
                if (effectiveBackupTypes.obb) add("obb")
                if (effectiveBackupTypes.media) add("media")
                if (effectiveBackupTypes.permissions) add("permissions")
                if (effectiveBackupTypes.specialAccess) add("special_access")
                if (effectiveBackupTypes.accessibility) add("accessibility")
                if (networkPolicyCaptured) add("network_policy")
                if (effectiveBackupTypes.ssaid) add("ssaid")
                if (app.packageName in softwareKeysByPackage) add("software_keys")
            }
            val appPaths = candidateAppPathsByPackage[app.packageName].orEmpty()
            val existingAppPaths = appPaths.filter {
                val state = probedAppPaths[it]
                state != null && state != ProbedPathState.MISSING
            }
            pathsToBackup.addAll(existingAppPaths)
            protectedBackupPaths.addAll(existingAppPaths)

            excludePatterns.addAll(
                buildDefaultAppExcludePatterns(
                    packageName = app.packageName,
                    backupTypes = effectiveBackupTypes,
                    currentUserId = currentUserId,
                    includeNoBackupData = effectiveBackupTypes.noBackupData
                )
            )
            val resolvedAppExclusions = excludedPathsFor(app).map { excludedPath ->
                throwIfCancelled()
                val realPath = StorageUtils.resolveCustomDirectoryPath(excludedPath) ?: excludedPath
                shellPathResolver.resolve(realPath)
            }
            filterActiveAppExclusions(resolvedAppExclusions, existingAppPaths).forEach { shellPath ->
                excludePatterns.add(escapeResticPattern(shellPath))
            }

            throwIfCancelled()
            val installSource = appInfoRepository.getInstallSource(app.packageName)
            val grantedRuntimePermissions = if (effectiveBackupTypes.permissions) {
                appInfoRepository.getGrantedRuntimePermissions(app.packageName)
            } else {
                emptyList()
            }
            val specialAccess = if (effectiveBackupTypes.specialAccess && specialPermissionsManager != null && accessSnapshot != null) {
                specialPermissionsManager.collectSpecialAccess(app.packageName, currentUserId, accessSnapshot)
            } else {
                null
            }
            val accessibilityServices = if (effectiveBackupTypes.accessibility && accessSnapshot != null) {
                accessSnapshot.accessibilityServicesByPackage[app.packageName].orEmpty()
            } else {
                emptyList()
            }
            val networkPolicies = if (effectiveBackupTypes.networkPolicy) {
                networkPoliciesByPackage[app.packageName].orEmpty()
            } else {
                emptyList()
            }
            val ssaid = if (effectiveBackupTypes.ssaid) {
                ssaidByPackage[app.packageName]
            } else {
                null
            }
            val isSystemApp = isSystemTarget(app)
            val archiveInfo = if (!isSystemApp) {
                appInfoRepository.getAppArchiveMetadata(app.packageName)
            } else {
                null
            }
            appMetadataMap[app.packageName] = AppMetadata(
                size = 0L,
                types = backupTypesList,
                versionCode = app.versionCode,
                versionName = app.versionName,
                appName = app.name,
                installerPackageName = installSource.installerPackageName,
                packageSource = installSource.packageSource,
                grantedRuntimePermissions = grantedRuntimePermissions,
                specialAccess = specialAccess,
                enabledAccessibilityServices = accessibilityServices,
                networkPolicies = networkPolicies,
                ssaid = ssaid,
                hasKeystoreKeys = app.packageName in keystorePackages &&
                    (effectiveBackupTypes.data || effectiveBackupTypes.deviceProtectedData) &&
                    keyCounts?.get(app.packageName).let { counts ->
                        // Without the module every key counts; with it, only keys that won't be in the snapshot.
                        counts == null || counts.hardware > 0 || app.packageName !in softwareKeysByPackage
                    },
                softwareKeys = softwareKeysByPackage[app.packageName],
                isSystemApp = isSystemApp,
                archiveInfo = archiveInfo,
                detailedSizes = emptyMap()
            )
        }
        val customDirectoryMetadataMap = mutableMapOf<String, CustomDirectoryMetadata>()
        val resolvedCustomDirectories = customDirectories.map { dirUriStr ->
            throwIfCancelled()
            val realPath = StorageUtils.resolveCustomDirectoryPath(dirUriStr)
                ?: throw IllegalStateException(context.getString(R.string.custom_directories_unresolvable, dirUriStr))
            // Resolve path for shell in case it's on an external SD card or USB drive
            val shellPath = shellPathResolver.resolve(realPath)
            realPath to shellPath
        }
        val probedCustomDirs = probePathsBatch(
            paths = resolvedCustomDirectories.map { it.second },
            throwIfCancelled = ::throwIfCancelled
        )
        val includedCustomDirectoryRoots = mutableListOf<String>()
        resolvedCustomDirectories.forEach { (realPath, shellPath) ->
            throwIfCancelled()
            val state = probedCustomDirs[shellPath] ?: ProbedPathState.MISSING
            if (state == ProbedPathState.MISSING) {
                throw IllegalStateException(context.getString(R.string.custom_directory_not_found, realPath))
            }
            pathsToBackup.add(shellPath)
            val isDirectory = state == ProbedPathState.DIRECTORY
            if (isDirectory) {
                includedCustomDirectoryRoots.add(shellPath)
            }
            customDirectoryMetadataMap[shellPath] = CustomDirectoryMetadata(
                size = 0L,
                isDirectory = isDirectory
            )
        }
        resolvedExcludedCustomDirectories.forEach { shellPath ->
            throwIfCancelled()
            excludePatterns.add(escapeResticPattern(shellPath))
        }
        val scopedCustomPatterns = expandScopedExcludePatterns(
            patterns = request.excludedCustomPatterns,
            includedDirectoryRoots = includedCustomDirectoryRoots,
            protectedPaths = protectedBackupPaths
        )
        var deviceDataMetadata: DeviceDataMetadata? = null
        for (type in deviceData.enabledTypes()) {
            throwIfCancelled()
            val outputDir = File(stagingBaseDir, type.relativeStagingPath)
            val current = deviceDataMetadata ?: DeviceDataMetadata()
            deviceDataMetadata = when (type) {
                DeviceDataType.CONTACTS -> contactsBackupRepository.exportContacts(
                    outputDir = outputDir,
                    selectAllContactAccounts = deviceData.selectAllContactAccounts,
                    selectedContactAccountKeys = deviceData.selectedContactAccountKeys,
                    shouldStop = shouldStop
                ).let { exported ->
                    pathsToBackup.add(exported.outputDir.absolutePath)
                    current.copy(
                        contacts = ContactsBackupMetadata(
                            count = exported.contactCount,
                            size = exported.totalSizeBytes,
                            path = exported.outputDir.absolutePath,
                            accounts = exported.accounts
                        )
                    )
                }
                DeviceDataType.CALL_LOGS -> callLogsBackupRepository.exportCallLogs(
                    outputDir = outputDir,
                    shouldStop = shouldStop
                ).let { exported ->
                    pathsToBackup.add(exported.outputDir.absolutePath)
                    current.copy(
                        callLogs = CallLogsBackupMetadata(
                            count = exported.callLogCount,
                            size = exported.totalSizeBytes,
                            path = exported.outputDir.absolutePath
                        )
                    )
                }
                DeviceDataType.MESSAGES -> messagesBackupRepository.exportMessages(
                    outputDir = outputDir,
                    includeMms = deviceData.includeMms,
                    shouldStop = shouldStop
                ).let { exported ->
                    pathsToBackup.add(exported.outputDir.absolutePath)
                    current.copy(
                        messages = MessagesBackupMetadata(
                            smsCount = exported.smsCount,
                            mmsCount = exported.mmsCount,
                            size = exported.totalSizeBytes,
                            path = exported.outputDir.absolutePath
                        )
                    )
                }
                DeviceDataType.CALENDAR -> calendarBackupRepository.exportCalendars(
                    outputDir = outputDir,
                    selectAllCalendars = deviceData.selectAllCalendars,
                    selectedCalendarKeys = deviceData.selectedCalendarKeys,
                    shouldStop = shouldStop
                ).let { exported ->
                    pathsToBackup.add(exported.outputDir.absolutePath)
                    current.copy(
                        calendar = CalendarBackupMetadata(
                            count = exported.eventCount,
                            size = exported.totalSizeBytes,
                            path = exported.outputDir.absolutePath,
                            calendarCount = exported.calendarCount,
                            calendars = exported.calendars
                        )
                    )
                }
                DeviceDataType.HEALTH_CONNECT -> healthConnectBackupRepository.exportHealthConnect(
                    outputDir = outputDir,
                    shouldStop = shouldStop
                ).let { exported ->
                    pathsToBackup.add(exported.outputDir.absolutePath)
                    current.copy(
                        healthConnect = HealthConnectBackupMetadata(
                            count = exported.recordCount,
                            size = exported.totalSizeBytes,
                            path = exported.outputDir.absolutePath
                        )
                    )
                }
                DeviceDataType.ANDROID_SETTINGS -> androidSettingsBackupRepository.exportSettings(
                    outputDir = outputDir,
                    shouldStop = shouldStop
                ).let { exported ->
                    pathsToBackup.add(exported.outputDir.absolutePath)
                    if (exported.skippedNamespaces.isNotEmpty()) {
                        val skipped = exported.skippedNamespaces.joinToString(", ")
                        Log.w("BackupOperationRunner", "Android settings backup skipped namespaces: $skipped")
                        warnings.add(context.getString(R.string.backup_warning_android_settings_partial, skipped))
                    }
                    current.copy(
                        androidSettings = AndroidSettingsBackupMetadata(
                            count = exported.settingCount,
                            size = exported.totalSizeBytes,
                            path = exported.outputDir.absolutePath
                        )
                    )
                }
                DeviceDataType.WIFI_NETWORKS -> wifiNetworksBackupRepository.exportWifiNetworks(
                    outputDir = outputDir,
                    shouldStop = shouldStop
                ).let { exported ->
                    pathsToBackup.add(exported.outputDir.absolutePath)
                    if (exported.skippedCount > 0) {
                        warnings.add(
                            context.resources.getQuantityString(
                                R.plurals.backup_warning_wifi_networks_skipped,
                                exported.skippedCount,
                                exported.skippedCount
                            )
                        )
                    }
                    current.copy(
                        wifiNetworks = WifiNetworksBackupMetadata(
                            count = exported.networkCount,
                            size = exported.totalSizeBytes,
                            path = exported.outputDir.absolutePath,
                            skippedCount = exported.skippedCount
                        )
                    )
                }
                DeviceDataType.WALLPAPER -> wallpaperBackupRepository.exportWallpaper(
                    outputDir = outputDir,
                    shouldStop = shouldStop
                ).let { exported ->
                    pathsToBackup.add(exported.outputDir.absolutePath)
                    current.copy(
                        wallpaper = WallpaperBackupMetadata(
                            hasHome = exported.hasHome,
                            hasLock = exported.hasLock,
                            lockSharesHome = exported.lockSharesHome,
                            size = exported.totalSizeBytes,
                            path = exported.outputDir.absolutePath
                        )
                    )
                }
            }
        }
        val metadata = RestoidMetadata(
            apps = appMetadataMap,
            customDirectories = customDirectoryMetadataMap,
            deviceData = deviceDataMetadata,
            restoidVersion = BuildConfig.VERSION_NAME
        )
        // Place scoped custom-folder patterns (and their overlapping-path negations) before
        // default app excludes and explicit path exclusions so app/custom-dir excludes still win.
        return Triple(pathsToBackup, scopedCustomPatterns + excludePatterns, metadata)
    }

    private fun preflightChecks(
        request: BackupWorkRequest,
        selectedApps: List<AppInfo>,
        resolvedExcludedCustomDirectories: List<String>,
        notInstalledWarning: String?
    ): OperationProgress? {
        if (selectedApps.isEmpty() && request.customDirectories.isEmpty() && !request.deviceData.anyEnabled() && !request.softkeystoreIdentity) {
            return OperationProgress(
                isFinished = true,
                // Say why nothing was left when every selected app is not installed.
                error = listOfNotNull(context.getString(R.string.error_no_items_selected), notInstalledWarning).joinToString("\n"),
                finalSummary = listOfNotNull(context.getString(R.string.summary_no_items_selected), notInstalledWarning).joinToString("\n")
            )
        }

        val deviceData = request.deviceData
        val deviceDataError = when {
            deviceData.contacts && !deviceData.selectAllContactAccounts && deviceData.selectedContactAccountKeys.isEmpty() ->
                R.string.error_contacts_none_selected to R.string.summary_contacts_none_selected
            deviceData.calendar && !deviceData.selectAllCalendars && deviceData.selectedCalendarKeys.isEmpty() ->
                R.string.error_calendar_none_selected to R.string.summary_calendar_none_selected
            else -> null
        }
        deviceDataError?.let { (errorRes, summaryRes) ->
            return OperationProgress(
                isFinished = true,
                error = context.getString(errorRes),
                finalSummary = context.getString(summaryRes)
            )
        }

        val hasAnyBackupType = selectedApps.any { app ->
            request.effectiveBackupTypesFor(app).anyEnabled()
        } || request.customDirectories.isNotEmpty() || request.deviceData.anyEnabled() || request.softkeystoreIdentity
        if (!hasAnyBackupType) {
            return OperationProgress(
                isFinished = true,
                error = context.getString(R.string.error_no_backup_types_selected),
                finalSummary = context.getString(R.string.summary_no_backup_types_selected)
            )
        }

        val resolvedExclusionsForConflictCheck = resolvedExcludedCustomDirectories
            .map { it.trimEnd('/') }
            .filter { it.isNotEmpty() }
        val conflicts = findConflictingExclusions(
            selectedApps = selectedApps,
            request = request,
            currentUserId = DeviceUtils.currentUserId(),
            resolvedExclusions = resolvedExclusionsForConflictCheck
        )
        if (conflicts.isNotEmpty()) {
            conflicts.forEach { conflict ->
                Log.w(
                    "BackupOperationRunner",
                    "Custom exclusion '${conflict.conflictingPath}' overlaps with backup path '${conflict.appPath}' for app ${conflict.app.packageName}"
                )
            }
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

        repositoriesRepository.missingCredential(request.repositoryKey, repository)?.let { missing ->
            return OperationProgress(
                isFinished = true,
                error = context.getString(missing.errorRes),
                finalSummary = context.getString(missing.summaryRes)
            )
        }

        return null
    }

    private fun createReadableStagingParents(stagingRoot: File, dir: File?) {
        if (dir == null) return
        dir.mkdirs()
        val rootPrefix = "${stagingRoot.absolutePath.trimEnd('/')}/"
        var current: File? = dir
        while (current != null && current.absolutePath.startsWith(rootPrefix)) {
            try {
                android.system.Os.chmod(current.absolutePath, 0x1ed) // 0755
            } catch (_: Exception) {
            }
            current = current.parentFile
        }
    }

    private fun generateFilePathsForApp(app: AppInfo, backupTypes: BackupTypeSelection): List<String> {
        return io.github.hddq.restoid.work.generateFilePathsForApp(app, backupTypes, DeviceUtils.currentUserId())
    }
}

data class ExclusionConflict(
    val app: AppInfo,
    val conflictingPath: String,
    val appPath: String
)

/**
 * restic's default parent needs a snapshot containing every current target, so adding a single
 * target forces a full re-read. Pick the backup snapshot sharing the most targets instead (newest on
 * ties), which equals restic's choice whenever restic would find one.
 */
internal fun selectParentSnapshot(
    snapshots: List<SnapshotInfo>,
    hostname: String,
    targets: List<String>
): String? {
    val targetSet = targets.toSet()
    return snapshots
        .filter { it.hostname == hostname && "restoid" in it.tags && "backup" in it.tags }
        .map { it to it.paths.count(targetSet::contains) }
        .filter { (_, overlap) -> overlap > 0 }
        .maxWithOrNull(
            compareBy<Pair<SnapshotInfo, Int>> { it.second }
                .thenBy { runCatching { java.time.OffsetDateTime.parse(it.first.time).toInstant() }.getOrNull() }
        )
        ?.first?.id
}

internal fun filterActiveAppExclusions(
    excludedPaths: List<String>,
    enabledAppPaths: List<String>
): List<String> {
    if (excludedPaths.isEmpty() || enabledAppPaths.isEmpty()) return emptyList()
    val normalizedRoots = enabledAppPaths
        .map { (io.github.hddq.restoid.util.StorageUtils.resolveCustomDirectoryPath(it) ?: it).trimEnd('/') }
        .filter { it.isNotEmpty() }
    return excludedPaths.mapNotNull { candidate ->
        val normalized = (io.github.hddq.restoid.util.StorageUtils.resolveCustomDirectoryPath(candidate) ?: candidate)
            .trimEnd('/')
        if (normalizedRoots.any { root -> normalized == root || normalized.startsWith("$root/") }) {
            normalized
        } else {
            null
        }
    }
}

internal fun buildDefaultAppExcludePatterns(
    packageName: String,
    backupTypes: BackupTypeSelection,
    currentUserId: Int,
    includeNoBackupData: Boolean = false
): List<String> = buildList {
    if (backupTypes.data) {
        add("/data/user/$currentUserId/$packageName/cache")
        add("/data/user/$currentUserId/$packageName/code_cache")
        add("/data/user/$currentUserId/$packageName/lib")
        add("/data/user/$currentUserId/$packageName/shared_prefs/com.google.android.gms.appid.xml")
        add("/data/user/$currentUserId/$packageName/shared_prefs/com.google.android.gms.appid.xml.bak")
        if (!includeNoBackupData) {
            add("/data/user/$currentUserId/$packageName/no_backup")
        }
    }
    if (backupTypes.deviceProtectedData) {
        add("/data/user_de/$currentUserId/$packageName/cache")
        add("/data/user_de/$currentUserId/$packageName/code_cache")
        add("/data/user_de/$currentUserId/$packageName/shared_prefs/com.google.android.gms.appid.xml")
        add("/data/user_de/$currentUserId/$packageName/shared_prefs/com.google.android.gms.appid.xml.bak")
        if (!includeNoBackupData) {
            add("/data/user_de/$currentUserId/$packageName/no_backup")
        }
    }
    if (backupTypes.externalData) {
        add("/storage/emulated/$currentUserId/Android/data/$packageName/cache")
    }
}

fun generateFilePathsForApp(app: AppInfo, backupTypes: BackupTypeSelection, currentUserId: Int): List<String> {
    return mutableListOf<String>().apply {
        if (backupTypes.apk) {
            addAll(app.apkPaths.distinct())
        }
        if (backupTypes.data) add("/data/user/$currentUserId/${app.packageName}")
        if (backupTypes.deviceProtectedData) add("/data/user_de/$currentUserId/${app.packageName}")
        if (backupTypes.externalData) add("/storage/emulated/$currentUserId/Android/data/${app.packageName}")
        if (backupTypes.obb) add("/storage/emulated/$currentUserId/Android/obb/${app.packageName}")
        if (backupTypes.media) add("/storage/emulated/$currentUserId/Android/media/${app.packageName}")
    }
}

suspend fun resolveExclusionPaths(excludedUris: List<String>): List<String> = withContext(Dispatchers.IO) {
    excludedUris.mapNotNull { excludedUri ->
        val realPath = io.github.hddq.restoid.util.StorageUtils.resolveCustomDirectoryPath(excludedUri) ?: excludedUri
        val shellPath = io.github.hddq.restoid.util.StorageUtils.resolvePathForShell(realPath).trimEnd('/')
        if (shellPath.isNotEmpty()) shellPath else null
    }
}

fun findConflictingExclusions(
    selectedApps: List<AppInfo>,
    request: BackupWorkRequest,
    currentUserId: Int,
    resolvedExclusions: List<String>? = null
): List<ExclusionConflict> {
    if (selectedApps.isEmpty() || request.excludedCustomDirectories.isEmpty()) return emptyList()

    val exclusions = resolvedExclusions ?: request.excludedCustomDirectories.mapNotNull { excludedUri ->
        val realPath = io.github.hddq.restoid.util.StorageUtils.resolveCustomDirectoryPath(excludedUri) ?: excludedUri
        val shellPath = io.github.hddq.restoid.util.StorageUtils.resolvePathForShell(realPath).trimEnd('/')
        if (shellPath.isNotEmpty()) shellPath else null
    }

    if (exclusions.isEmpty()) return emptyList()

    val conflicts = mutableListOf<ExclusionConflict>()
    for (app in selectedApps) {
        val effectiveTypes = request.effectiveBackupTypesFor(app)
        val appPaths = generateFilePathsForApp(app, effectiveTypes, currentUserId)

        for (appPath in appPaths) {
            val normalizedAppPath = appPath.trimEnd('/')
            for (exclusionPath in exclusions) {
                if (normalizedAppPath == exclusionPath ||
                    normalizedAppPath.startsWith("$exclusionPath/") ||
                    exclusionPath.startsWith("$normalizedAppPath/")
                ) {
                    conflicts.add(
                        ExclusionConflict(
                            app = app,
                            conflictingPath = exclusionPath,
                            appPath = normalizedAppPath
                        )
                    )
                }
            }
        }
    }
    return conflicts.distinctBy { it.conflictingPath to it.app.packageName }
}

fun findConflictingExclusion(
    selectedApps: List<AppInfo>,
    request: BackupWorkRequest,
    currentUserId: Int
): ExclusionConflict? = findConflictingExclusions(selectedApps, request, currentUserId).firstOrNull()

internal fun BackupWorkRequest.effectiveBackupTypesFor(app: AppInfo): BackupTypeSelection =
    if (app.isSystemApp || app.packageName in selectedSystemPackageNames) {
        (systemAppBackupTypes[app.packageName] ?: systemAppsBackupTypes).forSystemApp()
    } else {
        appBackupTypes[app.packageName] ?: backupTypes
    }

internal enum class ProbedPathState {
    MISSING,
    EXISTS,
    DIRECTORY
}

private const val BATCH_PATH_PROBE_PREFIX = "i=0; for p in "
private const val BATCH_PATH_PROBE_SUFFIX =
    "; do if [ -d \"\$p\" ]; then echo \"\$i d\"; elif [ -e \"\$p\" ]; then echo \"\$i e\"; fi; i=\$((i + 1)); done"
private const val DEFAULT_MAX_PROBE_PATHS_PER_CHUNK = 200
private const val DEFAULT_MAX_PROBE_COMMAND_CHARS = 32_768

internal fun chunkPathsForShellProbe(
    paths: List<String>,
    maxPathsPerChunk: Int = DEFAULT_MAX_PROBE_PATHS_PER_CHUNK,
    maxCommandChars: Int = DEFAULT_MAX_PROBE_COMMAND_CHARS
): List<List<String>> {
    if (paths.isEmpty()) return emptyList()
    val fixedOverhead = BATCH_PATH_PROBE_PREFIX.length + BATCH_PATH_PROBE_SUFFIX.length
    val chunks = mutableListOf<List<String>>()
    var current = mutableListOf<String>()
    var currentChars = fixedOverhead
    for (path in paths) {
        val quotedLen = shellQuote(path).length
        val separatorLen = if (current.isEmpty()) 0 else 1
        val nextChars = currentChars + separatorLen + quotedLen
        if (current.isNotEmpty() && (current.size >= maxPathsPerChunk || nextChars > maxCommandChars)) {
            chunks.add(current)
            current = mutableListOf()
            currentChars = fixedOverhead
        }
        val addedSeparator = if (current.isEmpty()) 0 else 1
        current.add(path)
        currentChars += addedSeparator + quotedLen
        // Isolate an individually oversized path in its own single-item chunk so callers can fall back cleanly.
        if (current.size == 1 && currentChars > maxCommandChars) {
            chunks.add(current)
            current = mutableListOf()
            currentChars = fixedOverhead
        }
    }
    if (current.isNotEmpty()) {
        chunks.add(current)
    }
    return chunks
}

internal fun buildBatchPathProbeCommand(paths: List<String>): String {
    if (paths.isEmpty()) return ""
    val quotedArgs = paths.joinToString(" ") { shellQuote(it) }
    // Use `echo` (shell builtin in Android mksh) rather than `printf` (external /system/bin/printf fork).
    return "$BATCH_PATH_PROBE_PREFIX$quotedArgs$BATCH_PATH_PROBE_SUFFIX"
}

internal fun parseBatchPathProbeOutput(
    paths: List<String>,
    lines: List<String>
): Map<String, ProbedPathState> {
    val states = LinkedHashMap<String, ProbedPathState>(paths.size)
    for (path in paths) {
        states[path] = ProbedPathState.MISSING
    }
    for (rawLine in lines) {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) continue
        val sep = trimmed.indexOf(' ')
        if (sep <= 0 || sep == trimmed.lastIndex) continue
        val index = trimmed.substring(0, sep).toIntOrNull() ?: continue
        if (index !in paths.indices) continue
        val kind = trimmed.substring(sep + 1).trim()
        states[paths[index]] = when (kind) {
            "d" -> ProbedPathState.DIRECTORY
            "e" -> ProbedPathState.EXISTS
            else -> continue
        }
    }
    return states
}

internal fun probePathsBatch(
    paths: List<String>,
    throwIfCancelled: () -> Unit = {},
    maxPathsPerChunk: Int = DEFAULT_MAX_PROBE_PATHS_PER_CHUNK,
    maxCommandChars: Int = DEFAULT_MAX_PROBE_COMMAND_CHARS,
    runShell: (String) -> CommandResult = rootCommandRunner::run
): Map<String, ProbedPathState> {
    val distinctPaths = paths.distinct()
    if (distinctPaths.isEmpty()) return emptyMap()
    val results = LinkedHashMap<String, ProbedPathState>(distinctPaths.size)
    for (chunk in chunkPathsForShellProbe(distinctPaths, maxPathsPerChunk, maxCommandChars)) {
        throwIfCancelled()
        val cmd = buildBatchPathProbeCommand(chunk)
        val result = if (cmd.length <= maxCommandChars) runShell(cmd) else null
        if (result != null && result.isSuccess) {
            results.putAll(parseBatchPathProbeOutput(chunk, result.out))
        } else {
            // Fall back to per-path checks if the batch command exceeds the limit or failed.
            for (path in chunk) {
                throwIfCancelled()
                val quoted = shellQuote(path)
                val state = when {
                    runShell("[ -d $quoted ]").isSuccess -> ProbedPathState.DIRECTORY
                    runShell("[ -e $quoted ]").isSuccess -> ProbedPathState.EXISTS
                    else -> ProbedPathState.MISSING
                }
                results[path] = state
            }
        }
    }
    return results
}

internal suspend fun resolveBackupTargetApps(
    request: BackupWorkRequest,
    getInstalledUserApps: suspend () -> List<AppInfo>,
    getAppInfoForPackages: suspend (List<String>) -> List<AppInfo>,
    installedUserPackageNames: List<String>? = null
): List<AppInfo> {
    val userApps = if (request.selectAllApps) {
        val excluded = request.excludedPackageNames.toSet()
        if (installedUserPackageNames != null) {
            val targetPackages = installedUserPackageNames.filterNot { it in excluded }
            if (targetPackages.isEmpty()) {
                emptyList()
            } else {
                getAppInfoForPackages(targetPackages).sortedBy { it.name.lowercase() }
            }
        } else {
            getInstalledUserApps().filterNot { it.packageName in excluded }
        }
    } else if (request.selectedPackageNames.isNotEmpty()) {
        getAppInfoForPackages(request.selectedPackageNames)
    } else {
        emptyList()
    }
    val systemApps = if (request.selectedSystemPackageNames.isNotEmpty()) {
        getAppInfoForPackages(request.selectedSystemPackageNames).map { it.copy(isSystemApp = true) }
    } else {
        emptyList()
    }
    return (userApps + systemApps).distinctBy { it.packageName }
}

/** Explicitly selected packages that [resolveBackupTargetApps] could not find because they are not installed. */
internal fun notInstalledTargetPackages(request: BackupWorkRequest, resolvedApps: List<AppInfo>): List<String> {
    val resolvedPackages = resolvedApps.mapTo(mutableSetOf()) { it.packageName }
    val explicitPackages = if (request.selectAllApps) emptyList() else request.selectedPackageNames
    return (explicitPackages + request.selectedSystemPackageNames).distinct().filterNot { it in resolvedPackages }
}

internal fun removeStagingDir(dir: File): Boolean {
    val path = shellQuote(dir.absolutePath)
    val result = Shell.cmd(
        "if [ -d $path ] && [ ! -L $path ]; then find $path -type d -exec chmod u+rwx '{}' ';' 2>/dev/null; fi; " +
            "if [ -e $path ] || [ -L $path ]; then rm -rf $path; fi"
    ).exec()
    val removed = result.isSuccess && !dir.exists()
    if (!removed) {
        Log.w("StagingCleanup", "Failed to remove staging directory: ${dir.absolutePath}")
    }
    return removed
}

internal fun prepareCleanStagingBaseDir(context: Context): File {
    val stagingBaseDir = File(context.noBackupFilesDir, "staging")
    removeStagingDir(stagingBaseDir)
    stagingBaseDir.mkdirs()
    return stagingBaseDir
}

/** Snapshot layout: where the softkeystore identity (base64) is staged. */
internal const val SOFTKEYSTORE_IDENTITY_STAGING_PATH = "softkeystore/identity"

internal const val LOW_STORAGE_HINT_THRESHOLD_BYTES = 100L * 1024L * 1024L // 100 MiB

internal fun shouldShowLowStorageHint(errorMessage: String?, availableBytes: Long?): Boolean {
    val msg = errorMessage.orEmpty()
    val hasNoSpaceError = msg.contains("no space left on device", ignoreCase = true) ||
        msg.contains("ENOSPC", ignoreCase = true)
    return hasNoSpaceError || (availableBytes != null && availableBytes < LOW_STORAGE_HINT_THRESHOLD_BYTES)
}

internal fun appendLowStorageHintIfNeeded(context: Context, errorMessage: String): String {
    val availableBytes = runCatching {
        android.os.StatFs(context.noBackupFilesDir.absolutePath).availableBytes
    }.getOrNull()
    if (!shouldShowLowStorageHint(errorMessage, availableBytes)) return errorMessage
    val hint = if (availableBytes != null && availableBytes < LOW_STORAGE_HINT_THRESHOLD_BYTES) {
        context.getString(R.string.error_low_storage_hint_with_space, availableBytes / (1024L * 1024L))
    } else {
        context.getString(R.string.error_low_storage_hint)
    }
    return "$errorMessage\n$hint"
}

private val RESTIC_RETRY_DIAGNOSTIC = Regex(
    "^[A-Za-z]+\\([^)]*\\) (returned error, retrying after \\S+: |operation successful after \\d+ retries$)"
)

internal fun isRecoveredResticRetryDiagnostic(line: String): Boolean =
    RESTIC_RETRY_DIAGNOSTIC.containsMatchIn(line)

/**
 * Collects error lines from `restic backup --json` output. Exit 3 (some files unreadable) still counts as
 * success when every reported error is the harmless `user.serial` xattr read on `/data/user/0`.
 */
internal class BackupOutcomeClassifier {
    val errorMessages = mutableListOf<String>()
    private var sawSafeError = false
    private var sawUnsafeError = false

    fun onLine(line: String, isStderr: Boolean) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return
        if (trimmed.startsWith("{")) {
            try {
                val json = org.json.JSONObject(trimmed)
                if (json.optString("message_type") == "error") {
                    val item = json.optString("item")
                    val message = json.optJSONObject("error")?.optString("message") ?: ""
                    val isSafe = item == "/data/user/0" && message.contains("user.serial")
                    if (isSafe) {
                        sawSafeError = true
                    } else {
                        sawUnsafeError = true
                        errorMessages.add("Error in $item: $message")
                    }
                }
                return
            } catch (_: Exception) {
                // Fall through to treat malformed stderr line as unsafe error.
            }
        }
        if (isStderr && !isRecoveredResticRetryDiagnostic(trimmed)) {
            sawUnsafeError = true
            errorMessages.add(trimmed)
        }
    }

    fun isSuccess(exitCode: Int): Boolean =
        exitCode == 0 || (exitCode == 3 && sawSafeError && !sawUnsafeError)
}

internal enum class IncompleteSnapshotCleanupOutcome {
    NOT_NEEDED,
    DISCARDED,
    FAILED
}

internal data class IncompleteSnapshotCleanupResult(
    val outcome: IncompleteSnapshotCleanupOutcome,
    val snapshotShortId: String? = null,
    val errorMessage: String? = null
)

internal suspend fun cleanupIncompleteSnapshotIfNeeded(
    snapshotId: String?,
    forgetSnapshot: suspend (String) -> Result<Unit>
): IncompleteSnapshotCleanupResult {
    val failedSnapshotId = snapshotId?.trim()?.takeIf { it.isNotEmpty() }
        ?: return IncompleteSnapshotCleanupResult(IncompleteSnapshotCleanupOutcome.NOT_NEEDED)
    val shortId = failedSnapshotId.take(8)
    val forgetResult = runCatching { forgetSnapshot(failedSnapshotId) }
        .getOrElse { Result.failure(it) }
    return if (forgetResult.isSuccess) {
        IncompleteSnapshotCleanupResult(
            outcome = IncompleteSnapshotCleanupOutcome.DISCARDED,
            snapshotShortId = shortId
        )
    } else {
        IncompleteSnapshotCleanupResult(
            outcome = IncompleteSnapshotCleanupOutcome.FAILED,
            snapshotShortId = shortId,
            errorMessage = forgetResult.exceptionOrNull()?.message.orEmpty()
        )
    }
}
