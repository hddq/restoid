package io.github.hddq.restoid.ui.screens.settings

import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.hddq.restoid.BuildConfig
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.expressiveListItemColors

private data class AboutRowSpec(
    val icon: ImageVector,
    @StringRes val titleRes: Int,
    val supportingText: String? = null,
    val onClick: () -> Unit
)

private val DONATE_LINKS = listOf(
    R.string.donate_github_sponsors to "https://github.com/sponsors/hddq",
    R.string.donate_liberapay to "https://liberapay.com/hddq/"
)

internal fun formatAboutVersionText(
    baseVersionText: String,
    isDebugBuild: Boolean,
    buildGitBranch: String,
    unknownBranchFallback: String
): String {
    if (!isDebugBuild) return baseVersionText
    val branch = buildGitBranch.trim().ifEmpty { unknownBranchFallback }
    return "$baseVersionText • $branch"
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AboutSettings(onNavigateToLicenses: () -> Unit) {
    val context = LocalContext.current
    val versionText = remember(context) {
        val notAvailable = context.getString(R.string.not_available)
        val baseVersion = try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val versionName = packageInfo.versionName ?: notAvailable
            val versionCode = packageInfo.longVersionCode
            "$versionName ($versionCode)"
        } catch (_: Exception) {
            notAvailable
        }
        formatAboutVersionText(
            baseVersionText = baseVersion,
            isDebugBuild = BuildConfig.DEBUG,
            buildGitBranch = BuildConfig.BUILD_GIT_BRANCH,
            unknownBranchFallback = notAvailable
        )
    }
    var showDonateDialog by rememberSaveable { mutableStateOf(false) }
    val launchExternalUrl: (String) -> Unit = { url ->
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    if (showDonateDialog) {
        AlertDialog(
            onDismissRequest = { showDonateDialog = false },
            title = { Text(stringResource(R.string.donate)) },
            text = {
                ExpressiveCardGroup {
                    DONATE_LINKS.forEachIndexed { index, (labelRes, url) ->
                        SegmentedListItem(
                            onClick = {
                                showDonateDialog = false
                                launchExternalUrl(url)
                            },
                            shapes = ListItemDefaults.segmentedShapes(index = index, count = DONATE_LINKS.size),
                            verticalAlignment = Alignment.CenterVertically,
                            colors = expressiveListItemColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ),
                            trailingContent = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = null
                                )
                            },
                            content = { Text(stringResource(labelRes)) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showDonateDialog = false },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    val aboutRows = listOf(
        AboutRowSpec(
            icon = Icons.AutoMirrored.Outlined.Notes,
            titleRes = R.string.open_source_licenses,
            onClick = onNavigateToLicenses
        ),
        AboutRowSpec(
            icon = Icons.Outlined.Translate,
            titleRes = R.string.translate,
            onClick = { launchExternalUrl("https://crowdin.com/project/restoid") }
        ),
        AboutRowSpec(
            icon = Icons.Outlined.Feedback,
            titleRes = R.string.issues_and_feedback,
            onClick = { launchExternalUrl("https://github.com/hddq/restoid/issues/new/choose") }
        ),
        AboutRowSpec(
            icon = Icons.Outlined.FavoriteBorder,
            titleRes = R.string.donate,
            onClick = { showDonateDialog = true }
        ),
        AboutRowSpec(
            icon = Icons.Outlined.Info,
            titleRes = R.string.version_label,
            supportingText = versionText,
            onClick = { launchExternalUrl("https://github.com/hddq/restoid") }
        )
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        ExpressiveSectionHeader(title = stringResource(R.string.about_title))
        ExpressiveCardGroup {
            aboutRows.forEachIndexed { index, row ->
                SegmentedListItem(
                    onClick = row.onClick,
                    shapes = ListItemDefaults.segmentedShapes(index = index, count = aboutRows.size),
                    verticalAlignment = Alignment.CenterVertically,
                    colors = expressiveListItemColors(),
                    leadingContent = {
                        Icon(
                            imageVector = row.icon,
                            contentDescription = null
                        )
                    },
                    supportingContent = row.supportingText?.let { text -> { Text(text) } },
                    content = { Text(stringResource(row.titleRes)) }
                )
            }
        }
    }
}
