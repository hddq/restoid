package io.github.hddq.restoid.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R

private const val RESTIC_DOCS_URL = "https://restic.readthedocs.io/en/stable/"
private const val RESTIC_FORGET_DOCS_URL = "https://restic.readthedocs.io/en/stable/060_forget.html"

private data class GuideItemSpec(
    val icon: ImageVector,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int
)

private data class GuideSectionSpec(
    @StringRes val headerRes: Int,
    val items: List<GuideItemSpec>
)

private val TASKS_GUIDE_SECTIONS = listOf(
    GuideSectionSpec(
        headerRes = R.string.operation_backup,
        items = listOf(
            GuideItemSpec(Icons.Outlined.Apps, R.string.tasks_guide_apps_title, R.string.tasks_guide_apps_desc),
            GuideItemSpec(Icons.Outlined.Key, R.string.tasks_guide_softkeystore_title, R.string.tasks_guide_softkeystore_desc),
            GuideItemSpec(Icons.Outlined.Folder, R.string.tasks_guide_files_title, R.string.tasks_guide_files_desc),
            GuideItemSpec(Icons.Outlined.Smartphone, R.string.tasks_guide_device_data_title, R.string.tasks_guide_device_data_desc),
            GuideItemSpec(Icons.AutoMirrored.Outlined.Label, R.string.tasks_guide_tags_title, R.string.tasks_guide_tags_desc)
        )
    ),
    GuideSectionSpec(
        headerRes = R.string.operation_maintenance,
        items = listOf(
            GuideItemSpec(Icons.Outlined.LockOpen, R.string.tasks_guide_unlock_title, R.string.tasks_guide_unlock_desc),
            GuideItemSpec(Icons.Outlined.AutoDelete, R.string.tasks_guide_forget_title, R.string.tasks_guide_forget_desc),
            GuideItemSpec(Icons.Outlined.CleaningServices, R.string.tasks_guide_prune_title, R.string.tasks_guide_prune_desc),
            GuideItemSpec(Icons.AutoMirrored.Outlined.FactCheck, R.string.tasks_guide_check_title, R.string.tasks_guide_check_desc)
        )
    )
)

private val FORGET_GUIDE_SECTIONS = listOf(
    GuideSectionSpec(
        headerRes = R.string.forget_guide_section_how_it_works,
        items = listOf(
            GuideItemSpec(Icons.Outlined.History, R.string.forget_guide_retention_title, R.string.forget_guide_retention_desc),
            GuideItemSpec(Icons.Outlined.Dns, R.string.forget_guide_hosts_title, R.string.forget_guide_hosts_desc),
            GuideItemSpec(Icons.AutoMirrored.Outlined.Label, R.string.forget_guide_tags_title, R.string.forget_guide_tags_desc),
            GuideItemSpec(Icons.Outlined.Layers, R.string.forget_guide_grouping_title, R.string.forget_guide_grouping_desc)
        )
    )
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TasksGuideBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    GuideBottomSheet(
        title = stringResource(R.string.tasks_guide_title),
        subtitle = stringResource(R.string.tasks_guide_subtitle),
        docsUrl = RESTIC_DOCS_URL,
        docsButtonText = stringResource(R.string.tasks_guide_docs_button),
        onDismissRequest = onDismissRequest,
        modifier = modifier
    ) {
        GuideSectionsContent(
            sections = TASKS_GUIDE_SECTIONS,
            calloutDescription = stringResource(R.string.tasks_guide_forget_vs_prune_desc)
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ForgetGuideBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    GuideBottomSheet(
        title = stringResource(R.string.forget_guide_title),
        subtitle = stringResource(R.string.forget_guide_subtitle),
        docsUrl = RESTIC_FORGET_DOCS_URL,
        docsButtonText = stringResource(R.string.forget_guide_docs_button),
        onDismissRequest = onDismissRequest,
        modifier = modifier
    ) {
        GuideSectionsContent(
            sections = FORGET_GUIDE_SECTIONS,
            calloutDescription = stringResource(R.string.forget_guide_forget_vs_prune_desc)
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GuideSectionsContent(
    sections: List<GuideSectionSpec>,
    calloutDescription: String
) {
    sections.forEachIndexed { sectionIndex, section ->
        if (sectionIndex > 0) {
            Spacer(modifier = Modifier.height(16.dp))
        }
        ExpressiveSectionHeader(title = stringResource(section.headerRes))
        ExpressiveCardGroup {
            section.items.forEachIndexed { index, item ->
                GuideItem(
                    icon = item.icon,
                    title = stringResource(item.titleRes),
                    description = stringResource(item.descriptionRes),
                    shapes = ListItemDefaults.segmentedShapes(index = index, count = section.items.size)
                )
            }
        }
    }
    ForgetVsPruneCallout(description = calloutDescription)
}

/**
 * Shared scaffold for the restic guide sheets: title, subtitle, [content], and a docs button.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GuideBottomSheet(
    title: String,
    subtitle: String,
    docsUrl: String,
    docsButtonText: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 12.dp)
            ) {
                content()
            }

            val ctaHeight = ButtonDefaults.MediumContainerHeight
            PinnedSheetActionBar(sheetState = sheetState) {
                FilledTonalButton(
                    onClick = { context.openUrlOrCopy(docsUrl) },
                    shapes = ButtonDefaults.shapesFor(ctaHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(ctaHeight),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = ctaHeight)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = docsButtonText,
                        style = ButtonDefaults.textStyleFor(ctaHeight)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GuideItem(
    icon: ImageVector,
    title: String,
    description: String,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier
) {
    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        colors = expressiveListItemColors(),
        verticalAlignment = Alignment.Top,
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        supportingContent = { Text(text = description) },
        content = { Text(text = title) }
    )
}

/**
 * The "Forget vs. prune" tip shared by both guide sheets.
 */
@Composable
internal fun ForgetVsPruneCallout(description: String) {
    ExpressiveCallout(
        icon = Icons.Outlined.Lightbulb,
        headline = stringResource(R.string.tasks_guide_forget_vs_prune_title),
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.padding(vertical = 12.dp)
    ) {
        Text(text = description)
    }
}
