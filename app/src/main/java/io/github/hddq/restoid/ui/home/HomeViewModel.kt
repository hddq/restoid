package io.github.hddq.restoid.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AppInfoRepository
import io.github.hddq.restoid.data.LocalRepository
import io.github.hddq.restoid.data.MetadataRepository
import io.github.hddq.restoid.data.OperationRuntimeState
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.ResticBinaryManager
import io.github.hddq.restoid.data.ResticRepository
import io.github.hddq.restoid.data.ResticState
import io.github.hddq.restoid.data.RootRepository
import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.data.StoragePermissionRepository
import io.github.hddq.restoid.data.StoragePermissionState
import io.github.hddq.restoid.data.TagRepository
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.model.BackupTagRules
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.work.OperationWorkRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SnapshotWithMetadata(
    val snapshotInfo: SnapshotInfo,
    val metadata: RestoidMetadata?
)

private data class SelectedRepoSnapshotState(
    val repoKey: String?,
    val repos: List<LocalRepository>,
    val snapshots: List<SnapshotInfo>?
)

enum class HomeAuthFailure {
    REPOSITORY_PASSWORD,
    SFTP_PASSWORD,
    REST_CREDENTIALS,
    S3_CREDENTIALS
}

enum class HomeCredentialPrompt {
    REPOSITORY_PASSWORD,
    SFTP_PASSWORD,
    REST_CREDENTIALS,
    S3_CREDENTIALS
}

sealed interface CredentialPrompt {
    val repoKey: String
    data class Password(override val repoKey: String) : CredentialPrompt
    data class Sftp(
        override val repoKey: String,
        val keyAuthRequired: Boolean,
        val keyPassphraseRequired: Boolean
    ) : CredentialPrompt
    data class Rest(override val repoKey: String) : CredentialPrompt
    data class S3(override val repoKey: String) : CredentialPrompt
}

