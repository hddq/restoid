package io.github.hddq.restoid.work

import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AndroidSettingsBackupRepository
import io.github.hddq.restoid.data.BatchedRestoreCommand
import io.github.hddq.restoid.data.CalendarBackupRepository
import io.github.hddq.restoid.data.CallLogsBackupRepository
import io.github.hddq.restoid.data.CommandResult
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
import io.github.hddq.restoid.model.AppArchiveMetadata
import io.github.hddq.restoid.model.AppMetadata
import io.github.hddq.restoid.model.InstallArchivedPackagePayload
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import io.github.hddq.restoid.ui.shared.OperationProgress
import io.github.hddq.restoid.util.ApkSnapshotPaths
import io.github.hddq.restoid.util.DeviceUtils
import io.github.hddq.restoid.util.LenientJson
import io.github.hddq.restoid.util.ResticOutputParser
import io.github.hddq.restoid.util.buildResticCommand
import io.github.hddq.restoid.util.escapeResticPattern
import io.github.hddq.restoid.util.isExternalStoragePath
import io.github.hddq.restoid.util.isSelinuxXattrError
import io.github.hddq.restoid.util.chownRcloneConfigToApp
import io.github.hddq.restoid.util.chownResticCacheToApp
import io.github.hddq.restoid.util.resticCacheDir
import io.github.hddq.restoid.util.shellQuote
import java.io.File
import java.util.Locale
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject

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
        if (apkRestoreSelected || anyDataRestoreSelected || metadataRestoreSelected) stageList.add(context.getString(R.string.restore_stage_processing_apps))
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

            if (stagedPathsToRestore.isEmpty() && customRestoreGroups.isEmpty() && !metadataRestoreSelected && !request.softkeystoreIdentity) {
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
                    subcommand = "restore ${shellQuote(snapshotTarget)} --target ${shellQuote(targetDir)}" +
                        "$xattrFlag$includeClause --json",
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
                        appRestoreTypes.anyEnabled() &&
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
            tempRestoreDir?.let(::removeStagingDir)
            chownResticCacheToApp(context.cacheDir)
            chownRcloneConfigToApp(context.filesDir)
        }

        return finalResult
    }

    private fun resolveDeviceDataPathFromSnapshot(
        snapshotPaths: List<String>?,
        relativeStagingPath: String,
        fileName: String
    ): String? {
        val paths = snapshotPaths ?: return null
        val jsonSuffix = "/$relativeStagingPath/$fileName"
        val dirSuffix = "/$relativeStagingPath"
        for (rawPath in paths) {
            val clean = rawPath.trimEnd('/')
            if (clean.endsWith(jsonSuffix)) {
                return clean.removeSuffix("/$fileName")
            }
            if (clean.endsWith(dirSuffix)) {
                return clean
            }
        }
        return null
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
    private fun ceDataPath(userId: Int, packageName: String) = "/data/user/$userId/$packageName"

    private fun deDataPath(userId: Int, packageName: String) = "/data/user_de/$userId/$packageName"

    private fun externalDataPath(userId: Int, packageName: String) = "/storage/emulated/$userId/Android/data/$packageName"

    private fun obbPath(userId: Int, packageName: String) = "/storage/emulated/$userId/Android/obb/$packageName"

    private fun mediaPath(userId: Int, packageName: String) = "/storage/emulated/$userId/Android/media/$packageName"

    private fun generatePathsToRestore(
        selectedPackageNames: List<String>,
        snapshot: SnapshotInfo,
        defaultTypes: RestoreTypeSelection,
        appRestoreTypes: Map<String, RestoreTypeSelection>
    ): List<String> {
        val index = indexSnapshotPaths(snapshot.paths)
        val paths = LinkedHashSet<String>(selectedPackageNames.size * 2)

        selectedPackageNames.forEach { pkg ->
            val types = appRestoreTypes[pkg] ?: defaultTypes

            if (types.apk) {
                index.resolveApkIncludePath(pkg)?.let { paths.add(it) }
            }
            if (types.data) {
                index.ceDataPathsByPackage[pkg]?.let { paths.addAll(it) }
            }
            if (types.deviceProtectedData) {
                index.deDataPathsByPackage[pkg]?.let { paths.addAll(it) }
            }
            if (types.externalData) {
                index.externalDataPathsByPackage[pkg]?.let { paths.addAll(it) }
            }
            if (types.obb) {
                index.obbPathsByPackage[pkg]?.let { paths.addAll(it) }
            }
            if (types.media) {
                index.mediaPathsByPackage[pkg]?.let { paths.addAll(it) }
            }
        }

        return paths.toList()
    }

    /** Shizuku runs as shell, which cannot read our cache dir, so the APKs are handed over as file descriptors. */
    private suspend fun installApksWithBridge(
        bridge: IPrivilegedBridge,
        createCommands: List<String>,
        apkFiles: List<File>,
        shouldStop: () -> Boolean
    ): String? {
        val descriptors = mutableListOf<ParcelFileDescriptor>()
        return try {
            apkFiles.forEach { descriptors += ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
            val result = JSONObject(
                runPrivilegedBridgeCallWithCancellation(bridge, shouldStop) {
                    bridge.installPackage(createCommands.toTypedArray(), descriptors.toTypedArray())
                }
            )
            if (result.optBoolean("ok")) null else result.optString("error")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        } finally {
            descriptors.forEach { runCatching { it.close() } }
        }
    }

    /** Without root we write OBBs through the ext_obb_rw group, so the owning app needs world read access to them. */
    private fun restoreObbWithoutRoot(
        packageName: String,
        tempRestoreDir: File,
        stagedAppDirsIndex: StagedAppDirsIndex?
    ): Boolean {
        val source = stagedAppDirsIndex?.obbByPackage?.get(packageName)
            ?: findRestoredExternalPackageDir(tempRestoreDir, "obb", packageName)
            ?: return true
        val destination = shellQuote(obbPath(DeviceUtils.currentUserId(), packageName))
        return Shell.cmd(
            "mkdir -p $destination && find $destination -mindepth 1 -maxdepth 1 -exec rm -rf '{}' '+' && " +
                "cp -r ${shellQuote(source.absolutePath)}/. $destination/ && " +
                "find $destination -user ${android.os.Process.myUid()} -exec chmod g+rwX,o+rX '{}' '+'"
        ).exec().isSuccess
    }

    private fun moveRestoredDataAndFixPerms(
        packageName: String,
        tempRestoreDir: File,
        types: RestoreTypeSelection,
        stagedAppDirsIndex: StagedAppDirsIndex? = null
    ): Boolean {
        if (!Shell.getShell().isRoot) return !types.obb || restoreObbWithoutRoot(packageName, tempRestoreDir, stagedAppDirsIndex)

        val currentUserId = DeviceUtils.currentUserId()
        val includeNoBackupData = types.noBackupData
        val targetDestination = ceDataPath(currentUserId, packageName)
        val deDestination = deDataPath(currentUserId, packageName)
        val externalDestination = externalDataPath(currentUserId, packageName)
        val mediaDestination = mediaPath(currentUserId, packageName)

        val dataMappings = mutableListOf<AppDataRestoreMapping>()
        if (types.data) {
            val source = if (stagedAppDirsIndex != null) {
                stagedAppDirsIndex.legacyDataByPackage[packageName]
                    ?: stagedAppDirsIndex.userDataByPackage[packageName]
            } else {
                val legacySource = File(tempRestoreDir, "data/data/$packageName")
                if (Shell.cmd("[ -e ${shellQuote(legacySource.absolutePath)} ]").exec().isSuccess) {
                    legacySource
                } else {
                    findRestoredProfilePackageDir(tempRestoreDir, "data/user", 2, packageName)
                }
            }
            source?.let { dataMappings.add(AppDataRestoreMapping(it.absolutePath, targetDestination, isPrivateAppData = true)) }
        }
        if (types.deviceProtectedData) {
            val source = if (stagedAppDirsIndex != null) {
                stagedAppDirsIndex.userDeDataByPackage[packageName]
            } else {
                findRestoredProfilePackageDir(tempRestoreDir, "data/user_de", 2, packageName)
            }
            source?.let { dataMappings.add(AppDataRestoreMapping(it.absolutePath, deDestination, isPrivateAppData = true)) }
        }
        if (types.externalData) {
            val source = if (stagedAppDirsIndex != null) {
                stagedAppDirsIndex.externalDataByPackage[packageName]
            } else {
                findRestoredExternalPackageDir(tempRestoreDir, "data", packageName)
            }
            source?.let { dataMappings.add(AppDataRestoreMapping(it.absolutePath, externalDestination, isPrivateAppData = false)) }
        }
        if (types.obb) {
            val source = if (stagedAppDirsIndex != null) {
                stagedAppDirsIndex.obbByPackage[packageName]
            } else {
                findRestoredExternalPackageDir(tempRestoreDir, "obb", packageName)
            }
            source?.let { dataMappings.add(AppDataRestoreMapping(it.absolutePath, obbPath(currentUserId, packageName), isPrivateAppData = false)) }
        }
        if (types.media) {
            val source = if (stagedAppDirsIndex != null) {
                stagedAppDirsIndex.mediaByPackage[packageName]
            } else {
                findRestoredExternalPackageDir(tempRestoreDir, "media", packageName)
            }
            source?.let { dataMappings.add(AppDataRestoreMapping(it.absolutePath, mediaDestination, isPrivateAppData = false)) }
        }

        // No `pm clear`: it deletes the app's Android Keystore keys, which makes restored data encrypted with them unreadable.
        val script = buildBatchedAppDataRestoreCommand(
            packageName = packageName,
            currentUserId = currentUserId,
            ownerStatTarget = targetDestination,
            mappings = dataMappings,
            includeNoBackupData = includeNoBackupData
        )
        val result = Shell.cmd(script).exec()
        val succeeded = result.isSuccess && result.out.any { it.trim() == APP_DATA_RESTORE_OK_MARKER }
        if (!succeeded) {
            Log.w(
                "RestoreOperationRunner",
                "Failed to restore data for $packageName (code=${result.code}): ${(result.err + result.out).joinToString(" ").trim()}"
            )
        }
        return succeeded
    }

    private fun findRestoredApkFiles(restoredContentDir: File): List<RestoredApkFile> {
        val dirPath = shellQuote(restoredContentDir.absolutePath)
        val findResult = Shell.cmd(
            "if [ -e $dirPath ]; then find $dirPath -type f -name '*.apk' -exec stat -c '%s %n' '{}' '+'; fi"
        ).exec()
        if (!findResult.isSuccess) {
            Log.w(
                "RestoreOperationRunner",
                "Failed to scan restored APKs in ${restoredContentDir.absolutePath}: ${findResult.err.joinToString(" ")}"
            )
            return emptyList()
        }
        return parseRestoredApkStatOutput(findResult.out)
    }

    private fun findRestoredProfilePackageDir(
        tempRestoreDir: File,
        rootRelativePath: String,
        packageDepth: Int,
        packageName: String
    ): File? {
        val root = File(tempRestoreDir, rootRelativePath)
        if (Shell.cmd("[ -d ${shellQuote(root.absolutePath)} ]").exec().isSuccess.not()) return null

        val findResult = Shell.cmd(
            "find ${shellQuote(root.absolutePath)} -mindepth $packageDepth -maxdepth $packageDepth -type d -name ${shellQuote(packageName)}"
        ).exec()
        return if (findResult.isSuccess) {
            findResult.out.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { File(it) }
        } else {
            null
        }
    }

    private fun findRestoredExternalPackageDir(
        tempRestoreDir: File,
        androidDirName: String,
        packageName: String
    ): File? {
        val root = File(tempRestoreDir, "storage/emulated")
        if (Shell.cmd("[ -d ${shellQuote(root.absolutePath)} ]").exec().isSuccess.not()) return null

        val pathPattern = "*/Android/$androidDirName/$packageName"
        val findResult = Shell.cmd(
            "find ${shellQuote(root.absolutePath)} -mindepth 4 -maxdepth 4 -type d -path ${shellQuote(pathPattern)}"
        ).exec()
        return if (findResult.isSuccess) {
            findResult.out.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { File(it) }
        } else {
            null
        }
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

internal data class RestoredApkFile(
    val file: File,
    val sizeBytes: Long
)

internal fun parseRestoredApkStatOutput(lines: List<String>): List<RestoredApkFile> {
    return lines.mapNotNull { rawLine ->
        val line = rawLine.trimEnd('\r', '\n')
        val spaceIndex = line.indexOf(' ')
        if (spaceIndex <= 0 || spaceIndex == line.lastIndex) return@mapNotNull null
        val size = line.substring(0, spaceIndex).toLongOrNull() ?: return@mapNotNull null
        val path = line.substring(spaceIndex + 1)
        if (size < 0L || path.isBlank()) return@mapNotNull null
        RestoredApkFile(file = File(path), sizeBytes = size)
    }.sortedBy { it.file.absolutePath }
}

internal fun buildInstallArchivedPayloadJson(
    userId: Int,
    packageName: String,
    installerPackageName: String,
    packageSource: Int?,
    versionCode: Long,
    archiveInfo: AppArchiveMetadata
): String {
    return LenientJson.encodeToString(
        InstallArchivedPackagePayload.serializer(),
        InstallArchivedPackagePayload(
            userId = userId,
            packageName = packageName,
            installerPackageName = installerPackageName,
            packageSource = packageSource?.takeIf { it > 0 },
            versionCode = versionCode,
            archiveInfo = archiveInfo
        )
    )
}

internal fun buildInstallCreateCommands(
    targetUserId: Int,
    allowDowngrade: Boolean,
    restoreInstallSource: Boolean,
    installerPackageName: String?,
    packageSource: Int?,
    sdkInt: Int = Build.VERSION.SDK_INT
): List<String> {
    val baseCommand = buildString {
        append("pm install-create --user ")
        append(targetUserId)
        append(if (allowDowngrade) " -r -d" else " -r")
    }
    val bases = if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        listOf("$baseCommand --bypass-low-target-sdk-block", baseCommand)
    } else {
        listOf(baseCommand)
    }
    if (!restoreInstallSource) {
        return bases
    }

    val installer = installerPackageName?.trim()?.takeIf { it.isNotEmpty() }
    val validPackageSource = packageSource?.takeIf { sdkInt >= Build.VERSION_CODES.TIRAMISU && it > 0 }

    return bases.flatMap { base ->
        buildList {
            if (installer != null && validPackageSource != null) {
                add("$base -i ${shellQuote(installer)} --package-source $validPackageSource")
                add("$base -i ${shellQuote(installer)}")
            } else if (installer != null) {
                add("$base -i ${shellQuote(installer)}")
            } else if (validPackageSource != null) {
                add("$base --package-source $validPackageSource")
            }
            add(base)
        }
    }
}

internal fun createInstallSession(
    commands: List<String>,
    packageName: String,
    runCommand: (String) -> Pair<Boolean, List<String>> = { cmd ->
        Shell.cmd(cmd).exec().let { it.isSuccess to it.out }
    }
): String? {
    for ((attemptIndex, createCmd) in commands.withIndex()) {
        val (isSuccess, output) = runCommand(createCmd)
        val parsedSessionId = output.firstOrNull()
            ?.substringAfterLast('[')
            ?.substringBefore(']')
            ?.takeIf { it.isNotBlank() }
        if (isSuccess && parsedSessionId != null) {
            return parsedSessionId
        }
        if (attemptIndex < commands.lastIndex) {
            Log.w(
                "RestoreOperationRunner",
                "Failed to create install session for $packageName with '$createCmd'; retrying with fallback"
            )
        }
    }
    return null
}

private const val PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE = " ! -name 'cache' ! -name 'code_cache' ! -name 'lib'"

/**
 * Empties `cache` and `code_cache` but keeps the folders, which installd created with the app's cache GID.
 * Restore never runs `pm clear` (it would delete the app's Keystore keys), so stale cache is removed here instead.
 */
internal fun buildAppCacheContentsClearCommand(destination: String): String {
    val cacheDirs = listOf("cache", "code_cache").joinToString(" ") { shellQuote("${destination.trimEnd('/')}/$it") }
    return "for d in $cacheDirs; do if [ -d \"\$d\" ] && [ ! -L \"\$d\" ]; then find \"\$d\" -mindepth 1 -maxdepth 1 -exec rm -rf '{}' '+'; fi; done"
}

internal fun buildAppDataClearCommand(
    destination: String,
    isPrivateAppData: Boolean,
    includeNoBackupData: Boolean = false
): String {
    val excludeClause = if (isPrivateAppData) {
        PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE + if (!includeNoBackupData) " ! -name 'no_backup'" else ""
    } else {
        ""
    }
    return "find ${shellQuote(destination)} -mindepth 1 -maxdepth 1$excludeClause -exec rm -rf '{}' '+'"
}

internal fun buildAppDataCopyCommand(
    sourcePath: String,
    destination: String,
    isPrivateAppData: Boolean,
    includeNoBackupData: Boolean = false
): String {
    if (!isPrivateAppData) {
        return "find ${shellQuote(sourcePath)} -mindepth 1 -maxdepth 1 -exec sh -c " +
            "'d=\$1; shift; cp -a -- \"\$@\" \"\$d\"' _ ${shellQuote(destination)} '{}' '+'"
    }
    val trimmedSource = sourcePath.trimEnd('/')
    val sharedPrefsDir = shellQuote("$trimmedSource/shared_prefs")
    val gmsAppIdPath = shellQuote("$trimmedSource/shared_prefs/com.google.android.gms.appid.xml")
    val gmsAppIdBackupPath = shellQuote("$trimmedSource/shared_prefs/com.google.android.gms.appid.xml.bak")
    val excludeClause = PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE +
        if (!includeNoBackupData) " ! -name 'no_backup'" else ""
    val removeStagedGmsAppId =
        "if [ ! -L $sharedPrefsDir ] && [ -d $sharedPrefsDir ]; then " +
            "for f in $gmsAppIdPath $gmsAppIdBackupPath; do " +
            "if [ -f \"\$f\" ] || [ -L \"\$f\" ]; then rm -f \"\$f\"; fi; " +
            "done; " +
        "fi"
    // Staging lives on /data (same filesystem as /data/user and /data/user_de): use atomic mv with
    // per-item cp -a fallback if rename fails across filesystems or partially.
    val moveWithFallback =
        "find ${shellQuote(sourcePath)} -mindepth 1 -maxdepth 1$excludeClause -exec sh -c " +
            "'d=\$1; shift; if ! mv -f -- \"\$@\" \"\$d\" 2>/dev/null; then " +
            "for item in \"\$@\"; do if [ -e \"\$item\" ] || [ -L \"\$item\" ]; then cp -a -- \"\$item\" \"\$d\" || exit 1; fi; done; " +
            "fi' _ ${shellQuote(destination)} '{}' '+'"
    return "$removeStagedGmsAppId; $moveWithFallback"
}

internal const val APP_DATA_RESTORE_OK_MARKER = "__RESTOID_DATA_OK__"
internal const val APP_DATA_RESTORE_FAIL_MARKER = "__RESTOID_DATA_FAIL__"
internal const val APP_DATA_RESTORE_OWNER_ERR_MARKER = "__RESTOID_DATA_ERR_OWNER__"

internal data class AppDataRestoreMapping(
    val sourcePath: String,
    val destinationPath: String,
    val isPrivateAppData: Boolean
)

internal fun buildBatchedAppDataRestoreCommand(
    packageName: String,
    currentUserId: Int,
    ownerStatTarget: String,
    mappings: List<AppDataRestoreMapping>,
    includeNoBackupData: Boolean = false
): String {
    val quotedOwnerTarget = shellQuote(ownerStatTarget)
    val quotedPkg = shellQuote(packageName)
    return buildString {
        append("owner=\$(stat -c '%u:%g' ").append(quotedOwnerTarget).append(" 2>/dev/null)\n")
        append("if [ -z \"\$owner\" ]; then\n")
        append("  echo '").append(APP_DATA_RESTORE_OWNER_ERR_MARKER).append("'\n")
        append("else\n")
        append("  uid=\${owner%%:*}\n")
        append("  am force-stop --user ").append(currentUserId).append(' ').append(quotedPkg).append(" >/dev/null 2>&1\n")
        append("  ok=1\n")
        for (mapping in mappings) {
            val quotedSrc = shellQuote(mapping.sourcePath)
            val quotedDest = shellQuote(mapping.destinationPath)
            append("  if [ -e ").append(quotedSrc).append(" ]; then\n")
            append("    mkdir -p ").append(quotedDest).append('\n')
            if (mapping.isPrivateAppData) {
                append("    restorecon -F ").append(quotedDest).append(" >/dev/null 2>&1\n")
                append("    ctx=\$(stat -c '%C' ").append(quotedDest).append(" 2>/dev/null) || ctx=''\n")
                append("    if ").append(buildAppDataClearCommand(mapping.destinationPath, isPrivateAppData = true, includeNoBackupData = includeNoBackupData))
                    .append(" && ").append(buildAppCacheContentsClearCommand(mapping.destinationPath))
                    .append(" && { ").append(buildAppDataCopyCommand(mapping.sourcePath, mapping.destinationPath, isPrivateAppData = true, includeNoBackupData = includeNoBackupData))
                    .append("; }; then\n")
                append("      if ! chown \"\$owner\" ").append(quotedDest)
                    .append(" || ! find ").append(quotedDest).append(" -mindepth 1 -maxdepth 1").append(PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE)
                    .append(" -exec chown -hR \"\$owner\" '{}' '+'; then ok=0; fi\n")
                append("      if [ -n \"\$ctx\" ]; then\n")
                append("        if ! chcon -h \"\$ctx\" ").append(quotedDest)
                    .append(" || ! find ").append(quotedDest).append(" -mindepth 1 -maxdepth 1").append(PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE)
                    .append(" -exec chcon -h -R \"\$ctx\" '{}' '+'; then ok=0; fi\n")
                append("      else\n")
                append("        if ! restorecon -F ").append(quotedDest)
                    .append(" || ! find ").append(quotedDest).append(" -mindepth 1 -maxdepth 1").append(PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE)
                    .append(" -exec restorecon -RF '{}' '+'; then ok=0; fi\n")
                append("      fi\n")
                append("    else\n")
                append("      ok=0\n")
                append("    fi\n")
            } else {
                append("    if ").append(buildAppDataClearCommand(mapping.destinationPath, isPrivateAppData = false, includeNoBackupData = includeNoBackupData))
                    .append(" && ").append(buildAppDataCopyCommand(mapping.sourcePath, mapping.destinationPath, isPrivateAppData = false, includeNoBackupData = includeNoBackupData))
                    .append("; then\n")
                val parentDir = File(mapping.destinationPath).parentFile?.absolutePath
                if (parentDir != null) {
                    append("      pgid=\$(stat -c '%g' ").append(shellQuote(parentDir)).append(" 2>/dev/null) || pgid=''\n")
                    append("      if [ -n \"\$pgid\" ]; then\n")
                    append("        if ! chown -R \"\$uid:\$pgid\" ").append(quotedDest).append("; then ok=0; fi\n")
                    append("      fi\n")
                }
                append("      dctx=\$(stat -c '%C' ").append(quotedDest).append(" 2>/dev/null) || dctx=''\n")
                append("      dtype=\${dctx#*:*:}; dtype=\${dtype%%:*}\n")
                append("      if [ \"\$dtype\" != 'fuse' ]; then\n")
                append("        if ! restorecon -RF ").append(quotedDest).append("; then ok=0; fi\n")
                append("      fi\n")
                append("    else\n")
                append("      ok=0\n")
                append("    fi\n")
            }
            append("  fi\n")
        }
        append("  if [ \"\$ok\" -eq 1 ]; then echo '").append(APP_DATA_RESTORE_OK_MARKER)
            .append("'; else echo '").append(APP_DATA_RESTORE_FAIL_MARKER).append("'; fi\n")
        append("fi")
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

internal data class SnapshotPathIndex(
    val stagedApkPackages: Set<String>,
    val legacyApkPathByPackage: Map<String, String>,
    val ceDataPathsByPackage: Map<String, List<String>>,
    val deDataPathsByPackage: Map<String, List<String>>,
    val externalDataPathsByPackage: Map<String, List<String>>,
    val obbPathsByPackage: Map<String, List<String>>,
    val mediaPathsByPackage: Map<String, List<String>>
) {
    fun resolveApkIncludePath(packageName: String): String? {
        if (packageName in stagedApkPackages) {
            return ApkSnapshotPaths.snapshotTreeDirForPackage(packageName)
        }
        return legacyApkPathByPackage[packageName]
    }
}

internal fun indexSnapshotPaths(snapshotPaths: List<String>): SnapshotPathIndex {
    val stagedApkPackages = HashSet<String>()
    val legacyApkPathByPackage = HashMap<String, String>()
    val ceDataPathsByPackage = HashMap<String, MutableList<String>>()
    val deDataPathsByPackage = HashMap<String, MutableList<String>>()
    val externalDataPathsByPackage = HashMap<String, MutableList<String>>()
    val obbPathsByPackage = HashMap<String, MutableList<String>>()
    val mediaPathsByPackage = HashMap<String, MutableList<String>>()

    fun String.isAllDigits(): Boolean = isNotEmpty() && all(Char::isDigit)

    val stagedPrefix = "/${ApkSnapshotPaths.APKS_DIR_NAME}/"
    val stagedMarker = "/${ApkSnapshotPaths.STAGING_DIR_NAME}$stagedPrefix"

    for (path in snapshotPaths) {
        val markerIdx = path.indexOf(stagedMarker)
        if (markerIdx >= 0) {
            val pkgStart = markerIdx + stagedMarker.length
            val pkgEnd = path.indexOf('/', pkgStart)
            if (pkgEnd > pkgStart) {
                stagedApkPackages.add(path.substring(pkgStart, pkgEnd))
            }
            continue
        }
        when {
            path.startsWith(stagedPrefix) -> {
                val pkgEnd = path.indexOf('/', stagedPrefix.length).let { if (it == -1) path.length else it }
                if (pkgEnd > stagedPrefix.length) {
                    stagedApkPackages.add(path.substring(stagedPrefix.length, pkgEnd))
                }
            }
            path.startsWith("/data/app/") -> {
                var pos = 10
                while (pos < path.length) {
                    val slashIdx = path.indexOf('/', pos).let { if (it == -1) path.length else it }
                    val dashIdx = path.indexOf('-', pos)
                    if (dashIdx in (pos + 1) until slashIdx) {
                        val pkg = path.substring(pos, dashIdx)
                        if (!pkg.startsWith("~~")) {
                            legacyApkPathByPackage.putIfAbsent(pkg, path)
                        }
                    }
                    pos = slashIdx + 1
                }
            }
            path.startsWith("/data/data/") -> {
                val pkg = path.substring(11)
                if (pkg.isNotEmpty() && '/' !in pkg) {
                    ceDataPathsByPackage.getOrPut(pkg) { mutableListOf() }.add(path)
                }
            }
            path.startsWith("/data/user/") -> {
                val userEnd = path.indexOf('/', 11)
                if (userEnd > 11 && path.substring(11, userEnd).isAllDigits()) {
                    val pkg = path.substring(userEnd + 1)
                    if (pkg.isNotEmpty() && '/' !in pkg) {
                        ceDataPathsByPackage.getOrPut(pkg) { mutableListOf() }.add(path)
                    }
                }
            }
            path.startsWith("/data/user_de/") -> {
                val userEnd = path.indexOf('/', 14)
                if (userEnd > 14 && path.substring(14, userEnd).isAllDigits()) {
                    val pkg = path.substring(userEnd + 1)
                    if (pkg.isNotEmpty() && '/' !in pkg) {
                        deDataPathsByPackage.getOrPut(pkg) { mutableListOf() }.add(path)
                    }
                }
            }
            path.startsWith("/storage/emulated/") -> {
                val userEnd = path.indexOf('/', 18)
                if (userEnd > 18 && path.substring(18, userEnd).isAllDigits()) {
                    when {
                        path.startsWith("/Android/data/", userEnd) -> {
                            val pkg = path.substring(userEnd + 14)
                            if (pkg.isNotEmpty() && '/' !in pkg) {
                                externalDataPathsByPackage.getOrPut(pkg) { mutableListOf() }.add(path)
                            }
                        }
                        path.startsWith("/Android/obb/", userEnd) -> {
                            val pkg = path.substring(userEnd + 13)
                            if (pkg.isNotEmpty() && '/' !in pkg) {
                                obbPathsByPackage.getOrPut(pkg) { mutableListOf() }.add(path)
                            }
                        }
                        path.startsWith("/Android/media/", userEnd) -> {
                            val pkg = path.substring(userEnd + 15)
                            if (pkg.isNotEmpty() && '/' !in pkg) {
                                mediaPathsByPackage.getOrPut(pkg) { mutableListOf() }.add(path)
                            }
                        }
                    }
                }
            }
        }
    }

    return SnapshotPathIndex(
        stagedApkPackages = stagedApkPackages,
        legacyApkPathByPackage = legacyApkPathByPackage,
        ceDataPathsByPackage = ceDataPathsByPackage,
        deDataPathsByPackage = deDataPathsByPackage,
        externalDataPathsByPackage = externalDataPathsByPackage,
        obbPathsByPackage = obbPathsByPackage,
        mediaPathsByPackage = mediaPathsByPackage
    )
}

internal data class StagedAppDirsIndex(
    val legacyDataByPackage: Map<String, File> = emptyMap(),
    val userDataByPackage: Map<String, File> = emptyMap(),
    val userDeDataByPackage: Map<String, File> = emptyMap(),
    val externalDataByPackage: Map<String, File> = emptyMap(),
    val obbByPackage: Map<String, File> = emptyMap(),
    val mediaByPackage: Map<String, File> = emptyMap()
)

internal fun buildIndexStagedAppDirsCommand(tempRestoreDir: File): String {
    val base = shellQuote(tempRestoreDir.absolutePath.trimEnd('/'))
    return buildString {
        append("base=").append(base).append("; _rc=0\n")
        append("if [ -d \"\$base/data/data\" ]; then find \"\$base/data/data\" -mindepth 1 -maxdepth 1 || _rc=1; fi\n")
        append("if [ -d \"\$base/data/user\" ]; then find \"\$base/data/user\" -mindepth 2 -maxdepth 2 -type d || _rc=1; fi\n")
        append("if [ -d \"\$base/data/user_de\" ]; then find \"\$base/data/user_de\" -mindepth 2 -maxdepth 2 -type d || _rc=1; fi\n")
        append("if [ -d \"\$base/storage/emulated\" ]; then find \"\$base/storage/emulated\" -mindepth 4 -maxdepth 4 -type d \\( -path '*/Android/data/*' -o -path '*/Android/obb/*' -o -path '*/Android/media/*' \\) || _rc=1; fi\n")
        append("[ \"\$_rc\" -eq 0 ]")
    }
}

internal fun parseIndexStagedAppDirsOutput(tempRestoreDir: File, lines: List<String>): StagedAppDirsIndex {
    val basePrefix = tempRestoreDir.absolutePath.trimEnd('/') + "/"
    val legacyData = HashMap<String, File>()
    val userData = HashMap<String, File>()
    val userDeData = HashMap<String, File>()
    val externalData = HashMap<String, File>()
    val obb = HashMap<String, File>()
    val media = HashMap<String, File>()

    for (rawLine in lines) {
        val line = rawLine.trim()
        if (!line.startsWith(basePrefix)) continue
        val rel = line.substring(basePrefix.length).trimEnd('/')
        val file = File(line)
        when {
            rel.startsWith("data/data/") -> {
                val pkg = rel.substring("data/data/".length)
                if (pkg.isNotEmpty() && '/' !in pkg) legacyData.putIfAbsent(pkg, file)
            }
            rel.startsWith("data/user/") -> {
                val rest = rel.substring("data/user/".length)
                val slash = rest.indexOf('/')
                if (slash > 0) {
                    val pkg = rest.substring(slash + 1)
                    if (pkg.isNotEmpty() && '/' !in pkg) userData.putIfAbsent(pkg, file)
                }
            }
            rel.startsWith("data/user_de/") -> {
                val rest = rel.substring("data/user_de/".length)
                val slash = rest.indexOf('/')
                if (slash > 0) {
                    val pkg = rest.substring(slash + 1)
                    if (pkg.isNotEmpty() && '/' !in pkg) userDeData.putIfAbsent(pkg, file)
                }
            }
            rel.startsWith("storage/emulated/") -> {
                val rest = rel.substring("storage/emulated/".length)
                val userEnd = rest.indexOf('/')
                if (userEnd > 0) {
                    when {
                        rest.startsWith("/Android/data/", userEnd) -> {
                            val pkg = rest.substring(userEnd + "/Android/data/".length)
                            if (pkg.isNotEmpty() && '/' !in pkg) externalData.putIfAbsent(pkg, file)
                        }
                        rest.startsWith("/Android/obb/", userEnd) -> {
                            val pkg = rest.substring(userEnd + "/Android/obb/".length)
                            if (pkg.isNotEmpty() && '/' !in pkg) obb.putIfAbsent(pkg, file)
                        }
                        rest.startsWith("/Android/media/", userEnd) -> {
                            val pkg = rest.substring(userEnd + "/Android/media/".length)
                            if (pkg.isNotEmpty() && '/' !in pkg) media.putIfAbsent(pkg, file)
                        }
                    }
                }
            }
        }
    }

    return StagedAppDirsIndex(
        legacyDataByPackage = legacyData,
        userDataByPackage = userData,
        userDeDataByPackage = userDeData,
        externalDataByPackage = externalData,
        obbByPackage = obb,
        mediaByPackage = media
    )
}

internal fun indexStagedAppDirs(
    tempRestoreDir: File,
    runShell: (String) -> CommandResult = rootCommandRunner::run
): StagedAppDirsIndex? {
    val result = runShell(buildIndexStagedAppDirsCommand(tempRestoreDir))
    if (!result.isSuccess) return null
    return parseIndexStagedAppDirsOutput(tempRestoreDir, result.out)
}

internal fun resolveDeviceDataCandidateDirs(
    stagingDir: File,
    backupPath: String?,
    snapshotPaths: List<String>,
    cachedTreePaths: List<String>?,
    type: DeviceDataType
): List<File> {
    val candidates = LinkedHashSet<File>()
    backupPath?.trimEnd('/')?.takeIf { it.isNotEmpty() }?.let {
        candidates.add(File(stagingDir, it.trimStart('/')))
    }
    if (type.searchSnapshotForFile) {
        val fileSuffix = "/${type.fileName}"
        val dirSuffix = "/${type.relativeStagingPath}"
        val allInMemoryPaths = if (cachedTreePaths != null) snapshotPaths + cachedTreePaths else snapshotPaths
        for (rawPath in allInMemoryPaths) {
            val clean = rawPath.trimEnd('/')
            when {
                clean.endsWith(fileSuffix) -> {
                    val parent = clean.removeSuffix(fileSuffix).trimStart('/')
                    if (parent.isNotEmpty()) candidates.add(File(stagingDir, parent))
                }
                clean.endsWith(dirSuffix) -> {
                    val rel = clean.trimStart('/')
                    if (rel.isNotEmpty()) candidates.add(File(stagingDir, rel))
                }
            }
        }
    }
    return candidates.toList()
}

internal fun buildScopedDeviceDataChmodCommand(
    stagingRoot: File,
    deviceDataDirs: List<File>
): String? {
    val rootPath = runCatching { stagingRoot.canonicalPath.trimEnd('/') }.getOrNull() ?: return null
    val distinctDirs = deviceDataDirs
        .mapNotNull { runCatching { it.canonicalPath.trimEnd('/') }.getOrNull() }
        .filter { it == rootPath || it.startsWith("$rootPath/") }
        .distinct()
    if (distinctDirs.isEmpty()) return null

    val ancestorDirs = LinkedHashSet<String>()
    for (dir in distinctDirs) {
        var parent = File(dir).parentFile?.path?.trimEnd('/')
        val chain = mutableListOf<String>()
        while (parent != null && parent.length > rootPath.length && parent.startsWith("$rootPath/")) {
            chain.add(parent)
            parent = File(parent).parentFile?.path?.trimEnd('/')
        }
        chain.asReversed().forEach { ancestorDirs.add(it) }
    }

    return buildString {
        for (ancestor in ancestorDirs) {
            val quoted = shellQuote(ancestor)
            append("if [ -d ").append(quoted).append(" ]; then chmod a+X ").append(quoted).append("; fi\n")
        }
        for (dir in distinctDirs) {
            val quoted = shellQuote(dir)
            append("if [ -d ").append(quoted).append(" ]; then chmod -R a+rX ").append(quoted).append("; fi\n")
        }
    }.trimEnd()
}

internal fun buildPrivateAppDataChownCommand(
    destination: String,
    owner: String
): String {
    val quotedDest = shellQuote(destination)
    val quotedOwner = shellQuote(owner)
    return "chown $quotedOwner $quotedDest && find $quotedDest -mindepth 1 -maxdepth 1$PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE -exec chown -hR $quotedOwner '{}' '+'"
}

internal fun buildPrivateAppDataRelabelCommand(
    destination: String,
    destinationContext: String?
): String {
    val quotedDest = shellQuote(destination)
    return if (destinationContext != null) {
        val quotedContext = shellQuote(destinationContext)
        "chcon -h $quotedContext $quotedDest && find $quotedDest -mindepth 1 -maxdepth 1$PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE -exec chcon -h -R $quotedContext '{}' '+'"
    } else {
        "restorecon -F $quotedDest && find $quotedDest -mindepth 1 -maxdepth 1$PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE -exec restorecon -RF '{}' '+'"
    }
}

private fun normalizeRelativePath(path: String): String {
    val parts = ArrayDeque<String>()
    for (segment in path.split('/')) {
        when (segment) {
            "", "." -> Unit
            ".." -> if (parts.isNotEmpty()) parts.removeLast()
            else -> parts.addLast(segment)
        }
    }
    return parts.joinToString("/")
}

internal fun resolveCustomDirectoryRestoreTarget(
    sourcePath: String,
    destinationParent: String?,
    preserveFullPath: Boolean = false
): String {
    val cleanParent = destinationParent?.takeIf { it.isNotBlank() }
        ?.trimEnd('/')?.ifEmpty { "/" }
        ?: return sourcePath
    val normalizedRelative = normalizeRelativePath(sourcePath)
    val suffix = if (preserveFullPath) {
        normalizedRelative
    } else {
        normalizedRelative.substringAfterLast('/')
    }
    if (suffix.isEmpty()) return cleanParent
    return if (cleanParent == "/") "/$suffix" else "$cleanParent/$suffix"
}

internal fun findConflictingCustomDirectoryRestoreTarget(
    selectedPaths: List<String>,
    destinations: Map<String, String>,
    preserveFullPath: Boolean = false
): String? {
    val seenTargets = HashSet<String>(selectedPaths.size)
    for (sourcePath in selectedPaths) {
        val target = resolveCustomDirectoryRestoreTarget(
            sourcePath = sourcePath,
            destinationParent = destinations[sourcePath],
            preserveFullPath = preserveFullPath
        ).trimEnd('/').ifEmpty { "/" }
        if (!seenTargets.add(target)) {
            return target
        }
    }
    return null
}

internal data class CustomRestoreItem(
    val sourcePath: String,
    val targetPath: String,
    val includePattern: String?,
    val itemName: String?
)

internal data class CustomRestoreGroup(
    val sourceSubfolder: String,
    val targetDir: String,
    val preserveSelinuxXattr: Boolean,
    val items: List<CustomRestoreItem>
)

internal data class ResticRestoreError(
    val item: String?,
    val message: String
)

internal data class ResticRestoreExecutionResult(
    val isSuccess: Boolean,
    val errors: List<ResticRestoreError>,
    val totalFiles: Long,
    val filesRestored: Long,
    val filesSkipped: Long
)

internal fun planDirectCustomRestores(
    selectedPaths: List<String>,
    targetPaths: Map<String, String>,
    isRoot: Boolean
): List<CustomRestoreGroup> {
    data class GroupKey(
        val sourceSubfolder: String,
        val targetDir: String,
        val preserveSelinuxXattr: Boolean
    )

    val groups = mutableListOf<CustomRestoreGroup>()
    val groupedByKey = LinkedHashMap<GroupKey, MutableList<CustomRestoreItem>>()

    for (sourcePath in selectedPaths) {
        val cleanSource = sourcePath.trimEnd('/').ifEmpty { "/" }
        val cleanTarget = targetPaths.getValue(sourcePath).trimEnd('/').ifEmpty { "/" }
        val preserveSelinux = isRoot && !isExternalStoragePath(cleanTarget)

        if (cleanSource == "/") {
            groups.add(
                CustomRestoreGroup(
                    sourceSubfolder = "/",
                    targetDir = cleanTarget,
                    preserveSelinuxXattr = preserveSelinux,
                    items = listOf(
                        CustomRestoreItem(
                            sourcePath = sourcePath,
                            targetPath = cleanTarget,
                            includePattern = null,
                            itemName = null
                        )
                    )
                )
            )
            continue
        }

        val srcSlash = cleanSource.lastIndexOf('/')
        val srcParent = if (srcSlash <= 0) "/" else cleanSource.substring(0, srcSlash)
        val srcName = cleanSource.substring(srcSlash + 1)
        val dstSlash = cleanTarget.lastIndexOf('/')
        val dstParent = if (dstSlash <= 0) "/" else cleanTarget.substring(0, dstSlash)
        val dstName = cleanTarget.substring(dstSlash + 1)

        if (dstName != srcName) {
            groups.add(
                CustomRestoreGroup(
                    sourceSubfolder = cleanSource,
                    targetDir = cleanTarget,
                    preserveSelinuxXattr = preserveSelinux,
                    items = listOf(
                        CustomRestoreItem(
                            sourcePath = sourcePath,
                            targetPath = cleanTarget,
                            includePattern = null,
                            itemName = null
                        )
                    )
                )
            )
        } else {
            val key = GroupKey(
                sourceSubfolder = srcParent,
                targetDir = dstParent,
                preserveSelinuxXattr = preserveSelinux
            )
            val list = groupedByKey.getOrPut(key) { mutableListOf() }
            list.add(
                CustomRestoreItem(
                    sourcePath = sourcePath,
                    targetPath = cleanTarget,
                    includePattern = "/${escapeResticPattern(srcName)}",
                    itemName = srcName
                )
            )
        }
    }

    val result = mutableListOf<CustomRestoreGroup>()
    for ((key, items) in groupedByKey) {
        result.add(
            CustomRestoreGroup(
                sourceSubfolder = key.sourceSubfolder,
                targetDir = key.targetDir,
                preserveSelinuxXattr = key.preserveSelinuxXattr,
                items = items
            )
        )
    }
    result.addAll(groups)
    return result
}

internal fun parseResticRestoreErrors(lines: List<String>): List<ResticRestoreError> {
    val jsonErrors = mutableListOf<ResticRestoreError>()
    val plainErrors = mutableListOf<ResticRestoreError>()
    val exitErrors = mutableListOf<ResticRestoreError>()

    for (rawLine in lines) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        if (line.startsWith("{")) {
            val parsed = runCatching { LenientJson.parseToJsonElement(line) as? JsonObject }.getOrNull()
            if (parsed != null) {
                when (parsed["message_type"]?.jsonPrimitive?.contentOrNull) {
                    "error" -> {
                        val item = parsed["item"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }
                        val message = (parsed["error"] as? JsonObject)
                            ?.get("message")?.jsonPrimitive?.contentOrNull
                            .orEmpty()
                            .ifBlank { line }
                        jsonErrors.add(ResticRestoreError(item = item, message = message))
                        continue
                    }
                    "exit_error" -> {
                        val message = parsed["message"]?.jsonPrimitive?.contentOrNull
                            .orEmpty()
                            .ifBlank { line }
                        exitErrors.add(ResticRestoreError(item = null, message = message))
                        continue
                    }
                }
            }
        }
        plainErrors.add(ResticRestoreError(item = null, message = line))
    }

    return when {
        jsonErrors.isNotEmpty() -> jsonErrors
        plainErrors.isNotEmpty() -> plainErrors
        else -> exitErrors
    }
}

internal fun extractCanonicalTargetDir(
    isSuccess: Boolean,
    outputLines: List<String>
): String? {
    if (!isSuccess) return null
    return outputLines.singleOrNull()?.takeIf { it.startsWith("/") }
}

private val FAT_METADATA_EPERM_REGEX =
    Regex(
        "^(?:lchown|chmod)\\s.+:\\s*operation not permitted$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

internal fun isFatExternalMetadataOnlyErrors(
    targetDir: String,
    errors: List<ResticRestoreError>
): Boolean {
    val cleanTarget = targetDir.trimEnd('/')
    if (cleanTarget != "/mnt/media_rw" && !cleanTarget.startsWith("/mnt/media_rw/")) return false
    if (errors.isEmpty()) return false
    return errors.all { error -> FAT_METADATA_EPERM_REGEX.matches(error.message.trim()) }
}

private val ANDROID_APP_EXTERNAL_CHILD_REGEX =
    Regex("^/(?:sdcard|storage/emulated/[0-9]+|mnt/user/[0-9]+/emulated/[0-9]+)/Android/(?:data|obb)/[^/]+(?:/.*)?$")

internal fun isAndroidAppExternalRootChild(path: String): Boolean {
    val normalized = path.trimEnd('/')
    return ANDROID_APP_EXTERNAL_CHILD_REGEX.matches(normalized)
}

internal fun formatResticRestoreErrors(errors: List<ResticRestoreError>): String {
    return errors.joinToString("\n") { error ->
        if (!error.item.isNullOrEmpty()) "${error.item}: ${error.message}" else error.message
    }
}

internal fun extractConflictingDirectoryTargets(
    errors: List<ResticRestoreError>,
    targetDir: String,
    allowedTargets: List<String>
): List<String> {
    val cleanBase = targetDir.trimEnd('/').ifEmpty { "/" }
    val cleanAllowed = allowedTargets.map { it.trimEnd('/').ifEmpty { "/" } }
    val results = LinkedHashSet<String>()

    for (error in errors) {
        if (!error.message.contains("directory not empty", ignoreCase = true)) continue
        val rawItem = error.item?.takeIf { it.startsWith("/") } ?: continue
        val segments = rawItem.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty() || segments.any { it == "." || it == ".." }) continue
        val relPath = segments.joinToString("/")
        val candidate = if (cleanBase == "/") "/$relPath" else "$cleanBase/$relPath"
        val isWithinAllowed = cleanAllowed.any { allowed ->
            allowed == "/" || candidate == allowed || candidate.startsWith("$allowed/")
        }
        if (isWithinAllowed) {
            results.add(candidate)
        }
    }

    return results.toList()
}

internal fun attributeGroupFailureItems(
    group: CustomRestoreGroup,
    errors: List<ResticRestoreError>
): Set<String> {
    if (group.items.size <= 1 || errors.isEmpty()) {
        return group.items.map { it.sourcePath }.toSet()
    }

    val itemScopedErrors = errors.filter { !it.item.isNullOrEmpty() }
    if (itemScopedErrors.isEmpty()) {
        return group.items.map { it.sourcePath }.toSet()
    }

    val attributed = LinkedHashSet<String>()
    for (error in itemScopedErrors) {
        val rawItem = error.item!!
        if (!rawItem.startsWith("/")) {
            return group.items.map { it.sourcePath }.toSet()
        }
        val firstSegment = rawItem.removePrefix("/").substringBefore('/')
        val matching = group.items.filter { it.itemName == firstSegment }
        if (matching.isEmpty()) {
            return group.items.map { it.sourcePath }.toSet()
        }
        matching.forEach { attributed.add(it.sourcePath) }
    }

    return attributed.ifEmpty { group.items.map { it.sourcePath }.toSet() }
}
