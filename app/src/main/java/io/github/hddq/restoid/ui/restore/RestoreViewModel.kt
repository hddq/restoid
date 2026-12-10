package io.github.hddq.restoid.ui.restore

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AppInfoRepository
import io.github.hddq.restoid.data.CalendarBackupRepository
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
import io.github.hddq.restoid.model.WifiNetworksBackupMetadata
import io.github.hddq.restoid.model.toCalendarInfo
import io.github.hddq.restoid.model.toContactAccountInfo
import io.github.hddq.restoid.ui.shared.AppSortOrder
import io.github.hddq.restoid.ui.shared.sortBackupDetails
import io.github.hddq.restoid.work.DeviceDataRestoreSelection
import io.github.hddq.restoid.work.OperationWorkRepository
import io.github.hddq.restoid.work.RestoreAppSelection
import io.github.hddq.restoid.work.RestoreTypeSelection
import io.github.hddq.restoid.work.RestoreWorkRequest
import io.github.hddq.restoid.work.findConflictingCustomDirectoryRestoreTarget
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
    val data: Boolean = true,
    val deviceProtectedData: Boolean = true,
    val externalData: Boolean = false,
    val obb: Boolean = false,
    val media: Boolean = false,
    val permissions: Boolean = true,
    val specialAccess: Boolean = true,
    val accessibility: Boolean = true,
    val ssaid: Boolean = false
) {
    fun toSelection(): RestoreTypeSelection {
        return RestoreTypeSelection(
            apk = apk,
            data = data,
            deviceProtectedData = deviceProtectedData,
            externalData = externalData,
            obb = obb,
            media = media,
            permissions = permissions,
            specialAccess = specialAccess,
            accessibility = accessibility,
            ssaid = ssaid
        )
    }

    fun anyEnabled(): Boolean {
        return apk || data || deviceProtectedData || externalData || obb || media ||
            permissions || specialAccess || accessibility || ssaid
    }
}

fun RestoreTypeSelection.toUiModel(): RestoreTypes {
    return RestoreTypes(
        apk = apk,
        data = data,
        deviceProtectedData = deviceProtectedData,
        externalData = externalData,
        obb = obb,
        media = media,
        permissions = permissions,
        specialAccess = specialAccess,
        accessibility = accessibility,
        ssaid = ssaid
    )
}

