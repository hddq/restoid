@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.RepositoryFormField
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.PasswordTextField
import io.github.hddq.restoid.ui.components.SshPrivateKeyField
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.settings.SftpAuthMethod

@Composable
internal fun RepositoryFormAuthSection(
    backendType: RepositoryBackendType,
    password: String,
    sftpAuthMethod: SftpAuthMethod,
    sftpPassword: String,
    sftpKey: String,
    sftpKeyPassphrase: String,
    restUsername: String,
    restPassword: String,
    s3AccessKeyId: String,
    s3SecretAccessKey: String,
    savePassword: Boolean,
    errorMessage: String?,
    errorField: RepositoryFormField?,
    isBusy: Boolean,
    onPasswordChange: (String) -> Unit,
    onSftpAuthMethodChange: (SftpAuthMethod) -> Unit,
    onSftpPasswordChange: (String) -> Unit,
    onSftpKeyChange: (String) -> Unit,
    onSftpKeyImportError: (String) -> Unit,
    onSftpKeyPassphraseChange: (String) -> Unit,
    onRestUsernameChange: (String) -> Unit,
    onRestPasswordChange: (String) -> Unit,
    onS3AccessKeyIdChange: (String) -> Unit,
    onS3SecretAccessKeyChange: (String) -> Unit,
    onSavePasswordChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val motionScheme = MaterialTheme.motionScheme
    val hasBackendAuthRow = backendType == RepositoryBackendType.SFTP ||
        backendType == RepositoryBackendType.REST ||
        backendType == RepositoryBackendType.S3
    val authRowCount = if (hasBackendAuthRow) 3 else 2

    Column(modifier = modifier.fillMaxWidth()) {
        ExpressiveSectionHeader(title = stringResource(R.string.repo_form_section_authentication))
        ExpressiveCardGroup(
            modifier = Modifier.animateContentSize(
                animationSpec = motionScheme.defaultSpatialSpec()
            )
        ) {
            RepositoryPasswordRow(
                password = password,
                isSftpBackend = backendType == RepositoryBackendType.SFTP,
                isError = errorField == RepositoryFormField.PASSWORD,
                enabled = !isBusy,
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = authRowCount),
                onPasswordChange = onPasswordChange
            )

            when (backendType) {
                RepositoryBackendType.SFTP -> SftpAuthRow(
                    sftpAuthMethod = sftpAuthMethod,
                    sftpPassword = sftpPassword,
                    sftpKey = sftpKey,
                    sftpKeyPassphrase = sftpKeyPassphrase,
                    sftpKeyErrorMessage = errorMessage.takeIf { errorField == RepositoryFormField.SFTP_KEY },
                    enabled = !isBusy,
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = authRowCount),
                    onSftpAuthMethodChange = onSftpAuthMethodChange,
                    onSftpPasswordChange = onSftpPasswordChange,
                    onSftpKeyChange = onSftpKeyChange,
                    onSftpKeyImportError = onSftpKeyImportError,
                    onSftpKeyPassphraseChange = onSftpKeyPassphraseChange
                )

                RepositoryBackendType.REST -> RestAuthRow(
                    restUsername = restUsername,
                    restPassword = restPassword,
                    isError = errorField == RepositoryFormField.CREDENTIALS,
                    enabled = !isBusy,
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = authRowCount),
                    onRestUsernameChange = onRestUsernameChange,
                    onRestPasswordChange = onRestPasswordChange
                )

                RepositoryBackendType.S3 -> S3AuthRow(
                    s3AccessKeyId = s3AccessKeyId,
                    s3SecretAccessKey = s3SecretAccessKey,
                    isError = errorField == RepositoryFormField.CREDENTIALS,
                    enabled = !isBusy,
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = authRowCount),
                    onS3AccessKeyIdChange = onS3AccessKeyIdChange,
                    onS3SecretAccessKeyChange = onS3SecretAccessKeyChange
                )

                RepositoryBackendType.LOCAL,
                RepositoryBackendType.RCLONE -> Unit
            }

            val hasCredentialsToSave = password.isNotBlank() || when (backendType) {
                RepositoryBackendType.SFTP -> sftpPassword.isNotBlank() || sftpKey.isNotBlank()
                RepositoryBackendType.REST -> restUsername.isNotBlank() && restPassword.isNotBlank()
                RepositoryBackendType.S3 -> s3AccessKeyId.isNotBlank() && s3SecretAccessKey.isNotBlank()
                RepositoryBackendType.LOCAL,
                RepositoryBackendType.RCLONE -> false
            }

            SavePasswordRow(
                backendType = backendType,
                savePassword = savePassword,
                enabled = !isBusy && hasCredentialsToSave,
                shapes = ListItemDefaults.segmentedShapes(index = authRowCount - 1, count = authRowCount),
                onSavePasswordChange = onSavePasswordChange
            )
        }
    }
}

