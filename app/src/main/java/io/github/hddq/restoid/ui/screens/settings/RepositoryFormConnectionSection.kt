@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.RepositoryFormField
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.expressiveListItemColors

@Composable
internal fun RepositoryFormConnectionSection(
    backendType: RepositoryBackendType,
    path: String,
    sftpHost: String,
    sftpPort: String,
    sftpUsername: String,
    sftpPath: String,
    errorField: RepositoryFormField?,
    isBusy: Boolean,
    hasStorageAccess: Boolean,
    hasRcloneConfig: Boolean,
    rcloneRemotes: List<String>,
    onPathChange: (String) -> Unit,
    onSftpHostChange: (String) -> Unit,
    onSftpPortChange: (String) -> Unit,
    onSftpUsernameChange: (String) -> Unit,
    onSftpPathChange: (String) -> Unit,
    onSelectPath: () -> Unit,
    onConfigureRclone: () -> Unit,
    onNewRcloneRemote: () -> Unit,
    onSelectRcloneRemote: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val motionScheme = MaterialTheme.motionScheme
    Column(modifier = modifier.fillMaxWidth()) {
        ExpressiveSectionHeader(title = stringResource(R.string.repo_form_section_connection))
        AnimatedContent(
            targetState = backendType,
            transitionSpec = {
                (fadeIn(animationSpec = motionScheme.fastEffectsSpec()) togetherWith
                    fadeOut(animationSpec = motionScheme.fastEffectsSpec()))
                    .using(
                        SizeTransform(
                            clip = false,
                            sizeAnimationSpec = { _, _ -> motionScheme.defaultSpatialSpec() }
                        )
                    )
            },
            label = "repo_connection_fields"
        ) { targetBackend ->
            ExpressiveCardGroup {
                when (targetBackend) {
                    RepositoryBackendType.SFTP -> SftpConnectionFields(
                        sftpHost = sftpHost,
                        sftpPort = sftpPort,
                        sftpUsername = sftpUsername,
                        sftpPath = sftpPath,
                        errorField = errorField,
                        enabled = !isBusy,
                        onSftpHostChange = onSftpHostChange,
                        onSftpPortChange = onSftpPortChange,
                        onSftpUsernameChange = onSftpUsernameChange,
                        onSftpPathChange = onSftpPathChange
                    )

                    RepositoryBackendType.RCLONE -> RcloneConnectionFields(
                        path = path,
                        isError = errorField == RepositoryFormField.LOCATION,
                        enabled = !isBusy,
                        hasRcloneConfig = hasRcloneConfig,
                        rcloneRemotes = rcloneRemotes,
                        onPathChange = onPathChange,
                        onConfigureRclone = onConfigureRclone,
                        onNewRcloneRemote = onNewRcloneRemote,
                        onSelectRcloneRemote = onSelectRcloneRemote
                    )

                    else -> StandardPathConnectionField(
                        backendType = targetBackend,
                        path = path,
                        isError = errorField == RepositoryFormField.LOCATION,
                        enabled = !isBusy,
                        hasStorageAccess = hasStorageAccess,
                        onPathChange = onPathChange,
                        onSelectPath = onSelectPath
                    )
                }
            }
        }
    }
}

@Composable
private fun SftpConnectionFields(
    sftpHost: String,
    sftpPort: String,
    sftpUsername: String,
    sftpPath: String,
    errorField: RepositoryFormField?,
    enabled: Boolean,
    onSftpHostChange: (String) -> Unit,
    onSftpPortChange: (String) -> Unit,
    onSftpUsernameChange: (String) -> Unit,
    onSftpPathChange: (String) -> Unit
) {
    // A location-wide error (e.g. "repository already exists") marks every SFTP location field.
    fun isError(field: RepositoryFormField) = errorField == field || errorField == RepositoryFormField.LOCATION
    SftpHostPortRow(
        sftpHost = sftpHost,
        sftpPort = sftpPort,
        isHostError = isError(RepositoryFormField.SFTP_HOST),
        isPortError = isError(RepositoryFormField.SFTP_PORT),
        enabled = enabled,
        onSftpHostChange = onSftpHostChange,
        onSftpPortChange = onSftpPortChange
    )
    SftpUsernameRow(
        sftpUsername = sftpUsername,
        isError = isError(RepositoryFormField.SFTP_USERNAME),
        enabled = enabled,
        onSftpUsernameChange = onSftpUsernameChange
    )
    SftpPathRow(
        sftpPath = sftpPath,
        isError = isError(RepositoryFormField.SFTP_PATH),
        enabled = enabled,
        onSftpPathChange = onSftpPathChange
    )
}

