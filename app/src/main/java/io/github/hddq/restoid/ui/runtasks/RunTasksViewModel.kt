package io.github.hddq.restoid.ui.runtasks

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AppInfoRepository
import io.github.hddq.restoid.data.OperationType
import io.github.hddq.restoid.data.PreferencesRepository
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.ResticBinaryManager
import io.github.hddq.restoid.data.ResticRepository
import io.github.hddq.restoid.data.RootRepository
import io.github.hddq.restoid.data.ShizukuAccessState
import io.github.hddq.restoid.data.ShizukuRepository
import io.github.hddq.restoid.data.TagRepository
import io.github.hddq.restoid.data.TaskPresetRepository
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.model.CustomDirectory
import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.ui.shared.AppSortOrder
import io.github.hddq.restoid.ui.shared.BackupTypes
import io.github.hddq.restoid.ui.shared.OperationProgress
import io.github.hddq.restoid.ui.shared.TaskConfigEditorController
import io.github.hddq.restoid.ui.shared.TaskConfigEditorState
import io.github.hddq.restoid.ui.shared.TaskConfigEditorOwner
import io.github.hddq.restoid.ui.shared.TaskExecutionPreflight
import io.github.hddq.restoid.ui.shared.effectiveSelectedPackageNames
import io.github.hddq.restoid.ui.shared.effectiveSelectedSystemPackageNames
import io.github.hddq.restoid.ui.shared.normalizeForgetHosts
import io.github.hddq.restoid.ui.shared.toRunTasksConfig
import io.github.hddq.restoid.work.OperationWorkRepository
import io.github.hddq.restoid.work.RunTasksConfig
import io.github.hddq.restoid.work.toWorkRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RunTasksUiState(
    val editor: TaskConfigEditorState = TaskConfigEditorState(isLoadingApps = true),
    val availablePresets: List<TaskPreset> = emptyList(),
    val selectedPresetId: String? = null,
    val showSavePresetDialog: Boolean = false,
    val pendingPermissionPreflight: TaskExecutionPreflight? = null,
    val isRunning: Boolean = false,
    val progress: OperationProgress = OperationProgress()
)

sealed interface RunTasksUiEvent {
    data object NavigateToOperationProgress : RunTasksUiEvent
}

