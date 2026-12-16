@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AddRepositoryState
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.FolderPickerSheet
import io.github.hddq.restoid.ui.components.PasswordTextField
import io.github.hddq.restoid.ui.components.SshPrivateKeyField
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.settings.AddRepoUiState
import io.github.hddq.restoid.ui.settings.SettingsViewModel
import io.github.hddq.restoid.ui.settings.SftpAuthMethod
import io.github.hddq.restoid.util.SftpRepositorySpec
import kotlinx.coroutines.flow.filter

@Composable
fun RepositoryFormScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    onOpenRcloneRemotes: () -> Unit,
    onNewRcloneRemote: () -> Unit
) {
    val liveState by viewModel.addRepoUiState.collectAsStateWithLifecycle()
    // Keep showing the last open form while the screen animates out after the ViewModel resets it.
    val uiState by remember(viewModel) { viewModel.addRepoUiState.filter { it.showDialog } }
        .collectAsStateWithLifecycle(initialValue = liveState)
    val hasStorageAccess by viewModel.hasStorageAccess.collectAsStateWithLifecycle()
    val hasRcloneConfig by viewModel.hasRcloneConfig.collectAsStateWithLifecycle()
    val rcloneRemotes by viewModel.rcloneRemotes.collectAsStateWithLifecycle()
    var showFolderPicker by remember { mutableStateOf(false) }
    val isBusy = uiState.state is AddRepositoryState.Initializing

    // The ViewModel closes the form (showDialog = false) on dismiss and after a successful save.
    LaunchedEffect(liveState.showDialog) {
        if (!liveState.showDialog) onNavigateBack()
    }

    // Only block back while saving; otherwise let navigation handle it so predictive back animates.
    BackHandler(enabled = isBusy) {}

    RepositoryFormContent(
        uiState = uiState,
        hasRcloneConfig = hasRcloneConfig,
        rcloneRemotes = rcloneRemotes,
        onConfigureRclone = onOpenRcloneRemotes,
        onNewRcloneRemote = onNewRcloneRemote,
        onSelectRcloneRemote = viewModel::onNewRepoRcloneRemoteSelected,
        onBackendTypeChange = viewModel::onNewRepoBackendTypeChanged,
        onPathChange = viewModel::onNewRepoPathChanged,
        onSftpHostChange = viewModel::onNewRepoSftpHostChanged,
        onSftpPortChange = viewModel::onNewRepoSftpPortChanged,
        onSftpUsernameChange = viewModel::onNewRepoSftpUsernameChanged,
        onSftpPathChange = viewModel::onNewRepoSftpPathChanged,
        onPasswordChange = viewModel::onNewRepoPasswordChanged,
        onSftpPasswordChange = viewModel::onNewRepoSftpPasswordChanged,
        onSftpKeyChange = viewModel::onNewRepoSftpKeyChanged,
        onSftpKeyImportError = viewModel::onNewRepoSftpKeyImportError,
        onSftpKeyPassphraseChange = viewModel::onNewRepoSftpKeyPassphraseChanged,
        onSftpAuthMethodChange = viewModel::onNewRepoSftpAuthMethodChanged,
        onS3AccessKeyIdChange = viewModel::onNewRepoS3AccessKeyIdChanged,
        onS3SecretAccessKeyChange = viewModel::onNewRepoS3SecretAccessKeyChanged,
        onRestUsernameChange = viewModel::onNewRepoRestUsernameChanged,
        onRestPasswordChange = viewModel::onNewRepoRestPasswordChanged,
        onEnvironmentVariablesChange = viewModel::onNewRepoEnvironmentVariablesChanged,
        onSavePasswordChange = viewModel::onSavePasswordChanged,
        onConfirm = viewModel::saveRepository,
        onSelectPath = { showFolderPicker = true },
        hasStorageAccess = hasStorageAccess
    )

    if (showFolderPicker) {
        FolderPickerSheet(
            initialPath = uiState.path.takeIf { it.isNotBlank() },
            onSelectPath = { path ->
                showFolderPicker = false
                viewModel.onNewRepoPathChanged(path)
            },
            onDismissRequest = { showFolderPicker = false }
        )
    }

    uiState.sftpServerTrustInfo?.let { trustInfo ->
        SftpServerTrustDialog(
            trustInfo = trustInfo,
            onConfirm = viewModel::onSftpTrustDialogConfirm,
            onDismiss = viewModel::onSftpTrustDialogDismiss
        )
    }

    uiState.confirmInitializePath?.let { repoPath ->
        AlertDialog(
            onDismissRequest = viewModel::onDismissInitializeRepository,
            title = { Text(stringResource(R.string.dialog_init_repo_title)) },
            text = { Text(stringResource(R.string.dialog_init_repo_message, repoPath)) },
            confirmButton = {
                TextButton(
                    onClick = viewModel::onConfirmInitializeRepository,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_initialize))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::onDismissInitializeRepository,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RepositoryFormContent(
    uiState: AddRepoUiState,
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
    modifier: Modifier = Modifier,
    hasRcloneConfig: Boolean = false,
    rcloneRemotes: List<String> = emptyList(),
    onConfigureRclone: () -> Unit = {},
    onNewRcloneRemote: () -> Unit = {},
    onSelectRcloneRemote: (String) -> Unit = {},
    hasStorageAccess: Boolean = true
) {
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp)
    ) {
        val motionScheme = MaterialTheme.motionScheme

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val errorMessage = (uiState.state as? AddRepositoryState.Error)?.message
            AnimatedVisibility(
                visible = errorMessage != null,
                enter = expandVertically(animationSpec = motionScheme.fastSpatialSpec()) +
                    scaleIn(initialScale = 0.96f, animationSpec = motionScheme.fastSpatialSpec()) +
                    fadeIn(animationSpec = motionScheme.fastEffectsSpec()),
                exit = shrinkVertically(animationSpec = motionScheme.fastSpatialSpec()) +
                    fadeOut(animationSpec = motionScheme.fastEffectsSpec())
            ) {
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                    verticalAlignment = Alignment.Top,
                    colors = expressiveListItemColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        leadingContentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null
                        )
                    },
                    content = {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                )
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.label_repository_type))
                ExpressiveCardGroup {
                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                        colors = expressiveListItemColors(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy((-4).dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            backendOptions.forEach { backend ->
                                val isSelected = uiState.backendType == backend
                                ExpressiveSelectableChip(
                                    label = stringResource(backendLabelRes(backend)),
                                    selected = isSelected,
                                    enabled = !isBusy,
                                    onClick = { onBackendTypeChange(backend) }
                                )
                            }
                        }
                    }
                }
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.repo_form_section_connection))
                AnimatedContent(
                    targetState = uiState.backendType,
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
                    label = "repo_connection_fields"
                ) { backendType ->
                    ExpressiveCardGroup {
                        when (backendType) {
                        RepositoryBackendType.SFTP -> {
                            SegmentedListItem(
                                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 3),
                                colors = expressiveListItemColors()
                            ) {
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
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Uri,
                                            imeAction = ImeAction.Next
                                        ),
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
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                            imeAction = ImeAction.Next
                                        ),
                                        modifier = Modifier.width(96.dp),
                                        enabled = !isBusy
                                    )
                                }
                            }

                            SegmentedListItem(
                                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 3),
                                colors = expressiveListItemColors()
                            ) {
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
                            }

                            SegmentedListItem(
                                shapes = ListItemDefaults.segmentedShapes(index = 2, count = 3),
                                colors = expressiveListItemColors()
                            ) {
                                OutlinedTextField(
                                    value = uiState.sftpPath,
                                    onValueChange = onSftpPathChange,
                                    label = { Text(stringResource(R.string.label_sftp_repository_path)) },
                                    placeholder = { Text(stringResource(R.string.placeholder_sftp_repository_path)) },
                                    supportingText = { Text(stringResource(R.string.repo_supporting_sftp_path)) },
                                    singleLine = true,
                                    isError = uiState.state is AddRepositoryState.Error,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                        imeAction = ImeAction.Next
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !isBusy
                                )
                            }
                        }

                        RepositoryBackendType.RCLONE -> {
                            RcloneConfigRow(
                                hasRcloneConfig = hasRcloneConfig,
                                rcloneRemotes = rcloneRemotes,
                                enabled = !isBusy,
                                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
                                onConfigureRclone = onConfigureRclone
                            )

                            SegmentedListItem(
                                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
                                colors = expressiveListItemColors()
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = uiState.path,
                                        onValueChange = onPathChange,
                                        label = { Text(stringResource(R.string.label_repository_specification)) },
                                        placeholder = { Text(pathPlaceholder) },
                                        supportingText = { Text(stringResource(R.string.repo_hint_rclone)) },
                                        singleLine = true,
                                        isError = uiState.state is AddRepositoryState.Error,
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = !isBusy
                                    )

                                    RcloneRemotesChipRow(
                                        rcloneRemotes = rcloneRemotes,
                                        currentPath = uiState.path,
                                        enabled = !isBusy,
                                        onSelectRemote = onSelectRcloneRemote,
                                        onNewRemote = onNewRcloneRemote
                                    )
                                }
                            }
                        }

                        else -> {
                            SegmentedListItem(
                                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                                colors = expressiveListItemColors()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    OutlinedTextField(
                                        value = uiState.path,
                                        onValueChange = onPathChange,
                                        label = {
                                            Text(
                                                when (backendType) {
                                                    RepositoryBackendType.LOCAL -> stringResource(R.string.label_path)
                                                    RepositoryBackendType.REST -> stringResource(R.string.label_rest_server_url)
                                                    RepositoryBackendType.S3 -> stringResource(R.string.label_s3_endpoint_bucket)
                                                    RepositoryBackendType.SFTP,
                                                    RepositoryBackendType.RCLONE -> stringResource(R.string.label_repository_specification)
                                                }
                                            )
                                        },
                                        placeholder = {
                                            Text(
                                                when (backendType) {
                                                    RepositoryBackendType.LOCAL -> stringResource(R.string.placeholder_select_directory)
                                                    RepositoryBackendType.SFTP -> ""
                                                    RepositoryBackendType.REST -> stringResource(R.string.repo_hint_rest)
                                                    RepositoryBackendType.S3 -> stringResource(R.string.repo_hint_s3)
                                                    RepositoryBackendType.RCLONE -> stringResource(R.string.repo_hint_rclone)
                                                }
                                            )
                                        },
                                        supportingText = when (backendType) {
                                            RepositoryBackendType.REST -> ({ Text(stringResource(R.string.repo_hint_rest)) })
                                            RepositoryBackendType.S3 -> ({ Text(stringResource(R.string.repo_hint_s3)) })
                                            else -> null
                                        },
                                        singleLine = true,
                                        isError = uiState.state is AddRepositoryState.Error,
                                        trailingIcon = if (backendType == RepositoryBackendType.LOCAL) {
                                            {
                                                IconButton(
                                                    onClick = onSelectPath,
                                                    enabled = !isBusy && hasStorageAccess,
                                                    shapes = IconButtonDefaults.shapes()
                                                ) {
                                                    Icon(
                                                        Icons.Default.FolderOpen,
                                                        contentDescription = stringResource(R.string.cd_select_folder)
                                                    )
                                                }
                                            }
                                        } else {
                                            null
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = !isBusy
                                    )
                                    if (backendType == RepositoryBackendType.LOCAL && !hasStorageAccess) {
                                        Text(
                                            text = stringResource(R.string.storage_permission_disabled),
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(top = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.repo_form_section_authentication))
                val hasBackendAuthRow = uiState.backendType == RepositoryBackendType.SFTP ||
                    uiState.backendType == RepositoryBackendType.REST ||
                    uiState.backendType == RepositoryBackendType.S3
                val authRowCount = if (hasBackendAuthRow) 3 else 2

                ExpressiveCardGroup(
                    modifier = Modifier.animateContentSize(
                        animationSpec = motionScheme.defaultSpatialSpec()
                    )
                ) {
                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = authRowCount),
                        colors = expressiveListItemColors()
                    ) {
                        PasswordTextField(
                            value = uiState.password,
                            onValueChange = onPasswordChange,
                            label = stringResource(R.string.label_repository_password),
                            supportingText = {
                                val explanationRes = if (uiState.backendType == RepositoryBackendType.SFTP) {
                                    R.string.repository_password_explanation
                                } else {
                                    R.string.repository_password_explanation_general
                                }
                                Text(stringResource(explanationRes))
                            },
                            isError = uiState.state is AddRepositoryState.Error,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isBusy
                        )
                    }

                    if (uiState.backendType == RepositoryBackendType.SFTP) {
                        SegmentedListItem(
                            shapes = ListItemDefaults.segmentedShapes(index = 1, count = authRowCount),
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
                                ButtonGroup(
                                    overflowIndicator = {},
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
                                ) {
                                    val passwordSelected = uiState.sftpAuthMethod == SftpAuthMethod.PASSWORD
                                    customItem(
                                        buttonGroupContent = {
                                            val interactionSource = remember { MutableInteractionSource() }
                                            ToggleButton(
                                                checked = passwordSelected,
                                                onCheckedChange = { if (it) onSftpAuthMethodChange(SftpAuthMethod.PASSWORD) },
                                                enabled = !isBusy,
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

                                    val keySelected = uiState.sftpAuthMethod == SftpAuthMethod.KEY
                                    customItem(
                                        buttonGroupContent = {
                                            val interactionSource = remember { MutableInteractionSource() }
                                            ToggleButton(
                                                checked = keySelected,
                                                onCheckedChange = { if (it) onSftpAuthMethodChange(SftpAuthMethod.KEY) },
                                                enabled = !isBusy,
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

                                AnimatedContent(
                                    targetState = uiState.sftpAuthMethod,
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
                                                value = uiState.sftpPassword,
                                                onValueChange = onSftpPasswordChange,
                                                label = stringResource(R.string.label_sftp_password),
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
                                                } else {
                                                    null
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                                enabled = !isBusy
                                            )
                                            val sftpKeyPassphraseState = rememberTextFieldState(initialText = uiState.sftpKeyPassphrase)
                                            val currentPassphrase by rememberUpdatedState(uiState.sftpKeyPassphrase)
                                            val currentOnPassphraseChange by rememberUpdatedState(onSftpKeyPassphraseChange)
                                            LaunchedEffect(sftpKeyPassphraseState) {
                                                snapshotFlow { sftpKeyPassphraseState.text.toString() }
                                                    .collect { text ->
                                                        if (text != currentPassphrase) {
                                                            currentOnPassphraseChange(text)
                                                        }
                                                    }
                                            }
                                            LaunchedEffect(uiState.sftpKeyPassphrase) {
                                                if (sftpKeyPassphraseState.text.toString() != uiState.sftpKeyPassphrase) {
                                                    sftpKeyPassphraseState.setTextAndPlaceCursorAtEnd(uiState.sftpKeyPassphrase)
                                                }
                                            }
                                            OutlinedSecureTextField(
                                                state = sftpKeyPassphraseState,
                                                label = { Text(stringResource(R.string.label_sftp_key_passphrase_optional)) },
                                                textObfuscationMode = TextObfuscationMode.Hidden,
                                                modifier = Modifier.fillMaxWidth(),
                                                enabled = !isBusy
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (uiState.backendType == RepositoryBackendType.REST) {
                        SegmentedListItem(
                            shapes = ListItemDefaults.segmentedShapes(index = 1, count = authRowCount),
                            colors = expressiveListItemColors()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = uiState.restUsername,
                                    onValueChange = onRestUsernameChange,
                                    label = { Text(stringResource(R.string.label_rest_username)) },
                                    singleLine = true,
                                    isError = uiState.state is AddRepositoryState.Error,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !isBusy
                                )
                                PasswordTextField(
                                    value = uiState.restPassword,
                                    onValueChange = onRestPasswordChange,
                                    label = stringResource(R.string.label_rest_password),
                                    isError = uiState.state is AddRepositoryState.Error,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !isBusy
                                )
                            }
                        }
                    } else if (uiState.backendType == RepositoryBackendType.S3) {
                        SegmentedListItem(
                            shapes = ListItemDefaults.segmentedShapes(index = 1, count = authRowCount),
                            colors = expressiveListItemColors()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = uiState.s3AccessKeyId,
                                    onValueChange = onS3AccessKeyIdChange,
                                    label = { Text(stringResource(R.string.label_s3_access_key_id)) },
                                    singleLine = true,
                                    isError = uiState.state is AddRepositoryState.Error,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !isBusy
                                )
                                PasswordTextField(
                                    value = uiState.s3SecretAccessKey,
                                    onValueChange = onS3SecretAccessKeyChange,
                                    label = stringResource(R.string.label_s3_secret_access_key),
                                    isError = uiState.state is AddRepositoryState.Error,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !isBusy
                                )
                            }
                        }
                    }

                    SegmentedListItem(
                        onClick = { onSavePasswordChange(!uiState.savePassword) },
                        enabled = !isBusy,
                        shapes = ListItemDefaults.segmentedShapes(index = authRowCount - 1, count = authRowCount),
                        verticalAlignment = Alignment.CenterVertically,
                        colors = expressiveListItemColors(),
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Outlined.Key,
                                contentDescription = null,
                                tint = if (uiState.savePassword) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = uiState.savePassword,
                                onCheckedChange = onSavePasswordChange,
                                enabled = !isBusy,
                                thumbContent = if (uiState.savePassword) {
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
            }

            AnimatedVisibility(
                visible = uiState.backendType != RepositoryBackendType.LOCAL,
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
                    }
                }
            }
        }

        val confirmButtonHeight = ButtonDefaults.MediumContainerHeight
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime))
                .padding(top = 8.dp, bottom = 12.dp)
        ) {
            Button(
                onClick = onConfirm,
                enabled = canConfirm,
                shapes = ButtonDefaults.shapesFor(confirmButtonHeight),
                contentPadding = ButtonDefaults.contentPaddingFor(confirmButtonHeight),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = confirmButtonHeight)
            ) {
                if (isBusy) {
                    LoadingIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(
                        text = stringResource(
                            if (uiState.isEditing) R.string.action_save else R.string.action_add
                        ),
                        style = ButtonDefaults.textStyleFor(confirmButtonHeight)
                    )
                }
            }
        }
    }
}

private fun backendLabelRes(backend: RepositoryBackendType): Int = when (backend) {
    RepositoryBackendType.LOCAL -> R.string.repo_backend_local
    RepositoryBackendType.SFTP -> R.string.repo_backend_sftp
    RepositoryBackendType.REST -> R.string.repo_backend_rest
    RepositoryBackendType.S3 -> R.string.repo_backend_s3
    RepositoryBackendType.RCLONE -> R.string.repo_backend_other_rclone
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RcloneConfigRow(
    hasRcloneConfig: Boolean,
    rcloneRemotes: List<String>,
    enabled: Boolean,
    shapes: androidx.compose.material3.ListItemShapes,
    onConfigureRclone: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    SegmentedListItem(
        onClick = onConfigureRclone,
        enabled = enabled,
        shapes = shapes,
        verticalAlignment = Alignment.CenterVertically,
        colors = if (hasRcloneConfig) {
            expressiveListItemColors()
        } else {
            expressiveListItemColors(
                containerColor = colorScheme.errorContainer,
                contentColor = colorScheme.onErrorContainer,
                leadingContentColor = colorScheme.onErrorContainer,
                trailingContentColor = colorScheme.onErrorContainer,
                supportingContentColor = colorScheme.onErrorContainer.copy(alpha = 0.85f)
            )
        },
        leadingContent = {
            Icon(
                imageVector = if (hasRcloneConfig) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                contentDescription = null,
                tint = if (hasRcloneConfig) colorScheme.primary else colorScheme.onErrorContainer
            )
        },
        supportingContent = {
            val statusText = when {
                hasRcloneConfig && rcloneRemotes.isNotEmpty() -> stringResource(
                    R.string.rclone_config_subtitle_configured,
                    rcloneRemotes.size,
                    rcloneRemotes.joinToString(", ")
                )
                hasRcloneConfig -> stringResource(R.string.rclone_no_remotes_warning)
                else -> stringResource(R.string.rclone_config_subtitle_none)
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null
            )
        },
        content = {
            Text(
                text = stringResource(
                    if (hasRcloneConfig) R.string.rclone_config_title else R.string.rclone_missing_config_title
                ),
                style = MaterialTheme.typography.titleSmallEmphasized
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpressiveSelectableChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val motionScheme = MaterialTheme.motionScheme
    val leadingIcon = if (selected) Icons.Filled.Check else icon

    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.animateContentSize(
            animationSpec = motionScheme.fastSpatialSpec()
        ),
        label = {
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = leadingIcon?.let { vector ->
            {
                Icon(
                    imageVector = vector,
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                )
            }
        },
        shapes = FilterChipDefaults.shapes(
            shape = RoundedCornerShape(16.dp),
            selectedShape = RoundedCornerShape(10.dp),
            pressedShape = RoundedCornerShape(8.dp)
        ),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colorScheme.surfaceContainerHigh,
            labelColor = colorScheme.onSurfaceVariant,
            iconColor = colorScheme.onSurfaceVariant,
            selectedContainerColor = colorScheme.secondaryContainer,
            selectedLabelColor = colorScheme.onSecondaryContainer,
            selectedLeadingIconColor = colorScheme.onSecondaryContainer
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = colorScheme.outlineVariant,
            selectedBorderColor = colorScheme.secondaryContainer
        )
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun RcloneRemotesChipRow(
    rcloneRemotes: List<String>,
    currentPath: String,
    enabled: Boolean,
    onSelectRemote: (String) -> Unit,
    onNewRemote: () -> Unit
) {
    val selectedRemote = remember(currentPath) {
        val normalized = currentPath.trim().removePrefix("rclone:")
        if (normalized.contains(":")) normalized.substringBefore(":") else null
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy((-4).dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        rcloneRemotes.forEach { remote ->
            val isSelected = selectedRemote == remote
            ExpressiveSelectableChip(
                label = "$remote:",
                selected = isSelected,
                enabled = enabled,
                onClick = { onSelectRemote(remote) }
            )
        }
        ExpressiveSelectableChip(
            label = stringResource(R.string.rclone_remote_new),
            selected = false,
            enabled = enabled,
            onClick = onNewRemote,
            icon = Icons.Outlined.Add
        )
    }
}
