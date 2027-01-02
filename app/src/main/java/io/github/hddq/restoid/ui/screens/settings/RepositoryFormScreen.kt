@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.AddRepositoryState
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.RepositoryFormField
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.FolderPickerSheet
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.settings.AddRepoUiState
import io.github.hddq.restoid.ui.settings.SettingsViewModel
import io.github.hddq.restoid.ui.settings.SftpAuthMethod
import io.github.hddq.restoid.util.SftpRepositorySpec
import kotlinx.coroutines.flow.filter

private val BackendOptions = listOf(
    RepositoryBackendType.LOCAL,
    RepositoryBackendType.SFTP,
    RepositoryBackendType.REST,
    RepositoryBackendType.S3,
    RepositoryBackendType.RCLONE
)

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
        val initMessageRes = if (uiState.password.isBlank()) {
            R.string.dialog_init_repo_message_no_password
        } else {
            R.string.dialog_init_repo_message
        }
        AlertDialog(
            onDismissRequest = viewModel::onDismissInitializeRepository,
            title = { Text(stringResource(R.string.dialog_init_repo_title)) },
            text = { Text(stringResource(initMessageRes, repoPath)) },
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
    val error = uiState.state as? AddRepositoryState.Error
    val errorMessage = error?.message
    val scrollState = rememberScrollState()
    val motionScheme = MaterialTheme.motionScheme
    // The banner sits at the top of the form, so bring it into view whenever a new error appears.
    LaunchedEffect(error) {
        if (error != null) scrollState.animateScrollTo(0, motionScheme.defaultSpatialSpec())
    }
    val canConfirm = canConfirmRepositoryForm(
        uiState = uiState,
        isBusy = isBusy,
        hasStorageAccess = hasStorageAccess,
        hasRcloneConfig = hasRcloneConfig
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scrollState)
                .padding(top = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            RepositoryFormErrorBanner(errorMessage = errorMessage)

            RepositoryBackendSelectorSection(
                selectedBackend = uiState.backendType,
                enabled = !isBusy,
                onBackendTypeChange = onBackendTypeChange
            )

            RepositoryFormConnectionSection(
                backendType = uiState.backendType,
                path = uiState.path,
                sftpHost = uiState.sftpHost,
                sftpPort = uiState.sftpPort,
                sftpUsername = uiState.sftpUsername,
                sftpPath = uiState.sftpPath,
                errorField = error?.field,
                isBusy = isBusy,
                hasStorageAccess = hasStorageAccess,
                hasRcloneConfig = hasRcloneConfig,
                rcloneRemotes = rcloneRemotes,
                onPathChange = onPathChange,
                onSftpHostChange = onSftpHostChange,
                onSftpPortChange = onSftpPortChange,
                onSftpUsernameChange = onSftpUsernameChange,
                onSftpPathChange = onSftpPathChange,
                onSelectPath = onSelectPath,
                onConfigureRclone = onConfigureRclone,
                onNewRcloneRemote = onNewRcloneRemote,
                onSelectRcloneRemote = onSelectRcloneRemote
            )

            RepositoryFormAuthSection(
                backendType = uiState.backendType,
                password = uiState.password,
                sftpAuthMethod = uiState.sftpAuthMethod,
                sftpPassword = uiState.sftpPassword,
                sftpKey = uiState.sftpKey,
                sftpKeyPassphrase = uiState.sftpKeyPassphrase,
                restUsername = uiState.restUsername,
                restPassword = uiState.restPassword,
                s3AccessKeyId = uiState.s3AccessKeyId,
                s3SecretAccessKey = uiState.s3SecretAccessKey,
                savePassword = uiState.savePassword,
                errorMessage = errorMessage,
                errorField = error?.field,
                isBusy = isBusy,
                onPasswordChange = onPasswordChange,
                onSftpAuthMethodChange = onSftpAuthMethodChange,
                onSftpPasswordChange = onSftpPasswordChange,
                onSftpKeyChange = onSftpKeyChange,
                onSftpKeyImportError = onSftpKeyImportError,
                onSftpKeyPassphraseChange = onSftpKeyPassphraseChange,
                onRestUsernameChange = onRestUsernameChange,
                onRestPasswordChange = onRestPasswordChange,
                onS3AccessKeyIdChange = onS3AccessKeyIdChange,
                onS3SecretAccessKeyChange = onS3SecretAccessKeyChange,
                onSavePasswordChange = onSavePasswordChange
            )

            RepositoryFormEnvVarsSection(
                visible = uiState.backendType != RepositoryBackendType.LOCAL,
                environmentVariablesRaw = uiState.environmentVariablesRaw,
                isError = error?.field == RepositoryFormField.ENVIRONMENT_VARIABLES,
                isBusy = isBusy,
                onEnvironmentVariablesChange = onEnvironmentVariablesChange
            )
        }

        RepositoryFormConfirmButton(
            isEditing = uiState.isEditing,
            isBusy = isBusy,
            canConfirm = canConfirm,
            onConfirm = onConfirm
        )
    }
}

