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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
fun PasswordDialog(
    title: String,
    message: String? = null,
    onPasswordEntered: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
    passwordLabel: String = stringResource(R.string.label_password),
    confirmLabel: String = stringResource(R.string.action_ok),
    showSaveOption: Boolean = true,
    showVisibilityToggle: Boolean = false,
    disableConfirmWhenEmpty: Boolean = false
) {
    val passwordState = rememberTextFieldState()
    var savePassword by remember { mutableStateOf(false) }
    var isError by remember { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(passwordState) {
        snapshotFlow { passwordState.text.toString() }
            .drop(1)
            .collect { isError = false }
    }

    val isValid = if (disableConfirmWhenEmpty) {
        passwordState.text.isNotEmpty()
    } else {
        passwordState.text.isNotBlank()
    }
    val submitPassword = {
        val currentPassword = passwordState.text.toString()
        val validNow = if (disableConfirmWhenEmpty) currentPassword.isNotEmpty() else currentPassword.isNotBlank()
        if (validNow) {
            onPasswordEntered(currentPassword, savePassword)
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
                            submitPassword()
                        }
                    ),
                    isError = isError,
                    supportingText = if (isError) {
                        { Text(stringResource(R.string.error_password_cannot_be_empty)) }
                    } else {
                        null
                    },
                    showVisibilityToggle = showVisibilityToggle,
                    modifier = Modifier.fillMaxWidth()
                )
                if (showSaveOption) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = savePassword,
                            onCheckedChange = { savePassword = it }
                        )
                        Text(text = stringResource(R.string.save_password))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    keyboardController?.hide()
                    submitPassword()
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
