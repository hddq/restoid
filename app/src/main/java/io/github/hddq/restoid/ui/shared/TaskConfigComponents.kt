@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.shared

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.ManageSearch
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.LocalAppBarActions
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.ForgetDryRunResult
import io.github.hddq.restoid.data.Softkeystore
import io.github.hddq.restoid.data.RestrictedSettingsManager
import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.ui.components.AppSearchBar
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.ui.components.ExpressiveInfoFooter
import io.github.hddq.restoid.ui.components.ForgetGuideBottomSheet
import io.github.hddq.restoid.ui.home.SnapshotWithMetadata
import io.github.hddq.restoid.ui.screens.SnapshotItem
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.model.BackupTagRules
import io.github.hddq.restoid.model.CalendarInfo
import io.github.hddq.restoid.model.ContactAccountInfo
import io.github.hddq.restoid.work.AccessItem
import io.github.hddq.restoid.work.AccessOp
import io.github.hddq.restoid.work.AccessSnapshot
import io.github.hddq.restoid.work.isAvailable
import io.github.hddq.restoid.work.ExclusionConflict
import io.github.hddq.restoid.ui.components.BackupTagPickerSheet
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveCallout
import io.github.hddq.restoid.ui.components.ExpressiveLabel
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.PullToRefreshBox
import io.github.hddq.restoid.ui.components.SoftkeystoreIdentityInfoSheet
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import coil.compose.AsyncImage
import kotlin.math.roundToInt

/**
 * Backup or restore of the softkeystore identity, which opens backed-up software keys. Needs the module;
 * [inSnapshot] is false on restore when the snapshot has no identity.
 */
