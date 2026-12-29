package io.github.hddq.restoid.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.ui.screens.settings.AboutSettings
import io.github.hddq.restoid.ui.screens.settings.DependencySettings
import io.github.hddq.restoid.ui.screens.settings.ExportConfigSheet
import io.github.hddq.restoid.ui.screens.settings.OptionsSettings
import io.github.hddq.restoid.ui.screens.settings.RepositorySettings
import io.github.hddq.restoid.ui.screens.settings.RestoreMetadataSheet
import io.github.hddq.restoid.ui.screens.settings.SettingsCommonEffects
import io.github.hddq.restoid.ui.screens.settings.SystemSettings
import io.github.hddq.restoid.ui.settings.SettingsViewModel
import io.github.hddq.restoid.updater.AppUpdateManager
import io.github.hddq.restoid.updater.AppUpdateProvider

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    updateManager: AppUpdateManager,
    onNavigateToLicenses: () -> Unit,
    onOpenShell: (String) -> Unit,
    onOpenRepositoryForm: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val metadataRestoreSheetState by viewModel.metadataRestoreSheetState.collectAsStateWithLifecycle()
    val exportConfigSheetState by viewModel.exportConfigSheetState.collectAsStateWithLifecycle()
    val repositories by viewModel.repositories.collectAsStateWithLifecycle()
    val rcloneRemotes by viewModel.rcloneRemotes.collectAsStateWithLifecycle()
    val hasRcloneConfig by viewModel.hasRcloneConfig.collectAsStateWithLifecycle()

    SettingsCommonEffects(
        viewModel = viewModel,
        onOpenRepositoryForm = onOpenRepositoryForm
    )

    metadataRestoreSheetState?.let { sheetState ->
        RestoreMetadataSheet(
            state = sheetState,
            onSelectSnapshot = viewModel::selectMetadataSnapshot,
            onRetryLoad = { viewModel.openMetadataRestoreSheet(sheetState.repositoryKey) },
            onConfirmRestore = viewModel::confirmRestoreMetadata,
            onDismiss = viewModel::dismissMetadataRestoreSheet
        )
    }

    exportConfigSheetState?.let { sheetState ->
        ExportConfigSheet(
            state = sheetState,
            repositoryCount = repositories.size,
            rcloneRemoteCount = rcloneRemotes.size,
            hasRcloneConfig = hasRcloneConfig,
            onStateChange = viewModel::updateExportConfigSheet,
            onExportToUri = viewModel::exportConfigToUri,
            onDismiss = viewModel::dismissExportConfigSheet
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 16.dp,
            end = 16.dp,
            bottom = 16.dp + contentPadding.calculateBottomPadding()
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item { SystemSettings(viewModel = viewModel) }
        item { DependencySettings(viewModel = viewModel) }
        item { RepositorySettings(viewModel = viewModel, onOpenShell = onOpenShell) }
        item { OptionsSettings(viewModel = viewModel) }
        if (updateManager.isSupported) {
            item { AppUpdateProvider.UpdateSettingsSection(updateManager = updateManager) }
        }
        item { AboutSettings(onNavigateToLicenses = onNavigateToLicenses) }
    }
}
