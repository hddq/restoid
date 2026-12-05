package io.github.hddq.restoid.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.hddq.restoid.R

private const val RESTIC_FORGET_DOCS_URL = "https://restic.readthedocs.io/en/stable/060_forget.html"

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
        ExpressiveSectionHeader(title = stringResource(R.string.forget_guide_section_how_it_works))
        ExpressiveCardGroup {
            GuideItem(
                icon = Icons.Outlined.History,
                title = stringResource(R.string.forget_guide_retention_title),
                description = stringResource(R.string.forget_guide_retention_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 4)
            )
            GuideItem(
                icon = Icons.Outlined.Dns,
                title = stringResource(R.string.forget_guide_hosts_title),
                description = stringResource(R.string.forget_guide_hosts_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 4)
            )
            GuideItem(
                icon = Icons.AutoMirrored.Outlined.Label,
                title = stringResource(R.string.forget_guide_tags_title),
                description = stringResource(R.string.forget_guide_tags_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 2, count = 4)
            )
            GuideItem(
                icon = Icons.Outlined.Layers,
                title = stringResource(R.string.forget_guide_grouping_title),
                description = stringResource(R.string.forget_guide_grouping_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 3, count = 4)
            )
        }

        ForgetVsPruneCallout(description = stringResource(R.string.forget_guide_forget_vs_prune_desc))
    }
}
