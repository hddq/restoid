package io.github.hddq.restoid.ui.shared

import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import io.github.hddq.restoid.DestinationScaffold
import io.github.hddq.restoid.R
import io.github.hddq.restoid.Screen
import io.github.hddq.restoid.data.ShizukuAccessState
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.ui.components.AppSortMenuButton
import io.github.hddq.restoid.ui.components.BackupAppFilterMenuButton
import io.github.hddq.restoid.ui.home.HomeUiState
import io.github.hddq.restoid.ui.screens.SNAPSHOT_FORGOTTEN_RESULT_KEY
import kotlinx.coroutines.flow.StateFlow

/** A ViewModel that owns a [TaskConfigEditorController] edited by [taskConfigRoutes]. */
interface TaskConfigEditorOwner {
    val editorController: TaskConfigEditorController
    val editorState: StateFlow<TaskConfigEditorState>
    val hasRoot: StateFlow<Boolean>
    val shizukuAccessState: StateFlow<ShizukuAccessState>
    suspend fun createForgetTag(name: String, colorArgb: Int): Result<BackupTag>
    suspend fun updateTagColor(name: String, colorArgb: Int): Result<BackupTag>
    suspend fun deleteTag(name: String, removeFromSnapshots: Boolean): Result<Unit>
}

/** Registers the `$prefix/<config>` sub-routes shared by the Presets and RunTasks flows. */
internal fun NavGraphBuilder.taskConfigRoutes(
    prefix: String,
    navController: NavController,
    homeUiStateFlow: StateFlow<HomeUiState>,
    onBack: () -> Unit,
    owner: @Composable (NavBackStackEntry) -> TaskConfigEditorOwner
) {
    fun configRoute(
        name: String,
        titleRes: Int,
        actions: @Composable RowScope.(TaskConfigEditorOwner, TaskConfigEditorState) -> Unit = { _, _ -> },
        content: @Composable (TaskConfigEditorOwner, TaskConfigEditorState, NavBackStackEntry, PaddingValues) -> Unit
    ) = composable("$prefix/$name") { entry ->
        val vm = owner(entry)
        val editor by vm.editorState.collectAsStateWithLifecycle()
        DestinationScaffold(
            titleRes = titleRes,
            isTopLevel = false,
            isExiting = transition.targetState == EnterExitState.PostExit,
            onBack = onBack,
            actions = { actions(vm, editor) }
        ) { contentPadding -> content(vm, editor, entry, contentPadding) }
    }

    configRoute(
        name = "backup_config",
        titleRes = R.string.run_tasks_applications,
        actions = { vm, editor ->
            if (!editor.isLoadingApps && editor.apps.isNotEmpty()) {
                val controller = vm.editorController
                BackupConfigTopBarActions(
                    filter = editor.appFilter,
                    onToggleSelectionFilter = controller::toggleAppSelectionFilter,
                    onToggleCustomSettingsOnly = controller::toggleCustomSettingsFilter,
                    onClearFilter = controller::clearAppFilter,
                    sortOrder = editor.appSortOrder,
                    onSortOrderChange = controller::setAppSortOrder
                )
            }
        }
    ) { vm, editor, _, contentPadding ->
        val shizukuAccessState by vm.shizukuAccessState.collectAsStateWithLifecycle()
        val hasRoot by vm.hasRoot.collectAsStateWithLifecycle()
        val controller = vm.editorController
        BackupConfigScreen(
            isLoadingApps = editor.isLoadingApps,
            apps = editor.apps,
            appBackupTypes = editor.appBackupTypes,
            backupTypes = editor.backupTypes,
            onRefreshApps = controller::refreshAppsList,
            onToggleAllApps = controller::toggleAllApps,
            onToggleAppSelection = controller::toggleAppSelection,
            onSetSelectedAppsBackupTypes = controller::setSelectedAppsBackupTypes,
            onSetAppBackupTypes = controller::setAppBackupTypes,
            contentPadding = contentPadding,
            selectAllApps = editor.selectAllApps,
            onSetSelectAllApps = controller::setSelectAllApps,
            appExcludedPaths = editor.appExcludedPaths,
            onAddAppExcludedPath = controller::addAppExcludedPath,
            onToggleAppExcludedPath = controller::toggleAppExcludedPath,
            onRemoveAppExcludedPath = controller::removeAppExcludedPath,
            appFilter = editor.appFilter,
            onToggleSelectionFilter = controller::toggleAppSelectionFilter,
            onToggleCustomSettingsOnly = controller::toggleCustomSettingsFilter,
            hasRoot = hasRoot,
            hasShizuku = shizukuAccessState == ShizukuAccessState.Granted
        )
    }

    configRoute(
        name = "system_apps_config",
        titleRes = R.string.run_tasks_system_apps,
        actions = { vm, editor ->
            if (!editor.isLoadingSystemApps) {
                val controller = vm.editorController
                BackupConfigTopBarActions(
                    filter = editor.systemAppFilter,
                    onToggleSelectionFilter = controller::toggleSystemAppSelectionFilter,
                    onToggleCustomSettingsOnly = controller::toggleSystemCustomSettingsFilter,
                    onClearFilter = controller::clearSystemAppFilter,
                    sortOrder = editor.systemAppSortOrder,
                    onSortOrderChange = controller::setSystemAppSortOrder,
                    showAllSystemPackages = editor.showAllSystemPackages,
                    onToggleShowAllSystemPackages = controller::toggleShowAllSystemPackages
                )
            }
        }
    ) { vm, editor, _, contentPadding ->
        val shizukuAccessState by vm.shizukuAccessState.collectAsStateWithLifecycle()
        val hasRoot by vm.hasRoot.collectAsStateWithLifecycle()
        val controller = vm.editorController
        LaunchedEffect(controller) {
            if (!editor.hasLoadedSystemApps && !editor.isLoadingSystemApps) {
                controller.loadInstalledSystemApps()
            }
        }
        BackupConfigScreen(
            isLoadingApps = editor.isLoadingSystemApps,
            apps = editor.systemApps,
            appBackupTypes = editor.systemAppBackupTypes,
            backupTypes = editor.systemAppsBackupTypes,
            onRefreshApps = controller::refreshSystemAppsList,
            onToggleAllApps = controller::toggleAllSystemApps,
            onToggleAppSelection = controller::toggleSystemAppSelection,
            onSetSelectedAppsBackupTypes = controller::setSelectedSystemAppsBackupTypes,
            onSetAppBackupTypes = controller::setSystemAppBackupTypes,
            contentPadding = contentPadding,
            appExcludedPaths = editor.systemAppExcludedPaths,
            onAddAppExcludedPath = controller::addSystemAppExcludedPath,
            onToggleAppExcludedPath = controller::toggleSystemAppExcludedPath,
            onRemoveAppExcludedPath = controller::removeSystemAppExcludedPath,
            appFilter = editor.systemAppFilter,
            onToggleSelectionFilter = controller::toggleSystemAppSelectionFilter,
            onToggleCustomSettingsOnly = controller::toggleSystemCustomSettingsFilter,
            hasRoot = hasRoot,
            hasShizuku = shizukuAccessState == ShizukuAccessState.Granted,
            isSystemAppsMode = true,
            showAllSystemPackages = editor.showAllSystemPackages,
            onToggleShowAllSystemPackages = controller::toggleShowAllSystemPackages
        )
    }

    configRoute("custom_directories_config", R.string.title_custom_directories) { vm, editor, _, contentPadding ->
        val controller = vm.editorController
        CustomDirectoriesConfigScreen(
            customDirectories = editor.customDirectories,
            onAddDirectory = controller::addCustomDirectory,
            onToggleDirectory = controller::toggleCustomDirectory,
            onRemoveDirectory = controller::removeCustomDirectory,
            excludedDirectories = editor.excludedCustomDirectories,
            onAddExcludedDirectory = controller::addExcludedCustomDirectory,
            onToggleExcludedDirectory = controller::toggleExcludedCustomDirectory,
            onRemoveExcludedDirectory = controller::removeExcludedCustomDirectory,
            excludedPatterns = editor.excludedCustomPatterns,
            onAddExcludedPatterns = controller::addExcludedCustomPatterns,
            onUpdateExcludedPattern = controller::updateExcludedCustomPattern,
            onToggleExcludedPattern = controller::toggleExcludedCustomPattern,
            onRemoveExcludedPattern = controller::removeExcludedCustomPattern,
            contentPadding = contentPadding
        )
    }

    configRoute("device_data_config", R.string.title_device_data) { vm, editor, _, contentPadding ->
        val hasRoot by vm.hasRoot.collectAsStateWithLifecycle()
        val shizukuAccessState by vm.shizukuAccessState.collectAsStateWithLifecycle()
        val controller = vm.editorController
        DeviceDataConfigScreen(
            contactsEnabled = editor.contactsBackupEnabled,
            selectAllContactAccounts = editor.selectAllContactAccounts,
            selectedContactAccountKeys = editor.selectedContactAccountKeys,
            availableContactAccounts = editor.availableContactAccounts,
            isLoadingContactAccounts = editor.isLoadingContactAccounts,
            callLogsEnabled = editor.callLogsBackupEnabled,
            messagesEnabled = editor.messagesBackupEnabled,
            includeMms = editor.messagesIncludeMms,
            calendarEnabled = editor.calendarBackupEnabled,
            selectAllCalendars = editor.selectAllCalendars,
            selectedCalendarKeys = editor.selectedCalendarKeys,
            availableCalendars = editor.availableCalendars,
            isLoadingCalendars = editor.isLoadingCalendars,
            healthConnectEnabled = editor.healthConnectBackupEnabled,
            androidSettingsEnabled = editor.androidSettingsBackupEnabled,
            wifiNetworksEnabled = editor.wifiNetworksBackupEnabled,
            wallpaperEnabled = editor.wallpaperBackupEnabled,
            hasRoot = hasRoot,
            hasShizuku = shizukuAccessState == ShizukuAccessState.Granted,
            onContactsEnabledChange = controller::setContactsBackupEnabled,
            onToggleAllContactAccounts = controller::toggleAllContactAccounts,
            onToggleContactAccount = controller::toggleContactAccount,
            onRefreshContactAccounts = controller::refreshContactAccounts,
            onCallLogsEnabledChange = controller::setCallLogsBackupEnabled,
            onMessagesEnabledChange = controller::setMessagesBackupEnabled,
            onIncludeMmsChange = controller::setMessagesIncludeMms,
            onCalendarEnabledChange = controller::setCalendarBackupEnabled,
            onToggleAllCalendars = controller::toggleAllCalendars,
            onToggleCalendar = controller::toggleCalendar,
            onRefreshCalendars = controller::refreshCalendars,
            onHealthConnectEnabledChange = controller::setHealthConnectBackupEnabled,
            onAndroidSettingsEnabledChange = controller::setAndroidSettingsBackupEnabled,
            onWifiNetworksEnabledChange = controller::setWifiNetworksBackupEnabled,
            onWallpaperEnabledChange = controller::setWallpaperBackupEnabled,
            contentPadding = contentPadding
        )
    }

    configRoute("forget_config", R.string.topbar_forget_config) { vm, editor, _, contentPadding ->
        val controller = vm.editorController
        ForgetConfigScreen(
            maintenance = editor.maintenance,
            onKeepLastChange = controller::setKeepLast,
            onKeepDailyChange = controller::setKeepDaily,
            onKeepWeeklyChange = controller::setKeepWeekly,
            onKeepMonthlyChange = controller::setKeepMonthly,
            onKeepYearlyChange = controller::setKeepYearly,
            availableHosts = editor.availableForgetHosts,
            areRepoSnapshotsLoaded = editor.areRepoSnapshotsLoaded,
            isLoadingHosts = editor.isLoadingForgetHosts,
            hostsError = editor.forgetHostsError,
            onToggleAllHosts = controller::toggleAllForgetHosts,
            onToggleHost = controller::toggleForgetHost,
            onAddHost = controller::addCustomForgetHost,
            onRemoveHost = controller::removeCustomForgetHost,
            onRefreshHosts = { controller.refreshForgetHosts(userInitiated = true) },
            onAutoLoadHosts = { controller.refreshForgetHosts(userInitiated = false) },
            availableTags = editor.availableTags,
            onToggleForgetTag = controller::toggleForgetTag,
            onForgetGroupByHostChange = controller::setForgetGroupByHost,
            onForgetGroupByTagsChange = controller::setForgetGroupByTags,
            onCreateForgetTag = vm::createForgetTag,
            onUpdateTagColor = vm::updateTagColor,
            onDeleteTag = vm::deleteTag,
            onOpenDryRun = dropUnlessResumed {
                controller.runForgetDryRun()
                navController.navigate("$prefix/forget_dry_run")
            },
            contentPadding = contentPadding
        )
    }

    configRoute("forget_dry_run", R.string.forget_dry_run_sheet_title) { vm, editor, entry, contentPadding ->
        val snapshotForgotten by entry.savedStateHandle
            .getStateFlow(SNAPSHOT_FORGOTTEN_RESULT_KEY, false)
            .collectAsStateWithLifecycle()
        LaunchedEffect(snapshotForgotten) {
            if (snapshotForgotten) {
                entry.savedStateHandle.remove<Boolean>(SNAPSHOT_FORGOTTEN_RESULT_KEY)
                vm.editorController.runForgetDryRun()
            }
        }
        val home by homeUiStateFlow.collectAsStateWithLifecycle()
        ForgetDryRunScreen(
            isRunning = editor.isRunningForgetDryRun,
            result = editor.forgetDryRunResult,
            error = editor.forgetDryRunError,
            snapshotsWithMetadata = home.snapshotsWithMetadata,
            appInfoMap = home.appInfoMap,
            repoTagsByName = home.repoTagsByName,
            onRunDryRun = vm.editorController::runForgetDryRun,
            onSnapshotClick = { snapshotId -> navController.navigate("${Screen.SnapshotDetails.route}/$snapshotId") },
            contentPadding = contentPadding
        )
    }

    configRoute("check_config", R.string.topbar_check_config) { vm, editor, _, contentPadding ->
        CheckConfigScreen(
            maintenance = editor.maintenance,
            onReadDataChange = vm.editorController::setReadData,
            contentPadding = contentPadding
        )
    }
}

@Composable
internal fun BackupConfigTopBarActions(
    filter: BackupAppFilter,
    onToggleSelectionFilter: (BackupSelectionFilter) -> Unit,
    onToggleCustomSettingsOnly: () -> Unit,
    onClearFilter: () -> Unit,
    sortOrder: AppSortOrder,
    onSortOrderChange: (AppSortOrder) -> Unit,
    showAllSystemPackages: Boolean? = null,
    onToggleShowAllSystemPackages: (() -> Unit)? = null
) {
    BackupAppFilterMenuButton(
        filter = filter,
        onToggleSelectionFilter = onToggleSelectionFilter,
        onToggleCustomSettingsOnly = onToggleCustomSettingsOnly,
        onClearFilter = onClearFilter,
        showAllSystemPackages = showAllSystemPackages,
        onToggleShowAllSystemPackages = onToggleShowAllSystemPackages
    )
    AppSortMenuButton(
        sortOrder = sortOrder,
        onSortOrderChange = onSortOrderChange,
        showSizeSort = false
    )
}