@Composable
private fun SftpHostPortRow(
    sftpHost: String,
    sftpPort: String,
    isHostError: Boolean,
    isPortError: Boolean,
    enabled: Boolean,
    onSftpHostChange: (String) -> Unit,
    onSftpPortChange: (String) -> Unit
) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 3),
        colors = expressiveListItemColors()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = sftpHost,
                onValueChange = onSftpHostChange,
                label = { Text(stringResource(R.string.label_sftp_host)) },
                placeholder = { Text(stringResource(R.string.placeholder_sftp_host)) },
                singleLine = true,
                isError = isHostError,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.weight(1f),
                enabled = enabled
            )
            OutlinedTextField(
                value = sftpPort,
                onValueChange = onSftpPortChange,
                label = { Text(stringResource(R.string.label_sftp_port)) },
                placeholder = { Text(stringResource(R.string.placeholder_sftp_port)) },
                singleLine = true,
                isError = isPortError,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.width(96.dp),
                enabled = enabled
            )
        }
    }
}

@Composable
private fun SftpUsernameRow(
    sftpUsername: String,
    isError: Boolean,
    enabled: Boolean,
    onSftpUsernameChange: (String) -> Unit
) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 3),
        colors = expressiveListItemColors()
    ) {
        OutlinedTextField(
            value = sftpUsername,
            onValueChange = onSftpUsernameChange,
            label = { Text(stringResource(R.string.label_sftp_username)) },
            singleLine = true,
            isError = isError,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Ascii,
                autoCorrectEnabled = false,
                capitalization = KeyboardCapitalization.None,
                imeAction = ImeAction.Next
            ),
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled
        )
    }
}

@Composable
private fun SftpPathRow(
    sftpPath: String,
    isError: Boolean,
    enabled: Boolean,
    onSftpPathChange: (String) -> Unit
) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = 2, count = 3),
        colors = expressiveListItemColors()
    ) {
        OutlinedTextField(
            value = sftpPath,
            onValueChange = onSftpPathChange,
            label = { Text(stringResource(R.string.label_sftp_repository_path)) },
            placeholder = { Text(stringResource(R.string.placeholder_sftp_repository_path)) },
            supportingText = { Text(stringResource(R.string.repo_supporting_sftp_path)) },
            singleLine = true,
            isError = isError,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next
            ),
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled
        )
    }
}

@Composable
private fun RcloneConnectionFields(
    path: String,
    isError: Boolean,
    enabled: Boolean,
    hasRcloneConfig: Boolean,
    rcloneRemotes: List<String>,
    onPathChange: (String) -> Unit,
    onConfigureRclone: () -> Unit,
    onNewRcloneRemote: () -> Unit,
    onSelectRcloneRemote: (String) -> Unit
) {
    RcloneConfigRow(
        hasRcloneConfig = hasRcloneConfig,
        rcloneRemotes = rcloneRemotes,
        enabled = enabled,
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
        onConfigureRclone = onConfigureRclone
    )

    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
        colors = expressiveListItemColors()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = path,
                onValueChange = onPathChange,
                label = { Text(stringResource(R.string.label_repository_specification)) },
                placeholder = { Text(stringResource(R.string.repo_hint_rclone)) },
                supportingText = { Text(stringResource(R.string.repo_hint_rclone)) },
                singleLine = true,
                isError = isError,
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled
            )

            RcloneRemotesChipRow(
                rcloneRemotes = rcloneRemotes,
                currentPath = path,
                enabled = enabled,
                onSelectRemote = onSelectRcloneRemote,
                onNewRemote = onNewRcloneRemote
            )
        }
    }
}