@Composable
fun SoftkeystoreIdentityTaskRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shapes: ListItemShapes,
    inSnapshot: Boolean = true
) {
    val moduleAvailable by Softkeystore.available.collectAsStateWithLifecycle()
    var showInfoSheet by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { Softkeystore.refresh() }
    }
    TaskRow(
        title = stringResource(R.string.run_tasks_softkeystore_identity),
        subtitle = stringResource(
            when {
                !inSnapshot -> R.string.device_data_not_in_snapshot
                !moduleAvailable -> R.string.softkeystore_module_required
                else -> R.string.run_tasks_softkeystore_identity_subtitle
            }
        ),
        icon = Icons.Outlined.Key,
        checked = checked && inSnapshot,
        onCheckedChange = onCheckedChange,
        onNavigate = if (inSnapshot) ({ showInfoSheet = true }) else null,
        enabled = inSnapshot,
        switchEnabled = inSnapshot && (moduleAvailable || checked),
        shapes = shapes
    )
    if (showInfoSheet && inSnapshot) {
        SoftkeystoreIdentityInfoSheet(onDismissRequest = { showInfoSheet = false })
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TaskRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onNavigate: (() -> Unit)? = null,
    enabled: Boolean = true,
    switchEnabled: Boolean = enabled,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
    subtitleContent: (@Composable () -> Unit)? = null
) {
    val rowClick = onNavigate ?: { onCheckedChange(!checked) }

    SegmentedListItem(
        onClick = rowClick,
        shapes = shapes,
        modifier = modifier,
        enabled = enabled,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = icon?.let {
            {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    tint = if (checked && switchEnabled) MaterialTheme.colorScheme.primary else LocalContentColor.current
                )
            }
        },
        supportingContent = when {
            subtitleContent != null -> subtitleContent
            subtitle != null -> {
                {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            else -> null
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onNavigate != null) {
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
                                if (enabled) {
                                    MaterialTheme.colorScheme.outlineVariant
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f)
                                }
                            )
                    )
                    Spacer(Modifier.width(16.dp))
                }
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    enabled = switchEnabled,
                    thumbContent = if (checked) {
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
            }
        },
        content = { Text(text = title) }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PolicySlider(
    label: String,
    value: Int,
    range: IntRange,
    icon: ImageVector? = null,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
    modifier: Modifier = Modifier,
    onValueChange: (Int) -> Unit
) {
    val isDiscrete = (range.last - range.first) <= 30
    val steps = if (isDiscrete) (range.last - range.first - 1).coerceAtLeast(0) else 0
    val valueRange = range.first.toFloat()..range.last.toFloat()
    val sliderState = key(steps, valueRange) {
        rememberSliderState(
            value = value.toFloat(),
            steps = steps,
            trackRange = valueRange
        )
    }
    LaunchedEffect(sliderState, value) {
        val targetValue = value.toFloat().coerceIn(valueRange)
        if (sliderState.value != targetValue) {
            sliderState.value = targetValue
        }
    }

    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        colors = expressiveListItemColors()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    if (icon != null) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (value > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 12.dp)
                        )
                    }
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                }
                Text(
                    text = value.toString(),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                state = sliderState,
                onValueChange = { newValue ->
                    val rounded = newValue.roundToInt().coerceIn(range)
                    sliderState.value = rounded.toFloat()
                    onValueChange(rounded)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackupTypeToggle(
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
                            modifier = Modifier.size(SwitchDefaults.IconSize)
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
fun SelectAllListItem(
    isChecked: Boolean,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    onToggle: () -> Unit,
    iconSize: Dp = 48.dp,
    iconPadding: Dp = 8.dp,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
    modifier: Modifier = Modifier
) {
    SegmentedListItem(
        onClick = onClick ?: onToggle,
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                imageVector = Icons.Outlined.SelectAll,
                contentDescription = null,
                modifier = Modifier
                    .size(iconSize)
                    .padding(iconPadding),
                tint = MaterialTheme.colorScheme.primary
            )
        },
        supportingContent = subtitle?.let {
            {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onClick != null) {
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
                }
                Switch(
                    checked = isChecked,
                    onCheckedChange = { onToggle() },
                    thumbContent = if (isChecked) {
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
            }
        },
        content = {
            Text(
                text = stringResource(R.string.toggle_all),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.primary
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppListItem(
    app: AppInfo,
    subtitle: String? = null,
    showKeystoreWarning: Boolean = false,
    showSoftwareKeys: Boolean = false,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
    modifier: Modifier = Modifier
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            AsyncImage(
                model = app.icon,
                contentDescription = app.name,
                modifier = Modifier.size(48.dp)
            )
        },
        supportingContent = subtitle?.let {
            {
                Text(
                    text = it,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall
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
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
                Spacer(Modifier.width(16.dp))
                Switch(
                    checked = app.isSelected,
                    onCheckedChange = { onToggle() },
                    thumbContent = if (app.isSelected) {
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
            }
        },
        content = {
            AppNameText(name = app.name, showKeystoreWarning = showKeystoreWarning, showSoftwareKeys = showSoftwareKeys)
        }
    )
}

/**
 * App name, followed by a warning icon when the app's data may be encrypted with Android Keystore keys, or a key
 * icon when its keys are software keys (softkeystore module) that are backed up with it.
 */
@Composable
fun AppNameText(
    name: String,
    showKeystoreWarning: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showSoftwareKeys: Boolean = false
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (showKeystoreWarning) {
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = stringResource(R.string.app_has_keystore_keys),
                tint = MaterialTheme.colorScheme.error.copy(alpha = if (enabled) 1f else 0.38f),
                modifier = Modifier.size(18.dp)
            )
        }
        if (showSoftwareKeys && !showKeystoreWarning) {
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Outlined.VpnKey,
                contentDescription = stringResource(R.string.app_has_software_keys),
                tint = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else 0.38f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun appDataRoots(
    packageName: String,
    userId: Int,
    context: android.content.Context
): List<io.github.hddq.restoid.util.StorageVolumeItem> = listOf(
    io.github.hddq.restoid.util.StorageVolumeItem(
        path = "/data/user/$userId/$packageName",
        name = context.getString(R.string.backup_type_data),
        isPrimary = false
    ),
    io.github.hddq.restoid.util.StorageVolumeItem(
        path = "/data/user_de/$userId/$packageName",
        name = context.getString(R.string.backup_type_device_protected_data),
        isPrimary = false
    ),
    io.github.hddq.restoid.util.StorageVolumeItem(
        path = "/storage/emulated/$userId/Android/data/$packageName",
        name = context.getString(R.string.backup_type_external_data),
        isPrimary = false
    ),
    io.github.hddq.restoid.util.StorageVolumeItem(
        path = "/storage/emulated/$userId/Android/obb/$packageName",
        name = context.getString(R.string.backup_type_obb_data),
        isPrimary = false
    ),
    io.github.hddq.restoid.util.StorageVolumeItem(
        path = "/storage/emulated/$userId/Android/media/$packageName",
        name = context.getString(R.string.backup_type_media_data),
        isPrimary = false
    )
)

/**
 * OBB row for backup and restore. Without root, OBB access comes from "Install unknown apps", which only
 * takes effect after Restoid restarts, so returning from that setting with access granted asks for a restart.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ObbTypeToggle(
    checked: Boolean,
    available: Boolean,
    shapes: ListItemShapes,
    onCheckedChange: (Boolean) -> Unit
) {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
        BackupTypeToggle(
            label = stringResource(R.string.backup_type_obb_data),
            description = stringResource(
                if (available) R.string.backup_type_obb_data_desc else R.string.permission_reason_all_files_access
            ),
            enabled = available,
            icon = Icons.Outlined.Inventory2,
            checked = checked,
            shapes = shapes,
            onCheckedChange = onCheckedChange
        )
        return
    }
    val context = LocalContext.current
    val needsAccess = !available
    var canInstall by remember { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }
    var showRestartDialog by rememberSaveable { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        val granted = context.packageManager.canRequestPackageInstalls()
        if (needsAccess && granted && !canInstall) showRestartDialog = true
        canInstall = granted
        onPauseOrDispose {}
    }
    BackupTypeToggle(
        label = stringResource(R.string.backup_type_obb_data),
        description = when {
            !needsAccess -> stringResource(R.string.backup_type_obb_data_desc)
            canInstall -> stringResource(R.string.obb_install_access_restart_required)
            else -> stringResource(R.string.obb_install_access_required)
        },
        icon = Icons.Outlined.Inventory2,
        checked = checked,
        shapes = shapes
    ) {
        if (it && needsAccess) {
            if (canInstall) {
                showRestartDialog = true
            } else {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                )
            }
        }
        onCheckedChange(it)
    }
    if (showRestartDialog) {
        val operationState by (context.applicationContext as io.github.hddq.restoid.RestoidApplication)
            .operationRuntimeRepository.state.collectAsStateWithLifecycle()
        AlertDialog(
            onDismissRequest = { showRestartDialog = false },
            title = { Text(stringResource(R.string.obb_restart_dialog_title)) },
            text = {
                Text(
                    stringResource(
                        if (operationState.isRunning) R.string.obb_restart_dialog_busy else R.string.obb_restart_dialog_message
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = { restartApp(context) },
                    enabled = !operationState.isRunning,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.obb_restart_dialog_restart))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestartDialog = false }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.obb_restart_dialog_later))
                }
            }
        )
    }
}

private fun restartApp(context: android.content.Context) {
    val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    context.startActivity(Intent.makeRestartActivityTask(launchIntent.component))
    Runtime.getRuntime().exit(0)
}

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

private data class BulkBackupTypesSheetScope(
    val targetPackageNames: Set<String>?
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackupConfigScreen(
    isLoadingApps: Boolean,
    apps: List<AppInfo>,
    appBackupTypes: Map<String, BackupTypes>,
    backupTypes: BackupTypes,
    onRefreshApps: () -> Unit,
    onToggleAllApps: (Set<String>?) -> Unit,
    onToggleAppSelection: (String) -> Unit,
    onSetSelectedAppsBackupTypes: (BackupTypes, Set<String>?) -> Unit,
    onSetAppBackupTypes: (String, BackupTypes) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    selectAllApps: Boolean = false,
    onSetSelectAllApps: (Boolean) -> Unit = {},
    appExcludedPaths: Map<String, List<io.github.hddq.restoid.model.CustomDirectory>> = emptyMap(),
    onAddAppExcludedPath: (String, String) -> Unit = { _, _ -> },
    onToggleAppExcludedPath: (String, String) -> Unit = { _, _ -> },
    onRemoveAppExcludedPath: (String, String) -> Unit = { _, _ -> },
    appFilter: BackupAppFilter = BackupAppFilter(),
    onToggleSelectionFilter: (BackupSelectionFilter) -> Unit = {},
    onToggleCustomSettingsOnly: () -> Unit = {},
    hasRoot: Boolean = true,
    hasShizuku: Boolean = false,
    isSystemAppsMode: Boolean = false,
    showAllSystemPackages: Boolean = false,
    onToggleShowAllSystemPackages: () -> Unit = {}
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var selectedAppPackageName by remember { mutableStateOf<String?>(null) }
    var excludePickerApp by remember { mutableStateOf<AppInfo?>(null) }
    var bulkBackupTypesSheetScope by remember { mutableStateOf<BulkBackupTypesSheetScope?>(null) }
    val searchState = rememberTextFieldState()
    val searchQuery = searchState.text.toString()
    val isSearching = searchQuery.isNotBlank()
    val isFiltering = appFilter.isActive
    val context = LocalContext.current
    val currentUserId = remember { io.github.hddq.restoid.util.DeviceUtils.currentUserId() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshApps()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val filteredByAppFilter = remember(apps, appFilter, appBackupTypes, backupTypes, appExcludedPaths) {
        filterBackupApps(
            apps = apps,
            filter = appFilter,
            appBackupTypes = appBackupTypes,
            defaultBackupTypes = backupTypes,
            appExcludedPaths = appExcludedPaths
        )
    }
    val displayedApps = remember(filteredByAppFilter, searchQuery) {
        filterAppsByQuery(filteredByAppFilter, searchQuery)
    }
    val isAllSelected = remember(displayedApps) {
        displayedApps.isNotEmpty() && displayedApps.all { it.isSelected }
    }
    val canBulkEditBackupTypes = remember(isFiltering, displayedApps) {
        !isFiltering || displayedApps.any { it.isSelected }
    }
    val showKeystoreWarning = remember(apps, appBackupTypes, backupTypes) {
        apps.any {
            it.isSelected && (appBackupTypes[it.packageName] ?: backupTypes).let { types ->
                it.keystoreWarning(types.includesKeystoreData(), types.softwareKeys)
            }
        }
    }
    val activeFilterPackageNames = remember(isFiltering, displayedApps) {
        if (isFiltering) displayedApps.mapTo(mutableSetOf()) { it.packageName } else null
    }
    val selectAllSubtitle = remember(displayedApps, appBackupTypes, backupTypes, context, canBulkEditBackupTypes) {
        if (canBulkEditBackupTypes) {
            buildSelectedBackupTypesSummary(displayedApps, appBackupTypes, backupTypes, context)
        } else {
            null
        }
    }
    val defaultBackupTypesSummary = remember(backupTypes, context) {
        buildBackupTypesSummary(backupTypes, context)
    }
    val showSearchBar = !isLoadingApps && apps.isNotEmpty()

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
            ActiveBackupFilterChipsRow(
                filter = appFilter,
                onRemoveSelectionFilter = { appFilter.selection?.let(onToggleSelectionFilter) },
                onRemoveCustomSettingsOnly = {
                    if (appFilter.customSettingsOnly) onToggleCustomSettingsOnly()
                },
                showAllSystemPackages = isSystemAppsMode && showAllSystemPackages,
                onRemoveShowAllSystemPackages = onToggleShowAllSystemPackages
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = 24.dp + contentPadding.calculateBottomPadding(),
                top = if (showSearchBar) 4.dp else 8.dp
            ),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            if (isLoadingApps) {
                item(key = "loading", contentType = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LoadingIndicator()
                    }
                }
            } else if ((isSearching || isFiltering) && displayedApps.isEmpty()) {
                item(key = "search_empty", contentType = "search_empty") {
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
                val totalRows = displayedApps.size + indexOffset
                if (!isSearching) {
                    if (isSystemAppsMode) {
                        item(key = "system_apps_warning", contentType = "system_apps_warning") {
                            SystemAppsWarningCard()
                        }
                    }
                    item(key = "keystore_warning", contentType = "keystore_warning") {
                        KeystoreWarningCard(visible = showKeystoreWarning)
                    }
                    if (!isSystemAppsMode) {
                        item(key = "include_new_apps", contentType = "include_new_apps") {
                            TaskRow(
                                title = stringResource(R.string.backup_include_new_apps_title),
                                subtitle = stringResource(R.string.backup_include_new_apps_subtitle),
                                icon = Icons.Outlined.InstallMobile,
                                checked = selectAllApps,
                                onCheckedChange = onSetSelectAllApps,
                                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                                modifier = Modifier.padding(bottom = 14.dp)
                            )
                        }
                    }
                    item(key = "header", contentType = "header") {
                        ExpressiveSectionHeader(
                            title = stringResource(
                                if (isSystemAppsMode) R.string.run_tasks_system_apps else R.string.apps_title
                            )
                        )
                    }
                    item(key = "select_all", contentType = "select_all") {
                        SelectAllListItem(
                            isChecked = isAllSelected,
                            subtitle = selectAllSubtitle,
                            onClick = if (canBulkEditBackupTypes) {
                                {
                                    bulkBackupTypesSheetScope = BulkBackupTypesSheetScope(
                                        targetPackageNames = if (isFiltering) {
                                            displayedApps.filter { it.isSelected }.mapTo(mutableSetOf()) { it.packageName }
                                        } else {
                                            null
                                        }
                                    )
                                }
                            } else {
                                null
                            },
                            onToggle = { onToggleAllApps(activeFilterPackageNames) },
                            shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalRows)
                        )
                    }
                }
                itemsIndexed(
                    items = displayedApps,
                    key = { _, app -> app.packageName },
                    contentType = { _, _ -> "app_item" }
                ) { index, app ->
                    val currentAppBackupTypes = appBackupTypes[app.packageName] ?: backupTypes
                    val baseSubtitle = if (currentAppBackupTypes == backupTypes) {
                        defaultBackupTypesSummary
                    } else {
                        remember(currentAppBackupTypes, context) {
                            buildBackupTypesSummary(currentAppBackupTypes, context)
                        }
                    }
                    val activeAppExclusionsCount = appExcludedPaths[app.packageName].orEmpty().count { it.isSelected }
                    val itemSubtitle = if (activeAppExclusionsCount > 0) {
                        "$baseSubtitle · ${context.getString(R.string.backup_app_excluded_count, activeAppExclusionsCount)}"
                    } else {
                        baseSubtitle
                    }
                    AppListItem(
                        app = app,
                        subtitle = itemSubtitle,
                        showKeystoreWarning = app.keystoreWarning(currentAppBackupTypes.includesKeystoreData(), currentAppBackupTypes.softwareKeys),
                        showSoftwareKeys = app.softwareKeysBackedUp(currentAppBackupTypes.includesKeystoreData(), currentAppBackupTypes.softwareKeys),
                        onClick = { selectedAppPackageName = app.packageName },
                        onToggle = { onToggleAppSelection(app.packageName) },
                        shapes = ListItemDefaults.segmentedShapes(index = index + indexOffset, count = totalRows),
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }

    bulkBackupTypesSheetScope?.let { scope ->
        val sheetApps = if (scope.targetPackageNames == null) {
            apps
        } else {
            apps.filter { it.packageName in scope.targetPackageNames }
        }
        BackupTypesBottomSheet(
            title = stringResource(R.string.backup_types_for_selected_apps),
            backupTypes = selectedBulkBackupTypes(sheetApps, appBackupTypes, backupTypes),
            onBackupTypesChange = { onSetSelectedAppsBackupTypes(it, scope.targetPackageNames) },
            onDismissRequest = { bulkBackupTypesSheetScope = null },
            hasRoot = hasRoot,
            hasShizuku = hasShizuku,
            isSystemApp = isSystemAppsMode
        )
    }

    selectedAppPackageName?.let { packageName ->
        val app = apps.firstOrNull { it.packageName == packageName }
        if (app != null) {
            BackupTypesBottomSheet(
                title = app.name,
                backupTypes = appBackupTypes[packageName] ?: backupTypes,
                onBackupTypesChange = { onSetAppBackupTypes(packageName, it) },
                onDismissRequest = { selectedAppPackageName = null },
                hasRoot = hasRoot,
                hasShizuku = hasShizuku,
                isSystemApp = isSystemAppsMode,
                appExclusions = appExcludedPaths[packageName].orEmpty(),
                onAddExclusion = { excludePickerApp = app },
                onToggleExclusion = { uri -> onToggleAppExcludedPath(packageName, uri) },
                onRemoveExclusion = { uri -> onRemoveAppExcludedPath(packageName, uri) }
            )
        }
    }

    excludePickerApp?.let { app ->
        val roots = remember(app.packageName, currentUserId, context) {
            appDataRoots(app.packageName, currentUserId, context)
        }
        io.github.hddq.restoid.ui.components.FolderPickerSheet(
            allowSystemPaths = true,
            allowFiles = true,
            customRoots = roots,
            onSelectPath = { selectedPath ->
                excludePickerApp = null
                onAddAppExcludedPath(app.packageName, selectedPath)
            },
            onDismissRequest = { excludePickerApp = null }
        )
    }
}

private class LastBackupFilterRef<T>(var value: T)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActiveBackupFilterChipsRow(
    filter: BackupAppFilter,
    onRemoveSelectionFilter: () -> Unit,
    onRemoveCustomSettingsOnly: () -> Unit,
    showAllSystemPackages: Boolean = false,
    onRemoveShowAllSystemPackages: () -> Unit = {}
) {
    val motionScheme = MaterialTheme.motionScheme
    val isAnyActive = filter.isActive || showAllSystemPackages
    val lastActiveFilterRef = remember { LastBackupFilterRef(filter) }
    if (filter.isActive) {
        lastActiveFilterRef.value = filter
    }
    val displayedFilter = if (filter.isActive) filter else lastActiveFilterRef.value

    val lastSelectionFilterRef = remember { LastBackupFilterRef(displayedFilter.selection) }
    if (displayedFilter.selection != null) {
        lastSelectionFilterRef.value = displayedFilter.selection
    }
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
        visible = isAnyActive,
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
                visible = filter.selection != null,
                enter = chipEnter,
                exit = chipExit
            ) {
                lastSelectionFilter?.let { selection ->
                    ActiveBackupFilterChip(
                        label = stringResource(
                            when (selection) {
                                BackupSelectionFilter.SELECTED -> R.string.filter_selected
                                BackupSelectionFilter.NOT_SELECTED -> R.string.filter_not_selected
                            }
                        ),
                        onRemove = onRemoveSelectionFilter,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            }
            AnimatedVisibility(
                visible = filter.customSettingsOnly,
                enter = chipEnter,
                exit = chipExit
            ) {
                ActiveBackupFilterChip(
                    label = stringResource(R.string.filter_custom_settings),
                    onRemove = onRemoveCustomSettingsOnly,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            AnimatedVisibility(
                visible = showAllSystemPackages,
                enter = chipEnter,
                exit = chipExit
            ) {
                ActiveBackupFilterChip(
                    label = stringResource(R.string.filter_show_all_system_packages),
                    onRemove = onRemoveShowAllSystemPackages,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActiveBackupFilterChip(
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
fun ForgetConfigScreen(
    maintenance: io.github.hddq.restoid.model.MaintenanceConfig,
    onKeepLastChange: (Int) -> Unit,
    onKeepDailyChange: (Int) -> Unit,
    onKeepWeeklyChange: (Int) -> Unit,
    onKeepMonthlyChange: (Int) -> Unit,
    onKeepYearlyChange: (Int) -> Unit = {},
    availableHosts: List<ForgetHostOption>,
    areRepoSnapshotsLoaded: Boolean,
    isLoadingHosts: Boolean,
    hostsError: String?,
    onToggleAllHosts: () -> Unit,
    onToggleHost: (String) -> Unit,
    onAddHost: (String) -> Unit,
    onRemoveHost: (String) -> Unit,
    onRefreshHosts: () -> Unit,
    onAutoLoadHosts: () -> Unit,
    availableTags: List<BackupTag>,
    onToggleForgetTag: (String) -> Unit,
    onForgetGroupByHostChange: (Boolean) -> Unit = {},
    onForgetGroupByTagsChange: (Boolean) -> Unit = {},
    onCreateForgetTag: suspend (name: String, colorArgb: Int) -> Result<BackupTag>,
    onUpdateTagColor: suspend (name: String, colorArgb: Int) -> Result<BackupTag>,
    onDeleteTag: suspend (name: String, removeFromSnapshots: Boolean) -> Result<Unit>,
    onOpenDryRun: () -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    var showHostsSheet by rememberSaveable { mutableStateOf(false) }
    var showTagsSheet by rememberSaveable { mutableStateOf(false) }
    var showGuideSheet by rememberSaveable { mutableStateOf(false) }
    val appBarActions = LocalAppBarActions.current

    DisposableEffect(Unit) {
        appBarActions.value = {
            IconButton(onClick = { showGuideSheet = true }, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                    contentDescription = stringResource(R.string.cd_help)
                )
            }
        }
        onDispose {
            appBarActions.value = null
        }
    }

    LaunchedEffect(Unit) {
        if (!areRepoSnapshotsLoaded) {
            onAutoLoadHosts()
        }
    }

    val selectedHosts = remember(maintenance.forgetHosts) {
        normalizeForgetHosts(maintenance.forgetHosts)
    }
    val selectedHostSet = remember(selectedHosts) {
        selectedHosts.toSet()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 24.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "retention_policy_section", contentType = "retention_policy") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.forget_section_retention_policy))
                ExpressiveCardGroup {
                    PolicySlider(
                        label = stringResource(R.string.maintenance_keep_last),
                        value = maintenance.keepLast,
                        range = 0..20,
                        icon = Icons.Outlined.History,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 5),
                        onValueChange = onKeepLastChange
                    )
                    PolicySlider(
                        label = stringResource(R.string.maintenance_keep_daily),
                        value = maintenance.keepDaily,
                        range = 0..30,
                        icon = Icons.Outlined.Today,
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 5),
                        onValueChange = onKeepDailyChange
                    )
                    PolicySlider(
                        label = stringResource(R.string.maintenance_keep_weekly),
                        value = maintenance.keepWeekly,
                        range = 0..12,
                        icon = Icons.Outlined.DateRange,
                        shapes = ListItemDefaults.segmentedShapes(index = 2, count = 5),
                        onValueChange = onKeepWeeklyChange
                    )
                    PolicySlider(
                        label = stringResource(R.string.maintenance_keep_monthly),
                        value = maintenance.keepMonthly,
                        range = 0..24,
                        icon = Icons.Outlined.CalendarMonth,
                        shapes = ListItemDefaults.segmentedShapes(index = 3, count = 5),
                        onValueChange = onKeepMonthlyChange
                    )
                    PolicySlider(
                        label = stringResource(R.string.maintenance_keep_yearly),
                        value = maintenance.keepYearly,
                        range = 0..10,
                        icon = Icons.Outlined.Event,
                        shapes = ListItemDefaults.segmentedShapes(index = 4, count = 5),
                        onValueChange = onKeepYearlyChange
                    )
                }
            }
        }

        item(key = "hosts_mode_section", contentType = "hosts_mode") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.forget_section_hosts))

                val isEmptySelection = !maintenance.forgetAllHosts && selectedHosts.isEmpty()
                val containerColor by animateColorAsState(
                    targetValue = if (isEmptySelection) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    label = "ForgetHostsPickerContainerColor"
                )
                val contentColor by animateColorAsState(
                    targetValue = if (isEmptySelection) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    label = "ForgetHostsPickerContentColor"
                )
                val secondaryColor by animateColorAsState(
                    targetValue = if (isEmptySelection) {
                        MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    label = "ForgetHostsPickerSecondaryColor"
                )
                val pickerSubtitle = when {
                    maintenance.forgetAllHosts -> stringResource(R.string.forget_hosts_all_title)
                    isEmptySelection -> stringResource(R.string.forget_hosts_empty_warning)
                    else -> selectedHosts.joinToString(", ")
                }

                SegmentedListItem(
                    onClick = { showHostsSheet = true },
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                    verticalAlignment = Alignment.CenterVertically,
                    colors = expressiveListItemColors(
                        containerColor = containerColor,
                        contentColor = contentColor,
                        supportingContentColor = secondaryColor,
                        trailingContentColor = secondaryColor
                    ),
                    modifier = Modifier.animateContentSize(
                        animationSpec = tween(220, easing = FastOutSlowInEasing)
                    ),
                    leadingContent = {
                        Icon(
                            imageVector = if (isEmptySelection) Icons.Outlined.WarningAmber else Icons.Outlined.Dns,
                            contentDescription = null,
                            tint = if (isEmptySelection) contentColor else MaterialTheme.colorScheme.primary
                        )
                    },
                    supportingContent = {
                        Text(
                            text = pickerSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!isEmptySelection && !maintenance.forgetAllHosts) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ) {
                                    Text(text = selectedHosts.size.toString())
                                }
                                Spacer(Modifier.width(8.dp))
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = null
                            )
                        }
                    },
                    content = { Text(text = stringResource(R.string.forget_hosts_picker_title)) }
                )
            }
        }

        item(key = "tags_filter_section", contentType = "tags_filter") {
            val selectedTags = remember(maintenance.forgetTags) {
                BackupTagRules.sanitizeBackupTags(maintenance.forgetTags)
            }
            val tagsSubtitle = if (selectedTags.isEmpty()) {
                stringResource(R.string.forget_tags_all)
            } else {
                selectedTags.joinToString(", ")
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.run_tasks_tags))
                SegmentedListItem(
                    onClick = { showTagsSheet = true },
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                    verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Label,
                            contentDescription = null,
                            tint = if (selectedTags.isNotEmpty()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    },
                    supportingContent = {
                        Text(
                            text = tagsSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (selectedTags.isNotEmpty()) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ) {
                                    Text(text = selectedTags.size.toString())
                                }
                                Spacer(Modifier.width(8.dp))
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = null
                            )
                        }
                    },
                    content = { Text(text = stringResource(R.string.forget_tags_picker_title)) }
                )
            }
        }

        item(key = "grouping_section", contentType = "grouping") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.forget_section_grouping))
                ExpressiveCardGroup {
                    SegmentedListItem(
                        onClick = { onForgetGroupByHostChange(!maintenance.forgetGroupByHost) },
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
                        verticalAlignment = Alignment.CenterVertically,
                        colors = expressiveListItemColors(),
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Outlined.Dns,
                                contentDescription = null,
                                tint = if (maintenance.forgetGroupByHost) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        },
                        supportingContent = {
                            Text(
                                text = stringResource(R.string.forget_group_by_host_desc),
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = maintenance.forgetGroupByHost,
                                onCheckedChange = onForgetGroupByHostChange,
                                thumbContent = if (maintenance.forgetGroupByHost) {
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
                        content = { Text(text = stringResource(R.string.forget_group_by_host_title)) }
                    )
                    SegmentedListItem(
                        onClick = { onForgetGroupByTagsChange(!maintenance.forgetGroupByTags) },
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
                        verticalAlignment = Alignment.CenterVertically,
                        colors = expressiveListItemColors(),
                        leadingContent = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Label,
                                contentDescription = null,
                                tint = if (maintenance.forgetGroupByTags) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        },
                        supportingContent = {
                            Text(
                                text = stringResource(R.string.forget_group_by_tags_desc),
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = maintenance.forgetGroupByTags,
                                onCheckedChange = onForgetGroupByTagsChange,
                                thumbContent = if (maintenance.forgetGroupByTags) {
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
                        content = { Text(text = stringResource(R.string.forget_group_by_tags_title)) }
                    )
                }
            }
        }

        item(key = "dry_run_action", contentType = "dry_run_action") {
            FilledTonalButton(
                onClick = onOpenDryRun,
                modifier = Modifier.fillMaxWidth(),
                shapes = ButtonDefaults.shapes()
            ) {
                Icon(
                    imageVector = Icons.Outlined.Visibility,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.forget_dry_run_action))
            }
        }
    }

    if (showHostsSheet) {
        ForgetHostsBottomSheet(
            availableHosts = availableHosts,
            selectedHostSet = selectedHostSet,
            selectedCount = selectedHosts.size,
            forgetAllHosts = maintenance.forgetAllHosts,
            areRepoSnapshotsLoaded = areRepoSnapshotsLoaded,
            isLoadingHosts = isLoadingHosts,
            hostsError = hostsError,
            onToggleAllHosts = onToggleAllHosts,
            onToggleHost = onToggleHost,
            onAddHost = onAddHost,
            onRemoveHost = onRemoveHost,
            onRefreshHosts = onRefreshHosts,
            onDismissRequest = { showHostsSheet = false }
        )
    }

    if (showTagsSheet) {
        BackupTagPickerSheet(
            availableTags = availableTags,
            selectedTags = maintenance.forgetTags,
            onToggleTag = onToggleForgetTag,
            onCreateTag = onCreateForgetTag,
            onUpdateTagColor = onUpdateTagColor,
            onDeleteTag = onDeleteTag,
            onDismissRequest = { showTagsSheet = false },
            title = stringResource(R.string.forget_tags_picker_title)
        )
    }

    if (showGuideSheet) {
        ForgetGuideBottomSheet(
            onDismissRequest = { showGuideSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ForgetDryRunScreen(
    isRunning: Boolean,
    result: ForgetDryRunResult?,
    error: String?,
    snapshotsWithMetadata: List<SnapshotWithMetadata>,
    appInfoMap: Map<String, List<AppInfo>>,
    repoTagsByName: Map<String, BackupTag>,
    onRunDryRun: () -> Unit,
    onSnapshotClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    LaunchedEffect(Unit) {
        if (!isRunning && result == null && error == null) {
            onRunDryRun()
        }
    }

    val isRefreshing = isRunning && result != null
    val snapshotsById = remember(snapshotsWithMetadata) {
        snapshotsWithMetadata.associateBy { it.snapshotInfo.id }
    }
    val snapshotsByShortId = remember(snapshotsWithMetadata) {
        snapshotsWithMetadata.associateBy { it.snapshotInfo.id.take(8) }
    }
    val preparedGroups = remember(result) {
        result?.groups.orEmpty().map { group ->
            val userTags = BackupTagRules.filterUserTags(group.tags)
            val orderedRows = buildList(group.remove.size + group.keep.size) {
                group.remove.forEach { add(Triple(it, true, parseSnapshotTimeInstant(it.time) ?: java.time.Instant.MIN)) }
                group.keep.forEach { add(Triple(it, false, parseSnapshotTimeInstant(it.time) ?: java.time.Instant.MIN)) }
            }.sortedByDescending { it.third }.map { it.first to it.second }
            Triple(group, userTags, orderedRows)
        }
    }
    val fallbackColorArgb = MaterialTheme.colorScheme.outline.toArgb()

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxIconsPossible = remember(maxWidth) {
            val contentWidth = (maxWidth - 64.dp).coerceAtLeast(32.dp)
            val iconSize = 32.dp
            val spacing = 8.dp
            ((contentWidth + spacing) / (iconSize + spacing)).toInt().coerceAtLeast(1)
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                if (!isRunning) {
                    onRunDryRun()
                }
            },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 8.dp,
                    end = 16.dp,
                    bottom = 24.dp + contentPadding.calculateBottomPadding()
                )
            ) {
                when {
                    isRunning && result == null -> {
                        item(key = "dry_run_loading", contentType = "dry_run_loading") {
                            Box(
                                modifier = Modifier.fillParentMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    LoadingIndicator()
                                    Text(
                                        text = stringResource(R.string.forget_dry_run_running),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    error != null -> {
                        item(key = "dry_run_error", contentType = "dry_run_error") {
                            Column(
                                modifier = Modifier
                                    .fillParentMaxWidth()
                                    .padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ExpressiveCallout(
                                    icon = Icons.Outlined.WarningAmber,
                                    headline = error,
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                                FilledTonalButton(
                                    onClick = onRunDryRun,
                                    modifier = Modifier.fillMaxWidth(),
                                    shapes = ButtonDefaults.shapes()
                                ) {
                                    Text(stringResource(R.string.action_retry))
                                }
                            }
                        }
                    }

                    result == null || result.groups.isEmpty() -> {
                        item(key = "dry_run_empty", contentType = "dry_run_empty") {
                            Box(
                                modifier = Modifier.fillParentMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                ExpressiveEmptyState(
                                    icon = Icons.Outlined.History,
                                    title = stringResource(R.string.forget_dry_run_empty)
                                )
                            }
                        }
                    }

                    else -> {
                        item(key = "dry_run_summary", contentType = "dry_run_summary") {
                            val summaryText = if (result.totalRemove == 0) {
                                stringResource(R.string.forget_dry_run_no_removals, result.totalKeep)
                            } else {
                                stringResource(R.string.forget_dry_run_summary, result.totalKeep, result.totalRemove)
                            }
                            Text(
                                text = summaryText,
                                style = MaterialTheme.typography.bodyMediumEmphasized,
                                color = if (result.totalRemove > 0) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(bottom = 12.dp)
                            )
                        }

                        preparedGroups.forEachIndexed { groupIdx, (group, userTags, orderedRows) ->
                            item(key = "group_header_$groupIdx", contentType = "dry_run_header") {
                                val groupTitle = when {
                                    group.host.isNotBlank() && userTags.isNotEmpty() ->
                                        "${group.host} · ${userTags.joinToString(", ")}"
                                    group.host.isNotBlank() -> group.host
                                    userTags.isNotEmpty() -> userTags.joinToString(", ")
                                    group.tags.isNotEmpty() -> stringResource(R.string.forget_dry_run_group_untagged)
                                    else -> stringResource(R.string.forget_dry_run_group_all)
                                }
                                ExpressiveSectionHeader(
                                    title = groupTitle,
                                    modifier = if (groupIdx > 0) Modifier.padding(top = 12.dp) else Modifier
                                )
                            }

                            itemsIndexed(
                                items = orderedRows,
                                key = { idx, (snapshot, isRemove) ->
                                    "group_${groupIdx}_${if (isRemove) "rm" else "keep"}_${snapshot.id}_$idx"
                                },
                                contentType = { _, _ -> "dry_run_snapshot" }
                            ) { idx, (snapshot, isRemove) ->
                                val matched = snapshotsById[snapshot.id] ?: snapshotsByShortId[snapshot.shortId]
                                val effectiveSnapshotWithMetadata = matched ?: SnapshotWithMetadata(
                                    snapshotInfo = SnapshotInfo(
                                        id = snapshot.id,
                                        time = snapshot.time,
                                        paths = emptyList(),
                                        tags = snapshot.tags,
                                        hostname = snapshot.hostname ?: group.host.takeIf { it.isNotBlank() }
                                    ),
                                    metadata = null
                                )
                                val userTagColors = remember(
                                    effectiveSnapshotWithMetadata.snapshotInfo.tags,
                                    repoTagsByName,
                                    fallbackColorArgb
                                ) {
                                    BackupTagRules.filterUserTags(effectiveSnapshotWithMetadata.snapshotInfo.tags).map { tagName ->
                                        repoTagsByName[tagName]?.colorArgb ?: fallbackColorArgb
                                    }
                                }
                                val containerColor = if (isRemove) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                }
                                val contentColor = if (isRemove) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                                val secondaryColor = if (isRemove) {
                                    MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }

                                SnapshotItem(
                                    snapshotWithMetadata = effectiveSnapshotWithMetadata,
                                    apps = matched?.let { appInfoMap[it.snapshotInfo.id] },
                                    tagColors = userTagColors,
                                    maxIconsPossible = maxIconsPossible,
                                    onClick = { onSnapshotClick(matched?.snapshotInfo?.id ?: snapshot.id) },
                                    shapes = ListItemDefaults.segmentedShapes(index = idx, count = orderedRows.size),
                                    colors = expressiveListItemColors(
                                        containerColor = containerColor,
                                        contentColor = contentColor,
                                        supportingContentColor = secondaryColor
                                    ),
                                    modifier = Modifier
                                        .animateItem()
                                        .padding(bottom = if (idx < orderedRows.size - 1) ListItemDefaults.SegmentedGap else 0.dp),
                                    showMetadataStatusWhenMissing = matched != null,
                                    secondaryContentColor = secondaryColor,
                                    statusContent = {
                                        ForgetDryRunStatusRow(
                                            isRemove = isRemove,
                                            keepReasons = snapshot.keepReasons
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun parseSnapshotTimeInstant(time: String): java.time.Instant? =
    runCatching { java.time.OffsetDateTime.parse(time).toInstant() }.getOrNull()

internal fun formatForgetKeepReason(reason: String): String {
    val cleaned = reason.trim().removeSuffix(" snapshot").trim()
    if (cleaned.isEmpty()) return ""
    return cleaned.replaceFirstChar { it.uppercase() }
}

@Composable
private fun ForgetDryRunStatusRow(
    isRemove: Boolean,
    keepReasons: List<String>
) {
    val formattedReasons = remember(keepReasons) {
        keepReasons.mapNotNull { formatForgetKeepReason(it).takeIf(String::isNotEmpty) }.distinct()
    }
    val statusText = when {
        isRemove -> stringResource(R.string.forget_dry_run_status_remove)
        formattedReasons.isNotEmpty() -> stringResource(
            R.string.forget_dry_run_status_keep_with_reasons,
            formattedReasons.joinToString(", ")
        )
        else -> stringResource(R.string.forget_dry_run_status_keep)
    }
    val statusColor = if (isRemove) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.primary
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = if (isRemove) Icons.Outlined.DeleteOutline else Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint = statusColor,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelMedium,
            color = statusColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ForgetHostsBottomSheet(
    availableHosts: List<ForgetHostOption>,
    selectedHostSet: Set<String>,
    selectedCount: Int,
    forgetAllHosts: Boolean,
    areRepoSnapshotsLoaded: Boolean,
    isLoadingHosts: Boolean,
    hostsError: String?,
    onToggleAllHosts: () -> Unit,
    onToggleHost: (String) -> Unit,
    onAddHost: (String) -> Unit,
    onRemoveHost: (String) -> Unit,
    onRefreshHosts: () -> Unit,
    onDismissRequest: () -> Unit
) {
    var showAddHostDialog by rememberSaveable { mutableStateOf(false) }
    var customHostInput by rememberSaveable { mutableStateOf("") }

    val isAllSelected = forgetAllHosts ||
        (availableHosts.isNotEmpty() && availableHosts.all { it.hostname in selectedHostSet })

    val selectionSubtitle = when {
        forgetAllHosts -> stringResource(R.string.forget_hosts_all_title)
        selectedCount == 0 -> stringResource(R.string.forget_hosts_subtitle_none)
        selectedCount == 1 -> stringResource(R.string.forget_hosts_subtitle_single, selectedHostSet.first())
        else -> pluralStringResource(R.plurals.forget_hosts_subtitle_count, selectedCount, selectedCount)
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = Modifier.statusBarsPadding(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = {
            WindowInsets.safeDrawing
                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                .union(WindowInsets(bottom = 12.dp))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
                )
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.forget_hosts_sheet_title),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = selectionSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            customHostInput = ""
                            showAddHostDialog = true
                        },
                        shapes = IconButtonDefaults.shapes()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = stringResource(R.string.forget_hosts_action_add),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onRefreshHosts,
                        enabled = !isLoadingHosts,
                        shapes = IconButtonDefaults.shapes()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.forget_hosts_action_refresh),
                            tint = if (isLoadingHosts) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            AnimatedVisibility(
                visible = hostsError != null && !isLoadingHosts,
                enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(200))
            ) {
                Column {
                    Spacer(Modifier.height(12.dp))
                    ExpressiveCallout(
                        icon = Icons.Outlined.WarningAmber,
                        headline = hostsError.orEmpty(),
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }

            AnimatedVisibility(
                visible = !isLoadingHosts && hostsError == null && !areRepoSnapshotsLoaded,
                enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(200))
            ) {
                Column {
                    Spacer(Modifier.height(12.dp))
                    ExpressiveCallout(
                        icon = Icons.Outlined.Info,
                        headline = stringResource(R.string.forget_hosts_not_loaded_hint),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                when {
                    isLoadingHosts -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                LoadingIndicator()
                                Text(
                                    text = stringResource(R.string.forget_hosts_loading),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    availableHosts.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.forget_hosts_sheet_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }

                    else -> {
                        val totalRows = availableHosts.size + 1
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
                        ) {
                            item(key = "toggle_all_hosts") {
                                ForgetToggleAllHostsRow(
                                    checked = isAllSelected,
                                    onToggle = onToggleAllHosts,
                                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalRows)
                                )
                            }
                            itemsIndexed(
                                items = availableHosts,
                                key = { _, option -> "host_${option.hostname}" }
                            ) { index, hostOption ->
                                ForgetHostItemRow(
                                    option = hostOption,
                                    selected = forgetAllHosts || hostOption.hostname in selectedHostSet,
                                    onToggle = { onToggleHost(hostOption.hostname) },
                                    onRemove = { onRemoveHost(hostOption.hostname) },
                                    shapes = ListItemDefaults.segmentedShapes(index = index + 1, count = totalRows),
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddHostDialog) {
        val sanitizedInput = normalizeCustomForgetHostname(customHostInput)
        AlertDialog(
            onDismissRequest = { showAddHostDialog = false },
            title = { Text(stringResource(R.string.forget_hosts_dialog_add_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.forget_hosts_dialog_add_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = customHostInput,
                        onValueChange = { customHostInput = it },
                        label = { Text(stringResource(R.string.forget_hosts_dialog_add_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = sanitizedInput.isNotEmpty(),
                    onClick = {
                        onAddHost(sanitizedInput)
                        showAddHostDialog = false
                        customHostInput = ""
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.forget_hosts_dialog_add_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddHostDialog = false }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ForgetToggleAllHostsRow(
    checked: Boolean,
    onToggle: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier
) {
    SegmentedListItem(
        onClick = onToggle,
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                imageVector = Icons.Outlined.SelectAll,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        supportingContent = {
            Text(
                text = stringResource(R.string.forget_hosts_toggle_all_subtitle),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = { onToggle() },
                thumbContent = if (checked) {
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
                text = stringResource(R.string.forget_hosts_toggle_all_title),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.primary
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ForgetHostItemRow(
    option: ForgetHostOption,
    selected: Boolean,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier
) {
    val subtitle = when {
        option.snapshotCount != null -> pluralStringResource(
            R.plurals.forget_host_snapshot_count,
            option.snapshotCount,
            option.snapshotCount
        )
        option.isRemovable -> stringResource(R.string.forget_hosts_manual_entry)
        else -> null
    }

    SegmentedListItem(
        onClick = onToggle,
        shapes = shapes,
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                imageVector = if (option.isCurrentDevice) Icons.Outlined.Smartphone else Icons.Outlined.Dns,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        supportingContent = subtitle?.let {
            {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (option.isRemovable) {
                    IconButton(onClick = onRemove, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.cd_remove_host)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Switch(
                    checked = selected,
                    onCheckedChange = { onToggle() },
                    thumbContent = if (selected) {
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
            }
        },
        content = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = option.hostname,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (option.isCurrentDevice) {
                    ExpressiveLabel(
                        text = stringResource(R.string.forget_hosts_this_device),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CheckConfigScreen(
    maintenance: io.github.hddq.restoid.model.MaintenanceConfig,
    onReadDataChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 24.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        )
    ) {
        item {
            TaskRow(
                title = stringResource(R.string.maintenance_read_all_data),
                subtitle = stringResource(R.string.run_tasks_check_read_all_data_description),
                icon = Icons.AutoMirrored.Outlined.ManageSearch,
                checked = maintenance.readData,
                onCheckedChange = onReadDataChange,
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
            )
        }
    }
}

fun buildSystemAppsBackupSubtitle(
    editor: TaskConfigEditorState,
    context: android.content.Context
): String {
    val selectedPackages = editor.effectiveSelectedSystemPackageNames()
    val defaultTypes = editor.systemAppsBackupTypes.forSystemApp()
    var firstType: BackupTypes? = null
    var isMixed = false
    for (pkg in selectedPackages) {
        val type = (editor.systemAppBackupTypes[pkg] ?: defaultTypes).forSystemApp()
        if (firstType == null) {
            firstType = type
        } else if (firstType != type) {
            isMixed = true
            break
        }
    }
    val typesSummary = if (isMixed) {
        context.getString(R.string.backup_types_mixed)
    } else {
        buildBackupTypesSummary(firstType ?: defaultTypes, context)
    }
    return context.getString(
        R.string.run_tasks_backup_subtitle,
        selectedPackages.size,
        typesSummary
    )
}

fun buildBackupSubtitle(
    apps: List<AppInfo>,
    appBackupTypes: Map<String, BackupTypes>,
    defaultBackupTypes: BackupTypes,
    context: android.content.Context,
    selectAllApps: Boolean = false,
    excludedCount: Int = 0
): String {
    val typesSummary = buildSelectedBackupTypesSummary(apps, appBackupTypes, defaultBackupTypes, context)
    if (apps.isEmpty() && selectAllApps) {
        val appsLabel = if (excludedCount == 0) {
            context.getString(R.string.preset_summary_all_apps)
        } else {
            context.resources.getQuantityString(
                R.plurals.preset_summary_all_apps_except_count,
                excludedCount,
                excludedCount
            )
        }
        return context.getString(R.string.run_tasks_backup_subtitle_all_apps, appsLabel, typesSummary)
    }
    val selectedCount = apps.count { it.isSelected }
    return context.getString(
        R.string.run_tasks_backup_subtitle,
        selectedCount,
        typesSummary
    )
}

fun buildBackupTypesSummary(backupTypes: BackupTypes, context: android.content.Context): String {
    val types = buildList {
        if (backupTypes.apk) add(context.getString(R.string.backup_type_apk))
        if (backupTypes.data) add(context.getString(R.string.backup_type_data))
        if (backupTypes.deviceProtectedData) add(context.getString(R.string.backup_type_device_protected_data))
        if (backupTypes.noBackupData && (backupTypes.data || backupTypes.deviceProtectedData)) {
            add(context.getString(R.string.backup_type_no_backup_data))
        }
        if (backupTypes.externalData) add(context.getString(R.string.backup_type_external_data))
        if (backupTypes.obb) add(context.getString(R.string.backup_type_obb_data))
        if (backupTypes.media) add(context.getString(R.string.backup_type_media_data))
        if (backupTypes.permissions) add(context.getString(R.string.backup_type_permissions))
        if (backupTypes.specialAccess) add(context.getString(R.string.backup_type_special_access))
        if (backupTypes.accessibility) add(context.getString(R.string.backup_type_accessibility))
        if (backupTypes.networkPolicy) add(context.getString(R.string.backup_type_network_policy))
        if (backupTypes.ssaid) add(context.getString(R.string.backup_type_ssaid))
        if (backupTypes.softwareKeys) add(context.getString(R.string.backup_type_software_keys))
    }.joinToString(", ")

    return types.ifBlank { context.getString(R.string.backup_types_none) }
}

fun buildSelectedBackupTypesSummary(
    apps: List<AppInfo>,
    appBackupTypes: Map<String, BackupTypes>,
    defaultBackupTypes: BackupTypes,
    context: android.content.Context
): String {
    var firstType: BackupTypes? = null
    for (app in apps) {
        if (!app.isSelected) continue
        val type = appBackupTypes[app.packageName] ?: defaultBackupTypes
        if (firstType == null) {
            firstType = type
        } else if (firstType != type) {
            return context.getString(R.string.backup_types_mixed)
        }
    }
    return buildBackupTypesSummary(firstType ?: defaultBackupTypes, context)
}

fun selectedBulkBackupTypes(
    apps: List<AppInfo>,
    appBackupTypes: Map<String, BackupTypes>,
    defaultBackupTypes: BackupTypes
): BackupTypes {
    return apps
        .firstOrNull { it.isSelected }
        ?.let { appBackupTypes[it.packageName] ?: defaultBackupTypes }
        ?: defaultBackupTypes
}

fun buildForgetSubtitle(config: io.github.hddq.restoid.model.MaintenanceConfig, context: android.content.Context): String {
    val policyText = context.getString(
        R.string.run_tasks_forget_subtitle,
        config.keepLast,
        config.keepDaily,
        config.keepWeekly,
        config.keepMonthly,
        config.keepYearly
    )
    val parts = mutableListOf(policyText)
    if (!config.forgetAllHosts) {
        val selectedHosts = normalizeForgetHosts(config.forgetHosts)
        val hostsText = when (selectedHosts.size) {
            0 -> context.getString(R.string.forget_hosts_subtitle_none)
            1 -> context.getString(R.string.forget_hosts_subtitle_single, selectedHosts.first())
            else -> context.resources.getQuantityString(
                R.plurals.forget_hosts_subtitle_count,
                selectedHosts.size,
                selectedHosts.size
            )
        }
        parts.add(hostsText)
    }
    val selectedTags = BackupTagRules.sanitizeBackupTags(config.forgetTags)
    if (selectedTags.isNotEmpty()) {
        val tagsText = if (selectedTags.size == 1) {
            selectedTags.first()
        } else {
            context.resources.getQuantityString(
                R.plurals.forget_tags_subtitle_count,
                selectedTags.size,
                selectedTags.size
            )
        }
        parts.add(tagsText)
    }
    return parts.joinToString(" · ")
}

fun buildCheckSubtitle(config: io.github.hddq.restoid.model.MaintenanceConfig, context: android.content.Context): String {
    return if (config.readData) {
        context.getString(R.string.maintenance_read_all_data)
    } else {
        context.getString(R.string.run_tasks_check_metadata_only)
    }
}

fun buildCustomDirectoriesSubtitle(directories: List<io.github.hddq.restoid.model.CustomDirectory>, context: android.content.Context): String {
    val selectedCount = directories.count { it.isSelected }
    return if (selectedCount == 0) {
        context.getString(io.github.hddq.restoid.R.string.run_tasks_custom_directories_subtitle_none)
    } else {
        context.resources.getQuantityString(
            io.github.hddq.restoid.R.plurals.run_tasks_custom_directories_subtitle_count,
            selectedCount,
            selectedCount
        )
    }
}

fun buildCustomDirectoriesSubtitle(
    directories: List<io.github.hddq.restoid.model.CustomDirectory>,
    excludedDirectories: List<io.github.hddq.restoid.model.CustomDirectory>,
    context: android.content.Context
): String {
    val selectedCount = directories.count { it.isSelected }
    val excludedCount = excludedDirectories.count { it.isSelected }
    return when {
        selectedCount == 0 && excludedCount > 0 -> {
            context.getString(io.github.hddq.restoid.R.string.run_tasks_custom_directories_subtitle_exclusions_only, excludedCount)
        }
        selectedCount == 0 -> {
            context.getString(io.github.hddq.restoid.R.string.run_tasks_custom_directories_subtitle_none)
        }
        excludedCount > 0 -> {
            context.resources.getQuantityString(
                io.github.hddq.restoid.R.plurals.run_tasks_custom_directories_subtitle_with_exclusions,
                selectedCount,
                selectedCount,
                excludedCount
            )
        }
        else -> {
            context.resources.getQuantityString(
                io.github.hddq.restoid.R.plurals.run_tasks_custom_directories_subtitle_count,
                selectedCount,
                selectedCount
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CustomDirectoriesConfigScreen(
    customDirectories: List<io.github.hddq.restoid.model.CustomDirectory>,
    onAddDirectory: (String) -> Unit,
    onToggleDirectory: (String) -> Unit,
    onRemoveDirectory: (String) -> Unit = {},
    excludedDirectories: List<io.github.hddq.restoid.model.CustomDirectory> = emptyList(),
    onAddExcludedDirectory: (String) -> Unit = {},
    onToggleExcludedDirectory: (String) -> Unit = {},
    onRemoveExcludedDirectory: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    var showFolderPicker by remember { mutableStateOf(false) }
    var showExcludePicker by remember { mutableStateOf(false) }
    var excludePickerInitialPath by remember { mutableStateOf<String?>(null) }
    var menuExpandedForUri by remember { mutableStateOf<String?>(null) }
    var menuExpandedForExcludedUri by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 24.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "include_section") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(
                    title = stringResource(R.string.custom_directories_section_include)
                )

                if (customDirectories.isNotEmpty()) {
                    ExpressiveCardGroup {
                        customDirectories.forEachIndexed { index, customDir ->
                            key(customDir.uri) {
                                val resolvedPath = remember(customDir.uri) {
                                    io.github.hddq.restoid.util.StorageUtils.resolveCustomDirectoryPath(customDir.uri)
                                }
                                val displayPath = remember(customDir.uri, resolvedPath) {
                                    resolvedPath ?: runCatching {
                                        android.net.Uri.parse(customDir.uri).lastPathSegment
                                    }.getOrNull() ?: customDir.uri
                                }

                                val isDirectory by produceState(
                                    initialValue = true,
                                    key1 = customDir.uri
                                ) {
                                    value = withContext(Dispatchers.IO) {
                                        io.github.hddq.restoid.util.StorageUtils.isDirectoryPath(customDir.uri)
                                    }
                                }

                                Box(modifier = Modifier.fillMaxWidth()) {
                                    SegmentedListItem(
                                        onClick = { onToggleDirectory(customDir.uri) },
                                        onLongClick = { menuExpandedForUri = customDir.uri },
                                        shapes = ListItemDefaults.segmentedShapes(index = index, count = customDirectories.size),
                                        verticalAlignment = Alignment.CenterVertically,
                                        colors = expressiveListItemColors(),
                                        leadingContent = {
                                            Icon(
                                                imageVector = if (isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                                                contentDescription = null,
                                                tint = if (customDir.isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        supportingContent = {
                                            Text(
                                                text = displayPath,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        },
                                        trailingContent = {
                                            Switch(
                                                checked = customDir.isSelected,
                                                onCheckedChange = { onToggleDirectory(customDir.uri) },
                                                thumbContent = if (customDir.isSelected) {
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
                                            val title = displayPath.substringAfterLast("/")
                                            Text(
                                                text = title.ifEmpty { displayPath },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )

                                    DropdownMenu(
                                        expanded = menuExpandedForUri == customDir.uri,
                                        onDismissRequest = { menuExpandedForUri = null }
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(text = stringResource(R.string.action_exclude_subfolder))
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.FolderOff,
                                                    contentDescription = null
                                                )
                                            },
                                            onClick = {
                                                menuExpandedForUri = null
                                                excludePickerInitialPath = resolvedPath ?: customDir.uri
                                                showExcludePicker = true
                                            }
                                        )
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
                                                onRemoveDirectory(customDir.uri)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                FilledTonalButton(
                    onClick = { showFolderPicker = true },
                    shapes = ButtonDefaults.shapes(),
                    modifier = if (customDirectories.isNotEmpty()) Modifier.padding(top = 12.dp) else Modifier
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.action_add_directory))
                }
            }
        }

        item(key = "exclude_section") {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(
                    title = stringResource(R.string.custom_directories_section_exclude)
                )

                if (excludedDirectories.isNotEmpty()) {
                    ExpressiveCardGroup {
                        excludedDirectories.forEachIndexed { index, excludedDir ->
                            key(excludedDir.uri) {
                                val resolvedPath = remember(excludedDir.uri) {
                                    io.github.hddq.restoid.util.StorageUtils.resolveCustomDirectoryPath(excludedDir.uri)
                                }
                                val displayPath = remember(excludedDir.uri, resolvedPath) {
                                    resolvedPath ?: runCatching {
                                        android.net.Uri.parse(excludedDir.uri).lastPathSegment
                                    }.getOrNull() ?: excludedDir.uri
                                }

                                val isDirectory by produceState(
                                    initialValue = true,
                                    key1 = excludedDir.uri
                                ) {
                                    value = withContext(Dispatchers.IO) {
                                        io.github.hddq.restoid.util.StorageUtils.isDirectoryPath(excludedDir.uri)
                                    }
                                }

                                Box(modifier = Modifier.fillMaxWidth()) {
                                    SegmentedListItem(
                                        onClick = { onToggleExcludedDirectory(excludedDir.uri) },
                                        onLongClick = { menuExpandedForExcludedUri = excludedDir.uri },
                                        shapes = ListItemDefaults.segmentedShapes(index = index, count = excludedDirectories.size),
                                        verticalAlignment = Alignment.CenterVertically,
                                        colors = expressiveListItemColors(),
                                        leadingContent = {
                                            Icon(
                                                imageVector = if (isDirectory) Icons.Outlined.FolderOff else Icons.Outlined.Description,
                                                contentDescription = null,
                                                tint = if (excludedDir.isSelected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        supportingContent = {
                                            Text(
                                                text = displayPath,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        },
                                        trailingContent = {
                                            Switch(
                                                checked = excludedDir.isSelected,
                                                onCheckedChange = { onToggleExcludedDirectory(excludedDir.uri) },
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
                                            val title = displayPath.substringAfterLast("/")
                                            Text(
                                                text = title.ifEmpty { displayPath },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )

                                    DropdownMenu(
                                        expanded = menuExpandedForExcludedUri == excludedDir.uri,
                                        onDismissRequest = { menuExpandedForExcludedUri = null }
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
                                                menuExpandedForExcludedUri = null
                                                onRemoveExcludedDirectory(excludedDir.uri)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                FilledTonalButton(
                    onClick = {
                        excludePickerInitialPath = customDirectories.firstOrNull()?.let {
                            io.github.hddq.restoid.util.StorageUtils.resolveCustomDirectoryPath(it.uri)
                        }
                        showExcludePicker = true
                    },
                    shapes = ButtonDefaults.shapes(),
                    modifier = if (excludedDirectories.isNotEmpty()) Modifier.padding(top = 12.dp) else Modifier
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.action_add_excluded_directory))
                }

                if (customDirectories.isNotEmpty() || excludedDirectories.isNotEmpty()) {
                    ExpressiveInfoFooter(
                        text = stringResource(R.string.custom_directories_long_press_hint)
                    )
                }
            }
        }
    }

    if (showFolderPicker) {
        io.github.hddq.restoid.ui.components.FolderPickerSheet(
            allowSystemPaths = true,
            allowFiles = true,
            onSelectPath = { selectedPath ->
                showFolderPicker = false
                onAddDirectory(selectedPath)
            },
            onDismissRequest = { showFolderPicker = false }
        )
    }

    if (showExcludePicker) {
        io.github.hddq.restoid.ui.components.FolderPickerSheet(
            initialPath = excludePickerInitialPath,
            allowSystemPaths = true,
            allowFiles = true,
            onSelectPath = { selectedPath ->
                showExcludePicker = false
                onAddExcludedDirectory(selectedPath)
            },
            onDismissRequest = { showExcludePicker = false }
        )
    }
}

@Composable
fun ExclusionConflictWarningCard(
    conflicts: List<ExclusionConflict>,
    modifier: Modifier = Modifier
) {
    var lastNonEmptyConflicts by remember { mutableStateOf(conflicts) }
    if (conflicts.isNotEmpty()) {
        lastNonEmptyConflicts = conflicts
    }

    AnimatedVisibility(
        visible = conflicts.isNotEmpty(),
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier
    ) {
        val displayConflicts = lastNonEmptyConflicts
        var expanded by remember { mutableStateOf(false) }
        val maxInitial = 3
        val hasMore = displayConflicts.size > maxInitial
        val visibleConflicts = if (expanded || !hasMore) displayConflicts else displayConflicts.take(maxInitial)

        ExpressiveCallout(
            icon = Icons.Outlined.WarningAmber,
            headline = stringResource(R.string.warning_exclusion_conflict_header),
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier
                .padding(bottom = 16.dp)
                .animateContentSize()
                .then(
                    if (hasMore) {
                        Modifier.clickable { expanded = !expanded }
                    } else {
                        Modifier
                    }
                )
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                visibleConflicts.forEach { conflict ->
                    val appName = conflict.app.name.ifBlank { conflict.app.packageName }
                    Text(
                        text = buildAnnotatedString {
                            append("• ")
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                append(appName)
                            }
                            append(" — ")
                            append(conflict.conflictingPath)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f)
                    )
                }
                if (hasMore) {
                    Text(
                        text = if (!expanded) {
                            stringResource(R.string.warning_exclusion_conflict_show_more, displayConflicts.size - maxInitial)
                        } else {
                            stringResource(R.string.warning_exclusion_conflict_show_less)
                        },
                        style = MaterialTheme.typography.labelMediumEmphasized,
                        modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SystemAppsWarningCard(
    modifier: Modifier = Modifier
) {
    ExpressiveCallout(
        icon = Icons.Outlined.WarningAmber,
        headline = stringResource(R.string.warning_system_apps_header),
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = modifier.padding(bottom = 16.dp)
    ) {
        Text(
            text = stringResource(R.string.warning_system_apps_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
        )
    }
}

@Composable
fun KeystoreWarningCard(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    val motionScheme = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(motionScheme.fastEffectsSpec()) + expandVertically(motionScheme.defaultSpatialSpec()),
        exit = fadeOut(motionScheme.fastEffectsSpec()) + shrinkVertically(motionScheme.defaultSpatialSpec()),
        modifier = modifier
    ) {
        ExpressiveCallout(
            icon = Icons.Outlined.WarningAmber,
            headline = stringResource(R.string.warning_keystore_header),
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(bottom = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.warning_keystore_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f)
            )
            Text(
                text = stringResource(R.string.warning_keystore_software_keys),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f),
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
fun rememberPermissionsState(
    vararg permissions: String,
    onGranted: () -> Unit = {},
    onDenied: () -> Unit = {}
): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    fun checkAll() = permissions.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    var granted by remember { mutableStateOf(checkAll()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = checkAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        granted = checkAll()
        if (granted) onGranted() else onDenied()
    }

    val restrictedSettingsGate = rememberRestrictedSettingsGate()
    return granted to {
        val toRequest = arrayOf(*permissions)
        restrictedSettingsGate(toRequest) { launcher.launch(toRequest) }
    }
}

/**
 * Wraps a permission request that includes READ_SMS. When Android blocks it because the app was
 * sideloaded, allows restricted settings through Root/Shizuku. Otherwise requests normally so
 * Android shows its "Restricted setting" dialog (which unlocks "Allow restricted settings" in
 * App info), and if READ_SMS is still denied afterwards explains how to allow it manually.
 */
@Composable
fun rememberRestrictedSettingsGate(): (permissions: Array<String>, request: (gateHandlesDenial: Boolean) -> Unit) -> Unit {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { RestrictedSettingsManager(context.applicationContext) }
    var dialogRequest by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    var awaitingReturn by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    var checkAfterRequest by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                checkAfterRequest?.let { request ->
                    checkAfterRequest = null
                    val smsGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
                        PackageManager.PERMISSION_GRANTED
                    if (!smsGranted) dialogRequest = request
                }
                val request = awaitingReturn ?: return@LifecycleEventObserver
                awaitingReturn = null
                request(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    dialogRequest?.let { request ->
        AlertDialog(
            onDismissRequest = { dialogRequest = null },
            title = { Text(stringResource(R.string.restricted_settings_dialog_title)) },
            text = { Text(stringResource(R.string.restricted_settings_dialog_message)) },
            confirmButton = {
                TextButton(onClick = {
                    dialogRequest = null
                    awaitingReturn = request
                    context.startActivity(
                        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    )
                }) { Text(stringResource(R.string.restricted_settings_dialog_open_app_info)) }
            },
            dismissButton = {
                TextButton(onClick = { dialogRequest = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    return { permissions, request ->
        if (Manifest.permission.READ_SMS !in permissions || !manager.isRestrictedInstall()) {
            request(false)
        } else {
            scope.launch {
                val gateHandlesDenial = !manager.allowWithPrivilegedAccess()
                if (gateHandlesDenial) checkAfterRequest = request
                request(gateHandlesDenial)
            }
        }
    }
}

@Composable
fun rememberPermissionsMap(
    vararg permissions: String,
    onResult: (Map<String, Boolean>) -> Unit = {}
): Pair<Map<String, Boolean>, (Array<String>) -> Unit> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    fun checkAll(): Map<String, Boolean> = permissions.associateWith {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    var statuses by remember { mutableStateOf(checkAll()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                statuses = checkAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val updated = checkAll()
        statuses = updated
        onResult(updated)
    }

    val restrictedSettingsGate = rememberRestrictedSettingsGate()
    return statuses to { toRequest ->
        if (toRequest.isNotEmpty()) {
            restrictedSettingsGate(toRequest) { launcher.launch(toRequest) }
        } else {
            val updated = checkAll()
            statuses = updated
            onResult(updated)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MissingPermissionsDialog(
    blockedItems: List<SkippedTaskItem>,
    canRunWithoutSkipped: Boolean,
    onDismiss: () -> Unit,
    onConfirmSkipAndRun: () -> Unit,
    confirmLabel: String = stringResource(R.string.action_skip_and_run)
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_missing_permissions_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(
                        if (canRunWithoutSkipped) {
                            R.string.dialog_missing_permissions_skip_message
                        } else {
                            R.string.dialog_missing_permissions_blocked_message
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    blockedItems.forEach { item ->
                        Text(
                            text = stringResource(
                                R.string.dialog_missing_permissions_item_format,
                                item.itemLabel,
                                item.reason
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (canRunWithoutSkipped) {
                TextButton(
                    onClick = onConfirmSkipAndRun,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(confirmLabel)
                }
            } else {
                TextButton(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_ok))
                }
            }
        },
        dismissButton = if (canRunWithoutSkipped) {
            {
                TextButton(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        } else {
            null
        }
    )
}

fun buildDeviceDataSubtitle(
    contactsEnabled: Boolean,
    callLogsEnabled: Boolean,
    messagesEnabled: Boolean = false,
    calendarEnabled: Boolean = false,
    healthConnectEnabled: Boolean = false,
    androidSettingsEnabled: Boolean = false,
    wifiNetworksEnabled: Boolean = false,
    wallpaperEnabled: Boolean = false,
    deviceDataBackupEnabled: Boolean,
    hasReadContactsPermission: Boolean,
    hasReadCallLogPermission: Boolean,
    hasReadSmsPermission: Boolean = true,
    hasReadCalendarPermission: Boolean = true,
    hasRoot: Boolean = true,
    hasShizuku: Boolean = false,
    hasWallpaperAccess: Boolean = true,
    context: android.content.Context
): String {
    if (!contactsEnabled &&
        !callLogsEnabled &&
        !messagesEnabled &&
        !calendarEnabled &&
        !healthConnectEnabled &&
        !androidSettingsEnabled &&
        !wifiNetworksEnabled &&
        !wallpaperEnabled
    ) {
        return context.getString(R.string.device_data_none_selected)
    }
    if (deviceDataBackupEnabled) {
        val hasPrivilegedAccess = hasRoot || hasShizuku
        val isHealthConnectSupportedSdk = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedSdk()
        val isHealthConnectSupportedEnv = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedEnvironment()
        val isAndroidSettingsSupportedSdk = io.github.hddq.restoid.data.AndroidSettingsBackupRepository.isSupportedSdk()
        val missingContacts = contactsEnabled && !hasReadContactsPermission
        val missingCallLogs = callLogsEnabled && !hasReadCallLogPermission
        val missingMessages = messagesEnabled && !hasReadSmsPermission
        val missingCalendar = calendarEnabled && !hasReadCalendarPermission
        val missingHealthConnectSdk = healthConnectEnabled && !isHealthConnectSupportedSdk
        val missingHealthConnectPrimaryUser = healthConnectEnabled && isHealthConnectSupportedSdk && !isHealthConnectSupportedEnv
        val missingAndroidSettingsSdk = androidSettingsEnabled && !isAndroidSettingsSupportedSdk
        val missingPrivileged = (
            (androidSettingsEnabled && isAndroidSettingsSupportedSdk) ||
                wifiNetworksEnabled ||
                (healthConnectEnabled && isHealthConnectSupportedEnv)
            ) && !hasPrivilegedAccess
        val missingWallpaper = wallpaperEnabled && !hasWallpaperAccess
        val missingCount = listOf(
            missingContacts,
            missingCallLogs,
            missingMessages,
            missingCalendar,
            missingHealthConnectSdk,
            missingHealthConnectPrimaryUser,
            missingAndroidSettingsSdk,
            missingPrivileged,
            missingWallpaper
        ).count { it }
        when {
            missingCount > 1 -> return context.getString(R.string.device_data_permissions_required)
            missingContacts -> return context.getString(R.string.device_data_contacts_permission_required)
            missingCallLogs -> return context.getString(R.string.device_data_call_logs_permission_required)
            missingMessages -> return context.getString(R.string.device_data_sms_permission_required)
            missingCalendar -> return context.getString(R.string.device_data_calendar_permission_required)
            missingHealthConnectSdk -> return context.getString(R.string.device_data_health_connect_android_16_required)
            missingHealthConnectPrimaryUser -> return context.getString(R.string.device_data_health_connect_primary_user_required)
            missingAndroidSettingsSdk -> return context.getString(R.string.device_data_android_settings_android_11_required)
            missingPrivileged -> return context.getString(R.string.device_data_privileged_access_required)
            missingWallpaper -> return context.getString(R.string.permission_reason_all_files_access)
        }
    }
    return buildList {
        if (contactsEnabled) add(context.getString(R.string.device_data_contacts))
        if (callLogsEnabled) add(context.getString(R.string.device_data_call_logs))
        if (messagesEnabled) add(context.getString(R.string.device_data_messages))
        if (calendarEnabled) add(context.getString(R.string.device_data_calendar))
        if (healthConnectEnabled) add(context.getString(R.string.device_data_health_connect))
        if (androidSettingsEnabled) add(context.getString(R.string.device_data_android_settings))
        if (wifiNetworksEnabled) add(context.getString(R.string.device_data_wifi_networks))
        if (wallpaperEnabled) add(context.getString(R.string.device_data_wallpaper))
    }.joinToString(", ")
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DeviceDataConfigScreen(
    contactsEnabled: Boolean,
    selectAllContactAccounts: Boolean = true,
    selectedContactAccountKeys: Set<String> = emptySet(),
    availableContactAccounts: List<ContactAccountInfo> = emptyList(),
    isLoadingContactAccounts: Boolean = false,
    callLogsEnabled: Boolean,
    messagesEnabled: Boolean = false,
    includeMms: Boolean = true,
    calendarEnabled: Boolean = false,
    selectAllCalendars: Boolean = true,
    selectedCalendarKeys: Set<String> = emptySet(),
    availableCalendars: List<CalendarInfo> = emptyList(),
    isLoadingCalendars: Boolean = false,
    healthConnectEnabled: Boolean = false,
    androidSettingsEnabled: Boolean = false,
    wifiNetworksEnabled: Boolean = false,
    wallpaperEnabled: Boolean = false,
    hasRoot: Boolean = false,
    hasShizuku: Boolean = false,
    onContactsEnabledChange: (Boolean) -> Unit,
    onToggleAllContactAccounts: () -> Unit = {},
    onToggleContactAccount: (String) -> Unit = {},
    onRefreshContactAccounts: () -> Unit = {},
    onCallLogsEnabledChange: (Boolean) -> Unit,
    onMessagesEnabledChange: (Boolean) -> Unit = {},
    onIncludeMmsChange: (Boolean) -> Unit = {},
    onCalendarEnabledChange: (Boolean) -> Unit = {},
    onToggleAllCalendars: () -> Unit = {},
    onToggleCalendar: (String) -> Unit = {},
    onRefreshCalendars: () -> Unit = {},
    onHealthConnectEnabledChange: (Boolean) -> Unit = {},
    onAndroidSettingsEnabledChange: (Boolean) -> Unit = {},
    onWifiNetworksEnabledChange: (Boolean) -> Unit = {},
    onWallpaperEnabledChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val (hasReadPermission, requestReadPermission) = rememberPermissionsState(
        Manifest.permission.READ_CONTACTS,
        onGranted = {
            onContactsEnabledChange(true)
            onRefreshContactAccounts()
        }
    )
    val (hasReadCallLogPermission, requestReadCallLogPermission) = rememberPermissionsState(
        Manifest.permission.READ_CALL_LOG,
        onGranted = { onCallLogsEnabledChange(true) }
    )
    val (hasReadSmsPermission, requestReadSmsPermission) = rememberPermissionsState(
        Manifest.permission.READ_SMS,
        onGranted = { onMessagesEnabledChange(true) }
    )
    val (hasReadCalendarPermission, requestReadCalendarPermission) = rememberPermissionsState(
        Manifest.permission.READ_CALENDAR,
        onGranted = {
            onCalendarEnabledChange(true)
            onRefreshCalendars()
        }
    )
    var showContactsOptionsSheet by rememberSaveable { mutableStateOf(false) }
    var showMessagesOptionsSheet by rememberSaveable { mutableStateOf(false) }
    var showCalendarOptionsSheet by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val hasPrivilegedAccess = hasRoot || hasShizuku
    var hasStorageAccess by remember {
        mutableStateOf(io.github.hddq.restoid.data.StoragePermissionRepository(context).hasStoragePermission())
    }
    val storageLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(storageLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasStorageAccess = io.github.hddq.restoid.data.StoragePermissionRepository(context).hasStoragePermission()
            }
        }
        storageLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { storageLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val hasWallpaperAccess = hasRoot || hasStorageAccess

    LaunchedEffect(hasReadPermission) {
        if (hasReadPermission) {
            onRefreshContactAccounts()
        }
    }

    LaunchedEffect(hasReadCalendarPermission) {
        if (hasReadCalendarPermission) {
            onRefreshCalendars()
        }
    }

    val contactsSubtitle = when {
        contactsEnabled && !hasReadPermission -> stringResource(R.string.device_data_contacts_permission_required)
        selectAllContactAccounts -> stringResource(R.string.device_data_contacts_all_accounts)
        else -> {
            val selectedCount = if (availableContactAccounts.isNotEmpty()) {
                availableContactAccounts.count { it.selectionKey in selectedContactAccountKeys }
            } else {
                selectedContactAccountKeys.size
            }
            if (selectedCount == 0) {
                stringResource(R.string.device_data_contacts_none_selected)
            } else {
                pluralStringResource(R.plurals.device_data_contacts_accounts_selected_count, selectedCount, selectedCount)
            }
        }
    }

    val calendarSubtitle = when {
        calendarEnabled && !hasReadCalendarPermission -> stringResource(R.string.device_data_calendar_permission_required)
        selectAllCalendars -> stringResource(R.string.device_data_calendar_all)
        else -> {
            val selectedCount = if (availableCalendars.isNotEmpty()) {
                availableCalendars.count { it.selectionKey in selectedCalendarKeys }
            } else {
                selectedCalendarKeys.size
            }
            if (selectedCount == 0) {
                stringResource(R.string.device_data_calendar_none_selected)
            } else {
                pluralStringResource(R.plurals.device_data_calendars_selected_count, selectedCount, selectedCount)
            }
        }
    }

    val isAndroidSettingsSupportedSdk = io.github.hddq.restoid.data.AndroidSettingsBackupRepository.isSupportedSdk()
    val androidSettingsAvailable = hasPrivilegedAccess && isAndroidSettingsSupportedSdk
    val androidSettingsSubtitle = when {
        !isAndroidSettingsSupportedSdk -> stringResource(R.string.device_data_android_settings_android_11_required)
        !hasPrivilegedAccess -> stringResource(R.string.device_data_privileged_access_required)
        else -> null
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 24.dp + contentPadding.calculateBottomPadding(),
            top = 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "device_data_items") {
            ExpressiveCardGroup {
                TaskRow(
                    title = stringResource(R.string.device_data_contacts),
                    subtitle = contactsSubtitle,
                    icon = Icons.Outlined.Contacts,
                    checked = contactsEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasReadPermission) requestReadPermission() else onContactsEnabledChange(enabled)
                    },
                    onNavigate = {
                        if (hasReadPermission) {
                            onRefreshContactAccounts()
                        }
                        showContactsOptionsSheet = true
                    },
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_call_logs),
                    subtitle = if (callLogsEnabled && !hasReadCallLogPermission) {
                        stringResource(R.string.device_data_call_logs_permission_required)
                    } else {
                        null
                    },
                    icon = Icons.Outlined.Call,
                    checked = callLogsEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasReadCallLogPermission) requestReadCallLogPermission() else onCallLogsEnabledChange(enabled)
                    },
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_messages),
                    subtitle = when {
                        messagesEnabled && !hasReadSmsPermission -> stringResource(R.string.device_data_sms_permission_required)
                        includeMms -> stringResource(R.string.device_data_messages_include_mms_subtitle)
                        else -> stringResource(R.string.device_data_messages_sms_only_subtitle)
                    },
                    icon = Icons.Outlined.Sms,
                    checked = messagesEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasReadSmsPermission) requestReadSmsPermission() else onMessagesEnabledChange(enabled)
                    },
                    onNavigate = { showMessagesOptionsSheet = true },
                    shapes = ListItemDefaults.segmentedShapes(index = 2, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_calendar),
                    subtitle = calendarSubtitle,
                    icon = Icons.Outlined.CalendarMonth,
                    checked = calendarEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasReadCalendarPermission) {
                            requestReadCalendarPermission()
                        } else {
                            onCalendarEnabledChange(enabled)
                        }
                    },
                    onNavigate = {
                        if (hasReadCalendarPermission) {
                            onRefreshCalendars()
                        }
                        showCalendarOptionsSheet = true
                    },
                    shapes = ListItemDefaults.segmentedShapes(index = 3, count = 8)
                )
                val isHealthConnectSupportedSdk = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedSdk()
                val isHealthConnectSupportedEnv = io.github.hddq.restoid.data.HealthConnectBackupRepository.isSupportedEnvironment()
                val healthConnectAvailable = hasPrivilegedAccess && isHealthConnectSupportedEnv
                TaskRow(
                    title = stringResource(R.string.device_data_health_connect),
                    subtitle = when {
                        !isHealthConnectSupportedSdk -> stringResource(R.string.device_data_health_connect_android_16_required)
                        !isHealthConnectSupportedEnv -> stringResource(R.string.device_data_health_connect_primary_user_required)
                        !hasPrivilegedAccess -> stringResource(R.string.device_data_privileged_access_required)
                        else -> null
                    },
                    icon = Icons.Outlined.MonitorHeart,
                    checked = healthConnectEnabled,
                    onCheckedChange = { enabled ->
                        if (!enabled || healthConnectAvailable) {
                            onHealthConnectEnabledChange(enabled)
                        }
                    },
                    enabled = healthConnectAvailable || healthConnectEnabled,
                    shapes = ListItemDefaults.segmentedShapes(index = 4, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_android_settings),
                    subtitle = androidSettingsSubtitle,
                    icon = Icons.Outlined.Tune,
                    checked = androidSettingsEnabled,
                    onCheckedChange = { enabled ->
                        if (!enabled || androidSettingsAvailable) {
                            onAndroidSettingsEnabledChange(enabled)
                        }
                    },
                    enabled = androidSettingsAvailable || androidSettingsEnabled,
                    shapes = ListItemDefaults.segmentedShapes(index = 5, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_wifi_networks),
                    subtitle = if (!hasPrivilegedAccess) {
                        stringResource(R.string.device_data_privileged_access_required)
                    } else {
                        null
                    },
                    icon = Icons.Outlined.Wifi,
                    checked = wifiNetworksEnabled,
                    onCheckedChange = { enabled ->
                        if (!enabled || hasPrivilegedAccess) {
                            onWifiNetworksEnabledChange(enabled)
                        }
                    },
                    enabled = hasPrivilegedAccess || wifiNetworksEnabled,
                    shapes = ListItemDefaults.segmentedShapes(index = 6, count = 8)
                )
                TaskRow(
                    title = stringResource(R.string.device_data_wallpaper),
                    subtitle = if (!hasWallpaperAccess) {
                        stringResource(R.string.permission_reason_all_files_access)
                    } else {
                        null
                    },
                    icon = Icons.Outlined.Wallpaper,
                    checked = wallpaperEnabled,
                    onCheckedChange = { enabled ->
                        if (!enabled || hasWallpaperAccess) {
                            onWallpaperEnabledChange(enabled)
                        }
                    },
                    enabled = hasWallpaperAccess || wallpaperEnabled,
                    shapes = ListItemDefaults.segmentedShapes(index = 7, count = 8)
                )
            }
        }
    }

    if (showContactsOptionsSheet) {
        ContactsOptionsBottomSheet(
            selectAllContactAccounts = selectAllContactAccounts,
            selectedContactAccountKeys = selectedContactAccountKeys,
            availableContactAccounts = availableContactAccounts,
            isLoadingContactAccounts = isLoadingContactAccounts,
            hasReadContactsPermission = hasReadPermission,
            onRequestPermission = requestReadPermission,
            onToggleAllContactAccounts = onToggleAllContactAccounts,
            onToggleContactAccount = onToggleContactAccount,
            onDismissRequest = { showContactsOptionsSheet = false }
        )
    }

    if (showMessagesOptionsSheet) {
        MessagesOptionsBottomSheet(
            includeMms = includeMms,
            onIncludeMmsChange = onIncludeMmsChange,
            onDismissRequest = { showMessagesOptionsSheet = false }
        )
    }

    if (showCalendarOptionsSheet) {
        CalendarOptionsBottomSheet(
            selectAllCalendars = selectAllCalendars,
            selectedCalendarKeys = selectedCalendarKeys,
            availableCalendars = availableCalendars,
            isLoadingCalendars = isLoadingCalendars,
            hasReadCalendarPermission = hasReadCalendarPermission,
            onRequestPermission = requestReadCalendarPermission,
            onToggleAllCalendars = onToggleAllCalendars,
            onToggleCalendar = onToggleCalendar,
            onDismissRequest = { showCalendarOptionsSheet = false }
        )
    }
}

internal const val CONTACTS_OPTIONS_SELECT_ALL_TAG = "contacts_options_select_all"
internal const val CONTACTS_OPTION_ROW_TAG_PREFIX = "contacts_option_row_"
internal const val CONTACTS_OPTIONS_LOADING_TAG = "contacts_options_loading"
internal const val CALENDAR_OPTIONS_SELECT_ALL_TAG = "calendar_options_select_all"
internal const val CALENDAR_OPTION_ROW_TAG_PREFIX = "calendar_option_row_"
internal const val CALENDAR_OPTIONS_LOADING_TAG = "calendar_options_loading"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MessagesOptionsBottomSheet(
    includeMms: Boolean,
    onIncludeMmsChange: (Boolean) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = stringResource(R.string.device_data_messages_include_mms_description)
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier.statusBarsPadding(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = {
            WindowInsets.safeDrawing
                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                .union(WindowInsets(bottom = 12.dp))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.device_data_messages),
                style = MaterialTheme.typography.titleLargeEmphasized,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            ExpressiveCardGroup {
                TaskRow(
                    title = stringResource(R.string.device_data_messages_include_mms),
                    subtitle = subtitle,
                    icon = Icons.Outlined.Sms,
                    checked = includeMms,
                    onCheckedChange = onIncludeMmsChange,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ContactsOptionsBottomSheet(
    selectAllContactAccounts: Boolean,
    selectedContactAccountKeys: Set<String>,
    availableContactAccounts: List<ContactAccountInfo>,
    isLoadingContactAccounts: Boolean,
    hasReadContactsPermission: Boolean,
    onRequestPermission: () -> Unit,
    onToggleAllContactAccounts: () -> Unit,
    onToggleContactAccount: (String) -> Unit,
    onDismissRequest: () -> Unit,
    errorMessage: String? = null,
    onRetry: (() -> Unit)? = null,
    emptyMessage: String = stringResource(R.string.device_data_contacts_accounts_empty)
) {
    val readOnlyLabel = stringResource(R.string.device_data_contacts_read_only)
    val isAllSelected = selectAllContactAccounts ||
        (availableContactAccounts.isNotEmpty() && availableContactAccounts.all { it.selectionKey in selectedContactAccountKeys })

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
                text = stringResource(R.string.device_data_contacts_options_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            when {
                isLoadingContactAccounts && availableContactAccounts.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(CONTACTS_OPTIONS_LOADING_TAG)
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LoadingIndicator()
                    }
                }
                errorMessage != null && availableContactAccounts.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        if (onRetry != null) {
                            FilledTonalButton(
                                onClick = onRetry,
                                shapes = ButtonDefaults.shapes()
                            ) {
                                Text(stringResource(R.string.action_retry))
                            }
                        }
                    }
                }
                !hasReadContactsPermission && availableContactAccounts.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.device_data_contacts_permission_required),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilledTonalButton(
                            onClick = onRequestPermission,
                            shapes = ButtonDefaults.shapes()
                        ) {
                            Text(stringResource(R.string.action_grant))
                        }
                    }
                }
                availableContactAccounts.isEmpty() -> {
                    Text(
                        text = emptyMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
                else -> {
                    val totalRows = availableContactAccounts.size + 1
                    ExpressiveCardGroup {
                        SelectAllListItem(
                            isChecked = isAllSelected,
                            subtitle = null,
                            onClick = null,
                            onToggle = onToggleAllContactAccounts,
                            iconSize = 24.dp,
                            iconPadding = 0.dp,
                            shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalRows),
                            modifier = Modifier.testTag(CONTACTS_OPTIONS_SELECT_ALL_TAG)
                        )
                        availableContactAccounts.forEachIndexed { index, account ->
                            val isChecked = selectAllContactAccounts || account.selectionKey in selectedContactAccountKeys
                            val subtitle = buildList {
                                val typeLabel = account.accountTypeLabel?.trim().orEmpty()
                                if (typeLabel.isNotEmpty() && typeLabel != account.displayName) {
                                    add(typeLabel)
                                }
                                if (account.isReadOnly) {
                                    add(readOnlyLabel)
                                }
                                val itemCount = account.itemCount
                                if (itemCount != null) {
                                    add(pluralStringResource(R.plurals.device_data_contacts_count, itemCount, itemCount))
                                }
                            }.joinToString(" • ").ifEmpty { null }

                            SegmentedListItem(
                                onClick = { onToggleContactAccount(account.selectionKey) },
                                shapes = ListItemDefaults.segmentedShapes(index = index + 1, count = totalRows),
                                verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
                                modifier = Modifier.testTag("$CONTACTS_OPTION_ROW_TAG_PREFIX${account.selectionKey}"),
                                leadingContent = {
                                    Icon(
                                        imageVector = if (account.isLocal) Icons.Outlined.Smartphone else Icons.Outlined.AccountCircle,
                                        contentDescription = null,
                                        tint = if (isChecked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                supportingContent = subtitle?.let {
                                    {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                trailingContent = {
                                    Switch(
                                        checked = isChecked,
                                        onCheckedChange = { onToggleContactAccount(account.selectionKey) },
                                        thumbContent = if (isChecked) {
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
                                        text = account.displayName,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CalendarOptionsBottomSheet(
    selectAllCalendars: Boolean,
    selectedCalendarKeys: Set<String>,
    availableCalendars: List<CalendarInfo>,
    isLoadingCalendars: Boolean,
    hasReadCalendarPermission: Boolean,
    onRequestPermission: () -> Unit,
    onToggleAllCalendars: () -> Unit,
    onToggleCalendar: (String) -> Unit,
    onDismissRequest: () -> Unit,
    errorMessage: String? = null,
    onRetry: (() -> Unit)? = null,
    emptyMessage: String = stringResource(R.string.device_data_calendar_empty)
) {
    val readOnlyLabel = stringResource(R.string.device_data_calendar_read_only)
    val isAllSelected = selectAllCalendars ||
        (availableCalendars.isNotEmpty() && availableCalendars.all { it.selectionKey in selectedCalendarKeys })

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
                text = stringResource(R.string.device_data_calendar_options_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            when {
                isLoadingCalendars && availableCalendars.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(CALENDAR_OPTIONS_LOADING_TAG)
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LoadingIndicator()
                    }
                }
                errorMessage != null && availableCalendars.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        if (onRetry != null) {
                            FilledTonalButton(
                                onClick = onRetry,
                                shapes = ButtonDefaults.shapes()
                            ) {
                                Text(stringResource(R.string.action_retry))
                            }
                        }
                    }
                }
                !hasReadCalendarPermission && availableCalendars.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.device_data_calendar_permission_required),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilledTonalButton(
                            onClick = onRequestPermission,
                            shapes = ButtonDefaults.shapes()
                        ) {
                            Text(stringResource(R.string.action_grant))
                        }
                    }
                }
                availableCalendars.isEmpty() -> {
                    Text(
                        text = emptyMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
                else -> {
                    val totalRows = availableCalendars.size + 1
                    ExpressiveCardGroup {
                        SelectAllListItem(
                            isChecked = isAllSelected,
                            subtitle = null,
                            onClick = null,
                            onToggle = onToggleAllCalendars,
                            iconSize = 24.dp,
                            iconPadding = 0.dp,
                            shapes = ListItemDefaults.segmentedShapes(index = 0, count = totalRows),
                            modifier = Modifier.testTag(CALENDAR_OPTIONS_SELECT_ALL_TAG)
                        )
                        availableCalendars.forEachIndexed { index, calendar ->
                            val isChecked = selectAllCalendars || calendar.selectionKey in selectedCalendarKeys
                            val subtitle = buildList {
                                val account = calendar.accountName.trim()
                                if (account.isNotEmpty() && account != calendar.displayName) {
                                    add(account)
                                }
                                if (calendar.isReadOnly) {
                                    add(readOnlyLabel)
                                }
                                val itemCount = calendar.itemCount
                                if (itemCount != null) {
                                    add(pluralStringResource(R.plurals.device_data_calendar_events_count, itemCount, itemCount))
                                }
                            }.joinToString(" • ").ifEmpty { null }

                            SegmentedListItem(
                                onClick = { onToggleCalendar(calendar.selectionKey) },
                                shapes = ListItemDefaults.segmentedShapes(index = index + 1, count = totalRows),
                                verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
                                modifier = Modifier.testTag("$CALENDAR_OPTION_ROW_TAG_PREFIX${calendar.selectionKey}"),
                                leadingContent = {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(Color(calendar.color))
                                    )
                                },
                                supportingContent = subtitle?.let {
                                    {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                trailingContent = {
                                    Switch(
                                        checked = isChecked,
                                        onCheckedChange = { onToggleCalendar(calendar.selectionKey) },
                                        thumbContent = if (isChecked) {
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
                                        text = calendar.displayName,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}


