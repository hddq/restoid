package io.github.hddq.restoid.work

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AndroidSettingsBackupRepository
import io.github.hddq.restoid.data.BatchedRestoreCommand
import io.github.hddq.restoid.data.CalendarBackupRepository
import io.github.hddq.restoid.data.CallLogsBackupRepository
import io.github.hddq.restoid.data.CommandRunner
import io.github.hddq.restoid.data.ContactsBackupRepository
import io.github.hddq.restoid.data.DefaultPrivilegedBridgeClient
import io.github.hddq.restoid.data.HealthConnectBackupRepository
import io.github.hddq.restoid.data.MessagesBackupRepository
import io.github.hddq.restoid.data.MetadataRepository
import io.github.hddq.restoid.data.NetworkPolicyManagerHelper
import io.github.hddq.restoid.data.OperationLockManager
import io.github.hddq.restoid.data.PrivilegedBridgeClient
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.ResticBinaryManager
import io.github.hddq.restoid.data.ResticRepository
import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.data.SpecialPermissionsManager
import io.github.hddq.restoid.data.Softkeystore
import io.github.hddq.restoid.data.SsaidManager
import io.github.hddq.restoid.data.WallpaperBackupRepository
import io.github.hddq.restoid.data.WifiNetworksBackupRepository
import io.github.hddq.restoid.data.executeBatchedRestoreCommands
import io.github.hddq.restoid.data.runPrivilegedBridgeCallWithCancellation
import io.github.hddq.restoid.data.bridgeCommandRunner
import io.github.hddq.restoid.data.rootCommandRunner
import io.github.hddq.restoid.model.AppMetadata
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import io.github.hddq.restoid.ui.shared.OperationProgress
import io.github.hddq.restoid.util.ApkSnapshotPaths
import io.github.hddq.restoid.util.DeviceUtils
import io.github.hddq.restoid.util.ResticOutputParser
import io.github.hddq.restoid.util.buildResticCommand
import io.github.hddq.restoid.util.escapeResticPattern
import io.github.hddq.restoid.util.isExternalStoragePath
import io.github.hddq.restoid.util.isValidPackageName
import io.github.hddq.restoid.util.isSelinuxXattrError
import io.github.hddq.restoid.util.chownRcloneConfigToApp
import io.github.hddq.restoid.util.chownResticCacheToApp
import io.github.hddq.restoid.util.resticCacheDir
import io.github.hddq.restoid.util.shellQuote
import java.io.File
import java.util.Locale

