@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings.dialogs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.components.PasswordDialog
import io.github.hddq.restoid.ui.components.PasswordTextField
import io.github.hddq.restoid.ui.components.SshPrivateKeyField
import io.github.hddq.restoid.ui.settings.SettingsViewModel

@Composable
fun SaveSftpCredentialsDialog(
    viewModel: SettingsViewModel,
    repositoryKey: String,
    onDismiss: () -> Unit
) {
    val repositories by viewModel.repositories.collectAsStateWithLifecycle()
    val repository = repositories.find { viewModel.repositoryKey(it) == repositoryKey }
    val close = {
        viewModel.clearSftpKeyDraft()
        onDismiss()
    }
    val currentOnDismiss by rememberUpdatedState(close)

    LaunchedEffect(repository) {
        if (repository == null) {
            currentOnDismiss()
        }
    }

    if (repository == null) return

    if (!repository.sftpKeyAuthRequired) {
        PasswordDialog(
            title = stringResource(R.string.dialog_save_sftp_password),
            onPasswordEntered = { password, _ ->
                viewModel.saveSftpPassword(repositoryKey, password)
                close()
            },
            onDismiss = close,
            passwordLabel = stringResource(R.string.label_sftp_password),
            confirmLabel = stringResource(R.string.action_save),
            showSaveOption = false,
            showVisibilityToggle = true,
            disableConfirmWhenEmpty = true
        )
        return
    }

    val requiresPassphrase = repository.sftpKeyPassphraseRequired
    val credentials = viewModel.sftpKeyDraft
    val passphrase = viewModel.sftpKeyPassphraseDraft
    var importErrorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.dialog_save_sftp_key_credentials)) },
        text = {
            Column {
                SshPrivateKeyField(
                    value = credentials,
                    onValueChange = {
                        viewModel.sftpKeyDraft = it
                        importErrorMessage = null
                    },
                    onImportError = { importErrorMessage = it },
                    label = stringResource(R.string.label_sftp_private_key),
                    placeholder = stringResource(R.string.placeholder_sftp_private_key),
                    isError = importErrorMessage != null,
                    supportingText = importErrorMessage?.let { message -> { Text(message) } },
                    modifier = Modifier.fillMaxWidth()
                )

                if (requiresPassphrase) {
                    Spacer(modifier = Modifier.height(8.dp))
                    PasswordTextField(
                        value = passphrase,
                        onValueChange = { viewModel.sftpKeyPassphraseDraft = it },
                        label = stringResource(R.string.label_sftp_key_passphrase),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    viewModel.saveSftpKey(repositoryKey, credentials)
                    if (requiresPassphrase) {
                        viewModel.saveSftpKeyPassphrase(repositoryKey, passphrase)
                    }
                    close()
                },
                enabled = credentials.isNotEmpty() && (!requiresPassphrase || passphrase.isNotEmpty()),
                shapes = ButtonDefaults.shapes()
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = close, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