sealed interface RestoreUiEvent {
    data object NavigateToOperationProgress : RestoreUiEvent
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

internal data class RestorePermissionEvaluation(
    val blockedItems: List<io.github.hddq.restoid.ui.shared.SkippedTaskItem>,
    val hasRunnableItems: Boolean,
    val selectedApps: List<BackupDetail>,
    val selectedCustomDirectories: List<String>,
    val restoreContacts: Boolean,
    val restoreCallLogs: Boolean,
    val restoreMessages: Boolean,
    val restoreCalendar: Boolean,
    val restoreHealthConnect: Boolean,
    val restoreAndroidSettings: Boolean,
    val restoreWifiNetworks: Boolean
)

internal fun applyLoadedSnapshotToState(
    state: RestoreUiState,
    metadata: RestoidMetadata?,
    details: List<BackupDetail>
): RestoreUiState {
    val deviceData = metadata?.deviceData
    val hasContacts = deviceData?.contacts != null
    val hasCallLogs = deviceData?.callLogs != null
    val hasMessages = deviceData?.messages != null
    val hasCalendar = deviceData?.calendar != null
    val hasHealthConnect = deviceData?.healthConnect != null
    val hasAndroidSettings = deviceData?.androidSettings != null
    val hasWifiNetworks = deviceData?.wifiNetworks != null
    val customDirectories = metadata?.customDirectories.orEmpty().mapValues { true }
    return state.copy(
        metadata = metadata,
        backupDetails = sortBackupDetails(details, state.sortOrder),
        appRestoreTypes = details.associate { detail ->
            detail.appInfo.packageName to (state.appRestoreTypes[detail.appInfo.packageName] ?: state.restoreTypes)
        },
        customDirectories = customDirectories,
        customDirectoryDestinations = state.customDirectoryDestinations.filterKeys { it in customDirectories },
        restoreAppsEnabled = details.isNotEmpty(),
        restoreCustomDirectoriesEnabled = customDirectories.isNotEmpty(),
        restoreContactsEnabled = hasContacts,
        restoreCallLogsEnabled = hasCallLogs,
        restoreMessagesEnabled = hasMessages,
        restoreIncludeMms = (deviceData?.messages?.mmsCount ?: 0) > 0,
        restoreCalendarEnabled = hasCalendar,
        restoreHealthConnectEnabled = hasHealthConnect,
        restoreAndroidSettingsEnabled = hasAndroidSettings,
        restoreWifiNetworksEnabled = hasWifiNetworks,
        restoreDeviceDataEnabled = hasContacts ||
            hasCallLogs ||
            hasMessages ||
            hasCalendar ||
            hasHealthConnect ||
            hasAndroidSettings ||
            hasWifiNetworks
    )
}

internal fun evaluateRestorePermissionPreflight(
    state: RestoreUiState,
    hasRoot: Boolean,
    hasShizuku: Boolean,
    hasAllFilesAccess: Boolean,
    hasContactsPerm: Boolean,
    hasCallLogsPerm: Boolean,
    hasCalendarPerm: Boolean,
    isHealthConnectSupportedSdk: Boolean,
    isHealthConnectSupportedEnv: Boolean,
    isAndroidSettingsSupportedSdk: Boolean = true,
    stringFor: (Int) -> String
): RestorePermissionEvaluation {
    val rawSelectedApps = if (state.restoreAppsEnabled) {
        state.backupDetails.filter { it.appInfo.isSelected && (state.allowDowngrade || !it.isDowngrade) }
    } else {
        emptyList()
    }
    val rawSelectedCustomDirectories = if (state.restoreCustomDirectoriesEnabled) {
        state.customDirectories.filter { it.value }.keys.toList()
    } else {
        emptyList()
    }
    val rawRestoreContacts = state.restoreDeviceDataEnabled && state.contactsMetadata != null && state.restoreContactsEnabled
    val rawRestoreCallLogs = state.restoreDeviceDataEnabled && state.callLogsMetadata != null && state.restoreCallLogsEnabled
    val rawRestoreMessages = state.restoreDeviceDataEnabled && state.messagesMetadata != null && state.restoreMessagesEnabled
    val rawRestoreCalendar = state.restoreDeviceDataEnabled && state.calendarMetadata != null && state.restoreCalendarEnabled
    val rawRestoreHealthConnect = state.restoreDeviceDataEnabled && state.healthConnectMetadata != null && state.restoreHealthConnectEnabled
    val rawRestoreAndroidSettings = state.restoreDeviceDataEnabled && state.androidSettingsMetadata != null && state.restoreAndroidSettingsEnabled
    val rawRestoreWifiNetworks = state.restoreDeviceDataEnabled && state.wifiNetworksMetadata != null && state.restoreWifiNetworksEnabled

    val hasPrivilegedAccess = hasRoot || hasShizuku
    val appsBlocked = rawSelectedApps.isNotEmpty() && !hasRoot
    val customDirsBlocked = rawSelectedCustomDirectories.isNotEmpty() && !hasRoot && !hasAllFilesAccess
    val contactsBlocked = rawRestoreContacts && !hasContactsPerm
    val callLogsBlocked = rawRestoreCallLogs && !hasCallLogsPerm
    val calendarBlocked = rawRestoreCalendar && !hasCalendarPerm
    val healthConnectReasonRes = when {
        !rawRestoreHealthConnect -> null
        !isHealthConnectSupportedSdk -> R.string.device_data_health_connect_android_16_required
        !isHealthConnectSupportedEnv -> R.string.device_data_health_connect_primary_user_required
        !hasPrivilegedAccess -> R.string.device_data_privileged_access_required
        else -> null
    }
    val androidSettingsReasonRes = when {
        !rawRestoreAndroidSettings -> null
        !isAndroidSettingsSupportedSdk -> R.string.device_data_android_settings_android_11_required
        !hasPrivilegedAccess -> R.string.device_data_privileged_access_required
        else -> null
    }
    val wifiNetworksBlocked = rawRestoreWifiNetworks && !hasPrivilegedAccess

    val blockedItems = buildList {
        if (appsBlocked) {
            add(
                io.github.hddq.restoid.ui.shared.SkippedTaskItem(
                    stringFor(R.string.run_tasks_applications),
                    stringFor(R.string.device_data_health_connect_root_required)
                )
            )
        }
        if (customDirsBlocked) {
            add(
                io.github.hddq.restoid.ui.shared.SkippedTaskItem(
                    stringFor(R.string.run_tasks_custom_directories),
                    stringFor(R.string.permission_reason_all_files_access)
                )
            )
        }
        if (contactsBlocked) {
            add(
                io.github.hddq.restoid.ui.shared.SkippedTaskItem(
                    stringFor(R.string.device_data_contacts),
                    stringFor(R.string.device_data_contacts_permission_required)
                )
            )
        }
        if (callLogsBlocked) {
            add(
                io.github.hddq.restoid.ui.shared.SkippedTaskItem(
                    stringFor(R.string.device_data_call_logs),
                    stringFor(R.string.device_data_call_logs_permission_required)
                )
            )
        }
        if (calendarBlocked) {
            add(
                io.github.hddq.restoid.ui.shared.SkippedTaskItem(
                    stringFor(R.string.device_data_calendar),
                    stringFor(R.string.device_data_calendar_permission_required)
                )
            )
        }
        if (healthConnectReasonRes != null) {
            add(
                io.github.hddq.restoid.ui.shared.SkippedTaskItem(
                    stringFor(R.string.device_data_health_connect),
                    stringFor(healthConnectReasonRes)
                )
            )
        }
        if (androidSettingsReasonRes != null) {
            add(
                io.github.hddq.restoid.ui.shared.SkippedTaskItem(
                    stringFor(R.string.device_data_android_settings),
                    stringFor(androidSettingsReasonRes)
                )
            )
        }
        if (wifiNetworksBlocked) {
            add(
                io.github.hddq.restoid.ui.shared.SkippedTaskItem(
                    stringFor(R.string.device_data_wifi_networks),
                    stringFor(R.string.device_data_privileged_access_required)
                )
            )
        }
    }

    val selectedApps = if (appsBlocked) emptyList() else rawSelectedApps
    val selectedCustomDirectories = if (customDirsBlocked) emptyList() else rawSelectedCustomDirectories
    val restoreContacts = rawRestoreContacts && !contactsBlocked
    val restoreCallLogs = rawRestoreCallLogs && !callLogsBlocked
    val restoreMessages = rawRestoreMessages
    val restoreCalendar = rawRestoreCalendar && !calendarBlocked
    val restoreHealthConnect = rawRestoreHealthConnect && healthConnectReasonRes == null
    val restoreAndroidSettings = rawRestoreAndroidSettings && androidSettingsReasonRes == null
    val restoreWifiNetworks = rawRestoreWifiNetworks && !wifiNetworksBlocked

    val hasRunnableItems = selectedApps.isNotEmpty() ||
        selectedCustomDirectories.isNotEmpty() ||
        restoreContacts ||
        restoreCallLogs ||
        restoreMessages ||
        restoreCalendar ||
        restoreHealthConnect ||
        restoreAndroidSettings ||
        restoreWifiNetworks

    return RestorePermissionEvaluation(
        blockedItems = blockedItems,
        hasRunnableItems = hasRunnableItems,
        selectedApps = selectedApps,
        selectedCustomDirectories = selectedCustomDirectories,
        restoreContacts = restoreContacts,
        restoreCallLogs = restoreCallLogs,
        restoreMessages = restoreMessages,
        restoreCalendar = restoreCalendar,
        restoreHealthConnect = restoreHealthConnect,
        restoreAndroidSettings = restoreAndroidSettings,
        restoreWifiNetworks = restoreWifiNetworks
    )
}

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
        appRestoreTypes = selectableDetails.fold(state.appRestoreTypes) { acc, detail ->
            if (acc.containsKey(detail.appInfo.packageName)) acc else acc + (detail.appInfo.packageName to state.restoreTypes)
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
    val customDirectories: Map<String, Boolean> = emptyMap(),
    val customDirectoryDestinations: Map<String, String> = emptyMap(),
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
    val restoreDeviceDataEnabled: Boolean = false,
    val restoreContactsEnabled: Boolean = false,
    val restoreCallLogsEnabled: Boolean = false,
    val restoreMessagesEnabled: Boolean = false,
    val restoreIncludeMms: Boolean = true,
    val restoreCalendarEnabled: Boolean = false,
    val restoreHealthConnectEnabled: Boolean = false,
    val restoreAndroidSettingsEnabled: Boolean = false,
    val restoreWifiNetworksEnabled: Boolean = false,
    val isRestoring: Boolean = false,
    val operationBlocked: Boolean = false,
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
    val hasAppsInSnapshot: Boolean get() = backupDetails.isNotEmpty()
    val hasCustomDirectoriesInSnapshot: Boolean get() = customDirectories.isNotEmpty()
    val hasDeviceDataInSnapshot: Boolean get() = contactsMetadata != null ||
        callLogsMetadata != null ||
        messagesMetadata != null ||
        calendarMetadata != null ||
        healthConnectMetadata != null ||
        androidSettingsMetadata != null ||
        wifiNetworksMetadata != null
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

                    val result = resticRepository.getSnapshots(
                        repoPath,
                        password,
                        executionEnvironment,
                        resticOptions
                    )
                    result.fold(
                        onSuccess = { snapshots ->
                            val foundSnapshot = snapshots.find { it.id.startsWith(snapshotId) }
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
                        },
                        onFailure = { setError(it.message) }
                    )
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
            val appInfoMap = appInfoRepository.getAppInfoForPackages(appMetadataMap.keys.toList()).associateBy { it.packageName }

            appMetadataMap.map { (packageName, appMeta) ->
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

                BackupDetail(finalAppInfo, items, appMeta.versionName, appMeta.versionCode, appMeta.size, isDowngrade, isInstalled)
            }
        }