class RunTasksViewModel(
    private val application: Application,
    private val rootRepository: RootRepository,
    private val repositoriesRepository: RepositoriesRepository,
    private val resticBinaryManager: ResticBinaryManager,
    private val resticRepository: ResticRepository,
    private val appInfoRepository: AppInfoRepository,
    private val preferencesRepository: PreferencesRepository,
    private val operationWorkRepository: OperationWorkRepository,
    private val taskPresetRepository: TaskPresetRepository,
    private val tagRepository: TagRepository,
    private val shizukuRepository: ShizukuRepository =
        (application as? io.github.hddq.restoid.RestoidApplication)?.shizukuRepository
            ?: ShizukuRepository(registerListeners = false)
) : ViewModel(), TaskConfigEditorOwner {

    override val hasRoot = rootRepository.hasRoot
    override val shizukuAccessState = shizukuRepository.accessState

    private val _uiState = MutableStateFlow(
        RunTasksUiState(
            editor = buildInitialCustomEditorState()
        )
    )
    val uiState = _uiState.asStateFlow()
    override val editorState = _uiState.map { it.editor }
        .stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value.editor)

    private val _operationBlocked = MutableStateFlow(false)
    val operationBlocked = _operationBlocked.asStateFlow()

    private val _uiEvents = MutableSharedFlow<RunTasksUiEvent>(extraBufferCapacity = 1)
    val uiEvents: SharedFlow<RunTasksUiEvent> = _uiEvents.asSharedFlow()

    private var appliedInitialPresetRepoId: String? = null
    private var editVersion: Long = 0L
    private var persistCustomJob: Job? = null
    private var refreshPresetsJob: Job? = null

    override val editorController = TaskConfigEditorController(
        application = application,
        scope = viewModelScope,
        rootRepository = rootRepository,
        repositoriesRepository = repositoriesRepository,
        resticBinaryManager = resticBinaryManager,
        resticRepository = resticRepository,
        appInfoRepository = appInfoRepository,
        preferencesRepository = preferencesRepository,
        readState = { _uiState.value.editor },
        updateState = { transform ->
            _uiState.update { state -> state.copy(editor = transform(state.editor)) }
        },
        onConfigMutated = { mutatedEditor ->
            editVersion++
            if (_uiState.value.selectedPresetId != null) {
                _uiState.update { it.copy(selectedPresetId = null) }
            }
            schedulePersistCustomEditor(mutatedEditor)
        },
        tagRepository = tagRepository
    )

    init {
        loadInitialCustomApps()
        observeOperationState()
        observeSelectedRepository()
        editorController.triggerInitialExclusionResolutionIfNeeded()
    }

    private fun buildInitialCustomEditorState(): TaskConfigEditorState {
        val selectedCustomDirs = preferencesRepository.loadCustomDirectoriesSelected()
        val selectedExcludedDirs = preferencesRepository.loadExcludedCustomDirectoriesSelected()
        val selectAllApps = preferencesRepository.loadRunTasksSelectAllApps()
        val excludedPackages = if (selectAllApps) {
            preferencesRepository.loadRunTasksExcludedPackages()
        } else {
            emptySet()
        }
        return TaskConfigEditorState(
            isLoadingApps = true,
            backupEnabled = preferencesRepository.loadRunTasksBackupEnabled(defaultValue = false),
            selectAllApps = selectAllApps,
            excludedPackageNames = excludedPackages,
            pendingSelectedPackages = if (selectAllApps) emptySet() else preferencesRepository.loadRunTasksSelectedPackages(),
            backupTypes = preferencesRepository.loadBackupTypes(),
            appBackupTypes = preferencesRepository.loadRunTasksAppBackupTypes(),
            appExcludedPaths = preferencesRepository.loadRunTasksAppExcludedPaths(),
            systemAppsBackupEnabled = preferencesRepository.loadRunTasksSystemAppsBackupEnabled(defaultValue = false),
            systemAppsBackupTypes = preferencesRepository.loadRunTasksSystemAppsBackupTypes(),
            systemAppBackupTypes = preferencesRepository.loadRunTasksSystemAppBackupTypes(),
            systemAppExcludedPaths = preferencesRepository.loadRunTasksSystemAppExcludedPaths(),
            pendingSelectedSystemPackages = preferencesRepository.loadRunTasksSystemSelectedPackages(),
            maintenance = preferencesRepository.loadMaintenanceState(),
            customDirectoriesBackupEnabled = preferencesRepository.loadCustomDirectoriesBackupEnabled(),
            softkeystoreIdentityBackupEnabled = preferencesRepository.loadSoftkeystoreIdentityBackupEnabled(),
            deviceDataBackupEnabled = preferencesRepository.loadDeviceDataBackupEnabled(),
            contactsBackupEnabled = preferencesRepository.loadDeviceDataContactsEnabled(),
            selectAllContactAccounts = preferencesRepository.loadDeviceDataSelectAllContactAccounts(),
            selectedContactAccountKeys = preferencesRepository.loadDeviceDataSelectedContactAccountKeys(),
            callLogsBackupEnabled = preferencesRepository.loadDeviceDataCallLogsEnabled(),
            messagesBackupEnabled = preferencesRepository.loadDeviceDataMessagesEnabled(),
            messagesIncludeMms = preferencesRepository.loadDeviceDataMessagesIncludeMms(),
            calendarBackupEnabled = preferencesRepository.loadDeviceDataCalendarEnabled(),
            selectAllCalendars = preferencesRepository.loadDeviceDataSelectAllCalendars(),
            selectedCalendarKeys = preferencesRepository.loadDeviceDataSelectedCalendarKeys(),
            healthConnectBackupEnabled = preferencesRepository.loadDeviceDataHealthConnectEnabled(),
            androidSettingsBackupEnabled = preferencesRepository.loadDeviceDataAndroidSettingsEnabled(),
            wifiNetworksBackupEnabled = preferencesRepository.loadDeviceDataWifiNetworksEnabled(),
            wallpaperBackupEnabled = preferencesRepository.loadDeviceDataWallpaperEnabled(),
            customDirectories = preferencesRepository.loadCustomDirectoriesAll().map { uri ->
                CustomDirectory(uri = uri, isSelected = selectedCustomDirs.contains(uri))
            },
            excludedCustomDirectories = preferencesRepository.loadExcludedCustomDirectoriesAll().map { uri ->
                CustomDirectory(uri = uri, isSelected = selectedExcludedDirs.contains(uri))
            },
            excludedCustomPatterns = preferencesRepository.loadExcludedCustomPatterns(),
            backupTags = preferencesRepository.loadRunTasksBackupTags()
        )
    }

    private fun loadInitialCustomApps() {
        val selectAll = preferencesRepository.loadRunTasksSelectAllApps()
        val excludedPackages = if (selectAll) preferencesRepository.loadRunTasksExcludedPackages() else emptySet()
        val selectedPackages = if (selectAll) null else preferencesRepository.loadRunTasksSelectedPackages().toList()
        val savedAppBackupTypes = preferencesRepository.loadRunTasksAppBackupTypes()
        editorController.loadInstalledApps(
            selectedPackageNames = selectedPackages,
            selectAllDefault = if (selectAll) true else null,
            excludedPackageNames = if (selectAll) excludedPackages else null,
            savedAppBackupTypes = savedAppBackupTypes,
            shouldDefaultSoftwareKeys = { !preferencesRepository.hasSavedBackupSoftwareKeys() }
        )
    }

    private fun observeSelectedRepository() {
        viewModelScope.launch {
            repositoriesRepository.selectedRepository.collect {
                refreshPresets()
            }
        }
    }

    fun refreshPresets() {
        refreshPresetsJob?.cancel()
        val repoKey = repositoriesRepository.selectedRepository.value
        val repoId = repoKey?.let { repositoriesRepository.getRepositoryByKey(it)?.id }
        editorController.loadAvailableTags(repoId)
        if (repoId == null) {
            appliedInitialPresetRepoId = null
            _uiState.update { it.copy(availablePresets = emptyList(), selectedPresetId = null) }
            return
        }

        val startEditVersion = editVersion
        refreshPresetsJob = viewModelScope.launch {
            val presets = taskPresetRepository.getPresets(repoId)
            if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
            val currentSelectedId = _uiState.value.selectedPresetId
            val shouldRestoreInitialPreset = appliedInitialPresetRepoId != repoId
            appliedInitialPresetRepoId = repoId

            val validSelectedId = currentSelectedId?.takeIf { id -> presets.any { it.id == id } }
            _uiState.update {
                it.copy(
                    availablePresets = presets,
                    selectedPresetId = validSelectedId
                )
            }

            if (shouldRestoreInitialPreset && editVersion == startEditVersion) {
                val lastPresetId = preferencesRepository.loadRunTasksLastPresetId(repoId)
                if (lastPresetId != null && presets.any { it.id == lastPresetId }) {
                    selectPreset(lastPresetId)
                }
            }
        }
    }

    fun selectPreset(presetId: String) {
        val preset = _uiState.value.availablePresets.find { it.id == presetId } ?: return
        if (_uiState.value.selectedPresetId == presetId) return

        _uiState.update { it.copy(selectedPresetId = presetId) }
        editorController.applyRunTasksConfig(
            config = preset.config,
            reloadApps = false
        )
    }

    fun openSaveAsPresetDialog() {
        _uiState.update { it.copy(showSavePresetDialog = true) }
    }

    fun dismissSaveAsPresetDialog() {
        _uiState.update { it.copy(showSavePresetDialog = false) }
    }

    fun saveCurrentAsPreset(name: String) {
        val trimmedName = name.trim()
        if (trimmedName.isBlank()) {
            Toast.makeText(
                application,
                application.getString(R.string.preset_error_name_empty),
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val repoKey = repositoriesRepository.selectedRepository.value
        val repoId = repoKey?.let { repositoriesRepository.getRepositoryByKey(it)?.id }
        editorController.loadAvailableTags(repoId)
        if (repoId == null) {
            Toast.makeText(
                application,
                application.getString(R.string.error_no_backup_repository_selected),
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val currentEditor = _uiState.value.editor
        if (currentEditor.isLoadingApps) return
        if (
            currentEditor.maintenance.forgetSnapshots &&
            !currentEditor.maintenance.forgetAllHosts &&
            normalizeForgetHosts(currentEditor.maintenance.forgetHosts).isEmpty()
        ) {
            Toast.makeText(
                application,
                application.getString(R.string.error_no_forget_hosts_selected),
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val startEditVersion = editVersion
        val newPreset = TaskPreset(
            name = trimmedName,
            config = currentEditor.toRunTasksConfig()
        )

        viewModelScope.launch {
            val saved = taskPresetRepository.savePreset(repoId, newPreset)
            if (saved == null) {
                Toast.makeText(
                    application,
                    application.getString(R.string.toast_preset_save_failed),
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }
            val presets = taskPresetRepository.getPresets(repoId)
            _uiState.update {
                it.copy(
                    availablePresets = presets,
                    selectedPresetId = if (editVersion == startEditVersion) saved.id else it.selectedPresetId,
                    showSavePresetDialog = false
                )
            }
            Toast.makeText(
                application,
                application.getString(R.string.toast_preset_saved),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun schedulePersistCustomEditor(editor: TaskConfigEditorState) {
        val version = nextPersistVersion.incrementAndGet()
        persistCustomJob?.cancel()
        persistCustomJob = viewModelScope.launch(Dispatchers.IO) {
            delay(300L)
            persistCustomEditorOrdered(version, editor)
        }
    }

    private fun enqueueDetachedPersist(editor: TaskConfigEditorState) {
        val version = nextPersistVersion.incrementAndGet()
        persistCustomJob?.cancel()
        persistCustomJob = null
        persistScope.launch {
            persistCustomEditorOrdered(version, editor)
        }
    }

    override fun onCleared() {
        if (persistCustomJob?.isActive == true && _uiState.value.selectedPresetId == null) {
            enqueueDetachedPersist(_uiState.value.editor)
        }
        super.onCleared()
    }

    private fun persistCustomEditorOrdered(version: Long, editor: TaskConfigEditorState) {
        synchronized(persistLock) {
            if (version < lastPersistedVersion) return
            persistCustomEditorToPreferences(editor)
            lastPersistedVersion = version
        }
    }

    private fun persistCustomEditorToPreferences(editor: TaskConfigEditorState) {
        val selectedUserPackages: Set<String>
        val excludedUserPackages: Set<String>
        val saveAppBackupTypes: Boolean
        if (editor.apps.isNotEmpty()) {
            saveAppBackupTypes = true
            selectedUserPackages = if (editor.selectAllApps) emptySet() else editor.effectiveSelectedPackageNames()
            excludedUserPackages = if (editor.selectAllApps) {
                val installedPackages = editor.apps.mapTo(mutableSetOf()) { it.packageName }
                val preservedUninstalled = editor.excludedPackageNames.filterNot { it in installedPackages }
                editor.apps.filterNot { it.isSelected }.mapTo(mutableSetOf()) { it.packageName } + preservedUninstalled
            } else {
                emptySet()
            }
        } else {
            saveAppBackupTypes = false
            selectedUserPackages = if (editor.selectAllApps) emptySet() else preferencesRepository.loadRunTasksSelectedPackages()
            excludedUserPackages = if (editor.selectAllApps) editor.excludedPackageNames else emptySet()
        }

        val allCustomDirs = editor.customDirectories.mapTo(mutableSetOf()) { it.uri }
        val selectedCustomDirs = editor.customDirectories.filter { it.isSelected }.mapTo(mutableSetOf()) { it.uri }
        val allExcludedDirs = editor.excludedCustomDirectories.mapTo(mutableSetOf()) { it.uri }
        val selectedExcludedDirs = editor.excludedCustomDirectories.filter { it.isSelected }.mapTo(mutableSetOf()) { it.uri }

        preferencesRepository.saveRunTasksCustomEditor(
            editor = editor,
            selectedSystemPackages = editor.effectiveSelectedSystemPackageNames(),
            selectedUserPackages = selectedUserPackages,
            excludedUserPackages = excludedUserPackages,
            saveAppBackupTypes = saveAppBackupTypes,
            allCustomDirs = allCustomDirs,
            selectedCustomDirs = selectedCustomDirs,
            allExcludedDirs = allExcludedDirs,
            selectedExcludedDirs = selectedExcludedDirs
        )
    }

    private fun observeOperationState() {
        viewModelScope.launch {
            operationWorkRepository.operationState.collect { state ->
                if (state.operationType == OperationType.RUN_TASKS) {
                    _uiState.update { it.copy(isRunning = state.isRunning, progress = state.progress) }
                } else {
                    _uiState.update { it.copy(isRunning = false, progress = OperationProgress()) }
                }
            }
        }
    }

    fun run() {
        val state = _uiState.value
        if (state.isRunning) return
        if (state.editor.isLoadingApps) return

        if (state.selectedPresetId == null) {
            enqueueDetachedPersist(state.editor)
        }

        val hasShizuku = shizukuAccessState.value == ShizukuAccessState.Granted
        val config = state.editor.toRunTasksConfig()
        val hasAnyTask = config.backupEnabled ||
            config.systemAppsBackupEnabled ||
            config.softkeystoreIdentity ||
            config.customDirectories.isNotEmpty() ||
            config.deviceData.anyEnabled() ||
            config.unlockRepo ||
            config.forgetSnapshots ||
            config.pruneRepo ||
            config.checkRepo
        if (!hasAnyTask) {
            val noTasksError = OperationProgress(
                isFinished = true,
                error = application.getString(R.string.maintenance_error_no_tasks),
                finalSummary = application.getString(R.string.maintenance_summary_no_tasks)
            )
            noTasksError.error?.let { Toast.makeText(application, it, Toast.LENGTH_LONG).show() }
            _uiState.update { it.copy(isRunning = false, progress = noTasksError) }
            return
        }

        val preflight = editorController.inspectExecutionPermissions(
            config = config,
            hasRoot = hasRoot.value,
            hasShizuku = hasShizuku
        )
        if (preflight.blockedItems.isNotEmpty()) {
            if (preflight.hasRunnableTasks) {
                val filteredError = editorController.validateForExecution(
                    config = preflight.filteredConfig
                )
                if (filteredError != null) {
                    filteredError.error?.let { Toast.makeText(application, it, Toast.LENGTH_LONG).show() }
                    _uiState.update { it.copy(isRunning = false, progress = filteredError) }
                    return
                }
            }
            _uiState.update { it.copy(pendingPermissionPreflight = preflight) }
            return
        }

        val errorState = editorController.validateForExecution(
            config = preflight.filteredConfig
        )
        if (errorState != null) {
            errorState.error?.let { Toast.makeText(application, it, Toast.LENGTH_LONG).show() }
            _uiState.update { it.copy(isRunning = false, progress = errorState) }
            return
        }

        enqueueRun(preflight.filteredConfig, state)
    }

    fun dismissPermissionPreflight() {
        _uiState.update { it.copy(pendingPermissionPreflight = null) }
    }

    fun confirmRunWithoutSkipped() {
        val state = _uiState.value
        val preflight = state.pendingPermissionPreflight ?: return
        _uiState.update { it.copy(pendingPermissionPreflight = null) }
        if (!preflight.hasRunnableTasks || state.isRunning) return

        val errorState = editorController.validateForExecution(
            config = preflight.filteredConfig
        )
        if (errorState != null) {
            errorState.error?.let { Toast.makeText(application, it, Toast.LENGTH_LONG).show() }
            _uiState.update { it.copy(isRunning = false, progress = errorState) }
            return
        }

        enqueueRun(preflight.filteredConfig, state)
    }

    private fun enqueueRun(config: RunTasksConfig, state: RunTasksUiState) {
        val selectedRepoKey = repositoriesRepository.selectedRepository.value ?: run {
            _uiState.update {
                it.copy(
                    isRunning = false,
                    progress = OperationProgress(
                        isFinished = true,
                        error = application.getString(R.string.error_no_backup_repository_selected),
                        finalSummary = application.getString(R.string.summary_no_backup_repository_selected)
                    )
                )
            }
            return
        }

        val selectedPreset = state.selectedPresetId?.let { id ->
            state.availablePresets.find { it.id == id }
        }

        val request = config.toWorkRequest(
            repositoryKey = selectedRepoKey,
            presetName = selectedPreset?.name
        )

        viewModelScope.launch(Dispatchers.IO) {
            val enqueued = operationWorkRepository.enqueueRunTasks(request)
            if (enqueued) {
                val repoId = repositoriesRepository.getRepositoryByKey(selectedRepoKey)?.id
                if (repoId != null) {
                    preferencesRepository.saveRunTasksLastPresetId(repoId, selectedPreset?.id)
                    if (selectedPreset != null) {
                        taskPresetRepository.updateLastRunTimestamp(repoId, selectedPreset.id)
                    }
                }
                _uiEvents.tryEmit(RunTasksUiEvent.NavigateToOperationProgress)
            } else {
                _operationBlocked.value = true
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        progress = OperationProgress(
                            isFinished = true,
                            error = application.getString(R.string.error_operation_already_running),
                            finalSummary = application.getString(R.string.summary_operation_already_running)
                        )
                    )
                }
            }
        }
    }

    fun consumeOperationBlocked() {
        _operationBlocked.value = false
    }

    fun setBackupEnabled(enabled: Boolean) = editorController.setBackupEnabled(enabled)
    fun setSystemAppsBackupEnabled(enabled: Boolean) = editorController.setSystemAppsBackupEnabled(enabled)
    fun setCustomDirectoriesBackupEnabled(enabled: Boolean) = editorController.setCustomDirectoriesBackupEnabled(enabled)
    fun setSoftkeystoreIdentityBackupEnabled(enabled: Boolean) = editorController.setSoftkeystoreIdentityBackupEnabled(enabled)
    fun setDeviceDataBackupEnabled(enabled: Boolean) = editorController.setDeviceDataBackupEnabled(enabled)
    fun toggleAllContactAccounts() = editorController.toggleAllContactAccounts()
    fun toggleContactAccount(selectionKey: String) = editorController.toggleContactAccount(selectionKey)
    fun toggleAllCalendars() = editorController.toggleAllCalendars()
    fun toggleCalendar(selectionKey: String) = editorController.toggleCalendar(selectionKey)
    fun toggleCustomDirectory(uriString: String) = editorController.toggleCustomDirectory(uriString)
    fun setUnlockRepo(value: Boolean) = editorController.setUnlockRepo(value)
    fun setForgetSnapshots(value: Boolean) = editorController.setForgetSnapshots(value)
    fun setPruneRepo(value: Boolean) = editorController.setPruneRepo(value)
    fun setCheckRepo(value: Boolean) = editorController.setCheckRepo(value)
    fun toggleBackupTag(tagName: String) = editorController.toggleBackupTag(tagName)

    suspend fun createTag(name: String, colorArgb: Int): Result<BackupTag> {
        val repoId = currentSelectedRepoId()
            ?: return Result.failure(IllegalStateException("No repository selected"))
        return editorController.createTag(repoId, name, colorArgb)
    }

    override suspend fun createForgetTag(name: String, colorArgb: Int): Result<BackupTag> {
        val repoId = currentSelectedRepoId()
            ?: return Result.failure(IllegalStateException("No repository selected"))
        return editorController.createTag(repoId, name, colorArgb, selectInBackup = false, selectInForget = true)
    }

    override suspend fun updateTagColor(name: String, colorArgb: Int): Result<BackupTag> {
        val repoId = currentSelectedRepoId()
            ?: return Result.failure(IllegalStateException("No repository selected"))
        return editorController.updateTagColor(repoId, name, colorArgb)
    }

    // Runs in viewModelScope: the tag sheet's scope is cancelled on rotation or dismissal, which would
    // stop the snapshot rewrite midway and skip the local tag delete.
    override suspend fun deleteTag(name: String, removeFromSnapshots: Boolean): Result<Unit> =
        viewModelScope.async { deleteTagNow(name, removeFromSnapshots) }.await()

    private suspend fun deleteTagNow(name: String, removeFromSnapshots: Boolean): Result<Unit> {
        val repoId = currentSelectedRepoId()
            ?: return Result.failure(IllegalStateException("No repository selected"))
        if (removeFromSnapshots) {
            tagRepository.checkTagDeletable(repoId).onFailure { return Result.failure(it) }
        }
        if (removeFromSnapshots) {
            val metadataRepo = (application as? io.github.hddq.restoid.RestoidApplication)?.metadataRepository
                ?: return Result.failure(IllegalStateException("MetadataRepository unavailable"))
            val removeResult = repositoriesRepository.removeTagFromAllSnapshots(
                tagName = name,
                resticRepository = resticRepository,
                metadataRepository = metadataRepo
            )
            if (removeResult.isFailure) {
                return Result.failure(removeResult.exceptionOrNull() ?: IllegalStateException("Failed to remove tag from snapshots"))
            }
        }
        val result = editorController.deleteTag(repoId, name)
        if (result.isSuccess) {
            refreshPresets()
        }
        return result
    }

    private fun currentSelectedRepoId(): String? {
        val repoKey = repositoriesRepository.selectedRepository.value ?: return null
        return repositoriesRepository.getRepositoryByKey(repoKey)?.id
    }

    private companion object {
        private val persistLock = Any()
        private val nextPersistVersion = AtomicLong(0L)
        @Volatile
        private var lastPersistedVersion: Long = 0L
        private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    }
}
