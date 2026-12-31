@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.CalendarInfo
import io.github.hddq.restoid.model.ContactAccountInfo
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.expressiveListItemColors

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
