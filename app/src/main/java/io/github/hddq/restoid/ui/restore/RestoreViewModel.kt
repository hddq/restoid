package io.github.hddq.restoid.ui.restore

import android.app.Application
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AppInfoRepository
import io.github.hddq.restoid.data.CalendarBackupRepository
import io.github.hddq.restoid.data.Softkeystore
import io.github.hddq.restoid.data.ContactsBackupRepository
import io.github.hddq.restoid.data.MetadataRepository
import io.github.hddq.restoid.data.OperationType
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.ResticBinaryManager
import io.github.hddq.restoid.data.ResticRepository
import io.github.hddq.restoid.data.ShizukuAccessState
import io.github.hddq.restoid.data.ShizukuRepository
import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.model.AndroidSettingsBackupMetadata
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackedUpCalendarSummary
import io.github.hddq.restoid.model.BackedUpContactAccountSummary
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.model.CalendarBackupMetadata
import io.github.hddq.restoid.model.CalendarInfo
import io.github.hddq.restoid.model.CallLogsBackupMetadata
import io.github.hddq.restoid.model.ContactAccountInfo
import io.github.hddq.restoid.model.ContactsBackupMetadata
import io.github.hddq.restoid.model.CustomDirectoryMetadata
import io.github.hddq.restoid.model.HealthConnectBackupMetadata
import io.github.hddq.restoid.model.MessagesBackupMetadata
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.model.WallpaperBackupMetadata
import io.github.hddq.restoid.model.WifiNetworksBackupMetadata
import io.github.hddq.restoid.model.toCalendarInfo
import io.github.hddq.restoid.model.toContactAccountInfo
import io.github.hddq.restoid.ui.shared.AppSortOrder
import io.github.hddq.restoid.ui.shared.SnapshotBackedUpItemsResolver
import io.github.hddq.restoid.ui.shared.sortBackupDetails
import io.github.hddq.restoid.work.DeviceDataRestoreSelection
import io.github.hddq.restoid.work.OperationWorkRepository
import io.github.hddq.restoid.work.RestoreAppSelection
import io.github.hddq.restoid.work.RestoreTypeSelection
import io.github.hddq.restoid.work.RestoreWorkRequest
import io.github.hddq.restoid.work.anyEnabled
import io.github.hddq.restoid.work.AccessSnapshot
import io.github.hddq.restoid.work.missingAccess
import io.github.hddq.restoid.work.without
import io.github.hddq.restoid.work.findConflictingCustomDirectoryRestoreTarget
import io.github.hddq.restoid.work.resolveCustomDirectoryRestoreTarget
import kotlinx.serialization.Serializable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Serializable
data class RestoreTypes(
    val apk: Boolean = true,
    val archivedApp: Boolean = true,
    val data: Boolean = true,
    val deviceProtectedData: Boolean = true,
    val noBackupData: Boolean = false,
    val externalData: Boolean = false,
    val obb: Boolean = false,
    val media: Boolean = false,
    val permissions: Boolean = true,
    val specialAccess: Boolean = true,
    val accessibility: Boolean = true,
    val networkPolicy: Boolean = true,
    val ssaid: Boolean = false,
    val softwareKeys: Boolean = false
) {
    fun toSelection(): RestoreTypeSelection {
        return RestoreTypeSelection(
            apk = apk,
            archivedApp = archivedApp,
            data = data,
            deviceProtectedData = deviceProtectedData,
            noBackupData = noBackupData,
            externalData = externalData,
            obb = obb,
            media = media,
            permissions = permissions,
            specialAccess = specialAccess,
            accessibility = accessibility,
            networkPolicy = networkPolicy,
            ssaid = ssaid,
            softwareKeys = softwareKeys
        )
    }

    fun anyEnabled(): Boolean {
        return apk || archivedApp || data || deviceProtectedData || externalData || obb || media ||
            permissions || specialAccess || accessibility || networkPolicy || ssaid || softwareKeys
    }

    fun forSystemApp(): RestoreTypes =
        if (apk || archivedApp || ssaid || softwareKeys) copy(apk = false, archivedApp = false, ssaid = false, softwareKeys = false) else this
}

fun RestoreTypeSelection.toUiModel(): RestoreTypes {
    return RestoreTypes(
        apk = apk,
        archivedApp = archivedApp,
        data = data,
        deviceProtectedData = deviceProtectedData,
        noBackupData = noBackupData,
        externalData = externalData,
        obb = obb,
        media = media,
        permissions = permissions,
        specialAccess = specialAccess,
        accessibility = accessibility,
        networkPolicy = networkPolicy,
        ssaid = ssaid,
        softwareKeys = softwareKeys
    )
}

sealed interface RestoreUiEvent {
    data class RequestDeviceDataPermissions(val permissions: List<String>) : RestoreUiEvent
    data object RequestDefaultSmsRole : RestoreUiEvent
    data class ShowError(val message: String) : RestoreUiEvent
}