@Composable
internal fun RepositoryFormEnvVarsSection(
    visible: Boolean,
    environmentVariablesRaw: String,
    isError: Boolean,
    isBusy: Boolean,
    onEnvironmentVariablesChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val motionScheme = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = expandVertically(animationSpec = motionScheme.defaultSpatialSpec()) +
            fadeIn(animationSpec = motionScheme.fastEffectsSpec()),
        exit = shrinkVertically(animationSpec = motionScheme.fastSpatialSpec()) +
            fadeOut(animationSpec = motionScheme.fastEffectsSpec())
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            ExpressiveSectionHeader(title = stringResource(R.string.label_environment_variables))
            ExpressiveCardGroup {
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                    colors = expressiveListItemColors()
                ) {
                    OutlinedTextField(
                        value = environmentVariablesRaw,
                        onValueChange = onEnvironmentVariablesChange,
                        label = { Text(stringResource(R.string.label_environment_variables)) },
                        placeholder = { Text(stringResource(R.string.placeholder_environment_variables)) },
                        minLines = 3,
                        maxLines = 6,
                        isError = isError,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isBusy
                    )
                }
            }
        }
    }
}

@Composable
private fun RepositoryPasswordRow(
    password: String,
    isSftpBackend: Boolean,
    isError: Boolean,
    enabled: Boolean,
    shapes: ListItemShapes,
    onPasswordChange: (String) -> Unit
) {
    SegmentedListItem(
        shapes = shapes,
        colors = expressiveListItemColors()
    ) {
        PasswordTextField(
            value = password,
            onValueChange = onPasswordChange,
            label = stringResource(R.string.label_repository_password),
            supportingText = {
                val explanationRes = if (isSftpBackend) {
                    R.string.repository_password_explanation
                } else {
                    R.string.repository_password_explanation_general
                }
                Text(stringResource(explanationRes))
            },
            isError = isError,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled
        )
    }
}

