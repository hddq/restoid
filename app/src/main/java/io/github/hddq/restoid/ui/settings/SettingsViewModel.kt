package io.github.hddq.restoid.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hddq.restoid.data.*
import io.github.hddq.restoid.R
import io.github.hddq.restoid.util.SftpRepositorySpec
import io.github.hddq.restoid.util.isValidEnvironmentVariableName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SftpAuthMethod { PASSWORD, KEY }

data class AddRepoUiState(
    val editingRepositoryKey: String? = null,
    val backendType: RepositoryBackendType = RepositoryBackendType.LOCAL,
    val path: String = "",
    val pathsByBackend: Map<RepositoryBackendType, String> = emptyMap(),
    val password: String = "",
    val sftpHost: String = "",
    val sftpPort: String = "",
    val sftpUsername: String = "",
    val sftpPath: String = "",
    val sftpPassword: String = "",
    val sftpKey: String = "",
    val sftpKeyPassphrase: String = "",
    val sftpAuthMethod: SftpAuthMethod = SftpAuthMethod.PASSWORD,
    val s3AccessKeyId: String = "",
    val s3SecretAccessKey: String = "",
    val restUsername: String = "",
    val restPassword: String = "",
    val sftpServerTrustInfo: SftpServerTrustInfo? = null,
    val confirmInitializePath: String? = null,
    val environmentVariablesRaw: String = "",
    val savePassword: Boolean = true,
    val savePasswordModified: Boolean = false,
    val showDialog: Boolean = false,
    val state: AddRepositoryState = AddRepositoryState.Idle
) {
    val isEditing: Boolean get() = editingRepositoryKey != null
}

enum class ChangePasswordState { Idle, InProgress, Success, Error }

data class MetadataRestoreSheetState(
    val repositoryKey: String,
    val repositoryName: String,
    val snapshots: List<SnapshotInfo> = emptyList(),
    internal val allSnapshots: List<SnapshotInfo> = emptyList(),
    val selectedSnapshotId: String? = null,
    val isLoading: Boolean = true,
    val isRestoring: Boolean = false,
    val error: String? = null
)

data class DeviceDataPermissionsState(
    val contactsGranted: Boolean = false,
    val callLogsGranted: Boolean = false,
    val smsGranted: Boolean = false,
    val calendarGranted: Boolean = false
)

data class ExportConfigSheetState(
    val includeRepositories: Boolean = true,
    val includeSecrets: Boolean = true,
    val includeRcloneConfig: Boolean = true,
    val includeOptions: Boolean = true,
    val encrypt: Boolean = true,
    val isExporting: Boolean = false,
    val error: String? = null
)

sealed interface ImportConfigSheetState {
    data class NeedsPassphrase(
        val envelope: ConfigBackupEnvelope,
        val isDecrypting: Boolean = false,
        val error: String? = null
    ) : ImportConfigSheetState
    data class Ready(
        val preview: ConfigImportPreview,
        val importRepositories: Boolean,
        val restoreMetadata: Boolean,
        val importRcloneConfig: Boolean,
        val importOptions: Boolean,
        val isImporting: Boolean = false,
        val error: String? = null
    ) : ImportConfigSheetState
}

private data class AddRepositoryInput(
    val editingRepositoryKey: String? = null,
    val path: String,
    val backendType: RepositoryBackendType,
    val password: String,
    val sftpPassword: String,
    val sftpKey: String,
    val sftpKeyPassphrase: String,
    val sftpAuthMethod: SftpAuthMethod,
    val s3AccessKeyId: String,
    val s3SecretAccessKey: String,
    val restUsername: String,
    val restPassword: String,
    val environmentVariables: Map<String, String>,
    val savePassword: Boolean,
    val savePasswordModified: Boolean = false
)

private data class PendingSftpTrustRequest(
    val input: AddRepositoryInput,
    val knownHostEntries: List<String>
)