data class SnapshotItemsState<T>(
    val selectAll: Boolean = true,
    val selectedKeys: Set<String> = emptySet(),
    val available: List<T> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

data class RestorePermissionPreflight(
    val blockedItems: List<io.github.hddq.restoid.ui.shared.SkippedTaskItem>,
    val hasRunnableItems: Boolean
)

internal fun RestoreTypes.forBackupDetail(detail: BackupDetail): RestoreTypes =
    if (detail.hasApkBackup || !apk) this else copy(apk = false)

internal fun RestoreTypes.effectiveForBackupDetail(detail: BackupDetail, sdk: Int = Build.VERSION.SDK_INT): RestoreTypes {
    val afterApk = forBackupDetail(detail).let {
        val archivable = detail.canInstallArchived && !detail.isInstalled && !it.apk && sdk >= Build.VERSION_CODES.VANILLA_ICE_CREAM
        if (it.archivedApp && !archivable) it.copy(archivedApp = false) else it
    }
    val hasApk = detail.isInstalled || afterApk.apk
    return if (hasApk || (!afterApk.permissions && !afterApk.specialAccess && !afterApk.accessibility)) {
        afterApk
    } else {
        afterApk.copy(permissions = false, specialAccess = false, accessibility = false)
    }
}

/** Whether the "Archived app" type would install [detail] as archived with these types. */
internal fun RestoreTypes.archivedAppAppliesTo(detail: BackupDetail, sdk: Int = Build.VERSION.SDK_INT): Boolean =
    copy(archivedApp = true).effectiveForBackupDetail(detail, sdk).archivedApp

internal fun applyLoadedSnapshotToState(
    state: RestoreUiState,
    metadata: RestoidMetadata?,
    details: List<BackupDetail>
): RestoreUiState {
    val userDetails = details.filterNot { it.isSystemApp }
    val systemDetails = details.filter { it.isSystemApp }.map { detail ->
        detail.copy(appInfo = detail.appInfo.copy(isSelected = detail.isInstalled))
    }
    val deviceData = metadata?.deviceData
    val hasContacts = deviceData?.contacts != null
    val hasCallLogs = deviceData?.callLogs != null
    val hasMessages = deviceData?.messages != null
    val hasCalendar = deviceData?.calendar != null
    val hasHealthConnect = deviceData?.healthConnect != null
    val hasAndroidSettings = deviceData?.androidSettings != null
    val hasWifiNetworks = deviceData?.wifiNetworks != null
    val hasWallpaper = deviceData?.wallpaper != null
    val customDirectories = metadata?.customDirectories.orEmpty().mapValues { true }
    val defaultSystemRestoreTypes = state.systemAppsRestoreTypes.forSystemApp()
    return state.copy(
        metadata = metadata,
        backupDetails = sortBackupDetails(userDetails, state.sortOrder),
        systemAppBackupDetails = sortBackupDetails(systemDetails, state.systemAppSortOrder),
        appRestoreTypes = userDetails.associate { detail ->
            detail.appInfo.packageName to (state.appRestoreTypes[detail.appInfo.packageName] ?: state.restoreTypes)
                .forBackupDetail(detail)
        },
        systemAppRestoreTypes = systemDetails.associate { detail ->
            detail.appInfo.packageName to (state.systemAppRestoreTypes[detail.appInfo.packageName] ?: defaultSystemRestoreTypes).forSystemApp()
        },
        customDirectories = customDirectories,
        customDirectoryDestinations = state.customDirectoryDestinations.filterKeys { it in customDirectories },
        restoreAppsEnabled = userDetails.isNotEmpty(),
        // System apps are always opt-in on restore to prevent accidental cross-ROM/device restores.
        restoreSystemAppsEnabled = false,
        restoreCustomDirectoriesEnabled = customDirectories.isNotEmpty(),
        restoreSoftkeystoreIdentityEnabled = metadata?.softkeystoreIdentity != null && Softkeystore.available.value,
        restoreContactsEnabled = hasContacts,
        restoreCallLogsEnabled = hasCallLogs,
        restoreMessagesEnabled = hasMessages,
        restoreIncludeMms = (deviceData?.messages?.mmsCount ?: 0) > 0,
        restoreCalendarEnabled = hasCalendar,
        restoreHealthConnectEnabled = hasHealthConnect,
        restoreAndroidSettingsEnabled = hasAndroidSettings,
        restoreWifiNetworksEnabled = hasWifiNetworks,
        restoreWallpaperEnabled = hasWallpaper,
        restoreDeviceDataEnabled = hasContacts ||
            hasCallLogs ||
            hasMessages ||
            hasCalendar ||
            hasHealthConnect ||
            hasAndroidSettings ||
            hasWifiNetworks ||
            hasWallpaper
    )
}

/** The restore the user selected, before anything is removed for missing access. */
internal fun RestoreUiState.toRestoreRequest(repositoryKey: String, snapshotId: String): RestoreWorkRequest {
    val userApps = if (restoreAppsEnabled) {
        backupDetails.filter { it.appInfo.isSelected && (allowDowngrade || !it.isDowngrade) }
    } else {
        emptyList()
    }
    val systemApps = if (restoreSystemAppsEnabled) {
        systemAppBackupDetails.filter { it.appInfo.isSelected && it.isInstalled }
    } else {
        emptyList()
    }
    val apps = userApps + systemApps
    val userAppTypes = userApps.associate {
        it.appInfo.packageName to (appRestoreTypes[it.appInfo.packageName] ?: restoreTypes)
            .effectiveForBackupDetail(it)
            .toSelection()
    }
    val systemAppTypes = systemApps.associate {
        it.appInfo.packageName to (systemAppRestoreTypes[it.appInfo.packageName] ?: systemAppsRestoreTypes).forSystemApp().toSelection()
    }
    val folderSet = if (restoreCustomDirectoriesEnabled) customDirectories.filterValues { it }.keys else emptySet()
    val folders = folderSet.toList()
    val device = restoreDeviceDataEnabled
    val appTypes = userAppTypes + systemAppTypes
    // Apps left with nothing to restore (e.g. "Archived app" only, but already installed) would count as restored.
    // If no app has anything left, keep them all so preflight reports that no restore types are selected.
    val appsWithWork = apps.filter { appTypes.getValue(it.appInfo.packageName).anyEnabled() }.ifEmpty { apps }
    val packagesWithWork = appsWithWork.mapTo(hashSetOf()) { it.appInfo.packageName }
    return RestoreWorkRequest(
        repositoryKey = repositoryKey,
        snapshotId = snapshotId,
        restoreTypes = restoreTypes.toSelection(),
        allowDowngrade = allowDowngrade,
        restoreInstallSource = restoreInstallSource,
        selectedApps = appsWithWork.map { RestoreAppSelection(packageName = it.appInfo.packageName, appName = it.appInfo.name) },
        appRestoreTypes = appTypes.filterKeys { it in packagesWithWork },
        selectedCustomDirectories = folders,
        customDirectoryDestinations = customDirectoryDestinations.filterKeys { it in folderSet },
        preserveCustomDirectoryPaths = preserveCustomDirectoryPaths,
        softkeystoreIdentity = restoreSoftkeystoreIdentityEnabled && hasSoftkeystoreIdentityInSnapshot,
        deviceData = DeviceDataRestoreSelection(
            contacts = device && contactsMetadata != null && restoreContactsEnabled,
            selectAllContactAccounts = contactAccounts.selectAll,
            selectedContactAccountKeys = if (contactAccounts.selectAll) emptySet() else contactAccounts.selectedKeys,
            callLogs = device && callLogsMetadata != null && restoreCallLogsEnabled,
            messages = device && messagesMetadata != null && restoreMessagesEnabled,
            includeMms = restoreIncludeMms && (messagesMetadata?.mmsCount ?: 0) > 0,
            calendar = device && calendarMetadata != null && restoreCalendarEnabled,
            selectAllCalendars = calendars.selectAll,
            selectedCalendarKeys = if (calendars.selectAll) emptySet() else calendars.selectedKeys,
            healthConnect = device && healthConnectMetadata != null && restoreHealthConnectEnabled,
            androidSettings = device && androidSettingsMetadata != null && restoreAndroidSettingsEnabled,
            wifiNetworks = device && wifiNetworksMetadata != null && restoreWifiNetworksEnabled,
            wallpaper = device && wallpaperMetadata != null && restoreWallpaperEnabled
        )
    )
}

internal fun RestoreWorkRequest.hasItems() =
    selectedApps.isNotEmpty() || selectedCustomDirectories.isNotEmpty() || deviceData.anyEnabled() || softkeystoreIdentity

enum class RestoreInstallFilter {
    NOT_INSTALLED,
    INSTALLED
}

enum class RestoreSelectionFilter {
    SELECTED,
    NOT_SELECTED
}

data class RestoreAppFilter(
    val install: RestoreInstallFilter? = null,
    val selection: RestoreSelectionFilter? = null,
    val downgradesOnly: Boolean = false
) {
    val isActive: Boolean
        get() = install != null || selection != null || downgradesOnly

    fun toggleInstall(value: RestoreInstallFilter): RestoreAppFilter {
        val nextInstall = if (install == value) null else value
        return copy(
            install = nextInstall,
            downgradesOnly = if (nextInstall == RestoreInstallFilter.NOT_INSTALLED) false else downgradesOnly
        )
    }

    fun toggleSelection(value: RestoreSelectionFilter): RestoreAppFilter {
        val nextSelection = if (selection == value) null else value
        return copy(selection = nextSelection)
    }

    fun toggleDowngradesOnly(): RestoreAppFilter {
        val nextDowngrades = !downgradesOnly
        return copy(
            install = if (nextDowngrades && install == RestoreInstallFilter.NOT_INSTALLED) null else install,
            downgradesOnly = nextDowngrades
        )
    }
}

internal fun filterRestoreBackupDetails(
    details: List<BackupDetail>,
    filter: RestoreAppFilter,
    allowDowngrade: Boolean
): List<BackupDetail> {
    if (!filter.isActive) return details
    return details.filter { detail ->
        val matchesInstall = when (filter.install) {
            null -> true
            RestoreInstallFilter.NOT_INSTALLED -> !detail.isInstalled
            RestoreInstallFilter.INSTALLED -> detail.isInstalled
        }
        val effectivelySelected = detail.appInfo.isSelected && (allowDowngrade || !detail.isDowngrade)
        val matchesSelection = when (filter.selection) {
            null -> true
            RestoreSelectionFilter.SELECTED -> effectivelySelected
            RestoreSelectionFilter.NOT_SELECTED -> !effectivelySelected
        }
        val matchesDowngrade = !filter.downgradesOnly || detail.isDowngrade
        matchesInstall && matchesSelection && matchesDowngrade
    }
}

internal fun toggleRestoreSelectionInState(
    state: RestoreUiState,
    targetPackageNames: Set<String>? = null
): RestoreUiState {
    val selectableDetails = state.backupDetails.filter { detail ->
        (state.allowDowngrade || !detail.isDowngrade) &&
            (targetPackageNames == null || detail.appInfo.packageName in targetPackageNames)
    }
    if (selectableDetails.isEmpty()) return state
    val shouldSelectAll = selectableDetails.any { !it.appInfo.isSelected }
    val targetSelectablePackages = selectableDetails.mapTo(mutableSetOf()) { it.appInfo.packageName }
    return state.copy(
        appRestoreTypes = buildMap(state.appRestoreTypes.size + selectableDetails.size) {
            putAll(state.appRestoreTypes)
            for (detail in selectableDetails) {
                val pkg = detail.appInfo.packageName
                if (!containsKey(pkg)) {
                    put(pkg, state.restoreTypes.forBackupDetail(detail))
                }
            }
        },
        backupDetails = state.backupDetails.map { detail ->
            if (detail.appInfo.packageName in targetSelectablePackages) {
                detail.copy(appInfo = detail.appInfo.copy(isSelected = shouldSelectAll))
            } else {
                detail
            }
        }
    )
}

data class RestoreUiState(
    val snapshot: SnapshotInfo? = null,
    val metadata: RestoidMetadata? = null,
    val backupDetails: List<BackupDetail> = emptyList(),
    val sortOrder: AppSortOrder = AppSortOrder.SIZE_DESCENDING,
    val appFilter: RestoreAppFilter = RestoreAppFilter(),
    val systemAppBackupDetails: List<BackupDetail> = emptyList(),
    val systemAppSortOrder: AppSortOrder = AppSortOrder.SIZE_DESCENDING,
    val systemAppFilter: RestoreAppFilter = RestoreAppFilter(),
    val systemAppsRestoreTypes: RestoreTypes = RestoreTypes(apk = false, archivedApp = false, ssaid = false, softwareKeys = false),
    val systemAppRestoreTypes: Map<String, RestoreTypes> = emptyMap(),
    val restoreSystemAppsEnabled: Boolean = false,
    val showSystemAppsRestoreConfirmDialog: Boolean = false,
    val customDirectories: Map<String, Boolean> = emptyMap(),
    val customDirectoryDestinations: Map<String, String> = emptyMap(),
    val preserveCustomDirectoryPaths: Boolean = false,
    val contactAccounts: SnapshotItemsState<ContactAccountInfo> = SnapshotItemsState(),
    val calendars: SnapshotItemsState<CalendarInfo> = SnapshotItemsState(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val restoreTypes: RestoreTypes = RestoreTypes(),
    val appRestoreTypes: Map<String, RestoreTypes> = emptyMap(),
    val allowDowngrade: Boolean = false,
    val restoreInstallSource: Boolean = true,
    val restoreAppsEnabled: Boolean = false,
    val restoreCustomDirectoriesEnabled: Boolean = false,
    val restoreSoftkeystoreIdentityEnabled: Boolean = false,
    val restoreDeviceDataEnabled: Boolean = false,
    val restoreContactsEnabled: Boolean = false,
    val restoreCallLogsEnabled: Boolean = false,
    val restoreMessagesEnabled: Boolean = false,
    val restoreIncludeMms: Boolean = true,
    val restoreCalendarEnabled: Boolean = false,
    val restoreHealthConnectEnabled: Boolean = false,
    val restoreAndroidSettingsEnabled: Boolean = false,
    val restoreWifiNetworksEnabled: Boolean = false,
    val restoreWallpaperEnabled: Boolean = false,
    val isRestoring: Boolean = false,
    val operationBlocked: Boolean = false,
    val navigateToOperationProgress: Boolean = false,
    val pendingPermissionPreflight: RestorePermissionPreflight? = null
) {
    val customDirectoryMetadata: Map<String, CustomDirectoryMetadata> get() = metadata?.customDirectories ?: emptyMap()
    val contactsMetadata: ContactsBackupMetadata? get() = metadata?.deviceData?.contacts
    val callLogsMetadata: CallLogsBackupMetadata? get() = metadata?.deviceData?.callLogs
    val messagesMetadata: MessagesBackupMetadata? get() = metadata?.deviceData?.messages
    val calendarMetadata: CalendarBackupMetadata? get() = metadata?.deviceData?.calendar
    val healthConnectMetadata: HealthConnectBackupMetadata? get() = metadata?.deviceData?.healthConnect
    val androidSettingsMetadata: AndroidSettingsBackupMetadata? get() = metadata?.deviceData?.androidSettings
    val wifiNetworksMetadata: WifiNetworksBackupMetadata? get() = metadata?.deviceData?.wifiNetworks
    val wallpaperMetadata: WallpaperBackupMetadata? get() = metadata?.deviceData?.wallpaper
    val hasAppsInSnapshot: Boolean get() = backupDetails.isNotEmpty()
    val hasSystemAppsInSnapshot: Boolean get() = systemAppBackupDetails.isNotEmpty()
    val hasInstalledSystemAppsInSnapshot: Boolean get() = systemAppBackupDetails.any { it.isInstalled }
    val hasCustomDirectoriesInSnapshot: Boolean get() = customDirectories.isNotEmpty()
    val hasSoftkeystoreIdentityInSnapshot: Boolean get() = metadata?.softkeystoreIdentity != null
    val hasDeviceDataInSnapshot: Boolean get() = contactsMetadata != null ||
        callLogsMetadata != null ||
        messagesMetadata != null ||
        calendarMetadata != null ||
        healthConnectMetadata != null ||
        androidSettingsMetadata != null ||
        wifiNetworksMetadata != null ||
        wallpaperMetadata != null
}

class RestoreViewModel(
    private val application: Application,
    private val repositoriesRepository: RepositoriesRepository,
    private val rootRepository: io.github.hddq.restoid.data.RootRepository,
    private val resticBinaryManager: ResticBinaryManager,
    private val resticRepository: ResticRepository,
    private val appInfoRepository: AppInfoRepository,
    private val metadataRepository: MetadataRepository,
    private val preferencesRepository: io.github.hddq.restoid.data.PreferencesRepository,
    private val operationWorkRepository: OperationWorkRepository,
    val snapshotId: String,
    private val shizukuRepository: ShizukuRepository =
        (application as? io.github.hddq.restoid.RestoidApplication)?.shizukuRepository
            ?: ShizukuRepository(registerListeners = false)
) : ViewModel() {

    private val metadataUpdateMutex = Mutex()
    private val contactsBackupRepository = ContactsBackupRepository(application)
    private val calendarBackupRepository = CalendarBackupRepository(application)

    private val _uiState = MutableStateFlow(
        RestoreUiState(
            restoreTypes = preferencesRepository.loadRestoreTypes(),
            systemAppsRestoreTypes = preferencesRepository.loadRestoreTypes().forSystemApp(),
            allowDowngrade = preferencesRepository.loadAllowDowngrade(),
            restoreInstallSource = preferencesRepository.loadRestoreInstallSource()
        )
    )
    val uiState: StateFlow<RestoreUiState> = _uiState.asStateFlow()

    private val _uiEvents = MutableSharedFlow<RestoreUiEvent>(extraBufferCapacity = 1)
    val uiEvents: SharedFlow<RestoreUiEvent> = _uiEvents.asSharedFlow()

    val hasRoot = rootRepository.hasRoot
    val shizukuAccessState = shizukuRepository.accessState

    private val contactAccountsLoader =
        SnapshotSummaryLoader<ContactsBackupMetadata, BackedUpContactAccountSummary, ContactAccountInfo>(
            fileName = ContactsBackupRepository.CONTACTS_FILE_NAME,
            stagingPath = ContactsBackupRepository.CONTACTS_RELATIVE_STAGING_PATH,
            logLabel = "contact accounts",
            metadataOf = { it.deviceData?.contacts },
            withMetadata = { metadata, contacts -> metadata.copy(deviceData = metadata.deviceData?.copy(contacts = contacts)) },
            metadataPath = { it.path },
            cachedSummaries = { it.accounts },
            withSummaries = { contacts, path, summaries -> contacts.copy(path = path, accounts = summaries) },
            parse = contactsBackupRepository::parseContactAccountsFromArchiveJson,
            toItem = { it.toContactAccountInfo(application.getString(R.string.device_data_contacts_local_account)) },
            itemKey = { it.selectionKey },
            itemsOf = { it.contactAccounts },
            withItems = { state, items -> state.copy(contactAccounts = items) }
        )

    private val calendarsLoader =
        SnapshotSummaryLoader<CalendarBackupMetadata, BackedUpCalendarSummary, CalendarInfo>(
            fileName = CalendarBackupRepository.CALENDAR_FILE_NAME,
            stagingPath = CalendarBackupRepository.CALENDAR_RELATIVE_STAGING_PATH,
            logLabel = "calendars",
            metadataOf = { it.deviceData?.calendar },
            withMetadata = { metadata, calendar -> metadata.copy(deviceData = metadata.deviceData?.copy(calendar = calendar)) },
            metadataPath = { it.path },
            cachedSummaries = { it.calendars },
            withSummaries = { calendar, path, summaries -> calendar.copy(path = path, calendars = summaries) },
            parse = calendarBackupRepository::parseCalendarsFromArchiveJson,
            toItem = { it.toCalendarInfo(CalendarBackupRepository.DEFAULT_CALENDAR_COLOR) },
            itemKey = { it.selectionKey },
            itemsOf = { it.calendars },
            withItems = { state, items -> state.copy(calendars = items) }
        )

    init {
        observeOperationState()
        if (snapshotId.isNotBlank()) {
            loadSnapshotDetails(snapshotId)
        }
    }

    private fun observeOperationState() {
        viewModelScope.launch {
            operationWorkRepository.operationState.collect { state ->
                val isRestore = state.operationType == OperationType.RESTORE
                _uiState.update {
                    it.copy(
                        isRestoring = isRestore && state.isRunning
                    )
                }
            }
        }
    }

    private fun setError(message: String?) = _uiState.update { it.copy(error = message) }

    private fun loadSnapshotDetails(snapshotId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, backupDetails = emptyList()) }
            try {
                val selectedRepoKey = repositoriesRepository.selectedRepository.first()
                val repo = selectedRepoKey?.let { repositoriesRepository.getRepositoryByKey(it) }
                val repoPath = repo?.path
                val password = selectedRepoKey?.let { repositoriesRepository.getRepositoryPassword(it) }
                val repoId = repo?.id

                if (repoPath != null && password != null && repoId != null) {
                    val executionEnvironment = repositoriesRepository.getExecutionEnvironmentVariables(selectedRepoKey)
                    val resticOptions = repositoriesRepository.getExecutionResticOptions(selectedRepoKey)

                    val foundSnapshot = resticRepository.getSnapshotsForRepo(repoPath)
                        ?.find { it.id.startsWith(snapshotId) }
                        ?: resticRepository.getSnapshots(
                            repoPath,
                            password,
                            executionEnvironment,
                            resticOptions
                        ).fold(
                            onSuccess = { snapshots -> snapshots.find { it.id.startsWith(snapshotId) } },
                            onFailure = {
                                setError(it.message)
                                return@launch
                            }
                        )
                    _uiState.update { it.copy(snapshot = foundSnapshot) }
                    if (foundSnapshot != null) {
                        val metadata = metadataRepository.getMetadataForSnapshot(repoId, foundSnapshot.id)
                            ?: resticRepository.recoverMetadataFromSnapshot(
                                repoPath = repoPath,
                                password = password,
                                snapshotId = foundSnapshot.id,
                                environmentVariables = executionEnvironment,
                                resticOptions = resticOptions
                            ).onSuccess {
                                metadataRepository.saveMetadataForSnapshot(repoId, foundSnapshot.id, it)
                            }.onFailure {
                                android.util.Log.e("RestoreViewModel", "Failed to recover metadata: ${it.message}")
                            }.getOrNull()
                        processSnapshot(foundSnapshot, metadata)
                    } else {
                        setError(application.getString(R.string.error_snapshot_not_found))
                    }
                } else {
                    setError(application.getString(R.string.error_repository_password_or_id_not_found))
                }
            } catch (e: Exception) {
                setError(e.message)
            } finally {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    private suspend fun processSnapshot(snapshot: SnapshotInfo, metadata: RestoidMetadata?) {
        val appMetadataMap = metadata?.apps.orEmpty().filterKeys { it != application.packageName }
        val details = if (appMetadataMap.isEmpty()) emptyList<BackupDetail>() else {
            val appInfos = appInfoRepository.getAppInfoForPackages(appMetadataMap.keys.toList())
            withContext(Dispatchers.Default) {
                val appInfoMap = appInfos.associateBy { it.packageName }
                val itemsResolver = SnapshotBackedUpItemsResolver(application, snapshot.paths)

                appMetadataMap.map { (packageName, appMeta) ->
                    val appInfo = appInfoMap[packageName]
                    val items = itemsResolver.resolve(packageName, appMeta)

                    val isInstalled = appInfo != null && !appInfo.isArchived
                    val isDowngrade = appInfo != null && appMeta.versionCode < appInfo.versionCode

                    val isSystemApp = appMeta.isSystemApp || appInfo?.isSystemApp == true
                    val finalAppInfo = appInfo ?: AppInfo(
                        name = appMeta.appName ?: packageName,
                        packageName = packageName,
                        versionName = appMeta.versionName,
                        versionCode = appMeta.versionCode,
                        icon = application.packageManager.defaultActivityIcon,
                        apkPaths = emptyList(),
                        isSelected = true,
                        firstInstallTime = 0L,
                        isSystemApp = isSystemApp
                    )

                    BackupDetail(
                        appInfo = finalAppInfo.copy(
                            isSystemApp = isSystemApp,
                            hasKeystoreKeys = appMeta.hasKeystoreKeys,
                            hasSoftwareKeys = appMeta.hasSoftwareKeysBackup()
                        ),
                        backedUpItems = items,
                        versionName = appMeta.versionName,
                        versionCode = appMeta.versionCode,
                        backupSize = appMeta.size,
                        isDowngrade = isDowngrade,
                        isInstalled = isInstalled,
                        isSystemApp = isSystemApp,
                        detailedSizes = appMeta.detailedSizes,
                        hasApkBackup = itemsResolver.hasApk(packageName),
                        canInstallArchived = appMeta.archiveInfo != null && !appMeta.installerPackageName.isNullOrBlank()
                    )
                }
            }
        }

        val softkeystoreAvailable = withContext(Dispatchers.IO) { Softkeystore.refresh() }
        _uiState.update { state ->
            val baseState = if (
                softkeystoreAvailable &&
                !state.restoreTypes.softwareKeys &&
                !preferencesRepository.hasSavedRestoreSoftwareKeys()
            ) {
                state.copy(
                    restoreTypes = state.restoreTypes.copy(softwareKeys = true)
                )
            } else {
                state
            }
            applyLoadedSnapshotToState(baseState, metadata, details)
        }
        contactAccountsLoader.reset(metadata)
        calendarsLoader.reset(metadata)
    }

    fun setSortOrder(order: AppSortOrder) = _uiState.update {
        if (it.sortOrder == order) it else it.copy(sortOrder = order, backupDetails = sortBackupDetails(it.backupDetails, order))
    }

    fun toggleInstallFilter(filter: RestoreInstallFilter) = _uiState.update {
        it.copy(appFilter = it.appFilter.toggleInstall(filter))
    }

    fun toggleSelectionFilter(filter: RestoreSelectionFilter) = _uiState.update {
        it.copy(appFilter = it.appFilter.toggleSelection(filter))
    }

    fun toggleDowngradesOnlyFilter() = _uiState.update {
        it.copy(appFilter = it.appFilter.toggleDowngradesOnly())
    }

    fun clearAppFilter() = _uiState.update {
        if (!it.appFilter.isActive) it else it.copy(appFilter = RestoreAppFilter())
    }

    fun setRestoreAppsEnabled(enabled: Boolean) = _uiState.update {
        it.copy(restoreAppsEnabled = enabled && it.hasAppsInSnapshot)
    }
    fun setRestoreSystemAppsEnabled(enabled: Boolean) = _uiState.update {
        it.copy(restoreSystemAppsEnabled = enabled && it.hasInstalledSystemAppsInSnapshot)
    }
    fun setSystemAppSortOrder(order: AppSortOrder) = _uiState.update {
        if (it.systemAppSortOrder == order) it else it.copy(
            systemAppSortOrder = order,
            systemAppBackupDetails = sortBackupDetails(it.systemAppBackupDetails, order)
        )
    }
    fun toggleSystemAppInstallFilter(filter: RestoreInstallFilter) = _uiState.update {
        it.copy(systemAppFilter = it.systemAppFilter.toggleInstall(filter))
    }
    fun toggleSystemAppSelectionFilter(filter: RestoreSelectionFilter) = _uiState.update {
        it.copy(systemAppFilter = it.systemAppFilter.toggleSelection(filter))
    }
    fun clearSystemAppFilter() = _uiState.update {
        if (!it.systemAppFilter.isActive) it else it.copy(systemAppFilter = RestoreAppFilter())
    }
    fun toggleRestoreSystemAppSelection(packageName: String) = _uiState.update { state ->
        state.copy(
            systemAppRestoreTypes = state.systemAppRestoreTypes.ensurePackage(
                packageName,
                state.systemAppsRestoreTypes.forSystemApp()
            ),
            systemAppBackupDetails = state.systemAppBackupDetails.map { detail ->
                if (detail.appInfo.packageName == packageName && detail.isInstalled) {
                    detail.copy(appInfo = detail.appInfo.copy(isSelected = !detail.appInfo.isSelected))
                } else {
                    detail
                }
            }
        )
    }
    fun toggleAllRestoreSystemAppsSelection(targetPackageNames: Set<String>? = null) = _uiState.update { state ->
        val selectableDetails = state.systemAppBackupDetails.filter { detail ->
            detail.isInstalled && (targetPackageNames == null || detail.appInfo.packageName in targetPackageNames)
        }
        if (selectableDetails.isEmpty()) return@update state
        val shouldSelectAll = selectableDetails.any { !it.appInfo.isSelected }
        val targetPackages = selectableDetails.mapTo(mutableSetOf()) { it.appInfo.packageName }
        val defaultTypes = state.systemAppsRestoreTypes.forSystemApp()
        state.copy(
            systemAppRestoreTypes = buildMap(state.systemAppRestoreTypes.size + selectableDetails.size) {
                putAll(state.systemAppRestoreTypes)
                for (detail in selectableDetails) {
                    putIfAbsent(detail.appInfo.packageName, defaultTypes)
                }
            },
            systemAppBackupDetails = state.systemAppBackupDetails.map { detail ->
                if (detail.appInfo.packageName in targetPackages) {
                    detail.copy(appInfo = detail.appInfo.copy(isSelected = shouldSelectAll))
                } else {
                    detail
                }
            }
        )
    }
    fun setSystemAppRestoreTypes(packageName: String, restoreTypes: RestoreTypes) = _uiState.update {
        it.copy(systemAppRestoreTypes = it.systemAppRestoreTypes + (packageName to restoreTypes.forSystemApp()))
    }
    fun setSelectedSystemAppsRestoreTypes(
        restoreTypes: RestoreTypes,
        targetPackageNames: Set<String>? = null
    ) = _uiState.update { state ->
        val sanitized = restoreTypes.forSystemApp()
        val selectedPackageNames = state.systemAppBackupDetails
            .filter { detail ->
                detail.appInfo.isSelected &&
                    detail.isInstalled &&
                    (targetPackageNames == null || detail.appInfo.packageName in targetPackageNames)
            }
            .map { it.appInfo.packageName }
        state.copy(
            systemAppsRestoreTypes = if (targetPackageNames == null) sanitized else state.systemAppsRestoreTypes,
            systemAppRestoreTypes = state.systemAppRestoreTypes + selectedPackageNames.associateWith { sanitized }
        )
    }
    private var systemAppsConfirmBlockedItems: List<io.github.hddq.restoid.ui.shared.SkippedTaskItem>? = null

    fun dismissSystemAppsRestoreConfirmDialog() {
        systemAppsConfirmBlockedItems = null
        _uiState.update { it.copy(showSystemAppsRestoreConfirmDialog = false) }
    }
    fun confirmSystemAppsRestore() {
        val blocked = systemAppsConfirmBlockedItems
        systemAppsConfirmBlockedItems = null
        _uiState.update { it.copy(showSystemAppsRestoreConfirmDialog = false) }
        startRestore(
            afterPermissionPrompt = true,
            confirmedBlockedItems = blocked,
            confirmedSystemApps = true
        )
    }
    fun setRestoreCustomDirectoriesEnabled(enabled: Boolean) = _uiState.update {
        it.copy(restoreCustomDirectoriesEnabled = enabled && it.hasCustomDirectoriesInSnapshot)
    }
    fun setRestoreDeviceDataEnabled(enabled: Boolean) = _uiState.update {
        it.copy(restoreDeviceDataEnabled = enabled && it.hasDeviceDataInSnapshot)
    }
    fun setRestoreSoftkeystoreIdentityEnabled(enabled: Boolean) = _uiState.update {
        it.copy(restoreSoftkeystoreIdentityEnabled = enabled && it.hasSoftkeystoreIdentityInSnapshot)
    }
    fun setRestoreContactsEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreContactsEnabled = enabled) }
    fun setRestoreCallLogsEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreCallLogsEnabled = enabled) }
    fun setRestoreMessagesEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreMessagesEnabled = enabled) }
    fun setRestoreIncludeMms(includeMms: Boolean) = _uiState.update { it.copy(restoreIncludeMms = includeMms) }
    fun setRestoreCalendarEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreCalendarEnabled = enabled) }
    fun setRestoreHealthConnectEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreHealthConnectEnabled = enabled) }
    fun setRestoreAndroidSettingsEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreAndroidSettingsEnabled = enabled) }
    fun setRestoreWifiNetworksEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreWifiNetworksEnabled = enabled) }
    fun setRestoreWallpaperEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreWallpaperEnabled = enabled) }

    fun loadSnapshotContactAccounts(force: Boolean = false) = contactAccountsLoader.load(force)
    fun toggleAllContactAccounts() = contactAccountsLoader.toggleAll()
    fun toggleContactAccount(selectionKey: String) = contactAccountsLoader.toggle(selectionKey)

    fun loadSnapshotCalendars(force: Boolean = false) = calendarsLoader.load(force)
    fun toggleAllCalendars() = calendarsLoader.toggleAll()
    fun toggleCalendar(selectionKey: String) = calendarsLoader.toggle(selectionKey)

    /**
     * Loads per-item summaries (contact accounts, calendars) of a device-data archive in the snapshot.
     * Backwards compatibility: legacy snapshots do not record these summaries in restoid.json, so the archive
     * is inspected via `restic dump --no-lock` on demand and the summaries are cached in MetadataRepository.
     */
    private inner class SnapshotSummaryLoader<M : Any, S, T>(
        private val fileName: String,
        private val stagingPath: String,
        private val logLabel: String,
        private val metadataOf: (RestoidMetadata) -> M?,
        private val withMetadata: (RestoidMetadata, M) -> RestoidMetadata,
        private val metadataPath: (M) -> String,
        private val cachedSummaries: (M) -> List<S>?,
        private val withSummaries: (M, String, List<S>) -> M,
        private val parse: (String) -> List<S>,
        private val toItem: (S) -> T,
        private val itemKey: (T) -> String,
        private val itemsOf: (RestoreUiState) -> SnapshotItemsState<T>,
        private val withItems: (RestoreUiState, SnapshotItemsState<T>) -> RestoreUiState
    ) {
        private var requestId = 0L
        private var loaded = false

        private fun updateItems(transform: (SnapshotItemsState<T>) -> SnapshotItemsState<T>) =
            _uiState.update { withItems(it, transform(itemsOf(it))) }

        fun reset(metadata: RestoidMetadata?) {
            requestId++
            val cached = metadata?.let(metadataOf)?.let(cachedSummaries)
            updateItems { SnapshotItemsState(available = cached?.map(toItem).orEmpty()) }
            loaded = cached != null
        }

        fun load(force: Boolean) {
            val state = _uiState.value
            val meta = state.metadata?.let(metadataOf)
            if (meta == null) {
                updateItems { it.copy(available = emptyList(), isLoading = false, error = null) }
                loaded = false
                return
            }

            val cached = cachedSummaries(meta)
            if (!force && cached != null) {
                val refresh = !loaded || itemsOf(state).available.isEmpty()
                updateItems { it.copy(available = if (refresh) cached.map(toItem) else it.available, error = null) }
                loaded = true
                return
            }

            if (!force && (itemsOf(state).isLoading || loaded)) return

            val currentSnapshot = state.snapshot
            if (currentSnapshot == null) {
                updateItems { it.copy(error = application.getString(R.string.restore_device_data_load_failed)) }
                return
            }

            val id = ++requestId
            updateItems { it.copy(isLoading = true, error = null) }

            viewModelScope.launch {
                try {
                    val selectedRepoKey = repositoriesRepository.selectedRepository.first()
                    val repo = selectedRepoKey?.let { repositoriesRepository.getRepositoryByKey(it) }
                    val repoPath = repo?.path
                    val repoId = repo?.id
                    val password = selectedRepoKey?.let { repositoriesRepository.getRepositoryPassword(it) }
                    if (repoPath == null || repoId == null || password == null) {
                        throw IllegalStateException(application.getString(R.string.error_repository_password_or_id_not_found))
                    }
                    val directPath = "${metadataPath(meta).trimEnd('/')}/$fileName"
                    val (content, resolvedDirPath) = withContext(Dispatchers.IO) {
                        val executionEnvironment = repositoriesRepository.getExecutionEnvironmentVariables(selectedRepoKey)
                        val resticOptions = repositoriesRepository.getExecutionResticOptions(selectedRepoKey)
                        suspend fun dump(filePath: String) = resticRepository.dump(
                            repoPath = repoPath,
                            password = password,
                            snapshotId = currentSnapshot.id,
                            filePath = filePath,
                            environmentVariables = executionEnvironment,
                            resticOptions = resticOptions,
                            noLock = true
                        )
                        dump(directPath).fold(
                            onSuccess = { dumped -> dumped to null },
                            onFailure = { directError ->
                                val paths = resticRepository.ls(
                                    repoPath = repoPath,
                                    password = password,
                                    snapshotId = currentSnapshot.id,
                                    environmentVariables = executionEnvironment,
                                    resticOptions = resticOptions,
                                    noLock = true
                                ).getOrElse { throw directError }
                                val fallbackPath = paths.find { it.endsWith("/$stagingPath/$fileName") }
                                    ?: paths.find { it.endsWith("/$fileName") }
                                    ?: throw directError
                                dump(fallbackPath).getOrThrow() to parentDirectoryPath(fallbackPath)
                            }
                        )
                    }

                    val summaries = withContext(Dispatchers.Default) { parse(content) }
                    if (requestId != id) return@launch

                    metadataUpdateMutex.withLock {
                        if (requestId != id) return@withLock
                        val currentMetadata = _uiState.value.metadata ?: return@withLock
                        val currentMeta = metadataOf(currentMetadata) ?: return@withLock
                        val updatedMetadata = withMetadata(
                            currentMetadata,
                            withSummaries(currentMeta, resolvedDirPath ?: metadataPath(currentMeta), summaries)
                        )
                        _uiState.update { it.copy(metadata = updatedMetadata) }
                        metadataRepository.saveMetadataForSnapshot(repoId, currentSnapshot.id, updatedMetadata)
                    }

                    if (requestId == id) {
                        updateItems { it.copy(available = summaries.map(toItem)) }
                        loaded = true
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("RestoreViewModel", "Failed to load $logLabel from snapshot", e)
                    if (requestId == id) {
                        updateItems {
                            it.copy(
                                error = e.message?.takeIf { message -> message.isNotBlank() }
                                    ?: application.getString(R.string.restore_device_data_load_failed)
                            )
                        }
                    }
                } finally {
                    if (requestId == id) {
                        updateItems { it.copy(isLoading = false) }
                    }
                }
            }
        }

        fun toggleAll() = updateItems { items ->
            val allSelected = items.selectAll ||
                (items.available.isNotEmpty() && items.available.all { itemKey(it) in items.selectedKeys })
            items.copy(selectAll = !allSelected, selectedKeys = emptySet())
        }

        fun toggle(selectionKey: String) = updateItems { items ->
            val allKeys = items.available.map(itemKey).toSet()
            val currentKeys = if (items.selectAll) allKeys else items.selectedKeys
            val updatedKeys = if (selectionKey in currentKeys) currentKeys - selectionKey else currentKeys + selectionKey
            val newSelectAll = allKeys.isNotEmpty() && allKeys.all { it in updatedKeys }
            items.copy(selectAll = newSelectAll, selectedKeys = if (newSelectAll) emptySet() else updatedKeys)
        }
    }

    private fun parentDirectoryPath(filePath: String): String? {
        val slashIndex = filePath.lastIndexOf('/')
        return when {
            slashIndex < 0 -> null
            slashIndex == 0 -> "/"
            else -> filePath.substring(0, slashIndex)
        }
    }

    fun dismissPermissionPreflight() {
        _uiState.update { it.copy(pendingPermissionPreflight = null) }
    }

    fun confirmRestoreWithoutSkipped() {
        val pending = _uiState.value.pendingPermissionPreflight ?: return
        _uiState.update { it.copy(pendingPermissionPreflight = null) }
        if (!pending.hasRunnableItems) return
        startRestore(
            afterPermissionPrompt = true,
            confirmedBlockedItems = pending.blockedItems,
            confirmedSystemApps = false
        )
    }

    // The role request comes last, after the skip prompt, so resume past the prompts.
    private var smsRoleConfirmedBlockedItems: List<io.github.hddq.restoid.ui.shared.SkippedTaskItem>? = null
    private var smsRoleConfirmedSystemApps: Boolean = false

    fun continueRestoreAfterSmsRole() {
        startRestore(
            afterPermissionPrompt = true,
            confirmedBlockedItems = smsRoleConfirmedBlockedItems,
            confirmedSystemApps = smsRoleConfirmedSystemApps
        )
    }

    fun startRestore(
        afterPermissionPrompt: Boolean = false,
        confirmedBlockedItems: List<io.github.hddq.restoid.ui.shared.SkippedTaskItem>? = null,
        confirmedSystemApps: Boolean = false
    ) {
        val s = _uiState.value
        if (s.isRestoring) return
        preferencesRepository.saveRestoreTypes(s.restoreTypes)
        preferencesRepository.saveAllowDowngrade(s.allowDowngrade)
        preferencesRepository.saveRestoreInstallSource(s.restoreInstallSource)

        val selectedRepoKey = repositoriesRepository.selectedRepository.value
        val selectedRepository = selectedRepoKey?.let { repositoriesRepository.getRepositoryByKey(it) }
        val currentSnapshot = s.snapshot

        fun failPreflight(error: String) {
            _uiEvents.tryEmit(RestoreUiEvent.ShowError(error))
        }

        if (!resticBinaryManager.isInstalled || selectedRepository?.path == null || currentSnapshot == null) {
            failPreflight(application.getString(R.string.restore_error_preflight_failed))
            return
        }

        val selected = s.toRestoreRequest(selectedRepoKey, currentSnapshot.id)
        if (!selected.hasItems()) {
            failPreflight(application.getString(R.string.restore_error_no_items_selected))
            return
        }

        val hasShizuku = shizukuAccessState.value == ShizukuAccessState.Granted
        // Ask for runtime permissions first; whatever is still missing is then listed in the skip prompt.
        if (!afterPermissionPrompt && confirmedBlockedItems == null) {
            val deviceData = selected.deviceData
            val missingRuntimePermissions = buildList {
                if (deviceData.contacts) {
                    add(android.Manifest.permission.READ_CONTACTS)
                    add(android.Manifest.permission.WRITE_CONTACTS)
                }
                if (deviceData.callLogs) {
                    add(android.Manifest.permission.READ_CALL_LOG)
                    add(android.Manifest.permission.WRITE_CALL_LOG)
                }
                if (deviceData.calendar) {
                    add(android.Manifest.permission.READ_CALENDAR)
                    add(android.Manifest.permission.WRITE_CALENDAR)
                }
            }.filter { application.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
            if (missingRuntimePermissions.isNotEmpty()) {
                _uiEvents.tryEmit(RestoreUiEvent.RequestDeviceDataPermissions(missingRuntimePermissions))
                return
            }
        }

        // The default SMS role is requested right before enqueue, so it is not reported as missing here.
        val access = AccessSnapshot.current(application, root = hasRoot.value, shizuku = hasShizuku).copy(defaultSmsApp = true)
        val missing = selected.missingAccess(access)
        val blockedItems = missing.map {
            io.github.hddq.restoid.ui.shared.SkippedTaskItem(application.getString(it.item.labelRes), application.getString(it.reasonRes))
        }
        val request = selected.without(missing)

        val hasUnconfirmedBlocked = confirmedBlockedItems == null ||
            blockedItems.any { it !in confirmedBlockedItems }
        if (blockedItems.isNotEmpty() && hasUnconfirmedBlocked) {
            _uiState.update {
                it.copy(
                    pendingPermissionPreflight = RestorePermissionPreflight(
                        blockedItems = blockedItems,
                        hasRunnableItems = request.hasItems()
                    )
                )
            }
            return
        }

        if (!request.hasItems()) {
            failPreflight(application.getString(R.string.restore_error_no_items_selected))
            return
        }

        if (request.deviceData.contacts && !s.contactAccounts.selectAll && s.contactAccounts.selectedKeys.isEmpty()) {
            failPreflight(application.getString(R.string.restore_error_contacts_none_selected))
            return
        }

        if (request.deviceData.calendar && !s.calendars.selectAll && s.calendars.selectedKeys.isEmpty()) {
            failPreflight(application.getString(R.string.restore_error_calendar_none_selected))
            return
        }

        if (request.selectedApps.isNotEmpty() && request.appRestoreTypes.values.none { it.anyEnabled() }) {
            failPreflight(application.getString(R.string.restore_error_no_restore_types_selected))
            return
        }

        findConflictingCustomDirectoryRestoreTarget(
            selectedPaths = request.selectedCustomDirectories,
            destinations = request.customDirectoryDestinations,
            preserveFullPath = request.preserveCustomDirectoryPaths
        )?.let { conflictingTarget ->
            failPreflight(application.getString(R.string.restore_error_conflicting_destination, conflictingTarget))
            return
        }

        repositoriesRepository.missingCredential(selectedRepoKey, selectedRepository, includePassword = false)?.let {
            failPreflight(application.getString(it.errorRes))
            return
        }

        val password = repositoriesRepository.getRepositoryPassword(selectedRepoKey)
        if (password == null) {
            failPreflight(application.getString(R.string.restore_error_password_not_found))
            return
        }

        if (operationWorkRepository.operationState.value.isRunning) {
            _uiState.update { it.copy(operationBlocked = true) }
            return
        }

        val systemPackages = s.systemAppBackupDetails.mapTo(mutableSetOf()) { it.appInfo.packageName }
        val requestIncludesSystemApps = request.selectedApps.any { it.packageName in systemPackages }
        if (requestIncludesSystemApps && !confirmedSystemApps) {
            systemAppsConfirmBlockedItems = confirmedBlockedItems
            _uiState.update { it.copy(showSystemAppsRestoreConfirmDialog = true) }
            return
        }

        if (request.deviceData.messages && !hasRoot.value && !hasShizuku &&
            !io.github.hddq.restoid.data.SmsRoleManager(application).isDefaultSmsApp()
        ) {
            smsRoleConfirmedBlockedItems = confirmedBlockedItems
            smsRoleConfirmedSystemApps = confirmedSystemApps
            _uiEvents.tryEmit(RestoreUiEvent.RequestDefaultSmsRole)
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            val enqueued = operationWorkRepository.enqueueRestore(request)
            if (enqueued) {
                _uiState.update { it.copy(navigateToOperationProgress = true) }
            } else {
                _uiState.update { it.copy(operationBlocked = true) }
            }
        }
    }

    fun onDone() {
        operationWorkRepository.clearFinished(OperationType.RESTORE)
    }

    fun consumeOperationBlocked() = _uiState.update { it.copy(operationBlocked = false) }

    fun consumeNavigateToOperationProgress() = _uiState.update { it.copy(navigateToOperationProgress = false) }

    fun toggleRestoreAppSelection(packageName: String) = _uiState.update { state ->
        val detail = state.backupDetails.find { it.appInfo.packageName == packageName }
        val defaultTypes = detail?.let { state.restoreTypes.forBackupDetail(it) } ?: state.restoreTypes
        state.copy(
            appRestoreTypes = state.appRestoreTypes.ensurePackage(packageName, defaultTypes),
            backupDetails = state.backupDetails.map { item ->
                if (item.appInfo.packageName == packageName && (state.allowDowngrade || !item.isDowngrade)) {
                    item.copy(appInfo = item.appInfo.copy(isSelected = !item.appInfo.isSelected))
                } else {
                    item
                }
            }
        )
    }

    fun toggleAllRestoreSelection(targetPackageNames: Set<String>? = null) = _uiState.update { state ->
        toggleRestoreSelectionInState(state, targetPackageNames)
    }

    fun toggleCustomDirectory(path: String) = _uiState.update {
        it.copy(customDirectories = it.customDirectories + (path to !(it.customDirectories[path] ?: true)))
    }

    fun toggleAllCustomDirectoriesSelection() = _uiState.update {
        val shouldSelectAll = it.customDirectories.values.any { selected -> !selected }
        it.copy(customDirectories = it.customDirectories.mapValues { shouldSelectAll })
    }

    fun setCustomDirectoryDestination(path: String, destinationParent: String?) = _uiState.update { state ->
        val normalized = normalizeDestinationForSource(path, destinationParent, state.preserveCustomDirectoryPaths)
        val updated = if (normalized == null) {
            state.customDirectoryDestinations - path
        } else {
            state.customDirectoryDestinations + (path to normalized)
        }
        state.copy(customDirectoryDestinations = updated)
    }

    fun setSelectedCustomDirectoriesDestination(destinationParent: String?) = _uiState.update { state ->
        val selectedPaths = state.customDirectories.filterValues { it }.keys
        val updated = buildMap(state.customDirectoryDestinations.size + selectedPaths.size) {
            putAll(state.customDirectoryDestinations)
            for (path in selectedPaths) {
                val normalized = normalizeDestinationForSource(path, destinationParent, state.preserveCustomDirectoryPaths)
                if (normalized == null) remove(path) else put(path, normalized)
            }
        }
        state.copy(customDirectoryDestinations = updated)
    }

    fun setPreserveCustomDirectoryPaths(preserve: Boolean) = _uiState.update { state ->
        state.copy(preserveCustomDirectoryPaths = preserve)
    }

    private fun normalizeDestinationForSource(
        sourcePath: String,
        destinationParent: String?,
        preserveFullPath: Boolean
    ): String? {
        val cleanDest = destinationParent?.takeIf { it.isNotBlank() }
            ?.trimEnd('/')?.ifEmpty { "/" }
            ?: return null
        val originalTarget = sourcePath.trimEnd('/').ifEmpty { "/" }
        val resolved = resolveCustomDirectoryRestoreTarget(sourcePath, cleanDest, preserveFullPath)
            .trimEnd('/').ifEmpty { "/" }
        return if (resolved == originalTarget) null else cleanDest
    }

    fun setAllowDowngrade(value: Boolean) = _uiState.update { state ->
        state.copy(
            allowDowngrade = value,
            backupDetails = if (value) state.backupDetails else state.backupDetails.map { detail ->
                if (detail.isDowngrade) detail.copy(appInfo = detail.appInfo.copy(isSelected = false)) else detail
            }
        )
    }

    fun setRestoreInstallSource(value: Boolean) = _uiState.update { it.copy(restoreInstallSource = value) }

    fun setAppRestoreTypes(packageName: String, restoreTypes: RestoreTypes) = _uiState.update { state ->
        val detail = state.backupDetails.find { it.appInfo.packageName == packageName }
        val sanitized = detail?.let { restoreTypes.forBackupDetail(it) } ?: restoreTypes
        state.copy(appRestoreTypes = state.appRestoreTypes + (packageName to sanitized))
    }

    fun setSelectedAppsRestoreTypes(
        restoreTypes: RestoreTypes,
        targetPackageNames: Set<String>? = null
    ) = _uiState.update { state ->
        val selectedDetails = state.backupDetails
            .filter { detail ->
                detail.appInfo.isSelected &&
                    (state.allowDowngrade || !detail.isDowngrade) &&
                    (targetPackageNames == null || detail.appInfo.packageName in targetPackageNames)
            }
        state.copy(
            restoreTypes = if (targetPackageNames == null) restoreTypes else state.restoreTypes,
            appRestoreTypes = state.appRestoreTypes + selectedDetails.associate { detail ->
                detail.appInfo.packageName to restoreTypes.forBackupDetail(detail)
            }
        )
    }

    private fun Map<String, RestoreTypes>.ensurePackage(packageName: String, defaultTypes: RestoreTypes): Map<String, RestoreTypes> {
        return if (containsKey(packageName)) this else this + (packageName to defaultTypes)
    }
}
