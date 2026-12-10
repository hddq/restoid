@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings.dialogs

import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.components.ExpressiveTagChip
import io.github.hddq.restoid.ui.settings.SettingsViewModel

private val RCLONE_REMOTE_HEADER_REGEX = Regex("""^\s*\[([^\]]+)\]\s*$""", RegexOption.MULTILINE)

@Composable
fun RcloneConfigDialog(
    viewModel: SettingsViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var configText by rememberSaveable { mutableStateOf(viewModel.getRcloneConfigContent().orEmpty()) }
    var isImporting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hasExistingConfig by viewModel.hasRcloneConfig.collectAsStateWithLifecycle()

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isImporting = true
                try {
                    val text = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            stream.reader().readText()
                        }
                    }
                    if (text != null) {
                        configText = text
                    }
                } catch (e: Throwable) {
                    Toast.makeText(context, context.getString(R.string.rclone_config_import_error), Toast.LENGTH_SHORT).show()
                } finally {
                    isImporting = false
                }
            }
        }
    }

    val detectedRemotes = remember(configText) {
        RCLONE_REMOTE_HEADER_REGEX.findAll(configText)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .toList()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rclone_config_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.rclone_config_dialog_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FilledTonalButton(
                    onClick = { filePickerLauncher.launch("*/*") },
                    enabled = !isImporting,
                    modifier = Modifier.fillMaxWidth(),
                    shapes = ButtonDefaults.shapes()
                ) {
                    if (isImporting) {
                        LoadingIndicator(modifier = Modifier.size(18.dp))
                    } else {
                        Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.rclone_config_import_file))
                }

                if (detectedRemotes.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        detectedRemotes.forEach { remote ->
                            ExpressiveTagChip(
                                label = "$remote:",
                                selected = true
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = configText,
                    onValueChange = { configText = it },
                    label = { Text("rclone.conf") },
                    placeholder = { Text(stringResource(R.string.rclone_config_paste_placeholder)) },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 320.dp)
                )

                if (hasExistingConfig) {
                    TextButton(
                        onClick = {
                            viewModel.deleteRcloneConfig()
                            configText = ""
                            Toast.makeText(context, context.getString(R.string.rclone_config_deleted), Toast.LENGTH_SHORT).show()
                            onDismiss()
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.rclone_config_delete))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val result = viewModel.saveRcloneConfig(configText.trim())
                    if (result.isSuccess) {
                        Toast.makeText(context, context.getString(R.string.rclone_config_saved_success), Toast.LENGTH_SHORT).show()
                        onDismiss()
                    } else {
                        Toast.makeText(context, context.getString(R.string.rclone_config_saved_error), Toast.LENGTH_SHORT).show()
                    }
                },
                enabled = !isImporting && configText.isNotBlank(),
                shapes = ButtonDefaults.shapes()
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
