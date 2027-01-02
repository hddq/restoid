@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.screens.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.ConfigImportPreview
import io.github.hddq.restoid.data.previewSettingLine
import io.github.hddq.restoid.ui.components.ExpressiveCallout
import io.github.hddq.restoid.ui.components.ExpressiveCardGroup
import io.github.hddq.restoid.ui.components.ExpressiveInfoFooter
import io.github.hddq.restoid.ui.components.ExpressiveSectionHeader
import io.github.hddq.restoid.ui.components.PasswordTextField
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import io.github.hddq.restoid.ui.settings.ExportConfigSheetState
import io.github.hddq.restoid.ui.settings.ImportConfigSheetState
import java.time.LocalDate

@Composable
fun ExportConfigSheet(
    state: ExportConfigSheetState,
    repositoryCount: Int,
    rcloneRemoteCount: Int,
    hasRcloneConfig: Boolean,
    onStateChange: ((ExportConfigSheetState) -> ExportConfigSheetState) -> Unit,
    onExportToUri: (Uri, String?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val passphraseState = rememberTextFieldState()
    val confirmPassphraseState = rememberTextFieldState()
    val isExportingNow by rememberUpdatedState(state.isExporting)
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        confirmValueChange = { target -> target != SheetValue.Hidden || !isExportingNow }
    )
    val motionScheme = MaterialTheme.motionScheme

    val passphrase = passphraseState.text.toString()
    val confirmPassphrase = confirmPassphraseState.text.toString()
    val passphraseMismatch = state.encrypt && confirmPassphrase.isNotEmpty() && passphrase != confirmPassphrase
    val passphraseReady = !state.encrypt || (passphrase.isNotEmpty() && passphrase == confirmPassphrase)
    val hasAnySelection = (state.includeRepositories && repositoryCount > 0) ||
        (state.includeRcloneConfig && hasRcloneConfig) ||
        state.includeOptions
    val hasUnencryptedSecrets = !state.encrypt &&
        ((state.includeRepositories && repositoryCount > 0 && state.includeSecrets) ||
            (state.includeRcloneConfig && hasRcloneConfig))
    val canExport = !state.isExporting && hasAnySelection && passphraseReady

    val currentPassphrase by rememberUpdatedState(passphrase)
    val currentEncrypt by rememberUpdatedState(state.encrypt)
    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            onExportToUri(uri, if (currentEncrypt) currentPassphrase else null)
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!state.isExporting) onDismiss()
        },
        sheetState = sheetState,
        modifier = modifier.statusBarsPadding(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = {
            WindowInsets.safeDrawing
                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                .union(WindowInsets(bottom = 12.dp))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.config_export_sheet_title),
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface
            )

            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.config_section_include))
                val showSecretsRow = repositoryCount > 0 && state.includeRepositories
                val includeRowCount = if (showSecretsRow) 4 else 3
                ExpressiveCardGroup(
                    modifier = Modifier.animateContentSize(animationSpec = motionScheme.defaultSpatialSpec())
                ) {
                    ConfigOptionToggleRow(
                        title = stringResource(R.string.config_item_repositories),
                        supportingText = if (repositoryCount > 0) {
                            pluralStringResource(R.plurals.config_repo_count, repositoryCount, repositoryCount)
                        } else {
                            stringResource(R.string.config_item_repositories_empty)
                        },
                        icon = Icons.Outlined.Storage,
                        checked = state.includeRepositories && repositoryCount > 0,
                        enabled = !state.isExporting && repositoryCount > 0,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = includeRowCount),
                        onCheckedChange = { checked ->
                            onStateChange { it.copy(includeRepositories = checked) }
                        }
                    )
                    if (showSecretsRow) {
                        ConfigOptionToggleRow(
                            title = stringResource(R.string.config_item_repositories_secrets),
                            supportingText = stringResource(R.string.config_item_repositories_secrets_subtitle),
                            icon = Icons.Outlined.Key,
                            checked = state.includeSecrets,
                            enabled = !state.isExporting,
                            shapes = ListItemDefaults.segmentedShapes(index = 1, count = includeRowCount),
                            onCheckedChange = { checked ->
                                onStateChange { it.copy(includeSecrets = checked) }
                            }
                        )
                    }
                    val rcloneIndex = if (showSecretsRow) 2 else 1
                    ConfigOptionToggleRow(
                        title = stringResource(R.string.config_item_rclone),
                        supportingText = if (hasRcloneConfig) {
                            pluralStringResource(R.plurals.config_rclone_remote_count, rcloneRemoteCount, rcloneRemoteCount)
                        } else {
                            stringResource(R.string.config_item_rclone_empty)
                        },
                        icon = Icons.Outlined.Cloud,
                        checked = state.includeRcloneConfig && hasRcloneConfig,
                        enabled = !state.isExporting && hasRcloneConfig,
                        shapes = ListItemDefaults.segmentedShapes(index = rcloneIndex, count = includeRowCount),
                        onCheckedChange = { checked ->
                            onStateChange { it.copy(includeRcloneConfig = checked) }
                        }
                    )
                    ConfigOptionToggleRow(
                        title = stringResource(R.string.config_item_options),
                        supportingText = stringResource(R.string.config_item_options_subtitle),
                        icon = Icons.Outlined.Tune,
                        checked = state.includeOptions,
                        enabled = !state.isExporting,
                        shapes = ListItemDefaults.segmentedShapes(index = includeRowCount - 1, count = includeRowCount),
                        onCheckedChange = { checked ->
                            onStateChange { it.copy(includeOptions = checked) }
                        }
                    )
                }
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = stringResource(R.string.config_section_encryption))
                val encryptionCount = if (state.encrypt) 3 else 1
                ExpressiveCardGroup(
                    modifier = Modifier.animateContentSize(animationSpec = motionScheme.defaultSpatialSpec())
                ) {
                    ConfigOptionToggleRow(
                        title = stringResource(R.string.config_encrypt_export),
                        supportingText = stringResource(R.string.config_encrypt_export_subtitle),
                        icon = Icons.Outlined.Lock,
                        checked = state.encrypt,
                        enabled = !state.isExporting,
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = encryptionCount),
                        onCheckedChange = { checked ->
                            onStateChange { it.copy(encrypt = checked) }
                        }
                    )
                    if (state.encrypt) {
                        SegmentedListItem(
                            shapes = ListItemDefaults.segmentedShapes(index = 1, count = encryptionCount),
                            colors = expressiveListItemColors()
                        ) {
                            PasswordTextField(
                                state = passphraseState,
                                label = stringResource(R.string.config_passphrase_label),
                                enabled = !state.isExporting,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    imeAction = ImeAction.Next
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        SegmentedListItem(
                            shapes = ListItemDefaults.segmentedShapes(index = 2, count = encryptionCount),
                            colors = expressiveListItemColors()
                        ) {
                            PasswordTextField(
                                state = confirmPassphraseState,
                                label = stringResource(R.string.config_confirm_passphrase_label),
                                enabled = !state.isExporting,
                                isError = passphraseMismatch,
                                supportingText = if (passphraseMismatch) {
                                    { Text(stringResource(R.string.error_passwords_do_not_match)) }
                                } else {
                                    null
                                },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        if (canExport) {
                                            createDocumentLauncher.launch("restoid-config-${LocalDate.now()}.json")
                                        }
                                    }
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = hasUnencryptedSecrets,
                enter = expandVertically(motionScheme.defaultSpatialSpec()) + fadeIn(motionScheme.fastEffectsSpec()),
                exit = shrinkVertically(motionScheme.fastSpatialSpec()) + fadeOut(motionScheme.fastEffectsSpec())
            ) {
                ExpressiveCallout(
                    icon = Icons.Outlined.WarningAmber,
                    headline = stringResource(R.string.config_unencrypted_warning),
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            }

            state.error?.let { errorMessage ->
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            val ctaHeight = ButtonDefaults.MediumContainerHeight
            Button(
                onClick = {
                    createDocumentLauncher.launch("restoid-config-${LocalDate.now()}.json")
                },
                enabled = canExport,
                shapes = ButtonDefaults.shapesFor(ctaHeight),
                contentPadding = ButtonDefaults.contentPaddingFor(ctaHeight),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = ctaHeight)
            ) {
                if (state.isExporting) {
                    LoadingIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(
                        text = stringResource(R.string.action_export),
                        style = ButtonDefaults.textStyleFor(ctaHeight)
                    )
                }
            }
        }
    }
}

private enum class ImportSheetStage {
    Passphrase,
    Preview
}

@Composable
fun ImportConfigSheet(
    state: ImportConfigSheetState,
    onUnlock: (String) -> Unit,
    onUpdateSelection: ((ImportConfigSheetState.Ready) -> ImportConfigSheetState.Ready) -> Unit,
    onConfirmImport: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val passphraseState = rememberTextFieldState()
    val isBusy = when (state) {
        is ImportConfigSheetState.NeedsPassphrase -> state.isDecrypting
        is ImportConfigSheetState.Ready -> state.isImporting
    }
    val isBusyNow by rememberUpdatedState(isBusy)
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        confirmValueChange = { target -> target != SheetValue.Hidden || !isBusyNow }
    )
    val motionScheme = MaterialTheme.motionScheme

    val stage = when (state) {
        is ImportConfigSheetState.NeedsPassphrase -> ImportSheetStage.Passphrase
        is ImportConfigSheetState.Ready -> ImportSheetStage.Preview
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!isBusy) onDismiss()
        },
        sheetState = sheetState,
        modifier = modifier.statusBarsPadding(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = {
            WindowInsets.safeDrawing
                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                .union(WindowInsets(bottom = 12.dp))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.config_import_sheet_title),
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface
            )

            AnimatedContent(
                targetState = stage,
                transitionSpec = {
                    (fadeIn(motionScheme.fastEffectsSpec()) togetherWith fadeOut(motionScheme.fastEffectsSpec()))
                        .using(SizeTransform(clip = false, sizeAnimationSpec = { _, _ -> motionScheme.defaultSpatialSpec() }))
                },
                modifier = Modifier.fillMaxWidth(),
                label = "importConfigSheetStage"
            ) { targetStage ->
                val ctaHeight = ButtonDefaults.MediumContainerHeight
                when (targetStage) {
                    ImportSheetStage.Passphrase -> {
                        val passState = state as? ImportConfigSheetState.NeedsPassphrase ?: return@AnimatedContent
                        val passphrase = passphraseState.text.toString()
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.config_import_encrypted_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            ExpressiveCardGroup {
                                SegmentedListItem(
                                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                                    colors = expressiveListItemColors()
                                ) {
                                    PasswordTextField(
                                        state = passphraseState,
                                        label = stringResource(R.string.config_passphrase_label),
                                        enabled = !passState.isDecrypting,
                                        isError = passState.error != null,
                                        supportingText = passState.error?.let { err -> { Text(err) } },
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Password,
                                            imeAction = ImeAction.Done
                                        ),
                                        keyboardActions = KeyboardActions(
                                            onDone = {
                                                if (!passState.isDecrypting && passphrase.isNotEmpty()) {
                                                    onUnlock(passphrase)
                                                }
                                            }
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                            Button(
                                onClick = { onUnlock(passphrase) },
                                enabled = !passState.isDecrypting && passphrase.isNotEmpty(),
                                shapes = ButtonDefaults.shapesFor(ctaHeight),
                                contentPadding = ButtonDefaults.contentPaddingFor(ctaHeight),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = ctaHeight)
                            ) {
                                if (passState.isDecrypting) {
                                    LoadingIndicator(
                                        modifier = Modifier.size(24.dp),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.action_unlock),
                                        style = ButtonDefaults.textStyleFor(ctaHeight)
                                    )
                                }
                            }
                        }
                    }

                    ImportSheetStage.Preview -> {
                        val ready = state as? ImportConfigSheetState.Ready ?: return@AnimatedContent
                        val preview = ready.preview
                        val rows = buildList {
                            if (preview.repositoryCount > 0) add("repos")
                            if (preview.repositoryCount > 0 &&
                                ready.importRepositories &&
                                preview.hasRestorableRepositories(ready.importRcloneConfig)
                            ) {
                                add("restore_metadata")
                            }
                            if (preview.hasRcloneConfig) add("rclone")
                            if (preview.hasOptions) add("options")
                        }
                        val hasAnySelected = (ready.importRepositories && preview.repositoryCount > 0) ||
                            (ready.importRcloneConfig && preview.hasRcloneConfig) ||
                            (ready.importOptions && preview.hasOptions)

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                ExpressiveSectionHeader(title = stringResource(R.string.config_import_section_contents))
                                ExpressiveCardGroup(
                                    modifier = Modifier.animateContentSize(animationSpec = motionScheme.defaultSpatialSpec())
                                ) {
                                    rows.forEachIndexed { index, rowId ->
                                        val shapes = ListItemDefaults.segmentedShapes(index = index, count = rows.size)
                                        when (rowId) {
                                            "repos" -> ConfigOptionToggleRow(
                                                title = stringResource(R.string.config_item_repositories),
                                                supportingText = if (preview.secretRepositoryCount > 0) {
                                                    pluralStringResource(
                                                        R.plurals.config_repo_with_secrets_count,
                                                        preview.repositoryCount,
                                                        preview.repositoryCount,
                                                        preview.secretRepositoryCount
                                                    )
                                                } else {
                                                    pluralStringResource(
                                                        R.plurals.config_repo_count,
                                                        preview.repositoryCount,
                                                        preview.repositoryCount
                                                    )
                                                },
                                                icon = Icons.Outlined.Storage,
                                                checked = ready.importRepositories,
                                                enabled = !ready.isImporting,
                                                shapes = shapes,
                                                onCheckedChange = { checked ->
                                                    onUpdateSelection { it.copy(importRepositories = checked) }
                                                }
                                            )

                                            "restore_metadata" -> ConfigOptionToggleRow(
                                                title = stringResource(R.string.config_import_restore_metadata),
                                                supportingText = stringResource(R.string.config_import_restore_metadata_subtitle),
                                                icon = Icons.Outlined.Restore,
                                                checked = ready.restoreMetadata,
                                                enabled = !ready.isImporting,
                                                shapes = shapes,
                                                onCheckedChange = { checked ->
                                                    onUpdateSelection { it.copy(restoreMetadata = checked) }
                                                }
                                            )

                                            "rclone" -> ConfigOptionToggleRow(
                                                title = stringResource(R.string.config_item_rclone),
                                                supportingText = pluralStringResource(
                                                    R.plurals.config_rclone_remote_count,
                                                    preview.rcloneRemoteNames.size,
                                                    preview.rcloneRemoteNames.size
                                                ),
                                                icon = Icons.Outlined.Cloud,
                                                checked = ready.importRcloneConfig,
                                                enabled = !ready.isImporting,
                                                shapes = shapes,
                                                onCheckedChange = { checked ->
                                                    onUpdateSelection { state ->
                                                        state.copy(
                                                            importRcloneConfig = checked,
                                                            restoreMetadata = state.restoreMetadata &&
                                                                preview.restorableRepositoryCount(checked) == preview.repositoryCount
                                                        )
                                                    }
                                                }
                                            )

                                            "options" -> ConfigOptionToggleRow(
                                                title = stringResource(R.string.config_item_options),
                                                supportingText = stringResource(R.string.config_item_options_subtitle),
                                                icon = Icons.Outlined.Tune,
                                                checked = ready.importOptions,
                                                enabled = !ready.isImporting,
                                                shapes = shapes,
                                                onCheckedChange = { checked ->
                                                    onUpdateSelection { it.copy(importOptions = checked) }
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            ImportDetails(
                                preview = preview,
                                showRepositories = ready.importRepositories,
                                showRclone = ready.importRcloneConfig
                            )

                            val hasConflicts = (ready.importRepositories && preview.conflictingRepositoryCount > 0) ||
                                (ready.importRcloneConfig && preview.conflictingRcloneRemoteCount > 0)
                            AnimatedVisibility(
                                visible = hasConflicts,
                                enter = expandVertically(motionScheme.defaultSpatialSpec()) + fadeIn(motionScheme.fastEffectsSpec()),
                                exit = shrinkVertically(motionScheme.fastSpatialSpec()) + fadeOut(motionScheme.fastEffectsSpec())
                            ) {
                                ExpressiveInfoFooter(text = stringResource(R.string.config_import_conflict_note))
                            }

                            ready.error?.let { errorMessage ->
                                Text(
                                    text = errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            Button(
                                onClick = onConfirmImport,
                                enabled = !ready.isImporting && hasAnySelected,
                                shapes = ButtonDefaults.shapesFor(ctaHeight),
                                contentPadding = ButtonDefaults.contentPaddingFor(ctaHeight),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = ctaHeight)
                            ) {
                                if (ready.isImporting) {
                                    LoadingIndicator(
                                        modifier = Modifier.size(24.dp),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.action_import),
                                        style = ButtonDefaults.textStyleFor(ctaHeight)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private class ImportDetailRow(val label: String, val lines: List<String>)

/** Lists what the import writes: per-repository restic options and environment, SSH host keys and rclone remotes. */
@Composable
private fun ImportDetails(
    preview: ConfigImportPreview,
    showRepositories: Boolean,
    showRclone: Boolean,
    modifier: Modifier = Modifier
) {
    val sections = buildList {
        if (showRepositories) preview.payload.repositories.orEmpty().forEach { entry ->
            val repo = entry.repository
            val hidden = stringResource(R.string.config_import_value_hidden)
            val rows = buildList {
                if (repo.resticOptions.isNotEmpty()) {
                    add(
                        ImportDetailRow(
                            label = stringResource(R.string.config_import_restic_options),
                            lines = repo.resticOptions.map { (name, value) -> previewSettingLine(name, value, hidden) }
                        )
                    )
                }
                if (repo.environmentVariables.isNotEmpty()) {
                    add(
                        ImportDetailRow(
                            label = stringResource(R.string.label_environment_variables),
                            lines = repo.environmentVariables.map { (name, value) ->
                                previewSettingLine(name, value, hidden)
                            }
                        )
                    )
                }
            }
            if (rows.isNotEmpty()) add(stringResource(R.string.config_import_repository_settings, repo.name) to rows)
        }
        if (showRepositories && preview.newKnownHostSummaries.isNotEmpty()) {
            add(
                stringResource(R.string.config_import_known_hosts_section) to listOf(
                    ImportDetailRow(stringResource(R.string.config_import_known_hosts), preview.newKnownHostSummaries)
                )
            )
        }
        if (showRclone && preview.rcloneRemoteNames.isNotEmpty()) {
            add(
                stringResource(R.string.config_item_rclone) to listOf(
                    ImportDetailRow(
                        stringResource(R.string.config_import_rclone_remotes),
                        listOf(preview.rcloneRemoteNames.joinToString(", "))
                    )
                )
            )
        }
    }
    if (sections.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        sections.forEach { (title, rows) ->
            Column(modifier = Modifier.fillMaxWidth()) {
                ExpressiveSectionHeader(title = title)
                ExpressiveCardGroup {
                    rows.forEachIndexed { index, row ->
                        SegmentedListItem(
                            shapes = ListItemDefaults.segmentedShapes(index = index, count = rows.size),
                            colors = expressiveListItemColors(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(text = row.label)
                                Text(
                                    text = row.lines.joinToString("\n"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfigOptionToggleRow(
    title: String,
    supportingText: String,
    icon: ImageVector,
    checked: Boolean,
    enabled: Boolean,
    shapes: ListItemShapes,
    onCheckedChange: (Boolean) -> Unit
) {
    SegmentedListItem(
        onClick = { onCheckedChange(!checked) },
        enabled = enabled,
        shapes = shapes,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked && enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        },
        supportingContent = { Text(text = supportingText) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                thumbContent = if (checked) {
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
        content = { Text(text = title) }
    )
}
