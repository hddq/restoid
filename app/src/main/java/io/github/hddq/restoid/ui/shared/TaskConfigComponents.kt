@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.shared

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.Softkeystore
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.work.ExclusionConflict
import io.github.hddq.restoid.ui.components.ExpressiveCallout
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
