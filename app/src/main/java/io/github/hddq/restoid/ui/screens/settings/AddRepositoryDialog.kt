@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AddRepositoryState
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.ui.components.SshPrivateKeyField
import io.github.hddq.restoid.ui.settings.AddRepoUiState
import io.github.hddq.restoid.ui.settings.SftpAuthMethod
import io.github.hddq.restoid.util.SftpRepositorySpec

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddRepositoryDialog(
    uiState: AddRepoUiState,
    hasRcloneConfig: Boolean = false,
    rcloneRemotes: List<String> = emptyList(),
    onConfigureRclone: () -> Unit = {},
    onDismiss: () -> Unit,
    onBackendTypeChange: (RepositoryBackendType) -> Unit,
    onPathChange: (String) -> Unit,
    onSftpHostChange: (String) -> Unit,
    onSftpPortChange: (String) -> Unit,
    onSftpUsernameChange: (String) -> Unit,
    onSftpPathChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSftpPasswordChange: (String) -> Unit,
    onSftpKeyChange: (String) -> Unit,
    onSftpKeyImportError: (String) -> Unit,
    onSftpKeyPassphraseChange: (String) -> Unit,
    onSftpAuthMethodChange: (SftpAuthMethod) -> Unit,
    onS3AccessKeyIdChange: (String) -> Unit,
    onS3SecretAccessKeyChange: (String) -> Unit,
    onRestUsernameChange: (String) -> Unit,
    onRestPasswordChange: (String) -> Unit,
    onEnvironmentVariablesChange: (String) -> Unit,
    onSavePasswordChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onSelectPath: () -> Unit,
    hasStorageAccess: Boolean = true
) {
    var repositoryPasswordVisible by remember { mutableStateOf(false) }
    var sftpPasswordVisible by remember { mutableStateOf(false) }
    var s3SecretAccessKeyVisible by remember { mutableStateOf(false) }
    var restPasswordVisible by remember { mutableStateOf(false) }
    var backendExpanded by remember { mutableStateOf(false) }
    val isBusy = uiState.state is AddRepositoryState.Initializing
    val hasIncompleteRestCredentials =
        uiState.backendType == RepositoryBackendType.REST &&
            (uiState.restUsername.isBlank() != uiState.restPassword.isBlank())
    val hasIncompleteS3Credentials =
        uiState.backendType == RepositoryBackendType.S3 &&
            (uiState.s3AccessKeyId.isBlank() != uiState.s3SecretAccessKey.isBlank())
    val hasIncompleteSftpCredentials =
        uiState.backendType == RepositoryBackendType.SFTP &&
            uiState.sftpAuthMethod == SftpAuthMethod.KEY && uiState.sftpKey.isBlank()
            
    val hasSftpSpec = uiState.backendType == RepositoryBackendType.SFTP &&
        SftpRepositorySpec.build(
            host = uiState.sftpHost,
            port = uiState.sftpPort,
            user = uiState.sftpUsername,
            path = uiState.sftpPath
        ) is SftpRepositorySpec.Result.Success

    val canConfirm = !isBusy &&
        (if (uiState.backendType == RepositoryBackendType.SFTP) {
            hasSftpSpec
        } else {
            uiState.path.isNotBlank()
        }) &&
        (uiState.backendType != RepositoryBackendType.LOCAL || hasStorageAccess) &&
        uiState.password.isNotBlank() &&
        (uiState.backendType != RepositoryBackendType.RCLONE || hasRcloneConfig) &&
        !hasIncompleteRestCredentials &&
        !hasIncompleteS3Credentials &&
        !hasIncompleteSftpCredentials

    val backendOptions = listOf(
        RepositoryBackendType.LOCAL,
        RepositoryBackendType.SFTP,
        RepositoryBackendType.REST,
        RepositoryBackendType.S3,
        RepositoryBackendType.RCLONE
    )

    val selectedBackendLabel = when (uiState.backendType) {
        RepositoryBackendType.LOCAL -> stringResource(R.string.repo_backend_local)
        RepositoryBackendType.SFTP -> stringResource(R.string.repo_backend_sftp)
        RepositoryBackendType.REST -> stringResource(R.string.repo_backend_rest)
        RepositoryBackendType.S3 -> stringResource(R.string.repo_backend_s3)
        RepositoryBackendType.RCLONE -> stringResource(R.string.repo_backend_rclone)
    }

    val pathPlaceholder = when (uiState.backendType) {
        RepositoryBackendType.LOCAL -> stringResource(R.string.placeholder_select_directory)
        RepositoryBackendType.SFTP -> ""
        RepositoryBackendType.REST -> stringResource(R.string.repo_hint_rest)
        RepositoryBackendType.S3 -> stringResource(R.string.repo_hint_s3)
        RepositoryBackendType.RCLONE -> stringResource(R.string.repo_hint_rclone)
    }

    val savePasswordLabel = when (uiState.backendType) {
        RepositoryBackendType.SFTP,
        RepositoryBackendType.REST,
        RepositoryBackendType.S3,
        RepositoryBackendType.RCLONE -> stringResource(R.string.action_save_passwords)
        else -> stringResource(R.string.action_save_password)
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text(stringResource(R.string.dialog_add_repository_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExposedDropdownMenuBox(
                    expanded = backendExpanded,
                    onExpandedChange = { if (!isBusy) backendExpanded = !backendExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedBackendLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.label_repository_type)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = backendExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                        enabled = !isBusy
                    )

                    ExposedDropdownMenu(
                        expanded = backendExpanded,
                        onDismissRequest = { backendExpanded = false }
                    ) {
                        backendOptions.forEach { backend ->
                            val label = when (backend) {
                                RepositoryBackendType.LOCAL -> stringResource(R.string.repo_backend_local)
                                RepositoryBackendType.SFTP -> stringResource(R.string.repo_backend_sftp)
                                RepositoryBackendType.REST -> stringResource(R.string.repo_backend_rest)
                                RepositoryBackendType.S3 -> stringResource(R.string.repo_backend_s3)
                                RepositoryBackendType.RCLONE -> stringResource(R.string.repo_backend_rclone)
                            }

                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    onBackendTypeChange(backend)
                                    backendExpanded = false
                                }
                            )
                        }
                    }
                }

                if (uiState.backendType == RepositoryBackendType.RCLONE) {
                    Surface(
                        color = if (hasRcloneConfig) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                        },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = if (hasRcloneConfig) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                                        contentDescription = null,
                                        tint = if (hasRcloneConfig) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(end = 12.dp)
                                    )
                                    Column {
                                        Text(
                                            text = if (hasRcloneConfig) stringResource(R.string.rclone_config_title) else stringResource(R.string.rclone_missing_config_title),
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        val statusText = if (hasRcloneConfig && rcloneRemotes.isNotEmpty()) {
                                            stringResource(R.string.rclone_config_subtitle_configured, rcloneRemotes.size, rcloneRemotes.joinToString(", "))
                                        } else if (hasRcloneConfig) {
                                            stringResource(R.string.rclone_no_remotes_warning)
                                        } else {
                                            stringResource(R.string.rclone_config_subtitle_none)
                                        }
                                        Text(
                                            text = statusText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                FilledTonalButton(
                                    onClick = onConfigureRclone,
                                    enabled = !isBusy,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    shapes = ButtonDefaults.shapes()
                                ) {
                                    Text(
                                        text = if (hasRcloneConfig) stringResource(R.string.action_edit_config) else stringResource(R.string.action_load_config)
                                    )
                                }
                            }

                            if (hasRcloneConfig && rcloneRemotes.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = stringResource(R.string.rclone_select_remote) + ":",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.align(Alignment.CenterVertically).padding(end = 4.dp)
                                    )
                                    rcloneRemotes.forEach { remote ->
                                        SuggestionChip(
                                            onClick = {
                                                val pathWithoutPrefix = uiState.path.removePrefix("rclone:")
                                                val pathSuffix = if (pathWithoutPrefix.contains(":")) {
                                                    pathWithoutPrefix.substringAfter(":")
                                                } else {
                                                    pathWithoutPrefix
                                                }
                                                onPathChange("$remote:$pathSuffix")
                                            },
                                            label = { Text("$remote:") },
                                            colors = SuggestionChipDefaults.suggestionChipColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (uiState.backendType == RepositoryBackendType.SFTP) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = uiState.sftpHost,
                            onValueChange = onSftpHostChange,
                            label = { Text(stringResource(R.string.label_sftp_host)) },
                            placeholder = { Text(stringResource(R.string.placeholder_sftp_host)) },
                            singleLine = true,
                            isError = uiState.state is AddRepositoryState.Error,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                            modifier = Modifier.weight(1f),
                            enabled = !isBusy
                        )
                        OutlinedTextField(
                            value = uiState.sftpPort,
                            onValueChange = onSftpPortChange,
                            label = { Text(stringResource(R.string.label_sftp_port)) },
                            placeholder = { Text(stringResource(R.string.placeholder_sftp_port)) },
                            singleLine = true,
                            isError = uiState.state is AddRepositoryState.Error,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                            modifier = Modifier.width(96.dp),
                            enabled = !isBusy
                        )
                    }

                    OutlinedTextField(
                        value = uiState.sftpUsername,
                        onValueChange = onSftpUsernameChange,
                        label = { Text(stringResource(R.string.label_sftp_username)) },
                        singleLine = true,
                        isError = uiState.state is AddRepositoryState.Error,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Ascii,
                            autoCorrectEnabled = false,
                            capitalization = KeyboardCapitalization.None,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isBusy
                    )

                    OutlinedTextField(
                        value = uiState.sftpPath,
                        onValueChange = onSftpPathChange,
                        label = { Text(stringResource(R.string.label_sftp_repository_path)) },
                        placeholder = { Text(stringResource(R.string.placeholder_sftp_repository_path)) },
                        supportingText = { Text(stringResource(R.string.repo_supporting_sftp_path)) },
                        singleLine = true,
                        isError = uiState.state is AddRepositoryState.Error,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isBusy
                    )
                } else {
                    OutlinedTextField(
                        value = uiState.path,
                        onValueChange = onPathChange,
                        label = {
                            Text(
                                if (uiState.backendType == RepositoryBackendType.LOCAL) {
                                    stringResource(R.string.label_path)
                                } else {
                                    stringResource(R.string.label_repository_specification)
                                }
                            )
                        },
                        placeholder = { Text(pathPlaceholder) },
                        supportingText = if (uiState.backendType == RepositoryBackendType.RCLONE) {
                            { Text(stringResource(R.string.repo_hint_rclone)) }
                        } else null,
                        singleLine = true,
                        isError = uiState.state is AddRepositoryState.Error,
                        trailingIcon = {
                            if (uiState.backendType == RepositoryBackendType.LOCAL) {
                                IconButton(onClick = onSelectPath, enabled = !isBusy && hasStorageAccess, shapes = IconButtonDefaults.shapes()) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = stringResource(R.string.cd_select_folder))
                                }
                            } else if (uiState.backendType == RepositoryBackendType.RCLONE) {
                                IconButton(onClick = onConfigureRclone, enabled = !isBusy, shapes = IconButtonDefaults.shapes()) {
                                    Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.rclone_config_title))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isBusy
                    )
                    if (uiState.backendType == RepositoryBackendType.LOCAL && !hasStorageAccess) {
                        Text(
                            text = stringResource(R.string.storage_permission_disabled),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(start = 16.dp, top = 4.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = uiState.password,
                    onValueChange = onPasswordChange,
                    label = { Text(stringResource(R.string.label_repository_password)) },
                    supportingText = {
                        val explanationRes = if (uiState.backendType == RepositoryBackendType.SFTP) {
                            R.string.repository_password_explanation
                        } else {
                            R.string.repository_password_explanation_general
                        }
                        Text(stringResource(explanationRes))
                    },
                    singleLine = true,
                    visualTransformation = if (repositoryPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        val image = if (repositoryPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility
                        val description = if (repositoryPasswordVisible) stringResource(R.string.cd_hide_password) else stringResource(R.string.cd_show_password)
                        IconButton(onClick = { repositoryPasswordVisible = !repositoryPasswordVisible }, enabled = !isBusy, shapes = IconButtonDefaults.shapes()) {
                            Icon(imageVector = image, contentDescription = description)
                        }
                    },
                    isError = uiState.state is AddRepositoryState.Error,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isBusy
                )

                if (uiState.backendType == RepositoryBackendType.SFTP) {
                    Text(
                        text = stringResource(R.string.label_sftp_authentication_method),
                        style = MaterialTheme.typography.bodySmall, 
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { if (!isBusy) onSftpAuthMethodChange(SftpAuthMethod.PASSWORD) }) {
                            RadioButton(
                                selected = uiState.sftpAuthMethod == SftpAuthMethod.PASSWORD,
                                onClick = { onSftpAuthMethodChange(SftpAuthMethod.PASSWORD) },
                                enabled = !isBusy
                            )
                            Text(stringResource(R.string.label_password))
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { if (!isBusy) onSftpAuthMethodChange(SftpAuthMethod.KEY) }) {
                            RadioButton(
                                selected = uiState.sftpAuthMethod == SftpAuthMethod.KEY,
                                onClick = { onSftpAuthMethodChange(SftpAuthMethod.KEY) },
                                enabled = !isBusy
                            )
                            Text(stringResource(R.string.label_sftp_ssh_key))
                        }
                    }

                    if (uiState.sftpAuthMethod == SftpAuthMethod.PASSWORD) {
                        OutlinedTextField(
                            value = uiState.sftpPassword,
                            onValueChange = onSftpPasswordChange,
                            label = { Text(stringResource(R.string.label_sftp_password)) },
                            singleLine = true,
                            visualTransformation = if (sftpPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                val image = if (sftpPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility
                                val description = if (sftpPasswordVisible) stringResource(R.string.cd_hide_password) else stringResource(R.string.cd_show_password)
                                IconButton(onClick = { sftpPasswordVisible = !sftpPasswordVisible }, enabled = !isBusy, shapes = IconButtonDefaults.shapes()) {
                                    Icon(imageVector = image, contentDescription = description)
                                }
                            },
                            isError = uiState.state is AddRepositoryState.Error,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isBusy
                        )
                    } else {
                        SshPrivateKeyField(
                            value = uiState.sftpKey,
                            onValueChange = onSftpKeyChange,
                            onImportError = onSftpKeyImportError,
                            label = stringResource(R.string.label_sftp_private_key),
                            placeholder = stringResource(R.string.placeholder_sftp_private_key),
                            isError = uiState.state is AddRepositoryState.Error && uiState.sftpKey.isBlank(),
                            supportingText = if (uiState.state is AddRepositoryState.Error && uiState.sftpKey.isBlank()) {
                                { Text(uiState.state.message) }
                            } else {                                null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isBusy
                        )
                        OutlinedTextField(
                            value = uiState.sftpKeyPassphrase,
                            onValueChange = onSftpKeyPassphraseChange,
                            label = { Text(stringResource(R.string.label_sftp_key_passphrase_optional)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isBusy
                        )
                    }
                }

                if (uiState.backendType == RepositoryBackendType.REST) {
                    OutlinedTextField(
                        value = uiState.restUsername,
                        onValueChange = onRestUsernameChange,
                        label = { Text(stringResource(R.string.label_rest_username)) },
                        singleLine = true,
                        isError = uiState.state is AddRepositoryState.Error,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isBusy
                    )

                    OutlinedTextField(
                        value = uiState.restPassword,
                        onValueChange = onRestPasswordChange,
                        label = { Text(stringResource(R.string.label_rest_password)) },
                        singleLine = true,
                        visualTransformation = if (restPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            val image = if (restPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility
                            val description = if (restPasswordVisible) stringResource(R.string.cd_hide_password) else stringResource(R.string.cd_show_password)
                            IconButton(onClick = { restPasswordVisible = !restPasswordVisible }, enabled = !isBusy, shapes = IconButtonDefaults.shapes()) {
                                Icon(imageVector = image, contentDescription = description)
                            }
                        },
                        isError = uiState.state is AddRepositoryState.Error,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isBusy
                    )
                }

                if (uiState.backendType == RepositoryBackendType.S3) {
                    OutlinedTextField(
                        value = uiState.s3AccessKeyId,
                        onValueChange = onS3AccessKeyIdChange,
                        label = { Text(stringResource(R.string.label_s3_access_key_id)) },
                        singleLine = true,
                        isError = uiState.state is AddRepositoryState.Error,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isBusy
                    )

                    OutlinedTextField(
                        value = uiState.s3SecretAccessKey,
                        onValueChange = onS3SecretAccessKeyChange,
                        label = { Text(stringResource(R.string.label_s3_secret_access_key)) },
                        singleLine = true,
                        visualTransformation = if (s3SecretAccessKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            val image = if (s3SecretAccessKeyVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility
                            val description = if (s3SecretAccessKeyVisible) stringResource(R.string.cd_hide_password) else stringResource(R.string.cd_show_password)
                            IconButton(onClick = { s3SecretAccessKeyVisible = !s3SecretAccessKeyVisible }, enabled = !isBusy, shapes = IconButtonDefaults.shapes()) {
                                Icon(imageVector = image, contentDescription = description)
                            }
                        },
                        isError = uiState.state is AddRepositoryState.Error,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isBusy
                    )
                }

                if (uiState.backendType != RepositoryBackendType.LOCAL) {
                    OutlinedTextField(
                        value = uiState.environmentVariablesRaw,
                        onValueChange = onEnvironmentVariablesChange,
                        label = { Text(stringResource(R.string.label_environment_variables)) },
                        placeholder = { Text(stringResource(R.string.placeholder_environment_variables)) },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isBusy
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = uiState.savePassword,
                        onCheckedChange = onSavePasswordChange,
                        enabled = !isBusy
                    )
                    Text(
                        text = savePasswordLabel,
                        modifier = Modifier.clickable(enabled = !isBusy, onClick = { onSavePasswordChange(!uiState.savePassword) })
                    )
                }

                if (uiState.state is AddRepositoryState.Error) {
                    Text(
                        text = uiState.state.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = canConfirm,
                shapes = ButtonDefaults.shapes()
            ) {
                if (isBusy) {
                    LoadingIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(stringResource(R.string.action_add))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
