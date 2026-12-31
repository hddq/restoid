package io.github.hddq.restoid.ui.screens

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.Softkeystore
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.restore.RestoreTypes
import io.github.hddq.restoid.ui.restore.effectiveForBackupDetail
import io.github.hddq.restoid.work.AccessItem
import io.github.hddq.restoid.work.AccessOp
import io.github.hddq.restoid.work.AccessSnapshot
import io.github.hddq.restoid.work.isAvailable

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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RestoreTypesBottomSheet(
    title: String,
    restoreTypes: RestoreTypes,
    onRestoreTypesChange: (RestoreTypes) -> Unit,
    onDismissRequest: () -> Unit,
    hasRoot: Boolean = true,
    hasShizuku: Boolean = false,
    isSystemApp: Boolean = false,
    apkAvailableInSnapshot: Boolean = true,
    isApkInstalledOnDevice: Boolean = true,
    isAppMissingOnDevice: Boolean = false
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val softkeystoreAvailable by Softkeystore.available.collectAsStateWithLifecycle()
    val access = remember(hasRoot, hasShizuku, softkeystoreAvailable) { AccessSnapshot.current(context, root = hasRoot, shizuku = hasShizuku) }
    val available = { item: AccessItem -> item.isAvailable(AccessOp.Restore, access) }
    val hasApkForMetadata = isSystemApp || isApkInstalledOnDevice || (apkAvailableInSnapshot && restoreTypes.apk)
    val showArchivedApp = !isSystemApp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
    val canInstallArchived = isAppMissingOnDevice && !(apkAvailableInSnapshot && restoreTypes.apk)
    val toggleCount = when {
        isSystemApp -> 10
        showArchivedApp -> 14
        else -> 13
    }
    val indexOffset = when {
        isSystemApp -> -1
        showArchivedApp -> 1
        else -> 0
    }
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
                    if (showArchivedApp) {
                        RestoreTypeToggle(
                            label = stringResource(R.string.backup_type_archived_app),
                            description = stringResource(R.string.restore_type_archived_app_desc),
                            enabled = canInstallArchived && available(AccessItem.ArchivedApp),
                            icon = Icons.Outlined.Archive,
                            checked = canInstallArchived && restoreTypes.archivedApp,
                            shapes = ListItemDefaults.segmentedShapes(index = 1, count = toggleCount)
                        ) {
                            onRestoreTypesChange(restoreTypes.copy(archivedApp = it))
                        }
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

internal fun restoreSizeBytes(detail: BackupDetail, restoreTypes: RestoreTypes): Long {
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

internal fun buildRestoreTypesSummary(restoreTypes: RestoreTypes, context: android.content.Context): String {
    val types = buildList {
        if (restoreTypes.apk) add(context.getString(R.string.backup_type_apk))
        if (restoreTypes.archivedApp) add(context.getString(R.string.backup_type_archived_app))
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

internal fun buildSelectedRestoreTypesSummary(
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

internal fun selectedBulkRestoreTypes(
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
