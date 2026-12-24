@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.ui.components.ExpressiveLabel
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.settings.MetadataRestoreSheetState
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private enum class RestoreMetadataSheetContentState {
    Loading,
    Error,
    Empty,
    List
}

@Composable
fun RestoreMetadataSheet(
    state: MetadataRestoreSheetState,
    onSelectSnapshot: (String) -> Unit,
    onRetryLoad: () -> Unit,
    onConfirmRestore: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isRestoringNow by rememberUpdatedState(state.isRestoring)
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        confirmValueChange = { target -> target != SheetValue.Hidden || !isRestoringNow }
    )
    val motionScheme = MaterialTheme.motionScheme

    ModalBottomSheet(
        onDismissRequest = {
            if (!state.isRestoring) {
                onDismiss()
            }
        },
        sheetState = sheetState,
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = {
            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.restore_metadata_sheet_title),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = state.repositoryName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            val contentState = when {
                state.isLoading -> RestoreMetadataSheetContentState.Loading
                state.error != null && state.snapshots.isEmpty() -> RestoreMetadataSheetContentState.Error
                state.snapshots.isEmpty() -> RestoreMetadataSheetContentState.Empty
                else -> RestoreMetadataSheetContentState.List
            }

            AnimatedContent(
                targetState = contentState,
                transitionSpec = {
                    fadeIn(motionScheme.fastEffectsSpec()) togetherWith fadeOut(motionScheme.fastEffectsSpec())
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                label = "restoreMetadataSheetContent"
            ) { target ->
                when (target) {
                    RestoreMetadataSheetContentState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 48.dp),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            LoadingIndicator()
                        }
                    }

                    RestoreMetadataSheetContentState.Error -> {
                        ExpressiveEmptyState(
                            icon = Icons.Outlined.ErrorOutline,
                            title = stringResource(R.string.restore_metadata_load_failed_title),
                            subtitle = state.error,
                            iconTint = MaterialTheme.colorScheme.error,
                            action = {
                                FilledTonalButton(
                                    onClick = onRetryLoad,
                                    shapes = ButtonDefaults.shapes()
                                ) {
                                    Text(text = stringResource(R.string.action_retry))
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 32.dp)
                        )
                    }

                    RestoreMetadataSheetContentState.Empty -> {
                        ExpressiveEmptyState(
                            icon = Icons.Outlined.History,
                            title = stringResource(R.string.restore_metadata_empty_title),
                            subtitle = stringResource(R.string.restore_metadata_empty_subtitle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 32.dp)
                        )
                    }

                    RestoreMetadataSheetContentState.List -> {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(
                                items = state.snapshots,
                                key = { _, snapshot -> snapshot.id }
                            ) { index, snapshot ->
                                val isSelected = snapshot.id == state.selectedSnapshotId
                                val formattedTime = remember(snapshot.time) {
                                    formatMetadataSnapshotTime(snapshot.time)
                                }
                                val shapes = ListItemDefaults.segmentedShapes(
                                    index = index,
                                    count = state.snapshots.size
                                )

                                SegmentedListItem(
                                    selected = isSelected,
                                    onClick = { onSelectSnapshot(snapshot.id) },
                                    enabled = !state.isRestoring,
                                    shapes = shapes.copy(selectedShape = shapes.shape),
                                    colors = expressiveListItemColors(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                    leadingContent = {
                                        RadioButton(
                                            selected = isSelected,
                                            onClick = null,
                                            enabled = !state.isRestoring
                                        )
                                    },
                                    content = {
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = formattedTime,
                                                style = if (isSelected) {
                                                    MaterialTheme.typography.bodyLargeEmphasized
                                                } else {
                                                    MaterialTheme.typography.bodyLarge
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = snapshot.id.take(8),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = if (isSelected) {
                                                        MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    }
                                                )
                                                val hostname = snapshot.hostname?.takeIf { it.isNotBlank() }
                                                if (hostname != null) {
                                                    ExpressiveLabel(
                                                        text = hostname,
                                                        containerColor = if (isSelected) {
                                                            MaterialTheme.colorScheme.surfaceContainerLowest
                                                        } else {
                                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                                        },
                                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (state.snapshots.isNotEmpty()) {
                val ctaHeight = ButtonDefaults.MediumContainerHeight
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { translationY = -sheetState.offsetOrZero() }
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.union(WindowInsets(bottom = 12.dp))
                        )
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.error?.let { errorMessage ->
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Button(
                        onClick = onConfirmRestore,
                        enabled = state.selectedSnapshotId != null && !state.isRestoring,
                        shapes = ButtonDefaults.shapesFor(ctaHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(ctaHeight),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = ctaHeight)
                    ) {
                        if (state.isRestoring) {
                            LoadingIndicator(
                                modifier = Modifier.size(24.dp),
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.action_restore_metadata),
                                style = ButtonDefaults.textStyleFor(ctaHeight)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun SheetState.offsetOrZero(): Float =
    runCatching { requireOffset() }.getOrDefault(0f).coerceAtLeast(0f)

private fun formatMetadataSnapshotTime(rawTime: String): String {
    return try {
        val instant = runCatching { OffsetDateTime.parse(rawTime).toInstant() }
            .recoverCatching { Instant.parse(rawTime) }
            .getOrThrow()
        val localZoned = instant.atZone(ZoneId.systemDefault())
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .format(localZoned)
    } catch (_: Exception) {
        rawTime
    }
}
