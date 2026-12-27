package io.github.hddq.restoid.ui.screens

import android.Manifest
import android.content.Context
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.hddq.restoid.R
import io.github.hddq.restoid.RestoidApplication
import io.github.hddq.restoid.data.Softkeystore
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.model.CalendarBackupMetadata
import io.github.hddq.restoid.model.CalendarInfo
import io.github.hddq.restoid.model.CallLogsBackupMetadata
import io.github.hddq.restoid.model.HealthConnectBackupMetadata
import io.github.hddq.restoid.model.MessagesBackupMetadata
import io.github.hddq.restoid.model.ContactAccountInfo
import io.github.hddq.restoid.model.ContactsBackupMetadata
import io.github.hddq.restoid.ui.components.AppSearchBar
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.FolderPickerSheet
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.restore.RestoreAppFilter
import io.github.hddq.restoid.ui.restore.RestoreInstallFilter
import io.github.hddq.restoid.ui.restore.RestoreSelectionFilter
import io.github.hddq.restoid.ui.restore.RestoreTypes
import io.github.hddq.restoid.ui.restore.RestoreUiEvent
import io.github.hddq.restoid.ui.restore.RestoreUiState
import io.github.hddq.restoid.ui.restore.RestoreViewModel
import io.github.hddq.restoid.ui.restore.effectiveForBackupDetail
import io.github.hddq.restoid.ui.restore.filterRestoreBackupDetails
import io.github.hddq.restoid.ui.shared.AppNameText
import io.github.hddq.restoid.ui.shared.KeystoreWarningCard
import io.github.hddq.restoid.ui.shared.SystemAppsWarningCard
import io.github.hddq.restoid.ui.shared.SoftkeystoreIdentityTaskRow
import io.github.hddq.restoid.ui.shared.CalendarOptionsBottomSheet
import io.github.hddq.restoid.ui.shared.ContactsOptionsBottomSheet
import io.github.hddq.restoid.ui.shared.MessagesOptionsBottomSheet
import io.github.hddq.restoid.ui.shared.MissingPermissionsDialog
import io.github.hddq.restoid.ui.shared.TaskRow
import io.github.hddq.restoid.ui.shared.buildDeviceDataSubtitle
import io.github.hddq.restoid.ui.shared.filterBackupDetailsByQuery
import io.github.hddq.restoid.ui.shared.rememberPermissionsMap
import io.github.hddq.restoid.ui.shared.rememberPermissionsState
import io.github.hddq.restoid.work.AccessItem
import io.github.hddq.restoid.work.AccessOp
import io.github.hddq.restoid.work.AccessSnapshot
import io.github.hddq.restoid.work.isAvailable
import io.github.hddq.restoid.work.resolveCustomDirectoryRestoreTarget

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreScreen(
    viewModel: RestoreViewModel,
    onNavigateToOperationProgress: () -> Unit,
    onNavigateToAppsConfig: () -> Unit,
    onNavigateToSystemAppsConfig: () -> Unit,
    onNavigateToCustomDirectoriesConfig: () -> Unit,
    onNavigateToDeviceDataConfig: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val application = LocalContext.current.applicationContext as RestoidApplication
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val shizukuAccessState by viewModel.shizukuAccessState.collectAsStateWithLifecycle()
    val hasShizuku = shizukuAccessState == io.github.hddq.restoid.data.ShizukuAccessState.Granted

    val context = LocalContext.current
    var pendingStartRestore by remember { mutableStateOf(false) }
    val (deviceDataPermissions, requestDeviceDataPermissions) = rememberPermissionsMap(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG,
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
        onResult = {
            if (pendingStartRestore) {
                pendingStartRestore = false
                viewModel.startRestore(afterPermissionPrompt = true)
            }
        }
    )
    val hasContactsPermissions =
        deviceDataPermissions[Manifest.permission.READ_CONTACTS] == true &&
            deviceDataPermissions[Manifest.permission.WRITE_CONTACTS] == true
    val hasCallLogsPermissions =
        deviceDataPermissions[Manifest.permission.READ_CALL_LOG] == true &&
            deviceDataPermissions[Manifest.permission.WRITE_CALL_LOG] == true
    val hasCalendarPermissions =
        deviceDataPermissions[Manifest.permission.READ_CALENDAR] == true &&
            deviceDataPermissions[Manifest.permission.WRITE_CALENDAR] == true

    val smsRoleManager = remember(context) { io.github.hddq.restoid.data.SmsRoleManager(context) }
    val defaultSmsRequiredError = stringResource(R.string.error_sms_default_app_required)
    var showDefaultSmsRoleDialog by rememberSaveable { mutableStateOf(false) }
    val defaultSmsRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (smsRoleManager.isDefaultSmsApp()) {
            viewModel.continueRestoreAfterSmsRole()
        } else {
            Toast.makeText(context, defaultSmsRequiredError, Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(uiState.operationBlocked) {
        if (uiState.operationBlocked) {
            Toast.makeText(application, application.getString(R.string.error_operation_already_running), Toast.LENGTH_SHORT).show()
            viewModel.consumeOperationBlocked()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.uiEvents.collect { event ->
            when (event) {
                RestoreUiEvent.NavigateToOperationProgress -> onNavigateToOperationProgress()
                is RestoreUiEvent.RequestDeviceDataPermissions -> {
                    pendingStartRestore = true
                    requestDeviceDataPermissions(event.permissions.toTypedArray())
                }
                RestoreUiEvent.RequestDefaultSmsRole -> {
                    showDefaultSmsRoleDialog = true
                }
                is RestoreUiEvent.ShowError -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    if (showDefaultSmsRoleDialog) {
        AlertDialog(
            onDismissRequest = { showDefaultSmsRoleDialog = false },
            title = { Text(text = stringResource(R.string.dialog_default_sms_restore_title)) },
            text = { Text(text = stringResource(R.string.dialog_default_sms_restore_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDefaultSmsRoleDialog = false
                        val roleIntent = smsRoleManager.createRequestRoleIntent()
                        if (roleIntent != null) {
                            defaultSmsRoleLauncher.launch(roleIntent)
                        } else {
                            Toast.makeText(context, defaultSmsRequiredError, Toast.LENGTH_LONG).show()
                        }
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(text = stringResource(R.string.action_continue))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDefaultSmsRoleDialog = false },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }

    RestoreContent(
        uiState = uiState,
        hasRoot = hasRoot,
        hasShizuku = hasShizuku,
        hasContactsPermissions = hasContactsPermissions,
        hasCallLogsPermissions = hasCallLogsPermissions,
        hasCalendarPermissions = hasCalendarPermissions,
        onRestoreAppsEnabledChange = viewModel::setRestoreAppsEnabled,
        onRestoreSystemAppsEnabledChange = viewModel::setRestoreSystemAppsEnabled,
        onRestoreCustomDirectoriesEnabledChange = viewModel::setRestoreCustomDirectoriesEnabled,
        onRestoreSoftkeystoreIdentityEnabledChange = viewModel::setRestoreSoftkeystoreIdentityEnabled,
        onRestoreDeviceDataEnabledChange = { enabled ->
            viewModel.setRestoreDeviceDataEnabled(enabled)
            if (enabled) {
                val missing = buildList {
                    if (uiState.contactsMetadata != null && uiState.restoreContactsEnabled && !hasContactsPermissions) {
                        add(Manifest.permission.READ_CONTACTS)
                        add(Manifest.permission.WRITE_CONTACTS)
                    }
                    if (uiState.callLogsMetadata != null && uiState.restoreCallLogsEnabled && !hasCallLogsPermissions) {
                        add(Manifest.permission.READ_CALL_LOG)
                        add(Manifest.permission.WRITE_CALL_LOG)
                    }
                    if (uiState.calendarMetadata != null && uiState.restoreCalendarEnabled && !hasCalendarPermissions) {
                        add(Manifest.permission.READ_CALENDAR)
                        add(Manifest.permission.WRITE_CALENDAR)
                    }
                }
                if (missing.isNotEmpty()) {
                    requestDeviceDataPermissions(missing.toTypedArray())
                }
            }
        },
        onNavigateToAppsConfig = onNavigateToAppsConfig,
        onNavigateToSystemAppsConfig = onNavigateToSystemAppsConfig,
        onNavigateToCustomDirectoriesConfig = onNavigateToCustomDirectoriesConfig,
        onNavigateToDeviceDataConfig = onNavigateToDeviceDataConfig,
        modifier = modifier,
        contentPadding = contentPadding
    )

    if (uiState.showSystemAppsRestoreConfirmDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissSystemAppsRestoreConfirmDialog,
            title = { Text(text = stringResource(R.string.dialog_restore_system_apps_title)) },
            text = { Text(text = stringResource(R.string.dialog_restore_system_apps_message)) },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmSystemAppsRestore,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(text = stringResource(R.string.action_restore_anyway))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissSystemAppsRestoreConfirmDialog,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }

    uiState.pendingPermissionPreflight?.let { preflight ->
        MissingPermissionsDialog(
            blockedItems = preflight.blockedItems,
            canRunWithoutSkipped = preflight.hasRunnableItems,
            onDismiss = viewModel::dismissPermissionPreflight,
            onConfirmSkipAndRun = viewModel::confirmRestoreWithoutSkipped,
            confirmLabel = stringResource(R.string.action_skip_and_restore)
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RestoreContent(
    uiState: RestoreUiState,
    hasRoot: Boolean,
    hasShizuku: Boolean,
    hasContactsPermissions: Boolean,
    hasCallLogsPermissions: Boolean,
    hasCalendarPermissions: Boolean,
    onRestoreAppsEnabledChange: (Boolean) -> Unit,
    onRestoreSystemAppsEnabledChange: (Boolean) -> Unit = {},
    onRestoreCustomDirectoriesEnabledChange: (Boolean) -> Unit,
    onRestoreSoftkeystoreIdentityEnabledChange: (Boolean) -> Unit,
    onRestoreDeviceDataEnabledChange: (Boolean) -> Unit,
    onNavigateToAppsConfig: () -> Unit,
    onNavigateToSystemAppsConfig: () -> Unit = {},
    onNavigateToCustomDirectoriesConfig: () -> Unit,
    onNavigateToDeviceDataConfig: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    if (uiState.isLoading) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(contentPadding),
            contentAlignment = Alignment.Center
        ) {
            LoadingIndicator()
        }
        return
    }

    val context = LocalContext.current
    val hasAppsInSnapshot = uiState.hasAppsInSnapshot
    val appsAvailable = hasAppsInSnapshot
    val selectableBackupDetails = uiState.backupDetails.filter { uiState.allowDowngrade || !it.isDowngrade }
    val hasCustomDirectoriesInSnapshot = uiState.hasCustomDirectoriesInSnapshot
    val customDirsList = uiState.customDirectories.map { io.github.hddq.restoid.model.CustomDirectory(it.key, it.value) }
    val hasDeviceDataInSnapshot = uiState.hasDeviceDataInSnapshot
    val contactsActive = uiState.contactsMetadata != null && uiState.restoreContactsEnabled
    val callLogsActive = uiState.callLogsMetadata != null && uiState.restoreCallLogsEnabled
    val messagesActive = uiState.messagesMetadata != null && uiState.restoreMessagesEnabled
    val calendarActive = uiState.calendarMetadata != null && uiState.restoreCalendarEnabled
    val healthConnectActive = uiState.healthConnectMetadata != null && uiState.restoreHealthConnectEnabled
    val androidSettingsActive = uiState.androidSettingsMetadata != null && uiState.restoreAndroidSettingsEnabled
    val wifiNetworksActive = uiState.wifiNetworksMetadata != null && uiState.restoreWifiNetworksEnabled
    val wallpaperActive = uiState.wallpaperMetadata != null && uiState.restoreWallpaperEnabled
    val deviceDataSubtitle = if (!hasDeviceDataInSnapshot) {
        stringResource(R.string.device_data_not_in_snapshot)
    } else {
        buildDeviceDataSubtitle(
            contactsEnabled = contactsActive,
            callLogsEnabled = callLogsActive,
            messagesEnabled = messagesActive,
            calendarEnabled = calendarActive,
            healthConnectEnabled = healthConnectActive,
            androidSettingsEnabled = androidSettingsActive,
            wifiNetworksEnabled = wifiNetworksActive,
            wallpaperEnabled = wallpaperActive,
            deviceDataBackupEnabled = uiState.restoreDeviceDataEnabled,
            hasReadContactsPermission = hasContactsPermissions,
            hasReadCallLogPermission = hasCallLogsPermissions,
            hasReadSmsPermission = true,
            hasReadCalendarPermission = hasCalendarPermissions,
            hasRoot = hasRoot,
            hasShizuku = hasShizuku,
            context = context
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 88.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.operation_restore))
                ExpressiveCardGroup {
                    TaskRow(
                        title = stringResource(R.string.run_tasks_applications),
                        subtitle = when {
                            !hasAppsInSnapshot -> stringResource(R.string.device_data_not_in_snapshot)
                            else -> buildRestoreAppsRowSubtitle(selectableBackupDetails, uiState.appRestoreTypes, uiState.restoreTypes, context)
                        },
                        icon = Icons.Outlined.Apps,
                        checked = if (hasAppsInSnapshot) uiState.restoreAppsEnabled else false,
                        onCheckedChange = { enabled ->
                            if (!enabled || appsAvailable) {
                                onRestoreAppsEnabledChange(enabled)
                            }
                        },
                        onNavigate = if (appsAvailable) onNavigateToAppsConfig else null,
                        enabled = appsAvailable || (hasAppsInSnapshot && uiState.restoreAppsEnabled),
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 5)
                    )
                    val hasSystemAppsInSnapshot = uiState.hasSystemAppsInSnapshot
                    val selectableSystemDetails = uiState.systemAppBackupDetails.filter { it.isInstalled }
                    TaskRow(
                        title = stringResource(R.string.run_tasks_system_apps),
                        subtitle = when {
                            !hasSystemAppsInSnapshot -> stringResource(R.string.device_data_not_in_snapshot)
                            selectableSystemDetails.isEmpty() -> stringResource(R.string.restore_system_apps_none_installed)
                            else -> buildRestoreAppsRowSubtitle(
                                selectableSystemDetails,
                                uiState.systemAppRestoreTypes,
                                uiState.systemAppsRestoreTypes,
                                context
                            )
                        },
                        icon = Icons.Outlined.Android,
                        checked = if (hasSystemAppsInSnapshot) uiState.restoreSystemAppsEnabled else false,
                        onCheckedChange = { enabled ->
                            if (!enabled || selectableSystemDetails.isNotEmpty()) {
                                onRestoreSystemAppsEnabledChange(enabled)
                            }
                        },
                        onNavigate = if (hasSystemAppsInSnapshot) onNavigateToSystemAppsConfig else null,
                        enabled = hasSystemAppsInSnapshot,
                        switchEnabled = selectableSystemDetails.isNotEmpty() || (hasSystemAppsInSnapshot && uiState.restoreSystemAppsEnabled),
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 5)
                    )
                    SoftkeystoreIdentityTaskRow(
                        checked = uiState.restoreSoftkeystoreIdentityEnabled,
                        onCheckedChange = onRestoreSoftkeystoreIdentityEnabledChange,
                        shapes = ListItemDefaults.segmentedShapes(index = 2, count = 5),
                        inSnapshot = uiState.hasSoftkeystoreIdentityInSnapshot
                    )
                    TaskRow(
                        title = stringResource(R.string.run_tasks_custom_directories),
                        subtitle = if (hasCustomDirectoriesInSnapshot) {
                            buildRestoreCustomDirectoriesSubtitle(
                                directories = customDirsList,
                                destinations = uiState.customDirectoryDestinations,
                                context = context
                            )
                        } else {
                            stringResource(R.string.device_data_not_in_snapshot)
                        },
                        icon = Icons.Outlined.Folder,
                        checked = if (hasCustomDirectoriesInSnapshot) uiState.restoreCustomDirectoriesEnabled else false,
                        onCheckedChange = { enabled ->
                            if (!enabled || hasCustomDirectoriesInSnapshot) {
                                onRestoreCustomDirectoriesEnabledChange(enabled)
                            }
                        },
                        onNavigate = if (hasCustomDirectoriesInSnapshot) onNavigateToCustomDirectoriesConfig else null,
                        enabled = hasCustomDirectoriesInSnapshot,
                        shapes = ListItemDefaults.segmentedShapes(index = 3, count = 5)
                    )
                    TaskRow(
                        title = stringResource(R.string.run_tasks_device_data),
                        subtitle = deviceDataSubtitle,
                        icon = Icons.Outlined.Smartphone,
                        checked = if (hasDeviceDataInSnapshot) uiState.restoreDeviceDataEnabled else false,
                        onCheckedChange = { enabled ->
                            if (!enabled || hasDeviceDataInSnapshot) {
                                onRestoreDeviceDataEnabledChange(enabled)
                            }
                        },
                        onNavigate = if (hasDeviceDataInSnapshot) onNavigateToDeviceDataConfig else null,
                        enabled = hasDeviceDataInSnapshot,
                        shapes = ListItemDefaults.segmentedShapes(index = 4, count = 5)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreAppsConfigScreen(
    viewModel: RestoreViewModel,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val hasShizuku = viewModel.shizukuAccessState.collectAsStateWithLifecycle().value == io.github.hddq.restoid.data.ShizukuAccessState.Granted

    var selectedAppPackageName by remember { mutableStateOf<String?>(null) }
    var showBulkRestoreTypesSheet by remember { mutableStateOf(false) }
    val searchState = rememberTextFieldState()
    val searchQuery = searchState.text.toString()
    val isSearching = searchQuery.isNotBlank()
    val isFiltering = uiState.appFilter.isActive
    val filteredByAppFilter = remember(uiState.backupDetails, uiState.appFilter, uiState.allowDowngrade) {
        filterRestoreBackupDetails(uiState.backupDetails, uiState.appFilter, uiState.allowDowngrade)
    }
    val displayedDetails = remember(filteredByAppFilter, searchQuery) {
        filterBackupDetailsByQuery(filteredByAppFilter, searchQuery)
    }
    val displayedSelectableDetails = remember(displayedDetails, uiState.allowDowngrade) {
        displayedDetails.filter { uiState.allowDowngrade || !it.isDowngrade }
    }
    val context = LocalContext.current
    val isAllSelected = remember(displayedSelectableDetails) {
        displayedSelectableDetails.isNotEmpty() && displayedSelectableDetails.all { it.appInfo.isSelected }
    }
    val canBulkEditRestoreTypes = remember(isFiltering, displayedSelectableDetails) {
        !isFiltering || displayedSelectableDetails.any { it.appInfo.isSelected }
    }
    val activeFilterPackageNames = remember(isFiltering, displayedDetails) {
        if (isFiltering) displayedDetails.mapTo(mutableSetOf()) { it.appInfo.packageName } else null
    }
    val showKeystoreWarning = remember(uiState.backupDetails, uiState.appRestoreTypes, uiState.restoreTypes, uiState.allowDowngrade) {
        uiState.backupDetails.any { detail ->
            val types = uiState.appRestoreTypes[detail.appInfo.packageName] ?: uiState.restoreTypes
            detail.appInfo.isSelected && (uiState.allowDowngrade || !detail.isDowngrade) &&
                detail.appInfo.keystoreWarning(types.data || types.deviceProtectedData, types.softwareKeys)
        }
    }
    val selectAllSubtitle = remember(displayedSelectableDetails, uiState.appRestoreTypes, uiState.restoreTypes, context, canBulkEditRestoreTypes) {
        if (canBulkEditRestoreTypes) {
            buildSelectedRestoreTypesSummary(displayedSelectableDetails, uiState.appRestoreTypes, uiState.restoreTypes, context)
        } else {
            null
        }
    }
    val showSearchBar = !uiState.isLoading && uiState.backupDetails.isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        if (showSearchBar) {
            AppSearchBar(
                state = searchState,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            ActiveRestoreFilterChipsRow(
                filter = uiState.appFilter,
                onRemoveInstallFilter = { uiState.appFilter.install?.let(viewModel::toggleInstallFilter) },
                onRemoveSelectionFilter = { uiState.appFilter.selection?.let(viewModel::toggleSelectionFilter) },
                onRemoveDowngradesOnly = {
                    if (uiState.appFilter.downgradesOnly) viewModel.toggleDowngradesOnlyFilter()
                }
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = 88.dp + contentPadding.calculateBottomPadding(),
                top = if (showSearchBar) 4.dp else 8.dp
            ),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            if (!isSearching) {
                item(key = "options_section") {
                    Column(modifier = Modifier.padding(bottom = 14.dp)) {
                        ExpressiveSectionHeader(title = stringResource(R.string.restore_options_title))
                        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                            TaskRow(
                                title = stringResource(R.string.allow_downgrade),
                                icon = Icons.Outlined.History,
                                checked = uiState.allowDowngrade,
                                onCheckedChange = viewModel::setAllowDowngrade,
                                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2)
                            )
                            TaskRow(
                                title = stringResource(R.string.restore_install_source),
                                subtitle = stringResource(R.string.restore_install_source_subtitle),
                                icon = Icons.Outlined.Storefront,
                                checked = uiState.restoreInstallSource,
                                onCheckedChange = viewModel::setRestoreInstallSource,
                                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2)
                            )
                        }
                    }
                }
            }

            if (uiState.backupDetails.isEmpty() && !uiState.isLoading) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.no_app_data_found_in_snapshot),
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else if ((isSearching || isFiltering) && displayedDetails.isEmpty()) {
                item(key = "search_empty") {
                    ExpressiveEmptyState(
                        icon = Icons.Outlined.SearchOff,
                        title = stringResource(R.string.search_apps_empty),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp)
                    )
                }
            } else {
                val indexOffset = if (isSearching) 0 else 1
                val totalAppRows = displayedDetails.size + indexOffset
                if (!isSearching) {
                    item(key = "keystore_warning") {
                        KeystoreWarningCard(visible = showKeystoreWarning)
                    }
                    item(key = "apps_header") {
                        ExpressiveSectionHeader(title = stringResource(R.string.apps_to_restore_title))
                    }
                    item(key = "apps_select_all") {
                        io.github.hddq.restoid.ui.shared.SelectAllListItem(
                            isChecked = isAllSelected,
                            subtitle = selectAllSubtitle,
                            onClick = if (canBulkEditRestoreTypes) {
                                { showBulkRestoreTypesSheet = true }
                            } else {
                                null
                            },
                            onToggle = { viewModel.toggleAllRestoreSelection(activeFilterPackageNames) },
                            shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalAppRows)
                        )
                    }
                }
                itemsIndexed(displayedDetails, key = { _, detail -> detail.appInfo.packageName }) { index, detail ->
                    RestoreAppListItem(
                        detail = detail,
                        allowDowngrade = uiState.allowDowngrade,
                        restoreTypes = uiState.appRestoreTypes[detail.appInfo.packageName] ?: uiState.restoreTypes,
                        onClick = { selectedAppPackageName = detail.appInfo.packageName },
                        onToggle = { viewModel.toggleRestoreAppSelection(detail.appInfo.packageName) },
                        shapes = ListItemDefaults.segmentedShapes(index = index + indexOffset, count = totalAppRows),
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }

    if (showBulkRestoreTypesSheet && canBulkEditRestoreTypes) {
        RestoreTypesBottomSheet(
            title = stringResource(R.string.toggle_all),
            restoreTypes = selectedBulkRestoreTypes(displayedSelectableDetails, uiState.appRestoreTypes, uiState.restoreTypes),
            onRestoreTypesChange = { viewModel.setSelectedAppsRestoreTypes(it, activeFilterPackageNames) },
            onDismissRequest = { showBulkRestoreTypesSheet = false },
            hasRoot = hasRoot,
            hasShizuku = hasShizuku,
            apkAvailableInSnapshot = displayedSelectableDetails.any { it.appInfo.isSelected && it.hasApkBackup },
            isApkInstalledOnDevice = displayedSelectableDetails.any { it.appInfo.isSelected && it.isInstalled }
        )
    }

    selectedAppPackageName?.let { packageName ->
        val detail = uiState.backupDetails.firstOrNull { it.appInfo.packageName == packageName }
        if (detail != null) {
            RestoreTypesBottomSheet(
                title = detail.appInfo.name,
                restoreTypes = uiState.appRestoreTypes[packageName] ?: uiState.restoreTypes,
                onRestoreTypesChange = { viewModel.setAppRestoreTypes(packageName, it) },
                onDismissRequest = { selectedAppPackageName = null },
                hasRoot = hasRoot,
                hasShizuku = hasShizuku,
                apkAvailableInSnapshot = detail.hasApkBackup,
                isApkInstalledOnDevice = detail.isInstalled
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreSystemAppsConfigScreen(
    viewModel: RestoreViewModel,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val hasShizuku = viewModel.shizukuAccessState.collectAsStateWithLifecycle().value == io.github.hddq.restoid.data.ShizukuAccessState.Granted

    var selectedAppPackageName by remember { mutableStateOf<String?>(null) }
    var showBulkRestoreTypesSheet by remember { mutableStateOf(false) }
    val searchState = rememberTextFieldState()
    val searchQuery = searchState.text.toString()
    val isSearching = searchQuery.isNotBlank()
    val isFiltering = uiState.systemAppFilter.isActive
    val filteredByAppFilter = remember(uiState.systemAppBackupDetails, uiState.systemAppFilter) {
        filterRestoreBackupDetails(uiState.systemAppBackupDetails, uiState.systemAppFilter, allowDowngrade = true)
    }
    val displayedDetails = remember(filteredByAppFilter, searchQuery) {
        filterBackupDetailsByQuery(filteredByAppFilter, searchQuery)
    }
    val displayedSelectableDetails = remember(displayedDetails) {
        displayedDetails.filter { it.isInstalled }
    }
    val context = LocalContext.current
    val isAllSelected = remember(displayedSelectableDetails) {
        displayedSelectableDetails.isNotEmpty() && displayedSelectableDetails.all { it.appInfo.isSelected }
    }
    val canBulkEditRestoreTypes = remember(isFiltering, displayedSelectableDetails) {
        displayedSelectableDetails.isNotEmpty() &&
            (!isFiltering || displayedSelectableDetails.any { it.appInfo.isSelected })
    }
    val activeFilterPackageNames = remember(isFiltering, displayedDetails) {
        if (isFiltering) displayedDetails.mapTo(mutableSetOf()) { it.appInfo.packageName } else null
    }
    val showKeystoreWarning = remember(uiState.systemAppBackupDetails, uiState.systemAppRestoreTypes, uiState.systemAppsRestoreTypes) {
        uiState.systemAppBackupDetails.any { detail ->
            val types = uiState.systemAppRestoreTypes[detail.appInfo.packageName] ?: uiState.systemAppsRestoreTypes
            detail.appInfo.isSelected && detail.isInstalled &&
                detail.appInfo.keystoreWarning(types.data || types.deviceProtectedData, types.softwareKeys)
        }
    }
    val selectAllSubtitle = remember(displayedSelectableDetails, uiState.systemAppRestoreTypes, uiState.systemAppsRestoreTypes, context, canBulkEditRestoreTypes) {
        if (canBulkEditRestoreTypes) {
            buildSelectedRestoreTypesSummary(
                displayedSelectableDetails,
                uiState.systemAppRestoreTypes,
                uiState.systemAppsRestoreTypes,
                context
            )
        } else {
            null
        }
    }
    val showSearchBar = !uiState.isLoading && uiState.systemAppBackupDetails.isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        if (showSearchBar) {
            AppSearchBar(
                state = searchState,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            ActiveRestoreFilterChipsRow(
                filter = uiState.systemAppFilter,
                onRemoveInstallFilter = { uiState.systemAppFilter.install?.let(viewModel::toggleSystemAppInstallFilter) },
                onRemoveSelectionFilter = { uiState.systemAppFilter.selection?.let(viewModel::toggleSystemAppSelectionFilter) },
                onRemoveDowngradesOnly = {}
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = 88.dp + contentPadding.calculateBottomPadding(),
                top = if (showSearchBar) 4.dp else 8.dp
            ),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            if (!isSearching) {
                item(key = "system_apps_warning") {
                    SystemAppsWarningCard()
                }
            }

            if (uiState.systemAppBackupDetails.isEmpty() && !uiState.isLoading) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.no_app_data_found_in_snapshot),
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else if ((isSearching || isFiltering) && displayedDetails.isEmpty()) {
                item(key = "search_empty") {
                    ExpressiveEmptyState(
                        icon = Icons.Outlined.SearchOff,
                        title = stringResource(R.string.search_apps_empty),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp)
                    )
                }
            } else {
                val indexOffset = if (isSearching) 0 else 1
                val totalAppRows = displayedDetails.size + indexOffset
                if (!isSearching) {
                    item(key = "keystore_warning") {
                        KeystoreWarningCard(visible = showKeystoreWarning)
                    }
                    item(key = "apps_header") {
                        ExpressiveSectionHeader(title = stringResource(R.string.system_apps_to_restore_title))
                    }
                    item(key = "apps_select_all") {
                        io.github.hddq.restoid.ui.shared.SelectAllListItem(
                            isChecked = isAllSelected,
                            subtitle = selectAllSubtitle,
                            onClick = if (canBulkEditRestoreTypes) {
                                { showBulkRestoreTypesSheet = true }
                            } else {
                                null
                            },
                            onToggle = { viewModel.toggleAllRestoreSystemAppsSelection(activeFilterPackageNames) },
                            shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalAppRows)
                        )
                    }
                }
                itemsIndexed(displayedDetails, key = { _, detail -> detail.appInfo.packageName }) { index, detail ->
                    RestoreAppListItem(
                        detail = detail,
                        allowDowngrade = true,
                        restoreTypes = (uiState.systemAppRestoreTypes[detail.appInfo.packageName] ?: uiState.systemAppsRestoreTypes).forSystemApp(),
                        onClick = { selectedAppPackageName = detail.appInfo.packageName },
                        onToggle = { viewModel.toggleRestoreSystemAppSelection(detail.appInfo.packageName) },
                        shapes = ListItemDefaults.segmentedShapes(index = index + indexOffset, count = totalAppRows),
                        requireInstalled = true,
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }

    if (showBulkRestoreTypesSheet && canBulkEditRestoreTypes) {
        RestoreTypesBottomSheet(
            title = stringResource(R.string.toggle_all),
            restoreTypes = selectedBulkRestoreTypes(
                displayedSelectableDetails,
                uiState.systemAppRestoreTypes,
                uiState.systemAppsRestoreTypes
            ).forSystemApp(),
            onRestoreTypesChange = { viewModel.setSelectedSystemAppsRestoreTypes(it, activeFilterPackageNames) },
            onDismissRequest = { showBulkRestoreTypesSheet = false },
            hasRoot = hasRoot,
            hasShizuku = hasShizuku,
            isSystemApp = true
        )
    }

    selectedAppPackageName?.let { packageName ->
        val detail = uiState.systemAppBackupDetails.firstOrNull { it.appInfo.packageName == packageName }
        if (detail != null) {
            RestoreTypesBottomSheet(
                title = detail.appInfo.name,
                restoreTypes = (uiState.systemAppRestoreTypes[packageName] ?: uiState.systemAppsRestoreTypes).forSystemApp(),
                onRestoreTypesChange = { viewModel.setSystemAppRestoreTypes(packageName, it) },
                onDismissRequest = { selectedAppPackageName = null },
                hasRoot = hasRoot,
                hasShizuku = hasShizuku,
                isSystemApp = true
            )
        }
    }
}

private class LastRestoreFilterRef<T>(var value: T)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActiveRestoreFilterChipsRow(
    filter: RestoreAppFilter,
    onRemoveInstallFilter: () -> Unit,
    onRemoveSelectionFilter: () -> Unit,
    onRemoveDowngradesOnly: () -> Unit
) {
    val motionScheme = MaterialTheme.motionScheme
    val lastActiveFilterRef = remember { LastRestoreFilterRef(filter) }
    if (filter.isActive) {
        lastActiveFilterRef.value = filter
    }
    val displayedFilter = if (filter.isActive) filter else lastActiveFilterRef.value

    val lastInstallFilterRef = remember { LastRestoreFilterRef(displayedFilter.install) }
    if (displayedFilter.install != null) {
        lastInstallFilterRef.value = displayedFilter.install
    }
    val lastSelectionFilterRef = remember { LastRestoreFilterRef(displayedFilter.selection) }
    if (displayedFilter.selection != null) {
        lastSelectionFilterRef.value = displayedFilter.selection
    }
    val lastInstallFilter = lastInstallFilterRef.value
    val lastSelectionFilter = lastSelectionFilterRef.value

    val chipEnter = expandHorizontally(
        animationSpec = motionScheme.fastSpatialSpec(),
        expandFrom = Alignment.Start
    ) + scaleIn(
        initialScale = 0.85f,
        animationSpec = motionScheme.fastSpatialSpec()
    ) + fadeIn(
        animationSpec = motionScheme.fastEffectsSpec()
    )
    val chipExit = shrinkHorizontally(
        animationSpec = motionScheme.fastSpatialSpec(),
        shrinkTowards = Alignment.Start
    ) + scaleOut(
        targetScale = 0.85f,
        animationSpec = motionScheme.fastSpatialSpec()
    ) + fadeOut(
        animationSpec = motionScheme.fastEffectsSpec()
    )

    AnimatedVisibility(
        visible = filter.isActive,
        enter = expandVertically(animationSpec = motionScheme.fastSpatialSpec()) +
            fadeIn(animationSpec = motionScheme.fastEffectsSpec()),
        exit = shrinkVertically(animationSpec = motionScheme.fastSpatialSpec()) +
            fadeOut(animationSpec = motionScheme.fastEffectsSpec())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = displayedFilter.install != null,
                enter = chipEnter,
                exit = chipExit
            ) {
                lastInstallFilter?.let { install ->
                    ActiveFilterChip(
                        label = stringResource(
                            when (install) {
                                RestoreInstallFilter.NOT_INSTALLED -> R.string.filter_not_installed
                                RestoreInstallFilter.INSTALLED -> R.string.filter_installed
                            }
                        ),
                        onRemove = onRemoveInstallFilter,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            }
            AnimatedVisibility(
                visible = displayedFilter.selection != null,
                enter = chipEnter,
                exit = chipExit
            ) {
                lastSelectionFilter?.let { selection ->
                    ActiveFilterChip(
                        label = stringResource(
                            when (selection) {
                                RestoreSelectionFilter.SELECTED -> R.string.filter_selected
                                RestoreSelectionFilter.NOT_SELECTED -> R.string.filter_not_selected
                            }
                        ),
                        onRemove = onRemoveSelectionFilter,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            }
            AnimatedVisibility(
                visible = displayedFilter.downgradesOnly,
                enter = chipEnter,
                exit = chipExit
            ) {
                ActiveFilterChip(
                    label = stringResource(R.string.filter_downgrades),
                    onRemove = onRemoveDowngradesOnly,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActiveFilterChip(
    label: String,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = true,
        onClick = onRemove,
        modifier = modifier,
        label = { Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        shapes = FilterChipDefaults.shapes(
            shape = RoundedCornerShape(16.dp),
            selectedShape = RoundedCornerShape(10.dp),
            pressedShape = RoundedCornerShape(8.dp)
        ),
        trailingIcon = {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.cd_remove_filter),
                modifier = Modifier.size(FilterChipDefaults.IconSize)
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreCustomDirectoriesConfigScreen(
    viewModel: RestoreViewModel,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val customDirectoriesList = remember(uiState.customDirectories) {
        uiState.customDirectories.toList()
    }
    val isAllCustomDirsSelected = remember(customDirectoriesList) {
        customDirectoriesList.all { it.second }
    }
    val bulkDestinationsSubtitle = remember(customDirectoriesList, uiState.customDirectoryDestinations, context) {
        buildSelectedCustomDestinationsSummary(
            customDirectoriesList = customDirectoriesList,
            destinations = uiState.customDirectoryDestinations,
            context = context
        )
    }

    var editingDestinationPath by rememberSaveable { mutableStateOf<String?>(null) }
    var editingBulkDestination by rememberSaveable { mutableStateOf(false) }
    var showFolderPicker by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 88.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        if (customDirectoriesList.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.run_tasks_custom_directories_subtitle_none),
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            val totalRows = customDirectoriesList.size + 1
            item(key = "preserve_full_path", contentType = "preserve_full_path") {
                TaskRow(
                    title = stringResource(R.string.restore_destination_preserve_full_path),
                    subtitle = stringResource(R.string.restore_destination_preserve_full_path_desc),
                    icon = Icons.Outlined.AccountTree,
                    checked = uiState.preserveCustomDirectoryPaths,
                    onCheckedChange = viewModel::setPreserveCustomDirectoryPaths,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                    modifier = Modifier.padding(bottom = 14.dp)
                )
            }
            item(key = "select_all_custom_dirs", contentType = "select_all") {
                io.github.hddq.restoid.ui.shared.SelectAllListItem(
                    isChecked = isAllCustomDirsSelected,
                    subtitle = bulkDestinationsSubtitle,
                    onClick = {
                        editingDestinationPath = null
                        editingBulkDestination = true
                    },
                    onToggle = viewModel::toggleAllCustomDirectoriesSelection,
                    iconSize = 24.dp,
                    iconPadding = 0.dp,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalRows)
                )
            }
            itemsIndexed(
                items = customDirectoriesList,
                key = { _, (path, _) -> path },
                contentType = { _, _ -> "custom_dir" }
            ) { index, (path, isSelected) ->
                RestoreCustomDirListItem(
                    path = path,
                    savedIsDirectory = uiState.customDirectoryMetadata[path]?.isDirectory,
                    size = uiState.customDirectoryMetadata[path]?.size,
                    destinationParent = uiState.customDirectoryDestinations[path],
                    preserveFullPath = uiState.preserveCustomDirectoryPaths,
                    isSelected = isSelected,
                    onClick = {
                        editingBulkDestination = false
                        editingDestinationPath = path
                    },
                    onToggle = { viewModel.toggleCustomDirectory(path) },
                    shapes = ListItemDefaults.segmentedShapes(index = index + 1, count = totalRows)
                )
            }
        }
    }

    val activeEditingPath = editingDestinationPath
    if ((editingBulkDestination || activeEditingPath != null) && !showFolderPicker) {
        val selectedPaths = customDirectoriesList.filter { it.second }.map { it.first }
        val distinctSelectedDestinations = selectedPaths
            .map { uiState.customDirectoryDestinations[it] }
            .distinct()
        val isMixedBulk = editingBulkDestination && distinctSelectedDestinations.size > 1
        val currentDestination = if (editingBulkDestination) {
            distinctSelectedDestinations.singleOrNull()
        } else {
            activeEditingPath?.let { uiState.customDirectoryDestinations[it] }
        }
        val title = if (editingBulkDestination) {
            stringResource(R.string.toggle_all)
        } else {
            activeEditingPath?.substringAfterLast("/")?.ifEmpty { activeEditingPath }.orEmpty()
        }
        val originalDescription = if (editingBulkDestination) {
            stringResource(R.string.restore_destination_original_bulk_desc)
        } else {
            activeEditingPath.orEmpty()
        }

        RestoreDestinationBottomSheet(
            title = title,
            originalDescription = originalDescription,
            currentDestination = currentDestination,
            isMixed = isMixedBulk,
            onSelectOriginal = {
                if (editingBulkDestination) {
                    viewModel.setSelectedCustomDirectoriesDestination(null)
                } else if (activeEditingPath != null) {
                    viewModel.setCustomDirectoryDestination(activeEditingPath, null)
                }
                editingBulkDestination = false
                editingDestinationPath = null
            },
            onSelectCustom = { showFolderPicker = true },
            onDismissRequest = {
                editingBulkDestination = false
                editingDestinationPath = null
            }
        )
    }

    if (showFolderPicker) {
        val initialPickerPath = if (editingBulkDestination) {
            customDirectoriesList
                .filter { it.second }
                .map { uiState.customDirectoryDestinations[it.first] }
                .distinct()
                .singleOrNull()
        } else {
            activeEditingPath?.let { path ->
                uiState.customDirectoryDestinations[path] ?: java.io.File(path).parent
            }
        }
        FolderPickerSheet(
            initialPath = initialPickerPath,
            allowSystemPaths = hasRoot,
            allowFiles = false,
            onSelectPath = { pickedPath ->
                if (editingBulkDestination) {
                    viewModel.setSelectedCustomDirectoriesDestination(pickedPath)
                } else if (activeEditingPath != null) {
                    viewModel.setCustomDirectoryDestination(activeEditingPath, pickedPath)
                }
                showFolderPicker = false
                editingBulkDestination = false
                editingDestinationPath = null
            },
            onDismissRequest = { showFolderPicker = false }
        )
    }
}

@Composable
fun RestoreDeviceDataConfigScreen(
    viewModel: RestoreViewModel,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val shizukuAccessState by viewModel.shizukuAccessState.collectAsStateWithLifecycle()
    val hasShizuku = shizukuAccessState == io.github.hddq.restoid.data.ShizukuAccessState.Granted

    val (hasWriteContactsPermission, requestContactsPermissions) = rememberPermissionsState(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        onGranted = { viewModel.setRestoreContactsEnabled(true) }
    )
    val (hasWriteCallLogPermission, requestCallLogsPermissions) = rememberPermissionsState(
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG,
        onGranted = { viewModel.setRestoreCallLogsEnabled(true) }
    )
    val (hasWriteCalendarPermission, requestCalendarPermissions) = rememberPermissionsState(
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
        onGranted = { viewModel.setRestoreCalendarEnabled(true) }
    )

    RestoreDeviceDataConfigContent(
        contactsMetadata = uiState.contactsMetadata,
        callLogsMetadata = uiState.callLogsMetadata,
        messagesMetadata = uiState.messagesMetadata,
        calendarMetadata = uiState.calendarMetadata,
        healthConnectMetadata = uiState.healthConnectMetadata,
        androidSettingsMetadata = uiState.androidSettingsMetadata,
        wifiNetworksMetadata = uiState.wifiNetworksMetadata,
        wallpaperMetadata = uiState.wallpaperMetadata,
        hasRoot = hasRoot,
        hasShizuku = hasShizuku,
        restoreContactsEnabled = uiState.restoreContactsEnabled,
        restoreCallLogsEnabled = uiState.restoreCallLogsEnabled,
        restoreMessagesEnabled = uiState.restoreMessagesEnabled,
        restoreIncludeMms = uiState.restoreIncludeMms,
        restoreCalendarEnabled = uiState.restoreCalendarEnabled,
        restoreHealthConnectEnabled = uiState.restoreHealthConnectEnabled,
        restoreAndroidSettingsEnabled = uiState.restoreAndroidSettingsEnabled,
        restoreWifiNetworksEnabled = uiState.restoreWifiNetworksEnabled,
        restoreWallpaperEnabled = uiState.restoreWallpaperEnabled,
        hasContactsPermission = hasWriteContactsPermission,
        hasCallLogsPermission = hasWriteCallLogPermission,
        hasCalendarPermission = hasWriteCalendarPermission,
        selectAllContactAccounts = uiState.contactAccounts.selectAll,
        selectedContactAccountKeys = uiState.contactAccounts.selectedKeys,
        availableContactAccounts = uiState.contactAccounts.available,
        isLoadingContactAccounts = uiState.contactAccounts.isLoading,
        contactAccountsError = uiState.contactAccounts.error,
        selectAllCalendars = uiState.calendars.selectAll,
        selectedCalendarKeys = uiState.calendars.selectedKeys,
        availableCalendars = uiState.calendars.available,
        isLoadingCalendars = uiState.calendars.isLoading,
        calendarsError = uiState.calendars.error,
        onContactsEnabledChange = viewModel::setRestoreContactsEnabled,
        onCallLogsEnabledChange = viewModel::setRestoreCallLogsEnabled,
        onMessagesEnabledChange = viewModel::setRestoreMessagesEnabled,
        onIncludeMmsChange = viewModel::setRestoreIncludeMms,
        onCalendarEnabledChange = viewModel::setRestoreCalendarEnabled,
        onHealthConnectEnabledChange = viewModel::setRestoreHealthConnectEnabled,
        onAndroidSettingsEnabledChange = viewModel::setRestoreAndroidSettingsEnabled,
        onWifiNetworksEnabledChange = viewModel::setRestoreWifiNetworksEnabled,
        onWallpaperEnabledChange = viewModel::setRestoreWallpaperEnabled,
        onRequestContactsPermission = requestContactsPermissions,
        onRequestCallLogsPermission = requestCallLogsPermissions,
        onRequestCalendarPermission = requestCalendarPermissions,
        onLoadSnapshotContactAccounts = { viewModel.loadSnapshotContactAccounts() },
        onRetrySnapshotContactAccounts = { viewModel.loadSnapshotContactAccounts(force = true) },
        onToggleAllContactAccounts = viewModel::toggleAllContactAccounts,
        onToggleContactAccount = viewModel::toggleContactAccount,
        onLoadSnapshotCalendars = { viewModel.loadSnapshotCalendars() },
        onRetrySnapshotCalendars = { viewModel.loadSnapshotCalendars(force = true) },
        onToggleAllCalendars = viewModel::toggleAllCalendars,
        onToggleCalendar = viewModel::toggleCalendar,
        modifier = modifier,
        contentPadding = contentPadding
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RestoreDeviceDataConfigContent(
    contactsMetadata: ContactsBackupMetadata?,
    callLogsMetadata: CallLogsBackupMetadata?,
    messagesMetadata: MessagesBackupMetadata? = null,
    calendarMetadata: CalendarBackupMetadata?,
    healthConnectMetadata: HealthConnectBackupMetadata? = null,
    androidSettingsMetadata: io.github.hddq.restoid.model.AndroidSettingsBackupMetadata? = null,
    wifiNetworksMetadata: io.github.hddq.restoid.model.WifiNetworksBackupMetadata? = null,
    wallpaperMetadata: io.github.hddq.restoid.model.WallpaperBackupMetadata? = null,
    hasRoot: Boolean = true,
    hasShizuku: Boolean = false,
    restoreContactsEnabled: Boolean,
    restoreCallLogsEnabled: Boolean,
    restoreMessagesEnabled: Boolean = false,
    restoreIncludeMms: Boolean = true,
    restoreCalendarEnabled: Boolean,
    restoreHealthConnectEnabled: Boolean = false,
    restoreAndroidSettingsEnabled: Boolean = false,
    restoreWifiNetworksEnabled: Boolean = false,
    restoreWallpaperEnabled: Boolean = false,
    hasContactsPermission: Boolean = true,
    hasCallLogsPermission: Boolean = true,
    hasCalendarPermission: Boolean = true,
    selectAllContactAccounts: Boolean = true,
    selectedContactAccountKeys: Set<String> = emptySet(),
    availableContactAccounts: List<ContactAccountInfo> = emptyList(),
    isLoadingContactAccounts: Boolean = false,
    contactAccountsError: String? = null,
    selectAllCalendars: Boolean = true,
    selectedCalendarKeys: Set<String> = emptySet(),
    availableCalendars: List<CalendarInfo> = emptyList(),
    isLoadingCalendars: Boolean = false,
    calendarsError: String? = null,
    onContactsEnabledChange: (Boolean) -> Unit = {},
    onCallLogsEnabledChange: (Boolean) -> Unit = {},
    onMessagesEnabledChange: (Boolean) -> Unit = {},
    onIncludeMmsChange: (Boolean) -> Unit = {},
    onCalendarEnabledChange: (Boolean) -> Unit = {},
    onHealthConnectEnabledChange: (Boolean) -> Unit = {},
    onAndroidSettingsEnabledChange: (Boolean) -> Unit = {},
    onWifiNetworksEnabledChange: (Boolean) -> Unit = {},
    onWallpaperEnabledChange: (Boolean) -> Unit = {},
    onRequestContactsPermission: () -> Unit = {},
    onRequestCallLogsPermission: () -> Unit = {},
    onRequestCalendarPermission: () -> Unit = {},
    onLoadSnapshotContactAccounts: () -> Unit = {},
    onRetrySnapshotContactAccounts: () -> Unit = {},
    onToggleAllContactAccounts: () -> Unit = {},
    onToggleContactAccount: (String) -> Unit = {},
    onLoadSnapshotCalendars: () -> Unit = {},
    onRetrySnapshotCalendars: () -> Unit = {},
    onToggleAllCalendars: () -> Unit = {},
    onToggleCalendar: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    var showContactsOptionsSheet by rememberSaveable { mutableStateOf(false) }
    var showMessagesOptionsSheet by rememberSaveable { mutableStateOf(false) }
    var showCalendarOptionsSheet by rememberSaveable { mutableStateOf(false) }

    val latestLoadSnapshotContactAccounts by rememberUpdatedState(onLoadSnapshotContactAccounts)
    val latestLoadSnapshotCalendars by rememberUpdatedState(onLoadSnapshotCalendars)

    val contactsAvailable = contactsMetadata != null
    val contactsChecked = contactsAvailable && restoreContactsEnabled
    val contactsSubtitle = when {
        contactsMetadata == null -> stringResource(R.string.device_data_contacts_not_in_snapshot)
        restoreContactsEnabled && !hasContactsPermission -> stringResource(R.string.device_data_contacts_permission_required)
        else -> formatRestoreContactsSubtitle(
            context = context,
            metadata = contactsMetadata,
            selectAllContactAccounts = selectAllContactAccounts,
            selectedContactAccountKeys = selectedContactAccountKeys,
            availableContactAccounts = availableContactAccounts
        )
    }

    val callLogsAvailable = callLogsMetadata != null
    val callLogsChecked = callLogsAvailable && restoreCallLogsEnabled
    val callLogsSubtitle = when {
        callLogsMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        restoreCallLogsEnabled && !hasCallLogsPermission -> stringResource(R.string.device_data_call_logs_permission_required)
        else -> formatCallLogsSummary(context, callLogsMetadata)
    }

    val messagesAvailable = messagesMetadata != null
    val messagesChecked = messagesAvailable && restoreMessagesEnabled
    val hasMmsInSnapshot = (messagesMetadata?.mmsCount ?: 0) > 0
    val messagesSubtitle = when {
        messagesMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        else -> formatMessagesSummary(context, messagesMetadata, restoreIncludeMms && hasMmsInSnapshot)
    }

    val calendarAvailable = calendarMetadata != null
    val calendarChecked = calendarAvailable && restoreCalendarEnabled
    val calendarSubtitle = when {
        calendarMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        restoreCalendarEnabled && !hasCalendarPermission -> stringResource(R.string.device_data_calendar_permission_required)
        else -> formatRestoreCalendarSubtitle(
            context = context,
            metadata = calendarMetadata,
            selectAllCalendars = selectAllCalendars,
            selectedCalendarKeys = selectedCalendarKeys,
            availableCalendars = availableCalendars
        )
    }

    val hasPrivilegedAccess = hasRoot || hasShizuku
    val isHealthConnectSupportedSdk = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedSdk()
    val isHealthConnectSupportedEnv = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedEnvironment()
    val healthConnectAvailable = healthConnectMetadata != null && hasPrivilegedAccess && isHealthConnectSupportedEnv
    val healthConnectChecked = healthConnectMetadata != null && restoreHealthConnectEnabled
    val healthConnectSubtitle = when {
        healthConnectMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        !isHealthConnectSupportedSdk -> stringResource(R.string.device_data_health_connect_android_16_required)
        !isHealthConnectSupportedEnv -> stringResource(R.string.device_data_health_connect_primary_user_required)
        !hasPrivilegedAccess -> stringResource(R.string.device_data_privileged_access_required)
        else -> formatHealthConnectSummary(context, healthConnectMetadata)
    }
    val isAndroidSettingsSupportedSdk = io.github.hddq.restoid.data.AndroidSettingsBackupRepository.isSupportedSdk()
    val androidSettingsAvailable = androidSettingsMetadata != null && hasPrivilegedAccess && isAndroidSettingsSupportedSdk
    val androidSettingsChecked = androidSettingsMetadata != null && restoreAndroidSettingsEnabled
    val androidSettingsSubtitle = when {
        androidSettingsMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        !isAndroidSettingsSupportedSdk -> stringResource(R.string.device_data_android_settings_android_11_required)
        !hasPrivilegedAccess -> stringResource(R.string.device_data_privileged_access_required)
        else -> formatAndroidSettingsSummary(context, androidSettingsMetadata)
    }

    val wifiNetworksAvailable = wifiNetworksMetadata != null && hasPrivilegedAccess
    val wifiNetworksChecked = wifiNetworksMetadata != null && restoreWifiNetworksEnabled
    val wifiNetworksSubtitle = when {
        wifiNetworksMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        !hasPrivilegedAccess -> stringResource(R.string.device_data_privileged_access_required)
        else -> formatWifiNetworksSummary(context, wifiNetworksMetadata)
    }

    val wallpaperAvailable = wallpaperMetadata != null
    val wallpaperChecked = wallpaperAvailable && restoreWallpaperEnabled
    val wallpaperSubtitle = when {
        wallpaperMetadata == null -> stringResource(R.string.device_data_not_in_snapshot)
        else -> formatWallpaperSummary(context, wallpaperMetadata)
    }

    LaunchedEffect(showContactsOptionsSheet, contactsAvailable) {
        if (showContactsOptionsSheet && contactsAvailable) {
            latestLoadSnapshotContactAccounts()
        }
    }

    LaunchedEffect(showCalendarOptionsSheet, calendarAvailable) {
        if (showCalendarOptionsSheet && calendarAvailable) {
            latestLoadSnapshotCalendars()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 88.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "restore_device_data_items") {
            ExpressiveCardGroup {
                TaskRow(
                    title = stringResource(R.string.device_data_contacts),
                    subtitle = contactsSubtitle,
                    icon = Icons.Outlined.Contacts,
                    checked = contactsChecked,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasContactsPermission) {
                            onRequestContactsPermission()
                        } else {
                            onContactsEnabledChange(enabled)
                        }
                    },
                    // Opening the snapshot account picker does not require device contacts permissions.
                    onNavigate = if (contactsAvailable) {
                        { showContactsOptionsSheet = true }
                    } else {
                        null
                    },
                    enabled = contactsAvailable,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_call_logs),
                    subtitle = callLogsSubtitle,
                    icon = Icons.Outlined.Call,
                    checked = callLogsChecked,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasCallLogsPermission) {
                            onRequestCallLogsPermission()
                        } else {
                            onCallLogsEnabledChange(enabled)
                        }
                    },
                    enabled = callLogsAvailable,
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_messages),
                    subtitle = messagesSubtitle,
                    icon = Icons.Outlined.Sms,
                    checked = messagesChecked,
                    onCheckedChange = onMessagesEnabledChange,
                    onNavigate = if (messagesAvailable && hasMmsInSnapshot) {
                        { showMessagesOptionsSheet = true }
                    } else {
                        null
                    },
                    enabled = messagesAvailable,
                    shapes = ListItemDefaults.segmentedShapes(index = 2, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_calendar),
                    subtitle = calendarSubtitle,
                    icon = Icons.Outlined.CalendarMonth,
                    checked = calendarChecked,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasCalendarPermission) {
                            onRequestCalendarPermission()
                        } else {
                            onCalendarEnabledChange(enabled)
                        }
                    },
                    // Opening the snapshot calendar picker does not require device calendar permissions.
                    onNavigate = if (calendarAvailable) {
                        { showCalendarOptionsSheet = true }
                    } else {
                        null
                    },
                    enabled = calendarAvailable,
                    shapes = ListItemDefaults.segmentedShapes(index = 3, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_health_connect),
                    subtitle = healthConnectSubtitle,
                    icon = Icons.Outlined.MonitorHeart,
                    checked = healthConnectChecked,
                    onCheckedChange = { enabled ->
                        if (!enabled || healthConnectAvailable) {
                            onHealthConnectEnabledChange(enabled)
                        }
                    },
                    enabled = healthConnectAvailable || healthConnectChecked,
                    shapes = ListItemDefaults.segmentedShapes(index = 4, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_android_settings),
                    subtitle = androidSettingsSubtitle,
                    icon = Icons.Outlined.Tune,
                    checked = androidSettingsChecked,
                    onCheckedChange = { enabled ->
                        if (!enabled || androidSettingsAvailable) {
                            onAndroidSettingsEnabledChange(enabled)
                        }
                    },
                    enabled = androidSettingsAvailable || androidSettingsChecked,
                    shapes = ListItemDefaults.segmentedShapes(index = 5, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_wifi_networks),
                    subtitle = wifiNetworksSubtitle,
                    icon = Icons.Outlined.Wifi,
                    checked = wifiNetworksChecked,
                    onCheckedChange = { enabled ->
                        if (!enabled || wifiNetworksAvailable) {
                            onWifiNetworksEnabledChange(enabled)
                        }
                    },
                    enabled = wifiNetworksAvailable || wifiNetworksChecked,
                    shapes = ListItemDefaults.segmentedShapes(index = 6, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_wallpaper),
                    subtitle = wallpaperSubtitle,
                    icon = Icons.Outlined.Wallpaper,
                    checked = wallpaperChecked,
                    onCheckedChange = onWallpaperEnabledChange,
                    enabled = wallpaperAvailable,
                    shapes = ListItemDefaults.segmentedShapes(index = 7, count = 8)
                )
            }
        }
    }

    if (showContactsOptionsSheet && contactsAvailable) {
        ContactsOptionsBottomSheet(
            selectAllContactAccounts = selectAllContactAccounts,
            selectedContactAccountKeys = selectedContactAccountKeys,
            availableContactAccounts = availableContactAccounts,
            isLoadingContactAccounts = isLoadingContactAccounts,
            hasReadContactsPermission = true,
            onRequestPermission = {},
            onToggleAllContactAccounts = onToggleAllContactAccounts,
            onToggleContactAccount = onToggleContactAccount,
            onDismissRequest = { showContactsOptionsSheet = false },
            errorMessage = contactAccountsError,
            onRetry = onRetrySnapshotContactAccounts,
            emptyMessage = stringResource(R.string.device_data_contacts_accounts_snapshot_empty)
        )
    }

    if (showMessagesOptionsSheet && messagesAvailable && hasMmsInSnapshot) {
        MessagesOptionsBottomSheet(
            includeMms = restoreIncludeMms,
            onIncludeMmsChange = onIncludeMmsChange,
            onDismissRequest = { showMessagesOptionsSheet = false },
            subtitle = stringResource(R.string.device_data_messages_restore_include_mms_description)
        )
    }

    if (showCalendarOptionsSheet && calendarAvailable) {
        CalendarOptionsBottomSheet(
            selectAllCalendars = selectAllCalendars,
            selectedCalendarKeys = selectedCalendarKeys,
            availableCalendars = availableCalendars,
            isLoadingCalendars = isLoadingCalendars,
            hasReadCalendarPermission = true,
            onRequestPermission = {},
            onToggleAllCalendars = onToggleAllCalendars,
            onToggleCalendar = onToggleCalendar,
            onDismissRequest = { showCalendarOptionsSheet = false },
            errorMessage = calendarsError,
            onRetry = onRetrySnapshotCalendars,
            emptyMessage = stringResource(R.string.device_data_calendar_snapshot_empty)
        )
    }
}

private fun formatRestoreContactsSubtitle(
    context: Context,
    metadata: ContactsBackupMetadata,
    selectAllContactAccounts: Boolean,
    selectedContactAccountKeys: Set<String>,
    availableContactAccounts: List<ContactAccountInfo>
): String {
    if (selectAllContactAccounts) {
        return formatContactsSummary(context, metadata)
    }
    val selectedCount = if (availableContactAccounts.isNotEmpty()) {
        availableContactAccounts.count { it.selectionKey in selectedContactAccountKeys }
    } else {
        selectedContactAccountKeys.size
    }
    return if (selectedCount == 0) {
        context.getString(R.string.device_data_contacts_none_selected)
    } else {
        context.resources.getQuantityString(
            R.plurals.device_data_contacts_accounts_selected_count,
            selectedCount,
            selectedCount
        )
    }
}

private fun formatRestoreCalendarSubtitle(
    context: Context,
    metadata: CalendarBackupMetadata,
    selectAllCalendars: Boolean,
    selectedCalendarKeys: Set<String>,
    availableCalendars: List<CalendarInfo>
): String {
    if (selectAllCalendars) {
        return formatCalendarSummary(context, metadata)
    }
    val selectedCount = if (availableCalendars.isNotEmpty()) {
        availableCalendars.count { it.selectionKey in selectedCalendarKeys }
    } else {
        selectedCalendarKeys.size
    }
    return if (selectedCount == 0) {
        context.getString(R.string.device_data_calendar_none_selected)
    } else {
        context.resources.getQuantityString(
            R.plurals.device_data_calendars_selected_count,
            selectedCount,
            selectedCount
        )
    }
}

private fun formatContactsSummary(context: Context, metadata: ContactsBackupMetadata): String {
    val countText = context.resources.getQuantityString(
        R.plurals.device_data_contacts_count,
        metadata.count,
        metadata.count
    )
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_contacts_count_size, countText, sizeText)
}

private fun formatCallLogsSummary(context: Context, metadata: CallLogsBackupMetadata): String {
    val countText = context.resources.getQuantityString(
        R.plurals.device_data_call_logs_count,
        metadata.count,
        metadata.count
    )
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_call_logs_count_size, countText, sizeText)
}

private fun formatMessagesSummary(
    context: Context,
    metadata: MessagesBackupMetadata,
    includeMms: Boolean = metadata.mmsCount > 0
): String {
    val smsText = context.resources.getQuantityString(
        R.plurals.device_data_sms_count,
        metadata.smsCount,
        metadata.smsCount
    )
    val countText = if (includeMms && metadata.mmsCount > 0) {
        val mmsText = context.resources.getQuantityString(
            R.plurals.device_data_mms_count,
            metadata.mmsCount,
            metadata.mmsCount
        )
        context.getString(R.string.device_data_messages_sms_mms_count, smsText, mmsText)
    } else {
        smsText
    }
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_sms_count_size, countText, sizeText)
}

private fun formatHealthConnectSummary(context: Context, metadata: HealthConnectBackupMetadata): String {
    val countText = context.resources.getQuantityString(
        R.plurals.device_data_health_connect_records_count,
        metadata.count,
        metadata.count
    )
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_health_connect_count_size, countText, sizeText)
}

private fun formatAndroidSettingsSummary(
    context: Context,
    metadata: io.github.hddq.restoid.model.AndroidSettingsBackupMetadata
): String {
    val countText = context.resources.getQuantityString(
        R.plurals.device_data_android_settings_count,
        metadata.count,
        metadata.count
    )
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_android_settings_count_size, countText, sizeText)
}

private fun formatWifiNetworksSummary(
    context: Context,
    metadata: io.github.hddq.restoid.model.WifiNetworksBackupMetadata
): String {
    val countText = context.resources.getQuantityString(
        R.plurals.device_data_wifi_networks_count,
        metadata.count,
        metadata.count
    )
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_wifi_networks_count_size, countText, sizeText)
}

private fun formatWallpaperSummary(
    context: Context,
    metadata: io.github.hddq.restoid.model.WallpaperBackupMetadata
): String {
    val targetText = when {
        metadata.hasHome && (metadata.hasLock || metadata.lockSharesHome) -> context.getString(R.string.device_data_wallpaper_home_and_lock)
        metadata.hasLock -> context.getString(R.string.device_data_wallpaper_lock)
        else -> context.getString(R.string.device_data_wallpaper_home)
    }
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    return context.getString(R.string.device_data_wallpaper_summary_size, targetText, sizeText)
}

private fun formatCalendarSummary(context: Context, metadata: CalendarBackupMetadata): String {
    val eventsText = context.resources.getQuantityString(
        R.plurals.device_data_calendar_events_count,
        metadata.count,
        metadata.count
    )
    val sizeText = Formatter.formatShortFileSize(context, metadata.size)
    val calCount = metadata.calendarCount ?: return context.getString(
        R.string.device_data_calendar_count_size,
        eventsText,
        sizeText
    )
    val calendarsText = context.resources.getQuantityString(
        R.plurals.device_data_calendar_calendars_count,
        calCount,
        calCount
    )
    return context.getString(
        R.string.device_data_calendar_calendars_events_size,
        calendarsText,
        eventsText,
        sizeText
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreTypeToggle(
    label: String,
    description: String,
    icon: ImageVector? = null,
    checked: Boolean,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    // An unavailable type stays switchable while it is on, so it can be turned off; once off it is disabled.
    val interactive = enabled || checked
    SegmentedListItem(
        onClick = { onCheckedChange(!checked) },
        enabled = interactive,
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = icon?.let {
            {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    tint = when {
                        !interactive -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        checked -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        },
        supportingContent = {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall
            )
        },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = interactive,
                thumbContent = if (checked) {
                    {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                } else {
                    null
                }
            )
        },
        content = { Text(text = label) }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreAppListItem(
    detail: BackupDetail,
    allowDowngrade: Boolean,
    restoreTypes: RestoreTypes,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier,
    requireInstalled: Boolean = false
) {
    val app = detail.appInfo
    val isEnabled = (allowDowngrade || !detail.isDowngrade) && (!requireInstalled || detail.isInstalled)
    val context = LocalContext.current
    val sizeText = remember(detail.detailedSizes, detail.backupSize, restoreTypes, context) {
        val restoreSize = restoreSizeBytes(detail, restoreTypes)
        if (restoreSize > 0L) Formatter.formatShortFileSize(context, restoreSize) else null
    }
    val typesSummaryText = remember(
        detail.isSystemApp,
        detail.hasApkBackup,
        detail.isInstalled,
        restoreTypes,
        requireInstalled,
        context
    ) {
        if (requireInstalled && !detail.isInstalled) {
            context.getString(R.string.restore_system_apps_not_installed_hint)
        } else {
            val effectiveTypes = if (detail.isSystemApp) restoreTypes else restoreTypes.effectiveForBackupDetail(detail)
            buildRestoreTypesSummary(effectiveTypes, context)
        }
    }

    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        modifier = modifier,
        enabled = isEnabled,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            AsyncImage(
                model = app.icon,
                contentDescription = app.name,
                alpha = if (isEnabled) 1f else 0.38f,
                modifier = Modifier.size(48.dp)
            )
        },
        supportingContent = {
            Column {
                val versionColor = if (detail.isDowngrade) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                val backupVersion = detail.versionName ?: stringResource(R.string.not_available)
                val versionText = when {
                    !detail.isInstalled -> backupVersion
                    detail.versionCode != app.versionCode ->
                        stringResource(R.string.restore_version_change, app.versionName, backupVersion)
                    else -> null
                }

                if (sizeText != null || versionText != null) {
                    Text(
                        text = buildAnnotatedString {
                            sizeText?.let { append(it) }
                            if (sizeText != null && versionText != null) append(" • ")
                            versionText?.let {
                                withStyle(SpanStyle(color = if (isEnabled) versionColor else versionColor.copy(alpha = 0.38f))) {
                                    append(it)
                                }
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = typesSummaryText,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null
                )
                Spacer(Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .height(24.dp)
                        .width(1.dp)
                        .background(
                            if (isEnabled) {
                                MaterialTheme.colorScheme.outlineVariant
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f)
                            }
                        )
                )
                Spacer(Modifier.width(16.dp))
                Switch(
                    checked = app.isSelected,
                    onCheckedChange = { onToggle() },
                    enabled = isEnabled,
                    thumbContent = if (app.isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        }
                    } else {
                        null
                    }
                )
            }
        },
        content = {
            AppNameText(
                name = app.name,
                showKeystoreWarning = app.keystoreWarning(restoreTypes.data || restoreTypes.deviceProtectedData, restoreTypes.softwareKeys),
                enabled = isEnabled,
                showSoftwareKeys = app.softwareKeysBackedUp(restoreTypes.data || restoreTypes.deviceProtectedData, restoreTypes.softwareKeys)
            )
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreTypesBottomSheet(
    title: String,
    restoreTypes: RestoreTypes,
    onRestoreTypesChange: (RestoreTypes) -> Unit,
    onDismissRequest: () -> Unit,
    hasRoot: Boolean = true,
    hasShizuku: Boolean = false,
    isSystemApp: Boolean = false,
    apkAvailableInSnapshot: Boolean = true,
    isApkInstalledOnDevice: Boolean = true
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val softkeystoreAvailable by Softkeystore.available.collectAsStateWithLifecycle()
    val access = remember(hasRoot, hasShizuku, softkeystoreAvailable) { AccessSnapshot.current(context, root = hasRoot, shizuku = hasShizuku) }
    val available = { item: AccessItem -> item.isAvailable(AccessOp.Restore, access) }
    val hasApkForMetadata = isSystemApp || isApkInstalledOnDevice || (apkAvailableInSnapshot && restoreTypes.apk)
    val toggleCount = if (isSystemApp) 10 else 13
    val indexOffset = if (isSystemApp) -1 else 0
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = Modifier.statusBarsPadding(),
        contentWindowInsets = {
            WindowInsets.safeDrawing
                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                .union(WindowInsets(bottom = 12.dp))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            ExpressiveCardGroup {
                if (!isSystemApp) {
                    RestoreTypeToggle(
                        label = stringResource(R.string.backup_type_apk),
                        description = stringResource(R.string.backup_type_apk_desc),
                        enabled = apkAvailableInSnapshot && available(AccessItem.Apk),
                        icon = Icons.Outlined.Android,
                        checked = apkAvailableInSnapshot && restoreTypes.apk,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = toggleCount)
                    ) {
                        onRestoreTypesChange(restoreTypes.copy(apk = it))
                    }
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_data),
                    description = stringResource(R.string.backup_type_data_desc),
                    enabled = available(AccessItem.Data),
                    icon = Icons.Outlined.Storage,
                    checked = restoreTypes.data,
                    shapes = ListItemDefaults.segmentedShapes(index = 1 + indexOffset, count = toggleCount)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(data = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_device_protected_data),
                    description = stringResource(R.string.backup_type_device_protected_data_desc),
                    enabled = available(AccessItem.DeviceProtectedData),
                    icon = Icons.Outlined.Shield,
                    checked = restoreTypes.deviceProtectedData,
                    shapes = ListItemDefaults.segmentedShapes(index = 2 + indexOffset, count = toggleCount)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(deviceProtectedData = it))
                }
                val canToggleNoBackup = available(AccessItem.Data) && (restoreTypes.data || restoreTypes.deviceProtectedData)
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_no_backup_data),
                    description = stringResource(R.string.backup_type_no_backup_data_desc),
                    enabled = canToggleNoBackup,
                    icon = Icons.Outlined.FolderSpecial,
                    checked = restoreTypes.noBackupData && (restoreTypes.data || restoreTypes.deviceProtectedData),
                    shapes = ListItemDefaults.segmentedShapes(index = 3 + indexOffset, count = toggleCount)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(noBackupData = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_external_data),
                    description = stringResource(R.string.backup_type_external_data_desc),
                    enabled = available(AccessItem.ExternalData),
                    icon = Icons.Outlined.SdCard,
                    checked = restoreTypes.externalData,
                    shapes = ListItemDefaults.segmentedShapes(index = 4 + indexOffset, count = toggleCount)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(externalData = it))
                }
                io.github.hddq.restoid.ui.shared.ObbTypeToggle(
                    checked = restoreTypes.obb,
                    available = available(AccessItem.Obb),
                    shapes = ListItemDefaults.segmentedShapes(index = 5 + indexOffset, count = toggleCount)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(obb = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_media_data),
                    description = stringResource(R.string.backup_type_media_data_desc),
                    enabled = available(AccessItem.Media),
                    icon = Icons.Outlined.PermMedia,
                    checked = restoreTypes.media,
                    shapes = ListItemDefaults.segmentedShapes(index = 6 + indexOffset, count = toggleCount)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(media = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_permissions),
                    description = stringResource(
                        if (hasApkForMetadata) R.string.backup_type_permissions_desc else R.string.restore_type_requires_apk_desc
                    ),
                    enabled = hasApkForMetadata && available(AccessItem.Permissions),
                    icon = Icons.Outlined.Key,
                    checked = hasApkForMetadata && restoreTypes.permissions,
                    shapes = ListItemDefaults.segmentedShapes(index = 7 + indexOffset, count = toggleCount)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(permissions = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_special_access),
                    description = stringResource(
                        if (hasApkForMetadata) R.string.backup_type_special_access_desc else R.string.restore_type_requires_apk_desc
                    ),
                    enabled = hasApkForMetadata && available(AccessItem.SpecialAccess),
                    icon = Icons.Outlined.AdminPanelSettings,
                    checked = hasApkForMetadata && restoreTypes.specialAccess,
                    shapes = ListItemDefaults.segmentedShapes(index = 8 + indexOffset, count = toggleCount)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(specialAccess = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_accessibility),
                    description = stringResource(
                        if (hasApkForMetadata) R.string.backup_type_accessibility_desc else R.string.restore_type_requires_apk_desc
                    ),
                    enabled = hasApkForMetadata && available(AccessItem.Accessibility),
                    icon = Icons.Outlined.AccessibilityNew,
                    checked = hasApkForMetadata && restoreTypes.accessibility,
                    shapes = ListItemDefaults.segmentedShapes(index = 9 + indexOffset, count = toggleCount)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(accessibility = it))
                }
                RestoreTypeToggle(
                    label = stringResource(R.string.backup_type_network_policy),
                    description = stringResource(R.string.backup_type_network_policy_desc),
                    enabled = available(AccessItem.NetworkPolicy),
                    icon = Icons.Outlined.DataUsage,
                    checked = restoreTypes.networkPolicy,
                    shapes = ListItemDefaults.segmentedShapes(index = 10 + indexOffset, count = toggleCount)
                ) {
                    onRestoreTypesChange(restoreTypes.copy(networkPolicy = it))
                }
                if (!isSystemApp) {
                    RestoreTypeToggle(
                        label = stringResource(R.string.backup_type_ssaid),
                        description = stringResource(R.string.restore_type_ssaid_desc),
                        enabled = available(AccessItem.Ssaid),
                        icon = Icons.Outlined.Fingerprint,
                        checked = restoreTypes.ssaid,
                        shapes = ListItemDefaults.segmentedShapes(index = 11 + indexOffset, count = toggleCount)
                    ) {
                        onRestoreTypesChange(restoreTypes.copy(ssaid = it))
                    }
                    RestoreTypeToggle(
                        label = stringResource(R.string.backup_type_software_keys),
                        description = stringResource(
                            if (available(AccessItem.SoftwareKeys)) R.string.restore_type_software_keys_desc else R.string.softkeystore_module_required
                        ),
                        enabled = available(AccessItem.SoftwareKeys),
                        icon = Icons.Outlined.VpnKey,
                        checked = restoreTypes.softwareKeys,
                        shapes = ListItemDefaults.segmentedShapes(index = 12 + indexOffset, count = toggleCount)
                    ) {
                        onRestoreTypesChange(restoreTypes.copy(softwareKeys = it))
                    }
                }
            }
        }
    }
}

private fun restoreSizeBytes(detail: BackupDetail, restoreTypes: RestoreTypes): Long {
    val sizes = detail.detailedSizes
    if (sizes.isEmpty()) return detail.backupSize ?: 0L
    return buildList {
        if (restoreTypes.apk) add("apk")
        if (restoreTypes.data) add("data")
        if (restoreTypes.deviceProtectedData) add("user_de")
        if (restoreTypes.externalData) add("external_data")
        if (restoreTypes.obb) add("obb")
        if (restoreTypes.media) add("media")
    }.sumOf { sizes[it] ?: 0L }
}

private fun buildRestoreTypesSummary(restoreTypes: RestoreTypes, context: android.content.Context): String {
    val types = buildList {
        if (restoreTypes.apk) add(context.getString(R.string.backup_type_apk))
        if (restoreTypes.data) add(context.getString(R.string.backup_type_data))
        if (restoreTypes.deviceProtectedData) add(context.getString(R.string.backup_type_device_protected_data))
        if (restoreTypes.noBackupData && (restoreTypes.data || restoreTypes.deviceProtectedData)) {
            add(context.getString(R.string.backup_type_no_backup_data))
        }
        if (restoreTypes.externalData) add(context.getString(R.string.backup_type_external_data))
        if (restoreTypes.obb) add(context.getString(R.string.backup_type_obb_data))
        if (restoreTypes.media) add(context.getString(R.string.backup_type_media_data))
        if (restoreTypes.permissions) add(context.getString(R.string.backup_type_permissions))
        if (restoreTypes.specialAccess) add(context.getString(R.string.backup_type_special_access))
        if (restoreTypes.accessibility) add(context.getString(R.string.backup_type_accessibility))
        if (restoreTypes.networkPolicy) add(context.getString(R.string.backup_type_network_policy))
        if (restoreTypes.ssaid) add(context.getString(R.string.backup_type_ssaid))
        if (restoreTypes.softwareKeys) add(context.getString(R.string.backup_type_software_keys))
    }.joinToString(", ")

    return types.ifBlank { context.getString(R.string.backup_types_none) }
}

private fun buildRestoreAppsRowSubtitle(
    details: List<BackupDetail>,
    appRestoreTypes: Map<String, RestoreTypes>,
    defaultRestoreTypes: RestoreTypes,
    context: android.content.Context
): String {
    val selectedCount = details.count { it.appInfo.isSelected }
    if (selectedCount == 0) {
        return context.getString(R.string.restore_apps_none_selected)
    }
    val typesSummary = buildSelectedRestoreTypesSummary(details, appRestoreTypes, defaultRestoreTypes, context)
    return context.resources.getQuantityString(
        R.plurals.restore_apps_selected_summary,
        selectedCount,
        selectedCount,
        typesSummary
    )
}

private fun buildRestoreCustomDirectoriesSubtitle(
    directories: List<io.github.hddq.restoid.model.CustomDirectory>,
    destinations: Map<String, String>,
    context: android.content.Context
): String {
    val selected = directories.filter { it.isSelected }
    if (selected.isEmpty()) {
        return context.getString(R.string.run_tasks_custom_directories_subtitle_none)
    }
    val customTargets = selected.mapNotNull { dir ->
        destinations[dir.uri]?.takeIf { it.isNotBlank() }
    }
    return when {
        customTargets.isEmpty() -> context.resources.getQuantityString(
            R.plurals.restore_custom_paths_original,
            selected.size,
            selected.size
        )
        selected.size == 1 -> {
            val dest = customTargets.first()
            val folderName = java.io.File(dest).name.ifBlank { dest }
            context.getString(R.string.restore_custom_path_to_folder, folderName)
        }
        else -> context.resources.getQuantityString(
            R.plurals.restore_custom_paths_with_custom,
            selected.size,
            selected.size,
            customTargets.size
        )
    }
}

private fun buildSelectedRestoreTypesSummary(
    details: List<BackupDetail>,
    appRestoreTypes: Map<String, RestoreTypes>,
    defaultRestoreTypes: RestoreTypes,
    context: android.content.Context
): String {
    var firstType: RestoreTypes? = null
    for (detail in details) {
        if (!detail.appInfo.isSelected) continue
        val raw = appRestoreTypes[detail.appInfo.packageName] ?: defaultRestoreTypes
        val effective = if (detail.isSystemApp) raw else raw.effectiveForBackupDetail(detail)
        if (firstType == null) {
            firstType = effective
        } else if (firstType != effective) {
            return context.getString(R.string.backup_types_mixed)
        }
    }
    return buildRestoreTypesSummary(firstType ?: defaultRestoreTypes, context)
}

private fun selectedBulkRestoreTypes(
    details: List<BackupDetail>,
    appRestoreTypes: Map<String, RestoreTypes>,
    defaultRestoreTypes: RestoreTypes
): RestoreTypes {
    val representative = details.firstOrNull { it.appInfo.isSelected && it.hasApkBackup }
        ?: details.firstOrNull { it.appInfo.isSelected }
    return representative
        ?.let { appRestoreTypes[it.appInfo.packageName] ?: defaultRestoreTypes }
        ?: defaultRestoreTypes
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreDestinationBottomSheet(
    title: String,
    originalDescription: String,
    currentDestination: String?,
    isMixed: Boolean,
    onSelectOriginal: () -> Unit,
    onSelectCustom: () -> Unit,
    onDismissRequest: () -> Unit
) {
    val isOriginalSelected = !isMixed && currentDestination == null
    val isCustomSelected = !isMixed && currentDestination != null

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = Modifier.statusBarsPadding(),
        contentWindowInsets = {
            WindowInsets.safeDrawing
                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                .union(WindowInsets(bottom = 12.dp))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            ExpressiveCardGroup {
                SegmentedListItem(
                    onClick = onSelectOriginal,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
                    verticalAlignment = Alignment.CenterVertically,
                    colors = expressiveListItemColors(),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = null,
                            tint = if (isOriginalSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    supportingContent = {
                        Text(
                            text = originalDescription,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.StartEllipsis
                        )
                    },
                    trailingContent = {
                        RadioButton(selected = isOriginalSelected, onClick = null)
                    },
                    content = { Text(text = stringResource(R.string.restore_destination_original)) }
                )
                SegmentedListItem(
                    onClick = onSelectCustom,
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
                    verticalAlignment = Alignment.CenterVertically,
                    colors = expressiveListItemColors(),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = if (isCustomSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    supportingContent = {
                        Text(
                            text = when {
                                isMixed -> stringResource(R.string.backup_types_mixed)
                                currentDestination != null -> currentDestination
                                else -> stringResource(R.string.restore_destination_custom_desc)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.StartEllipsis
                        )
                    },
                    trailingContent = {
                        RadioButton(selected = isCustomSelected, onClick = null)
                    },
                    content = { Text(text = stringResource(R.string.restore_destination_custom)) }
                )
            }
        }
    }
}

private fun buildSelectedCustomDestinationsSummary(
    customDirectoriesList: List<Pair<String, Boolean>>,
    destinations: Map<String, String>,
    context: Context
): String {
    val selectedPaths = customDirectoriesList.filter { it.second }.map { it.first }
    if (selectedPaths.isEmpty()) {
        return context.getString(R.string.run_tasks_custom_directories_subtitle_none)
    }
    val distinctDestinations = selectedPaths.map { destinations[it] }.distinct()
    return when {
        distinctDestinations.size > 1 -> context.getString(R.string.backup_types_mixed)
        distinctDestinations.first() == null -> context.getString(R.string.restore_destination_original)
        else -> distinctDestinations.first()!!
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreCustomDirListItem(
    path: String,
    savedIsDirectory: Boolean?,
    size: Long?,
    destinationParent: String?,
    preserveFullPath: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier
) {
    savedIsDirectory?.let { isDirectory ->
        RestoreCustomDirListItemContent(path, isDirectory, size, destinationParent, preserveFullPath, isSelected, onClick, onToggle, shapes, modifier)
        return
    }
    val isDirectory by produceState(
        initialValue = true,
        key1 = path
    ) {
        value = withContext(Dispatchers.IO) {
            io.github.hddq.restoid.util.StorageUtils.isDirectoryPath(path)
        }
    }
    RestoreCustomDirListItemContent(path, isDirectory, size, destinationParent, preserveFullPath, isSelected, onClick, onToggle, shapes, modifier)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RestoreCustomDirListItemContent(
    path: String,
    isDirectory: Boolean,
    size: Long?,
    destinationParent: String?,
    preserveFullPath: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                if (isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                contentDescription = null,
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        supportingContent = {
            Column {
                Row {
                    if (size != null && size > 0L) {
                        Text(
                            text = Formatter.formatShortFileSize(LocalContext.current, size) + " • ",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1
                        )
                    }
                    Text(
                        text = path,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis
                    )
                }
                if (destinationParent != null) {
                    Text(
                        text = stringResource(
                            R.string.restore_destination_target_arrow,
                            resolveCustomDirectoryRestoreTarget(path, destinationParent, preserveFullPath)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis
                    )
                }
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null
                )
                Spacer(Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .height(24.dp)
                        .width(1.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
                Spacer(Modifier.width(16.dp))
                Switch(
                    checked = isSelected,
                    onCheckedChange = { onToggle() },
                    thumbContent = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        }
                    } else null
                )
            }
        },
        content = {
            Text(
                text = path.substringAfterLast("/").ifEmpty { path },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    )
}
