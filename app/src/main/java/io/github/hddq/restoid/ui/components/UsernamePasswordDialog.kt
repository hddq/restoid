@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import kotlinx.coroutines.flow.drop

@Composable
fun UsernamePasswordDialog(
    title: String,
    message: String? = null,
    usernameLabel: String,
    passwordLabel: String,
    onCredentialsEntered: (String, String, Boolean) -> Unit,
    onDismiss: () -> Unit,
    saveCredentialsLabel: String = "",
    hint: String? = null,
    confirmLabel: String = stringResource(R.string.action_ok),
    showSaveOption: Boolean = true,
    disableConfirmWhenEmpty: Boolean = false
) {
    var username by rememberSaveable { mutableStateOf("") }
    val passwordState = rememberTextFieldState()
    var saveCredentials by rememberSaveable { mutableStateOf(false) }
    var isError by remember { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(passwordState) {
        snapshotFlow { passwordState.text.toString() }
            .drop(1)
            .collect { isError = false }
    }

    val isValid = username.isNotBlank() && passwordState.text.isNotBlank()
    val submitCredentials = {
        val currentPassword = passwordState.text.toString()
        if (username.isNotBlank() && currentPassword.isNotBlank()) {
            onCredentialsEntered(username, currentPassword, saveCredentials)
        } else if (!disableConfirmWhenEmpty) {
            isError = true
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            Column {
                if (message != null) {
                    Text(text = message)
                    Spacer(modifier = Modifier.height(16.dp))
                }

                OutlinedTextField(
                    value = username,
                    onValueChange = {
                        username = it
                        isError = false
                    },
                    label = { Text(usernameLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Next
                    ),
                    isError = isError && username.isBlank(),
                    supportingText = if (isError && username.isBlank()) {
                        { Text(stringResource(R.string.error_username_cannot_be_empty)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                PasswordTextField(
                    state = passwordState,
                    label = passwordLabel,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            keyboardController?.hide()
                            submitCredentials()
                        }
                    ),
                    isError = isError && passwordState.text.isBlank(),
                    supportingText = if (isError && passwordState.text.isBlank()) {
                        { Text(stringResource(R.string.error_password_cannot_be_empty)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (hint != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (showSaveOption) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = saveCredentials,
                            onCheckedChange = { saveCredentials = it }
                        )
                        Text(
                            text = if (saveCredentialsLabel.isBlank()) {
                                stringResource(R.string.save_credentials)
                            } else {
                                saveCredentialsLabel
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    keyboardController?.hide()
                    submitCredentials()
                },
                enabled = !disableConfirmWhenEmpty || isValid,
                shapes = ButtonDefaults.shapes()
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