@Composable
private fun SftpAuthRow(
    sftpAuthMethod: SftpAuthMethod,
    sftpPassword: String,
    sftpKey: String,
    sftpKeyPassphrase: String,
    sftpKeyErrorMessage: String?,
    enabled: Boolean,
    shapes: ListItemShapes,
    onSftpAuthMethodChange: (SftpAuthMethod) -> Unit,
    onSftpPasswordChange: (String) -> Unit,
    onSftpKeyChange: (String) -> Unit,
    onSftpKeyImportError: (String) -> Unit,
    onSftpKeyPassphraseChange: (String) -> Unit
) {
    val motionScheme = MaterialTheme.motionScheme
    SegmentedListItem(
        shapes = shapes,
        colors = expressiveListItemColors()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.label_sftp_authentication_method),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SftpAuthMethodToggleGroup(
                sftpAuthMethod = sftpAuthMethod,
                enabled = enabled,
                onSftpAuthMethodChange = onSftpAuthMethodChange
            )

            AnimatedContent(
                targetState = sftpAuthMethod,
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
                label = "sftp_auth_method_fields"
            ) { authMethod ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (authMethod == SftpAuthMethod.PASSWORD) {
                        PasswordTextField(
                            value = sftpPassword,
                            onValueChange = onSftpPasswordChange,
                            label = stringResource(R.string.label_sftp_password),
                            modifier = Modifier.fillMaxWidth(),
                            enabled = enabled
                        )
                    } else {
                        SftpKeyFields(
                            sftpKey = sftpKey,
                            sftpKeyPassphrase = sftpKeyPassphrase,
                            errorMessage = sftpKeyErrorMessage,
                            enabled = enabled,
                            onSftpKeyChange = onSftpKeyChange,
                            onSftpKeyImportError = onSftpKeyImportError,
                            onSftpKeyPassphraseChange = onSftpKeyPassphraseChange
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SftpAuthMethodToggleGroup(
    sftpAuthMethod: SftpAuthMethod,
    enabled: Boolean,
    onSftpAuthMethodChange: (SftpAuthMethod) -> Unit
) {
    ButtonGroup(
        overflowIndicator = {},
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        val passwordSelected = sftpAuthMethod == SftpAuthMethod.PASSWORD
        customItem(
            buttonGroupContent = {
                val interactionSource = remember { MutableInteractionSource() }
                ToggleButton(
                    checked = passwordSelected,
                    onCheckedChange = { if (it) onSftpAuthMethodChange(SftpAuthMethod.PASSWORD) },
                    enabled = enabled,
                    interactionSource = interactionSource,
                    shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                    modifier = Modifier
                        .weight(1f)
                        .animateWidth(interactionSource)
                ) {
                    Icon(
                        imageVector = if (passwordSelected) Icons.Filled.Check else Icons.Outlined.Password,
                        contentDescription = null,
                        modifier = Modifier.size(ToggleButtonDefaults.IconSize)
                    )
                    Spacer(modifier = Modifier.width(ToggleButtonDefaults.IconSpacing))
                    Text(
                        text = stringResource(R.string.label_password),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            menuContent = {}
        )

        val keySelected = sftpAuthMethod == SftpAuthMethod.KEY
        customItem(
            buttonGroupContent = {
                val interactionSource = remember { MutableInteractionSource() }
                ToggleButton(
                    checked = keySelected,
                    onCheckedChange = { if (it) onSftpAuthMethodChange(SftpAuthMethod.KEY) },
                    enabled = enabled,
                    interactionSource = interactionSource,
                    shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                    modifier = Modifier
                        .weight(1f)
                        .animateWidth(interactionSource)
                ) {
                    Icon(
                        imageVector = if (keySelected) Icons.Filled.Check else Icons.Outlined.Key,
                        contentDescription = null,
                        modifier = Modifier.size(ToggleButtonDefaults.IconSize)
                    )
                    Spacer(modifier = Modifier.width(ToggleButtonDefaults.IconSpacing))
                    Text(
                        text = stringResource(R.string.label_sftp_ssh_key),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            menuContent = {}
        )
    }
}

@Composable
private fun SftpKeyFields(
    sftpKey: String,
    sftpKeyPassphrase: String,
    errorMessage: String?,
    enabled: Boolean,
    onSftpKeyChange: (String) -> Unit,
    onSftpKeyImportError: (String) -> Unit,
    onSftpKeyPassphraseChange: (String) -> Unit
) {
    val showKeyError = errorMessage != null
    SshPrivateKeyField(
        value = sftpKey,
        onValueChange = onSftpKeyChange,
        onImportError = onSftpKeyImportError,
        label = stringResource(R.string.label_sftp_private_key),
        placeholder = stringResource(R.string.placeholder_sftp_private_key),
        isError = showKeyError,
        supportingText = if (showKeyError) {
            { Text(errorMessage.orEmpty()) }
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled
    )
    val sftpKeyPassphraseState = rememberTextFieldState(initialText = sftpKeyPassphrase)
    val currentPassphrase by rememberUpdatedState(sftpKeyPassphrase)
    val currentOnPassphraseChange by rememberUpdatedState(onSftpKeyPassphraseChange)
    LaunchedEffect(sftpKeyPassphraseState) {
        snapshotFlow { sftpKeyPassphraseState.text.toString() }
            .collect { text ->
                if (text != currentPassphrase) {
                    currentOnPassphraseChange(text)
                }
            }
    }
    LaunchedEffect(sftpKeyPassphrase) {
        if (sftpKeyPassphraseState.text.toString() != sftpKeyPassphrase) {
            sftpKeyPassphraseState.setTextAndPlaceCursorAtEnd(sftpKeyPassphrase)
        }
    }
    OutlinedSecureTextField(
        state = sftpKeyPassphraseState,
        label = { Text(stringResource(R.string.label_sftp_key_passphrase_optional)) },
        textObfuscationMode = TextObfuscationMode.Hidden,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled
    )
}

@Composable
private fun RestAuthRow(
    restUsername: String,
    restPassword: String,
    isError: Boolean,
    enabled: Boolean,
    shapes: ListItemShapes,
    onRestUsernameChange: (String) -> Unit,
    onRestPasswordChange: (String) -> Unit
) {
    SegmentedListItem(
        shapes = shapes,
        colors = expressiveListItemColors()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = restUsername,
                onValueChange = onRestUsernameChange,
                label = { Text(stringResource(R.string.label_rest_username)) },
                singleLine = true,
                isError = isError,
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled
            )
            PasswordTextField(
                value = restPassword,
                onValueChange = onRestPasswordChange,
                label = stringResource(R.string.label_rest_password),
                isError = isError,
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled
            )
        }
    }
}

@Composable
private fun S3AuthRow(
    s3AccessKeyId: String,
    s3SecretAccessKey: String,
    isError: Boolean,
    enabled: Boolean,
    shapes: ListItemShapes,
    onS3AccessKeyIdChange: (String) -> Unit,
    onS3SecretAccessKeyChange: (String) -> Unit
) {
    SegmentedListItem(
        shapes = shapes,
        colors = expressiveListItemColors()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = s3AccessKeyId,
                onValueChange = onS3AccessKeyIdChange,
                label = { Text(stringResource(R.string.label_s3_access_key_id)) },
                singleLine = true,
                isError = isError,
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled
            )
            PasswordTextField(
                value = s3SecretAccessKey,
                onValueChange = onS3SecretAccessKeyChange,
                label = stringResource(R.string.label_s3_secret_access_key),
                isError = isError,
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled
            )
        }
    }
}

@Composable
private fun SavePasswordRow(
    backendType: RepositoryBackendType,
    savePassword: Boolean,
    enabled: Boolean,
    shapes: ListItemShapes,
    onSavePasswordChange: (Boolean) -> Unit
) {
    val savePasswordLabel = when (backendType) {
        RepositoryBackendType.SFTP,
        RepositoryBackendType.REST,
        RepositoryBackendType.S3,
        RepositoryBackendType.RCLONE -> stringResource(R.string.action_save_passwords)
        else -> stringResource(R.string.action_save_password)
    }

    SegmentedListItem(
        onClick = { onSavePasswordChange(!savePassword) },
        enabled = enabled,
        shapes = shapes,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                imageVector = Icons.Outlined.Key,
                contentDescription = null,
                tint = when {
                    !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    savePassword -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        },
        trailingContent = {
            Switch(
                checked = savePassword,
                onCheckedChange = onSavePasswordChange,
                enabled = enabled,
                thumbContent = if (savePassword) {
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
        content = { Text(text = savePasswordLabel) }
    )
}
