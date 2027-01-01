package io.github.hddq.restoid.ui.snapshot

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AppInfoRepository
import io.github.hddq.restoid.data.MetadataRepository
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.ResticRepository
import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.data.TagRepository
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.ui.shared.AppSortOrder
import io.github.hddq.restoid.ui.shared.SnapshotBackedUpItemsResolver
import io.github.hddq.restoid.ui.shared.sortBackupDetails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class ForgetResult {
    object Idle : ForgetResult()
    object Success : ForgetResult()
    data class Error(val message: String) : ForgetResult()
}

data class SnapshotDetailsUiState(
    val snapshot: SnapshotInfo? = null,
    val metadata: RestoidMetadata? = null,
    val backupDetails: List<BackupDetail> = emptyList(),
    val availableTags: List<BackupTag> = emptyList(),
    val sortOrder: AppSortOrder = AppSortOrder.SIZE_DESCENDING,
    val isLoading: Boolean = false,
    val error: String? = null,
    val showConfirmForgetDialog: Boolean = false,
    val isForgetting: Boolean = false,
    val forgetResult: ForgetResult = ForgetResult.Idle,
    val isUpdatingTags: Boolean = false,
    val updateTagsError: String? = null
)

class SnapshotDetailsViewModel(
    private val application: Application,
    private val repositoriesRepository: RepositoriesRepository,
    private val resticRepository: ResticRepository,
    private val appInfoRepository: AppInfoRepository,
    private val metadataRepository: MetadataRepository,
    private val tagRepository: TagRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SnapshotDetailsUiState())
    val uiState: StateFlow<SnapshotDetailsUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    fun loadSnapshotDetails(snapshotId: String) {
        val current = _uiState.value
        if (current.snapshot?.id == snapshotId && !current.isLoading && current.error == null) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    backupDetails = emptyList(),
                    availableTags = emptyList()
                )
            }
            try {
                val selectedRepoKey = repositoriesRepository.selectedRepository.first()
                val repo = selectedRepoKey?.let { repositoriesRepository.getRepositoryByKey(it) }
                val repoPath = repo?.path
                val password = selectedRepoKey?.let { repositoriesRepository.getRepositoryPassword(it) }
                val repoId = repo?.id

                if (repoPath == null || password == null || repoId == null) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            error = application.getString(R.string.error_repository_password_or_id_not_found)
                        )
                    }
                    return@launch
                }

                val executionEnvironment = repositoriesRepository.getExecutionEnvironmentVariables(selectedRepoKey)
                val resticOptions = repositoriesRepository.getExecutionResticOptions(selectedRepoKey)

                val (tags, loadedMetadata, snapshotResult) = coroutineScope {
                    val tagsDeferred = async(Dispatchers.IO) {
                        metadataRepository.getTags(repoId).orEmpty()
                    }
                    val metadataDeferred = async(Dispatchers.IO) {
                        loadOrRecoverMetadata(
                            repoId = repoId,
                            repoPath = repoPath,
                            password = password,
                            snapshotId = snapshotId,
                            executionEnvironment = executionEnvironment,
                            resticOptions = resticOptions
                        )
                    }
                    val snapshotDeferred = async(Dispatchers.IO) {
                        val cached = resticRepository.getSnapshotsForRepo(repoPath)
                            ?.find { it.id.startsWith(snapshotId) }
                        if (cached != null) {
                            Result.success(cached)
                        } else {
                            resticRepository.getSnapshots(
                                repoPath,
                                password,
                                executionEnvironment,
                                resticOptions
                            ).map { snapshots ->
                                snapshots.find { it.id.startsWith(snapshotId) }
                            }
                        }
                    }
                    Triple(tagsDeferred.await(), metadataDeferred.await(), snapshotDeferred.await())
                }

                snapshotResult.fold(
                    onSuccess = { foundSnapshot ->
                        val details = if (foundSnapshot != null) {
                            buildBackupDetails(foundSnapshot, loadedMetadata, _uiState.value.sortOrder)
                        } else {
                            emptyList()
                        }
                        _uiState.update {
                            it.copy(
                                snapshot = foundSnapshot,
                                metadata = loadedMetadata,
                                backupDetails = details,
                                availableTags = tags,
                                isLoading = false,
                                error = null
                            )
                        }
                    },
                    onFailure = { failure ->
                        _uiState.update {
                            it.copy(
                                metadata = loadedMetadata,
                                availableTags = tags,
                                isLoading = false,
                                error = failure.message
                            )
                        }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    private suspend fun loadOrRecoverMetadata(
        repoId: String,
        repoPath: String,
        password: String,
        snapshotId: String,
        executionEnvironment: Map<String, String>,
        resticOptions: Map<String, String>
    ): RestoidMetadata? {
        val initialMetadata = metadataRepository.getMetadataForSnapshot(repoId, snapshotId)
        var loadedMetadata = initialMetadata

        if (initialMetadata == null) {
            val recoverResult = resticRepository.recoverMetadataFromSnapshot(
                repoPath = repoPath,
                password = password,
                snapshotId = snapshotId,
                environmentVariables = executionEnvironment,
                resticOptions = resticOptions
            )
            recoverResult.onSuccess { recoveredMetadata ->
                metadataRepository.saveMetadataForSnapshot(repoId, snapshotId, recoveredMetadata)
                loadedMetadata = recoveredMetadata
            }.onFailure {
                android.util.Log.e("SnapshotDetailsVM", "Failed to recover metadata: ${it.message}")
            }
        } else if (
            initialMetadata.apps.values.any {
                it.size == 0L && it.detailedSizes.isEmpty() && it.types.any { type ->
                    type !in io.github.hddq.restoid.model.AppMetadata.METADATA_ONLY_BACKUP_TYPES
                }
            } || initialMetadata.customDirectories.values.any { it.size == 0L }
        ) {
            val populatedResult = resticRepository.populateMetadataSizes(
                repoPath = repoPath,
                password = password,
                snapshotId = snapshotId,
                metadata = initialMetadata,
                environmentVariables = executionEnvironment,
                resticOptions = resticOptions
            )
            populatedResult.onSuccess { updatedMetadata ->
                metadataRepository.saveMetadataForSnapshot(repoId, snapshotId, updatedMetadata)
                loadedMetadata = updatedMetadata
            }
        }
        return loadedMetadata
    }

    private suspend fun buildBackupDetails(
        snapshot: SnapshotInfo,
        metadata: RestoidMetadata?,
        sortOrder: AppSortOrder
    ): List<BackupDetail> {
        val appMetadataMap = metadata?.apps ?: emptyMap()
        val packageNames = appMetadataMap.keys.toList()
        if (packageNames.isEmpty()) return emptyList()

        val appInfos = appInfoRepository.getAppInfoForPackages(packageNames)
        return withContext(Dispatchers.Default) {
            val appInfoMap = appInfos.associateBy { it.packageName }
            val itemsResolver = SnapshotBackedUpItemsResolver(application, snapshot.paths)

            val details = appMetadataMap.map { (packageName, appMeta) ->
                val appInfo = appInfoMap[packageName]
                val items = itemsResolver.resolve(packageName, appMeta)

                val isInstalled = appInfo != null && !appInfo.isArchived
                val isDowngrade = appInfo != null && appMeta.versionCode < appInfo.versionCode

                val finalAppInfo = appInfo ?: AppInfo(
                    name = appMeta.appName ?: packageName,
                    packageName = packageName,
                    versionName = appMeta.versionName,
                    versionCode = appMeta.versionCode,
                    icon = application.packageManager.defaultActivityIcon,
                    apkPaths = emptyList(),
                    isSelected = true,
                    firstInstallTime = 0L
                )

                BackupDetail(
                    appInfo = finalAppInfo,
                    backedUpItems = items,
                    versionName = appMeta.versionName,
                    versionCode = appMeta.versionCode,
                    backupSize = appMeta.size,
                    isDowngrade = isDowngrade,
                    isInstalled = isInstalled,
                    detailedSizes = appMeta.detailedSizes,
                    hasApkBackup = itemsResolver.hasApk(packageName)
                )
            }

            sortBackupDetails(details, sortOrder)
        }
    }

    fun setSortOrder(order: AppSortOrder) {
        _uiState.update { state ->
            if (state.sortOrder == order) state
            else state.copy(sortOrder = order, backupDetails = sortBackupDetails(state.backupDetails, order))
        }
    }

    fun onForgetSnapshot() {
        _uiState.update { state ->
            if (state.isForgetting) state
            else state.copy(forgetResult = ForgetResult.Idle, showConfirmForgetDialog = true)
        }
    }

    fun confirmForgetSnapshot() {
        val current = _uiState.value
        if (current.isForgetting) return
        val snapshotToForget = current.snapshot ?: run {
            _uiState.update { it.copy(showConfirmForgetDialog = false) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isForgetting = true, forgetResult = ForgetResult.Idle) }
            try {
                val result = repositoriesRepository.forgetSnapshot(
                    snapshotId = snapshotToForget.id,
                    resticRepository = resticRepository,
                    metadataRepository = metadataRepository
                )
                val forgetOutcome = result.fold(
                    onSuccess = { ForgetResult.Success },
                    onFailure = { ForgetResult.Error(it.message ?: application.getString(R.string.error_unknown)) }
                )
                _uiState.update {
                    it.copy(
                        isForgetting = false,
                        showConfirmForgetDialog = false,
                        forgetResult = forgetOutcome
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isForgetting = false,
                        showConfirmForgetDialog = false,
                        forgetResult = ForgetResult.Error(e.message ?: application.getString(R.string.error_unknown))
                    )
                }
            }
        }
    }

    fun cancelForgetSnapshot() {
        _uiState.update { state ->
            if (state.isForgetting) state else state.copy(showConfirmForgetDialog = false)
        }
    }

    fun dismissForgetError() {
        _uiState.update { it.copy(forgetResult = ForgetResult.Idle) }
    }

    fun clearUpdateTagsError() {
        _uiState.update { it.copy(updateTagsError = null) }
    }

    fun updateSnapshotTags(desiredUserTags: List<String>, onSuccess: () -> Unit) {
        val current = _uiState.value
        if (current.isUpdatingTags || current.isForgetting) return
        val currentSnapshot = current.snapshot ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingTags = true, updateTagsError = null) }
            try {
                val result = repositoriesRepository.updateSnapshotTags(
                    snapshotId = currentSnapshot.id,
                    desiredUserTags = desiredUserTags,
                    resticRepository = resticRepository,
                    metadataRepository = metadataRepository
                )
                result.fold(
                    onSuccess = { updatedSnapshot ->
                        _uiState.update {
                            it.copy(
                                snapshot = updatedSnapshot ?: it.snapshot,
                                isUpdatingTags = false
                            )
                        }
                        onSuccess()
                    },
                    onFailure = { error ->
                        _uiState.update {
                            it.copy(
                                isUpdatingTags = false,
                                updateTagsError = error.message ?: application.getString(R.string.error_unknown)
                            )
                        }
                    }
                )
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isUpdatingTags = false,
                        updateTagsError = e.message ?: application.getString(R.string.error_unknown)
                    )
                }
            }
        }
    }

    suspend fun createTag(name: String, colorArgb: Int): Result<BackupTag> {
        val repoId = currentSelectedRepoId()
            ?: return Result.failure(IllegalStateException(application.getString(R.string.error_repository_password_or_id_not_found)))
        val result = tagRepository.createTag(repoId, name, colorArgb)
        if (result.isSuccess) {
            val tags = tagRepository.getTags(repoId)
            _uiState.update { it.copy(availableTags = tags) }
        }
        return result
    }

    suspend fun updateTagColor(name: String, colorArgb: Int): Result<BackupTag> {
        val repoId = currentSelectedRepoId()
            ?: return Result.failure(IllegalStateException(application.getString(R.string.error_repository_password_or_id_not_found)))
        val result = tagRepository.updateTagColor(repoId, name, colorArgb)
        if (result.isSuccess) {
            val tags = tagRepository.getTags(repoId)
            _uiState.update { it.copy(availableTags = tags) }
        }
        return result
    }

    // Runs in viewModelScope: the tag sheet's scope is cancelled on rotation or dismissal, which would
    // stop the snapshot rewrite midway and skip the local tag delete.
    suspend fun deleteTag(name: String, removeFromSnapshots: Boolean): Result<Unit> =
        viewModelScope.async { deleteTagNow(name, removeFromSnapshots) }.await()

    private suspend fun deleteTagNow(name: String, removeFromSnapshots: Boolean): Result<Unit> {
        val selectedRepoKey = repositoriesRepository.selectedRepository.value
            ?: return Result.failure(IllegalStateException(application.getString(R.string.error_repository_password_or_id_not_found)))
        val repo = repositoriesRepository.getRepositoryByKey(selectedRepoKey)
            ?: return Result.failure(IllegalStateException(application.getString(R.string.error_repository_password_or_id_not_found)))
        val repoId = repo.id
            ?: return Result.failure(IllegalStateException(application.getString(R.string.error_repository_password_or_id_not_found)))

        if (removeFromSnapshots) {
            tagRepository.checkTagDeletable(repoId).onFailure { return Result.failure(it) }
        }
        if (removeFromSnapshots) {
            val removeResult = repositoriesRepository.removeTagFromAllSnapshots(
                tagName = name,
                resticRepository = resticRepository,
                metadataRepository = metadataRepository
            )
            if (removeResult.isFailure) {
                return Result.failure(
                    removeResult.exceptionOrNull()
                        ?: IllegalStateException(application.getString(R.string.restic_failure_update_tags))
                )
            }
            val idMap = removeResult.getOrDefault(emptyMap())
            val currentSnapshotId = _uiState.value.snapshot?.id
            val updatedId = currentSnapshotId?.let { idMap[it] }
            if (updatedId != null) {
                val updatedSnapshot = resticRepository.getSnapshotsForRepo(repo.path)
                    ?.find { it.id == updatedId }
                if (updatedSnapshot != null) {
                    // Publish the replacement snapshot ID immediately before local tag deletion
                    // suspends so cancellation/recreation never leaves the ViewModel targeting the
                    // removed snapshot ID.
                    _uiState.update { it.copy(snapshot = updatedSnapshot) }
                }
            }
        }

        val result = tagRepository.deleteTag(repoId, name)
        if (result.isSuccess) {
            val tags = tagRepository.getTags(repoId)
            _uiState.update { it.copy(availableTags = tags) }
        }
        return result
    }

    private fun currentSelectedRepoId(): String? {
        val repoKey = repositoriesRepository.selectedRepository.value ?: return null
        return repositoriesRepository.getRepositoryByKey(repoKey)?.id
    }
}
