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
import io.github.hddq.restoid.util.buildCustomDirectoryRestoreCommand
import io.github.hddq.restoid.util.buildCustomFileRestoreCommand
import io.github.hddq.restoid.util.buildCustomSelinuxRestoreCommand
import io.github.hddq.restoid.util.buildResticCommand
import io.github.hddq.restoid.util.isExternalStoragePath
import io.github.hddq.restoid.util.isSelinuxXattrError
import io.github.hddq.restoid.util.chownRcloneConfigToApp
import io.github.hddq.restoid.util.chownResticCacheToApp
import io.github.hddq.restoid.util.resticCacheDir
import io.github.hddq.restoid.util.shellQuote
import java.io.File
import java.util.Locale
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

        val stageList = mutableListOf(context.getString(R.string.restore_stage_restore_files))
        if (apkRestoreSelected || anyDataRestoreSelected || metadataRestoreSelected) stageList.add(context.getString(R.string.restore_stage_processing_apps))
        if (request.selectedCustomDirectories.isNotEmpty()) stageList.add(context.getString(R.string.restore_stage_processing_custom_directories))
        if (request.deviceData.anyEnabled()) stageList.add(context.getString(R.string.restore_stage_processing_device_data))
        stageList.add(context.getString(R.string.restore_stage_cleanup))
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

            val stagingBaseDir = prepareCleanStagingBaseDir(context)
            tempRestoreDir = File(stagingBaseDir, "restic-restore-${System.currentTimeMillis()}").also { it.mkdirs() }

            val isRoot = Shell.getShell().isRoot
            val customTargetPaths = request.selectedCustomDirectories.associateWith { path ->
                val resolvedTarget = resolveCustomDirectoryRestoreTarget(
                    sourcePath = path,
                    destinationParent = request.customDirectoryDestinations[path],
                    preserveFullPath = request.preserveCustomDirectoryPaths
                )
                io.github.hddq.restoid.util.StorageUtils.resolvePathForShell(resolvedTarget)
            }
            val selinuxCustomPaths = if (isRoot) {
                request.selectedCustomDirectories.filter { path ->
                    !isExternalStoragePath(customTargetPaths.getValue(path))
                }
            } else {
                emptyList()
            }
            val selinuxCustomPathSet = selinuxCustomPaths.toSet()

            val standardPathsToRestore = generatePathsToRestore(selectedAppPackages, currentSnapshot, request.restoreTypes, request.appRestoreTypes).toMutableList()
            standardPathsToRestore.addAll(request.selectedCustomDirectories.filterNot { it in selinuxCustomPathSet })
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
                        resticOptions = repositoriesRepository.getExecutionResticOptions(request.repositoryKey)
                    ).getOrNull()
                }
                return cachedSnapshotPaths
            }
            val deviceDataBackupPaths = deviceDataTypes.associateWith { type ->
                metadata?.deviceData?.pathFor(type) ?: resolveDeviceDataPathFromSnapshot(
                    snapshotPaths = getSnapshotPaths(),
                    relativeStagingPath = type.relativeStagingPath,
                    fileName = type.fileName
                )
            }
            deviceDataBackupPaths.forEach { (type, path) ->
                if (path != null) {
                    if (type == DeviceDataType.MESSAGES && !request.deviceData.includeMms) {
                        standardPathsToRestore.add("${path.trimEnd('/')}/${MessagesBackupRepository.MESSAGES_FILE_NAME}")
                    } else {
                        standardPathsToRestore.add(path)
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
                        resticOptions = repositoriesRepository.getExecutionResticOptions(request.repositoryKey)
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

            val pathsToRestore = standardPathsToRestore + selinuxCustomPaths
            if (pathsToRestore.isEmpty() && !metadataRestoreSelected && !request.softkeystoreIdentity) {
                throw IllegalStateException(context.getString(R.string.restore_error_no_files_found))
            }

            val stagingDefaultContext = if (selinuxCustomPaths.isNotEmpty()) {
                val contextResult = Shell.cmd("stat -c '%C' ${shellQuote(tempRestoreDir.absolutePath)}").exec()
                contextResult.out.firstOrNull()?.trim()?.takeIf { contextResult.isSuccess && it.isNotEmpty() && it != "?" }
            } else {
                null
            }
            var selinuxXattrsRestored = selinuxCustomPaths.isNotEmpty()

            val restoreStageTitle = "[${currentStageNum}/${totalStages}] ${stageList[0]}"
            if (pathsToRestore.isNotEmpty()) {
                val commandEnvironment = linkedMapOf(
                    "HOME" to context.filesDir.absolutePath,
                    "TMPDIR" to stagingBaseDir.absolutePath
                ).apply {
                    putAll(repositoriesRepository.getExecutionEnvironmentVariables(request.repositoryKey))
                }
                val resticOptions = repositoriesRepository.getExecutionResticOptions(request.repositoryKey)

                fun runResticRestorePass(
                    paths: List<String>,
                    excludeSelinuxXattr: Boolean,
                    passIndex: Int,
                    passCount: Int
                ): Pair<Boolean, List<String>> {
                    val includes = paths.joinToString(" ") { "--include ${shellQuote(it)}" }
                    val xattrFlag = if (excludeSelinuxXattr) " --exclude-xattr 'security.selinux'" else ""
                    val command = buildResticCommand(
                        resticPath = resticPath,
                        repoPath = selectedRepoPath,
                        password = password,
                        cacheDir = resticCacheDir(context.cacheDir),
                        subcommand = "restore ${shellQuote(currentSnapshot.id)} --target ${shellQuote(tempRestoreDir.absolutePath)}" +
                            "$xattrFlag $includes --json",
                        environmentVariables = commandEnvironment,
                        resticOptions = resticOptions
                    )

                    val jsonErrors = mutableListOf<String>()
                    val stdoutCallback = object : CallbackList<String>() {
                        override fun onAddElement(line: String) {
                            try {
                                val json = org.json.JSONObject(line)
                                if (json.optString("message_type") == "error") {
                                    val item = json.optString("item")
                                    val message = json.optJSONObject("error")?.optString("message").orEmpty()
                                    if (message.isNotEmpty()) {
                                        jsonErrors.add(if (item.isNotEmpty()) "$item: $message" else message)
                                    }
                                }
                            } catch (_: Exception) {
                            }
                            ResticOutputParser.parse(line, context)?.let { progressUpdate ->
                                val elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                                val rawStagePct = if (progressUpdate.isFinished) 1f else progressUpdate.stagePercentage
                                val scaledStagePct = (passIndex + rawStagePct) / passCount.toFloat()
                                val newProgress = if (progressUpdate.isFinished) {
                                    progressState.copy(
                                        isFinished = false,
                                        stageTitle = restoreStageTitle,
                                        stagePercentage = scaledStagePct,
                                        overallPercentage = ((currentStageNum - 1) + scaledStagePct) / totalStages.toFloat(),
                                        isStageIndeterminate = false,
                                        isOverallIndeterminate = false,
                                        elapsedTime = elapsedTime,
                                        finalSummary = ""
                                    )
                                } else {
                                    progressUpdate.copy(
                                        stageTitle = restoreStageTitle,
                                        stagePercentage = scaledStagePct,
                                        overallPercentage = ((currentStageNum - 1) + scaledStagePct) / totalStages.toFloat(),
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
                    val allErrors = buildList {
                        addAll(stderr.filter { it.isNotBlank() })
                        addAll(jsonErrors)
                    }
                    return restoreResult.isSuccess to allErrors
                }

                val passCount = (if (standardPathsToRestore.isNotEmpty()) 1 else 0) +
                    (if (selinuxCustomPaths.isNotEmpty()) 1 else 0)
                var passIndex = 0

                if (standardPathsToRestore.isNotEmpty()) {
                    val (success, errors) = runResticRestorePass(
                        paths = standardPathsToRestore,
                        excludeSelinuxXattr = true,
                        passIndex = passIndex++,
                        passCount = passCount
                    )
                    if (!success) {
                        val errorOutput = errors.joinToString("\n")
                        throw IllegalStateException(if (errorOutput.isEmpty()) context.getString(R.string.restore_error_command_failed) else errorOutput)
                    }
                }

                if (selinuxCustomPaths.isNotEmpty()) {
                    val (success, errors) = runResticRestorePass(
                        paths = selinuxCustomPaths,
                        excludeSelinuxXattr = false,
                        passIndex = passIndex,
                        passCount = passCount
                    )
                    if (!success) {
                        if (isSelinuxXattrError(errors)) {
                            Log.w("RestoreOperationRunner", "Failed to restore SELinux xattrs for custom directories; falling back to restorecon")
                            selinuxXattrsRestored = false
                            val (fallbackSuccess, fallbackErrors) = runResticRestorePass(
                                paths = selinuxCustomPaths,
                                excludeSelinuxXattr = true,
                                passIndex = passIndex,
                                passCount = passCount
                            )
                            if (!fallbackSuccess) {
                                val errorOutput = fallbackErrors.joinToString("\n")
                                throw IllegalStateException(if (errorOutput.isEmpty()) context.getString(R.string.restore_error_command_failed) else errorOutput)
                            }
                        } else {
                            val errorOutput = errors.joinToString("\n")
                            throw IllegalStateException(if (errorOutput.isEmpty()) context.getString(R.string.restore_error_command_failed) else errorOutput)
                        }
                    }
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

            val pendingSsaidRestores = linkedMapOf<String, String>()
            val appSucceededBeforeSsaid = mutableSetOf<String>()

            val processingAppsStageIndex = stageList.indexOf(context.getString(R.string.restore_stage_processing_apps))
            if (processingAppsStageIndex != -1) {
                currentStageNum = processingAppsStageIndex + 1
                val processingStageTitle = context.getString(R.string.restore_stage_processing_template_apps, currentStageNum, totalStages)

                val anyNetworkPolicyToRestore = selectedAppPackages.any { pkg ->
                    (effectiveRestoreTypes[pkg] ?: request.restoreTypes).networkPolicy &&
                        metadata?.apps?.get(pkg)?.hasNetworkPolicyBackup() == true
                }
                val anyArchivedInstallNeeded = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
                    selectedAppPackages.any { pkg ->
                        val appMeta = metadata?.apps?.get(pkg)
                        if (appMeta?.isSystemApp == true) return@any false
                        val types = effectiveRestoreTypes[pkg] ?: request.restoreTypes
                        !types.apk && types.anyEnabled() && getPackageInstallState(pkg) == PackageInstallState.NOT_INSTALLED
                    }

                suspend fun processSelectedApps(appBridge: IPrivilegedBridge?) {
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
                        val originalApkPath = pathsToRestore.find {
                            ApkSnapshotPaths.isApkSnapshotPath(it, packageName)
                        }
                        val restoredContentDir = originalApkPath?.let { File(tempRestoreDir, it.drop(1)) }
                        val apkFiles = restoredContentDir?.let(::findRestoredApkFiles) ?: emptyList()

                        if (apkFiles.isNotEmpty()) {
                            val targetUserId = DeviceUtils.currentUserId()
                            val installCreateCommands = buildInstallCreateCommands(
                                targetUserId = targetUserId,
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
                        } else {
                            appProcessSuccess = false
                            failureDetails.add(context.getString(R.string.restore_failure_no_apk_files, appName))
                        }
                    } else if (
                        appMeta?.isSystemApp != true &&
                        appRestoreTypes.anyEnabled() &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
                        getPackageInstallState(packageName) == PackageInstallState.NOT_INSTALLED
                    ) {
                        throwIfCancelled()
                        val archivedInstallError = installArchivedApp(
                            bridge = appBridge,
                            packageName = packageName,
                            appName = appName,
                            appMeta = appMeta,
                            targetUserId = DeviceUtils.currentUserId(),
                            shouldStop = shouldStop
                        )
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
                        if (getPackageInstallState(packageName) == PackageInstallState.NOT_INSTALLED) {
                            softwareKeysFailed = true
                            failureDetails.add(context.getString(R.string.restore_failure_software_keys_app_not_installed, appName))
                        } else {
                            val userId = DeviceUtils.currentUserId()
                            Shell.cmd("am force-stop --user $userId ${shellQuote(packageName)}").exec()
                            runCatching { Softkeystore.importKeys(context, packageName, softwareKeysToRestore, userId) }
                                .onFailure {
                                    softwareKeysFailed = true
                                    failureDetails.add(context.getString(R.string.restore_failure_software_keys, appName, it.message.orEmpty()))
                                }
                        }
                    }

                    // Data without its keys can't be read: keep the app's current data instead of replacing it.
                    if (softwareKeysFailed) appProcessSuccess = false
                    if (appProcessSuccess && with(appRestoreTypes) { data || deviceProtectedData || externalData || obb || media }) {
                        if (!moveRestoredDataAndFixPerms(packageName, tempRestoreDir, appRestoreTypes)) {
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
                        val specialPermissionsManager = if (specialAccessToRestore != null || accessibilityToRestore.isNotEmpty()) {
                            SpecialPermissionsManager(context, commandRunner)
                        } else {
                            null
                        }
                        val networkPolicyHelper = if (shouldRestoreNetworkPolicy) {
                            NetworkPolicyManagerHelper(
                                context = context,
                                privilegedBridgeClient = privilegedBridgeClient,
                                existingBridge = appBridge?.takeIf { it.asBinder().isBinderAlive }
                            )
                        } else {
                            null
                        }
                        val currentUserId = DeviceUtils.currentUserId()
                        val installState = getPackageInstallState(packageName)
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
                                specialPermissionsManager!!.restoreSpecialAccess(packageName, currentUserId, specialAccessToRestore!!)
                            }
                        ) {
                            appProcessSuccess = false
                        }

                        if (!restoreMetadataGrant(
                                installed = installedFull,
                                appName = appName,
                                shouldRestore = accessibilityToRestore.isNotEmpty(),
                                notInstalledResId = R.string.restore_failure_accessibility_app_not_installed,
                                partialFailureResId = R.string.restore_failure_accessibility_partial,
                                failureDetails = failureDetails
                            ) {
                                specialPermissionsManager!!.restoreAccessibilityServices(packageName, currentUserId, accessibilityToRestore)
                            }
                        ) {
                            appProcessSuccess = false
                        }

                        if (!restoreMetadataGrant(
                                installed = installedOrArchived,
                                appName = appName,
                                shouldRestore = shouldRestoreNetworkPolicy,
                                notInstalledResId = R.string.restore_failure_network_policy_app_not_installed,
                                partialFailureResId = R.string.restore_failure_network_policy_partial,
                                failureDetails = failureDetails
                            ) {
                                networkPolicyHelper!!.restoreNetworkPolicy(packageName, networkPoliciesToRestore)
                            }
                        ) {
                            appProcessSuccess = false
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

                    val isSsaidOnlyRestore = appRestoreTypes.ssaid &&
                        !appRestoreTypes.apk &&
                        !appRestoreTypes.data &&
                        !appRestoreTypes.deviceProtectedData &&
                        !appRestoreTypes.externalData &&
                        !appRestoreTypes.obb &&
                        !appRestoreTypes.media &&
                        !appRestoreTypes.permissions &&
                        !appRestoreTypes.specialAccess &&
                        !appRestoreTypes.accessibility &&
                        !appRestoreTypes.networkPolicy
                    if (isSsaidOnlyRestore && ssaidToRestore == null) {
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
                
                for ((index, path) in request.selectedCustomDirectories.withIndex()) {
                    throwIfCancelled()
                    var processSuccess = true
                    val processProgress = (index + 1).toFloat() / request.selectedCustomDirectories.size.toFloat()

                    progressState = progressState.copy(
                        stageTitle = processingStageTitle,
                        stagePercentage = processProgress,
                        overallPercentage = (customDirsStageIndex + processProgress) / totalStages.toFloat(),
                        isStageIndeterminate = false,
                        isOverallIndeterminate = false,
                        currentFile = path.substringAfterLast("/").ifEmpty { path },
                        filesProcessed = successes + 1,
                        totalFiles = totalRestoreItems,
                        isFinished = false,
                        elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                    )
                    onProgress(progressState)
                    
                    // sourcePath is tempRestoreDir + path (since path is absolute e.g. /sdcard/X3, it will be tempRestoreDir/sdcard/X3)
                    val sourcePath = File(tempRestoreDir, path.drop(1)).absolutePath
                    val targetPath = customTargetPaths.getValue(path)
                    val targetFile = File(targetPath)
                    val parent = targetFile.parentFile
                    
                    if (parent != null) {
                        Shell.cmd("mkdir -p ${shellQuote(parent.absolutePath)}").exec()
                    }
                    
                    if (Shell.cmd("[ -e ${shellQuote(sourcePath)} ] || [ -L ${shellQuote(sourcePath)} ]").exec().isSuccess) {
                        val isDirectory = Shell.cmd("[ -d ${shellQuote(sourcePath)} ] && [ ! -L ${shellQuote(sourcePath)} ]").exec().isSuccess
                        val restoreCommand = if (isDirectory) {
                            buildCustomDirectoryRestoreCommand(sourcePath, targetPath)
                        } else {
                            buildCustomFileRestoreCommand(sourcePath, targetPath)
                        }
                        val copyResult = Shell.cmd(restoreCommand).exec()
                        if (!copyResult.isSuccess) {
                            processSuccess = false
                            val errorDetail = (copyResult.err + copyResult.out).joinToString(" ").trim()
                            Log.w(
                                "RestoreOperationRunner",
                                "Failed to restore custom path $targetPath (exit=${copyResult.code}): $errorDetail"
                            )
                            failureDetails.add(context.getString(R.string.restore_failure_custom_directory, path))
                        } else {
                            if (isRoot && (targetPath.startsWith("/storage/") || targetPath.startsWith("/sdcard/"))) {
                                val ownerResult = Shell.cmd("stat -c '%u:%g' ${shellQuote(parent?.absolutePath ?: "/sdcard")}").exec()
                                val owner = ownerResult.out.firstOrNull()?.trim()
                                if (owner != null && owner.isNotEmpty()) {
                                    Shell.cmd("chown -R $owner ${shellQuote(targetPath)}").exec()
                                }
                            } else if (isRoot && !isExternalStoragePath(targetPath)) {
                                val relabelCommand = buildCustomSelinuxRestoreCommand(
                                    sourcePath = sourcePath,
                                    targetPath = targetPath,
                                    isDirectory = isDirectory,
                                    stagingDefaultContext = stagingDefaultContext,
                                    useSnapshotContexts = selinuxXattrsRestored
                                )
                                val relabelResult = Shell.cmd(relabelCommand).exec()
                                if (!relabelResult.isSuccess) {
                                    processSuccess = false
                                    val errorDetail = (relabelResult.err + relabelResult.out).joinToString(" ").trim()
                                    failureDetails.add(context.getString(R.string.restore_failure_custom_directory_selinux, path))
                                    Log.w(
                                        "RestoreOperationRunner",
                                        "Failed to restore SELinux labels for custom path $targetPath (exit=${relabelResult.code}): $errorDetail"
                                    )
                                }
                            }
                        }
                    } else {
                        processSuccess = false
                        failureDetails.add(context.getString(R.string.restore_failure_custom_directory, path))
                    }
                    
                    if (processSuccess) successes++ else failures++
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

                if (Shell.getShell().isRoot) {
                    Shell.cmd("chmod -R a+rX ${shellQuote(tempRestoreDir.absolutePath)}").exec()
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
                    val sourceDir = deviceDataBackupPaths[type]
                        ?.let { File(tempRestoreDir, it.trimStart('/')) }
                        ?.takeIf { File(it, type.fileName).exists() }
                        ?: tempRestoreDir.takeIf { type.searchSnapshotForFile }?.walkTopDown()?.firstOrNull {
                            it.isFile && it.name == type.fileName
                        }?.parentFile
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

            currentStageNum = totalStages
            val cleanupStageTitle = "[${currentStageNum}/${totalStages}] ${context.getString(R.string.restore_stage_cleanup)}"
            progressState = progressState.copy(
                stageTitle = cleanupStageTitle,
                stagePercentage = 0f,
                overallPercentage = (totalStages - 1).toFloat() / totalStages.toFloat(),
                isFinished = false,
                elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
            )
            onProgress(progressState)

            removeStagingDir(tempRestoreDir)
            progressState = progressState.copy(stagePercentage = 1f, overallPercentage = 1f)
            onProgress(progressState)
            throwIfCancelled()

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
        val jsonPath = paths.find { it.endsWith(jsonSuffix) } ?: return null
        return jsonPath.removeSuffix("/$fileName")
    }

    private suspend fun findSnapshot(request: RestoreWorkRequest): SnapshotInfo? {
        val repository = repositoriesRepository.getRepositoryByKey(request.repositoryKey) ?: return null
        val password = repositoriesRepository.getRepositoryPassword(request.repositoryKey) ?: return null
        val snapshotsResult = resticRepository.getSnapshots(
            repository.path,
            password,
            repositoriesRepository.getExecutionEnvironmentVariables(request.repositoryKey),
            repositoriesRepository.getExecutionResticOptions(request.repositoryKey)
        )
        val snapshots = snapshotsResult.getOrNull() ?: return null
        return snapshots.find { it.id == request.snapshotId } ?: snapshots.find { it.id.startsWith(request.snapshotId) }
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
        val paths = mutableListOf<String>()

        selectedPackageNames.forEach { pkg ->
            val types = appRestoreTypes[pkg] ?: defaultTypes

            fun addApkPathIfExists() {
                ApkSnapshotPaths.resolveRestoreIncludePath(snapshot.paths, pkg)?.let { paths.add(it) }
            }

            fun addDataPaths() {
                val escapedPackageName = Regex.escape(pkg)
                snapshot.paths.filter {
                    it == "/data/data/$pkg" || it.matches(Regex("^/data/user/\\d+/$escapedPackageName$"))
                }.forEach { paths.add(it) }
            }

            fun addMatchingProfilePath(pattern: String) {
                val regex = Regex(pattern.format(Regex.escape(pkg)))
                snapshot.paths.filter { it.matches(regex) }.forEach { paths.add(it) }
            }

            if (types.apk) addApkPathIfExists()
            if (types.data) addDataPaths()
            if (types.deviceProtectedData) addMatchingProfilePath("^/data/user_de/\\d+/%s$")
            if (types.externalData) addMatchingProfilePath("^/storage/emulated/\\d+/Android/data/%s$")
            if (types.obb) addMatchingProfilePath("^/storage/emulated/\\d+/Android/obb/%s$")
            if (types.media) addMatchingProfilePath("^/storage/emulated/\\d+/Android/media/%s$")
        }

        return paths.distinct()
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
    private fun restoreObbWithoutRoot(packageName: String, tempRestoreDir: File): Boolean {
        val source = findRestoredExternalPackageDir(tempRestoreDir, "obb", packageName) ?: return true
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
        types: RestoreTypeSelection
    ): Boolean {
        if (!Shell.getShell().isRoot) return !types.obb || restoreObbWithoutRoot(packageName, tempRestoreDir)
        var allSucceeded = true

        val currentUserId = DeviceUtils.currentUserId()
        val includeNoBackupData = types.noBackupData
        val targetDestination = ceDataPath(currentUserId, packageName)
        val deDestination = deDataPath(currentUserId, packageName)
        val externalDestination = externalDataPath(currentUserId, packageName)
        val mediaDestination = mediaPath(currentUserId, packageName)
        val ownerResult = Shell.cmd("stat -c '%u:%g' ${shellQuote(targetDestination)}").exec()
        if (!ownerResult.isSuccess || ownerResult.out.isEmpty()) return false
        val owner = ownerResult.out.first().trim()

        val dataMappings = mutableListOf<Pair<File, String>>()
        if (types.data) {
            val legacySource = File(tempRestoreDir, "data/data/$packageName")
            if (Shell.cmd("[ -e ${shellQuote(legacySource.absolutePath)} ]").exec().isSuccess) {
                dataMappings.add(legacySource to targetDestination)
            } else {
                findRestoredProfilePackageDir(tempRestoreDir, "data/user", 2, packageName)?.let {
                    dataMappings.add(it to targetDestination)
                }
            }
        }
        if (types.deviceProtectedData) {
            findRestoredProfilePackageDir(tempRestoreDir, "data/user_de", 2, packageName)?.let {
                dataMappings.add(it to deDestination)
            }
        }
        if (types.externalData) {
            findRestoredExternalPackageDir(tempRestoreDir, "data", packageName)?.let {
                dataMappings.add(it to externalDestination)
            }
        }
        if (types.obb) {
            findRestoredExternalPackageDir(tempRestoreDir, "obb", packageName)?.let {
                dataMappings.add(it to obbPath(currentUserId, packageName))
            }
        }
        if (types.media) {
            findRestoredExternalPackageDir(tempRestoreDir, "media", packageName)?.let {
                dataMappings.add(it to mediaDestination)
            }
        }

        // No `pm clear`: it deletes the app's Android Keystore keys, which makes restored data encrypted with them unreadable.
        Shell.cmd("am force-stop --user $currentUserId ${shellQuote(packageName)}").exec()

        for ((source, destination) in dataMappings) {
            if (Shell.cmd("[ -e ${shellQuote(source.absolutePath)} ]").exec().isSuccess) {
                Shell.cmd("mkdir -p ${shellQuote(destination)}").exec()
                val isPrivateAppData = destination.startsWith("/data/user/") || destination.startsWith("/data/user_de/")
                if (isPrivateAppData) {
                    Shell.cmd("restorecon -F ${shellQuote(destination)}").exec()
                }
                val destinationContext = if (isPrivateAppData) {
                    val contextResult = Shell.cmd("stat -c '%C' ${shellQuote(destination)}").exec()
                    contextResult.out.firstOrNull()?.trim()?.takeIf { contextResult.isSuccess && it.isNotEmpty() }
                } else {
                    null
                }
                val clearResult = Shell.cmd(
                    buildAppDataClearCommand(destination, isPrivateAppData, includeNoBackupData)
                ).exec()
                if (!clearResult.isSuccess) {
                    allSucceeded = false
                    continue
                }
                if (isPrivateAppData && !Shell.cmd(buildAppCacheContentsClearCommand(destination)).exec().isSuccess) {
                    allSucceeded = false
                    continue
                }

                val copyResult = Shell.cmd(
                    buildAppDataCopyCommand(source.absolutePath, destination, isPrivateAppData, includeNoBackupData)
                ).exec()
                if (!copyResult.isSuccess) {
                    allSucceeded = false
                    continue
                }

                if (isPrivateAppData) {
                    val chownResult = Shell.cmd(buildPrivateAppDataChownCommand(destination, owner)).exec()
                    if (!chownResult.isSuccess) {
                        allSucceeded = false
                    }
                } else {
                    val parentDir = File(destination).parentFile?.absolutePath
                    if (parentDir != null) {
                        val parentStat = Shell.cmd("stat -c '%g' ${shellQuote(parentDir)}").exec()
                        val parentGid = parentStat.out.firstOrNull()?.trim()
                        if (parentGid != null && parentGid.isNotEmpty()) {
                            val uid = owner.substringBefore(":")
                            val chownResult = Shell.cmd("chown -R $uid:$parentGid ${shellQuote(destination)}").exec()
                            if (!chownResult.isSuccess) {
                                allSucceeded = false
                                Log.w("RestoreOperationRunner", "Failed to chown external path $destination to $uid:$parentGid")
                            }
                        }
                    }
                }

                val isFuseExternal = !isPrivateAppData &&
                    Shell.cmd("stat -c '%C' ${shellQuote(destination)}").exec()
                        .out.firstOrNull()?.trim()?.split(':')?.getOrNull(2) == "fuse"
                if (!isFuseExternal) {
                    val relabelCommand = if (isPrivateAppData) {
                        buildPrivateAppDataRelabelCommand(destination, destinationContext)
                    } else {
                        "restorecon -RF ${shellQuote(destination)}"
                    }
                    val relabelResult = Shell.cmd(relabelCommand).exec()
                    if (!relabelResult.isSuccess) {
                        allSucceeded = false
                        Log.w("RestoreOperationRunner", "Failed to relabel restored path $destination")
                    }
                }
            }
        }
        return allSucceeded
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
        if (permissions.isEmpty()) return emptyList()

        val failures = mutableListOf<String>()
        val currentUserId = DeviceUtils.currentUserId()
        permissions.forEach { permission ->
            val result = commandRunner.run("pm grant --user $currentUserId ${shellQuote(packageName)} ${shellQuote(permission)}")
            if (!result.isSuccess) {
                val output = (result.err + result.out).joinToString(" ").trim()
                failures.add(if (output.isBlank()) permission else "$permission ($output)")
            }
        }
        return failures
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
        return "find ${shellQuote(sourcePath)} -mindepth 1 -maxdepth 1 -exec cp -a '{}' ${shellQuote(destination)} ';'"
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
    return "$removeStagedGmsAppId; " +
        "find ${shellQuote(sourcePath)} -mindepth 1 -maxdepth 1$excludeClause -exec cp -a '{}' ${shellQuote(destination)} ';'"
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