@Composable
private fun StandardPathConnectionField(
    backendType: RepositoryBackendType,
    path: String,
    isError: Boolean,
    enabled: Boolean,
    hasStorageAccess: Boolean,
    onPathChange: (String) -> Unit,
    onSelectPath: () -> Unit
) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
        colors = expressiveListItemColors()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = path,
                onValueChange = onPathChange,
                label = {
                    Text(
                        when (backendType) {
                            RepositoryBackendType.LOCAL -> stringResource(R.string.label_path)
                            RepositoryBackendType.REST -> stringResource(R.string.label_rest_server_url)
                            RepositoryBackendType.S3 -> stringResource(R.string.label_s3_endpoint_bucket)
                            RepositoryBackendType.SFTP,
                            RepositoryBackendType.RCLONE -> stringResource(R.string.label_repository_specification)
                        }
                    )
                },
                placeholder = {
                    Text(
                        when (backendType) {
                            RepositoryBackendType.LOCAL -> stringResource(R.string.placeholder_select_directory)
                            RepositoryBackendType.SFTP -> ""
                            RepositoryBackendType.REST -> stringResource(R.string.repo_hint_rest)
                            RepositoryBackendType.S3 -> stringResource(R.string.repo_hint_s3)
                            RepositoryBackendType.RCLONE -> stringResource(R.string.repo_hint_rclone)
                        }
                    )
                },
                supportingText = when (backendType) {
                    RepositoryBackendType.REST -> ({ Text(stringResource(R.string.repo_hint_rest)) })
                    RepositoryBackendType.S3 -> ({ Text(stringResource(R.string.repo_hint_s3)) })
                    else -> null
                },
                singleLine = true,
                isError = isError,
                trailingIcon = if (backendType == RepositoryBackendType.LOCAL) {
                    {
                        IconButton(
                            onClick = onSelectPath,
                            enabled = enabled && hasStorageAccess,
                            shapes = IconButtonDefaults.shapes()
                        ) {
                            Icon(
                                Icons.Default.FolderOpen,
                                contentDescription = stringResource(R.string.cd_select_folder)
                            )
                        }
                    }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled
            )
            if (backendType == RepositoryBackendType.LOCAL && !hasStorageAccess) {
                Text(
                    text = stringResource(R.string.storage_permission_disabled),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun RcloneConfigRow(
    hasRcloneConfig: Boolean,
    rcloneRemotes: List<String>,
    enabled: Boolean,
    shapes: ListItemShapes,
    onConfigureRclone: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    SegmentedListItem(
        onClick = onConfigureRclone,
        enabled = enabled,
        shapes = shapes,
        verticalAlignment = Alignment.CenterVertically,
        colors = if (hasRcloneConfig) {
            expressiveListItemColors()
        } else {
            expressiveListItemColors(
                containerColor = colorScheme.errorContainer,
                contentColor = colorScheme.onErrorContainer,
                leadingContentColor = colorScheme.onErrorContainer,
                trailingContentColor = colorScheme.onErrorContainer,
                supportingContentColor = colorScheme.onErrorContainer.copy(alpha = 0.85f)
            )
        },
        leadingContent = {
            Icon(
                imageVector = if (hasRcloneConfig) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                contentDescription = null,
                tint = if (hasRcloneConfig) colorScheme.primary else colorScheme.onErrorContainer
            )
        },
        supportingContent = {
            val statusText = when {
                hasRcloneConfig && rcloneRemotes.isNotEmpty() -> stringResource(
                    R.string.rclone_config_subtitle_configured,
                    rcloneRemotes.size,
                    rcloneRemotes.joinToString(", ")
                )
                hasRcloneConfig -> stringResource(R.string.rclone_no_remotes_warning)
                else -> stringResource(R.string.rclone_config_subtitle_none)
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null
            )
        },
        content = {
            Text(
                text = stringResource(
                    if (hasRcloneConfig) R.string.rclone_config_title else R.string.rclone_missing_config_title
                ),
                style = MaterialTheme.typography.titleSmallEmphasized
            )
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RcloneRemotesChipRow(
    rcloneRemotes: List<String>,
    currentPath: String,
    enabled: Boolean,
    onSelectRemote: (String) -> Unit,
    onNewRemote: () -> Unit
) {
    val selectedRemote = remember(currentPath) {
        val normalized = currentPath.trim().removePrefix("rclone:")
        if (normalized.contains(":")) normalized.substringBefore(":") else null
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy((-4).dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        rcloneRemotes.forEach { remote ->
            val isSelected = selectedRemote == remote
            ExpressiveSelectableChip(
                label = "$remote:",
                selected = isSelected,
                enabled = enabled,
                onClick = { onSelectRemote(remote) }
            )
        }
        ExpressiveSelectableChip(
            label = stringResource(R.string.rclone_remote_new),
            selected = false,
            enabled = enabled,
            onClick = onNewRemote,
            icon = Icons.Outlined.Add
        )
    }
}
