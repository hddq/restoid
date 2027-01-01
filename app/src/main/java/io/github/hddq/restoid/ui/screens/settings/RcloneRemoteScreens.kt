@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.LocalAppBarActions
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.RcloneConfigurator
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.PasswordTextField
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.settings.RcloneWizardUiState
import io.github.hddq.restoid.ui.settings.RcloneWizardViewModel
import io.github.hddq.restoid.ui.settings.SettingsViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.InputStream

@Composable
fun RcloneRemotesScreen(
    viewModel: SettingsViewModel,
    onEditRemote: (String) -> Unit,
    onEditConfigFile: () -> Unit,
    contentPadding: PaddingValues
) {
    val remotes by viewModel.rcloneRemotes.collectAsStateWithLifecycle()
    val remoteTypes by viewModel.rcloneRemoteTypes.collectAsStateWithLifecycle()
    var remoteToDelete by rememberSaveable { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 96.dp + contentPadding.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (remotes.isEmpty()) {
            ExpressiveEmptyState(
                icon = Icons.Outlined.CloudOff,
                title = stringResource(R.string.rclone_remotes_empty),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp)
            )
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.rclone_remotes_section))
                ExpressiveCardGroup {
                    remotes.forEachIndexed { index, remote ->
                        SegmentedListItem(
                            onClick = { onEditRemote(remote) },
                            shapes = ListItemDefaults.segmentedShapes(index = index, count = remotes.size),
                            verticalAlignment = Alignment.CenterVertically,
                            colors = expressiveListItemColors(),
                            leadingContent = { Icon(Icons.Outlined.Cloud, contentDescription = null) },
                            supportingContent = remoteTypes[remote]?.let { type -> { Text(type) } },
                            trailingContent = {
                                IconButton(onClick = { remoteToDelete = remote }, shapes = IconButtonDefaults.shapes()) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                                }
                            },
                            content = { Text(remote) }
                        )
                    }
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            ExpressiveSectionHeader(title = stringResource(R.string.rclone_config_file_section))
            ExpressiveCardGroup {
                SegmentedListItem(
                    onClick = onEditConfigFile,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                    verticalAlignment = Alignment.CenterVertically,
                    colors = expressiveListItemColors(),
                    leadingContent = { Icon(Icons.Outlined.Description, contentDescription = null) },
                    supportingContent = { Text(stringResource(R.string.rclone_config_edit_subtitle)) },
                    trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
                    content = { Text(stringResource(R.string.rclone_config_edit)) }
                )
            }
        }
    }

    remoteToDelete?.let { remote ->
        AlertDialog(
            onDismissRequest = { remoteToDelete = null },
            title = { Text(stringResource(R.string.rclone_remote_delete_title)) },
            text = { Text(stringResource(R.string.rclone_remote_delete_message, remote)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteRcloneRemote(remote)
                        remoteToDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shapes = ButtonDefaults.shapes()
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { remoteToDelete = null }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
fun RcloneRemoteWizardScreen(
    viewModel: RcloneWizardViewModel,
    onFinished: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnFinished by rememberUpdatedState(onFinished)
    val uriHandler = LocalUriHandler.current
    val motionScheme = MaterialTheme.motionScheme

    LaunchedEffect(state.isFinished) {
        if (state.isFinished) currentOnFinished(state.remoteName)
    }
    LaunchedEffect(state.authUrl, state.isAuthUrlOpened) {
        val url = state.authUrl ?: return@LaunchedEffect
        if (state.isAuthUrlOpened) return@LaunchedEffect
        runCatching { uriHandler.openUri(url) }
        viewModel.onAuthUrlOpened()
    }
    // Back while rclone runs cancels it (and its OAuth server); otherwise it returns to the previous question.
    BackHandler(enabled = state.isBusy, onBack = viewModel::cancel)
    BackHandler(enabled = !state.isBusy && state.testError == null && state.steps.size > 1, onBack = viewModel::back)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            state.error?.let {
                Box(modifier = Modifier.padding(top = 8.dp)) {
                    ErrorCard(it)
                }
            }
            state.authUrl?.let { url ->
                Box(modifier = Modifier.padding(top = if (state.error == null) 8.dp else 0.dp)) {
                    AuthWaitingCard(onOpenBrowser = { runCatching { uriHandler.openUri(url) } })
                }
            }

            AnimatedContent(
                targetState = if (state.isTesting || state.testError != null) ConnectionTestPage else state.steps.lastOrNull(),
                transitionSpec = {
                    (fadeIn(motionScheme.fastEffectsSpec()) togetherWith fadeOut(motionScheme.fastEffectsSpec()))
                        .using(SizeTransform(clip = false, sizeAnimationSpec = { _, _ -> motionScheme.defaultSpatialSpec() }))
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                label = "rcloneWizardStep"
            ) { page ->
                val option = (page as? RcloneConfigurator.Step)?.option
                when {
                    page == ConnectionTestPage -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(top = 8.dp, bottom = 12.dp)
                    ) {
                        ConnectionTestContent(state)
                    }
                    option != null -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(top = 8.dp, bottom = 12.dp)
                    ) {
                        QuestionContent(
                            option = option,
                            answer = state.answer,
                            enabled = !state.isBusy,
                            onAnswerChange = viewModel::onAnswerChange
                        )
                    }
                    state.isNewRemote -> NewRemoteContent(state = state, viewModel = viewModel)
                    else -> Spacer(Modifier.fillMaxSize())
                }
            }
        }

        val canContinue = !state.isBusy && when (val option = state.currentOption) {
            null -> state.isNewRemote && state.remoteName.isNotBlank() &&
                !viewModel.isNameTaken(state.remoteName) && state.selectedProvider != null
            else -> !option.required || state.answer.isNotEmpty() || (option.isPassword && option.value.isNotEmpty())
        }
        val buttonHeight = ButtonDefaults.MediumContainerHeight
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(
                    WindowInsets.navigationBars.exclude(WindowInsets.ime).union(WindowInsets(bottom = 12.dp))
                )
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (state.testError != null) {
                FilledTonalButton(
                    onClick = viewModel::editAfterFailedTest,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = buttonHeight)
                ) { Text(stringResource(R.string.action_edit), style = ButtonDefaults.textStyleFor(buttonHeight)) }
                Button(
                    onClick = viewModel::finish,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = buttonHeight)
                ) { Text(stringResource(R.string.action_done), style = ButtonDefaults.textStyleFor(buttonHeight)) }
                return@Row
            }
            if (state.steps.size > 1) {
                FilledTonalButton(
                    onClick = viewModel::back,
                    enabled = !state.isBusy,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = buttonHeight)
                ) { Text(stringResource(R.string.action_back), style = ButtonDefaults.textStyleFor(buttonHeight)) }
            }
            Button(
                onClick = viewModel::next,
                enabled = canContinue,
                shapes = ButtonDefaults.shapesFor(buttonHeight),
                contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = buttonHeight)
            ) {
                if (state.isBusy) {
                    LoadingIndicator(modifier = Modifier.size(24.dp), color = MaterialTheme.colorScheme.primary)
                } else {
                    Text(stringResource(R.string.action_next), style = ButtonDefaults.textStyleFor(buttonHeight))
                }
            }
        }
    }
}