data class HomeUiState(
    val snapshotsWithMetadata: List<SnapshotWithMetadata> = emptyList(),
    val appInfoMap: Map<String, List<AppInfo>> = emptyMap(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val isMissingLocalPermissions: Boolean = false,
    val authFailure: HomeAuthFailure? = null,
    val openPrompt: HomeCredentialPrompt? = null,
    val selectedRepo: String? = null,
    val resticState: ResticState = ResticState.Idle,
    val credentialPrompt: CredentialPrompt? = null,
    val isRepoReady: Boolean = false,
    val activeOperation: OperationRuntimeState = OperationRuntimeState(),
    val snapshotsPendingForget: List<String> = emptyList(),
    val selectedSnapshotIds: Set<String> = emptySet(),
    val isForgettingSnapshot: Boolean = false,
    val forgetSnapshotError: String? = null,
    val isUpdatingTags: Boolean = false,
    val updateTagsError: String? = null,
    val bulkTagDraft: BulkTagDraft? = null,
    val repoTagsByName: Map<String, BackupTag> = emptyMap(),
    val selectedFilterTags: Set<String> = emptySet()
)

enum class BulkTagSelectionState {
    SELECTED,
    PARTIAL,
    UNSELECTED
}

data class BulkTagDraft(
    val initialStates: Map<String, BulkTagSelectionState>,
    val currentStates: Map<String, BulkTagSelectionState>,
    val initialTagCounts: Map<String, Int>,
    val canonicalNames: Map<String, String>,
    val totalSnapshots: Int
) {
    val allTagNames: List<String>
        get() = canonicalNames.values.toList()
    val selectedTags: List<String>
        get() = currentStates.entries
            .filter { it.value == BulkTagSelectionState.SELECTED }
            .mapNotNull { canonicalNames[it.key] }

    val partialTags: Set<String>
        get() = currentStates.entries
            .filter { it.value == BulkTagSelectionState.PARTIAL }
            .mapNotNullTo(linkedSetOf()) { canonicalNames[it.key] }

    fun partialCountFor(tagName: String): Int? {
        val key = BackupTagRules.normalizeTagName(tagName).lowercase()
        return if (currentStates[key] == BulkTagSelectionState.PARTIAL) {
            initialTagCounts[key]
        } else {
            null
        }
    }

    fun toggle(tagName: String): BulkTagDraft {
        val normalized = BackupTagRules.normalizeTagName(tagName)
        if (normalized.isEmpty()) return this
        val key = normalized.lowercase()
        val initial = initialStates[key] ?: BulkTagSelectionState.UNSELECTED
        val current = currentStates[key] ?: BulkTagSelectionState.UNSELECTED
        val next = when (current) {
            BulkTagSelectionState.PARTIAL -> BulkTagSelectionState.SELECTED
            BulkTagSelectionState.SELECTED -> BulkTagSelectionState.UNSELECTED
            BulkTagSelectionState.UNSELECTED -> if (initial == BulkTagSelectionState.PARTIAL) {
                BulkTagSelectionState.PARTIAL
            } else {
                BulkTagSelectionState.SELECTED
            }
        }
        return copy(
            currentStates = currentStates + (key to next),
            canonicalNames = if (key in canonicalNames) canonicalNames else canonicalNames + (key to normalized)
        )
    }

    fun withCreatedTag(tagName: String): BulkTagDraft {
        val normalized = BackupTagRules.normalizeTagName(tagName)
        if (normalized.isEmpty()) return this
        val key = normalized.lowercase()
        return copy(
            initialStates = if (key in initialStates) initialStates else initialStates + (key to BulkTagSelectionState.UNSELECTED),
            currentStates = currentStates + (key to BulkTagSelectionState.SELECTED),
            canonicalNames = canonicalNames + (key to normalized)
        )
    }

    fun withDeletedTag(tagName: String, removedFromSnapshots: Boolean): BulkTagDraft {
        val key = BackupTagRules.normalizeTagName(tagName).lowercase()
        if (key.isEmpty()) return this
        if (removedFromSnapshots) {
            return copy(
                initialStates = initialStates - key,
                currentStates = currentStates - key,
                initialTagCounts = initialTagCounts - key,
                canonicalNames = canonicalNames - key
            )
        }
        val initial = initialStates[key] ?: BulkTagSelectionState.UNSELECTED
        val current = currentStates[key] ?: BulkTagSelectionState.UNSELECTED
        return if (initial == BulkTagSelectionState.UNSELECTED && current == BulkTagSelectionState.UNSELECTED) {
            copy(
                initialStates = initialStates - key,
                currentStates = currentStates - key,
                initialTagCounts = initialTagCounts - key,
                canonicalNames = canonicalNames - key
            )
        } else {
            this
        }
    }

    fun computeDelta(): Pair<List<String>, List<String>> {
        val addTags = mutableListOf<String>()
        val removeTags = mutableListOf<String>()
        for ((key, current) in currentStates) {
            val initial = initialStates[key] ?: BulkTagSelectionState.UNSELECTED
            if (current == initial) continue
            val name = canonicalNames[key] ?: continue
            when (current) {
                BulkTagSelectionState.SELECTED -> addTags.add(name)
                BulkTagSelectionState.UNSELECTED -> removeTags.add(name)
                BulkTagSelectionState.PARTIAL -> Unit
            }
        }
        return addTags to removeTags
    }

    val hasChanges: Boolean
        get() = computeDelta().let { (add, remove) -> add.isNotEmpty() || remove.isNotEmpty() }
}

internal fun buildBulkTagDraft(
    snapshots: List<SnapshotInfo>,
    availableTags: List<BackupTag>
): BulkTagDraft {
    val totalSnapshots = snapshots.size
    val counts = linkedMapOf<String, Int>()
    val canonicalNames = linkedMapOf<String, String>()

    availableTags.forEach { tag ->
        val normalized = BackupTagRules.normalizeTagName(tag.name)
        if (normalized.isNotEmpty()) {
            canonicalNames.putIfAbsent(normalized.lowercase(), normalized)
        }
    }

    snapshots.forEach { snapshot ->
        val seenInSnapshot = hashSetOf<String>()
        BackupTagRules.filterUserTags(snapshot.tags).forEach { tagName ->
            val key = tagName.lowercase()
            if (seenInSnapshot.add(key)) {
                counts[key] = (counts[key] ?: 0) + 1
                canonicalNames.putIfAbsent(key, tagName)
            }
        }
    }

    val states = linkedMapOf<String, BulkTagSelectionState>()
    canonicalNames.keys.forEach { key ->
        val count = counts[key] ?: 0
        states[key] = when {
            totalSnapshots > 0 && count >= totalSnapshots -> BulkTagSelectionState.SELECTED
            count > 0 -> BulkTagSelectionState.PARTIAL
            else -> BulkTagSelectionState.UNSELECTED
        }
    }

    return BulkTagDraft(
        initialStates = states,
        currentStates = states,
        initialTagCounts = counts,
        canonicalNames = canonicalNames,
        totalSnapshots = totalSnapshots
    )
}

internal fun extractAvailableFilterTags(snapshots: List<SnapshotWithMetadata>): List<String> {
    return snapshots
        .asSequence()
        .flatMap { BackupTagRules.filterUserTags(it.snapshotInfo.tags).asSequence() }
        .distinct()
        .sortedWith(String.CASE_INSENSITIVE_ORDER)
        .toList()
}

internal fun filterSnapshotsByTags(
    snapshots: List<SnapshotWithMetadata>,
    selectedTags: Set<String>
): List<SnapshotWithMetadata> {
    if (selectedTags.isEmpty()) return snapshots
    return snapshots.filter { item ->
        val userTags = BackupTagRules.filterUserTags(item.snapshotInfo.tags)
        selectedTags.all { it in userTags }
    }
}

class HomeViewModel(
    private val context: android.content.Context,
    private val repositoriesRepository: RepositoriesRepository,
    private val resticBinaryManager: ResticBinaryManager, // Use Manager for state
    private val resticRepository: ResticRepository,
    private val appInfoRepository: AppInfoRepository,
    private val metadataRepository: MetadataRepository,
    private val operationWorkRepository: OperationWorkRepository,
    private val rootRepository: RootRepository,
    private val storagePermissionRepository: StoragePermissionRepository,
    private val tagRepository: TagRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState = _uiState.asStateFlow()
    private val refreshTrigger = MutableStateFlow(0)
    private var lastObservedRepoKey: String? = null
    private var tagReadSequence = 0L
    private var loadAppInfoJob: Job? = null
    private var lastLoadedPackageSet: Set<String> = emptySet()
    private var cachedAppInfoByPackage: Map<String, AppInfo> = emptyMap()

    init {
        viewModelScope.launch {
            repositoriesRepository.loadRepositories()
            resticBinaryManager.checkResticStatus()
        }

        viewModelScope.launch {
            operationWorkRepository.operationState.collect { operationState ->
                _uiState.update { it.copy(activeOperation = operationState) }
            }
        }

        val selectedRepoSnapshotState = combine(
            repositoriesRepository.selectedRepository,
            repositoriesRepository.repositories,
            resticRepository.snapshotsByRepoPath
        ) { repoKey, repos, snapshotsByRepoPath ->
            val selectedRepository = repoKey?.let { key ->
                repos.find { repositoriesRepository.repositoryKey(it) == key }
                    ?: repositoriesRepository.getRepositoryByKey(key)
            }
            val snapshots = selectedRepository?.path?.let { snapshotsByRepoPath[it] }
            SelectedRepoSnapshotState(
                repoKey = repoKey,
                repos = repos,
                snapshots = snapshots
            )
        }.distinctUntilChanged()

        val localAccessState = combine(
            rootRepository.hasRoot,
            storagePermissionRepository.permissionState
        ) { hasRoot, storageState ->
            hasRoot || storageState is StoragePermissionState.Granted || storagePermissionRepository.hasStoragePermission()
        }.distinctUntilChanged()

        combine(
            selectedRepoSnapshotState,
            resticBinaryManager.resticState, // Observe state from Manager
            refreshTrigger,
            localAccessState
        ) { (repoKey, repos, snapshots), restic, _, hasLocalRepoAccess ->

            val selectedRepository = repoKey?.let { key ->
                repos.find { repositoriesRepository.repositoryKey(it) == key }
                    ?: repositoriesRepository.getRepositoryByKey(key)
            }
            val repoPath = selectedRepository?.path
            val env = repoKey?.let { repositoriesRepository.getExecutionEnvironmentVariables(it) }.orEmpty()
            val resticOptions = repoKey?.let { repositoriesRepository.getExecutionResticOptions(it) }.orEmpty()
            val isRepoSwitch = repoKey != lastObservedRepoKey

            val hasLocalAccess = selectedRepository?.backendType != RepositoryBackendType.LOCAL || hasLocalRepoAccess
            val hasRepositoryPassword = repoKey?.let { repositoriesRepository.hasRepositoryPassword(it) } ?: false
            val hasSftpCredentials = if (selectedRepository?.backendType == RepositoryBackendType.SFTP) {
                repositoriesRepository.hasSftpCredentials(repositoriesRepository.repositoryKey(selectedRepository))
            } else {
                true
            }
            val hasRestCredentials = if (
                selectedRepository?.backendType == RepositoryBackendType.REST &&
                selectedRepository.restAuthRequired
            ) {
                repositoriesRepository.hasRestCredentials(repositoriesRepository.repositoryKey(selectedRepository))
            } else {
                true
            }
            val hasS3Credentials = if (
                selectedRepository?.backendType == RepositoryBackendType.S3 &&
                selectedRepository.s3AuthRequired
            ) {
                repositoriesRepository.hasS3Credentials(repositoriesRepository.repositoryKey(selectedRepository))
            } else {
                true
            }

            val isRepoReady =
                repoKey != null &&
                    restic is ResticState.Installed &&
                    hasLocalAccess &&
                    hasRepositoryPassword &&
                    hasSftpCredentials &&
                    hasRestCredentials &&
                    hasS3Credentials

            _uiState.update {
                it.copy(
                    selectedRepo = repoKey,
                    resticState = restic,
                    isRepoReady = isRepoReady
                )
            }

            if (isRepoSwitch) {
                lastObservedRepoKey = repoKey
                val canLoadSelectedRepo = repoPath != null && restic is ResticState.Installed

                if (canLoadSelectedRepo && !hasLocalAccess) {
                    _uiState.update { it.copy(repoTagsByName = emptyMap(), selectedFilterTags = emptySet()) }
                    showMissingLocalPermissionsError()
                    return@combine
                }

                if (snapshots != null && canLoadSelectedRepo) {
                    // Stale-while-revalidate: keep target repo's cached snapshots visible immediately
                    // while refreshing silently in the background.
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = null,
                            isMissingLocalPermissions = false,
                            authFailure = null,
                            openPrompt = null,
                            credentialPrompt = null,
                            snapshotsPendingForget = emptyList(),
                            selectedSnapshotIds = emptySet(),
                            isForgettingSnapshot = false,
                            forgetSnapshotError = null,
                            isUpdatingTags = false,
                            updateTagsError = null,
                            bulkTagDraft = null,
                            selectedFilterTags = emptySet()
                        )
                    }
                    loadSnapshots(repoPath, env, resticOptions, repoKey, restic)
                } else {
                    _uiState.update {
                        it.copy(
                            snapshotsWithMetadata = emptyList(),
                            appInfoMap = emptyMap(),
                            isLoading = canLoadSelectedRepo,
                            isRefreshing = false,
                            error = null,
                            isMissingLocalPermissions = false,
                            authFailure = null,
                            openPrompt = null,
                            credentialPrompt = null,
                            snapshotsPendingForget = emptyList(),
                            selectedSnapshotIds = emptySet(),
                            isForgettingSnapshot = false,
                            forgetSnapshotError = null,
                            isUpdatingTags = false,
                            updateTagsError = null,
                            bulkTagDraft = null,
                            repoTagsByName = emptyMap(),
                            selectedFilterTags = emptySet()
                        )
                    }

                    if (canLoadSelectedRepo) {
                        loadSnapshots(repoPath, env, resticOptions, repoKey, restic)
                    }

                    return@combine
                }
            }

            if (repoPath == null || restic !is ResticState.Installed) {
                resticRepository.clearSnapshots(repoPath)
                _uiState.update {
                    it.copy(
                        snapshotsWithMetadata = emptyList(),
                        appInfoMap = emptyMap(),
                        isLoading = false,
                        error = null,
                        authFailure = null,
                        openPrompt = null,
                        credentialPrompt = null,
                        snapshotsPendingForget = emptyList(),
                        selectedSnapshotIds = emptySet(),
                        isForgettingSnapshot = false,
                        forgetSnapshotError = null,
                        isUpdatingTags = false,
                        updateTagsError = null,
                        bulkTagDraft = null,
                        repoTagsByName = emptyMap(),
                        selectedFilterTags = emptySet()
                    )
                }
                return@combine
            }

            if (!hasLocalAccess) {
                resticRepository.clearSnapshots(repoPath)
                showMissingLocalPermissionsError()
                return@combine
            }

            if (snapshots == null) {
                if (!_uiState.value.isRefreshing) {
                    _uiState.update { it.copy(isLoading = true, error = null, isMissingLocalPermissions = false, openPrompt = null) }
                }
                loadSnapshots(repoPath, env, resticOptions, repoKey, restic)
                return@combine
            }

            _uiState.update {
                it.copy(
                    isLoading = false,
                    error = null,
                    isMissingLocalPermissions = false,
                    authFailure = null,
                    openPrompt = null,
                    credentialPrompt = null
                )
            }

            val repo = repos.find { repositoriesRepository.repositoryKey(it) == repoKey }
            if (repo?.id == null) {
                // repoPath is guaranteed not null here because of the check above
                val errorMsg = context.getString(R.string.home_error_repository_id_not_found)
                _uiState.update {
                    it.copy(
                        snapshotsWithMetadata = emptyList(),
                        appInfoMap = emptyMap(),
                        error = errorMsg,
                        authFailure = null,
                        openPrompt = null,
                        snapshotsPendingForget = emptyList(),
                        selectedSnapshotIds = emptySet(),
                        isForgettingSnapshot = false,
                        forgetSnapshotError = null,
                        isUpdatingTags = false,
                        updateTagsError = null,
                        bulkTagDraft = null,
                        repoTagsByName = emptyMap(),
                        selectedFilterTags = emptySet()
                    )
                }
                return@combine
            }

            val filteredSnapshots = snapshots.filter { it.tags.contains("restoid") && it.tags.contains("backup") }

            val snapshotsWithMetadata = filteredSnapshots.map { snapshot ->
                val metadata = metadataRepository.getMetadataForSnapshot(repo.id, snapshot.id)
                SnapshotWithMetadata(snapshot, metadata)
            }
            val tagSeq = ++tagReadSequence
            val repoTagsByName = tagRepository.getTags(repo.id).associateBy { it.name }
            val availableTags = extractAvailableFilterTags(snapshotsWithMetadata).toSet()
            val availableSnapshotIds = snapshotsWithMetadata.mapTo(mutableSetOf()) { it.snapshotInfo.id }

            _uiState.update {
                it.copy(
                    snapshotsWithMetadata = snapshotsWithMetadata,
                    repoTagsByName = if (tagSeq == tagReadSequence) repoTagsByName else it.repoTagsByName,
                    selectedFilterTags = it.selectedFilterTags.filterTo(mutableSetOf()) { tag -> tag in availableTags },
                    selectedSnapshotIds = it.selectedSnapshotIds.filterTo(mutableSetOf()) { id -> id in availableSnapshotIds }
                )
            }
            loadAppInfoForSnapshots(snapshotsWithMetadata)

        }.launchIn(viewModelScope)
    }

    private fun loadSnapshots(
        repoPath: String?,
        environmentVariables: Map<String, String>,
        resticOptions: Map<String, String>,
        repoKey: String?,
        resticState: ResticState
    ) {
        if (repoPath == null || repoKey == null || resticState !is ResticState.Installed) {
            _uiState.update {
                it.copy(
                    snapshotsWithMetadata = emptyList(),
                    appInfoMap = emptyMap(),
                    isLoading = false,
                    authFailure = null,
                    openPrompt = null
                )
            }
            return
        }

        val repository = repositoriesRepository.getRepositoryByKey(repoKey)
            ?: run {
                _uiState.update {
                    it.copy(
                        snapshotsWithMetadata = emptyList(),
                        appInfoMap = emptyMap(),
                        isLoading = false,
                        authFailure = null,
                        openPrompt = null
                    )
                }
                return
            }

        viewModelScope.launch {
            if (repository.backendType == RepositoryBackendType.LOCAL && !hasLocalRepositoryAccess()) {
                if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
                showMissingLocalPermissionsError()
                return@launch
            }

            if (repository.backendType == RepositoryBackendType.SFTP && !repositoriesRepository.hasSftpCredentials(repoKey)) {
                if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = null,
                        authFailure = null,
                        openPrompt = null,
                        credentialPrompt = CredentialPrompt.Sftp(repoKey, repository.sftpKeyAuthRequired, repository.sftpKeyPassphraseRequired)
                    )
                }
                return@launch
            }

            if (
                repository.backendType == RepositoryBackendType.REST &&
                repository.restAuthRequired &&
                !repositoriesRepository.hasRestCredentials(repoKey)
            ) {
                if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = null,
                        authFailure = null,
                        openPrompt = null,
                        credentialPrompt = CredentialPrompt.Rest(repoKey)
                    )
                }
                return@launch
            }

            if (
                repository.backendType == RepositoryBackendType.S3 &&
                repository.s3AuthRequired &&
                !repositoriesRepository.hasS3Credentials(repoKey)
            ) {
                if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = null,
                        authFailure = null,
                        openPrompt = null,
                        credentialPrompt = CredentialPrompt.S3(repoKey)
                    )
                }
                return@launch
            }

            val password = repositoriesRepository.getRepositoryPassword(repoKey)
            if (password == null) {
                if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = null,
                        authFailure = null,
                        openPrompt = null,
                        credentialPrompt = CredentialPrompt.Password(repoKey)
                    )
                }
                return@launch
            }
            val result = resticRepository.getSnapshots(repoPath, password, environmentVariables, resticOptions)
            if (result.isFailure) {
                if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
                if (repository.backendType == RepositoryBackendType.LOCAL && !hasLocalRepositoryAccess()) {
                    showMissingLocalPermissionsError()
                    return@launch
                }
                val rawMessage = result.exceptionOrNull()?.message ?: context.getString(R.string.error_unknown)
                val authFailure = classifyAuthenticationFailure(repository, rawMessage)
                _uiState.update {
                    it.copy(
                        error = when (authFailure) {
                            HomeAuthFailure.REPOSITORY_PASSWORD -> context.getString(R.string.home_error_repository_password_incorrect)
                            HomeAuthFailure.SFTP_PASSWORD -> context.getString(R.string.home_error_sftp_password_incorrect)
                            HomeAuthFailure.REST_CREDENTIALS -> context.getString(R.string.home_error_rest_credentials_incorrect)
                            HomeAuthFailure.S3_CREDENTIALS -> context.getString(R.string.home_error_s3_credentials_incorrect)
                            null -> rawMessage
                        },
                        isMissingLocalPermissions = false,
                        authFailure = authFailure,
                        openPrompt = null,
                        isLoading = false,
                        credentialPrompt = null
                    )
                }
            }
        }
    }

    fun refreshSnapshots() {
        val repoKey = _uiState.value.selectedRepo
        val resticState = _uiState.value.resticState
        if (repoKey == null || resticState !is ResticState.Installed) return

        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        val repoPath = repository.path
        val environmentVariables = repositoriesRepository.getExecutionEnvironmentVariables(repoKey)
        val resticOptions = repositoriesRepository.getExecutionResticOptions(repoKey)

        if (repository.backendType == RepositoryBackendType.SFTP && !repositoriesRepository.hasSftpCredentials(repoKey)) {
            _uiState.update {
                it.copy(
                    isRefreshing = false,
                    error = null,
                    authFailure = null,
                    openPrompt = null,
                    credentialPrompt = CredentialPrompt.Sftp(repoKey, repository.sftpKeyAuthRequired, repository.sftpKeyPassphraseRequired)
                )
            }
            return
        }

        if (
            repository.backendType == RepositoryBackendType.REST &&
            repository.restAuthRequired &&
            !repositoriesRepository.hasRestCredentials(repoKey)
        ) {
            _uiState.update {
                it.copy(
                    isRefreshing = false,
                    error = null,
                    authFailure = null,
                    openPrompt = null,
                    credentialPrompt = CredentialPrompt.Rest(repoKey)
                )
            }
            return
        }

        if (
            repository.backendType == RepositoryBackendType.S3 &&
            repository.s3AuthRequired &&
            !repositoriesRepository.hasS3Credentials(repoKey)
        ) {
            _uiState.update {
                it.copy(
                    isRefreshing = false,
                    error = null,
                    authFailure = null,
                    openPrompt = null,
                    credentialPrompt = CredentialPrompt.S3(repoKey)
                )
            }
            return
        }

        if (repository.backendType != RepositoryBackendType.LOCAL) {
            val initialPassword = repositoriesRepository.getRepositoryPassword(repoKey)
            if (initialPassword == null) {
                _uiState.update {
                    it.copy(
                        isRefreshing = false,
                        error = null,
                        authFailure = null,
                        openPrompt = null,
                        credentialPrompt = CredentialPrompt.Password(repoKey)
                    )
                }
                return
            }
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, error = null, isMissingLocalPermissions = false, authFailure = null, openPrompt = null) }
            try {
                if (repository.backendType == RepositoryBackendType.LOCAL && !hasLocalRepositoryAccess()) {
                    if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
                    showMissingLocalPermissionsError()
                    return@launch
                }
                val password = repositoriesRepository.getRepositoryPassword(repoKey)
                if (password == null) {
                    if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
                    _uiState.update {
                        it.copy(
                            isRefreshing = false,
                            error = null,
                            authFailure = null,
                            openPrompt = null,
                            credentialPrompt = CredentialPrompt.Password(repoKey)
                        )
                    }
                    return@launch
                }
                val result = resticRepository.getSnapshots(repoPath, password, environmentVariables, resticOptions)
                if (result.isFailure) {
                    if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
                    if (repository.backendType == RepositoryBackendType.LOCAL && !hasLocalRepositoryAccess()) {
                        if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
                        showMissingLocalPermissionsError()
                        return@launch
                    }
                    if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
                    val rawMessage = result.exceptionOrNull()?.message ?: context.getString(R.string.error_unknown)
                    val authFailure = classifyAuthenticationFailure(repository, rawMessage)
                    _uiState.update {
                        it.copy(
                            error = when (authFailure) {
                                HomeAuthFailure.REPOSITORY_PASSWORD -> context.getString(R.string.home_error_repository_password_incorrect)
                                HomeAuthFailure.SFTP_PASSWORD -> context.getString(R.string.home_error_sftp_password_incorrect)
                                HomeAuthFailure.REST_CREDENTIALS -> context.getString(R.string.home_error_rest_credentials_incorrect)
                                HomeAuthFailure.S3_CREDENTIALS -> context.getString(R.string.home_error_s3_credentials_incorrect)
                                null -> rawMessage
                            },
                            isMissingLocalPermissions = false,
                            authFailure = authFailure,
                            openPrompt = null
                        )
                    }
                } else {
                    refreshTrigger.update { it + 1 }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message, authFailure = null, openPrompt = null) }
            } finally {
                _uiState.update { it.copy(isRefreshing = false) }
            }
        }
    }

    private fun classifyAuthenticationFailure(
        repository: LocalRepository,
        message: String
    ): HomeAuthFailure? {
        val normalized = message.lowercase()
        val isRepositoryPasswordError =
            normalized.contains("wrong password or no key found") ||
                normalized.contains("wrong password") ||
                normalized.contains("no key found")

        if (isRepositoryPasswordError) {
            return HomeAuthFailure.REPOSITORY_PASSWORD
        }

        if (repository.backendType == RepositoryBackendType.SFTP) {
            val isHostKeyError =
                normalized.contains("knownhosts:") ||
                    normalized.contains("host key") ||
                    normalized.contains("key mismatch") ||
                    normalized.contains("key is unknown")
            if (isHostKeyError) {
                return null
            }

            val isSftpAuthError =
                normalized.contains("permission denied (") ||
                    normalized.contains("authentication failed") ||
                    normalized.contains("unable to authenticate") ||
                    normalized.contains("too many authentication failures") ||
                    normalized.contains("ssh: handshake failed") ||
                    normalized.contains("publickey,password") ||
                    normalized.contains("keyboard-interactive")

            if (isSftpAuthError) {
                return HomeAuthFailure.SFTP_PASSWORD
            }
        }

        if (repository.backendType == RepositoryBackendType.REST && repository.restAuthRequired) {
            val isRestAuthError =
                normalized.contains("401") ||
                    normalized.contains("403") ||
                    normalized.contains("unauthorized") ||
                    normalized.contains("forbidden") ||
                    normalized.contains("authentication required") ||
                    normalized.contains("authentication failed") ||
                    normalized.contains("authorization failed") ||
                    normalized.contains("access denied")

            if (isRestAuthError) {
                return HomeAuthFailure.REST_CREDENTIALS
            }
        }

        if (repository.backendType == RepositoryBackendType.S3 && repository.s3AuthRequired) {
            val isS3AuthError =
                normalized.contains("access key") ||
                    normalized.contains("secret key") ||
                    normalized.contains("invalidaccesskeyid") ||
                    normalized.contains("signaturedoesnotmatch") ||
                    normalized.contains("invalidtoken") ||
                    normalized.contains("invalid argument") && normalized.contains("credentials") ||
                    normalized.contains("the access key id") ||
                    normalized.contains("request signature")

            if (isS3AuthError) {
                return HomeAuthFailure.S3_CREDENTIALS
            }
        }

        return null
    }

    private fun loadAppInfoForSnapshots(snapshotsWithMetadata: List<SnapshotWithMetadata>) {
        loadAppInfoJob?.cancel()
        loadAppInfoJob = viewModelScope.launch {
            val appInfoMap = withContext(Dispatchers.Default) {
                val distinctPackages = LinkedHashSet<String>()
                for (item in snapshotsWithMetadata) {
                    item.metadata?.apps?.keys?.let { distinctPackages.addAll(it) }
                }

                if (distinctPackages.isEmpty()) {
                    lastLoadedPackageSet = emptySet()
                    cachedAppInfoByPackage = emptyMap()
                    emptyMap()
                } else {
                    val appInfoByPackage = if (distinctPackages == lastLoadedPackageSet && cachedAppInfoByPackage.isNotEmpty()) {
                        cachedAppInfoByPackage
                    } else {
                        appInfoRepository
                            .getAppInfoForPackages(distinctPackages.toList())
                            .associateBy { it.packageName }
                            .also { loaded ->
                                lastLoadedPackageSet = distinctPackages
                                cachedAppInfoByPackage = loaded
                            }
                    }

                    val map = HashMap<String, List<AppInfo>>(snapshotsWithMetadata.size)
                    snapshotsWithMetadata.forEach { item ->
                        val appsMetadata = item.metadata?.apps
                        if (!appsMetadata.isNullOrEmpty()) {
                            val sortedApps = appsMetadata.keys
                                .mapNotNull { appInfoByPackage[it] }
                                .sortedByDescending { app ->
                                    appsMetadata[app.packageName]?.size ?: 0L
                                }
                            if (sortedApps.isNotEmpty()) {
                                map[item.snapshotInfo.id] = sortedApps
                            }
                        }
                    }
                    map
                }
            }
            _uiState.update { it.copy(appInfoMap = appInfoMap) }
        }
    }

    fun onPasswordEntered(password: String, save: Boolean) {
        val repoKey = (_uiState.value.credentialPrompt as? CredentialPrompt.Password)?.repoKey ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        _uiState.update {
            it.copy(
                credentialPrompt = null,
                isLoading = true,
                error = null,
                authFailure = null,
                openPrompt = null
            )
        }

        if (save) repositoriesRepository.saveRepositoryPassword(repoKey, password)
        else repositoriesRepository.saveRepositoryPasswordTemporary(repoKey, password)

        loadSnapshots(
            repository.path,
            repositoriesRepository.getExecutionEnvironmentVariables(repoKey),
            repositoriesRepository.getExecutionResticOptions(repoKey),
            repoKey,
            uiState.value.resticState
        )
    }

    fun onDismissCredentialPrompt() {
        val dismissed = when (_uiState.value.credentialPrompt ?: return) {
            is CredentialPrompt.Password -> HomeCredentialPrompt.REPOSITORY_PASSWORD
            is CredentialPrompt.Sftp -> HomeCredentialPrompt.SFTP_PASSWORD
            is CredentialPrompt.Rest -> HomeCredentialPrompt.REST_CREDENTIALS
            is CredentialPrompt.S3 -> HomeCredentialPrompt.S3_CREDENTIALS
        }
        _uiState.update {
            it.copy(
                credentialPrompt = null,
                snapshotsWithMetadata = emptyList(),
                appInfoMap = emptyMap(),
                isLoading = false,
                error = null,
                authFailure = null,
                openPrompt = dismissed
            )
        }
    }

    fun onSftpPasswordEntered(credentials: String, passphrase: String, save: Boolean) {
        val repoKey = (_uiState.value.credentialPrompt as? CredentialPrompt.Sftp)?.repoKey ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        _uiState.update {
            it.copy(
                credentialPrompt = null,
                isLoading = true,
                error = null,
                authFailure = null,
                openPrompt = null
            )
        }

        if (repository.sftpKeyAuthRequired) {
            if (save) repositoriesRepository.saveSftpKey(repoKey, credentials)
            else repositoriesRepository.saveSftpKeyTemporary(repoKey, credentials)
            if (repository.sftpKeyPassphraseRequired) {
                if (save) repositoriesRepository.saveSftpKeyPassphrase(repoKey, passphrase)
                else repositoriesRepository.saveSftpKeyPassphraseTemporary(repoKey, passphrase)
            }
        } else {
            if (save) repositoriesRepository.saveSftpPassword(repoKey, credentials)
            else repositoriesRepository.saveSftpPasswordTemporary(repoKey, credentials)
        }

        loadSnapshots(
            repository.path,
            repositoriesRepository.getExecutionEnvironmentVariables(repoKey),
            repositoriesRepository.getExecutionResticOptions(repoKey),
            repoKey,
            uiState.value.resticState
        )
    }

    fun onRestCredentialsEntered(username: String, password: String, save: Boolean) {
        val repoKey = (_uiState.value.credentialPrompt as? CredentialPrompt.Rest)?.repoKey ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        _uiState.update {
            it.copy(
                credentialPrompt = null,
                isLoading = true,
                error = null,
                authFailure = null,
                openPrompt = null
            )
        }

        if (save) repositoriesRepository.saveRestCredentials(repoKey, username, password)
        else repositoriesRepository.saveRestCredentialsTemporary(repoKey, username, password)

        loadSnapshots(
            repository.path,
            repositoriesRepository.getExecutionEnvironmentVariables(repoKey),
            repositoriesRepository.getExecutionResticOptions(repoKey),
            repoKey,
            uiState.value.resticState
        )
    }

    fun onS3CredentialsEntered(accessKeyId: String, secretAccessKey: String, save: Boolean) {
        val repoKey = (_uiState.value.credentialPrompt as? CredentialPrompt.S3)?.repoKey ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        _uiState.update {
            it.copy(
                credentialPrompt = null,
                isLoading = true,
                error = null,
                authFailure = null,
                openPrompt = null
            )
        }

        if (save) repositoriesRepository.saveS3Credentials(repoKey, accessKeyId, secretAccessKey)
        else repositoriesRepository.saveS3CredentialsTemporary(repoKey, accessKeyId, secretAccessKey)

        loadSnapshots(
            repository.path,
            repositoriesRepository.getExecutionEnvironmentVariables(repoKey),
            repositoriesRepository.getExecutionResticOptions(repoKey),
            repoKey,
            uiState.value.resticState
        )
    }

    fun onRetryRepositoryPasswordEntry() {
        val repoKey = _uiState.value.selectedRepo ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey)
        viewModelScope.launch {
            if (repository?.backendType == RepositoryBackendType.LOCAL && !hasLocalRepositoryAccess()) {
                if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
                showMissingLocalPermissionsError()
                return@launch
            }
            if (repositoriesRepository.selectedRepository.value != repoKey) return@launch
            _uiState.update {
                it.copy(
                    credentialPrompt = CredentialPrompt.Password(repoKey),
                    isLoading = false,
                    error = null,
                    authFailure = null,
                    openPrompt = null
                )
            }
        }
    }

    fun checkStoragePermission() {
        storagePermissionRepository.checkPermissionStatus()
    }

    private suspend fun hasLocalRepositoryAccess(): Boolean {
        if (storagePermissionRepository.hasStoragePermission()) return true
        return rootRepository.hasRoot.value
    }

    private fun showMissingLocalPermissionsError() {
        _uiState.update {
            it.copy(
                snapshotsWithMetadata = emptyList(),
                appInfoMap = emptyMap(),
                isLoading = false,
                isRefreshing = false,
                error = context.getString(R.string.storage_permission_disabled),
                isMissingLocalPermissions = true,
                authFailure = null,
                openPrompt = null,
                credentialPrompt = null,
                snapshotsPendingForget = emptyList(),
                selectedSnapshotIds = emptySet(),
                isForgettingSnapshot = false,
                forgetSnapshotError = null,
                isUpdatingTags = false,
                updateTagsError = null,
                bulkTagDraft = null,
                isRepoReady = false
            )
        }
    }

    fun onRetrySftpPasswordEntry() {
        val repoKey = _uiState.value.selectedRepo ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        if (repository.backendType != RepositoryBackendType.SFTP) return

        _uiState.update {
            it.copy(
                credentialPrompt = CredentialPrompt.Sftp(repoKey, repository.sftpKeyAuthRequired, repository.sftpKeyPassphraseRequired),
                isLoading = false,
                error = null,
                authFailure = null,
                openPrompt = null
            )
        }
    }

    fun onRetryRestCredentialsEntry() {
        val repoKey = _uiState.value.selectedRepo ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        if (repository.backendType != RepositoryBackendType.REST || !repository.restAuthRequired) return

        _uiState.update {
            it.copy(
                credentialPrompt = CredentialPrompt.Rest(repoKey),
                isLoading = false,
                error = null,
                authFailure = null,
                openPrompt = null
            )
        }
    }

    fun onRetryS3CredentialsEntry() {
        val repoKey = _uiState.value.selectedRepo ?: return
        val repository = repositoriesRepository.getRepositoryByKey(repoKey) ?: return
        if (repository.backendType != RepositoryBackendType.S3 || !repository.s3AuthRequired) return

        _uiState.update {
            it.copy(
                credentialPrompt = CredentialPrompt.S3(repoKey),
                isLoading = false,
                error = null,
                authFailure = null,
                openPrompt = null
            )
        }
    }

    fun toggleFilterTag(tagName: String) {
        _uiState.update { state ->
            val updated = if (tagName in state.selectedFilterTags) {
                state.selectedFilterTags - tagName
            } else {
                state.selectedFilterTags + tagName
            }
            state.copy(selectedFilterTags = updated)
        }
    }

    fun clearFilterTags() {
        _uiState.update { it.copy(selectedFilterTags = emptySet()) }
    }

    fun refreshRepoTags() {
        val repoKey = _uiState.value.selectedRepo ?: return
        val repoId = repositoriesRepository.getRepositoryByKey(repoKey)?.id ?: return
        val tagSeq = ++tagReadSequence
        viewModelScope.launch {
            val tagsByName = tagRepository.getTags(repoId).associateBy { it.name }
            _uiState.update { state ->
                if (state.selectedRepo == repoKey && tagSeq == tagReadSequence) {
                    state.copy(repoTagsByName = tagsByName)
                } else {
                    state
                }
            }
        }
    }

    fun forceStopOperation() {
        operationWorkRepository.forceStopCurrentOperation()
    }

    fun toggleSnapshotSelection(snapshotId: String) {
        if (_uiState.value.isForgettingSnapshot || _uiState.value.isUpdatingTags) return
        _uiState.update { state ->
            val updated = if (snapshotId in state.selectedSnapshotIds) {
                state.selectedSnapshotIds - snapshotId
            } else {
                state.selectedSnapshotIds + snapshotId
            }
            state.copy(selectedSnapshotIds = updated)
        }
    }

    fun selectAllSnapshots(snapshotIds: Collection<String>) {
        if (_uiState.value.isForgettingSnapshot || _uiState.value.isUpdatingTags) return
        _uiState.update { it.copy(selectedSnapshotIds = snapshotIds.toSet()) }
    }

    fun clearSnapshotSelection() {
        if (_uiState.value.isForgettingSnapshot || _uiState.value.isUpdatingTags) return
        _uiState.update { it.copy(selectedSnapshotIds = emptySet(), bulkTagDraft = null, updateTagsError = null) }
    }

    fun requestForgetSnapshot(snapshotId: String) {
        if (_uiState.value.isForgettingSnapshot || _uiState.value.isUpdatingTags) return
        _uiState.update { it.copy(snapshotsPendingForget = listOf(snapshotId), forgetSnapshotError = null) }
    }

    fun requestForgetSelectedSnapshots() {
        val selectedIds = _uiState.value.selectedSnapshotIds.toList()
        if (selectedIds.isEmpty() || _uiState.value.isForgettingSnapshot || _uiState.value.isUpdatingTags) return
        _uiState.update { it.copy(snapshotsPendingForget = selectedIds, forgetSnapshotError = null) }
    }

    fun openBulkTagEditor() {
        val state = _uiState.value
        if (state.isForgettingSnapshot || state.isUpdatingTags) return
        val selectedSnapshots = state.snapshotsWithMetadata
            .filter { it.snapshotInfo.id in state.selectedSnapshotIds }
            .map { it.snapshotInfo }
        if (selectedSnapshots.isEmpty()) return
        val draft = buildBulkTagDraft(
            snapshots = selectedSnapshots,
            availableTags = state.repoTagsByName.values.toList()
        )
        _uiState.update { it.copy(bulkTagDraft = draft, updateTagsError = null) }
    }

    fun dismissBulkTagEditor() {
        if (_uiState.value.isUpdatingTags) return
        _uiState.update { it.copy(bulkTagDraft = null, updateTagsError = null) }
    }

    fun toggleBulkTag(tagName: String) {
        if (_uiState.value.isUpdatingTags) return
        _uiState.update { state ->
            state.copy(bulkTagDraft = state.bulkTagDraft?.toggle(tagName))
        }
    }

    fun saveBulkTags() {
        val state = _uiState.value
        if (state.isUpdatingTags || state.isForgettingSnapshot) return
        val repoKey = state.selectedRepo ?: return
        val draft = state.bulkTagDraft ?: return
        val selectedIds = state.selectedSnapshotIds.toList()
        if (selectedIds.isEmpty()) return
        val (addTags, removeTags) = draft.computeDelta()
        if (addTags.isEmpty() && removeTags.isEmpty()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingTags = true, updateTagsError = null) }
            try {
                val result = repositoriesRepository.updateSnapshotsTags(
                    snapshotIds = selectedIds,
                    addTags = addTags,
                    removeTags = removeTags,
                    resticRepository = resticRepository,
                    metadataRepository = metadataRepository
                )
                result.fold(
                    onSuccess = {
                        _uiState.update { current ->
                            if (current.selectedRepo == repoKey) {
                                current.copy(
                                    selectedSnapshotIds = emptySet(),
                                    bulkTagDraft = null,
                                    isUpdatingTags = false,
                                    updateTagsError = null
                                )
                            } else {
                                current
                            }
                        }
                        if (_uiState.value.selectedRepo == repoKey) {
                            refreshTrigger.update { it + 1 }
                        }
                    },
                    onFailure = { error ->
                        val msg = error.message ?: context.getString(R.string.error_unknown)
                        _uiState.update { current ->
                            if (current.selectedRepo == repoKey) {
                                current.copy(isUpdatingTags = false, updateTagsError = msg)
                            } else {
                                current
                            }
                        }
                    }
                )
            } catch (e: Exception) {
                val msg = e.message ?: context.getString(R.string.error_unknown)
                _uiState.update { current ->
                    if (current.selectedRepo == repoKey) {
                        current.copy(isUpdatingTags = false, updateTagsError = msg)
                    } else {
                        current
                    }
                }
            } finally {
                _uiState.update { current ->
                    if (current.selectedRepo == repoKey) {
                        current.copy(isUpdatingTags = false)
                    } else {
                        current
                    }
                }
            }
        }
    }

    suspend fun createTag(name: String, colorArgb: Int): Result<BackupTag> {
        val repoKey = _uiState.value.selectedRepo
        val repoId = currentSelectedRepoId()
            ?: return Result.failure(IllegalStateException(context.getString(R.string.error_repository_password_or_id_not_found)))
        val result = tagRepository.createTag(repoId, name, colorArgb)
        result.onSuccess { created ->
            updateRepoTags(repoId)
            _uiState.update { state ->
                if (state.selectedRepo == repoKey) {
                    state.copy(bulkTagDraft = state.bulkTagDraft?.withCreatedTag(created.name))
                } else {
                    state
                }
            }
        }
        return result
    }

    suspend fun updateTagColor(name: String, colorArgb: Int): Result<BackupTag> {
        val repoId = currentSelectedRepoId()
            ?: return Result.failure(IllegalStateException(context.getString(R.string.error_repository_password_or_id_not_found)))
        val result = tagRepository.updateTagColor(repoId, name, colorArgb)
        if (result.isSuccess) {
            updateRepoTags(repoId)
        }
        return result
    }

    suspend fun deleteTag(name: String, removeFromSnapshots: Boolean): Result<Unit> {
        val repoKey = _uiState.value.selectedRepo
        val repoId = currentSelectedRepoId()
            ?: return Result.failure(IllegalStateException(context.getString(R.string.error_repository_password_or_id_not_found)))
        val originalSelectedIds = _uiState.value.selectedSnapshotIds

        if (removeFromSnapshots) {
            val removeResult = repositoriesRepository.removeTagFromAllSnapshots(
                tagName = name,
                resticRepository = resticRepository,
                metadataRepository = metadataRepository
            )
            if (removeResult.isFailure) {
                return Result.failure(
                    removeResult.exceptionOrNull()
                        ?: IllegalStateException(context.getString(R.string.restic_failure_update_tags))
                )
            }
            val idMap = removeResult.getOrDefault(emptyMap())
            if (idMap.isNotEmpty()) {
                val remappedSelection = originalSelectedIds.mapTo(mutableSetOf()) { id ->
                    idMap[id] ?: id
                }
                _uiState.update { state ->
                    if (state.selectedRepo == repoKey) {
                        state.copy(
                            selectedSnapshotIds = remappedSelection,
                            bulkTagDraft = state.bulkTagDraft?.withDeletedTag(name, removedFromSnapshots = true)
                        )
                    } else {
                        state
                    }
                }
                if (_uiState.value.selectedRepo == repoKey) {
                    refreshTrigger.update { it + 1 }
                }
            } else {
                _uiState.update { state ->
                    if (state.selectedRepo == repoKey) {
                        state.copy(bulkTagDraft = state.bulkTagDraft?.withDeletedTag(name, removedFromSnapshots = true))
                    } else {
                        state
                    }
                }
            }
        }

        val result = tagRepository.deleteTag(repoId, name)
        if (result.isSuccess) {
            updateRepoTags(repoId)
            if (!removeFromSnapshots) {
                _uiState.update { state ->
                    if (state.selectedRepo == repoKey) {
                        state.copy(bulkTagDraft = state.bulkTagDraft?.withDeletedTag(name, removedFromSnapshots = false))
                    } else {
                        state
                    }
                }
            }
        }
        return result
    }

    private fun currentSelectedRepoId(): String? {
        val repoKey = _uiState.value.selectedRepo ?: return null
        return repositoriesRepository.getRepositoryByKey(repoKey)?.id
    }

    private suspend fun updateRepoTags(repoId: String) {
        val repoKey = _uiState.value.selectedRepo ?: return
        val tagSeq = ++tagReadSequence
        val tagsByName = tagRepository.getTags(repoId).associateBy { it.name }
        _uiState.update { state ->
            if (state.selectedRepo == repoKey && tagSeq == tagReadSequence) {
                state.copy(repoTagsByName = tagsByName)
            } else {
                state
            }
        }
    }

    fun dismissForgetDialog() {
        if (_uiState.value.isForgettingSnapshot) return
        _uiState.update { it.copy(snapshotsPendingForget = emptyList()) }
    }

    fun dismissForgetErrorDialog() {
        _uiState.update { it.copy(forgetSnapshotError = null) }
    }

    fun confirmForgetSnapshot() {
        val snapshotIds = _uiState.value.snapshotsPendingForget
        if (snapshotIds.isEmpty() || _uiState.value.isForgettingSnapshot) return

        viewModelScope.launch {
            _uiState.update { it.copy(isForgettingSnapshot = true, forgetSnapshotError = null) }
            try {
                val result = repositoriesRepository.forgetSnapshots(
                    snapshotIds = snapshotIds,
                    resticRepository = resticRepository,
                    metadataRepository = metadataRepository
                )
                result.fold(
                    onSuccess = {
                        val forgottenSet = snapshotIds.toSet()
                        _uiState.update {
                            it.copy(
                                snapshotsPendingForget = emptyList(),
                                selectedSnapshotIds = it.selectedSnapshotIds - forgottenSet,
                                isForgettingSnapshot = false
                            )
                        }
                    },
                    onFailure = { error ->
                        val msg = error.message ?: context.getString(R.string.error_unknown)
                        _uiState.update {
                            it.copy(
                                snapshotsPendingForget = emptyList(),
                                isForgettingSnapshot = false,
                                forgetSnapshotError = msg
                            )
                        }
                    }
                )
            } catch (e: Exception) {
                val msg = e.message ?: context.getString(R.string.error_unknown)
                _uiState.update {
                    it.copy(
                        snapshotsPendingForget = emptyList(),
                        isForgettingSnapshot = false,
                        forgetSnapshotError = msg
                    )
                }
            } finally {
                _uiState.update { it.copy(isForgettingSnapshot = false) }
            }
        }
    }
}
