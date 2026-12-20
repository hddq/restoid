package io.github.hddq.restoid.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R

private const val RESTIC_DOCS_URL = "https://restic.readthedocs.io/en/stable/"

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
        ExpressiveSectionHeader(title = stringResource(R.string.operation_backup))
        ExpressiveCardGroup {
            GuideItem(
                icon = Icons.Outlined.Apps,
                title = stringResource(R.string.tasks_guide_apps_title),
                description = stringResource(R.string.tasks_guide_apps_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 5)
            )
            GuideItem(
                icon = Icons.Outlined.Key,
                title = stringResource(R.string.tasks_guide_softkeystore_title),
                description = stringResource(R.string.tasks_guide_softkeystore_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 5)
            )
            GuideItem(
                icon = Icons.Outlined.Folder,
                title = stringResource(R.string.tasks_guide_files_title),
                description = stringResource(R.string.tasks_guide_files_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 2, count = 5)
            )
            GuideItem(
                icon = Icons.Outlined.Smartphone,
                title = stringResource(R.string.tasks_guide_device_data_title),
                description = stringResource(R.string.tasks_guide_device_data_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 3, count = 5)
            )
            GuideItem(
                icon = Icons.AutoMirrored.Outlined.Label,
                title = stringResource(R.string.tasks_guide_tags_title),
                description = stringResource(R.string.tasks_guide_tags_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 4, count = 5)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        ExpressiveSectionHeader(title = stringResource(R.string.operation_maintenance))
        ExpressiveCardGroup {
            GuideItem(
                icon = Icons.Outlined.LockOpen,
                title = stringResource(R.string.tasks_guide_unlock_title),
                description = stringResource(R.string.tasks_guide_unlock_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 4)
            )
            GuideItem(
                icon = Icons.Outlined.AutoDelete,
                title = stringResource(R.string.tasks_guide_forget_title),
                description = stringResource(R.string.tasks_guide_forget_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 4)
            )
            GuideItem(
                icon = Icons.Outlined.CleaningServices,
                title = stringResource(R.string.tasks_guide_prune_title),
                description = stringResource(R.string.tasks_guide_prune_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 2, count = 4)
            )
            GuideItem(
                icon = Icons.AutoMirrored.Outlined.FactCheck,
                title = stringResource(R.string.tasks_guide_check_title),
                description = stringResource(R.string.tasks_guide_check_desc),
                shapes = ListItemDefaults.segmentedShapes(index = 3, count = 4)
            )
        }

        ForgetVsPruneCallout(description = stringResource(R.string.tasks_guide_forget_vs_prune_desc))
    }
}