class RestoreOperationRunner(
    private val context: Context,
    private val repositoriesRepository: RepositoriesRepository,
    private val resticBinaryManager: ResticBinaryManager,
    private val resticRepository: ResticRepository,
    private val metadataRepository: MetadataRepository,
    private val operationLockManager: OperationLockManager,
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
        request: RestoreWorkRequest,
        onProgress: (OperationProgress) -> Unit,
        shouldStop: () -> Boolean = { false }
    ): OperationRunResult {
        val hasRoot = Shell.getShell().isRoot
        Softkeystore.refresh()
        val access = AccessSnapshot.current(context, root = hasRoot, shizuku = !hasRoot && privilegedBridgeClient.isAvailable())
        val missing = request.missingAccess(access)
        if (missing.isNotEmpty()) return missingAccessResult(context, missing)
        if (hasRoot) return runEffective(request, onProgress, shouldStop, bridge = null)
        val selectedTypes = request.selectedApps.map { request.appRestoreTypes[it.packageName] ?: request.restoreTypes }
        val needsShizuku = selectedTypes
            .any { it.apk || it.permissions || it.specialAccess || it.accessibility || it.networkPolicy }
        return if (needsShizuku) {
            withShizukuBridge(context, privilegedBridgeClient) { bridge -> runEffective(request, onProgress, shouldStop, bridge) }
        } else {
            runEffective(request, onProgress, shouldStop, bridge = null)
        }
    }

    private suspend fun runEffective(
        request: RestoreWorkRequest,
        onProgress: (OperationProgress) -> Unit,
        shouldStop: () -> Boolean,
        bridge: IPrivilegedBridge?
    ): OperationRunResult {
        val commandRunner = bridge?.let(::bridgeCommandRunner) ?: rootCommandRunner
        val shell = Shell.getShell()
        fun throwIfCancelled() {
            if (shouldStop()) {
                throw OperationCancelledException(context.getString(R.string.operation_interrupted))
            }
        }

        val startTime = SystemClock.elapsedRealtime()
        var progressState = OperationProgress(
            stageTitle = context.getString(R.string.progress_initializing),
            isStageIndeterminate = true
        )
        onProgress(progressState)
        throwIfCancelled()

        var operationLockAcquired = false
        var tempRestoreDir: File? = null
        var successes = 0
        var failures = 0
        var ssaidRestoredCount = 0
        val failureDetails = mutableListOf<String>()

        val selectedAppPackages = request.selectedApps.map { it.packageName }
        val selectedAppNames = request.selectedApps.associate { it.packageName to it.appName }
        val effectiveRestoreTypes = selectedAppPackages.associateWith { packageName ->
            request.appRestoreTypes[packageName] ?: request.restoreTypes
        }

        val apkRestoreSelected = effectiveRestoreTypes.values.any { it.apk }
        val archivedAppSelected = effectiveRestoreTypes.values.any { it.archivedApp }
        val anyDataRestoreSelected = effectiveRestoreTypes.values.any { it.data || it.deviceProtectedData || it.externalData || it.obb || it.media }
        val metadataRestoreSelected = effectiveRestoreTypes.values.any {
            it.permissions || it.specialAccess || it.accessibility || it.networkPolicy || it.ssaid || it.softwareKeys
        }
        val deviceDataTypes = request.deviceData.enabledTypes()
        val deviceDataItemCount = deviceDataTypes.size
        val totalRestoreItems = selectedAppPackages.size + request.selectedCustomDirectories.size + deviceDataItemCount +
            (if (request.softkeystoreIdentity) 1 else 0)

        val hasStagedAppWork = apkRestoreSelected || anyDataRestoreSelected
        val hasStagedWork = hasStagedAppWork || request.deviceData.anyEnabled()

        val stageList = mutableListOf<String>()
        if (hasStagedWork) stageList.add(context.getString(R.string.restore_stage_restore_files))
        if (apkRestoreSelected || archivedAppSelected || anyDataRestoreSelected || metadataRestoreSelected) stageList.add(context.getString(R.string.restore_stage_processing_apps))
        if (request.selectedCustomDirectories.isNotEmpty()) stageList.add(context.getString(R.string.restore_stage_processing_custom_directories))
        if (request.deviceData.anyEnabled()) stageList.add(context.getString(R.string.restore_stage_processing_device_data))
        if (hasStagedWork) stageList.add(context.getString(R.string.restore_stage_cleanup))
        if (stageList.isEmpty()) stageList.add(context.getString(R.string.restore_stage_restore_files))
        val totalStages = stageList.size
        var currentStageNum = 1

        val finalResult = try {
            throwIfCancelled()
            val resticPath = resticBinaryManager.getBinaryPath()
            val selectedRepository = repositoriesRepository.getRepositoryByKey(request.repositoryKey)
            val selectedRepoPath = selectedRepository?.path

            if (resticPath == null || selectedRepoPath == null) {
                throw IllegalStateException(context.getString(R.string.restore_error_preflight_failed))
            }

            if (selectedAppPackages.isEmpty() && request.selectedCustomDirectories.isEmpty() && !request.deviceData.anyEnabled() && !request.softkeystoreIdentity) {
                throw IllegalStateException(context.getString(R.string.restore_error_no_items_selected))
            }

            if (selectedAppPackages.isNotEmpty() && !Shell.getShell().isRoot &&
                effectiveRestoreTypes.values.none { it.anyEnabled() }
            ) {
                throw IllegalStateException(context.getString(R.string.root_access_denied))
            }

            findConflictingCustomDirectoryRestoreTarget(
                selectedPaths = request.selectedCustomDirectories,
                destinations = request.customDirectoryDestinations,
                preserveFullPath = request.preserveCustomDirectoryPaths
            )?.let { conflictingTarget ->
                throw IllegalStateException(
                    context.getString(R.string.restore_error_conflicting_destination, conflictingTarget)
                )
            }

            val deviceData = request.deviceData
            val deviceDataError = when {
                deviceData.contacts && !deviceData.selectAllContactAccounts && deviceData.selectedContactAccountKeys.isEmpty() ->
                    R.string.restore_error_contacts_none_selected
                deviceData.calendar && !deviceData.selectAllCalendars && deviceData.selectedCalendarKeys.isEmpty() ->
                    R.string.restore_error_calendar_none_selected
                else -> null
            }
            deviceDataError?.let { throw IllegalStateException(context.getString(it)) }

            val currentSnapshot = findSnapshot(request)
                ?: throw IllegalStateException(context.getString(R.string.error_snapshot_not_found))

            operationLockManager.acquire(selectedRepository.backendType)
            operationLockAcquired = true

            repositoriesRepository.missingCredential(request.repositoryKey, selectedRepository, includePassword = false)?.let {
                throw IllegalStateException(context.getString(it.errorRes))
            }

            val password = repositoriesRepository.getRepositoryPassword(request.repositoryKey)
                ?: throw IllegalStateException(context.getString(R.string.restore_error_password_not_found))

            val isRoot = Shell.getShell().isRoot
            val customTargetPaths = request.selectedCustomDirectories.associateWith { path ->
                val resolvedTarget = resolveCustomDirectoryRestoreTarget(
                    sourcePath = path,
                    destinationParent = request.customDirectoryDestinations[path],
                    preserveFullPath = request.preserveCustomDirectoryPaths
                )
                io.github.hddq.restoid.util.StorageUtils.resolvePathForShell(resolvedTarget)
            }
            val customRestoreGroups = planDirectCustomRestores(
                selectedPaths = request.selectedCustomDirectories,
                targetPaths = customTargetPaths,
                isRoot = isRoot
            )

            val stagedPathsToRestore = generatePathsToRestore(selectedAppPackages, currentSnapshot, request.restoreTypes, request.appRestoreTypes).toMutableList()
            val metadata = selectedRepository.id?.let { repoId ->
                metadataRepository.getMetadataForSnapshot(repoId, currentSnapshot.id)
            }
            var cachedSnapshotPaths: List<String>? = null
            suspend fun getSnapshotPaths(): List<String>? {
                if (cachedSnapshotPaths == null) {
                    cachedSnapshotPaths = resticRepository.ls(
                        repoPath = selectedRepoPath,
                        password = password,
                        snapshotId = currentSnapshot.id,
                        environmentVariables = repositoriesRepository.getExecutionEnvironmentVariables(request.repositoryKey),
                        resticOptions = repositoriesRepository.getExecutionResticOptions(request.repositoryKey),
                        noLock = true
                    ).getOrNull()
                }
                return cachedSnapshotPaths
            }
            val deviceDataBackupPaths = deviceDataTypes.associateWith { type ->
                metadata?.deviceData?.pathFor(type)
                    ?: resolveDeviceDataPathFromSnapshot(
                        snapshotPaths = currentSnapshot.paths,
                        relativeStagingPath = type.relativeStagingPath,
                        fileName = type.fileName
                    )
                    ?: resolveDeviceDataPathFromSnapshot(
                        snapshotPaths = getSnapshotPaths(),
                        relativeStagingPath = type.relativeStagingPath,
                        fileName = type.fileName
                    )
            }
            deviceDataBackupPaths.forEach { (type, path) ->
                if (path != null) {
                    if (type == DeviceDataType.MESSAGES && !request.deviceData.includeMms) {
                        stagedPathsToRestore.add("${path.trimEnd('/')}/${MessagesBackupRepository.MESSAGES_FILE_NAME}")
                    } else {
                        stagedPathsToRestore.add(path)
                    }
                }
            }

            // The identity goes first: the software keys of the apps below only open with it. Nothing has
            // been restored yet, so if it fails the whole restore stops here instead of restoring apps
            // whose keys could never open.
            if (request.softkeystoreIdentity) {
                throwIfCancelled()
                val identityPath = metadata?.softkeystoreIdentity?.path
                    ?: getSnapshotPaths()?.firstOrNull { it.endsWith("/$SOFTKEYSTORE_IDENTITY_STAGING_PATH") }
                    ?: throw IllegalStateException(context.getString(R.string.restore_failure_softkeystore_identity_missing))
                try {
                    val identity = resticRepository.dump(
                        repoPath = selectedRepoPath,
                        password = password,
                        snapshotId = currentSnapshot.id,
                        filePath = identityPath,
                        environmentVariables = repositoriesRepository.getExecutionEnvironmentVariables(request.repositoryKey),
                        resticOptions = repositoriesRepository.getExecutionResticOptions(request.repositoryKey),
                        noLock = true
                    ).getOrThrow()
                    Softkeystore.importIdentity(context, identity.trim())
                } catch (e: Softkeystore.IdentityConflictException) {
                    val holders = runCatching { Softkeystore.keyCounts(DeviceUtils.currentUserId()) }.getOrDefault(emptyMap())
                        .filterValues { it.software > 0 }.keys
                        .map { pkg ->
                            runCatching {
                                context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
                            }.getOrDefault(pkg)
                        }
                        .sorted()
                    throw IllegalStateException(
                        if (holders.isEmpty()) {
                            context.getString(R.string.restore_failure_softkeystore_identity_conflict)
                        } else {
                            context.getString(R.string.restore_failure_softkeystore_identity_conflict_apps, holders.joinToString(", "))
                        }
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: OperationCancelledException) {
                    throw e
                } catch (e: Exception) {
                    throw IllegalStateException(context.getString(R.string.restore_failure_softkeystore_identity, e.message.orEmpty()))
                }
                successes++
            }

            if (stagedPathsToRestore.isEmpty() && customRestoreGroups.isEmpty() && !metadataRestoreSelected && !archivedAppSelected && !request.softkeystoreIdentity) {
                throw IllegalStateException(context.getString(R.string.restore_error_no_files_found))
            }

            val stagingBaseDir = if (stagedPathsToRestore.isNotEmpty()) {
                prepareCleanStagingBaseDir(context).also { base ->
                    tempRestoreDir = File(base, "restic-restore-${System.currentTimeMillis()}").also { it.mkdirs() }
                }
            } else {
                null
            }

            val commandEnvironment = linkedMapOf(
                "HOME" to context.filesDir.absolutePath,
                "TMPDIR" to (stagingBaseDir?.absolutePath ?: context.cacheDir.absolutePath)
            ).apply {
                putAll(repositoriesRepository.getExecutionEnvironmentVariables(request.repositoryKey))
            }
            val resticOptions = repositoriesRepository.getExecutionResticOptions(request.repositoryKey)

            fun runResticRestore(
                snapshotTarget: String,
                targetDir: String,
                includePatterns: List<String>,
                excludeSelinuxXattr: Boolean,
                stageIndex: Int,
                stageTitle: String,
                passIndex: Int,
                passCount: Int,
                currentFileLabel: String = ""
            ): ResticRestoreExecutionResult {
                val includes = includePatterns.joinToString(" ") { "--include ${shellQuote(it)}" }
                val xattrFlag = if (excludeSelinuxXattr) " --exclude-xattr 'security.selinux'" else ""
                val includeClause = if (includes.isNotEmpty()) " $includes" else ""
                val command = buildResticCommand(
                    resticPath = resticPath,
                    repoPath = selectedRepoPath,
                    password = password,
                    cacheDir = resticCacheDir(context.cacheDir),
                    subcommand = "restore --target ${shellQuote(targetDir)}" +
                        "$xattrFlag$includeClause --json -- ${shellQuote(snapshotTarget)}",
                    environmentVariables = commandEnvironment,
                    resticOptions = resticOptions
                )

                val stdoutErrorLines = mutableListOf<String>()
                var summaryTotalFiles = 0L
                var summaryFilesRestored = 0L
                var summaryFilesSkipped = 0L

                val stdoutCallback = object : CallbackList<String>(Runnable::run) {
                    override fun onAddElement(line: String) {
                        try {
                            val json = org.json.JSONObject(line)
                            when (json.optString("message_type")) {
                                "error", "exit_error" -> stdoutErrorLines.add(line)
                                "summary" -> {
                                    summaryTotalFiles = json.optLong("total_files", 0L)
                                    summaryFilesRestored = json.optLong("files_restored", 0L)
                                    summaryFilesSkipped = json.optLong("files_skipped", 0L)
                                }
                            }
                        } catch (_: Exception) {
                        }
                        ResticOutputParser.parse(line, context, isRestore = true)?.let { progressUpdate ->
                            val elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                            val rawStagePct = if (progressUpdate.isFinished) 1f else progressUpdate.stagePercentage
                            val scaledStagePct = (passIndex + rawStagePct) / passCount.coerceAtLeast(1).toFloat()
                            val overallPct = (stageIndex + scaledStagePct) / totalStages.toFloat()
                            val newProgress = if (progressUpdate.isFinished) {
                                progressState.copy(
                                    isFinished = false,
                                    stageTitle = stageTitle,
                                    stagePercentage = scaledStagePct,
                                    overallPercentage = overallPct,
                                    isStageIndeterminate = false,
                                    isOverallIndeterminate = false,
                                    currentFile = currentFileLabel.ifEmpty { progressState.currentFile },
                                    elapsedTime = elapsedTime,
                                    finalSummary = ""
                                )
                            } else {
                                progressUpdate.copy(
                                    stageTitle = stageTitle,
                                    stagePercentage = scaledStagePct,
                                    overallPercentage = overallPct,
                                    currentFile = currentFileLabel.ifEmpty { progressUpdate.currentFile },
                                    elapsedTime = elapsedTime,
                                    isFinished = false
                                )
                            }
                            progressState = newProgress
                            onProgress(newProgress)
                        }
                    }
                }
                val stderr = mutableListOf<String>()
                val restoreResult = Shell.cmd(command).to(stdoutCallback, stderr).exec()
                throwIfCancelled()
                val parsedErrors = parseResticRestoreErrors(stderr + stdoutErrorLines)
                return ResticRestoreExecutionResult(
                    isSuccess = restoreResult.isSuccess,
                    errors = parsedErrors,
                    totalFiles = summaryTotalFiles,
                    filesRestored = summaryFilesRestored,
                    filesSkipped = summaryFilesSkipped
                )
            }

            val restoreFilesStageIndex = stageList.indexOf(context.getString(R.string.restore_stage_restore_files))
            if (restoreFilesStageIndex != -1) {
                currentStageNum = restoreFilesStageIndex + 1
                val restoreStageTitle = "[${currentStageNum}/${totalStages}] ${stageList[restoreFilesStageIndex]}"
                val activeStagingDir = tempRestoreDir
                if (stagedPathsToRestore.isNotEmpty() && activeStagingDir != null) {
                    val result = runResticRestore(
                        snapshotTarget = currentSnapshot.id,
                        targetDir = activeStagingDir.absolutePath,
                        includePatterns = stagedPathsToRestore.map(::escapeResticPattern),
                        excludeSelinuxXattr = true,
                        stageIndex = restoreFilesStageIndex,
                        stageTitle = restoreStageTitle,
                        passIndex = 0,
                        passCount = 1
                    )
                    if (!result.isSuccess) {
                        val errorOutput = formatResticRestoreErrors(result.errors)
                        throw IllegalStateException(
                            errorOutput.ifEmpty { context.getString(R.string.restore_error_command_failed) }
                        )
                    }
                } else {
                    progressState = progressState.copy(
                        stageTitle = restoreStageTitle,
                        stagePercentage = 1f,
                        overallPercentage = currentStageNum.toFloat() / totalStages.toFloat(),
                        isStageIndeterminate = false,
                        isOverallIndeterminate = false,
                        elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000,
                        isFinished = false
                    )
                    onProgress(progressState)
                }
            }

            val pendingSsaidRestores = linkedMapOf<String, String>()
            val appSucceededBeforeSsaid = mutableSetOf<String>()

            val processingAppsStageIndex = stageList.indexOf(context.getString(R.string.restore_stage_processing_apps))
            if (processingAppsStageIndex != -1) {
                currentStageNum = processingAppsStageIndex + 1
                val processingStageTitle = context.getString(R.string.restore_stage_processing_template_apps, currentStageNum, totalStages)

                val installStateCache = HashMap<String, PackageInstallState>(selectedAppPackages.size)
                fun cachedInstallState(pkg: String): PackageInstallState =
                    installStateCache.getOrPut(pkg) { getPackageInstallState(pkg) }

                val stagedAppDirsIndex = tempRestoreDir
                    ?.takeIf { anyDataRestoreSelected }
                    ?.let { indexStagedAppDirs(it) }

                val anyNetworkPolicyToRestore = selectedAppPackages.any { pkg ->
                    (effectiveRestoreTypes[pkg] ?: request.restoreTypes).networkPolicy &&
                        metadata?.apps?.get(pkg)?.hasNetworkPolicyBackup() == true
                }
                val anyArchivedInstallNeeded = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
                    selectedAppPackages.any { pkg ->
                        val appMeta = metadata?.apps?.get(pkg)
                        if (appMeta?.isSystemApp == true) return@any false
                        val types = effectiveRestoreTypes[pkg] ?: request.restoreTypes
                        !types.apk && types.anyEnabled() && cachedInstallState(pkg) == PackageInstallState.NOT_INSTALLED
                    }

                suspend fun processSelectedApps(appBridge: IPrivilegedBridge?) {
                    val currentUserId = DeviceUtils.currentUserId()
                    val specialPermissionsManager = SpecialPermissionsManager(context, commandRunner)
                    var networkPolicyHelper: NetworkPolicyManagerHelper? = if (anyNetworkPolicyToRestore) {
                        NetworkPolicyManagerHelper(
                            context = context,
                            privilegedBridgeClient = privilegedBridgeClient,
                            existingBridge = appBridge?.takeIf { it.asBinder().isBinderAlive }
                        )
                    } else {
                        null
                    }
                    val pendingAccessibilityRestores = linkedMapOf<String, List<String>>()

                    for ((index, packageName) in selectedAppPackages.withIndex()) {
                    throwIfCancelled()
                    val appName = selectedAppNames[packageName] ?: packageName
                    // Snapshot-derived names build root paths below, so never let `..` or `-x` reach them.
                    if (!isValidPackageName(packageName)) {
                        failures++
                        failureDetails.add(context.getString(R.string.restore_failure_invalid_package_name, appName))
                        continue
                    }
                    var appProcessSuccess = true
                    val processProgress = (index + 1).toFloat() / selectedAppPackages.size.toFloat()

                    progressState = progressState.copy(
                        stageTitle = processingStageTitle,
                        stagePercentage = processProgress,
                        overallPercentage = (processingAppsStageIndex + processProgress) / totalStages.toFloat(),
                        isStageIndeterminate = false,
                        isOverallIndeterminate = false,
                        currentFile = appName,
                        filesProcessed = index + 1 + (if (request.softkeystoreIdentity) 1 else 0),
                        totalFiles = totalRestoreItems,
                        isFinished = false,
                        elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                    )
                    onProgress(progressState)

                    val rawAppRestoreTypes = effectiveRestoreTypes[packageName] ?: request.restoreTypes
                    val appMeta = metadata?.apps?.get(packageName)
                    val appRestoreTypes = if (appMeta?.isSystemApp == true) {
                        rawAppRestoreTypes.forSystemApp()
                    } else {
                        rawAppRestoreTypes
                    }

                    if (appRestoreTypes.apk) {
                        throwIfCancelled()
                        val originalApkPath = stagedPathsToRestore.find {
                            ApkSnapshotPaths.isApkSnapshotPath(it, packageName)
                        }
                        val restoredContentDir = originalApkPath?.let { path -> tempRestoreDir?.let { File(it, path.drop(1)) } }
                        val apkFiles = restoredContentDir?.let(::findRestoredApkFiles) ?: emptyList()

                        if (apkFiles.isNotEmpty()) {
                            val installCreateCommands = buildInstallCreateCommands(
                                targetUserId = currentUserId,
                                allowDowngrade = request.allowDowngrade,
                                restoreInstallSource = request.restoreInstallSource,
                                installerPackageName = appMeta?.installerPackageName,
                                packageSource = appMeta?.packageSource
                            )
                            if (bridge != null) {
                                installApksWithBridge(bridge, installCreateCommands, apkFiles.map { it.file }, shouldStop)?.let { error ->
                                    appProcessSuccess = false
                                    failureDetails.add(context.getString(R.string.restore_failure_install_commit, appName, error))
                                }
                            } else {
                                val sessionId = createInstallSession(
                                    commands = installCreateCommands,
                                    packageName = packageName
                                )

                                if (sessionId != null) {
                                    var allWritesSucceeded = true
                                    apkFiles.forEachIndexed { splitIndex, restoredApk ->
                                        val apkFile = restoredApk.file
                                        val writeCmd = "pm install-write -S ${restoredApk.sizeBytes} $sessionId ${shellQuote("${splitIndex}_${apkFile.name}")} ${shellQuote(apkFile.absolutePath)}"
                                        if (!Shell.cmd(writeCmd).exec().isSuccess) {
                                            allWritesSucceeded = false
                                            return@forEachIndexed
                                        }
                                    }

                                    if (allWritesSucceeded) {
                                        val commitResult = Shell.cmd("pm install-commit $sessionId").exec()
                                        if (!commitResult.isSuccess || !commitResult.out.any { it.contains("Success") }) {
                                            appProcessSuccess = false
                                            failureDetails.add(
                                                context.getString(
                                                    R.string.restore_failure_install_commit,
                                                    appName,
                                                    commitResult.err.joinToString(" ")
                                                )
                                            )
                                        }
                                    } else {
                                        appProcessSuccess = false
                                        failureDetails.add(context.getString(R.string.restore_failure_write_apk_splits, appName))
                                        Shell.cmd("pm install-abandon $sessionId").exec()
                                    }
                                } else {
                                    appProcessSuccess = false
                                    failureDetails.add(context.getString(R.string.restore_failure_create_install_session, appName))
                                }
                            }
                            installStateCache.remove(packageName)
                        } else {
                            appProcessSuccess = false
                            failureDetails.add(context.getString(R.string.restore_failure_no_apk_files, appName))
                        }
                    } else if (
                        appMeta?.isSystemApp != true &&
                        appRestoreTypes.archivedApp &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
                        cachedInstallState(packageName) == PackageInstallState.NOT_INSTALLED
                    ) {
                        throwIfCancelled()
                        val archivedInstallError = installArchivedApp(
                            bridge = appBridge,
                            packageName = packageName,
                            appName = appName,
                            appMeta = appMeta,
                            targetUserId = currentUserId,
                            shouldStop = shouldStop
                        )
                        installStateCache.remove(packageName)
                        if (archivedInstallError != null) {
                            appProcessSuccess = false
                            failureDetails.add(archivedInstallError)
                        }
                    }

                    // Keys go in before the data, while the app is stopped, so it never starts without them.
                    val softwareKeysToRestore = if (appRestoreTypes.softwareKeys) {
                        appMeta?.softwareKeys?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                    var softwareKeysFailed = false
                    if (appProcessSuccess && softwareKeysToRestore != null) {
                        throwIfCancelled()
                        if (cachedInstallState(packageName) == PackageInstallState.NOT_INSTALLED) {
                            softwareKeysFailed = true
                            failureDetails.add(context.getString(R.string.restore_failure_software_keys_app_not_installed, appName))
                        } else {
                            Shell.cmd("am force-stop --user $currentUserId ${shellQuote(packageName)}").exec()
                            runCatching { Softkeystore.importKeys(context, packageName, softwareKeysToRestore, currentUserId) }
                                .onFailure {
                                    softwareKeysFailed = true
                                    failureDetails.add(context.getString(R.string.restore_failure_software_keys, appName, it.message.orEmpty()))
                                }
                        }
                    }

                    // Data without its keys can't be read: keep the app's current data instead of replacing it.
                    if (softwareKeysFailed) appProcessSuccess = false
                    if (appProcessSuccess && with(appRestoreTypes) { data || deviceProtectedData || externalData || obb || media }) {
                        val stagingDir = tempRestoreDir
                        if (stagingDir == null || !moveRestoredDataAndFixPerms(packageName, stagingDir, appRestoreTypes, stagedAppDirsIndex)) {
                            appProcessSuccess = false
                            failureDetails.add(context.getString(R.string.restore_failure_data_restore, appName))
                        }
                    }

                    val permissionsToRestore = if (appRestoreTypes.permissions) {
                        appMeta?.grantedRuntimePermissions.orEmpty()
                    } else {
                        emptyList()
                    }
                    val specialAccessToRestore = if (appRestoreTypes.specialAccess) {
                        appMeta?.specialAccess?.takeUnless { it.isEmpty() }
                    } else {
                        null
                    }
                    val accessibilityToRestore = if (appRestoreTypes.accessibility) {
                        appMeta?.enabledAccessibilityServices.orEmpty()
                    } else {
                        emptyList()
                    }
                    val shouldRestoreNetworkPolicy = appRestoreTypes.networkPolicy &&
                        appMeta?.hasNetworkPolicyBackup() == true
                    val networkPoliciesToRestore = if (shouldRestoreNetworkPolicy) {
                        appMeta.networkPolicies
                    } else {
                        emptyList()
                    }
                    val ssaidToRestore = if (appRestoreTypes.ssaid) {
                        appMeta?.ssaid?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }

                    if (appProcessSuccess && (permissionsToRestore.isNotEmpty() || specialAccessToRestore != null || accessibilityToRestore.isNotEmpty() || shouldRestoreNetworkPolicy || ssaidToRestore != null)) {
                        val installState = cachedInstallState(packageName)
                        val installedFull = installState == PackageInstallState.INSTALLED
                        val installedOrArchived = installState != PackageInstallState.NOT_INSTALLED

                        if (!restoreMetadataGrant(
                                installed = installedFull,
                                appName = appName,
                                shouldRestore = permissionsToRestore.isNotEmpty(),
                                notInstalledResId = R.string.restore_failure_permissions_app_not_installed,
                                partialFailureResId = R.string.restore_failure_permissions_partial,
                                failureDetails = failureDetails
                            ) {
                                restoreGrantedRuntimePermissions(commandRunner, packageName, permissionsToRestore)
                            }
                        ) {
                            appProcessSuccess = false
                        }

                        if (!restoreMetadataGrant(
                                installed = installedFull,
                                appName = appName,
                                shouldRestore = specialAccessToRestore != null,
                                notInstalledResId = R.string.restore_failure_special_access_app_not_installed,
                                partialFailureResId = R.string.restore_failure_special_access_partial,
                                failureDetails = failureDetails
                            ) {
                                specialPermissionsManager.restoreSpecialAccess(packageName, currentUserId, specialAccessToRestore!!)
                            }
                        ) {
                            appProcessSuccess = false
                        }

                        if (accessibilityToRestore.isNotEmpty()) {
                            if (!installedFull) {
                                appProcessSuccess = false
                                failureDetails.add(context.getString(R.string.restore_failure_accessibility_app_not_installed, appName))
                            } else {
                                pendingAccessibilityRestores[packageName] = accessibilityToRestore
                            }
                        }

                        if (shouldRestoreNetworkPolicy) {
                            val activeNetworkPolicyHelper = if (appBridge != null && !appBridge.asBinder().isBinderAlive) {
                                NetworkPolicyManagerHelper(
                                    context = context,
                                    privilegedBridgeClient = privilegedBridgeClient,
                                    existingBridge = null
                                ).also { networkPolicyHelper = it }
                            } else {
                                networkPolicyHelper ?: NetworkPolicyManagerHelper(
                                    context = context,
                                    privilegedBridgeClient = privilegedBridgeClient,
                                    existingBridge = appBridge?.takeIf { it.asBinder().isBinderAlive }
                                ).also { networkPolicyHelper = it }
                            }
                            if (!restoreMetadataGrant(
                                    installed = installedOrArchived,
                                    appName = appName,
                                    shouldRestore = true,
                                    notInstalledResId = R.string.restore_failure_network_policy_app_not_installed,
                                    partialFailureResId = R.string.restore_failure_network_policy_partial,
                                    failureDetails = failureDetails
                                ) {
                                    activeNetworkPolicyHelper.restoreNetworkPolicy(packageName, networkPoliciesToRestore)
                                }
                            ) {
                                appProcessSuccess = false
                            }
                        }

                        if (ssaidToRestore != null) {
                            if (!installedOrArchived) {
                                appProcessSuccess = false
                                failureDetails.add(context.getString(R.string.restore_failure_ssaid_app_not_installed, appName))
                            } else {
                                pendingSsaidRestores[packageName] = ssaidToRestore
                            }
                        }
                    }

                    if (isSsaidOnlyRestore(appRestoreTypes) && ssaidToRestore == null) {
                        appProcessSuccess = false
                        failureDetails.add(context.getString(R.string.restore_failure_ssaid_missing, appName))
                    }

                    if (appProcessSuccess) {
                        successes++
                        appSucceededBeforeSsaid.add(packageName)
                    } else {
                        failures++
                    }
                    }

                    if (pendingAccessibilityRestores.isNotEmpty()) {
                        throwIfCancelled()
                        val accessibilityFailures = specialPermissionsManager.restoreAccessibilityServicesBatch(
                            userId = currentUserId,
                            servicesByPackage = pendingAccessibilityRestores
                        )
                        for ((pkg, pkgFailures) in accessibilityFailures) {
                            if (pkgFailures.isEmpty()) continue
                            val failedAppName = selectedAppNames[pkg] ?: pkg
                            failureDetails.add(
                                context.getString(
                                    R.string.restore_failure_accessibility_partial,
                                    failedAppName,
                                    pkgFailures.joinToString(", ")
                                )
                            )
                            if (appSucceededBeforeSsaid.remove(pkg)) {
                                successes--
                                failures++
                            }
                        }
                    }
                }

                if (bridge == null && (anyNetworkPolicyToRestore || anyArchivedInstallNeeded)) {
                    var blockStarted = false
                    try {
                        privilegedBridgeClient.withBridge { appBridge ->
                            blockStarted = true
                            processSelectedApps(appBridge)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        if (!blockStarted) {
                            processSelectedApps(null)
                        } else {
                            throw e
                        }
                    }
                } else {
                    processSelectedApps(bridge)
                }
            } else {
                successes += selectedAppPackages.size
            }

            val customDirsStageIndex = stageList.indexOf(context.getString(R.string.restore_stage_processing_custom_directories))
            if (customDirsStageIndex != -1) {
                currentStageNum = customDirsStageIndex + 1
                val processingStageTitle = context.getString(R.string.restore_stage_processing_template_custom_directories, currentStageNum, totalStages)

                val normalizedSnapshotRoots = currentSnapshot.paths
                    .map { it.trimEnd('/').ifEmpty { "/" } }
                    .toSet()

                val groupCount = customRestoreGroups.size.coerceAtLeast(1)
                for ((groupIndex, group) in customRestoreGroups.withIndex()) {
                    throwIfCancelled()
                    val groupLabel = if (group.items.size == 1) {
                        group.items.first().sourcePath.substringAfterLast("/").ifEmpty { group.items.first().sourcePath }
                    } else {
                        group.targetDir.substringAfterLast("/").ifEmpty { group.targetDir }
                    }
                    val startStagePct = groupIndex.toFloat() / groupCount.toFloat()
                    progressState = progressState.copy(
                        stageTitle = processingStageTitle,
                        stagePercentage = startStagePct,
                        overallPercentage = (customDirsStageIndex + startStagePct) / totalStages.toFloat(),
                        isStageIndeterminate = false,
                        isOverallIndeterminate = false,
                        currentFile = groupLabel,
                        filesProcessed = successes + 1,
                        totalFiles = totalRestoreItems,
                        isFinished = false,
                        elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                    )
                    onProgress(progressState)

                    val mkdirResult = Shell.cmd(
                        "mkdir -p ${shellQuote(group.targetDir)} && [ -d ${shellQuote(group.targetDir)} ]"
                    ).exec()
                    if (!mkdirResult.isSuccess) {
                        val errorDetail = (mkdirResult.err + mkdirResult.out).joinToString(" ").trim()
                        Log.w(
                            "RestoreOperationRunner",
                            "Failed to prepare target directory ${group.targetDir}: $errorDetail"
                        )
                        for (item in group.items) {
                            failures++
                            failureDetails.add(context.getString(R.string.restore_failure_custom_directory, item.sourcePath))
                        }
                        continue
                    }

                    // Resolve symlinks on the parent target directory before invoking restic:
                    // restic's ensureDir uses Lstat and unlinks a symlinked --target directory
                    // (e.g. /sdcard or /data/user/0), replacing it with an empty 0700 directory.
                    val resolveResult = Shell.cmd(
                        "(cd -P -- ${shellQuote(group.targetDir)} && pwd -P)"
                    ).exec()
                    val resolvedTargetDir = extractCanonicalTargetDir(
                        isSuccess = resolveResult.isSuccess,
                        outputLines = resolveResult.out
                    )
                    if (resolvedTargetDir == null) {
                        val errorDetail = (resolveResult.err + resolveResult.out).joinToString(" ").trim()
                        Log.w(
                            "RestoreOperationRunner",
                            "Failed to resolve canonical target directory ${group.targetDir}: $errorDetail"
                        )
                        for (item in group.items) {
                            failures++
                            failureDetails.add(context.getString(R.string.restore_failure_custom_directory, item.sourcePath))
                        }
                        continue
                    }

                    // For multi-item groups, verify any item not listed in snapshot root paths against
                    // the snapshot tree so missing items cannot falsely succeed when an old local file exists.
                    val missingInSnapshotPaths = mutableSetOf<String>()
                    val itemsToRestore = if (group.items.size > 1) {
                        val needsTreeCheck = group.items.any { item ->
                            item.sourcePath.trimEnd('/').ifEmpty { "/" } !in normalizedSnapshotRoots
                        }
                        if (needsTreeCheck) {
                            val snapshotTreePaths = getSnapshotPaths()
                                ?.map { it.trimEnd('/').ifEmpty { "/" } }
                                ?.toSet()
                            if (snapshotTreePaths != null) {
                                group.items.filter { item ->
                                    val cleanSource = item.sourcePath.trimEnd('/').ifEmpty { "/" }
                                    val present = cleanSource in snapshotTreePaths
                                    if (!present) missingInSnapshotPaths.add(item.sourcePath)
                                    present
                                }
                            } else {
                                Log.w(
                                    "RestoreOperationRunner",
                                    "Unable to list snapshot paths to verify custom restore group for ${group.sourceSubfolder}"
                                )
                                missingInSnapshotPaths.addAll(group.items.map { it.sourcePath })
                                emptyList()
                            }
                        } else {
                            group.items
                        }
                    } else {
                        group.items
                    }

                    if (itemsToRestore.isEmpty()) {
                        for (item in group.items) {
                            failures++
                            failureDetails.add(context.getString(R.string.restore_failure_custom_directory, item.sourcePath))
                        }
                        continue
                    }

                    val snapshotTarget = if (group.sourceSubfolder == "/") {
                        currentSnapshot.id
                    } else {
                        "${currentSnapshot.id}:${group.sourceSubfolder}"
                    }
                    val includePatterns = itemsToRestore.mapNotNull { it.includePattern }
                    val resolvedAllowedTargets = itemsToRestore.map { item ->
                        if (item.itemName != null) {
                            if (resolvedTargetDir == "/") "/${item.itemName}" else "${resolvedTargetDir.trimEnd('/')}/${item.itemName}"
                        } else {
                            resolvedTargetDir
                        }
                    }

                    fun executeGroupRestore(excludeSelinuxXattr: Boolean): ResticRestoreExecutionResult {
                        return runResticRestore(
                            snapshotTarget = snapshotTarget,
                            targetDir = resolvedTargetDir,
                            includePatterns = includePatterns,
                            excludeSelinuxXattr = excludeSelinuxXattr,
                            stageIndex = customDirsStageIndex,
                            stageTitle = processingStageTitle,
                            passIndex = groupIndex,
                            passCount = groupCount,
                            currentFileLabel = groupLabel
                        )
                    }

                    val effectivePreserveSelinux = group.preserveSelinuxXattr && !isExternalStoragePath(resolvedTargetDir)
                    var excludeSelinux = !effectivePreserveSelinux
                    var needsRestorecon = false
                    var result = executeGroupRestore(excludeSelinuxXattr = excludeSelinux)

                    // Without --delete (custom restore merges), restic cannot replace an existing
                    // non-empty directory with a file/symlink from the snapshot. Clear only the
                    // exact conflicting directories reported by restic and retry once.
                    if (!result.isSuccess) {
                        val conflictingDirs = extractConflictingDirectoryTargets(
                            errors = result.errors,
                            targetDir = resolvedTargetDir,
                            allowedTargets = resolvedAllowedTargets
                        )
                        if (conflictingDirs.isNotEmpty()) {
                            var clearedAny = false
                            for (conflictPath in conflictingDirs) {
                                val quotedConflict = shellQuote(conflictPath)
                                val clearResult = Shell.cmd(
                                    "if [ -d $quotedConflict ] && [ ! -L $quotedConflict ]; then rm -rf $quotedConflict; fi"
                                ).exec()
                                if (clearResult.isSuccess) {
                                    clearedAny = true
                                }
                            }
                            if (clearedAny) {
                                result = executeGroupRestore(excludeSelinuxXattr = excludeSelinux)
                            }
                        }
                    }

                    if (!result.isSuccess && effectivePreserveSelinux && !excludeSelinux &&
                        isSelinuxXattrError(result.errors.map { it.message })
                    ) {
                        Log.w(
                            "RestoreOperationRunner",
                            "Failed to restore SELinux xattrs for $resolvedTargetDir; falling back to restorecon"
                        )
                        excludeSelinux = true
                        needsRestorecon = true
                        result = executeGroupRestore(excludeSelinuxXattr = true)
                    }

                    val effectiveSuccess = result.isSuccess ||
                        isFatExternalMetadataOnlyErrors(resolvedTargetDir, result.errors).also { ignored ->
                            if (ignored) {
                                Log.w(
                                    "RestoreOperationRunner",
                                    "Ignoring non-fatal ownership/mode EPERM errors on $resolvedTargetDir"
                                )
                            }
                        }

                    val effectiveGroup = group.copy(items = itemsToRestore)
                    val failedItemPaths = buildSet {
                        addAll(missingInSnapshotPaths)
                        if (!effectiveSuccess) {
                            val errorDetail = formatResticRestoreErrors(result.errors)
                            Log.w(
                                "RestoreOperationRunner",
                                "Failed direct custom restore for ${group.sourceSubfolder} -> $resolvedTargetDir: $errorDetail"
                            )
                            addAll(attributeGroupFailureItems(effectiveGroup, result.errors))
                        } else if (includePatterns.isNotEmpty() &&
                            result.totalFiles == 0L && result.filesRestored == 0L && result.filesSkipped == 0L
                        ) {
                            Log.w(
                                "RestoreOperationRunner",
                                "Custom restore matched no entries in snapshot for ${group.sourceSubfolder} (${includePatterns.joinToString()})"
                            )
                            addAll(itemsToRestore.map { it.sourcePath })
                        }
                    }

                    for (item in group.items) {
                        throwIfCancelled()
                        if (item.sourcePath in failedItemPaths) {
                            failures++
                            failureDetails.add(context.getString(R.string.restore_failure_custom_directory, item.sourcePath))
                            continue
                        }

                        val targetPath = if (item.itemName != null) {
                            if (resolvedTargetDir == "/") "/${item.itemName}" else "${resolvedTargetDir.trimEnd('/')}/${item.itemName}"
                        } else {
                            resolvedTargetDir
                        }
                        val quotedTarget = shellQuote(targetPath)
                        val existsOnDisk = Shell.cmd("[ -e $quotedTarget ] || [ -L $quotedTarget ]").exec().isSuccess
                        if (!existsOnDisk) {
                            failures++
                            failureDetails.add(context.getString(R.string.restore_failure_custom_directory, item.sourcePath))
                            continue
                        }

                        var itemSuccess = true
                        if (isRoot && isExternalStoragePath(targetPath) &&
                            targetPath != "/mnt/media_rw" && !targetPath.startsWith("/mnt/media_rw/") &&
                            !isAndroidAppExternalRootChild(targetPath)
                        ) {
                            val isFuse = Shell.cmd("stat -c '%C' $quotedTarget").exec()
                                .out.firstOrNull()?.trim()?.split(':')?.getOrNull(2) == "fuse"
                            if (!isFuse) {
                                val parentPath = File(targetPath).parentFile?.absolutePath ?: "/sdcard"
                                val ownerResult = Shell.cmd("stat -c '%u:%g' ${shellQuote(parentPath)}").exec()
                                val owner = ownerResult.out.firstOrNull()?.trim()
                                if (!owner.isNullOrEmpty()) {
                                    Shell.cmd("chown -R $owner $quotedTarget").exec()
                                }
                            }
                        } else if (isRoot && !isExternalStoragePath(targetPath) &&
                            (needsRestorecon || item.includePattern == null)
                        ) {
                            val isDirectory = Shell.cmd("[ -d $quotedTarget ] && [ ! -L $quotedTarget ]").exec().isSuccess
                            val relabelCommand = if (needsRestorecon && isDirectory) {
                                "restorecon -RF $quotedTarget"
                            } else {
                                "restorecon -F $quotedTarget"
                            }
                            val relabelResult = Shell.cmd(relabelCommand).exec()
                            if (!relabelResult.isSuccess) {
                                itemSuccess = false
                                val errorDetail = (relabelResult.err + relabelResult.out).joinToString(" ").trim()
                                failureDetails.add(context.getString(R.string.restore_failure_custom_directory_selinux, item.sourcePath))
                                Log.w(
                                    "RestoreOperationRunner",
                                    "Failed to restore SELinux labels for custom path $targetPath (exit=${relabelResult.code}): $errorDetail"
                                )
                            }
                        }

                        if (itemSuccess) successes++ else failures++
                    }
                }
            }

            val deviceDataStageIndex = stageList.indexOf(context.getString(R.string.restore_stage_processing_device_data))
            if (deviceDataStageIndex != -1 && request.deviceData.anyEnabled()) {
                currentStageNum = deviceDataStageIndex + 1
                val processingStageTitle = context.getString(
                    R.string.restore_stage_processing_template_device_data,
                    currentStageNum,
                    totalStages
                )
                throwIfCancelled()

                val activeStagingDir = tempRestoreDir
                val candidateDeviceDataDirsByType = deviceDataTypes.associateWith { type ->
                    activeStagingDir?.let { staging ->
                        resolveDeviceDataCandidateDirs(
                            stagingDir = staging,
                            backupPath = deviceDataBackupPaths[type],
                            snapshotPaths = currentSnapshot.paths,
                            cachedTreePaths = cachedSnapshotPaths,
                            type = type
                        )
                    }.orEmpty()
                }
                if (Shell.getShell().isRoot && activeStagingDir != null) {
                    buildScopedDeviceDataChmodCommand(
                        stagingRoot = activeStagingDir,
                        deviceDataDirs = candidateDeviceDataDirsByType.values.flatten()
                    )?.let { Shell.cmd(it).exec() }
                }

                val totalDeviceDataItems = deviceDataItemCount.coerceAtLeast(1)
                var completedDeviceDataItems = 0
                fun emitDeviceDataProgress(type: DeviceDataType, itemFraction: Float, isIndeterminate: Boolean, label: String? = null) {
                    val stageFraction = (completedDeviceDataItems + itemFraction) / totalDeviceDataItems.toFloat()
                    progressState = progressState.copy(
                        stageTitle = processingStageTitle,
                        stagePercentage = stageFraction,
                        overallPercentage = (deviceDataStageIndex + stageFraction) / totalStages.toFloat(),
                        isStageIndeterminate = isIndeterminate,
                        isOverallIndeterminate = false,
                        currentFile = label ?: context.getString(type.labelRes),
                        filesProcessed = successes + 1,
                        totalFiles = totalRestoreItems,
                        isFinished = false,
                        elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                    )
                    onProgress(progressState)
                }
                fun failure(count: Int, res: Int): String? = if (count > 0) context.getString(res, count) else null

                for (type in deviceDataTypes) {
                    throwIfCancelled()
                    val sourceDir = candidateDeviceDataDirsByType[type]
                        .orEmpty()
                        .firstOrNull { File(it, type.fileName).isFile }
                    if (sourceDir == null) {
                        failures++
                        failureDetails.add(context.getString(type.restoreMissingRes))
                        completedDeviceDataItems++
                        continue
                    }

                    val onItemProcessed = { processed: Int, total: Int, label: String? ->
                        emitDeviceDataProgress(type, if (total > 0) processed.toFloat() / total.toFloat() else 1f, total == 0, label)
                    }
                    if (type == DeviceDataType.HEALTH_CONNECT || type == DeviceDataType.ANDROID_SETTINGS || type == DeviceDataType.WIFI_NETWORKS || type == DeviceDataType.WALLPAPER) {
                        emitDeviceDataProgress(type, 0f, true)
                    }
                    val failed: List<String?> = when (type) {
                        DeviceDataType.CONTACTS -> contactsBackupRepository.importContacts(
                            inputDir = sourceDir,
                            selectAllContactAccounts = request.deviceData.selectAllContactAccounts,
                            selectedContactAccountKeys = request.deviceData.selectedContactAccountKeys,
                            shouldStop = shouldStop,
                            onContactProcessed = onItemProcessed
                        ).let {
                            if (it.unmatchedSelection) {
                                listOf(context.getString(R.string.restore_failure_contacts_selection_not_found))
                            } else {
                                listOf(
                                    failure(it.failedCount, R.string.restore_failure_contacts),
                                    failure(it.failedGroupCount, R.string.restore_failure_contact_groups),
                                    failure(it.failedPhotoCount, R.string.restore_failure_contact_photos)
                                )
                            }
                        }
                        DeviceDataType.CALL_LOGS -> callLogsBackupRepository.importCallLogs(
                            inputDir = sourceDir,
                            shouldStop = shouldStop,
                            onCallLogProcessed = onItemProcessed
                        ).let { listOf(failure(it.failedCount, R.string.restore_failure_call_logs)) }
                        DeviceDataType.MESSAGES -> messagesBackupRepository.importMessages(
                            inputDir = sourceDir,
                            includeMms = request.deviceData.includeMms,
                            shouldStop = shouldStop,
                            onMessageProcessed = onItemProcessed
                        ).let { listOf(failure(it.failedCount, R.string.restore_failure_messages)) }
                        DeviceDataType.CALENDAR -> calendarBackupRepository.importCalendars(
                            inputDir = sourceDir,
                            selectAllCalendars = request.deviceData.selectAllCalendars,
                            selectedCalendarKeys = request.deviceData.selectedCalendarKeys,
                            shouldStop = shouldStop,
                            onEventProcessed = onItemProcessed
                        ).let {
                            if (it.unmatchedSelection) {
                                listOf(context.getString(R.string.restore_failure_calendar_selection_not_found))
                            } else {
                                listOf(failure(it.failedCount, R.string.restore_failure_calendar))
                            }
                        }
                        DeviceDataType.HEALTH_CONNECT -> healthConnectBackupRepository.importHealthConnect(
                            inputDir = sourceDir,
                            shouldStop = shouldStop
                        ).let { listOf(failure(it.failedCount, R.string.restore_failure_health_connect)) }
                        DeviceDataType.ANDROID_SETTINGS -> androidSettingsBackupRepository.importSettings(
                            inputDir = sourceDir,
                            shouldStop = shouldStop
                        ).let { listOf(failure(it.failedCount, R.string.restore_failure_android_settings)) }
                        DeviceDataType.WIFI_NETWORKS -> wifiNetworksBackupRepository.importWifiNetworks(
                            inputDir = sourceDir,
                            shouldStop = shouldStop
                        ).let { listOf(failure(it.failedCount, R.string.restore_failure_wifi_networks)) }
                        DeviceDataType.WALLPAPER -> try {
                            wallpaperBackupRepository.importWallpaper(
                                inputDir = sourceDir,
                                shouldStop = shouldStop
                            )
                            emptyList()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (shouldStop()) throw e
                            Log.e("RestoreOperationRunner", "Failed to restore wallpaper", e)
                            listOf(context.getString(R.string.restore_failure_wallpaper))
                        }
                    }
                    throwIfCancelled()
                    val failureMessages = failed.filterNotNull()
                    if (failureMessages.isEmpty()) {
                        successes++
                    } else {
                        failures++
                        failureDetails.addAll(failureMessages)
                    }
                    completedDeviceDataItems++
                }
            }

            // Patch settings_ssaid.xml once at the very end (after all installs, custom dirs, and
            // device data) so final UIDs exist and the window before reboot is as narrow as possible.
            if (pendingSsaidRestores.isNotEmpty()) {
                throwIfCancelled()
                val ssaidResult = SsaidManager(context).restoreSsaids(DeviceUtils.currentUserId(), pendingSsaidRestores)
                ssaidRestoredCount = ssaidResult.restoredPackages.size

                for ((pkg, reason) in ssaidResult.failuresByPackage) {
                    val failedAppName = selectedAppNames[pkg] ?: pkg
                    failureDetails.add(context.getString(R.string.restore_failure_ssaid_app, failedAppName, reason))
                    if (appSucceededBeforeSsaid.remove(pkg)) {
                        successes--
                        failures++
                    }
                }
                if (ssaidResult.globalError != null) {
                    failureDetails.add(context.getString(R.string.restore_failure_ssaid_batch, ssaidResult.globalError))
                    for (pkg in pendingSsaidRestores.keys) {
                        if (pkg !in ssaidResult.restoredPackages && appSucceededBeforeSsaid.remove(pkg)) {
                            successes--
                            failures++
                        }
                    }
                }
            }

            val cleanupStageIndex = stageList.indexOf(context.getString(R.string.restore_stage_cleanup))
            val stagingDirToClean = tempRestoreDir
            if (cleanupStageIndex != -1 && stagingDirToClean != null) {
                currentStageNum = cleanupStageIndex + 1
                val cleanupStageTitle = "[${currentStageNum}/${totalStages}] ${context.getString(R.string.restore_stage_cleanup)}"
                progressState = progressState.copy(
                    stageTitle = cleanupStageTitle,
                    stagePercentage = 0f,
                    overallPercentage = cleanupStageIndex.toFloat() / totalStages.toFloat(),
                    isFinished = false,
                    elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                )
                onProgress(progressState)

                removeStagingDir(stagingDirToClean)
                progressState = progressState.copy(stagePercentage = 1f, overallPercentage = 1f)
                onProgress(progressState)
                throwIfCancelled()
            }

            val finalElapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
            val summary = buildString {
                append(context.getString(R.string.restore_summary_finished_in, formatElapsedTime(finalElapsedTime)).trimEnd())
                append(' ')
                append(
                    context.resources.getQuantityString(
                        R.plurals.restore_summary_processed_items,
                        successes,
                        successes
                    )
                )
                if (failures > 0) {
                    append(' ')
                    append(
                        context.resources.getQuantityString(
                            R.plurals.restore_summary_failed_items,
                            failures,
                            failures
                        )
                    )
                }
                if (ssaidRestoredCount > 0) {
                    append(context.getString(R.string.restore_summary_ssaid_reboot_required))
                }
                if (failureDetails.isNotEmpty()) {
                    append(context.getString(R.string.restore_summary_details, failureDetails.joinToString("\n- ")))
                }
            }

            val finalProgress = OperationProgress(
                isFinished = true,
                finalSummary = summary,
                error = if (failures > 0) failureDetails.joinToString(", ") else null,
                elapsedTime = finalElapsedTime,
                filesProcessed = successes,
                totalFiles = totalRestoreItems
            )

            OperationRunResult(success = failures == 0, progress = finalProgress)
        } catch (e: OperationCancelledException) {
            val interruptedMessage = context.getString(R.string.operation_interrupted)
            val interruptedSummary = if (ssaidRestoredCount > 0) {
                interruptedMessage + context.getString(R.string.restore_summary_ssaid_reboot_required)
            } else {
                interruptedMessage
            }
            val finalProgress = progressState.copy(
                isFinished = true,
                error = interruptedMessage,
                finalSummary = interruptedSummary,
                elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
            )
            OperationRunResult(success = false, progress = finalProgress)
        } catch (e: Exception) {
            val errorMessage = appendLowStorageHintIfNeeded(
                context,
                context.getString(R.string.error_fatal_with_message, e.message ?: "")
            )
            val errorSummary = if (ssaidRestoredCount > 0) {
                errorMessage + context.getString(R.string.restore_summary_ssaid_reboot_required)
            } else {
                errorMessage
            }
            val finalProgress = progressState.copy(
                isFinished = true,
                error = errorMessage,
                finalSummary = errorSummary,
                elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
            )
            OperationRunResult(success = false, progress = finalProgress)
        } finally {
            if (operationLockAcquired) {
                operationLockManager.release()
            }
            // A force stop closes the shell while its command may still read the staging dir;
            // the next operation's prepareCleanStagingBaseDir removes it instead.
            if (shell.isAlive) tempRestoreDir?.let(::removeStagingDir)
            chownResticCacheToApp(context.cacheDir)
            chownRcloneConfigToApp(context.filesDir)
        }

        return finalResult
    }

    private suspend fun findSnapshot(request: RestoreWorkRequest): SnapshotInfo? {
        val repository = repositoriesRepository.getRepositoryByKey(request.repositoryKey) ?: return null
        fun List<SnapshotInfo>.matchSnapshot(): SnapshotInfo? =
            find { it.id == request.snapshotId } ?: find { it.id.startsWith(request.snapshotId) }

        resticRepository.getSnapshotsForRepo(repository.path)?.matchSnapshot()?.let { return it }

        val password = repositoriesRepository.getRepositoryPassword(request.repositoryKey) ?: return null
        val snapshotsResult = resticRepository.getSnapshots(
            repository.path,
            password,
            repositoriesRepository.getExecutionEnvironmentVariables(request.repositoryKey),
            repositoriesRepository.getExecutionResticOptions(request.repositoryKey)
        )
        val snapshots = snapshotsResult.getOrNull() ?: return null
        return snapshots.matchSnapshot()
    }

    private inline fun restoreMetadataGrant(
        installed: Boolean,
        appName: String,
        shouldRestore: Boolean,
        notInstalledResId: Int,
        partialFailureResId: Int,
        failureDetails: MutableList<String>,
        restoreAction: () -> List<String>
    ): Boolean {
        if (!shouldRestore) return true
        if (!installed) {
            failureDetails.add(context.getString(notInstalledResId, appName))
            return false
        }
        val failures = restoreAction()
        if (failures.isNotEmpty()) {
            failureDetails.add(
                context.getString(
                    partialFailureResId,
                    appName,
                    failures.joinToString(", ")
                )
            )
            return false
        }
        return true
    }

    private fun restoreGrantedRuntimePermissions(commandRunner: CommandRunner, packageName: String, permissions: List<String>): List<String> {
        return restoreGrantedRuntimePermissionsBatch(
            commandRunner = commandRunner,
            userId = DeviceUtils.currentUserId(),
            packageName = packageName,
            permissions = permissions
        )
    }

    private enum class PackageInstallState {
        NOT_INSTALLED,
        ARCHIVED,
        INSTALLED
    }

    private fun getPackageInstallState(packageName: String): PackageInstallState {
        return try {
            val pm = context.packageManager
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                pm.getPackageInfo(
                    packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(
                        android.content.pm.PackageManager.MATCH_ARCHIVED_PACKAGES
                    )
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && packageInfo.applicationInfo?.isArchived == true) {
                PackageInstallState.ARCHIVED
            } else {
                PackageInstallState.INSTALLED
            }
        } catch (_: Exception) {
            PackageInstallState.NOT_INSTALLED
        }
    }

    private suspend fun installArchivedApp(
        bridge: IPrivilegedBridge?,
        packageName: String,
        appName: String,
        appMeta: AppMetadata?,
        targetUserId: Int,
        shouldStop: () -> Boolean
    ): String? {
        val archiveInfo = appMeta?.archiveInfo
            ?: return context.getString(R.string.restore_failure_archive_missing_metadata, appName)
        val installerPackageName = appMeta.installerPackageName?.trim()?.takeIf { it.isNotEmpty() }
            ?: return context.getString(R.string.restore_failure_archive_missing_installer, appName)
        val payloadJson = buildInstallArchivedPayloadJson(
            userId = targetUserId,
            packageName = packageName,
            installerPackageName = installerPackageName,
            packageSource = appMeta.packageSource,
            versionCode = appMeta.versionCode,
            archiveInfo = archiveInfo
        )
        suspend fun invokeOnBridge(activeBridge: IPrivilegedBridge): String =
            runPrivilegedBridgeCallWithCancellation(
                bridge = activeBridge,
                shouldStop = shouldStop
            ) {
                activeBridge.installArchivedPackage(payloadJson)
            }

        val rawResponse = try {
            val reusableBridge = bridge?.takeIf { it.asBinder().isBinderAlive }
            if (reusableBridge != null) {
                try {
                    invokeOnBridge(reusableBridge)
                } catch (e: android.os.RemoteException) {
                    if (shouldStop()) throw e
                    privilegedBridgeClient.withBridge { freshBridge -> invokeOnBridge(freshBridge) }
                }
            } else {
                privilegedBridgeClient.withBridge { freshBridge -> invokeOnBridge(freshBridge) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (shouldStop()) throw e
            return context.getString(
                R.string.restore_failure_archive_install,
                appName,
                e.message ?: e.javaClass.simpleName
            )
        }
        val response = runCatching { org.json.JSONObject(rawResponse) }.getOrNull()
        if (response?.optBoolean("ok", false) == true) {
            return null
        }
        val error = response?.optString("error")?.trim()?.takeIf { it.isNotEmpty() }
            ?: rawResponse.trim().ifEmpty { "unknown error" }
        return context.getString(R.string.restore_failure_archive_install, appName, error)
    }

    private fun formatElapsedTime(seconds: Long): String {
        val hours = java.util.concurrent.TimeUnit.SECONDS.toHours(seconds)
        val minutes = java.util.concurrent.TimeUnit.SECONDS.toMinutes(seconds) % 60
        val secs = seconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, secs)
        }
    }
}

internal fun isSsaidOnlyRestore(types: RestoreTypeSelection): Boolean =
    types.ssaid &&
        !types.apk &&
        !types.data &&
        !types.deviceProtectedData &&
        !types.externalData &&
        !types.obb &&
        !types.media &&
        !types.permissions &&
        !types.specialAccess &&
        !types.accessibility &&
        !types.networkPolicy &&
        !types.softwareKeys

internal fun restoreGrantedRuntimePermissionsBatch(
    commandRunner: CommandRunner,
    userId: Int,
    packageName: String,
    permissions: List<String>
): List<String> {
    if (permissions.isEmpty()) return emptyList()
    val quotedPkg = shellQuote(packageName)
    val steps = permissions.map { permission ->
        BatchedRestoreCommand(
            label = permission,
            primaryCommand = "pm grant --user $userId $quotedPkg ${shellQuote(permission)}"
        )
    }
    val failuresByIndex = executeBatchedRestoreCommands(steps, commandRunner)
    return permissions.indices.mapNotNull { failuresByIndex[it] }
}
