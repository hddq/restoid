package io.github.hddq.restoid.ui.screens.settings

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.hddq.restoid.BuildConfig
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.expressiveListItemColors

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
    val githubIntent = remember { Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/hddq/restoid")) }
    val issuesIntent = remember { Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/hddq/restoid/issues/new/choose")) }
    val crowdinIntent = remember { Intent(Intent.ACTION_VIEW, Uri.parse("https://crowdin.com/project/restoid")) }
    val githubSponsorsIntent = remember { Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/sponsors/hddq")) }
    val liberapayIntent = remember { Intent(Intent.ACTION_VIEW, Uri.parse("https://liberapay.com/hddq/")) }
    var showDonateDialog by rememberSaveable { mutableStateOf(false) }
    val launchExternalIntent = remember(context) {
        { intent: Intent ->
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                // No handler available or unable to open this intent.
            }
        }
    }

    if (showDonateDialog) {
        AlertDialog(
            onDismissRequest = { showDonateDialog = false },
            title = { Text(stringResource(R.string.donate)) },
            text = {
                ExpressiveCardGroup {
                    SegmentedListItem(
                        onClick = {
                            showDonateDialog = false
                            launchExternalIntent(githubSponsorsIntent)
                        },
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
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
                        content = { Text(stringResource(R.string.donate_github_sponsors)) }
                    )

                    SegmentedListItem(
                        onClick = {
                            showDonateDialog = false
                            launchExternalIntent(liberapayIntent)
                        },
                        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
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
                        content = { Text(stringResource(R.string.donate_liberapay)) }
                    )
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

    Column(modifier = Modifier.fillMaxWidth()) {
        ExpressiveSectionHeader(title = stringResource(R.string.about_title))
        ExpressiveCardGroup {
            SegmentedListItem(
                onClick = onNavigateToLicenses,
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 5),
                verticalAlignment = Alignment.CenterVertically,
                colors = expressiveListItemColors(),
                leadingContent = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Notes,
                        contentDescription = null
                    )
                },
                content = { Text(stringResource(R.string.open_source_licenses)) }
            )

            SegmentedListItem(
                onClick = { launchExternalIntent(crowdinIntent) },
                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 5),
                verticalAlignment = Alignment.CenterVertically,
                colors = expressiveListItemColors(),
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.Translate,
                        contentDescription = null
                    )
                },
                content = { Text(stringResource(R.string.translate)) }
            )

            SegmentedListItem(
                onClick = { launchExternalIntent(issuesIntent) },
                shapes = ListItemDefaults.segmentedShapes(index = 2, count = 5),
                verticalAlignment = Alignment.CenterVertically,
                colors = expressiveListItemColors(),
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.Feedback,
                        contentDescription = null
                    )
                },
                content = { Text(stringResource(R.string.issues_and_feedback)) }
            )

            SegmentedListItem(
                onClick = { showDonateDialog = true },
                shapes = ListItemDefaults.segmentedShapes(index = 3, count = 5),
                verticalAlignment = Alignment.CenterVertically,
                colors = expressiveListItemColors(),
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.FavoriteBorder,
                        contentDescription = null
                    )
                },
                content = { Text(stringResource(R.string.donate)) }
            )

            SegmentedListItem(
                onClick = { launchExternalIntent(githubIntent) },
                shapes = ListItemDefaults.segmentedShapes(index = 4, count = 5),
                verticalAlignment = Alignment.CenterVertically,
                colors = expressiveListItemColors(),
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null
                    )
                },
                supportingContent = { Text(versionText) },
                content = { Text(stringResource(R.string.version_label)) }
            )
        }
    }
}
