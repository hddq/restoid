@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.shared.BackupAppFilter
import io.github.hddq.restoid.ui.shared.BackupSelectionFilter

@Composable
fun BackupAppFilterMenuButton(
    filter: BackupAppFilter,
    onToggleSelectionFilter: (BackupSelectionFilter) -> Unit,
    onToggleCustomSettingsOnly: () -> Unit,
    onClearFilter: () -> Unit,
    modifier: Modifier = Modifier,
    showAllSystemPackages: Boolean? = null,
    onToggleShowAllSystemPackages: (() -> Unit)? = null
) {
    var filterMenuExpanded by remember { mutableStateOf(false) }
    val isFilterActive = filter.isActive || showAllSystemPackages == true

    Box(modifier = modifier) {
        if (isFilterActive) {
            FilledTonalIconButton(
                onClick = { filterMenuExpanded = true },
                shapes = IconButtonDefaults.shapes()
            ) {
                Icon(
                    imageVector = Icons.Outlined.FilterList,
                    contentDescription = stringResource(R.string.cd_filter_apps)
                )
            }
        } else {
            IconButton(
                onClick = { filterMenuExpanded = true },
                shapes = IconButtonDefaults.shapes()
            ) {
                Icon(
                    imageVector = Icons.Outlined.FilterList,
                    contentDescription = stringResource(R.string.cd_filter_apps)
                )
            }
        }

        DropdownMenu(
            expanded = filterMenuExpanded,
            onDismissRequest = { filterMenuExpanded = false }
        ) {
            BackupFilterMenuItem(
                text = stringResource(R.string.filter_selected),
                isSelected = filter.selection == BackupSelectionFilter.SELECTED,
                onClick = { onToggleSelectionFilter(BackupSelectionFilter.SELECTED) }
            )
            BackupFilterMenuItem(
                text = stringResource(R.string.filter_not_selected),
                isSelected = filter.selection == BackupSelectionFilter.NOT_SELECTED,
                onClick = { onToggleSelectionFilter(BackupSelectionFilter.NOT_SELECTED) }
            )

            HorizontalDivider()

            BackupFilterMenuItem(
                text = stringResource(R.string.filter_custom_settings),
                isSelected = filter.customSettingsOnly,
                onClick = onToggleCustomSettingsOnly
            )

            if (showAllSystemPackages != null && onToggleShowAllSystemPackages != null) {
                HorizontalDivider()
                BackupFilterMenuItem(
                    text = stringResource(R.string.filter_show_all_system_packages),
                    isSelected = showAllSystemPackages,
                    onClick = onToggleShowAllSystemPackages
                )
            }

            if (isFilterActive) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.filter_clear)) },
                    onClick = {
                        onClearFilter()
                        filterMenuExpanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun BackupFilterMenuItem(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(text) },
        modifier = Modifier.semantics { this.selected = isSelected },
        trailingIcon = if (isSelected) {
            {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null
                )
            }
        } else {
            null
        },
        onClick = onClick
    )
}
