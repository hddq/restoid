package io.github.hddq.restoid.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AppThemeMode
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.screens.settings.components.DeviceHostnameRow
import io.github.hddq.restoid.ui.screens.settings.components.SettingsToggleRow
import io.github.hddq.restoid.ui.screens.settings.dialogs.EditHostnameDialog
import io.github.hddq.restoid.ui.settings.SettingsViewModel

@Composable
fun OptionsSettings(viewModel: SettingsViewModel) {
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val requireAppUnlock by viewModel.requireAppUnlock.collectAsStateWithLifecycle()
    val allowExternalIntents by viewModel.allowExternalIntents.collectAsStateWithLifecycle()
    val deviceHostname by viewModel.deviceHostname.collectAsStateWithLifecycle()
    val customDeviceHostname by viewModel.customDeviceHostname.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showThemeSheet by rememberSaveable { mutableStateOf(false) }
    var showEditHostnameDialog by rememberSaveable { mutableStateOf(false) }

    val importDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.inspectConfigImportUri(uri)
        }
    }

    if (showThemeSheet) {
        ThemeModeSheet(
            selectedMode = themeMode,
            onSelectMode = { mode ->
                viewModel.onThemeModeChanged(mode)
                showThemeSheet = false
            },
            onDismiss = { showThemeSheet = false }
        )
    }

    if (showEditHostnameDialog) {
        EditHostnameDialog(
            currentHostname = customDeviceHostname ?: deviceHostname,
            defaultHostname = viewModel.defaultDeviceHostname,
            onConfirm = { newHostname ->
                viewModel.onDeviceHostnameChanged(newHostname)
            },
            onDismiss = { showEditHostnameDialog = false }
        )
    }

    OptionsSettingsContent(
        themeMode = themeMode,
        requireAppUnlock = requireAppUnlock,
        allowExternalIntents = allowExternalIntents,
        deviceHostname = deviceHostname,
        onThemeClick = { showThemeSheet = true },
        onRequireAppUnlockChange = { required ->
            if (required) {
                val activity = context as? FragmentActivity
                if (activity != null) {
                    val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    val canAuthenticate = BiometricManager.from(activity).canAuthenticate(authenticators)

                    if (canAuthenticate == BiometricManager.BIOMETRIC_SUCCESS) {
                        val promptInfo = BiometricPrompt.PromptInfo.Builder()
                            .setTitle(activity.getString(R.string.app_unlock_prompt_title))
                            .setSubtitle(activity.getString(R.string.app_unlock_prompt_subtitle))
                            .setAllowedAuthenticators(authenticators)
                            .build()

                        val biometricPrompt = BiometricPrompt(
                            activity,
                            ContextCompat.getMainExecutor(activity),
                            object : BiometricPrompt.AuthenticationCallback() {
                                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                    super.onAuthenticationSucceeded(result)
                                    viewModel.onRequireAppUnlockChanged(true)
                                }
                            }
                        )
                        biometricPrompt.authenticate(promptInfo)
                    } else {
                        viewModel.onRequireAppUnlockChanged(true)
                    }
                } else {
                    viewModel.onRequireAppUnlockChanged(true)
                }
            } else {
                viewModel.onRequireAppUnlockChanged(false)
            }
        },
        onAllowExternalIntentsChange = viewModel::onAllowExternalIntentsChanged,
        onEditHostnameClick = { showEditHostnameDialog = true },
        onExportConfigClick = viewModel::openExportConfigSheet,
        onImportConfigClick = {
            importDocumentLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun OptionsSettingsContent(
    requireAppUnlock: Boolean,
    allowExternalIntents: Boolean,
    deviceHostname: String,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    onThemeClick: () -> Unit = {},
    onRequireAppUnlockChange: (Boolean) -> Unit = {},
    onAllowExternalIntentsChange: (Boolean) -> Unit = {},
    onEditHostnameClick: () -> Unit = {},
    onExportConfigClick: () -> Unit = {},
    onImportConfigClick: () -> Unit = {}
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ExpressiveSectionHeader(title = stringResource(R.string.options_title))
        ExpressiveCardGroup {
            SettingsToggleRow(
                title = stringResource(R.string.require_app_unlock_on_start),
                icon = Icons.Outlined.Lock,
                enabled = requireAppUnlock,
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 6),
                onCheckedChange = onRequireAppUnlockChange
            )
            SettingsToggleRow(
                title = stringResource(R.string.allow_external_intents),
                icon = Icons.Outlined.Bolt,
                enabled = allowExternalIntents,
                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 6),
                onCheckedChange = onAllowExternalIntentsChange
            )
            DeviceHostnameRow(
                hostname = deviceHostname,
                shapes = ListItemDefaults.segmentedShapes(index = 2, count = 6),
                onClick = onEditHostnameClick
            )
            SegmentedListItem(
                onClick = onThemeClick,
                shapes = ListItemDefaults.segmentedShapes(index = 3, count = 6),
                verticalAlignment = Alignment.CenterVertically,
                colors = expressiveListItemColors(),
                leadingContent = { Icon(themeMode.icon(), contentDescription = null) },
                supportingContent = { Text(stringResource(themeMode.labelRes())) },
                trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
                content = { Text(stringResource(R.string.settings_theme_title)) }
            )
            SegmentedListItem(
                onClick = onExportConfigClick,
                shapes = ListItemDefaults.segmentedShapes(index = 4, count = 6),
                verticalAlignment = Alignment.CenterVertically,
                colors = expressiveListItemColors(),
                leadingContent = { Icon(Icons.Outlined.Upload, contentDescription = null) },
                supportingContent = { Text(stringResource(R.string.settings_export_config_subtitle)) },
                trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
                content = { Text(stringResource(R.string.settings_export_config_title)) }
            )
            SegmentedListItem(
                onClick = onImportConfigClick,
                shapes = ListItemDefaults.segmentedShapes(index = 5, count = 6),
                verticalAlignment = Alignment.CenterVertically,
                colors = expressiveListItemColors(),
                leadingContent = { Icon(Icons.Outlined.Download, contentDescription = null) },
                supportingContent = { Text(stringResource(R.string.settings_import_config_subtitle)) },
                trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
                content = { Text(stringResource(R.string.settings_import_config_title)) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThemeModeSheet(
    selectedMode: AppThemeMode,
    onSelectMode: (AppThemeMode) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    val modes = AppThemeMode.entries

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_theme_title),
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface
            )
            ExpressiveCardGroup(modifier = Modifier.selectableGroup()) {
                modes.forEachIndexed { index, mode ->
                    val isSelected = mode == selectedMode
                    SegmentedListItem(
                        selected = isSelected,
                        onClick = { onSelectMode(mode) },
                        shapes = ListItemDefaults.segmentedShapes(index = index, count = modes.size),
                        verticalAlignment = Alignment.CenterVertically,
                        colors = expressiveListItemColors(),
                        leadingContent = {
                            Icon(imageVector = mode.icon(), contentDescription = null)
                        },
                        trailingContent = {
                            RadioButton(
                                selected = isSelected,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        },
                        content = {
                            Text(
                                text = stringResource(mode.labelRes()),
                                style = if (isSelected) {
                                    MaterialTheme.typography.bodyLargeEmphasized
                                } else {
                                    MaterialTheme.typography.bodyLarge
                                }
                            )
                        }
                    )
                }
            }
        }
    }
}

private fun AppThemeMode.icon(): ImageVector = when (this) {
    AppThemeMode.SYSTEM -> Icons.Outlined.BrightnessAuto
    AppThemeMode.LIGHT -> Icons.Outlined.LightMode
    AppThemeMode.DARK -> Icons.Outlined.DarkMode
}

@StringRes
private fun AppThemeMode.labelRes(): Int = when (this) {
    AppThemeMode.SYSTEM -> R.string.settings_theme_system
    AppThemeMode.LIGHT -> R.string.settings_theme_light
    AppThemeMode.DARK -> R.string.settings_theme_dark
}
