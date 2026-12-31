@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.Softkeystore
import io.github.hddq.restoid.work.AccessItem
import io.github.hddq.restoid.work.AccessOp
import io.github.hddq.restoid.work.AccessSnapshot
import io.github.hddq.restoid.work.isAvailable
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.expressiveListItemColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackupTypesBottomSheet(
    title: String,
    backupTypes: BackupTypes,
    onBackupTypesChange: (BackupTypes) -> Unit,
    onDismissRequest: () -> Unit,
    hasRoot: Boolean = true,
    hasShizuku: Boolean = false,
    isSystemApp: Boolean = false,
    appExclusions: List<io.github.hddq.restoid.model.CustomDirectory> = emptyList(),
    onAddExclusion: (() -> Unit)? = null,
    onToggleExclusion: ((String) -> Unit)? = null,
    onRemoveExclusion: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val softkeystoreAvailable by Softkeystore.available.collectAsStateWithLifecycle()
    val access = remember(hasRoot, hasShizuku, softkeystoreAvailable) { AccessSnapshot.current(context, root = hasRoot, shizuku = hasShizuku) }
    val available = { item: AccessItem -> item.isAvailable(AccessOp.Backup, access) }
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
                    BackupTypeToggle(
                        label = stringResource(R.string.backup_type_apk),
                        description = stringResource(R.string.backup_type_apk_desc),
                        enabled = available(AccessItem.Apk),
                        icon = Icons.Outlined.Android,
                        checked = backupTypes.apk,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = toggleCount)
                    ) {
                        onBackupTypesChange(backupTypes.copy(apk = it))
                    }
                }
                BackupTypeToggle(
                    label = stringResource(R.string.backup_type_data),
                    description = stringResource(R.string.backup_type_data_desc),
                    enabled = available(AccessItem.Data),
                    icon = Icons.Outlined.Storage,
                    checked = backupTypes.data,
                    shapes = ListItemDefaults.segmentedShapes(index = 1 + indexOffset, count = toggleCount)
                ) {
                    onBackupTypesChange(backupTypes.copy(data = it))
                }
                BackupTypeToggle(
                    label = stringResource(R.string.backup_type_device_protected_data),
                    description = stringResource(R.string.backup_type_device_protected_data_desc),
                    enabled = available(AccessItem.DeviceProtectedData),
                    icon = Icons.Outlined.Shield,
                    checked = backupTypes.deviceProtectedData,
                    shapes = ListItemDefaults.segmentedShapes(index = 2 + indexOffset, count = toggleCount)
                ) {
                    onBackupTypesChange(backupTypes.copy(deviceProtectedData = it))
                }
                val canToggleNoBackup = available(AccessItem.Data) && (backupTypes.data || backupTypes.deviceProtectedData)
                BackupTypeToggle(
                    label = stringResource(R.string.backup_type_no_backup_data),
                    description = stringResource(R.string.backup_type_no_backup_data_desc),
                    enabled = canToggleNoBackup,
                    icon = Icons.Outlined.FolderSpecial,
                    checked = backupTypes.noBackupData && (backupTypes.data || backupTypes.deviceProtectedData),
                    shapes = ListItemDefaults.segmentedShapes(index = 3 + indexOffset, count = toggleCount)
                ) {
                    onBackupTypesChange(backupTypes.copy(noBackupData = it))
                }
                BackupTypeToggle(
                    label = stringResource(R.string.backup_type_external_data),
                    description = stringResource(R.string.backup_type_external_data_desc),
                    enabled = available(AccessItem.ExternalData),
                    icon = Icons.Outlined.SdCard,
                    checked = backupTypes.externalData,
                    shapes = ListItemDefaults.segmentedShapes(index = 4 + indexOffset, count = toggleCount)
                ) {
                    onBackupTypesChange(backupTypes.copy(externalData = it))
                }
                ObbTypeToggle(
                    checked = backupTypes.obb,
                    available = available(AccessItem.Obb),
                    shapes = ListItemDefaults.segmentedShapes(index = 5 + indexOffset, count = toggleCount)
                ) {
                    onBackupTypesChange(backupTypes.copy(obb = it))
                }
                BackupTypeToggle(
                    label = stringResource(R.string.backup_type_media_data),
                    description = stringResource(R.string.backup_type_media_data_desc),
                    enabled = available(AccessItem.Media),
                    icon = Icons.Outlined.PermMedia,
                    checked = backupTypes.media,
                    shapes = ListItemDefaults.segmentedShapes(index = 6 + indexOffset, count = toggleCount)
                ) {
                    onBackupTypesChange(backupTypes.copy(media = it))
                }
                BackupTypeToggle(
                    label = stringResource(R.string.backup_type_permissions),
                    description = stringResource(R.string.backup_type_permissions_desc),
                    enabled = available(AccessItem.Permissions),
                    icon = Icons.Outlined.Key,
                    checked = backupTypes.permissions,
                    shapes = ListItemDefaults.segmentedShapes(index = 7 + indexOffset, count = toggleCount)
                ) {
                    onBackupTypesChange(backupTypes.copy(permissions = it))
                }
                BackupTypeToggle(
                    label = stringResource(R.string.backup_type_special_access),
                    description = stringResource(R.string.backup_type_special_access_desc),
                    enabled = available(AccessItem.SpecialAccess),
                    icon = Icons.Outlined.AdminPanelSettings,
                    checked = backupTypes.specialAccess,
                    shapes = ListItemDefaults.segmentedShapes(index = 8 + indexOffset, count = toggleCount)
                ) {
                    onBackupTypesChange(backupTypes.copy(specialAccess = it))
                }
                BackupTypeToggle(
                    label = stringResource(R.string.backup_type_accessibility),
                    description = stringResource(R.string.backup_type_accessibility_desc),
                    enabled = available(AccessItem.Accessibility),
                    icon = Icons.Outlined.AccessibilityNew,
                    checked = backupTypes.accessibility,
                    shapes = ListItemDefaults.segmentedShapes(index = 9 + indexOffset, count = toggleCount)
                ) {
                    onBackupTypesChange(backupTypes.copy(accessibility = it))
                }
                BackupTypeToggle(
                    label = stringResource(R.string.backup_type_network_policy),
                    description = stringResource(R.string.backup_type_network_policy_desc),
                    enabled = available(AccessItem.NetworkPolicy),
                    icon = Icons.Outlined.DataUsage,
                    checked = backupTypes.networkPolicy,
                    shapes = ListItemDefaults.segmentedShapes(index = 10 + indexOffset, count = toggleCount)
                ) {
                    onBackupTypesChange(backupTypes.copy(networkPolicy = it))
                }
                if (!isSystemApp) {
                    BackupTypeToggle(
                        label = stringResource(R.string.backup_type_ssaid),
                        description = stringResource(R.string.backup_type_ssaid_desc),
                        enabled = available(AccessItem.Ssaid),
                        icon = Icons.Outlined.Fingerprint,
                        checked = backupTypes.ssaid,
                        shapes = ListItemDefaults.segmentedShapes(index = 11 + indexOffset, count = toggleCount)
                    ) {
                        onBackupTypesChange(backupTypes.copy(ssaid = it))
                    }
                    BackupTypeToggle(
                        label = stringResource(R.string.backup_type_software_keys),
                        description = stringResource(
                            if (available(AccessItem.SoftwareKeys)) R.string.backup_type_software_keys_desc else R.string.softkeystore_module_required
                        ),
                        enabled = available(AccessItem.SoftwareKeys),
                        icon = Icons.Outlined.VpnKey,
                        checked = backupTypes.softwareKeys,
                        shapes = ListItemDefaults.segmentedShapes(index = 12 + indexOffset, count = toggleCount)
                    ) {
                        onBackupTypesChange(backupTypes.copy(softwareKeys = it))
                    }
                }
            }

            if (onAddExclusion != null) {
                var menuExpandedForUri by remember { mutableStateOf<String?>(null) }
                Spacer(modifier = Modifier.height(16.dp))
                ExpressiveSectionHeader(title = stringResource(R.string.backup_app_exclusions_title))
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(bottom = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.backup_app_exclusions_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (appExclusions.isNotEmpty() && onRemoveExclusion != null) {
                        Text(
                            text = stringResource(R.string.custom_directories_long_press_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (appExclusions.isNotEmpty()) {
                    ExpressiveCardGroup {
                        appExclusions.forEachIndexed { index, excludedDir ->
                            key(excludedDir.uri) {
                                val displayPath = io.github.hddq.restoid.util.StorageUtils.resolveCustomDirectoryPath(excludedDir.uri)
                                    ?: excludedDir.uri
                                val itemTitle = displayPath.substringAfterLast('/').ifEmpty { displayPath }
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    SegmentedListItem(
                                        onClick = { onToggleExclusion?.invoke(excludedDir.uri) },
                                        onLongClick = if (onRemoveExclusion != null) {
                                            { menuExpandedForUri = excludedDir.uri }
                                        } else {
                                            null
                                        },
                                        shapes = ListItemDefaults.segmentedShapes(index = index, count = appExclusions.size),
                                        verticalAlignment = Alignment.CenterVertically,
                                        colors = expressiveListItemColors(),
                                        leadingContent = {
                                            Icon(
                                                imageVector = Icons.Outlined.FolderOff,
                                                contentDescription = null,
                                                tint = if (excludedDir.isSelected) {
                                                    MaterialTheme.colorScheme.error
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        },
                                        supportingContent = {
                                            Text(
                                                text = displayPath,
                                                maxLines = 1,
                                                overflow = TextOverflow.StartEllipsis,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        },
                                        trailingContent = {
                                            Switch(
                                                checked = excludedDir.isSelected,
                                                onCheckedChange = { onToggleExclusion?.invoke(excludedDir.uri) },
                                                thumbContent = if (excludedDir.isSelected) {
                                                    {
                                                        Icon(
                                                            imageVector = Icons.Filled.Check,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(SwitchDefaults.IconSize)
                                                        )
                                                    }
                                                } else {
                                                    null
                                                }
                                            )
                                        },
                                        content = {
                                            Text(
                                                text = itemTitle,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )

                                    if (onRemoveExclusion != null) {
                                        DropdownMenu(
                                            expanded = menuExpandedForUri == excludedDir.uri,
                                            onDismissRequest = { menuExpandedForUri = null }
                                        ) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = stringResource(R.string.action_delete),
                                                        color = MaterialTheme.colorScheme.error
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Delete,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error
                                                    )
                                                },
                                                onClick = {
                                                    menuExpandedForUri = null
                                                    onRemoveExclusion(excludedDir.uri)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
                FilledTonalButton(
                    onClick = onAddExclusion,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.action_add_excluded_directory))
                }
            }
        }
    }
}
