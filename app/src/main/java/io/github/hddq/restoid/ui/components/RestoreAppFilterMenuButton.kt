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
import io.github.hddq.restoid.ui.restore.RestoreAppFilter
import io.github.hddq.restoid.ui.restore.RestoreInstallFilter
import io.github.hddq.restoid.ui.restore.RestoreSelectionFilter

@Composable
fun RestoreAppFilterMenuButton(
    filter: RestoreAppFilter,
    onToggleInstallFilter: (RestoreInstallFilter) -> Unit,
    onToggleSelectionFilter: (RestoreSelectionFilter) -> Unit,
    onToggleDowngradesOnly: () -> Unit,
    onClearFilter: () -> Unit,
    modifier: Modifier = Modifier,
    showDowngradesOption: Boolean = true
) {
    var filterMenuExpanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        if (filter.isActive) {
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
            FilterMenuItem(
                text = stringResource(R.string.filter_not_installed),
                isSelected = filter.install == RestoreInstallFilter.NOT_INSTALLED,
                onClick = { onToggleInstallFilter(RestoreInstallFilter.NOT_INSTALLED) }
            )
            FilterMenuItem(
                text = stringResource(R.string.filter_installed),
                isSelected = filter.install == RestoreInstallFilter.INSTALLED,
                onClick = { onToggleInstallFilter(RestoreInstallFilter.INSTALLED) }
            )

            HorizontalDivider()

            FilterMenuItem(
                text = stringResource(R.string.filter_selected),
                isSelected = filter.selection == RestoreSelectionFilter.SELECTED,
                onClick = { onToggleSelectionFilter(RestoreSelectionFilter.SELECTED) }
            )
            FilterMenuItem(
                text = stringResource(R.string.filter_not_selected),
                isSelected = filter.selection == RestoreSelectionFilter.NOT_SELECTED,
                onClick = { onToggleSelectionFilter(RestoreSelectionFilter.NOT_SELECTED) }
            )

            if (showDowngradesOption) {
                HorizontalDivider()

                FilterMenuItem(
                    text = stringResource(R.string.filter_downgrades),
                    isSelected = filter.downgradesOnly,
                    onClick = onToggleDowngradesOnly
                )
            }

            if (filter.isActive) {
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
private fun FilterMenuItem(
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