        _uiState.update { state -> applyLoadedSnapshotToState(state, metadata, details) }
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
    fun setRestoreCustomDirectoriesEnabled(enabled: Boolean) = _uiState.update {
        it.copy(restoreCustomDirectoriesEnabled = enabled && it.hasCustomDirectoriesInSnapshot)
    }
    fun setRestoreDeviceDataEnabled(enabled: Boolean) = _uiState.update {
        it.copy(restoreDeviceDataEnabled = enabled && it.hasDeviceDataInSnapshot)
    }
    fun setRestoreContactsEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreContactsEnabled = enabled) }
    fun setRestoreCallLogsEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreCallLogsEnabled = enabled) }
    fun setRestoreMessagesEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreMessagesEnabled = enabled) }
    fun setRestoreIncludeMms(includeMms: Boolean) = _uiState.update { it.copy(restoreIncludeMms = includeMms) }
    fun setRestoreCalendarEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreCalendarEnabled = enabled) }
    fun setRestoreHealthConnectEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreHealthConnectEnabled = enabled) }
    fun setRestoreAndroidSettingsEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreAndroidSettingsEnabled = enabled) }
    fun setRestoreWifiNetworksEnabled(enabled: Boolean) = _uiState.update { it.copy(restoreWifiNetworksEnabled = enabled) }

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

    fun dismissPermissionPreflight() {
        _uiState.update { it.copy(pendingPermissionPreflight = null) }
    }

    fun confirmRestoreWithoutSkipped() {
        val pending = _uiState.value.pendingPermissionPreflight ?: return
        _uiState.update { it.copy(pendingPermissionPreflight = null) }
        if (!pending.hasRunnableItems) return
        startRestore(afterPermissionPrompt = true, confirmedBlockedItems = pending.blockedItems)
    }

    // The role request happens after the permission and skip prompts, so resume past them.
    private var smsRoleConfirmedBlockedItems: List<io.github.hddq.restoid.ui.shared.SkippedTaskItem>? = null

    fun continueRestoreAfterSmsRole() {
        startRestore(afterPermissionPrompt = true, confirmedBlockedItems = smsRoleConfirmedBlockedItems)
    }

    fun startRestore(
        afterPermissionPrompt: Boolean = false,
        confirmedBlockedItems: List<io.github.hddq.restoid.ui.shared.SkippedTaskItem>? = null
    ) {
        val s = _uiState.value
        if (s.isRestoring) return
        preferencesRepository.saveRestoreTypes(s.restoreTypes)
        preferencesRepository.saveAllowDowngrade(s.allowDowngrade)
        preferencesRepository.saveRestoreInstallSource(s.restoreInstallSource)

        val selectedRepoKey = repositoriesRepository.selectedRepository.value
        val selectedRepository = selectedRepoKey?.let { repositoriesRepository.getRepositoryByKey(it) }
        val selectedRepoPath = selectedRepository?.path
        val currentSnapshot = s.snapshot

        val rawSelectedApps = if (s.restoreAppsEnabled) {
            s.backupDetails.filter { it.appInfo.isSelected && (s.allowDowngrade || !it.isDowngrade) }
        } else {
            emptyList()
        }

        val rawSelectedCustomDirectories = if (s.restoreCustomDirectoriesEnabled) {
            s.customDirectories.filter { it.value }.keys.toList()
        } else {
            emptyList()
        }

        val rawRestoreContacts = s.restoreDeviceDataEnabled && s.contactsMetadata != null && s.restoreContactsEnabled
        val rawRestoreCallLogs = s.restoreDeviceDataEnabled && s.callLogsMetadata != null && s.restoreCallLogsEnabled
        val rawRestoreMessages = s.restoreDeviceDataEnabled && s.messagesMetadata != null && s.restoreMessagesEnabled
        val rawRestoreCalendar = s.restoreDeviceDataEnabled && s.calendarMetadata != null && s.restoreCalendarEnabled
        val isHealthConnectSupportedSdk = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedSdk()
        val isHealthConnectSupportedEnv = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedEnvironment()
        val hasPrivilegedAccess = hasRoot.value || shizukuAccessState.value == ShizukuAccessState.Granted
        val rawRestoreHealthConnect = s.restoreDeviceDataEnabled && s.healthConnectMetadata != null && s.restoreHealthConnectEnabled
        val rawRestoreAndroidSettings = s.restoreDeviceDataEnabled && s.androidSettingsMetadata != null && s.restoreAndroidSettingsEnabled
        val rawRestoreWifiNetworks = s.restoreDeviceDataEnabled && s.wifiNetworksMetadata != null && s.restoreWifiNetworksEnabled

        fun failPreflight(error: String) {
            _uiEvents.tryEmit(RestoreUiEvent.ShowError(error))
        }

        if (!resticBinaryManager.isInstalled || selectedRepoPath == null || currentSnapshot == null) {
            failPreflight(application.getString(R.string.restore_error_preflight_failed))
            return
        }

        if (rawSelectedApps.isEmpty() && rawSelectedCustomDirectories.isEmpty() && !rawRestoreContacts && !rawRestoreCallLogs && !rawRestoreMessages && !rawRestoreCalendar && !rawRestoreHealthConnect && !rawRestoreAndroidSettings && !rawRestoreWifiNetworks) {
            failPreflight(application.getString(R.string.restore_error_no_items_selected))
            return
        }

        val callLogsRepo = io.github.hddq.restoid.data.CallLogsBackupRepository(application)
        val hasContactsPerm = contactsBackupRepository.hasReadContactsPermission() && contactsBackupRepository.hasWriteContactsPermission()
        val hasCallLogsPerm = callLogsRepo.hasReadCallLogPermission() && callLogsRepo.hasWriteCallLogPermission()
        val hasCalendarPerm = calendarBackupRepository.hasReadCalendarPermission() && calendarBackupRepository.hasWriteCalendarPermission()

        if (!afterPermissionPrompt && confirmedBlockedItems == null) {
            val missingRuntimePermissions = buildList {
                if (rawRestoreContacts) {
                    if (!contactsBackupRepository.hasReadContactsPermission()) add(android.Manifest.permission.READ_CONTACTS)
                    if (!contactsBackupRepository.hasWriteContactsPermission()) add(android.Manifest.permission.WRITE_CONTACTS)
                }
                if (rawRestoreCallLogs) {
                    if (!callLogsRepo.hasReadCallLogPermission()) add(android.Manifest.permission.READ_CALL_LOG)
                    if (!callLogsRepo.hasWriteCallLogPermission()) add(android.Manifest.permission.WRITE_CALL_LOG)
                }
                if (rawRestoreCalendar) {
                    if (!calendarBackupRepository.hasReadCalendarPermission()) add(android.Manifest.permission.READ_CALENDAR)
                    if (!calendarBackupRepository.hasWriteCalendarPermission()) add(android.Manifest.permission.WRITE_CALENDAR)
                }
            }
            if (missingRuntimePermissions.isNotEmpty()) {
                _uiEvents.tryEmit(RestoreUiEvent.RequestDeviceDataPermissions(missingRuntimePermissions))
                return
            }
        }

        val hasAllFilesAccess = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            android.os.Environment.isExternalStorageManager()
        } else {
            true
        }
        val evaluation = evaluateRestorePermissionPreflight(
            state = s,
            hasRoot = hasRoot.value,
            hasShizuku = shizukuAccessState.value == ShizukuAccessState.Granted,
            hasAllFilesAccess = hasAllFilesAccess,
            hasContactsPerm = hasContactsPerm,
            hasCallLogsPerm = hasCallLogsPerm,
            hasCalendarPerm = hasCalendarPerm,
            isHealthConnectSupportedSdk = isHealthConnectSupportedSdk,
            isHealthConnectSupportedEnv = isHealthConnectSupportedEnv,
            isAndroidSettingsSupportedSdk = io.github.hddq.restoid.data.AndroidSettingsBackupRepository.isSupportedSdk(),
            stringFor = application::getString
        )
        val blockedItems = evaluation.blockedItems
        val selectedApps = evaluation.selectedApps
        val selectedCustomDirectories = evaluation.selectedCustomDirectories
        val restoreContacts = evaluation.restoreContacts
        val restoreCallLogs = evaluation.restoreCallLogs
        val restoreMessages = evaluation.restoreMessages
        val restoreCalendar = evaluation.restoreCalendar
        val restoreHealthConnect = evaluation.restoreHealthConnect
        val restoreAndroidSettings = evaluation.restoreAndroidSettings
        val restoreWifiNetworks = evaluation.restoreWifiNetworks
        val hasRunnableItems = evaluation.hasRunnableItems

        val hasUnconfirmedBlocked = confirmedBlockedItems == null ||
            blockedItems.any { it !in confirmedBlockedItems }
        if (blockedItems.isNotEmpty() && hasUnconfirmedBlocked) {
            _uiState.update {
                it.copy(
                    pendingPermissionPreflight = RestorePermissionPreflight(
                        blockedItems = blockedItems,
                        hasRunnableItems = hasRunnableItems
                    )
                )
            }
            return
        }

        if (!hasRunnableItems) {
            failPreflight(application.getString(R.string.restore_error_no_items_selected))
            return
        }

        if (restoreContacts && !s.contactAccounts.selectAll && s.contactAccounts.selectedKeys.isEmpty()) {
            failPreflight(application.getString(R.string.restore_error_contacts_none_selected))
            return
        }

        if (restoreCalendar && !s.calendars.selectAll && s.calendars.selectedKeys.isEmpty()) {
            failPreflight(application.getString(R.string.restore_error_calendar_none_selected))
            return
        }

        if (selectedApps.isNotEmpty() && selectedApps.none { effectiveRestoreTypes(it.appInfo.packageName).anyEnabled() }) {
            failPreflight(application.getString(R.string.restore_error_no_restore_types_selected))
            return
        }

        findConflictingCustomDirectoryRestoreTarget(
            selectedPaths = selectedCustomDirectories,
            destinations = s.customDirectoryDestinations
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

        if (restoreMessages && !hasPrivilegedAccess) {
            val smsRoleManager = io.github.hddq.restoid.data.SmsRoleManager(application)
            if (!smsRoleManager.isDefaultSmsApp()) {
                smsRoleConfirmedBlockedItems = confirmedBlockedItems
                _uiEvents.tryEmit(RestoreUiEvent.RequestDefaultSmsRole)
                return
            }
        }

        val request = RestoreWorkRequest(
            repositoryKey = selectedRepoKey,
            snapshotId = currentSnapshot.id,
            restoreTypes = s.restoreTypes.toSelection(),
            allowDowngrade = s.allowDowngrade,
            restoreInstallSource = s.restoreInstallSource,
            selectedApps = selectedApps.map {
                RestoreAppSelection(
                    packageName = it.appInfo.packageName,
                    appName = it.appInfo.name
                )
            },
            appRestoreTypes = selectedApps.associate { it.appInfo.packageName to effectiveRestoreTypes(it.appInfo.packageName).toSelection() },
            selectedCustomDirectories = selectedCustomDirectories,
            customDirectoryDestinations = s.customDirectoryDestinations.filterKeys { it in selectedCustomDirectories },
            deviceData = DeviceDataRestoreSelection(
                contacts = restoreContacts,
                selectAllContactAccounts = s.contactAccounts.selectAll,
                selectedContactAccountKeys = if (s.contactAccounts.selectAll) emptySet() else s.contactAccounts.selectedKeys,
                callLogs = restoreCallLogs,
                messages = restoreMessages,
                includeMms = s.restoreIncludeMms && (s.messagesMetadata?.mmsCount ?: 0) > 0,
                calendar = restoreCalendar,
                selectAllCalendars = s.calendars.selectAll,
                selectedCalendarKeys = if (s.calendars.selectAll) emptySet() else s.calendars.selectedKeys,
                healthConnect = restoreHealthConnect,
                androidSettings = restoreAndroidSettings,
                wifiNetworks = restoreWifiNetworks
            )
        )

        viewModelScope.launch(Dispatchers.IO) {
            val enqueued = operationWorkRepository.enqueueRestore(request)
            if (enqueued) {
                _uiEvents.tryEmit(RestoreUiEvent.NavigateToOperationProgress)
            } else {
                _uiState.update { it.copy(operationBlocked = true) }
            }
        }
    }

    fun onDone() {
        operationWorkRepository.clearFinished(OperationType.RESTORE)
    }

    fun consumeOperationBlocked() = _uiState.update { it.copy(operationBlocked = false) }

    fun toggleRestoreAppSelection(packageName: String) = _uiState.update { state ->
        state.copy(
            appRestoreTypes = state.appRestoreTypes.ensurePackage(packageName, state.restoreTypes),
            backupDetails = state.backupDetails.map { detail ->
                if (detail.appInfo.packageName == packageName && (state.allowDowngrade || !detail.isDowngrade)) {
                    detail.copy(appInfo = detail.appInfo.copy(isSelected = !detail.appInfo.isSelected))
                } else {
                    detail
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
        val normalized = normalizeDestinationForSource(path, destinationParent)
        val updated = if (normalized == null) {
            state.customDirectoryDestinations - path
        } else {
            state.customDirectoryDestinations + (path to normalized)
        }
        state.copy(customDirectoryDestinations = updated)
    }

    fun setSelectedCustomDirectoriesDestination(destinationParent: String?) = _uiState.update { state ->
        val selectedPaths = state.customDirectories.filterValues { it }.keys
        val updated = selectedPaths.fold(state.customDirectoryDestinations) { acc, path ->
            val normalized = normalizeDestinationForSource(path, destinationParent)
            if (normalized == null) acc - path else acc + (path to normalized)
        }
        state.copy(customDirectoryDestinations = updated)
    }

    private fun normalizeDestinationForSource(sourcePath: String, destinationParent: String?): String? {
        val cleanDest = destinationParent?.takeIf { it.isNotBlank() }
            ?.trimEnd('/')?.ifEmpty { "/" }
            ?: return null
        val originalParent = parentDirectoryPath(sourcePath.trimEnd('/').ifEmpty { "/" })
        return if (cleanDest == originalParent) null else cleanDest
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

    fun setAppRestoreTypes(packageName: String, restoreTypes: RestoreTypes) = _uiState.update {
        it.copy(appRestoreTypes = it.appRestoreTypes + (packageName to restoreTypes))
    }

    fun setSelectedAppsRestoreTypes(
        restoreTypes: RestoreTypes,
        targetPackageNames: Set<String>? = null
    ) = _uiState.update { state ->
        val selectedPackageNames = state.backupDetails
            .filter { detail ->
                detail.appInfo.isSelected &&
                    (state.allowDowngrade || !detail.isDowngrade) &&
                    (targetPackageNames == null || detail.appInfo.packageName in targetPackageNames)
            }
            .map { it.appInfo.packageName }
        state.copy(
            restoreTypes = if (targetPackageNames == null) restoreTypes else state.restoreTypes,
            appRestoreTypes = state.appRestoreTypes + selectedPackageNames.associateWith { restoreTypes }
        )
    }

    private fun effectiveRestoreTypes(packageName: String): RestoreTypes {
        val state = _uiState.value
        return state.appRestoreTypes[packageName] ?: state.restoreTypes
    }

    private fun Map<String, RestoreTypes>.ensurePackage(packageName: String, defaultTypes: RestoreTypes): Map<String, RestoreTypes> {
        return if (containsKey(packageName)) this else this + (packageName to defaultTypes)
    }
}
