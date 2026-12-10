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
import io.github.hddq.restoid.ui.shared.sortBackupDetails
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed class ForgetResult {
    object Idle : ForgetResult()
    object Success : ForgetResult()
    data class Error(val message: String) : ForgetResult()
}

// Data class to hold the state of restore types
data class RestoreTypes(
    val apk: Boolean = true,
    val data: Boolean = true,
    val deviceProtectedData: Boolean = true,
    val externalData: Boolean = false,
    val obb: Boolean = false,
    val media: Boolean = false
)

class SnapshotDetailsViewModel(
    private val application: Application,
    private val repositoriesRepository: RepositoriesRepository,
    private val resticRepository: ResticRepository,
    private val appInfoRepository: AppInfoRepository,
    private val metadataRepository: MetadataRepository,
    private val tagRepository: TagRepository
) : ViewModel() {

    private val _snapshot = MutableStateFlow<SnapshotInfo?>(null)
    val snapshot = _snapshot.asStateFlow()

    private val _metadata = MutableStateFlow<RestoidMetadata?>(null)
    val metadata = _metadata.asStateFlow()

    private val _backupDetails = MutableStateFlow<List<BackupDetail>>(emptyList())
    val backupDetails = _backupDetails.asStateFlow()

    private val _availableTags = MutableStateFlow<List<BackupTag>>(emptyList())
    val availableTags = _availableTags.asStateFlow()

    private val _sortOrder = MutableStateFlow(AppSortOrder.SIZE_DESCENDING)
    val sortOrder = _sortOrder.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val _showConfirmForgetDialog = MutableStateFlow(false)
    val showConfirmForgetDialog = _showConfirmForgetDialog.asStateFlow()

    private val _isForgetting = MutableStateFlow(false)
    val isForgetting = _isForgetting.asStateFlow()

    private val _forgetResult = MutableStateFlow<ForgetResult>(ForgetResult.Idle)
    val forgetResult = _forgetResult.asStateFlow()

    private val _isUpdatingTags = MutableStateFlow(false)
    val isUpdatingTags = _isUpdatingTags.asStateFlow()

    private val _updateTagsError = MutableStateFlow<String?>(null)
    val updateTagsError = _updateTagsError.asStateFlow()

    private val _restoreTypes = MutableStateFlow(RestoreTypes())
    val restoreTypes = _restoreTypes.asStateFlow()


    fun loadSnapshotDetails(snapshotId: String) {
        if (_snapshot.value?.id == snapshotId && !_isLoading.value && _error.value == null) return
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            _backupDetails.value = emptyList() // Clear previous details
            _availableTags.value = emptyList()
            try {
                val selectedRepoKey = repositoriesRepository.selectedRepository.first()
                val repo = selectedRepoKey?.let { repositoriesRepository.getRepositoryByKey(it) }
                val repoPath = repo?.path
                val password = selectedRepoKey?.let { repositoriesRepository.getRepositoryPassword(it) }
                val repoId = repo?.id


                if (repoPath != null && password != null && repoId != null) {
                    _availableTags.value = metadataRepository.getTags(repoId)
                    val initialMetadata = metadataRepository.getMetadataForSnapshot(repoId, snapshotId)
                    var loadedMetadata = initialMetadata
                    
                    val executionEnvironment = repositoriesRepository.getExecutionEnvironmentVariables(selectedRepoKey)
                    val resticOptions = repositoriesRepository.getExecutionResticOptions(selectedRepoKey)

                    if (initialMetadata == null) {
                        // Attempt to recover metadata from the repository and calculate sizes in one pass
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

                    _metadata.value = loadedMetadata

                    val result = resticRepository.getSnapshots(repoPath, password, executionEnvironment, resticOptions)
                    result.onSuccess { snapshots ->
                        val foundSnapshot = snapshots.find { it.id.startsWith(snapshotId) }
                        _snapshot.value = foundSnapshot
                        foundSnapshot?.let { processSnapshot(it, loadedMetadata) }
                    }.onFailure {
                        _error.value = it.message
                    }
                } else {
                    _error.value = application.getString(R.string.error_repository_password_or_id_not_found)
                }
            } catch (e: Exception) {
                _error.value = e.message
            } finally {
                _isLoading.value = false
            }
        }
    }

    private suspend fun processSnapshot(snapshot: SnapshotInfo, metadata: RestoidMetadata?) {
        val appMetadataMap = metadata?.apps ?: emptyMap()
        val packageNames = appMetadataMap.keys.toList()

        if (packageNames.isEmpty()) {
            _backupDetails.value = emptyList()
            return
        }

        val appInfos = appInfoRepository.getAppInfoForPackages(packageNames)
        val appInfoMap = appInfos.associateBy { it.packageName }

        val details = appMetadataMap.map { (packageName, appMeta) ->
            val appInfo = appInfoMap[packageName]
            val items = findBackedUpItems(
                snapshot = snapshot,
                pkg = packageName,
                hasPermissionBackup = appMeta.grantedRuntimePermissions.isNotEmpty(),
                hasSpecialAccessBackup = appMeta.hasSpecialAccessBackup(),
                hasAccessibilityBackup = appMeta.hasAccessibilityBackup(),
                hasSsaidBackup = appMeta.hasSsaidBackup()
            )

            val isInstalled = appInfo != null
            val isDowngrade = if (isInstalled) {
                appMeta.versionCode < appInfo.versionCode
            } else {
                false
            }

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

            BackupDetail(finalAppInfo, items, appMeta.versionName, appMeta.versionCode, appMeta.size, isDowngrade, isInstalled, appMeta.detailedSizes)
        }

        _backupDetails.value = sortBackupDetails(details, _sortOrder.value)
    }

    fun setSortOrder(order: AppSortOrder) {
        if (_sortOrder.value == order) return

        _sortOrder.value = order
        _backupDetails.update { details -> sortBackupDetails(details, order) }
    }

    private fun findBackedUpItems(
        snapshot: SnapshotInfo,
        pkg: String,
        hasPermissionBackup: Boolean,
        hasSpecialAccessBackup: Boolean,
        hasAccessibilityBackup: Boolean,
        hasSsaidBackup: Boolean
    ): List<String> {
        val items = mutableListOf<String>()
        snapshot.paths.forEach { path ->
            when {
                (path.startsWith("/data/app/") && path.contains("/${pkg}-")) -> if (!items.contains(application.getString(R.string.backup_type_apk))) items.add(application.getString(R.string.backup_type_apk))
                path == "/data/data/$pkg" || path.matches(Regex("^/data/user/\\d+/${Regex.escape(pkg)}$")) -> if (!items.contains(application.getString(R.string.backup_type_data))) items.add(application.getString(R.string.backup_type_data))
                path.matches(Regex("^/data/user_de/\\d+/${Regex.escape(pkg)}$")) -> if (!items.contains(application.getString(R.string.backup_type_device_protected_data))) items.add(application.getString(R.string.backup_type_device_protected_data))
                path.matches(Regex("^/storage/emulated/\\d+/Android/data/${Regex.escape(pkg)}$")) -> if (!items.contains(application.getString(R.string.backup_type_external_data))) items.add(application.getString(R.string.backup_type_external_data))
                path.matches(Regex("^/storage/emulated/\\d+/Android/obb/${Regex.escape(pkg)}$")) -> if (!items.contains(application.getString(R.string.backup_item_obb))) items.add(application.getString(R.string.backup_item_obb))
                path.matches(Regex("^/storage/emulated/\\d+/Android/media/${Regex.escape(pkg)}$")) -> if (!items.contains(application.getString(R.string.backup_item_media))) items.add(application.getString(R.string.backup_item_media))
            }
        }
        if (hasPermissionBackup && !items.contains(application.getString(R.string.backup_item_permissions))) {
            items.add(application.getString(R.string.backup_item_permissions))
        }
        if (hasSpecialAccessBackup && !items.contains(application.getString(R.string.backup_item_special_access))) {
            items.add(application.getString(R.string.backup_item_special_access))
        }
        if (hasAccessibilityBackup && !items.contains(application.getString(R.string.backup_item_accessibility))) {
            items.add(application.getString(R.string.backup_item_accessibility))
        }
        if (hasSsaidBackup && !items.contains(application.getString(R.string.backup_item_ssaid))) {
            items.add(application.getString(R.string.backup_item_ssaid))
        }
        return if (items.isNotEmpty()) items else listOf(application.getString(R.string.backup_item_unknown))
    }


    fun toggleRestoreAppSelection(packageName: String) {
        _backupDetails.update { currentDetails ->
            currentDetails.map { detail ->
                if (detail.appInfo.packageName == packageName) {
                    detail.copy(appInfo = detail.appInfo.copy(isSelected = !detail.appInfo.isSelected))
                } else {
                    detail
                }
            }
        }
    }

    fun toggleAllRestoreSelection() {
        _backupDetails.update { currentDetails ->
            // If any app is not selected, select all. Otherwise, deselect all.
            val shouldSelectAll = currentDetails.any { !it.appInfo.isSelected }
            currentDetails.map { detail ->
                detail.copy(appInfo = detail.appInfo.copy(isSelected = shouldSelectAll))
            }
        }
    }

    fun onForgetSnapshot() {
        if (_isForgetting.value) return
        _forgetResult.value = ForgetResult.Idle
        _showConfirmForgetDialog.value = true
    }

    fun confirmForgetSnapshot() {
        if (_isForgetting.value) return
        val snapshotToForget = _snapshot.value ?: run {
            _showConfirmForgetDialog.value = false
            return
        }

        viewModelScope.launch {
            _isForgetting.value = true
            _forgetResult.value = ForgetResult.Idle
            try {
                val result = repositoriesRepository.forgetSnapshot(
                    snapshotId = snapshotToForget.id,
                    resticRepository = resticRepository,
                    metadataRepository = metadataRepository
                )
                result.fold(
                    onSuccess = {
                        _forgetResult.value = ForgetResult.Success
                    },
                    onFailure = {
                        _forgetResult.value = ForgetResult.Error(it.message ?: application.getString(R.string.error_unknown))
                    }
                )
            } catch (e: Exception) {
                _forgetResult.value = ForgetResult.Error(e.message ?: application.getString(R.string.error_unknown))
            } finally {
                _isForgetting.value = false
                _showConfirmForgetDialog.value = false
            }
        }
    }

    fun cancelForgetSnapshot() {
        if (!_isForgetting.value) {
            _showConfirmForgetDialog.value = false
        }
    }

    fun dismissForgetError() {
        _forgetResult.value = ForgetResult.Idle
    }

    fun clearUpdateTagsError() {
        _updateTagsError.value = null
    }

    fun updateSnapshotTags(desiredUserTags: List<String>, onSuccess: () -> Unit) {
        if (_isUpdatingTags.value || _isForgetting.value) return
        val currentSnapshot = _snapshot.value ?: return

        viewModelScope.launch {
            _isUpdatingTags.value = true
            _updateTagsError.value = null
            try {
                val result = repositoriesRepository.updateSnapshotTags(
                    snapshotId = currentSnapshot.id,
                    desiredUserTags = desiredUserTags,
                    resticRepository = resticRepository,
                    metadataRepository = metadataRepository
                )
                result.fold(
                    onSuccess = { updatedSnapshot ->
                        if (updatedSnapshot != null) {
                            _snapshot.value = updatedSnapshot
                        }
                        onSuccess()
                    },
                    onFailure = { error ->
                        _updateTagsError.value = error.message ?: application.getString(R.string.error_unknown)
                    }
                )
            } catch (e: Exception) {
                _updateTagsError.value = e.message ?: application.getString(R.string.error_unknown)
            } finally {
                _isUpdatingTags.value = false
            }
        }
    }

    suspend fun createTag(name: String, colorArgb: Int): Result<BackupTag> {
        val repoId = currentSelectedRepoId()
            ?: return Result.failure(IllegalStateException(application.getString(R.string.error_repository_password_or_id_not_found)))
        val result = tagRepository.createTag(repoId, name, colorArgb)
        if (result.isSuccess) {
            _availableTags.value = tagRepository.getTags(repoId)
        }
        return result
    }

    suspend fun updateTagColor(name: String, colorArgb: Int): Result<BackupTag> {
        val repoId = currentSelectedRepoId()
            ?: return Result.failure(IllegalStateException(application.getString(R.string.error_repository_password_or_id_not_found)))
        val result = tagRepository.updateTagColor(repoId, name, colorArgb)
        if (result.isSuccess) {
            _availableTags.value = tagRepository.getTags(repoId)
        }
        return result
    }

    suspend fun deleteTag(name: String, removeFromSnapshots: Boolean): Result<Unit> {
        val selectedRepoKey = repositoriesRepository.selectedRepository.value
            ?: return Result.failure(IllegalStateException(application.getString(R.string.error_repository_password_or_id_not_found)))
        val repo = repositoriesRepository.getRepositoryByKey(selectedRepoKey)
            ?: return Result.failure(IllegalStateException(application.getString(R.string.error_repository_password_or_id_not_found)))
        val repoId = repo.id
            ?: return Result.failure(IllegalStateException(application.getString(R.string.error_repository_password_or_id_not_found)))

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
            val currentSnapshotId = _snapshot.value?.id
            val updatedId = currentSnapshotId?.let { idMap[it] }
            if (updatedId != null) {
                val updatedSnapshot = resticRepository.getSnapshotsForRepo(repo.path)
                    ?.find { it.id == updatedId }
                if (updatedSnapshot != null) {
                    _snapshot.value = updatedSnapshot
                }
            }
        }

        val result = tagRepository.deleteTag(repoId, name)
        if (result.isSuccess) {
            _availableTags.value = tagRepository.getTags(repoId)
        }
        return result
    }

    private fun currentSelectedRepoId(): String? {
        val repoKey = repositoriesRepository.selectedRepository.value ?: return null
        return repositoriesRepository.getRepositoryByKey(repoKey)?.id
    }

    // --- Restore Type Toggles ---
    fun setRestoreApk(value: Boolean) = _restoreTypes.update { it.copy(apk = value) }
    fun setRestoreData(value: Boolean) = _restoreTypes.update { it.copy(data = value) }
    fun setRestoreDeviceProtectedData(value: Boolean) = _restoreTypes.update { it.copy(deviceProtectedData = value) }
    fun setRestoreExternalData(value: Boolean) = _restoreTypes.update { it.copy(externalData = value) }
    fun setRestoreObb(value: Boolean) = _restoreTypes.update { it.copy(obb = value) }
    fun setRestoreMedia(value: Boolean) = _restoreTypes.update { it.copy(media = value) }
}
