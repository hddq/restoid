package io.github.hddq.restoid.work

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.UserHandle
import android.util.Log
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AndroidSettingsBackupRepository
import io.github.hddq.restoid.data.CalendarBackupRepository
import io.github.hddq.restoid.data.CallLogsBackupRepository
import io.github.hddq.restoid.data.ContactsBackupRepository
import io.github.hddq.restoid.data.HealthConnectBackupRepository
import io.github.hddq.restoid.data.MetadataRepository
import io.github.hddq.restoid.data.OperationLockManager
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.ResticBinaryManager
import io.github.hddq.restoid.data.ResticRepository
import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.data.SpecialPermissionsManager
import io.github.hddq.restoid.data.SsaidManager
import io.github.hddq.restoid.data.WifiNetworksBackupRepository
import io.github.hddq.restoid.ui.shared.OperationProgress
import io.github.hddq.restoid.util.ResticOutputParser
import io.github.hddq.restoid.util.buildCustomDirectoryRestoreCommand
import io.github.hddq.restoid.util.buildCustomFileRestoreCommand
import io.github.hddq.restoid.util.buildResticOptionFlags
import io.github.hddq.restoid.util.buildShellEnvironmentPrefix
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
    private val calendarBackupRepository: CalendarBackupRepository = CalendarBackupRepository(context),
    private val healthConnectBackupRepository: HealthConnectBackupRepository = HealthConnectBackupRepository(context),
    private val androidSettingsBackupRepository: AndroidSettingsBackupRepository = AndroidSettingsBackupRepository(context),
    private val wifiNetworksBackupRepository: WifiNetworksBackupRepository = WifiNetworksBackupRepository(context)
) {

    suspend fun run(
        request: RestoreWorkRequest,
        onProgress: (OperationProgress) -> Unit,
        shouldStop: () -> Boolean = { false }
    ): OperationRunResult {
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
        var passwordFile: File? = null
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
            it.permissions || it.specialAccess || it.accessibility || it.ssaid
        }
        val deviceDataItemCount = (if (request.deviceData.contacts) 1 else 0) +
            (if (request.deviceData.callLogs) 1 else 0) +
            (if (request.deviceData.calendar) 1 else 0) +
            (if (request.deviceData.healthConnect) 1 else 0) +
            (if (request.deviceData.androidSettings) 1 else 0) +
            (if (request.deviceData.wifiNetworks) 1 else 0)
        val totalRestoreItems = selectedAppPackages.size + request.selectedCustomDirectories.size + deviceDataItemCount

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

            if (selectedAppPackages.isEmpty() && request.selectedCustomDirectories.isEmpty() && !request.deviceData.anyEnabled()) {
                throw IllegalStateException(context.getString(R.string.restore_error_no_items_selected))
            }

            if (selectedAppPackages.isNotEmpty() && !Shell.getShell().isRoot) {
                throw IllegalStateException(context.getString(R.string.root_access_denied))
            }

            if (request.deviceData.contacts &&
                !request.deviceData.selectAllContactAccounts &&
                request.deviceData.selectedContactAccountKeys.isEmpty()
            ) {
                throw IllegalStateException(context.getString(R.string.restore_error_contacts_none_selected))
            }

            if (request.deviceData.calendar &&
                !request.deviceData.selectAllCalendars &&
                request.deviceData.selectedCalendarKeys.isEmpty()
            ) {
                throw IllegalStateException(context.getString(R.string.restore_error_calendar_none_selected))
            }

            if (request.deviceData.contacts && !contactsBackupRepository.hasWriteContactsPermission()) {
                throw IllegalStateException(context.getString(R.string.error_contacts_write_permission_required))
            }

            if (request.deviceData.callLogs && !callLogsBackupRepository.hasReadCallLogPermission()) {
                throw IllegalStateException(context.getString(R.string.error_call_logs_read_permission_restore_required))
            }

            if (request.deviceData.callLogs && !callLogsBackupRepository.hasWriteCallLogPermission()) {
                throw IllegalStateException(context.getString(R.string.error_call_logs_write_permission_required))
            }

            if (request.deviceData.calendar && !calendarBackupRepository.hasReadCalendarPermission()) {
                throw IllegalStateException(context.getString(R.string.error_calendar_read_permission_restore_required))
            }

            if (request.deviceData.calendar && !calendarBackupRepository.hasWriteCalendarPermission()) {
                throw IllegalStateException(context.getString(R.string.error_calendar_write_permission_required))
            }

            if (request.deviceData.healthConnect && !healthConnectBackupRepository.hasBridgeAccess()) {
                throw IllegalStateException(context.getString(R.string.error_privileged_access_required))
            }

            if (request.deviceData.androidSettings &&
                !request.deviceData.selectAllSettingsCategories &&
                request.deviceData.selectedSettingsCategoryKeys.isEmpty()
            ) {
                throw IllegalStateException(context.getString(R.string.restore_error_android_settings_none_selected))
            }

            if ((request.deviceData.androidSettings || request.deviceData.wifiNetworks) &&
                !androidSettingsBackupRepository.hasBridgeAccess()
            ) {
                throw IllegalStateException(context.getString(R.string.error_privileged_access_required))
            }

            val currentSnapshot = findSnapshot(request)
                ?: throw IllegalStateException(context.getString(R.string.error_snapshot_not_found))

            operationLockManager.acquire(selectedRepository.backendType)
            operationLockAcquired = true

            if (selectedRepository.backendType == RepositoryBackendType.SFTP && !repositoriesRepository.hasSftpCredentials(request.repositoryKey)) {
                throw IllegalStateException(context.getString(R.string.error_sftp_password_not_found_for_repository))
            }

            if (
                selectedRepository.backendType == RepositoryBackendType.REST &&
                selectedRepository.restAuthRequired &&
                !repositoriesRepository.hasRestCredentials(request.repositoryKey)
            ) {
                throw IllegalStateException(context.getString(R.string.error_rest_credentials_not_found_for_repository))
            }

            if (
                selectedRepository.backendType == RepositoryBackendType.S3 &&
                selectedRepository.s3AuthRequired &&
                !repositoriesRepository.hasS3Credentials(request.repositoryKey)
            ) {
                throw IllegalStateException(context.getString(R.string.error_s3_credentials_not_found_for_repository))
            }

            val password = repositoriesRepository.getRepositoryPassword(request.repositoryKey)
                ?: throw IllegalStateException(context.getString(R.string.restore_error_password_not_found))

            passwordFile = File.createTempFile("restic-pass", ".tmp", context.cacheDir)
            passwordFile.writeText(password)

            tempRestoreDir = File(context.cacheDir, "restic-restore-${System.currentTimeMillis()}").also { it.mkdirs() }

            val pathsToRestore = generatePathsToRestore(selectedAppPackages, currentSnapshot, request.restoreTypes, request.appRestoreTypes).toMutableList()
            pathsToRestore.addAll(request.selectedCustomDirectories)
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
            val contactsBackupPath = if (request.deviceData.contacts) {
                metadata?.deviceData?.contacts?.path ?: resolveDeviceDataPathFromSnapshot(
                    snapshotPaths = getSnapshotPaths(),
                    relativeStagingPath = ContactsBackupRepository.CONTACTS_RELATIVE_STAGING_PATH,
                    fileName = ContactsBackupRepository.CONTACTS_FILE_NAME
                )
            } else {
                null
            }
            if (contactsBackupPath != null) {
                pathsToRestore.add(contactsBackupPath)
            }
            val callLogsBackupPath = if (request.deviceData.callLogs) {
                metadata?.deviceData?.callLogs?.path ?: resolveDeviceDataPathFromSnapshot(
                    snapshotPaths = getSnapshotPaths(),
                    relativeStagingPath = CallLogsBackupRepository.CALL_LOGS_RELATIVE_STAGING_PATH,
                    fileName = CallLogsBackupRepository.CALL_LOGS_FILE_NAME
                )
            } else {
                null
            }
            if (callLogsBackupPath != null) {
                pathsToRestore.add(callLogsBackupPath)
            }
            val calendarBackupPath = if (request.deviceData.calendar) {
                metadata?.deviceData?.calendar?.path ?: resolveDeviceDataPathFromSnapshot(
                    snapshotPaths = getSnapshotPaths(),
                    relativeStagingPath = CalendarBackupRepository.CALENDAR_RELATIVE_STAGING_PATH,
                    fileName = CalendarBackupRepository.CALENDAR_FILE_NAME
                )
            } else {
                null
            }
            if (calendarBackupPath != null) {
                pathsToRestore.add(calendarBackupPath)
            }
            val healthConnectBackupPath = if (request.deviceData.healthConnect) {
                metadata?.deviceData?.healthConnect?.path ?: resolveDeviceDataPathFromSnapshot(
                    snapshotPaths = getSnapshotPaths(),
                    relativeStagingPath = HealthConnectBackupRepository.HEALTH_CONNECT_RELATIVE_STAGING_PATH,
                    fileName = HealthConnectBackupRepository.HEALTH_CONNECT_MANIFEST_FILE_NAME
                )
            } else {
                null
            }
            if (healthConnectBackupPath != null) {
                pathsToRestore.add(healthConnectBackupPath)
            }
            val androidSettingsBackupPath = if (request.deviceData.androidSettings) {
                metadata?.deviceData?.androidSettings?.path ?: resolveDeviceDataPathFromSnapshot(
                    snapshotPaths = getSnapshotPaths(),
                    relativeStagingPath = AndroidSettingsBackupRepository.SETTINGS_RELATIVE_STAGING_PATH,
                    fileName = AndroidSettingsBackupRepository.SETTINGS_FILE_NAME
                )
            } else {
                null
            }
            if (androidSettingsBackupPath != null) {
                pathsToRestore.add(androidSettingsBackupPath)
            }
            val wifiNetworksBackupPath = if (request.deviceData.wifiNetworks) {
                metadata?.deviceData?.wifiNetworks?.path ?: resolveDeviceDataPathFromSnapshot(
                    snapshotPaths = getSnapshotPaths(),
                    relativeStagingPath = WifiNetworksBackupRepository.WIFI_NETWORKS_RELATIVE_STAGING_PATH,
                    fileName = WifiNetworksBackupRepository.WIFI_NETWORKS_FILE_NAME
                )
            } else {
                null
            }
            if (wifiNetworksBackupPath != null) {
                pathsToRestore.add(wifiNetworksBackupPath)
            }

            if (pathsToRestore.isEmpty() && !metadataRestoreSelected) {
                throw IllegalStateException(context.getString(R.string.restore_error_no_files_found))
            }

            val restoreStageTitle = "[${currentStageNum}/${totalStages}] ${stageList[0]}"
            if (pathsToRestore.isNotEmpty()) {
                val includes = pathsToRestore.joinToString(" ") { "--include ${shellQuote(it)}" }
                val commandEnvironment = linkedMapOf(
                    "HOME" to context.filesDir.absolutePath,
                    "TMPDIR" to context.cacheDir.absolutePath
                ).apply {
                    putAll(repositoriesRepository.getExecutionEnvironmentVariables(request.repositoryKey))
                }
                val envPrefix = buildShellEnvironmentPrefix(commandEnvironment)
                val resticOptionFlags = buildResticOptionFlags(
                    repositoriesRepository.getExecutionResticOptions(request.repositoryKey)
                )

                val command = buildString {
                    if (envPrefix.isNotEmpty()) append(envPrefix).append(' ')
                    append("RESTIC_PASSWORD_FILE=").append(shellQuote(passwordFile.absolutePath)).append(' ')
                    append("RESTIC_CACHE_DIR=").append(shellQuote(File(context.cacheDir, if (com.topjohnwu.superuser.Shell.getShell().isRoot) "restic" else "restic-user").absolutePath)).append(' ')
                    append(shellQuote(resticPath)).append(' ')
                    append("--retry-lock 5s ")
                    if (resticOptionFlags.isNotEmpty()) append(resticOptionFlags).append(' ')
                    append("-r ")
                    append(shellQuote(selectedRepoPath)).append(' ')
                    append("restore ").append(shellQuote(currentSnapshot.id)).append(" --target ")
                    append(shellQuote(tempRestoreDir.absolutePath)).append(' ')
                    append("--exclude-xattr 'security.selinux' ")
                    append(includes)
                    append(" --json")
                }

                val stdoutCallback = object : CallbackList<String>() {
                    override fun onAddElement(line: String) {
                        ResticOutputParser.parse(line, context)?.let { progressUpdate ->
                            val elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                            val newProgress = if (progressUpdate.isFinished) {
                                progressState.copy(
                                    isFinished = false,
                                    stageTitle = restoreStageTitle,
                                    stagePercentage = 1f,
                                    overallPercentage = currentStageNum.toFloat() / totalStages.toFloat(),
                                    isStageIndeterminate = false,
                                    isOverallIndeterminate = false,
                                    elapsedTime = elapsedTime,
                                    finalSummary = ""
                                )
                            } else {
                                progressUpdate.copy(
                                    stageTitle = restoreStageTitle,
                                    overallPercentage = ((currentStageNum - 1) + progressUpdate.stagePercentage) / totalStages.toFloat(),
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

                if (!restoreResult.isSuccess) {
                    val errorOutput = stderr.joinToString("\n")
                    throw IllegalStateException(if (errorOutput.isEmpty()) context.getString(R.string.restore_error_command_failed) else errorOutput)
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
                        filesProcessed = index + 1,
                        totalFiles = selectedAppPackages.size + request.selectedCustomDirectories.size,
                        isFinished = false,
                        elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                    )
                    onProgress(progressState)

                    val appRestoreTypes = effectiveRestoreTypes[packageName] ?: request.restoreTypes
                    val appMeta = metadata?.apps?.get(packageName)

                    if (appRestoreTypes.apk) {
                        throwIfCancelled()
                        val originalApkPath = pathsToRestore.find { it.startsWith("/data/app/") && it.contains("/$packageName-") }
                        val restoredContentDir = originalApkPath?.let { File(tempRestoreDir, it.drop(1)) }
                        val apkFiles = restoredContentDir?.walk()?.filter { it.isFile && it.extension == "apk" }?.toList() ?: emptyList()

                        if (apkFiles.isNotEmpty()) {
                            val targetUserId = getCurrentUserId()
                            val installCreateCommands = buildInstallCreateCommands(
                                targetUserId = targetUserId,
                                allowDowngrade = request.allowDowngrade,
                                restoreInstallSource = request.restoreInstallSource,
                                installerPackageName = appMeta?.installerPackageName,
                                packageSource = appMeta?.packageSource
                            )
                            val sessionId = createInstallSession(
                                commands = installCreateCommands,
                                packageName = packageName
                            )

                            if (sessionId != null) {
                                var allWritesSucceeded = true
                                apkFiles.forEachIndexed { splitIndex, apkFile ->
                                    val writeCmd = "pm install-write -S ${apkFile.length()} $sessionId ${shellQuote("${splitIndex}_${apkFile.name}")} ${shellQuote(apkFile.absolutePath)}"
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
                        } else {
                            appProcessSuccess = false
                            failureDetails.add(context.getString(R.string.restore_failure_no_apk_files, appName))
                        }
                    }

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
                    val ssaidToRestore = if (appRestoreTypes.ssaid) {
                        appMeta?.ssaid?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }

                    if (permissionsToRestore.isNotEmpty() || specialAccessToRestore != null || accessibilityToRestore.isNotEmpty() || ssaidToRestore != null) {
                        val specialPermissionsManager = if (specialAccessToRestore != null || accessibilityToRestore.isNotEmpty()) {
                            SpecialPermissionsManager(context)
                        } else {
                            null
                        }
                        val currentUserId = getCurrentUserId()
                        val installed = isPackageInstalled(packageName)

                        if (!restoreMetadataGrant(
                                installed = installed,
                                appName = appName,
                                shouldRestore = permissionsToRestore.isNotEmpty(),
                                notInstalledResId = R.string.restore_failure_permissions_app_not_installed,
                                partialFailureResId = R.string.restore_failure_permissions_partial,
                                failureDetails = failureDetails
                            ) {
                                restoreGrantedRuntimePermissions(packageName, permissionsToRestore)
                            }
                        ) {
                            appProcessSuccess = false
                        }

                        if (!restoreMetadataGrant(
                                installed = installed,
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
                                installed = installed,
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

                        if (ssaidToRestore != null) {
                            if (!installed) {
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
                        !appRestoreTypes.accessibility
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
            } else {
                successes = selectedAppPackages.size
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
                        totalFiles = selectedAppPackages.size + request.selectedCustomDirectories.size,
                        isFinished = false,
                        elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                    )
                    onProgress(progressState)
                    
                    // sourcePath is tempRestoreDir + path (since path is absolute e.g. /sdcard/X3, it will be tempRestoreDir/sdcard/X3)
                    val sourcePath = File(tempRestoreDir, path.drop(1)).absolutePath
                    val targetPath = io.github.hddq.restoid.util.StorageUtils.resolvePathForShell(path)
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
                            failureDetails.add(context.getString(R.string.restore_failure_custom_directory, path))
                        } else {
                            if (Shell.getShell().isRoot && (targetPath.startsWith("/storage/") || targetPath.startsWith("/sdcard/"))) {
                                val ownerResult = Shell.cmd("stat -c '%u:%g' ${shellQuote(parent?.absolutePath ?: "/sdcard")}").exec()
                                val owner = ownerResult.out.firstOrNull()?.trim()
                                if (owner != null && owner.isNotEmpty()) {
                                    Shell.cmd("chown -R $owner ${shellQuote(targetPath)}").exec()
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

                if (request.deviceData.contacts) {
                    val contactsSourceDir = contactsBackupPath
                        ?.let { File(tempRestoreDir, it.trimStart('/')) }
                        ?.takeIf { File(it, ContactsBackupRepository.CONTACTS_FILE_NAME).exists() }
                        ?: tempRestoreDir.walkTopDown().firstOrNull {
                            it.isFile && it.name == ContactsBackupRepository.CONTACTS_FILE_NAME
                        }?.parentFile

                    if (contactsSourceDir != null && File(contactsSourceDir, ContactsBackupRepository.CONTACTS_FILE_NAME).exists()) {
                        val importResult = contactsBackupRepository.importContacts(
                            inputDir = contactsSourceDir,
                            selectAllContactAccounts = request.deviceData.selectAllContactAccounts,
                            selectedContactAccountKeys = request.deviceData.selectedContactAccountKeys,
                            shouldStop = shouldStop,
                            onContactProcessed = { processed, total, displayName ->
                                val itemFraction = if (total > 0) processed.toFloat() / total.toFloat() else 1f
                                val stageFraction = (completedDeviceDataItems + itemFraction) / totalDeviceDataItems.toFloat()
                                progressState = progressState.copy(
                                    stageTitle = processingStageTitle,
                                    stagePercentage = stageFraction,
                                    overallPercentage = (deviceDataStageIndex + stageFraction) / totalStages.toFloat(),
                                    isStageIndeterminate = total == 0,
                                    isOverallIndeterminate = false,
                                    currentFile = displayName ?: context.getString(R.string.device_data_contacts),
                                    filesProcessed = successes + 1,
                                    totalFiles = totalRestoreItems,
                                    isFinished = false,
                                    elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                                )
                                onProgress(progressState)
                            }
                        )
                        throwIfCancelled()
                        if (importResult.unmatchedSelection) {
                            failures++
                            failureDetails.add(context.getString(R.string.restore_failure_contacts_selection_not_found))
                        } else if (importResult.failedCount == 0 && importResult.failedGroupCount == 0 && importResult.failedPhotoCount == 0) {
                            successes++
                        } else {
                            failures++
                            if (importResult.failedCount > 0) {
                                failureDetails.add(context.getString(R.string.restore_failure_contacts, importResult.failedCount))
                            }
                            if (importResult.failedGroupCount > 0) {
                                failureDetails.add(context.getString(R.string.restore_failure_contact_groups, importResult.failedGroupCount))
                            }
                            if (importResult.failedPhotoCount > 0) {
                                failureDetails.add(context.getString(R.string.restore_failure_contact_photos, importResult.failedPhotoCount))
                            }
                        }
                    } else {
                        failures++
                        failureDetails.add(context.getString(R.string.restore_failure_contacts_missing))
                    }
                    completedDeviceDataItems++
                }

                if (request.deviceData.callLogs) {
                    throwIfCancelled()
                    val callLogsSourceDir = callLogsBackupPath
                        ?.let { File(tempRestoreDir, it.trimStart('/')) }
                        ?.takeIf { File(it, CallLogsBackupRepository.CALL_LOGS_FILE_NAME).exists() }
                        ?: tempRestoreDir.walkTopDown().firstOrNull {
                            it.isFile && it.name == CallLogsBackupRepository.CALL_LOGS_FILE_NAME
                        }?.parentFile

                    if (callLogsSourceDir != null && File(callLogsSourceDir, CallLogsBackupRepository.CALL_LOGS_FILE_NAME).exists()) {
                        val importResult = callLogsBackupRepository.importCallLogs(
                            inputDir = callLogsSourceDir,
                            shouldStop = shouldStop,
                            onCallLogProcessed = { processed, total, label ->
                                val itemFraction = if (total > 0) processed.toFloat() / total.toFloat() else 1f
                                val stageFraction = (completedDeviceDataItems + itemFraction) / totalDeviceDataItems.toFloat()
                                progressState = progressState.copy(
                                    stageTitle = processingStageTitle,
                                    stagePercentage = stageFraction,
                                    overallPercentage = (deviceDataStageIndex + stageFraction) / totalStages.toFloat(),
                                    isStageIndeterminate = total == 0,
                                    isOverallIndeterminate = false,
                                    currentFile = label ?: context.getString(R.string.device_data_call_logs),
                                    filesProcessed = successes + 1,
                                    totalFiles = totalRestoreItems,
                                    isFinished = false,
                                    elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                                )
                                onProgress(progressState)
                            }
                        )
                        throwIfCancelled()
                        if (importResult.failedCount == 0) {
                            successes++
                        } else {
                            failures++
                            failureDetails.add(context.getString(R.string.restore_failure_call_logs, importResult.failedCount))
                        }
                    } else {
                        failures++
                        failureDetails.add(context.getString(R.string.restore_failure_call_logs_missing))
                    }
                    completedDeviceDataItems++
                }

                if (request.deviceData.calendar) {
                    throwIfCancelled()
                    val calendarSourceDir = calendarBackupPath
                        ?.let { File(tempRestoreDir, it.trimStart('/')) }
                        ?.takeIf { File(it, CalendarBackupRepository.CALENDAR_FILE_NAME).exists() }
                        ?: tempRestoreDir.walkTopDown().firstOrNull {
                            it.isFile && it.name == CalendarBackupRepository.CALENDAR_FILE_NAME
                        }?.parentFile

                    if (calendarSourceDir != null && File(calendarSourceDir, CalendarBackupRepository.CALENDAR_FILE_NAME).exists()) {
                        val importResult = calendarBackupRepository.importCalendars(
                            inputDir = calendarSourceDir,
                            selectAllCalendars = request.deviceData.selectAllCalendars,
                            selectedCalendarKeys = request.deviceData.selectedCalendarKeys,
                            shouldStop = shouldStop,
                            onEventProcessed = { processed, total, label ->
                                val itemFraction = if (total > 0) processed.toFloat() / total.toFloat() else 1f
                                val stageFraction = (completedDeviceDataItems + itemFraction) / totalDeviceDataItems.toFloat()
                                progressState = progressState.copy(
                                    stageTitle = processingStageTitle,
                                    stagePercentage = stageFraction,
                                    overallPercentage = (deviceDataStageIndex + stageFraction) / totalStages.toFloat(),
                                    isStageIndeterminate = total == 0,
                                    isOverallIndeterminate = false,
                                    currentFile = label ?: context.getString(R.string.device_data_calendar),
                                    filesProcessed = successes + 1,
                                    totalFiles = totalRestoreItems,
                                    isFinished = false,
                                    elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                                )
                                onProgress(progressState)
                            }
                        )
                        throwIfCancelled()
                        if (importResult.unmatchedSelection) {
                            failures++
                            failureDetails.add(context.getString(R.string.restore_failure_calendar_selection_not_found))
                        } else if (importResult.failedCount == 0) {
                            successes++
                        } else {
                            failures++
                            failureDetails.add(context.getString(R.string.restore_failure_calendar, importResult.failedCount))
                        }
                    } else {
                        failures++
                        failureDetails.add(context.getString(R.string.restore_failure_calendar_missing))
                    }
                    completedDeviceDataItems++
                }

                if (request.deviceData.healthConnect) {
                    throwIfCancelled()
                    val hcSourceDir = healthConnectBackupPath
                        ?.let { File(tempRestoreDir, it.trimStart('/')) }
                        ?.takeIf { File(it, HealthConnectBackupRepository.HEALTH_CONNECT_MANIFEST_FILE_NAME).exists() }
                        ?: tempRestoreDir.walkTopDown().firstOrNull {
                            it.isFile && it.name == HealthConnectBackupRepository.HEALTH_CONNECT_MANIFEST_FILE_NAME
                        }?.parentFile

                    if (hcSourceDir != null && File(hcSourceDir, HealthConnectBackupRepository.HEALTH_CONNECT_MANIFEST_FILE_NAME).exists()) {
                        val stageFraction = completedDeviceDataItems.toFloat() / totalDeviceDataItems.toFloat()
                        progressState = progressState.copy(
                            stageTitle = processingStageTitle,
                            stagePercentage = stageFraction,
                            overallPercentage = (deviceDataStageIndex + stageFraction) / totalStages.toFloat(),
                            isStageIndeterminate = true,
                            isOverallIndeterminate = false,
                            currentFile = context.getString(R.string.device_data_health_connect),
                            filesProcessed = successes + 1,
                            totalFiles = totalRestoreItems,
                            isFinished = false,
                            elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                        )
                        onProgress(progressState)

                        val importResult = healthConnectBackupRepository.importHealthConnect(
                            inputDir = hcSourceDir,
                            shouldStop = shouldStop
                        )
                        throwIfCancelled()
                        if (importResult.failedCount == 0) {
                            successes++
                        } else {
                            failures++
                            failureDetails.add(context.getString(R.string.restore_failure_health_connect, importResult.failedCount))
                        }
                    } else {
                        failures++
                        failureDetails.add(context.getString(R.string.restore_failure_health_connect_missing))
                    }
                    completedDeviceDataItems++
                }

                if (request.deviceData.androidSettings) {
                    throwIfCancelled()
                    val settingsSourceDir = androidSettingsBackupPath
                        ?.let { File(tempRestoreDir, it.trimStart('/')) }
                        ?.takeIf { File(it, AndroidSettingsBackupRepository.SETTINGS_FILE_NAME).exists() }

                    if (settingsSourceDir != null) {
                        val stageFraction = completedDeviceDataItems.toFloat() / totalDeviceDataItems.toFloat()
                        progressState = progressState.copy(
                            stageTitle = processingStageTitle,
                            stagePercentage = stageFraction,
                            overallPercentage = (deviceDataStageIndex + stageFraction) / totalStages.toFloat(),
                            isStageIndeterminate = true,
                            isOverallIndeterminate = false,
                            currentFile = context.getString(R.string.device_data_android_settings),
                            filesProcessed = successes + 1,
                            totalFiles = totalRestoreItems,
                            isFinished = false,
                            elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                        )
                        onProgress(progressState)

                        val importResult = androidSettingsBackupRepository.importSettings(
                            inputDir = settingsSourceDir,
                            selectAllCategories = request.deviceData.selectAllSettingsCategories,
                            selectedCategoryKeys = request.deviceData.selectedSettingsCategoryKeys,
                            shouldStop = shouldStop
                        )
                        throwIfCancelled()
                        if (importResult.failedCount == 0) {
                            successes++
                        } else {
                            failures++
                            failureDetails.add(context.getString(R.string.restore_failure_android_settings, importResult.failedCount))
                        }
                    } else {
                        failures++
                        failureDetails.add(context.getString(R.string.restore_failure_android_settings_missing))
                    }
                    completedDeviceDataItems++
                }

                if (request.deviceData.wifiNetworks) {
                    throwIfCancelled()
                    val wifiSourceDir = wifiNetworksBackupPath
                        ?.let { File(tempRestoreDir, it.trimStart('/')) }
                        ?.takeIf { File(it, WifiNetworksBackupRepository.WIFI_NETWORKS_FILE_NAME).exists() }

                    if (wifiSourceDir != null) {
                        val stageFraction = completedDeviceDataItems.toFloat() / totalDeviceDataItems.toFloat()
                        progressState = progressState.copy(
                            stageTitle = processingStageTitle,
                            stagePercentage = stageFraction,
                            overallPercentage = (deviceDataStageIndex + stageFraction) / totalStages.toFloat(),
                            isStageIndeterminate = true,
                            isOverallIndeterminate = false,
                            currentFile = context.getString(R.string.device_data_wifi_networks),
                            filesProcessed = successes + 1,
                            totalFiles = totalRestoreItems,
                            isFinished = false,
                            elapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
                        )
                        onProgress(progressState)

                        val importResult = wifiNetworksBackupRepository.importWifiNetworks(
                            inputDir = wifiSourceDir,
                            shouldStop = shouldStop
                        )
                        throwIfCancelled()
                        if (importResult.failedCount == 0) {
                            successes++
                        } else {
                            failures++
                            failureDetails.add(context.getString(R.string.restore_failure_wifi_networks, importResult.failedCount))
                        }
                    } else {
                        failures++
                        failureDetails.add(context.getString(R.string.restore_failure_wifi_networks_missing))
                    }
                    completedDeviceDataItems++
                }
            }

            // Patch settings_ssaid.xml once at the very end (after all installs, custom dirs, and
            // device data) so final UIDs exist and the window before reboot is as narrow as possible.
            if (pendingSsaidRestores.isNotEmpty()) {
                throwIfCancelled()
                val ssaidResult = SsaidManager(context).restoreSsaids(getCurrentUserId(), pendingSsaidRestores)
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

            tempRestoreDir.let { dir -> Shell.cmd("rm -rf ${shellQuote(dir.absolutePath)}").exec() }
            progressState = progressState.copy(stagePercentage = 1f, overallPercentage = 1f)
            onProgress(progressState)
            throwIfCancelled()

            val finalElapsedTime = (SystemClock.elapsedRealtime() - startTime) / 1000
            val summary = buildString {
                append(context.getString(R.string.restore_summary_finished_in, formatElapsedTime(finalElapsedTime)))
                append(
                    context.resources.getQuantityString(
                        R.plurals.restore_summary_processed_items,
                        successes,
                        successes
                    )
                )
                if (failures > 0) {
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
            val errorMessage = context.getString(R.string.error_fatal_with_message, e.message ?: "")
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
            passwordFile?.delete()
            tempRestoreDir?.let { dir -> Shell.cmd("rm -rf ${shellQuote(dir.absolutePath)}").exec() }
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
    private fun getCurrentUserId(): Int {
        return try {
            UserHandle::class.java.getMethod("myUserId").invoke(null) as Int
        } catch (_: Exception) {
            android.os.Process.myUid() / 100000
        }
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
                snapshot.paths.find { it.startsWith("/data/app/") && it.contains("/$pkg-") }?.let { paths.add(it) }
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

    private fun moveRestoredDataAndFixPerms(
        packageName: String,
        tempRestoreDir: File,
        types: RestoreTypeSelection
    ): Boolean {
        var allSucceeded = true

        val currentUserId = getCurrentUserId()
        val targetDestination = ceDataPath(currentUserId, packageName)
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
                dataMappings.add(it to deDataPath(currentUserId, packageName))
            }
        }
        if (types.externalData) {
            findRestoredExternalPackageDir(tempRestoreDir, "data", packageName)?.let {
                dataMappings.add(it to externalDataPath(currentUserId, packageName))
            }
        }
        if (types.obb) {
            findRestoredExternalPackageDir(tempRestoreDir, "obb", packageName)?.let {
                dataMappings.add(it to obbPath(currentUserId, packageName))
            }
        }
        if (types.media) {
            findRestoredExternalPackageDir(tempRestoreDir, "media", packageName)?.let {
                dataMappings.add(it to mediaPath(currentUserId, packageName))
            }
        }

        Shell.cmd("am force-stop --user $currentUserId ${shellQuote(packageName)}").exec()
        if (dataMappings.any { (_, destination) -> destination.startsWith("/data/user/") || destination.startsWith("/data/user_de/") }) {
            val clearPackageResult = Shell.cmd("pm clear --user $currentUserId ${shellQuote(packageName)}").exec()
            if (!clearPackageResult.isSuccess) {
                allSucceeded = false
                Log.w("RestoreOperationRunner", "Failed to clear package data before restoring $packageName")
            }
        }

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
                    "find ${shellQuote(destination)} -mindepth 1 -maxdepth 1 -exec rm -rf '{}' '+'"
                ).exec()
                if (!clearResult.isSuccess) {
                    allSucceeded = false
                    continue
                }

                val copyResult = Shell.cmd(
                    "find ${shellQuote(source.absolutePath)} -mindepth 1 -maxdepth 1 -exec cp -a '{}' ${shellQuote(destination)} ';'"
                ).exec()
                if (!copyResult.isSuccess) {
                    allSucceeded = false
                    continue
                }

                if (isPrivateAppData) {
                    val chownResult = Shell.cmd("chown -R $owner ${shellQuote(destination)}").exec()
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

                val relabelCommand = if (isPrivateAppData && destinationContext != null) {
                    "chcon -h -R ${shellQuote(destinationContext)} ${shellQuote(destination)}"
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
        return allSucceeded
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

    private fun restoreMetadataGrant(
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

    private fun restoreGrantedRuntimePermissions(packageName: String, permissions: List<String>): List<String> {
        if (permissions.isEmpty()) return emptyList()

        val failures = mutableListOf<String>()
        val currentUserId = getCurrentUserId()
        permissions.forEach { permission ->
            val result = Shell.cmd("pm grant --user $currentUserId ${shellQuote(packageName)} ${shellQuote(permission)}").exec()
            if (!result.isSuccess) {
                val output = (result.err + result.out).joinToString(" ").trim()
                failures.add(if (output.isBlank()) permission else "$permission ($output)")
            }
        }
        return failures
    }

    private fun isPackageInstalled(packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(
                    packageName,
                    0
                )
            }
            true
        } catch (_: Exception) {
            false
        }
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
    if (!restoreInstallSource) {
        return listOf(baseCommand)
    }

    val installer = installerPackageName?.trim()?.takeIf { it.isNotEmpty() }
    val validPackageSource = packageSource?.takeIf { sdkInt >= Build.VERSION_CODES.TIRAMISU && it > 0 }

    return buildList {
        if (installer != null && validPackageSource != null) {
            add("$baseCommand -i ${shellQuote(installer)} --package-source $validPackageSource")
            add("$baseCommand -i ${shellQuote(installer)}")
        } else if (installer != null) {
            add("$baseCommand -i ${shellQuote(installer)}")
        } else if (validPackageSource != null) {
            add("$baseCommand --package-source $validPackageSource")
        }
        add(baseCommand)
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
