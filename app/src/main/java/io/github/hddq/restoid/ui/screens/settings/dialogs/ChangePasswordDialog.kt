@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.settings.ChangePasswordState
import io.github.hddq.restoid.ui.settings.SettingsViewModel

@Composable
fun ChangePasswordDialog(
    viewModel: SettingsViewModel,
    repositoryKey: String,
    isPasswordless: Boolean = false,
    onDismiss: () -> Unit
) {
    val oldPasswordState = rememberTextFieldState()
    val newPasswordState = rememberTextFieldState()
    val confirmPasswordState = rememberTextFieldState()
    var passwordVisible by remember { mutableStateOf(false) }
    var removePassword by rememberSaveable { mutableStateOf(false) }
    var savePassword by rememberSaveable { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val failedChangePasswordMessage = stringResource(R.string.error_failed_change_password)

    val changePasswordState by viewModel.changePasswordState.collectAsStateWithLifecycle()

    LaunchedEffect(changePasswordState) {
        when (changePasswordState) {
            ChangePasswordState.Success -> {
                viewModel.resetChangePasswordState()
                onDismiss()
            }
            ChangePasswordState.Error -> {
                error = failedChangePasswordMessage
                viewModel.resetChangePasswordState()
            }
            else -> {}
        }
    }

    val oldPassword = oldPasswordState.text.toString()
    val newPassword = newPasswordState.text.toString()
    val confirmPassword = confirmPasswordState.text.toString()
    val settingNewPassword = isPasswordless || !removePassword
    val passwordsMismatch = settingNewPassword && newPassword != confirmPassword
    val inProgress = changePasswordState == ChangePasswordState.InProgress
    val obfuscationMode = if (passwordVisible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden
    val canConfirm = (isPasswordless || oldPassword.isNotBlank()) &&
        (!settingNewPassword || (newPassword.isNotBlank() && confirmPassword.isNotBlank() && !passwordsMismatch)) &&
        !inProgress

    AlertDialog(
        onDismissRequest = {
            if (!inProgress) {
                onDismiss()
            }
        },
        title = {
            Text(
                stringResource(
                    if (isPasswordless) R.string.dialog_set_password else R.string.dialog_change_password
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val visibilityToggle: @Composable () -> Unit = {
                    val image = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility
                    IconButton(
                        onClick = { passwordVisible = !passwordVisible },
                        shapes = IconButtonDefaults.shapes()
                    ) {
                        Icon(
                            imageVector = image,
                            contentDescription = stringResource(if (passwordVisible) R.string.cd_hide else R.string.cd_show)
                        )
                    }
                }
                if (!isPasswordless) {
                    OutlinedSecureTextField(
                        state = oldPasswordState,
                        label = { Text(stringResource(R.string.label_old_password)) },
                        textObfuscationMode = obfuscationMode,
                        trailingIcon = visibilityToggle,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !inProgress
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = removePassword,
                                enabled = !inProgress,
                                role = Role.Switch,
                                onValueChange = { removePassword = it }
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.action_remove_password),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Switch(
                            checked = removePassword,
                            onCheckedChange = null,
                            enabled = !inProgress,
                            thumbContent = if (removePassword) {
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
                    }
                }
                if (settingNewPassword) {
                    OutlinedSecureTextField(
                        state = newPasswordState,
                        label = { Text(stringResource(R.string.label_new_password)) },
                        textObfuscationMode = obfuscationMode,
                        trailingIcon = visibilityToggle,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !inProgress
                    )
                    OutlinedSecureTextField(
                        state = confirmPasswordState,
                        label = { Text(stringResource(R.string.label_confirm_new_password)) },
                        textObfuscationMode = obfuscationMode,
                        trailingIcon = visibilityToggle,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !inProgress,
                        isError = passwordsMismatch
                    )
                    if (passwordsMismatch) {
                        Text(stringResource(R.string.error_passwords_do_not_match), color = MaterialTheme.colorScheme.error)
                    }
                    if (isPasswordless) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = savePassword,
                                    enabled = !inProgress,
                                    role = Role.Switch,
                                    onValueChange = { savePassword = it }
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.save_password),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Switch(
                                checked = savePassword,
                                onCheckedChange = null,
                                enabled = !inProgress,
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
                        }
                    }
                } else {
                    Text(
                        text = stringResource(R.string.change_password_remove_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    error = null
                    if (canConfirm) {
                        viewModel.changePassword(
                            key = repositoryKey,
                            oldPassword = if (isPasswordless) "" else oldPassword,
                            newPassword = if (settingNewPassword) newPassword else "",
                            savePassword = savePassword
                        )
                    }
                },
                enabled = canConfirm,
                shapes = ButtonDefaults.shapes()
            ) {
                if (inProgress) {
                    LoadingIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(
                        stringResource(
                            when {
                                isPasswordless -> R.string.action_save
                                removePassword -> R.string.action_remove_password
                                else -> R.string.action_change
                            }
                        )
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !inProgress,
                shapes = ButtonDefaults.shapes()
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