@Composable
private fun NewRemoteContent(state: RcloneWizardUiState, viewModel: RcloneWizardViewModel) {
    val nameTaken = viewModel.isNameTaken(state.remoteName)
    val providers = remember(state.providers, state.providerQuery) {
        state.providers.filter {
            it.description.contains(state.providerQuery, ignoreCase = true) ||
                it.name.contains(state.providerQuery, ignoreCase = true)
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        item(key = "remote_name", contentType = "remote_name") {
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                colors = expressiveListItemColors(),
                modifier = Modifier.padding(bottom = 14.dp)
            ) {
                OutlinedTextField(
                    value = state.remoteName,
                    onValueChange = viewModel::onRemoteNameChange,
                    label = { Text(stringResource(R.string.rclone_remote_name)) },
                    isError = nameTaken,
                    supportingText = if (nameTaken) {
                        { Text(stringResource(R.string.rclone_remote_name_taken)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    enabled = !state.isBusy,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        item(key = "storage_type_header", contentType = "header") {
            ExpressiveSectionHeader(title = stringResource(R.string.rclone_remote_storage_type))
        }

        item(key = "provider_search", contentType = "search") {
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = providers.size + 1),
                colors = expressiveListItemColors()
            ) {
                OutlinedTextField(
                    value = state.providerQuery,
                    onValueChange = viewModel::onProviderQueryChange,
                    label = { Text(stringResource(R.string.rclone_remote_search_providers)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        itemsIndexed(
            items = providers,
            key = { _, provider -> provider.name },
            contentType = { _, _ -> "provider_row" }
        ) { index, provider ->
            val selected = provider.name == state.selectedProvider
            SegmentedListItem(
                onClick = { viewModel.onProviderSelected(provider.name) },
                enabled = !state.isBusy,
                shapes = ListItemDefaults.segmentedShapes(index = index + 1, count = providers.size + 1),
                verticalAlignment = Alignment.CenterVertically,
                colors = if (selected) {
                    expressiveListItemColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                } else {
                    expressiveListItemColors()
                },
                supportingContent = { Text(provider.name) },
                trailingContent = if (selected) {
                    { Icon(Icons.Filled.Check, contentDescription = null) }
                } else {
                    null
                },
                content = { Text(provider.description, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            )
        }
    }
}

@Composable
private fun QuestionContent(
    option: RcloneConfigurator.Option,
    answer: String,
    enabled: Boolean,
    onAnswerChange: (String) -> Unit
) {
    val isBool = option.type == "bool"
    val showTextField = !isBool && !option.exclusive
    val examples = if (isBool) emptyList() else option.examples
    val itemCount = (if (isBool || showTextField) 1 else 0) + examples.size
    // rclone help starts with a one-line summary; show it as the title instead of the internal option name.
    val title = option.help.substringBefore("\n").trim().ifEmpty { option.name }
    val details = option.help.substringAfter("\n", "").trim()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = option.name,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!isBool) Text(text = title, style = MaterialTheme.typography.titleLargeEmphasized)
        if (details.isNotEmpty()) {
            Text(
                text = details,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(4.dp))
        ExpressiveCardGroup {
            if (isBool) {
                val checked = answer.equals("true", ignoreCase = true)
                SegmentedListItem(
                    onClick = { onAnswerChange((!checked).toString()) },
                    enabled = enabled,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = itemCount),
                    verticalAlignment = Alignment.CenterVertically,
                    colors = expressiveListItemColors(),
                    trailingContent = {
                        Switch(
                            checked = checked,
                            onCheckedChange = { onAnswerChange(it.toString()) },
                            enabled = enabled,
                            thumbContent = if (checked) {
                                { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                            } else {
                                null
                            }
                        )
                    },
                    content = { Text(title, style = MaterialTheme.typography.titleMediumEmphasized) }
                )
            }
            if (showTextField) {
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = itemCount),
                    colors = expressiveListItemColors()
                ) {
                    val supportingText: (@Composable () -> Unit)? = if (option.isPassword && option.value.isNotEmpty()) {
                        { Text(stringResource(R.string.rclone_remote_password_keep)) }
                    } else {
                        null
                    }
                    if (option.isSecret) {
                        PasswordTextField(
                            value = answer,
                            onValueChange = onAnswerChange,
                            label = option.name,
                            supportingText = supportingText,
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        OutlinedTextField(
                            value = answer,
                            onValueChange = onAnswerChange,
                            label = { Text(option.name) },
                            supportingText = supportingText,
                            singleLine = true,
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            val offset = itemCount - examples.size
            examples.forEachIndexed { index, example ->
                SegmentedListItem(
                    onClick = { onAnswerChange(example.value) },
                    enabled = enabled,
                    shapes = ListItemDefaults.segmentedShapes(index = index + offset, count = itemCount),
                    verticalAlignment = Alignment.CenterVertically,
                    colors = expressiveListItemColors(),
                    leadingContent = {
                        RadioButton(selected = answer == example.value, onClick = null, enabled = enabled)
                    },
                    supportingContent = example.help.takeIf { it.isNotBlank() && it != example.value }
                        ?.let { help -> { Text(help) } },
                    content = { Text(example.value.ifEmpty { "\"\"" }) }
                )
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
        verticalAlignment = Alignment.Top,
        colors = expressiveListItemColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            leadingContentColor = MaterialTheme.colorScheme.onErrorContainer
        ),
        leadingContent = { Icon(Icons.Outlined.ErrorOutline, contentDescription = null) },
        content = { Text(text = message, style = MaterialTheme.typography.bodySmall) }
    )
}

@Composable
private fun AuthWaitingCard(onOpenBrowser: () -> Unit) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        trailingContent = {
            FilledTonalButton(onClick = onOpenBrowser, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.rclone_remote_auth_open_browser))
            }
        },
        content = { Text(stringResource(R.string.rclone_remote_auth_waiting)) }
    )
}

private object ConnectionTestPage

@Composable
private fun ConnectionTestContent(state: RcloneWizardUiState) {
    val testError = state.testError
    if (testError != null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.rclone_remote_test_failed, state.remoteName),
                style = MaterialTheme.typography.titleLargeEmphasized
            )
            ErrorCard(testError)
        }
    } else {
        SegmentedListItem(
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
            verticalAlignment = Alignment.CenterVertically,
            colors = expressiveListItemColors(),
            leadingContent = { LoadingIndicator(modifier = Modifier.size(24.dp)) },
            content = { Text(stringResource(R.string.rclone_remote_testing, state.remoteName)) }
        )
    }
}

private const val MAX_RCLONE_CONFIG_IMPORT_BYTES = 1024 * 1024

/** Reads [input] as UTF-8, or returns null when it is longer than [maxBytes]. */
internal fun readTextUpTo(input: InputStream, maxBytes: Int): String? {
    val buffer = ByteArray(maxBytes + 1)
    var size = 0
    while (size < buffer.size) {
        val read = input.read(buffer, size, buffer.size - size)
        if (read < 0) break
        size += read
    }
    return if (size > maxBytes) null else String(buffer, 0, size, Charsets.UTF_8)
}

/** Full-screen text editor for rclone.conf, with import and delete in the top bar. */
@Composable
fun RcloneConfigEditorScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appBarActions = LocalAppBarActions.current
    val hasConfig by viewModel.hasRcloneConfig.collectAsStateWithLifecycle()
    var savedText by remember { mutableStateOf<String?>(null) }
    var configText by rememberSaveable { mutableStateOf("") }
    var hasLoadedInitialText by rememberSaveable { mutableStateOf(false) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var isMutating by remember { mutableStateOf(false) }
    val isBusy = isImporting || isMutating || savedText == null

    LaunchedEffect(Unit) {
        viewModel.readRcloneConfigContent()
            .onSuccess { content ->
                val loaded = content.orEmpty()
                savedText = loaded
                if (!hasLoadedInitialText) {
                    configText = loaded
                    hasLoadedInitialText = true
                }
            }
            .onFailure {
                Toast.makeText(context, R.string.rclone_config_read_error, Toast.LENGTH_SHORT).show()
            }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isImporting = true
        scope.launch {
            val errorRes = try {
                val text = withContext(Dispatchers.IO) {
                    val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
                    input.use { readTextUpTo(it, MAX_RCLONE_CONFIG_IMPORT_BYTES) }
                }
                if (text == null) {
                    R.string.rclone_config_import_too_large
                } else {
                    configText = text
                    null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                R.string.rclone_config_import_error
            }
            isImporting = false
            errorRes?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        }
    }

    DisposableEffect(hasConfig, isBusy, isImporting, isMutating) {
        appBarActions.value = {
            IconButton(onClick = { importLauncher.launch("*/*") }, enabled = !isBusy, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Outlined.FileOpen, contentDescription = stringResource(R.string.rclone_config_import_file))
            }
            if (hasConfig) {
                IconButton(onClick = { showDeleteDialog = true }, enabled = !isImporting && !isMutating, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.rclone_config_delete),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        onDispose { appBarActions.value = null }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp)
    ) {
        ExpressiveCardGroup(modifier = Modifier.weight(1f).padding(top = 8.dp, bottom = 12.dp)) {
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                colors = expressiveListItemColors(),
                modifier = Modifier.weight(1f)
            ) {
                OutlinedTextField(
                    value = configText,
                    onValueChange = { configText = it },
                    enabled = !isBusy,
                    placeholder = { Text(stringResource(R.string.rclone_config_paste_placeholder)) },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        val buttonHeight = ButtonDefaults.MediumContainerHeight
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(
                    WindowInsets.navigationBars.exclude(WindowInsets.ime).union(WindowInsets(bottom = 12.dp))
                )
                .padding(top = 8.dp)
        ) {
            Button(
                onClick = {
                    isMutating = true
                    scope.launch {
                        val result = viewModel.saveRcloneConfig(configText.trim())
                        isMutating = false
                        if (result.isSuccess) {
                            Toast.makeText(context, R.string.rclone_config_saved_success, Toast.LENGTH_SHORT).show()
                            onNavigateBack()
                        } else {
                            Toast.makeText(context, R.string.rclone_config_saved_error, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                enabled = !isBusy && configText.isNotBlank() && configText != savedText,
                shapes = ButtonDefaults.shapesFor(buttonHeight),
                contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = buttonHeight)
            ) { Text(stringResource(R.string.action_save), style = ButtonDefaults.textStyleFor(buttonHeight)) }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.rclone_config_delete_title)) },
            text = { Text(stringResource(R.string.rclone_config_delete_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        isMutating = true
                        scope.launch {
                            val deleted = viewModel.deleteRcloneConfig()
                            isMutating = false
                            if (deleted) {
                                Toast.makeText(context, R.string.rclone_config_deleted, Toast.LENGTH_SHORT).show()
                                onNavigateBack()
                            } else {
                                Toast.makeText(context, R.string.rclone_config_delete_error, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shapes = ButtonDefaults.shapes()
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
