@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.components

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.hddq.restoid.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private const val MAX_PRIVATE_KEY_BYTES = 128 * 1024

@Composable
fun SshPrivateKeyField(
    value: String,
    onValueChange: (String) -> Unit,
    onImportError: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    enabled: Boolean = true,
    isError: Boolean = false,
    supportingText: (@Composable (() -> Unit))? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnImportError by rememberUpdatedState(onImportError)
    val currentEnabled by rememberUpdatedState(enabled)
    var importGeneration by remember { mutableIntStateOf(0) }
    var isImporting by remember { mutableStateOf(false) }
    var activeImportJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(enabled) {
        if (!enabled) {
            importGeneration++
            activeImportJob?.cancel()
            activeImportJob = null
            isImporting = false
        }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri == null || !currentEnabled) return@rememberLauncherForActivityResult

            activeImportJob?.cancel()
            val token = ++importGeneration
            isImporting = true
            activeImportJob = scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        readPrivateKeyText(context, uri)
                    }
                    if (token != importGeneration || !currentEnabled) return@launch
                    result
                        .onSuccess(currentOnValueChange)
                        .onFailure { error ->
                            currentOnImportError(
                                error.message ?: context.getString(R.string.error_sftp_key_import_failed)
                            )
                        }
                } finally {
                    if (token == importGeneration) {
                        isImporting = false
                    }
                }
            }
        }
    )

    OutlinedTextField(
        value = value,
        onValueChange = { updated ->
            importGeneration++
            activeImportJob?.cancel()
            isImporting = false
            onValueChange(updated)
        },
        label = { Text(label) },
        placeholder = if (placeholder.isNotBlank()) {
            { Text(placeholder) }
        } else {
            null
        },
        minLines = 3,
        maxLines = 6,
        trailingIcon = {
            IconButton(
                onClick = { launcher.launch(arrayOf("*/*")) },
                enabled = enabled && !isImporting,
                shapes = IconButtonDefaults.shapes()
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = stringResource(R.string.cd_select_private_key_file)
                )
            }
        },
        isError = isError,
        supportingText = supportingText,
        modifier = modifier,
        enabled = enabled
    )
}

private fun readPrivateKeyText(context: Context, uri: Uri): Result<String> {
    return runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > MAX_PRIVATE_KEY_BYTES) {
                    throw IllegalStateException(context.getString(R.string.error_sftp_key_import_failed))
                }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        } ?: throw IllegalStateException(context.getString(R.string.error_sftp_key_import_failed))

        val imported = bytes.toString(Charsets.UTF_8)
        imported.trimEnd().ifBlank {
            throw IllegalStateException(context.getString(R.string.error_sftp_key_file_empty))
        } + "\n"
    }
}
