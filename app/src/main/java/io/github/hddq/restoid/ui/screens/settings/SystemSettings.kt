@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings

import android.Manifest
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.LocalNetworkPermissionState
import io.github.hddq.restoid.data.NotificationPermissionState
import io.github.hddq.restoid.data.ShizukuAccessState
import io.github.hddq.restoid.data.StoragePermissionState
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.settings.DeviceDataPermissionsState
import io.github.hddq.restoid.ui.settings.SettingsViewModel

private data class PermissionRowSpec(
    val icon: ImageVector,
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int,
    val granted: Boolean,
    @StringRes val actionLabelRes: Int?,
    val onAction: () -> Unit,
    val trailingIconAction: (@Composable () -> Unit)? = null
)

@Composable
fun SystemSettings(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier
) {
    val hasRoot by viewModel.hasRoot.collectAsStateWithLifecycle()
    val shizukuAccessState by viewModel.shizukuAccessState.collectAsStateWithLifecycle()
    val hasShizuku = shizukuAccessState == ShizukuAccessState.Granted
    val storagePermissionState by viewModel.storagePermissionState.collectAsStateWithLifecycle()
    val localNetworkPermissionState by viewModel.localNetworkPermissionState.collectAsStateWithLifecycle()
    val notificationPermissionState by viewModel.notificationPermissionState.collectAsStateWithLifecycle()
    val batteryOptimizationDisabled by viewModel.isIgnoringBatteryOptimizations.collectAsStateWithLifecycle()
    val deviceDataPermissions by viewModel.deviceDataPermissions.collectAsStateWithLifecycle()
    val permissionActions = rememberSystemPermissionActions(viewModel)

    var showPermissionsSheet by rememberSaveable { mutableStateOf(false) }

    val showStorageRow = storagePermissionState != StoragePermissionState.NotRequested
    val showNotificationRow = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val showLocalNetworkRow = Build.VERSION.SDK_INT >= 37 &&
        localNetworkPermissionState != LocalNetworkPermissionState.NotRequested

    val missingRecommendedCount = listOf(
        showStorageRow && !hasRoot && storagePermissionState != StoragePermissionState.Granted,
        showNotificationRow && notificationPermissionState != NotificationPermissionState.Granted,
        !batteryOptimizationDisabled,
        showLocalNetworkRow && localNetworkPermissionState != LocalNetworkPermissionState.Granted
    ).count { it }

    val summaryText = when {
        hasRoot && missingRecommendedCount == 0 ->
            stringResource(R.string.permissions_summary_root_all_ready)
        hasRoot ->
            pluralStringResource(R.plurals.permissions_summary_root_recommended, missingRecommendedCount, missingRecommendedCount)
        hasShizuku && missingRecommendedCount == 0 ->
            stringResource(R.string.permissions_summary_shizuku_all_ready)
        hasShizuku ->
            pluralStringResource(R.plurals.permissions_summary_shizuku_recommended, missingRecommendedCount, missingRecommendedCount)
        missingRecommendedCount == 0 ->
            stringResource(R.string.permissions_summary_standard_all_ready)
        else ->
            pluralStringResource(R.plurals.permissions_summary_standard_recommended, missingRecommendedCount, missingRecommendedCount)
    }

    if (showPermissionsSheet) {
        PermissionsBottomSheet(
            hasRoot = hasRoot,
            shizukuAccessState = shizukuAccessState,
            storagePermissionState = storagePermissionState,
            notificationPermissionState = notificationPermissionState,
            localNetworkPermissionState = localNetworkPermissionState,
            batteryOptimizationDisabled = batteryOptimizationDisabled,
            deviceDataPermissions = deviceDataPermissions,
            showStorageRow = showStorageRow,
            showNotificationRow = showNotificationRow,
            showLocalNetworkRow = showLocalNetworkRow,
            onRefreshRoot = { viewModel.refreshRootAccess() },
            onRequestShizuku = { viewModel.requestShizukuPermission() },
            onRefreshAccess = { viewModel.refreshAccess() },
            permissionActions = permissionActions,
            onDismissRequest = { showPermissionsSheet = false }
        )
    }

    SystemSettingsCard(
        hasRoot = hasRoot,
        summaryText = summaryText,
        hasShizuku = hasShizuku,
        onClick = { showPermissionsSheet = true },
        modifier = modifier
    )
}