class SettingsViewModel(
    private val context: android.content.Context,
    private val rootRepository: RootRepository,
    private val shizukuRepository: ShizukuRepository,
    private val resticBinaryManager: ResticBinaryManager, // Injected Manager
    private val resticRepository: ResticRepository,
    private val repositoriesRepository: RepositoriesRepository,
    private val scheduleRepository: ScheduleRepository,
    private val notificationRepository: NotificationRepository,
    private val preferencesRepository: PreferencesRepository,
    private val storagePermissionRepository: StoragePermissionRepository,
    private val localNetworkPermissionRepository: LocalNetworkPermissionRepository,
    private val operationLogRepository: OperationLogRepository? = null,
    private val configBackupManager: ConfigBackupManager? = null
) : ViewModel() {

    val hasRoot = rootRepository.hasRoot
    val shizukuAccessState = shizukuRepository.accessState
    val resticState = resticBinaryManager.resticState
    val rcloneState = resticBinaryManager.rcloneState

    val repositories = repositoriesRepository.repositories
    val selectedRepository = repositoriesRepository.selectedRepository
    val notificationPermissionState = notificationRepository.permissionState
    val storagePermissionState = storagePermissionRepository.permissionState
    val hasStorageAccess: StateFlow<Boolean> = combine(hasRoot, storagePermissionState) { root, storage ->
        root || storage == StoragePermissionState.Granted
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = hasRoot.value || storagePermissionRepository.hasStoragePermission()
    )
    val localNetworkPermissionState = localNetworkPermissionRepository.permissionState

    fun updateLocalNetworkPermissionStatus() {
        localNetworkPermissionRepository.checkPermissionStatus()
    }

    private val _addRepoUiState = MutableStateFlow(AddRepoUiState())
    val addRepoUiState = _addRepoUiState.asStateFlow()

    private val _showMetadataWarning = MutableStateFlow<String?>(null)
    val showMetadataWarning = _showMetadataWarning.asStateFlow()

    private val _metadataRestoreSuccess = MutableStateFlow<String?>(null)
    val metadataRestoreSuccess = _metadataRestoreSuccess.asStateFlow()

    private val _metadataRestoreSheetState = MutableStateFlow<MetadataRestoreSheetState?>(null)
    val metadataRestoreSheetState = _metadataRestoreSheetState.asStateFlow()

    private val _exportConfigSheetState = MutableStateFlow<ExportConfigSheetState?>(null)
    val exportConfigSheetState = _exportConfigSheetState.asStateFlow()

    private val _importConfigSheetState = MutableStateFlow<ImportConfigSheetState?>(null)
    val importConfigSheetState = _importConfigSheetState.asStateFlow()

    private val _configTransferMessage = MutableStateFlow<String?>(null)
    val configTransferMessage = _configTransferMessage.asStateFlow()

    private var metadataLoadJob: Job? = null
    private var inspectImportJob: Job? = null

    fun consumeConfigTransferMessage() {
        _configTransferMessage.value = null
    }

    fun openExportConfigSheet() {
        if (_exportConfigSheetState.value != null) return
        val hasRepos = repositories.value.isNotEmpty()
        val hasRclone = hasRcloneConfig.value
        _exportConfigSheetState.value = ExportConfigSheetState(
            includeRepositories = hasRepos,
            includeSecrets = true,
            includeRcloneConfig = hasRclone,
            includeOptions = true,
            encrypt = true
        )
    }

    fun dismissExportConfigSheet() {
        if (_exportConfigSheetState.value?.isExporting == true) return
        _exportConfigSheetState.value = null
    }

    fun updateExportConfigSheet(transform: (ExportConfigSheetState) -> ExportConfigSheetState) {
        _exportConfigSheetState.update { current ->
            if (current == null || current.isExporting) current else transform(current).copy(error = null)
        }
    }

    fun exportConfigToUri(uri: Uri, passphrase: String?) {
        val manager = configBackupManager ?: return
        val current = _exportConfigSheetState.value ?: return
        if (current.isExporting) return

        val selection = ConfigExportSelection(
            includeRepositories = current.includeRepositories,
            includeSecrets = current.includeRepositories && current.includeSecrets,
            includeRcloneConfig = current.includeRcloneConfig,
            includeOptions = current.includeOptions
        )
        if (!selection.hasAnySelection) return

        _exportConfigSheetState.value = current.copy(isExporting = true, error = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = manager.buildExportJson(
                        selection = selection,
                        passphrase = if (current.encrypt) passphrase else null
                    )
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: throw IllegalStateException("Unable to open destination file")
                }
            }
            if (result.isSuccess) {
                _exportConfigSheetState.value = null
                _configTransferMessage.value = context.getString(R.string.config_export_success)
            } else {
                val message = result.exceptionOrNull()?.localizedMessage.orEmpty()
                _exportConfigSheetState.update { state ->
                    state?.copy(
                        isExporting = false,
                        error = context.getString(R.string.config_export_failed, message)
                    )
                }
            }
        }
    }

    fun inspectConfigImportUri(uri: Uri) {
        val manager = configBackupManager ?: return
        inspectImportJob?.cancel()
        inspectImportJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val rawBytes = context.contentResolver.openInputStream(uri)?.use { input ->
                        val maxBytes = 16 * 1024 * 1024
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = input.read(buf)
                            if (read == -1) break
                            total += read
                            if (total > maxBytes) {
                                throw InvalidBackupFileException("File is too large")
                            }
                            out.write(buf, 0, read)
                        }
                        out.toByteArray()
                    } ?: throw IllegalStateException("Unable to read file")
                    val rawText = String(rawBytes, Charsets.UTF_8)
                    when (val parsed = ConfigBackupCodec.parse(rawText)) {
                        is ParsedBackupFile.Encrypted -> ImportConfigSheetState.NeedsPassphrase(parsed.envelope)
                        is ParsedBackupFile.Plaintext -> {
                            val preview = manager.inspectPreview(parsed.payload)
                            buildReadyImportState(preview)
                        }
                    }
                }
            }
            ensureActive()
            result.onSuccess { nextState ->
                if (nextState is ImportConfigSheetState.Ready &&
                    nextState.preview.repositoryCount == 0 &&
                    !nextState.preview.hasRcloneConfig &&
                    !nextState.preview.hasOptions
                ) {
                    _importConfigSheetState.value = null
                    _configTransferMessage.value = context.getString(R.string.config_import_empty_file)
                } else {
                    _importConfigSheetState.value = nextState
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                _importConfigSheetState.value = null
                _configTransferMessage.value = when (error) {
                    is InvalidBackupFileException -> context.getString(R.string.config_import_invalid_file)
                    else -> context.getString(R.string.config_import_read_failed)
                }
            }
        }
    }

    fun decryptPendingConfigImport(passphrase: String) {
        val manager = configBackupManager ?: return
        val current = _importConfigSheetState.value as? ImportConfigSheetState.NeedsPassphrase ?: return
        if (current.isDecrypting) return

        _importConfigSheetState.value = current.copy(isDecrypting = true, error = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = ConfigBackupCodec.decrypt(current.envelope, passphrase)
                    manager.inspectPreview(payload)
                }
            }
            result.onSuccess { preview ->
                if (preview.repositoryCount == 0 && !preview.hasRcloneConfig && !preview.hasOptions) {
                    _importConfigSheetState.value = null
                    _configTransferMessage.value = context.getString(R.string.config_import_empty_file)
                } else {
                    _importConfigSheetState.value = buildReadyImportState(preview)
                }
            }.onFailure { error ->
                val message = when (error) {
                    is WrongBackupPassphraseException -> context.getString(R.string.config_import_wrong_passphrase)
                    else -> context.getString(R.string.config_import_invalid_file)
                }
                _importConfigSheetState.update { state ->
                    (state as? ImportConfigSheetState.NeedsPassphrase)?.copy(
                        isDecrypting = false,
                        error = message
                    ) ?: state
                }
            }
        }
    }

    fun updateImportConfigSelection(transform: (ImportConfigSheetState.Ready) -> ImportConfigSheetState.Ready) {
        _importConfigSheetState.update { current ->
            val ready = current as? ImportConfigSheetState.Ready ?: return@update current
            if (ready.isImporting) ready else transform(ready).copy(error = null)
        }
    }

    fun confirmConfigImport() {
        val manager = configBackupManager ?: return
        val current = _importConfigSheetState.value as? ImportConfigSheetState.Ready ?: return
        if (current.isImporting) return

        val selection = ConfigImportSelection(
            importRepositories = current.importRepositories && current.preview.repositoryCount > 0,
            importRcloneConfig = current.importRcloneConfig && current.preview.hasRcloneConfig,
            importOptions = current.importOptions && current.preview.hasOptions
        )
        if (!selection.hasAnySelection) return

        _importConfigSheetState.value = current.copy(isImporting = true, error = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val summary = manager.applyImport(current.preview.payload, selection)
                    val (failedMetadataRepos, removedScheduleIds) = if (selection.importRepositories) {
                        val importedRepos = current.preview.payload.repositories.orEmpty()
                        importedRepos.forEach { entry ->
                            resticRepository.clearSnapshots(repositoriesRepository.repositoryKey(entry.repository))
                        }
                        if (current.restoreMetadata && current.preview.hasRestorableRepositories(selection.importRcloneConfig)) {
                            restoreMetadataForImportedRepositories(importedRepos)
                        } else {
                            emptyList<String>() to emptySet<String>()
                        }
                    } else {
                        emptyList<String>() to emptySet<String>()
                    }
                    refreshRcloneStateSync()
                    Triple(summary, failedMetadataRepos, removedScheduleIds)
                }
            }
            if (result.isSuccess) {
                val (_, failedMetadataRepos, removedScheduleIds) = result.getOrThrow()
                _requireAppUnlock.value = preferencesRepository.loadRequireAppUnlock()
                _allowExternalIntents.value = preferencesRepository.loadAllowExternalIntents()
                refreshDeviceHostnameState()
                scheduleRepository.reconcileAllSchedules(removedScheduleIds)
                _importConfigSheetState.value = null
                _configTransferMessage.value = context.getString(R.string.config_import_success)
                if (failedMetadataRepos.isNotEmpty()) {
                    _showMetadataWarning.value = context.getString(
                        R.string.config_import_metadata_warning,
                        failedMetadataRepos.joinToString(", ")
                    )
                }
            } else {
                val message = result.exceptionOrNull()?.localizedMessage.orEmpty()
                _importConfigSheetState.update { state ->
                    (state as? ImportConfigSheetState.Ready)?.copy(
                        isImporting = false,
                        error = context.getString(R.string.config_import_failed, message)
                    ) ?: state
                }
            }
        }
    }

    private suspend fun restoreMetadataForImportedRepositories(
        entries: List<ExportedRepository>
    ): Pair<List<String>, Set<String>> {
        if (entries.isEmpty()) return emptyList<String>() to emptySet()
        val failedNames = mutableListOf<String>()
        val removedScheduleIds = mutableSetOf<String>()
        for (entry in entries) {
            val key = repositoriesRepository.repositoryKey(entry.repository)
            val repo = repositoriesRepository.getRepositoryByKey(key) ?: continue
            if (repositoriesRepository.missingCredential(key, repo) != null) {
                failedNames += repo.name
                continue
            }
            val password = repositoriesRepository.getRepositoryPassword(key)
            if (password == null) {
                failedNames += repo.name
                continue
            }

            if (!resticBinaryManager.isInstalled) {
                failedNames += repo.name
                continue
            }

            val env = repositoriesRepository.getExecutionEnvironmentVariables(key)
            val opts = repositoriesRepository.getExecutionResticOptions(key)
            val repoId = resticRepository.getConfig(repo.path, password, env, opts).getOrNull()?.id?.also { liveId ->
                if (liveId != repo.id) {
                    repositoriesRepository.updateRepositoryId(key, liveId)
                }
            }
            if (repoId.isNullOrBlank()) {
                failedNames += repo.name
                continue
            }

            val previousScheduleIds = scheduleRepository.getSchedules(repoId).orEmpty().mapTo(mutableSetOf()) { it.id }
            val restoreResult = repositoriesRepository.restoreMetadataForRepo(
                repoId = repoId,
                repoPath = repo.path,
                password = password,
                resticRepository = resticRepository,
                environmentVariables = env,
                resticOptions = opts
            )
            if (restoreResult.isFailure) {
                failedNames += repo.name
            } else {
                // An unreadable restored schedules.json must not cancel the previous schedules' jobs.
                val restoredScheduleIds = scheduleRepository.getSchedules(repoId)?.mapTo(mutableSetOf()) { it.id }
                    ?: previousScheduleIds
                removedScheduleIds += previousScheduleIds - restoredScheduleIds
            }
        }
        return failedNames to removedScheduleIds
    }

    fun dismissImportConfigSheet() {
        val current = _importConfigSheetState.value
        val isBusy = when (current) {
            is ImportConfigSheetState.NeedsPassphrase -> current.isDecrypting
            is ImportConfigSheetState.Ready -> current.isImporting
            null -> false
        }
        if (isBusy) return
        _importConfigSheetState.value = null
    }

    private fun buildReadyImportState(preview: ConfigImportPreview): ImportConfigSheetState.Ready {
        val importRclone = preview.hasRcloneConfig
        return ImportConfigSheetState.Ready(
            preview = preview,
            importRepositories = preview.repositoryCount > 0,
            restoreMetadata = preview.repositoryCount > 0 &&
                preview.restorableRepositoryCount(importRclone) == preview.repositoryCount,
            importRcloneConfig = importRclone,
            importOptions = preview.hasOptions
        )
    }

    fun dismissMetadataWarning() {
        _showMetadataWarning.value = null
    }

    fun consumeMetadataRestoreSuccess() {
        _metadataRestoreSuccess.value = null
    }

    private val _changePasswordState = MutableStateFlow(ChangePasswordState.Idle)
    val changePasswordState = _changePasswordState.asStateFlow()

    private val _rcloneRemotes = MutableStateFlow<List<String>>(emptyList())
    val rcloneRemotes = _rcloneRemotes.asStateFlow()

    private val _rcloneRemoteTypes = MutableStateFlow<Map<String, String>>(emptyMap())
    val rcloneRemoteTypes = _rcloneRemoteTypes.asStateFlow()

    private val rcloneConfigurator = RcloneConfigurator(resticBinaryManager, repositoriesRepository.getRcloneConfigFile())

    private val _hasRcloneConfig = MutableStateFlow(false)
    val hasRcloneConfig = _hasRcloneConfig.asStateFlow()

    fun refreshRcloneState() {
        viewModelScope.launch(Dispatchers.IO) {
            refreshRcloneStateSync()
        }
    }

    private fun refreshRcloneStateSync() {
        val remotesWithTypes = repositoriesRepository.readRcloneRemotesWithTypes()
        _rcloneRemotes.value = remotesWithTypes.keys.toList()
        _rcloneRemoteTypes.value = buildMap(remotesWithTypes.size) {
            for ((remote, type) in remotesWithTypes) {
                if (type != null) put(remote, type)
            }
        }
        _hasRcloneConfig.value = repositoriesRepository.hasRcloneConfig()
    }

    fun deleteRcloneRemote(remote: String) {
        viewModelScope.launch {
            runCatching { rcloneConfigurator.delete(remote) }
                .onFailure { Log.e("SettingsViewModel", "Failed to delete rclone remote", it) }
            refreshRcloneState()
        }
    }

    suspend fun readRcloneConfigContent(): Result<String?> = withContext(Dispatchers.IO) {
        repositoriesRepository.readRcloneConfigContent()
    }

    suspend fun saveRcloneConfig(content: String): Result<Unit> = withContext(Dispatchers.IO) {
        val result = repositoriesRepository.saveRcloneConfig(content)
        refreshRcloneStateSync()
        result
    }

    suspend fun deleteRcloneConfig(): Boolean = withContext(Dispatchers.IO) {
        val result = repositoriesRepository.deleteRcloneConfig()
        refreshRcloneStateSync()
        result
    }

    private val _requireAppUnlock = MutableStateFlow(preferencesRepository.loadRequireAppUnlock())
    val requireAppUnlock = _requireAppUnlock.asStateFlow()

    private val _allowExternalIntents = MutableStateFlow(preferencesRepository.loadAllowExternalIntents())
    val allowExternalIntents = _allowExternalIntents.asStateFlow()

    val themeMode: StateFlow<AppThemeMode> = preferencesRepository.themeMode

    private val _deviceHostname = MutableStateFlow(preferencesRepository.getDeviceHostname())
    val deviceHostname = _deviceHostname.asStateFlow()

    private val _customDeviceHostname = MutableStateFlow(preferencesRepository.getCustomDeviceHostname())
    val customDeviceHostname = _customDeviceHostname.asStateFlow()

    val defaultDeviceHostname: String
        get() = preferencesRepository.getDefaultDeviceHostname()

    private val _isIgnoringBatteryOptimizations = MutableStateFlow(false)
    val isIgnoringBatteryOptimizations = _isIgnoringBatteryOptimizations.asStateFlow()

    private val _deviceDataPermissions = MutableStateFlow(readDeviceDataPermissions())
    val deviceDataPermissions = _deviceDataPermissions.asStateFlow()

    private var pendingSftpTrustRequest: PendingSftpTrustRequest? = null
    private var pendingInitializeInput: AddRepositoryInput? = null

    init {
        refreshRcloneState()
        viewModelScope.launch {
            refreshSystemState()
        }
    }

    fun refreshRootAccess() {
        viewModelScope.launch {
            rootRepository.checkRootAccess()
        }
    }

    fun requestShizukuPermission() {
        shizukuRepository.requestPermission()
    }

    fun refreshAccess() {
        shizukuRepository.refreshStatus()
        refreshRootAccess()
    }

    fun refreshDeviceHostnameState() {
        _customDeviceHostname.value = preferencesRepository.getCustomDeviceHostname()
        _deviceHostname.value = preferencesRepository.getDeviceHostname()
    }

    fun refreshSystemState() {
        shizukuRepository.refreshStatus()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                resticBinaryManager.checkResticStatus()
                repositoriesRepository.loadRepositories()
            }
            refreshBatteryOptimizationStatus()
            checkNotificationPermission()
            checkStoragePermission()
            updateLocalNetworkPermissionStatus()
            refreshDeviceDataPermissions()
            refreshDeviceHostnameState()
        }
    }

    fun refreshDeviceDataPermissions() {
        _deviceDataPermissions.value = readDeviceDataPermissions()
    }

    private fun readDeviceDataPermissions(): DeviceDataPermissionsState {
        fun hasAll(vararg permissions: String): Boolean = permissions.all { permission ->
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }
        return DeviceDataPermissionsState(
            contactsGranted = hasAll(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS),
            callLogsGranted = hasAll(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG),
            smsGranted = hasAll(Manifest.permission.READ_SMS),
            calendarGranted = hasAll(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        )
    }

    fun repositoryKey(repository: LocalRepository): String = repositoriesRepository.repositoryKey(repository)

    fun hasRepositoryPassword(key: String) = repositoriesRepository.hasRepositoryPassword(key)
    fun hasStoredRepositoryPassword(key: String) = repositoriesRepository.hasStoredRepositoryPassword(key)
    fun hasStoredRepositoryPasswordEntry(key: String) = repositoriesRepository.hasStoredRepositoryPasswordEntry(key)
    fun forgetPassword(key: String) = repositoriesRepository.forgetPassword(key)
    fun savePassword(key: String, password: String) = repositoriesRepository.saveRepositoryPassword(key, password)
    fun hasSftpPassword(key: String) = repositoriesRepository.hasSftpPassword(key)
    fun hasStoredSftpPassword(key: String) = repositoriesRepository.hasStoredSftpPassword(key)
    fun forgetSftpPassword(key: String) = repositoriesRepository.forgetSftpPassword(key)
    fun saveSftpPassword(key: String, password: String) = repositoriesRepository.saveSftpPassword(key, password)
    fun hasSftpKey(key: String) = repositoriesRepository.hasSftpKey(key)
    fun hasStoredSftpKey(key: String) = repositoriesRepository.hasStoredSftpKey(key)
    fun hasStoredSftpCredentials(key: String) = repositoriesRepository.hasStoredSftpCredentials(key)
    fun hasStoredSftpCredentialsEntry(key: String) = repositoriesRepository.hasStoredSftpCredentialsEntry(key)
    fun forgetSftpKey(key: String) = repositoriesRepository.forgetSftpKey(key)
    fun saveSftpKey(key: String, sftpKey: String) = repositoriesRepository.saveSftpKey(key, sftpKey)
    fun hasSftpKeyPassphrase(key: String) = repositoriesRepository.hasSftpKeyPassphrase(key)
    fun hasStoredSftpKeyPassphrase(key: String) = repositoriesRepository.hasStoredSftpKeyPassphrase(key)
    fun saveSftpKeyPassphrase(key: String, passphrase: String) = repositoriesRepository.saveSftpKeyPassphrase(key, passphrase)

    // Typed SFTP key and passphrase in SaveSftpCredentialsDialog. Held here instead of rememberSaveable so
    // they survive activity recreation without being written to the saved-instance Bundle.
    var sftpKeyDraft by mutableStateOf("")
    var sftpKeyPassphraseDraft by mutableStateOf("")

    fun clearSftpKeyDraft() {
        sftpKeyDraft = ""
        sftpKeyPassphraseDraft = ""
    }
    fun hasSftpCredentials(key: String) = repositoriesRepository.hasSftpCredentials(key)
    fun hasRestCredentials(key: String) = repositoriesRepository.hasRestCredentials(key)
    fun hasStoredRestCredentials(key: String) = repositoriesRepository.hasStoredRestCredentials(key)
    fun hasStoredRestCredentialsEntry(key: String) = repositoriesRepository.hasStoredRestCredentialsEntry(key)
    fun forgetRestCredentials(key: String) = repositoriesRepository.forgetRestCredentials(key)
    fun saveRestCredentials(key: String, username: String, password: String) {
        repositoriesRepository.saveRestCredentials(key, username, password)
    }
    fun hasS3Credentials(key: String) = repositoriesRepository.hasS3Credentials(key)
    fun hasStoredS3Credentials(key: String) = repositoriesRepository.hasStoredS3Credentials(key)
    fun hasStoredS3CredentialsEntry(key: String) = repositoriesRepository.hasStoredS3CredentialsEntry(key)
    fun forgetS3Credentials(key: String) = repositoriesRepository.forgetS3Credentials(key)
    fun saveS3Credentials(key: String, accessKeyId: String, secretAccessKey: String) {
        repositoriesRepository.saveS3Credentials(key, accessKeyId, secretAccessKey)
    }

    fun deleteRepository(key: String) {
        viewModelScope.launch { repositoriesRepository.deleteRepository(key) }
    }

    fun openMetadataRestoreSheet(key: String) {
        val repository = repositoriesRepository.getRepositoryByKey(key) ?: return
        metadataLoadJob?.cancel()
        _metadataRestoreSheetState.value = MetadataRestoreSheetState(
            repositoryKey = key,
            repositoryName = repository.name,
            isLoading = true
        )
        metadataLoadJob = viewModelScope.launch {
            if (!resticBinaryManager.isInstalled) {
                _metadataRestoreSheetState.update { state ->
                    if (state?.repositoryKey == key) {
                        state.copy(isLoading = false, error = context.getString(R.string.error_restic_not_installed))
                    } else state
                }
                return@launch
            }

            val password = repositoriesRepository.getRepositoryPassword(key)
            if (password == null) {
                _metadataRestoreSheetState.update { state ->
                    if (state?.repositoryKey == key) {
                        state.copy(isLoading = false, error = context.getString(R.string.error_repository_password_or_id_not_found))
                    } else state
                }
                return@launch
            }

            val snapshotsResult = resticRepository.getSnapshots(
                repository.path,
                password,
                repositoriesRepository.getExecutionEnvironmentVariables(key),
                repositoriesRepository.getExecutionResticOptions(key)
            )

            if (snapshotsResult.isFailure) {
                val errorMessage = snapshotsResult.exceptionOrNull()?.message
                    ?: context.getString(R.string.error_unknown)
                _metadataRestoreSheetState.update { state ->
                    if (state?.repositoryKey == key) {
                        state.copy(isLoading = false, error = errorMessage)
                    } else state
                }
                return@launch
            }

            val allSnapshots = snapshotsResult.getOrNull().orEmpty()
            val metadataSnapshots = allSnapshots
                .filter { it.tags.contains("restoid") && it.tags.contains("metadata") }
                .sortedWith(
                    compareByDescending<SnapshotInfo> { parseSnapshotInstant(it.time) ?: Instant.MIN }
                        .thenByDescending { it.time }
                )

            _metadataRestoreSheetState.update { state ->
                if (state?.repositoryKey == key) {
                    state.copy(
                        snapshots = metadataSnapshots,
                        allSnapshots = allSnapshots,
                        selectedSnapshotId = metadataSnapshots.firstOrNull()?.id,
                        isLoading = false,
                        error = null
                    )
                } else state
            }
        }
    }

    fun selectMetadataSnapshot(snapshotId: String) {
        _metadataRestoreSheetState.update { state ->
            if (state != null && !state.isRestoring) {
                state.copy(selectedSnapshotId = snapshotId, error = null)
            } else state
        }
    }

    fun dismissMetadataRestoreSheet() {
        if (_metadataRestoreSheetState.value?.isRestoring == true) return
        metadataLoadJob?.cancel()
        metadataLoadJob = null
        _metadataRestoreSheetState.value = null
    }

    fun confirmRestoreMetadata() {
        val currentState = _metadataRestoreSheetState.value ?: return
        if (currentState.isLoading || currentState.isRestoring) return
        val selectedSnapshotId = currentState.selectedSnapshotId ?: return
        val key = currentState.repositoryKey

        _metadataRestoreSheetState.update { it?.copy(isRestoring = true, error = null) }

        viewModelScope.launch {
            if (!resticBinaryManager.isInstalled) {
                _metadataRestoreSheetState.update {
                    it?.copy(isRestoring = false, error = context.getString(R.string.error_restic_not_installed))
                }
                return@launch
            }

            val repository = repositoriesRepository.getRepositoryByKey(key)
            val password = repositoriesRepository.getRepositoryPassword(key)
            if (repository == null || password == null) {
                _metadataRestoreSheetState.update {
                    it?.copy(isRestoring = false, error = context.getString(R.string.error_repository_password_or_id_not_found))
                }
                return@launch
            }

            val env = repositoriesRepository.getExecutionEnvironmentVariables(key)
            val options = repositoriesRepository.getExecutionResticOptions(key)
            val repoId = repository.id ?: run {
                val configResult = resticRepository.getConfig(repository.path, password, env, options)
                if (configResult.isFailure) {
                    _metadataRestoreSheetState.update {
                        it?.copy(isRestoring = false, error = context.getString(R.string.repo_error_failed_get_id))
                    }
                    return@launch
                }
                configResult.getOrNull()?.id
            }

            if (repoId.isNullOrBlank()) {
                _metadataRestoreSheetState.update {
                    it?.copy(isRestoring = false, error = context.getString(R.string.repo_error_failed_get_id))
                }
                return@launch
            }

            val previousScheduleIds = scheduleRepository.getSchedules(repoId).orEmpty().mapTo(mutableSetOf()) { it.id }

            val restoreResult = repositoriesRepository.restoreMetadataForRepo(
                repoId = repoId,
                repoPath = repository.path,
                password = password,
                resticRepository = resticRepository,
                environmentVariables = env,
                resticOptions = options,
                snapshotId = selectedSnapshotId,
                prefetchedSnapshots = currentState.allSnapshots
            )

            if (restoreResult.isFailure) {
                val message = restoreResult.exceptionOrNull()?.message
                    ?: context.getString(R.string.repo_warning_metadata_restore_failed)
                _metadataRestoreSheetState.update {
                    it?.copy(isRestoring = false, error = message)
                }
            } else {
                // An unreadable restored schedules.json must not cancel the previous schedules' jobs.
                val restoredScheduleIds = scheduleRepository.getSchedules(repoId)?.mapTo(mutableSetOf()) { it.id }
                    ?: previousScheduleIds
                scheduleRepository.reconcileAllSchedules(previousScheduleIds - restoredScheduleIds)
                _metadataRestoreSheetState.value = null
                _metadataRestoreSuccess.value = context.getString(R.string.metadata_restore_success)
            }
        }
    }

    private fun parseSnapshotInstant(rawTime: String): Instant? =
        runCatching { OffsetDateTime.parse(rawTime).toInstant() }
            .recoverCatching { Instant.parse(rawTime) }
            .getOrNull()

    fun changePassword(
        key: String,
        oldPassword: String,
        newPassword: String,
        savePassword: Boolean = true
    ) {
        viewModelScope.launch {
            _changePasswordState.value = ChangePasswordState.InProgress
            val repository = repositoriesRepository.getRepositoryByKey(key)
            if (repository == null) {
                _changePasswordState.value = ChangePasswordState.Error
                return@launch
            }

            val effectiveOldPassword = if (repository.insecureNoPassword) "" else oldPassword
            val trimmedNewPassword = newPassword.trim()
            val startTimeMillis = System.currentTimeMillis()
            val result = resticRepository.changePassword(
                repository.path,
                effectiveOldPassword,
                trimmedNewPassword,
                repositoriesRepository.getExecutionEnvironmentVariables(key),
                repositoriesRepository.getExecutionResticOptions(key)
            )
            val endTimeMillis = System.currentTimeMillis()
            val durationSeconds = ((endTimeMillis - startTimeMillis) / 1000L).coerceAtLeast(0L)
            if (result.isSuccess) {
                if (trimmedNewPassword.isEmpty()) {
                    repositoriesRepository.updateRepositoryPasswordless(key, insecureNoPassword = true)
                } else {
                    val shouldPersist = if (repository.insecureNoPassword) {
                        savePassword
                    } else {
                        repositoriesRepository.hasStoredRepositoryPasswordEntry(key)
                    }
                    val hadTemporaryOrSessionPassword = repository.insecureNoPassword ||
                        repositoriesRepository.hasRepositoryPasswordSecret(key)
                    repositoriesRepository.updateRepositoryPasswordless(key, insecureNoPassword = false)
                    if (shouldPersist) {
                        repositoriesRepository.saveRepositoryPasswordTemporary(key, trimmedNewPassword)
                        runCatching { repositoriesRepository.saveRepositoryPassword(key, trimmedNewPassword) }
                            .onFailure { Log.w("SettingsViewModel", "Failed to persist updated repository password", it) }
                    } else if (hadTemporaryOrSessionPassword) {
                        repositoriesRepository.saveRepositoryPasswordTemporary(key, trimmedNewPassword)
                    }
                }
                withContext(Dispatchers.IO) {
                    operationLogRepository?.addLog(
                        operationType = OperationType.MAINTENANCE,
                        trigger = OperationTrigger.MANUAL,
                        status = OperationStatus.SUCCESS,
                        actions = listOf(OperationAction.CHANGE_PASSWORD),
                        repositoryName = repository.name,
                        repositoryKey = key,
                        startTimeMillis = startTimeMillis,
                        endTimeMillis = endTimeMillis,
                        durationSeconds = durationSeconds,
                        stageTitle = context.getString(R.string.operation_log_change_password_complete),
                        summary = context.getString(R.string.operation_log_change_password_summary, repository.name)
                    )
                }
                _changePasswordState.value = ChangePasswordState.Success
            } else {
                val errorMessage = result.exceptionOrNull()?.message ?: context.getString(R.string.error_unknown)
                withContext(Dispatchers.IO) {
                    operationLogRepository?.addLog(
                        operationType = OperationType.MAINTENANCE,
                        trigger = OperationTrigger.MANUAL,
                        status = OperationStatus.FAILED,
                        actions = listOf(OperationAction.CHANGE_PASSWORD),
                        repositoryName = repository.name,
                        repositoryKey = key,
                        startTimeMillis = startTimeMillis,
                        endTimeMillis = endTimeMillis,
                        durationSeconds = durationSeconds,
                        stageTitle = context.getString(R.string.operation_log_change_password_failed),
                        summary = context.getString(R.string.operation_log_change_password_failed_summary, repository.name),
                        error = errorMessage
                    )
                }
                _changePasswordState.value = ChangePasswordState.Error
            }
        }
    }

    fun resetChangePasswordState() { _changePasswordState.value = ChangePasswordState.Idle }
    fun checkNotificationPermission() = notificationRepository.checkPermissionStatus()
    fun checkStoragePermission() = storagePermissionRepository.checkPermissionStatus()

    fun onRequireAppUnlockChanged(required: Boolean) {
        _requireAppUnlock.value = required
        preferencesRepository.saveRequireAppUnlock(required)
    }

    fun onAllowExternalIntentsChanged(allowed: Boolean) {
        _allowExternalIntents.value = allowed
        preferencesRepository.saveAllowExternalIntents(allowed)
    }

    fun onThemeModeChanged(mode: AppThemeMode) {
        preferencesRepository.saveThemeMode(mode)
    }

    fun onDeviceHostnameChanged(hostname: String?) {
        preferencesRepository.saveDeviceHostname(hostname)
        _customDeviceHostname.value = preferencesRepository.getCustomDeviceHostname()
        _deviceHostname.value = preferencesRepository.getDeviceHostname()
    }

    fun refreshBatteryOptimizationStatus() {
        val powerManager = context.getSystemService(android.content.Context.POWER_SERVICE) as PowerManager
        _isIgnoringBatteryOptimizations.value = powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun selectRepository(key: String) = repositoriesRepository.selectRepository(key)

    // UI handlers
    fun onNewRepoBackendTypeChanged(backendType: RepositoryBackendType) {
        pendingSftpTrustRequest = null
        pendingInitializeInput = null
        if (backendType == RepositoryBackendType.RCLONE) {
            refreshRcloneState()
        }
        _addRepoUiState.update {
            if (it.backendType == backendType) {
                it
            } else {
                val updatedPaths = it.pathsByBackend + (it.backendType to it.path)
                it.copy(
                    backendType = backendType,
                    path = updatedPaths[backendType].orEmpty(),
                    pathsByBackend = updatedPaths,
                    sftpServerTrustInfo = null,
                    confirmInitializePath = null,
                    state = AddRepositoryState.Idle
                )
            }
        }
    }

    fun onNewRepoPathChanged(path: String) {
        pendingSftpTrustRequest = null
        pendingInitializeInput = null
        _addRepoUiState.update {
            it.copy(
                path = path,
                pathsByBackend = it.pathsByBackend + (it.backendType to path),
                sftpServerTrustInfo = null,
                confirmInitializePath = null,
                state = AddRepositoryState.Idle
            )
        }
    }

    /** Points the rclone repository path at [remote], keeping the path after the remote. */
    fun onNewRepoRcloneRemoteSelected(remote: String) {
        val pathWithoutPrefix = _addRepoUiState.value.path.removePrefix("rclone:")
        val pathSuffix = if (pathWithoutPrefix.contains(":")) pathWithoutPrefix.substringAfter(":") else pathWithoutPrefix
        onNewRepoPathChanged("$remote:$pathSuffix")
    }

    fun onNewRepoPasswordChanged(password: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(password = password, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onNewRepoSftpHostChanged(host: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(sftpHost = host, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onNewRepoSftpPortChanged(port: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update {
            it.copy(sftpPort = port, sftpServerTrustInfo = null, state = AddRepositoryState.Idle)
        }
    }

    fun onNewRepoSftpUsernameChanged(username: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(sftpUsername = username, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onNewRepoSftpPathChanged(path: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(sftpPath = path, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onNewRepoSftpPasswordChanged(password: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(sftpPassword = password, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onNewRepoSftpKeyChanged(key: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(sftpKey = key, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onNewRepoSftpKeyImportError(message: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update {
            it.copy(state = AddRepositoryState.Error(message, RepositoryFormField.SFTP_KEY), sftpServerTrustInfo = null)
        }
    }

    fun onNewRepoSftpKeyPassphraseChanged(passphrase: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(sftpKeyPassphrase = passphrase, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onNewRepoSftpAuthMethodChanged(method: SftpAuthMethod) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(sftpAuthMethod = method, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onNewRepoS3AccessKeyIdChanged(accessKeyId: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(s3AccessKeyId = accessKeyId, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onNewRepoS3SecretAccessKeyChanged(secretAccessKey: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(s3SecretAccessKey = secretAccessKey, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onNewRepoRestUsernameChanged(username: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(restUsername = username, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onNewRepoRestPasswordChanged(password: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(restPassword = password, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onNewRepoEnvironmentVariablesChanged(raw: String) {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(environmentVariablesRaw = raw, sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onSavePasswordChanged(save: Boolean) = _addRepoUiState.update {
        it.copy(savePassword = save, savePasswordModified = true)
    }
    fun onNewRepoDialogDismiss() {
        pendingSftpTrustRequest = null
        pendingInitializeInput = null
        _addRepoUiState.value = AddRepoUiState()
    }

    fun onSftpTrustDialogDismiss() {
        pendingSftpTrustRequest = null
        _addRepoUiState.update { it.copy(sftpServerTrustInfo = null, state = AddRepositoryState.Idle) }
    }

    fun onSftpTrustDialogConfirm() {
        val pendingRequest = pendingSftpTrustRequest ?: run {
            onSftpTrustDialogDismiss()
            return
        }

        viewModelScope.launch {
            _addRepoUiState.update { it.copy(state = AddRepositoryState.Initializing) }

            val trustResult = repositoriesRepository.trustSftpServer(pendingRequest.knownHostEntries)
            if (trustResult.isFailure) {
                val message = trustResult.exceptionOrNull()?.message
                    ?: context.getString(R.string.repo_error_sftp_known_hosts_setup_failed)
                pendingSftpTrustRequest = null
                _addRepoUiState.update {
                    it.copy(
                        sftpServerTrustInfo = null,
                        state = AddRepositoryState.Error(message)
                    )
                }
                return@launch
            }

            pendingSftpTrustRequest = null
            _addRepoUiState.update { it.copy(sftpServerTrustInfo = null) }
            executeSaveRepository(pendingRequest.input)
        }
    }

    fun onShowAddRepoDialog() {
        if (resticBinaryManager.isInstalled) {
            checkStoragePermission()
            refreshRcloneState()
            pendingSftpTrustRequest = null
            pendingInitializeInput = null
            _addRepoUiState.value = AddRepoUiState(showDialog = true)
        }
    }

    fun onConfirmInitializeRepository() {
        val pendingInput = pendingInitializeInput ?: run {
            onDismissInitializeRepository()
            return
        }
        pendingInitializeInput = null
        _addRepoUiState.update { it.copy(confirmInitializePath = null) }
        viewModelScope.launch {
            executeSaveRepository(pendingInput, confirmInitialize = true)
        }
    }

    fun onDismissInitializeRepository() {
        pendingInitializeInput = null
        _addRepoUiState.update { it.copy(confirmInitializePath = null, state = AddRepositoryState.Idle) }
    }

    fun onShowEditRepoSheet(key: String) {
        if (!resticBinaryManager.isInstalled) return
        val repo = repositoriesRepository.getRepositoryByKey(key) ?: return
        checkStoragePermission()
        refreshRcloneState()
        pendingSftpTrustRequest = null

        val parsedSftp = if (repo.backendType == RepositoryBackendType.SFTP) {
            SftpRepositorySpec.parse(repo.path)
        } else {
            null
        }
        val displayPath = when (repo.backendType) {
            RepositoryBackendType.LOCAL -> repo.path
            RepositoryBackendType.SFTP -> ""
            RepositoryBackendType.REST -> repo.path.removePrefix("rest:")
            RepositoryBackendType.S3 -> repo.path.removePrefix("s3:")
            RepositoryBackendType.RCLONE -> repo.path.removePrefix("rclone:")
        }
        val sftpAuthMethod = if (repo.sftpKeyAuthRequired) SftpAuthMethod.KEY else SftpAuthMethod.PASSWORD
        val restCredentials = if (repo.backendType == RepositoryBackendType.REST) {
            repositoriesRepository.getRestCredentials(key)
        } else {
            null
        }
        val s3Credentials = if (repo.backendType == RepositoryBackendType.S3) {
            repositoriesRepository.getS3Credentials(key)
        } else {
            null
        }

        val savePasswordInitial = if (repo.insecureNoPassword) {
            when (repo.backendType) {
                RepositoryBackendType.SFTP -> repositoriesRepository.hasStoredSftpCredentialsEntry(key)
                RepositoryBackendType.REST -> repositoriesRepository.hasStoredRestCredentialsEntry(key)
                RepositoryBackendType.S3 -> repositoriesRepository.hasStoredS3CredentialsEntry(key)
                RepositoryBackendType.LOCAL,
                RepositoryBackendType.RCLONE -> true
            }
        } else {
            repositoriesRepository.hasStoredRepositoryPasswordEntry(key)
        }

        _addRepoUiState.value = AddRepoUiState(
            editingRepositoryKey = key,
            backendType = repo.backendType,
            path = displayPath,
            pathsByBackend = mapOf(repo.backendType to displayPath),
            password = repositoriesRepository.getRepositoryPassword(key).orEmpty(),
            sftpHost = parsedSftp?.host.orEmpty(),
            sftpPort = parsedSftp?.port?.takeIf { it != "22" }.orEmpty(),
            sftpUsername = parsedSftp?.user.orEmpty(),
            sftpPath = parsedSftp?.path.orEmpty(),
            sftpPassword = if (repo.backendType == RepositoryBackendType.SFTP && !repo.sftpKeyAuthRequired) {
                repositoriesRepository.getSftpPassword(key).orEmpty()
            } else {
                ""
            },
            sftpKey = if (repo.backendType == RepositoryBackendType.SFTP && repo.sftpKeyAuthRequired) {
                repositoriesRepository.getSftpKey(key).orEmpty()
            } else {
                ""
            },
            sftpKeyPassphrase = if (repo.backendType == RepositoryBackendType.SFTP && repo.sftpKeyAuthRequired) {
                repositoriesRepository.getSftpKeyPassphrase(key).orEmpty()
            } else {
                ""
            },
            sftpAuthMethod = sftpAuthMethod,
            s3AccessKeyId = s3Credentials?.accessKeyId.orEmpty(),
            s3SecretAccessKey = s3Credentials?.secretAccessKey.orEmpty(),
            restUsername = restCredentials?.username.orEmpty(),
            restPassword = restCredentials?.password.orEmpty(),
            environmentVariablesRaw = formatEnvironmentVariables(repo.environmentVariables),
            savePassword = savePasswordInitial,
            showDialog = true,
            state = AddRepositoryState.Idle
        )
    }

    fun saveRepository() {
        if (!resticBinaryManager.isInstalled) {
            _addRepoUiState.update { it.copy(state = AddRepositoryState.Error(context.getString(R.string.error_restic_not_installed))) }
            return
        }

        val password = addRepoUiState.value.password
        val sftpPassword = addRepoUiState.value.sftpPassword
        val sftpKey = addRepoUiState.value.sftpKey
        val sftpKeyPassphrase = addRepoUiState.value.sftpKeyPassphrase
        val sftpAuthMethod = addRepoUiState.value.sftpAuthMethod
        val s3AccessKeyId = addRepoUiState.value.s3AccessKeyId
        val s3SecretAccessKey = addRepoUiState.value.s3SecretAccessKey
        val restUsername = addRepoUiState.value.restUsername
        val restPassword = addRepoUiState.value.restPassword
        val savePassword = addRepoUiState.value.savePassword
        val backendType = addRepoUiState.value.backendType
        val envParseResult = parseEnvironmentVariables(addRepoUiState.value.environmentVariablesRaw)

        if (backendType == RepositoryBackendType.LOCAL) {
            checkStoragePermission()
            val hasStorage = storagePermissionRepository.hasStoragePermission()
            if (!hasRoot.value && !hasStorage) {
                _addRepoUiState.update {
                    it.copy(
                        state = AddRepositoryState.Error(
                            context.getString(R.string.storage_permission_disabled),
                            RepositoryFormField.LOCATION
                        )
                    )
                }
                return
            }
        }

        val path = if (backendType == RepositoryBackendType.SFTP) {
            val current = addRepoUiState.value
            when (val specResult = SftpRepositorySpec.build(current.sftpHost, current.sftpPort, current.sftpUsername, current.sftpPath)) {
                is SftpRepositorySpec.Result.Success -> specResult.spec
                is SftpRepositorySpec.Result.Failure -> {
                    val (messageRes, field) = when (specResult.error) {
                        SftpRepositorySpec.Error.MISSING_HOST -> R.string.error_sftp_host_empty to RepositoryFormField.SFTP_HOST
                        SftpRepositorySpec.Error.MISSING_USER -> R.string.error_sftp_username_empty to RepositoryFormField.SFTP_USERNAME
                        SftpRepositorySpec.Error.MISSING_PATH -> R.string.error_sftp_path_empty to RepositoryFormField.SFTP_PATH
                        SftpRepositorySpec.Error.INVALID_PORT -> R.string.error_sftp_port_invalid to RepositoryFormField.SFTP_PORT
                    }
                    _addRepoUiState.update { it.copy(state = AddRepositoryState.Error(context.getString(messageRes), field)) }
                    return
                }
            }
        } else {
            addRepoUiState.value.path.trim()
        }

        if (path.isBlank()) {
            _addRepoUiState.update {
                it.copy(state = AddRepositoryState.Error(context.getString(R.string.settings_error_path_empty), RepositoryFormField.LOCATION))
            }
            return
        }

        if (backendType == RepositoryBackendType.SFTP) {
            if (sftpAuthMethod == SftpAuthMethod.KEY && sftpKey.isBlank()) {
                _addRepoUiState.update {
                    it.copy(
                        state = AddRepositoryState.Error(
                            context.getString(R.string.error_sftp_key_cannot_be_empty),
                            RepositoryFormField.SFTP_KEY
                        )
                    )
                }
                return
            }
        }

        if (backendType == RepositoryBackendType.REST) {
            val hasRestUsername = restUsername.isNotBlank()
            val hasRestPassword = restPassword.isNotBlank()
            if (hasRestUsername != hasRestPassword) {
                _addRepoUiState.update {
                    it.copy(
                        state = AddRepositoryState.Error(
                            context.getString(R.string.settings_error_rest_credentials_incomplete),
                            RepositoryFormField.CREDENTIALS
                        )
                    )
                }
                return
            }
        }

        if (backendType == RepositoryBackendType.S3) {
            val hasS3AccessKeyId = s3AccessKeyId.isNotBlank()
            val hasS3SecretAccessKey = s3SecretAccessKey.isNotBlank()
            if (hasS3AccessKeyId != hasS3SecretAccessKey) {
                _addRepoUiState.update {
                    it.copy(
                        state = AddRepositoryState.Error(
                            context.getString(R.string.settings_error_s3_credentials_incomplete),
                            RepositoryFormField.CREDENTIALS
                        )
                    )
                }
                return
            }
        }

        if (envParseResult.isFailure) {
            _addRepoUiState.update {
                it.copy(
                    state = AddRepositoryState.Error(
                        envParseResult.exceptionOrNull()?.message
                            ?: context.getString(R.string.settings_error_invalid_environment_variables),
                        RepositoryFormField.ENVIRONMENT_VARIABLES
                    )
                )
            }
            return
        }

        val environmentVariables = envParseResult.getOrNull().orEmpty()
        val input = AddRepositoryInput(
            editingRepositoryKey = addRepoUiState.value.editingRepositoryKey,
            path = path,
            backendType = backendType,
            password = password,
            sftpPassword = sftpPassword,
            sftpKey = sftpKey,
            sftpKeyPassphrase = sftpKeyPassphrase,
            sftpAuthMethod = sftpAuthMethod,
            s3AccessKeyId = s3AccessKeyId,
            s3SecretAccessKey = s3SecretAccessKey,
            restUsername = restUsername,
            restPassword = restPassword,
            environmentVariables = environmentVariables,
            savePassword = savePassword,
            savePasswordModified = addRepoUiState.value.savePasswordModified
        )

        viewModelScope.launch {
            if (input.backendType == RepositoryBackendType.SFTP) {
                _addRepoUiState.update { it.copy(state = AddRepositoryState.Initializing, sftpServerTrustInfo = null) }

                val trustInfoResult = repositoriesRepository.probeSftpServerTrust(
                    path = input.path
                )

                if (trustInfoResult.isFailure) {
                    _addRepoUiState.update {
                        it.copy(
                            state = AddRepositoryState.Error(
                                trustInfoResult.exceptionOrNull()?.message
                                    ?: context.getString(R.string.repo_error_sftp_fingerprint_probe_failed)
                            )
                        )
                    }
                    return@launch
                }

                val trustInfo = trustInfoResult.getOrThrow()
                if (input.editingRepositoryKey != null &&
                    repositoriesRepository.hasTrustedSftpServer(trustInfo.knownHostEntries)
                ) {
                    executeSaveRepository(input)
                    return@launch
                }

                pendingSftpTrustRequest = PendingSftpTrustRequest(
                    input = input,
                    knownHostEntries = trustInfo.knownHostEntries
                )

                _addRepoUiState.update {
                    it.copy(
                        state = AddRepositoryState.Idle,
                        sftpServerTrustInfo = trustInfo
                    )
                }
                return@launch
            }

            executeSaveRepository(input)
        }
    }

    private suspend fun executeSaveRepository(
        input: AddRepositoryInput,
        confirmInitialize: Boolean = false
    ) {
        _addRepoUiState.update { it.copy(state = AddRepositoryState.Initializing, confirmInitializePath = null) }

        val editingKey = input.editingRepositoryKey
        val result = if (editingKey != null) {
            repositoriesRepository.updateRepository(
                existingKey = editingKey,
                path = input.path,
                backendType = input.backendType,
                password = input.password,
                environmentVariables = input.environmentVariables,
                resticOptions = emptyMap(),
                sftpPassword = input.sftpPassword,
                sftpKey = input.sftpKey,
                sftpKeyPassphrase = input.sftpKeyPassphrase,
                sftpKeyAuthRequired = input.sftpAuthMethod == SftpAuthMethod.KEY,
                s3AccessKeyId = input.s3AccessKeyId,
                s3SecretAccessKey = input.s3SecretAccessKey,
                restUsername = input.restUsername,
                restPassword = input.restPassword,
                resticRepository = resticRepository,
                savePassword = input.savePassword,
                preserveExistingSecretPersistence = !input.savePasswordModified
            )
        } else {
            repositoriesRepository.addRepository(
                path = input.path,
                backendType = input.backendType,
                password = input.password,
                environmentVariables = input.environmentVariables,
                resticOptions = emptyMap(),
                sftpPassword = input.sftpPassword,
                sftpKey = input.sftpKey,
                sftpKeyPassphrase = input.sftpKeyPassphrase,
                sftpKeyAuthRequired = input.sftpAuthMethod == SftpAuthMethod.KEY,
                s3AccessKeyId = input.s3AccessKeyId,
                s3SecretAccessKey = input.s3SecretAccessKey,
                restUsername = input.restUsername,
                restPassword = input.restPassword,
                resticRepository = resticRepository,
                savePassword = input.savePassword,
                confirmInitialize = confirmInitialize
            )
        }

        if (result is AddRepositoryState.ConfirmInitialize) {
            pendingInitializeInput = input
            _addRepoUiState.update {
                it.copy(
                    state = AddRepositoryState.Idle,
                    sftpServerTrustInfo = null,
                    confirmInitializePath = result.path
                )
            }
            return
        }

        pendingInitializeInput = null
        _addRepoUiState.update {
            it.copy(
                state = result,
                sftpServerTrustInfo = null,
                confirmInitializePath = null
            )
        }

        if (result is AddRepositoryState.Success || result is AddRepositoryState.SuccessWithMetadataWarning) {
            scheduleRepository.reconcileAllSchedules()
            if (result is AddRepositoryState.SuccessWithMetadataWarning) {
                _showMetadataWarning.value = result.warning
            }
            onNewRepoDialogDismiss()
        }
    }

    private fun formatEnvironmentVariables(environmentVariables: Map<String, String>): String {
        return environmentVariables.entries.joinToString("\n") { (key, value) ->
            val needsQuotes = value.isNotEmpty() &&
                (value.first().isWhitespace() || value.last().isWhitespace() ||
                    (value.length >= 2 &&
                        ((value.startsWith('"') && value.endsWith('"')) ||
                            (value.startsWith('\'') && value.endsWith('\'')))))
            val formattedValue = if (needsQuotes) {
                if (!value.contains('"')) "\"$value\"" else "'$value'"
            } else {
                value
            }
            "$key=$formattedValue"
        }
    }

    private fun parseEnvironmentVariables(raw: String): Result<Map<String, String>> {
        if (raw.isBlank()) return Result.success(emptyMap())

        val parsed = linkedMapOf<String, String>()
        val lines = raw.lines()

        lines.forEachIndexed { index, originalLine ->
            val line = originalLine.trim()
            if (line.isEmpty()) return@forEachIndexed

            val normalized = if (line.startsWith("export ")) line.removePrefix("export ").trim() else line
            val separatorIndex = normalized.indexOf('=')
            if (separatorIndex <= 0) {
                val message = context.getString(R.string.settings_error_invalid_environment_line, index + 1)
                return Result.failure(IllegalArgumentException(message))
            }

            val key = normalized.substring(0, separatorIndex).trim()
            var value = normalized.substring(separatorIndex + 1).trim()

            if (!isValidEnvironmentVariableName(key)) {
                val message = context.getString(R.string.settings_error_invalid_environment_name, key)
                return Result.failure(IllegalArgumentException(message))
            }

            if (value.length >= 2 &&
                ((value.startsWith('"') && value.endsWith('"')) || (value.startsWith('\'') && value.endsWith('\'')))
            ) {
                value = value.substring(1, value.length - 1)
            }

            parsed[key] = value
        }

        return Result.success(parsed)
    }
}
