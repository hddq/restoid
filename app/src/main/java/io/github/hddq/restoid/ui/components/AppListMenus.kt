@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.restore.RestoreAppFilter
import io.github.hddq.restoid.ui.restore.RestoreInstallFilter
import io.github.hddq.restoid.ui.restore.RestoreSelectionFilter
import io.github.hddq.restoid.ui.shared.AppSortOrder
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
    AppFilterMenuButton(
        isActive = filter.isActive || showAllSystemPackages == true,
        onClearFilter = onClearFilter,
        modifier = modifier
    ) {
        SelectableMenuItem(
            text = stringResource(R.string.filter_selected),
            isSelected = filter.selection == BackupSelectionFilter.SELECTED,
            onClick = { onToggleSelectionFilter(BackupSelectionFilter.SELECTED) }
        )
        SelectableMenuItem(
            text = stringResource(R.string.filter_not_selected),
            isSelected = filter.selection == BackupSelectionFilter.NOT_SELECTED,
            onClick = { onToggleSelectionFilter(BackupSelectionFilter.NOT_SELECTED) }
        )

        HorizontalDivider()

        SelectableMenuItem(
            text = stringResource(R.string.filter_custom_settings),
            isSelected = filter.customSettingsOnly,
            onClick = onToggleCustomSettingsOnly
        )

        if (showAllSystemPackages != null && onToggleShowAllSystemPackages != null) {
            HorizontalDivider()
            SelectableMenuItem(
                text = stringResource(R.string.filter_show_all_system_packages),
                isSelected = showAllSystemPackages,
                onClick = onToggleShowAllSystemPackages
            )
        }
    }
}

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
    AppFilterMenuButton(
        isActive = filter.isActive,
        onClearFilter = onClearFilter,
        modifier = modifier
    ) {
        SelectableMenuItem(
            text = stringResource(R.string.filter_not_installed),
            isSelected = filter.install == RestoreInstallFilter.NOT_INSTALLED,
            onClick = { onToggleInstallFilter(RestoreInstallFilter.NOT_INSTALLED) }
        )
        SelectableMenuItem(
            text = stringResource(R.string.filter_installed),
            isSelected = filter.install == RestoreInstallFilter.INSTALLED,
            onClick = { onToggleInstallFilter(RestoreInstallFilter.INSTALLED) }
        )

        HorizontalDivider()

        SelectableMenuItem(
            text = stringResource(R.string.filter_selected),
            isSelected = filter.selection == RestoreSelectionFilter.SELECTED,
            onClick = { onToggleSelectionFilter(RestoreSelectionFilter.SELECTED) }
        )
        SelectableMenuItem(
            text = stringResource(R.string.filter_not_selected),
            isSelected = filter.selection == RestoreSelectionFilter.NOT_SELECTED,
            onClick = { onToggleSelectionFilter(RestoreSelectionFilter.NOT_SELECTED) }
        )

        if (showDowngradesOption) {
            HorizontalDivider()
            SelectableMenuItem(
                text = stringResource(R.string.filter_downgrades),
                isSelected = filter.downgradesOnly,
                onClick = onToggleDowngradesOnly
            )
        }
    }
}

private data class SortOptionSpec(
    @StringRes val labelRes: Int,
    val ascending: AppSortOrder,
    val descending: AppSortOrder,
    val defaultDirection: AppSortOrder
)

@Composable
fun AppSortMenuButton(
    sortOrder: AppSortOrder,
    onSortOrderChange: (AppSortOrder) -> Unit,
    modifier: Modifier = Modifier,
    showSizeSort: Boolean = true
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }
    val options = listOfNotNull(
        SortOptionSpec(
            labelRes = R.string.sort_by_name,
            ascending = AppSortOrder.NAME_ASCENDING,
            descending = AppSortOrder.NAME_DESCENDING,
            defaultDirection = AppSortOrder.NAME_ASCENDING
        ),
        if (showSizeSort) {
            SortOptionSpec(
                labelRes = R.string.sort_by_size,
                ascending = AppSortOrder.SIZE_ASCENDING,
                descending = AppSortOrder.SIZE_DESCENDING,
                defaultDirection = AppSortOrder.SIZE_DESCENDING
            )
        } else {
            null
        },
        SortOptionSpec(
            labelRes = R.string.sort_by_installation_date,
            ascending = AppSortOrder.FIRST_INSTALL_TIME_ASCENDING,
            descending = AppSortOrder.FIRST_INSTALL_TIME_DESCENDING,
            defaultDirection = AppSortOrder.FIRST_INSTALL_TIME_DESCENDING
        )
    )

    Box(modifier = modifier) {
        IconButton(onClick = { sortMenuExpanded = true }, shapes = IconButtonDefaults.shapes()) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Sort,
                contentDescription = stringResource(R.string.cd_sort_apps)
            )
        }
        DropdownMenu(
            expanded = sortMenuExpanded,
            onDismissRequest = { sortMenuExpanded = false }
        ) {
            options.forEach { option ->
                val isSelected = sortOrder == option.ascending || sortOrder == option.descending
                val isAscending = sortOrder == option.ascending
                SelectableMenuItem(
                    text = stringResource(option.labelRes),
                    isSelected = isSelected,
                    trailingIcon = when {
                        !isSelected -> null
                        isAscending -> Icons.Outlined.ArrowUpward
                        else -> Icons.Outlined.ArrowDownward
                    },
                    trailingContentDescription = when {
                        !isSelected -> null
                        isAscending -> stringResource(R.string.sort_ascending)
                        else -> stringResource(R.string.sort_descending)
                    },
                    onClick = {
                        onSortOrderChange(
                            if (isSelected) {
                                if (isAscending) option.descending else option.ascending
                            } else {
                                option.defaultDirection
                            }
                        )
                        sortMenuExpanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun AppFilterMenuButton(
    isActive: Boolean,
    onClearFilter: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        val icon: @Composable () -> Unit = {
            Icon(
                imageVector = Icons.Outlined.FilterList,
                contentDescription = stringResource(R.string.cd_filter_apps)
            )
        }
        if (isActive) {
            FilledTonalIconButton(onClick = { expanded = true }, shapes = IconButtonDefaults.shapes(), content = icon)
        } else {
            IconButton(onClick = { expanded = true }, shapes = IconButtonDefaults.shapes(), content = icon)
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            content()
            if (isActive) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.filter_clear)) },
                    onClick = {
                        onClearFilter()
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun SelectableMenuItem(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    trailingIcon: ImageVector? = if (isSelected) Icons.Outlined.Check else null,
    trailingContentDescription: String? = null
) {
    DropdownMenuItem(
        text = { Text(text) },
        modifier = Modifier.semantics { this.selected = isSelected },
        trailingIcon = trailingIcon?.let { icon ->
            {
                Icon(
                    imageVector = icon,
                    contentDescription = trailingContentDescription
                )
            }
        },
        onClick = onClick
    )
}
