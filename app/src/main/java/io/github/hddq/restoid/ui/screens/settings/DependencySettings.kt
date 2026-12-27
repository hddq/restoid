package io.github.hddq.restoid.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.ResticState
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.screens.settings.components.BinaryDependencyRow
import io.github.hddq.restoid.ui.settings.SettingsViewModel

@Composable
fun DependencySettings(viewModel: SettingsViewModel) {
    val resticState by viewModel.resticState.collectAsStateWithLifecycle()
    val rcloneState by viewModel.rcloneState.collectAsStateWithLifecycle()

    DependencySettingsContent(
        resticState = resticState,
        rcloneState = rcloneState
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DependencySettingsContent(
    resticState: ResticState,
    rcloneState: ResticState
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ExpressiveSectionHeader(title = stringResource(R.string.dependencies_title))
        ExpressiveCardGroup {
            BinaryDependencyRow(
                title = stringResource(R.string.restic_binary),
                state = resticState,
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
                formatError = { stringResource(R.string.restic_error_with_message, it) }
            )
            BinaryDependencyRow(
                title = stringResource(R.string.rclone_binary),
                state = rcloneState,
                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
                installedFallback = "rclone"
            )
        }
    }
}