private fun canConfirmRepositoryForm(
    uiState: AddRepoUiState,
    isBusy: Boolean,
    hasStorageAccess: Boolean,
    hasRcloneConfig: Boolean
): Boolean {
    if (isBusy) return false

    val hasIncompleteRestCredentials =
        uiState.backendType == RepositoryBackendType.REST &&
            (uiState.restUsername.isBlank() != uiState.restPassword.isBlank())
    val hasIncompleteS3Credentials =
        uiState.backendType == RepositoryBackendType.S3 &&
            (uiState.s3AccessKeyId.isBlank() != uiState.s3SecretAccessKey.isBlank())
    val hasIncompleteSftpCredentials =
        uiState.backendType == RepositoryBackendType.SFTP &&
            uiState.sftpAuthMethod == SftpAuthMethod.KEY && uiState.sftpKey.isBlank()

    if (hasIncompleteRestCredentials || hasIncompleteS3Credentials || hasIncompleteSftpCredentials) {
        return false
    }

    val hasValidLocation = if (uiState.backendType == RepositoryBackendType.SFTP) {
        SftpRepositorySpec.build(
            host = uiState.sftpHost,
            port = uiState.sftpPort,
            user = uiState.sftpUsername,
            path = uiState.sftpPath
        ) is SftpRepositorySpec.Result.Success
    } else {
        uiState.path.isNotBlank()
    }

    return hasValidLocation &&
        (uiState.backendType != RepositoryBackendType.LOCAL || hasStorageAccess) &&
        (uiState.backendType != RepositoryBackendType.RCLONE || hasRcloneConfig)
}

@Composable
private fun RepositoryFormErrorBanner(
    errorMessage: String?,
    modifier: Modifier = Modifier
) {
    val motionScheme = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = errorMessage != null,
        modifier = modifier,
        enter = expandVertically(animationSpec = motionScheme.fastSpatialSpec()) +
            scaleIn(initialScale = 0.96f, animationSpec = motionScheme.fastSpatialSpec()) +
            fadeIn(animationSpec = motionScheme.fastEffectsSpec()),
        exit = shrinkVertically(animationSpec = motionScheme.fastSpatialSpec()) +
            fadeOut(animationSpec = motionScheme.fastEffectsSpec())
    ) {
        SegmentedListItem(
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
            verticalAlignment = Alignment.Top,
            // Compose only announces a live region that is already on screen, so a freshly shown banner
            // also needs a pane title (as Material's SnackbarHost does) for TalkBack to read it out.
            modifier = Modifier.semantics {
                if (errorMessage != null) {
                    liveRegion = LiveRegionMode.Polite
                    paneTitle = errorMessage
                }
            },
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepositoryBackendSelectorSection(
    selectedBackend: RepositoryBackendType,
    enabled: Boolean,
    onBackendTypeChange: (RepositoryBackendType) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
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
                    BackendOptions.forEach { backend ->
                        ExpressiveSelectableChip(
                            label = stringResource(backendLabelRes(backend)),
                            selected = selectedBackend == backend,
                            enabled = enabled,
                            onClick = { onBackendTypeChange(backend) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RepositoryFormConfirmButton(
    isEditing: Boolean,
    isBusy: Boolean,
    canConfirm: Boolean,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    val confirmButtonHeight = ButtonDefaults.MediumContainerHeight
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(
                WindowInsets.navigationBars.exclude(WindowInsets.ime).union(WindowInsets(bottom = 12.dp))
            )
            .padding(top = 8.dp)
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
                        if (isEditing) R.string.action_save else R.string.action_add
                    ),
                    style = ButtonDefaults.textStyleFor(confirmButtonHeight)
                )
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
internal fun ExpressiveSelectableChip(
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
