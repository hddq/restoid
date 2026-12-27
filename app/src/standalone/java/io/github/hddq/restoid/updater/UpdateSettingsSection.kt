@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.updater

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.screens.settings.components.SettingsToggleRow

@Composable
internal fun UpdateSettingsSectionContent(
    updateManager: AppUpdateManager,
    modifier: Modifier = Modifier
) {
    val state by updateManager.state.collectAsStateWithLifecycle()
    val autoCheckEnabled by updateManager.autoCheckEnabled.collectAsStateWithLifecycle()
    val includePrereleases by updateManager.includePrereleases.collectAsStateWithLifecycle()

    val isBusy = state is UpdateCheckState.Checking ||
        state is UpdateCheckState.Downloading ||
        state is UpdateCheckState.Verifying

    val statusText: String? = when (val current = state) {
        UpdateCheckState.Idle -> null
        UpdateCheckState.Checking -> stringResource(R.string.updates_status_checking)
        UpdateCheckState.UpToDate -> stringResource(R.string.updates_status_up_to_date)
        is UpdateCheckState.UpdateAvailable -> stringResource(
            R.string.updates_status_available,
            current.update.versionName
        )
        is UpdateCheckState.Downloading -> stringResource(R.string.updates_status_downloading)
        is UpdateCheckState.Verifying -> stringResource(R.string.updates_status_verifying)
        is UpdateCheckState.ReadyToInstall -> stringResource(
            R.string.updates_status_ready,
            current.update.versionName
        )
        is UpdateCheckState.Error -> current.message
    }

    val isError = state is UpdateCheckState.Error

    Column(modifier = modifier.fillMaxWidth()) {
        ExpressiveSectionHeader(title = stringResource(R.string.updates_section_title))
        ExpressiveCardGroup {
            SegmentedListItem(
                onClick = { updateManager.checkForUpdates(manual = true) },
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 3),
                verticalAlignment = Alignment.CenterVertically,
                colors = expressiveListItemColors(),
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdate,
                        contentDescription = null,
                        tint = when {
                            isError -> MaterialTheme.colorScheme.error
                            state is UpdateCheckState.UpdateAvailable ||
                                state is UpdateCheckState.ReadyToInstall -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                },
                trailingContent = if (isBusy) {
                    {
                        LoadingIndicator(modifier = Modifier.size(24.dp))
                    }
                } else {
                    null
                },
                supportingContent = statusText?.let { text ->
                    {
                        Text(
                            text = text,
                            color = if (isError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                },
                content = { Text(stringResource(R.string.updates_check_now)) }
            )

            SettingsToggleRow(
                title = stringResource(R.string.updates_auto_check),
                icon = Icons.Outlined.Update,
                enabled = autoCheckEnabled,
                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 3),
                onCheckedChange = updateManager::setAutoCheckEnabled
            )

            SettingsToggleRow(
                title = stringResource(R.string.updates_include_prereleases),
                icon = Icons.Outlined.Science,
                enabled = includePrereleases,
                shapes = ListItemDefaults.segmentedShapes(index = 2, count = 3),
                onCheckedChange = updateManager::setIncludePrereleases
            )
        }
    }
}
