@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.settings.ChangePasswordState
import io.github.hddq.restoid.ui.settings.SettingsViewModel

@Composable
fun ChangePasswordDialog(
    viewModel: SettingsViewModel,
    repositoryKey: String,
    onDismiss: () -> Unit
) {
    val oldPasswordState = rememberTextFieldState()
    val newPasswordState = rememberTextFieldState()
    val confirmPasswordState = rememberTextFieldState()
    var passwordVisible by remember { mutableStateOf(false) }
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
    val passwordsMismatch = newPassword != confirmPassword
    val inProgress = changePasswordState == ChangePasswordState.InProgress
    val obfuscationMode = if (passwordVisible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden

    AlertDialog(
        onDismissRequest = {
            if (!inProgress) {
                onDismiss()
            }
        },
        title = { Text(stringResource(R.string.dialog_change_password)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val fields = listOf(
                    Triple(oldPasswordState, R.string.label_old_password, false),
                    Triple(newPasswordState, R.string.label_new_password, false),
                    Triple(confirmPasswordState, R.string.label_confirm_new_password, passwordsMismatch)
                )
                fields.forEach { (state, labelRes, isFieldError) ->
                    OutlinedSecureTextField(
                        state = state,
                        label = { Text(stringResource(labelRes)) },
                        textObfuscationMode = obfuscationMode,
                        trailingIcon = {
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
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !inProgress,
                        isError = isFieldError
                    )
                }
                if (passwordsMismatch) {
                    Text(stringResource(R.string.error_passwords_do_not_match), color = MaterialTheme.colorScheme.error)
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
                    if (!passwordsMismatch) {
                        viewModel.changePassword(repositoryKey, oldPassword, newPassword)
                    }
                },
                enabled = oldPassword.isNotEmpty() &&
                    newPassword.isNotEmpty() &&
                    confirmPassword.isNotEmpty() &&
                    !passwordsMismatch &&
                    !inProgress,
                shapes = ButtonDefaults.shapes()
            ) {
                if (inProgress) {
                    LoadingIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(stringResource(R.string.action_change))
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