@Composable
internal fun SystemSettingsCard(
    hasRoot: Boolean,
    summaryText: String,
    hasShizuku: Boolean = false,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val hasPrivilegedAccess = hasRoot || hasShizuku
    Column(modifier = modifier.fillMaxWidth()) {
        ExpressiveSectionHeader(title = stringResource(R.string.system_title))
        ExpressiveCardGroup {
            SegmentedListItem(
                onClick = onClick,
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                verticalAlignment = Alignment.CenterVertically,
                colors = expressiveListItemColors(),
                leadingContent = {
                    Icon(
                        imageVector = if (hasPrivilegedAccess) Icons.Outlined.AdminPanelSettings else Icons.Outlined.Security,
                        contentDescription = null,
                        tint = if (hasPrivilegedAccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                supportingContent = { Text(text = summaryText) },
                trailingContent = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null
                    )
                },
                content = { Text(text = stringResource(R.string.permissions_and_access_title)) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PermissionsBottomSheet(
    hasRoot: Boolean,
    shizukuAccessState: ShizukuAccessState,
    storagePermissionState: StoragePermissionState,
    notificationPermissionState: NotificationPermissionState,
    localNetworkPermissionState: LocalNetworkPermissionState,
    batteryOptimizationDisabled: Boolean,
    deviceDataPermissions: DeviceDataPermissionsState,
    showStorageRow: Boolean,
    showNotificationRow: Boolean,
    showLocalNetworkRow: Boolean,
    onRefreshRoot: () -> Unit,
    onRequestShizuku: () -> Unit,
    onRefreshAccess: () -> Unit,
    permissionActions: SystemPermissionActions,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier.statusBarsPadding(),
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
                text = stringResource(R.string.permissions_and_access_title),
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(16.dp))

            AccessModeCard(
                hasRoot = hasRoot,
                shizukuAccessState = shizukuAccessState,
                onRefreshRoot = onRefreshRoot,
                onRequestShizuku = onRequestShizuku,
                onRefreshAccess = onRefreshAccess
            )

            Spacer(modifier = Modifier.height(20.dp))

            PermissionsSectionsContent(
                hasRoot = hasRoot,
                storagePermissionState = storagePermissionState,
                notificationPermissionState = notificationPermissionState,
                localNetworkPermissionState = localNetworkPermissionState,
                batteryOptimizationDisabled = batteryOptimizationDisabled,
                deviceDataPermissions = deviceDataPermissions,
                showStorageRow = showStorageRow,
                showNotificationRow = showNotificationRow,
                showLocalNetworkRow = showLocalNetworkRow,
                permissionActions = permissionActions
            )
        }
    }
}

@Composable
internal fun PermissionsSectionsContent(
    hasRoot: Boolean,
    storagePermissionState: StoragePermissionState,
    notificationPermissionState: NotificationPermissionState,
    localNetworkPermissionState: LocalNetworkPermissionState,
    batteryOptimizationDisabled: Boolean,
    deviceDataPermissions: DeviceDataPermissionsState,
    showStorageRow: Boolean,
    showNotificationRow: Boolean,
    showLocalNetworkRow: Boolean,
    permissionActions: SystemPermissionActions,
    modifier: Modifier = Modifier,
    preferRuntimeNotificationRequest: Boolean = false
) {
    val systemRows = buildList {
        if (showStorageRow) {
            val storageGranted = storagePermissionState == StoragePermissionState.Granted
            val coveredByRoot = hasRoot && !storageGranted
            add(
                PermissionRowSpec(
                    icon = Icons.Outlined.Folder,
                    titleRes = R.string.permissions_storage_title,
                    subtitleRes = when {
                        storageGranted -> R.string.permissions_status_granted
                        coveredByRoot -> R.string.permissions_status_covered_by_root
                        else -> R.string.storage_permission_description
                    },
                    granted = storageGranted || coveredByRoot,
                    actionLabelRes = if (!storageGranted && !coveredByRoot) R.string.action_grant else null,
                    onAction = permissionActions.requestStorage
                )
            )
        }
        if (showNotificationRow) {
            val granted = notificationPermissionState == NotificationPermissionState.Granted
            val isDenied = notificationPermissionState == NotificationPermissionState.Denied
            add(
                PermissionRowSpec(
                    icon = Icons.Outlined.Notifications,
                    titleRes = R.string.permissions_notifications_title,
                    subtitleRes = if (granted) R.string.notifications_enabled else R.string.permissions_notifications_description,
                    granted = granted,
                    actionLabelRes = when {
                        granted -> null
                        isDenied && !preferRuntimeNotificationRequest -> R.string.action_settings
                        else -> R.string.action_grant
                    },
                    onAction = if (isDenied && !preferRuntimeNotificationRequest) {
                        permissionActions.openNotificationSettings
                    } else {
                        permissionActions.requestNotification
                    },
                    trailingIconAction = if (granted) {
                        {
                            IconButton(
                                onClick = permissionActions.openNotificationSettings,
                                shapes = IconButtonDefaults.shapes()
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Settings,
                                    contentDescription = stringResource(R.string.action_settings)
                                )
                            }
                        }
                    } else {
                        null
                    }
                )
            )
        }
        add(
            PermissionRowSpec(
                icon = Icons.Outlined.BatteryChargingFull,
                titleRes = R.string.permissions_battery_title,
                subtitleRes = if (batteryOptimizationDisabled) {
                    R.string.permissions_status_granted
                } else {
                    R.string.battery_optimization_description
                },
                granted = batteryOptimizationDisabled,
                actionLabelRes = if (!batteryOptimizationDisabled) R.string.action_allow else null,
                onAction = permissionActions.requestBatteryUnrestricted
            )
        )
        if (showLocalNetworkRow) {
            val granted = localNetworkPermissionState == LocalNetworkPermissionState.Granted
            add(
                PermissionRowSpec(
                    icon = Icons.Outlined.Lan,
                    titleRes = R.string.settings_system_permission_local_network,
                    subtitleRes = if (granted) {
                        R.string.permissions_status_granted
                    } else {
                        R.string.permissions_local_network_description
                    },
                    granted = granted,
                    actionLabelRes = if (!granted) R.string.action_grant else null,
                    onAction = permissionActions.requestLocalNetwork
                )
            )
        }
    }

    val deviceDataRows = listOf(
        PermissionRowSpec(
            icon = Icons.Outlined.Contacts,
            titleRes = R.string.permissions_contacts_title,
            subtitleRes = if (deviceDataPermissions.contactsGranted) R.string.permissions_status_granted else R.string.permissions_contacts_description,
            granted = deviceDataPermissions.contactsGranted,
            actionLabelRes = if (!deviceDataPermissions.contactsGranted) R.string.action_grant else null,
            onAction = {
                permissionActions.requestDeviceDataPermissions(
                    arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
                )
            }
        ),
        PermissionRowSpec(
            icon = Icons.Outlined.Call,
            titleRes = R.string.permissions_call_logs_title,
            subtitleRes = if (deviceDataPermissions.callLogsGranted) R.string.permissions_status_granted else R.string.permissions_call_logs_description,
            granted = deviceDataPermissions.callLogsGranted,
            actionLabelRes = if (!deviceDataPermissions.callLogsGranted) R.string.action_grant else null,
            onAction = {
                permissionActions.requestDeviceDataPermissions(
                    arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG)
                )
            }
        ),
        PermissionRowSpec(
            icon = Icons.Outlined.Sms,
            titleRes = R.string.permissions_sms_title,
            subtitleRes = if (deviceDataPermissions.smsGranted) R.string.permissions_status_granted else R.string.permissions_sms_description,
            granted = deviceDataPermissions.smsGranted,
            actionLabelRes = if (!deviceDataPermissions.smsGranted) R.string.action_grant else null,
            onAction = {
                permissionActions.requestDeviceDataPermissions(arrayOf(Manifest.permission.READ_SMS))
            }
        ),
        PermissionRowSpec(
            icon = Icons.Outlined.CalendarMonth,
            titleRes = R.string.permissions_calendar_title,
            subtitleRes = if (deviceDataPermissions.calendarGranted) R.string.permissions_status_granted else R.string.permissions_calendar_description,
            granted = deviceDataPermissions.calendarGranted,
            actionLabelRes = if (!deviceDataPermissions.calendarGranted) R.string.action_grant else null,
            onAction = {
                permissionActions.requestDeviceDataPermissions(
                    arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                )
            }
        )
    )

    Column(modifier = modifier.fillMaxWidth()) {
        PermissionRowGroup(
            headerRes = R.string.system_title,
            rows = systemRows
        )

        Spacer(modifier = Modifier.height(20.dp))

        PermissionRowGroup(
            headerRes = R.string.permissions_section_device_data,
            rows = deviceDataRows
        )
    }
}

@Composable
private fun PermissionRowGroup(
    @StringRes headerRes: Int,
    rows: List<PermissionRowSpec>
) {
    ExpressiveSectionHeader(title = stringResource(headerRes))
    ExpressiveCardGroup {
        rows.forEachIndexed { index, row ->
            PermissionItemRow(
                icon = row.icon,
                title = stringResource(row.titleRes),
                subtitle = stringResource(row.subtitleRes),
                granted = row.granted,
                actionLabel = row.actionLabelRes?.let { stringResource(it) },
                onAction = row.onAction,
                shapes = ListItemDefaults.segmentedShapes(index = index, count = rows.size),
                trailingIconAction = row.trailingIconAction
            )
        }
    }
}

@Composable
internal fun AccessModeCard(
    hasRoot: Boolean,
    shizukuAccessState: ShizukuAccessState = ShizukuAccessState.Unavailable,
    onRefreshRoot: () -> Unit,
    onRequestShizuku: () -> Unit = {},
    onRefreshAccess: () -> Unit = onRefreshRoot,
    modifier: Modifier = Modifier
) {
    val hasShizuku = !hasRoot && shizukuAccessState == ShizukuAccessState.Granted
    val hasPrivilegedAccess = hasRoot || hasShizuku

    val containerColor = if (hasPrivilegedAccess) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (hasPrivilegedAccess) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryTextColor = if (hasPrivilegedAccess) {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val titleRes = when {
        hasRoot -> R.string.permissions_mode_root_title
        hasShizuku -> R.string.permissions_mode_shizuku_title
        else -> R.string.permissions_mode_standard_title
    }
    val descriptionRes = when {
        hasRoot -> R.string.permissions_mode_root_desc
        hasShizuku -> R.string.permissions_mode_shizuku_desc
        shizukuAccessState == ShizukuAccessState.PermissionRequired -> R.string.permissions_mode_shizuku_available_desc
        shizukuAccessState == ShizukuAccessState.Denied -> R.string.permissions_mode_shizuku_denied_desc
        else -> R.string.permissions_mode_standard_desc
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    imageVector = if (hasPrivilegedAccess) Icons.Outlined.AdminPanelSettings else Icons.Outlined.Security,
                    contentDescription = null,
                    tint = if (hasPrivilegedAccess) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(end = 12.dp, top = 2.dp)
                        .size(24.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(titleRes),
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = contentColor
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(descriptionRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryTextColor
                    )
                }
            }
            if (!hasRoot) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when (shizukuAccessState) {
                        ShizukuAccessState.Granted -> {
                            TextButton(
                                onClick = onRefreshRoot,
                                colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
                                shapes = ButtonDefaults.shapes()
                            ) {
                                Text(stringResource(R.string.action_check_root))
                            }
                        }
                        ShizukuAccessState.PermissionRequired -> {
                            TextButton(
                                onClick = onRefreshRoot,
                                shapes = ButtonDefaults.shapes()
                            ) {
                                Text(stringResource(R.string.action_check_root))
                            }
                            FilledTonalButton(
                                onClick = onRequestShizuku,
                                shapes = ButtonDefaults.shapes()
                            ) {
                                Text(stringResource(R.string.action_grant_shizuku))
                            }
                        }
                        ShizukuAccessState.Denied,
                        ShizukuAccessState.Unavailable -> {
                            FilledTonalButton(
                                onClick = onRefreshAccess,
                                shapes = ButtonDefaults.shapes()
                            ) {
                                Text(stringResource(R.string.action_check_again))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionItemRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String?,
    onAction: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier,
    trailingIconAction: (@Composable () -> Unit)? = null
) {
    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                imageVector = if (granted) Icons.Outlined.CheckCircle else icon,
                contentDescription = null,
                tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
        },
        supportingContent = {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall
            )
        },
        trailingContent = if (actionLabel != null || trailingIconAction != null) {
            {
                if (actionLabel != null) {
                    FilledTonalButton(onClick = onAction, shapes = ButtonDefaults.shapes()) {
                        Text(actionLabel)
                    }
                } else {
                    trailingIconAction?.invoke()
                }
            }
        } else {
            null
        },
        content = { Text(text = title) }
    )
}
