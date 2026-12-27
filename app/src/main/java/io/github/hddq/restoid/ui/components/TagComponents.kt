@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.model.BackupTagRules
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun TagColorDot(
    colorArgb: Int,
    size: Dp = 12.dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .background(Color(colorArgb), CircleShape)
    )
}

@Composable
fun ExpressiveTagChip(
    label: String,
    selected: Boolean,
    tagColorArgb: Int? = null,
    modifier: Modifier = Modifier,
    indeterminate: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val tagColor = tagColorArgb?.let { Color(it) }
    val containerColor = tagColor?.copy(alpha = 0.16f) ?: colorScheme.surfaceContainerHigh
    val selectedContainerColor = tagColor ?: colorScheme.secondaryContainer
    val labelColor = if (tagColor != null) colorScheme.onSurface else colorScheme.onSurfaceVariant
    val selectedLabelColor = when {
        tagColor == null -> colorScheme.onSecondaryContainer
        tagColor.luminance() > 0.179f -> Color.Black
        else -> Color.White
    }
    val borderColor = when {
        indeterminate && tagColor != null -> tagColor.copy(alpha = 0.7f)
        indeterminate -> colorScheme.outline
        tagColor != null -> tagColor.copy(alpha = 0.45f)
        else -> colorScheme.outlineVariant
    }
    val chip: @Composable (Modifier) -> Unit = { chipModifier ->
        FilterChip(
            selected = selected,
            onClick = onClick ?: {},
            label = { Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            shapes = FilterChipDefaults.shapes(
                shape = RoundedCornerShape(16.dp),
                selectedShape = RoundedCornerShape(10.dp),
                pressedShape = RoundedCornerShape(8.dp)
            ),
            modifier = chipModifier,
            enabled = onClick != null,
            leadingIcon = when {
                selected -> {
                    {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(FilterChipDefaults.IconSize)
                        )
                    }
                }
                indeterminate -> {
                    {
                        Icon(
                            imageVector = Icons.Filled.Remove,
                            contentDescription = null,
                            modifier = Modifier.size(FilterChipDefaults.IconSize)
                        )
                    }
                }
                else -> null
            },
            colors = FilterChipDefaults.filterChipColors(
                containerColor = containerColor,
                labelColor = labelColor,
                iconColor = labelColor,
                disabledContainerColor = containerColor,
                // FilterChipColors has no disabledSelectedLabelColor; static selected chips need the selected contrast.
                disabledLabelColor = if (selected) selectedLabelColor else labelColor,
                disabledLeadingIconColor = if (selected) selectedLabelColor else labelColor,
                selectedContainerColor = selectedContainerColor,
                disabledSelectedContainerColor = selectedContainerColor,
                selectedLabelColor = selectedLabelColor,
                selectedLeadingIconColor = selectedLabelColor
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = onClick != null,
                selected = selected,
                borderColor = borderColor,
                selectedBorderColor = selectedContainerColor,
                disabledBorderColor = borderColor,
                disabledSelectedBorderColor = selectedContainerColor
            )
        )
    }

    if (onClick != null) {
        chip(modifier)
    } else {
        // Static chip: no 48dp touch-target padding, read as plain text instead of a disabled checkbox.
        Box(modifier.clearAndSetSemantics { contentDescription = label }) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                chip(Modifier)
            }
        }
    }
}

private data class TagPickerEntry(
    val key: String,
    val name: String,
    val tag: BackupTag?,
    val isSelected: Boolean,
    val isPartial: Boolean = false
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackupTagsRow(
    selectedTags: List<String>,
    availableTags: List<BackupTag>,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(index = 0, count = 1)
) {
    val subtitle = if (selectedTags.isEmpty()) {
        stringResource(R.string.tags_none)
    } else {
        selectedTags.joinToString(", ")
    }

    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        modifier = modifier,
        enabled = enabled,
        verticalAlignment = Alignment.CenterVertically,
        colors = expressiveListItemColors(),
        leadingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Label,
                contentDescription = null,
                tint = if (selectedTags.isNotEmpty() && enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    LocalContentColor.current
                }
            )
        },
        supportingContent = {
            Text(
                text = subtitle,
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
        content = { Text(text = stringResource(R.string.run_tasks_tags)) }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackupTagPickerSheet(
    availableTags: List<BackupTag>,
    selectedTags: List<String>,
    onToggleTag: (String) -> Unit,
    onCreateTag: suspend (name: String, colorArgb: Int) -> Result<BackupTag>,
    onUpdateTagColor: suspend (name: String, colorArgb: Int) -> Result<BackupTag>,
    onDeleteTag: suspend (name: String, removeFromSnapshots: Boolean) -> Result<Unit>,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.run_tasks_tags),
    confirmLabel: String? = null,
    confirmEnabled: Boolean = true,
    isConfirming: Boolean = false,
    confirmError: String? = null,
    onConfirmSelection: (() -> Unit)? = null,
    partialTags: Set<String> = emptySet(),
    extraTags: List<String> = emptyList(),
    tagSupportingText: ((String) -> String?)? = null
) {
    val scope = rememberCoroutineScope()
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingTag by remember { mutableStateOf<BackupTag?>(null) }
    var deletingTag by remember { mutableStateOf<BackupTag?>(null) }
    var isMutating by remember { mutableStateOf(false) }
    val isBusy = isMutating || isConfirming

    ModalBottomSheet(
        onDismissRequest = {
            if (!isBusy) {
                onDismissRequest()
            }
        },
        modifier = modifier.statusBarsPadding(),
        contentWindowInsets = {
            WindowInsets.safeDrawing
                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                .union(WindowInsets(bottom = 12.dp))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLargeEmphasized
                )
                FilledTonalButton(
                    onClick = { showCreateDialog = true },
                    enabled = !isBusy,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_new_tag))
                }
            }

            val entries = remember(availableTags, selectedTags, partialTags, extraTags) {
                val availableLower = availableTags.mapTo(HashSet(availableTags.size)) { it.name.lowercase() }
                val selectedLower = selectedTags.mapTo(HashSet(selectedTags.size)) { it.lowercase() }
                val partialLower = partialTags.mapTo(HashSet(partialTags.size)) { it.lowercase() }

                val seenOrphans = HashSet<String>()
                val orphanedTags = buildList {
                    for (name in selectedTags) {
                        val lower = name.lowercase()
                        if (lower !in availableLower && seenOrphans.add(lower)) add(name)
                    }
                    for (name in partialTags) {
                        val lower = name.lowercase()
                        if (lower !in availableLower && seenOrphans.add(lower)) add(name)
                    }
                    for (name in extraTags) {
                        val lower = name.lowercase()
                        if (lower !in availableLower && seenOrphans.add(lower)) add(name)
                    }
                }

                buildList(availableTags.size + orphanedTags.size) {
                    for (tag in availableTags) {
                        val lower = tag.name.lowercase()
                        val isSelected = lower in selectedLower
                        add(
                            TagPickerEntry(
                                key = "tracked_${tag.name}",
                                name = tag.name,
                                tag = tag,
                                isSelected = isSelected,
                                isPartial = !isSelected && lower in partialLower
                            )
                        )
                    }
                    for (tagName in orphanedTags) {
                        val lower = tagName.lowercase()
                        val isSelected = lower in selectedLower
                        add(
                            TagPickerEntry(
                                key = "orphan_$tagName",
                                name = tagName,
                                tag = null,
                                isSelected = isSelected,
                                isPartial = !isSelected && lower in partialLower
                            )
                        )
                    }
                }
            }

            if (entries.isEmpty()) {
                ExpressiveEmptyState(
                    icon = Icons.AutoMirrored.Outlined.Label,
                    title = stringResource(R.string.tags_empty_title),
                    subtitle = stringResource(R.string.tags_empty_hint),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
                    itemsIndexed(items = entries, key = { _, entry -> entry.key }) { index, entry ->
                        val shapes = ListItemDefaults.segmentedShapes(index = index, count = entries.size)
                        SegmentedListItem(
                            checked = entry.isSelected,
                            onCheckedChange = { onToggleTag(entry.name) },
                            shapes = shapes.copy(selectedShape = shapes.shape),
                            enabled = !isBusy,
                            verticalAlignment = Alignment.CenterVertically,
                            colors = expressiveListItemColors(
                                selectedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                                selectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.animateItem(),
                            supportingContent = tagSupportingText?.invoke(entry.name)?.let { supporting ->
                                {
                                    Text(
                                        text = supporting,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            trailingContent = entry.tag?.let { trackedTag ->
                                {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = { editingTag = trackedTag },
                                            enabled = !isBusy,
                                            shapes = IconButtonDefaults.shapes()
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Palette,
                                                contentDescription = stringResource(R.string.action_edit_tag_color)
                                            )
                                        }
                                        IconButton(
                                            onClick = { deletingTag = trackedTag },
                                            enabled = !isBusy,
                                            shapes = IconButtonDefaults.shapes()
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Delete,
                                                contentDescription = stringResource(R.string.action_delete_tag),
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            },
                            content = {
                                ExpressiveTagChip(
                                    label = entry.name,
                                    selected = entry.isSelected,
                                    indeterminate = entry.isPartial,
                                    tagColorArgb = entry.tag?.colorArgb
                                )
                            }
                        )
                    }
                }
            }

            if (confirmError != null) {
                Text(
                    text = confirmError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (onConfirmSelection != null) {
                Button(
                    onClick = onConfirmSelection,
                    enabled = confirmEnabled && !isBusy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isConfirming) {
                        LoadingIndicator(modifier = Modifier.size(20.dp))
                    } else {
                        Text(confirmLabel ?: stringResource(R.string.action_save))
                    }
                }
            }
        }
    }

    var createError by remember { mutableStateOf<String?>(null) }
    var editError by remember { mutableStateOf<String?>(null) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val defaultErrorMessage = stringResource(R.string.error_unknown)

    if (showCreateDialog) {
        TagColorEditorDialog(
            initialTag = null,
            existingTagNames = availableTags.map { it.name },
            isSaving = isMutating,
            errorMessage = createError,
            onDismissRequest = {
                if (!isMutating) {
                    createError = null
                    showCreateDialog = false
                }
            },
            onConfirm = { name, colorArgb ->
                isMutating = true
                createError = null
                scope.launch {
                    val result = onCreateTag(name, colorArgb)
                    isMutating = false
                    if (result.isSuccess) {
                        createError = null
                        showCreateDialog = false
                    } else {
                        createError = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: defaultErrorMessage
                    }
                }
            }
        )
    }

    editingTag?.let { tag ->
        TagColorEditorDialog(
            initialTag = tag,
            existingTagNames = availableTags.map { it.name },
            isSaving = isMutating,
            errorMessage = editError,
            onDismissRequest = {
                if (!isMutating) {
                    editError = null
                    editingTag = null
                }
            },
            onConfirm = { _, colorArgb ->
                isMutating = true
                editError = null
                scope.launch {
                    val result = onUpdateTagColor(tag.name, colorArgb)
                    isMutating = false
                    if (result.isSuccess) {
                        editError = null
                        editingTag = null
                    } else {
                        editError = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: defaultErrorMessage
                    }
                }
            }
        )
    }

    deletingTag?.let { tag ->
        var removeFromSnapshots by remember(tag.name) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = {
                if (!isMutating) {
                    deleteError = null
                    deletingTag = null
                }
            },
            title = { Text(stringResource(R.string.dialog_delete_tag_title, tag.name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        stringResource(
                            if (removeFromSnapshots) {
                                R.string.dialog_delete_tag_message_with_snapshots
                            } else {
                                R.string.dialog_delete_tag_message
                            }
                        )
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .toggleable(
                                value = removeFromSnapshots,
                                enabled = !isMutating,
                                role = Role.Checkbox,
                                onValueChange = { removeFromSnapshots = it }
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Checkbox(
                            checked = removeFromSnapshots,
                            onCheckedChange = null,
                            enabled = !isMutating
                        )
                        Text(
                            text = stringResource(R.string.dialog_delete_tag_remove_from_snapshots),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (deleteError != null) {
                        Text(
                            text = deleteError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        isMutating = true
                        deleteError = null
                        scope.launch {
                            val result = onDeleteTag(tag.name, removeFromSnapshots)
                            isMutating = false
                            if (result.isSuccess) {
                                deleteError = null
                                deletingTag = null
                            } else {
                                deleteError = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: defaultErrorMessage
                            }
                        }
                    },
                    enabled = !isMutating,
                    shapes = ButtonDefaults.shapes()
                ) {
                    if (isMutating) {
                        LoadingIndicator(modifier = Modifier.size(18.dp))
                    } else {
                        Text(
                            text = stringResource(R.string.action_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        deleteError = null
                        deletingTag = null
                    },
                    enabled = !isMutating,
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
fun TagColorEditorDialog(
    initialTag: BackupTag?,
    existingTagNames: List<String>,
    isSaving: Boolean = false,
    errorMessage: String? = null,
    onDismissRequest: () -> Unit,
    onConfirm: (name: String, colorArgb: Int) -> Unit
) {
    val isEditMode = initialTag != null
    var name by remember(initialTag) { mutableStateOf(initialTag?.name.orEmpty()) }
    var colorArgb by remember(initialTag) {
        mutableIntStateOf(initialTag?.colorArgb ?: BackupTagRules.SUGGESTED_COLOR_ARGBS.first())
    }
    var hexText by remember(initialTag) { mutableStateOf(formatRgbHex(colorArgb)) }

    val red = (colorArgb shr 16) and 0xFF
    val green = (colorArgb shr 8) and 0xFF
    val blue = colorArgb and 0xFF

    val updateColor: (Int) -> Unit = { newArgb ->
        colorArgb = newArgb
        hexText = formatRgbHex(newArgb)
    }

    val existingLower = remember(existingTagNames) {
        existingTagNames.mapTo(HashSet(existingTagNames.size)) { it.lowercase() }
    }
    val normalizedName = BackupTagRules.normalizeTagName(name)
    val validationError = if (isEditMode) {
        null
    } else {
        when (BackupTagRules.validateTagName(name)) {
            BackupTagRules.TagValidationError.EMPTY -> stringResource(R.string.tag_error_name_empty)
            BackupTagRules.TagValidationError.CONTAINS_COMMA -> stringResource(R.string.tag_error_name_comma)
            BackupTagRules.TagValidationError.RESERVED -> stringResource(R.string.tag_error_name_reserved)
            null -> if (normalizedName.lowercase() in existingLower) {
                stringResource(R.string.tag_error_name_duplicate)
            } else {
                null
            }
        }
    }
    val isHexValid = parseRgbHex(hexText) != null
    val canConfirm = !isSaving && isHexValid && (isEditMode || validationError == null)

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = if (isEditMode) {
                    stringResource(R.string.dialog_edit_tag_color_title)
                } else {
                    stringResource(R.string.dialog_new_tag_title)
                }
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val previewLabel = normalizedName.ifEmpty { stringResource(R.string.tag_preview_placeholder) }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExpressiveTagChip(
                        label = previewLabel,
                        selected = false,
                        tagColorArgb = colorArgb
                    )
                    ExpressiveTagChip(
                        label = previewLabel,
                        selected = true,
                        tagColorArgb = colorArgb
                    )
                }

                if (!isEditMode) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.tag_name_label)) },
                        singleLine = true,
                        isError = name.isNotEmpty() && validationError != null,
                        supportingText = if (name.isNotEmpty() && validationError != null) {
                            { Text(validationError) }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    BackupTagRules.SUGGESTED_COLOR_ARGBS.forEach { swatchArgb ->
                        val isSelected = swatchArgb == colorArgb
                        val swatchColor = Color(swatchArgb)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(swatchColor, CircleShape)
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    shape = CircleShape
                                )
                                .clickable { updateColor(swatchArgb) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = if (swatchColor.luminance() > 0.5f) Color.Black else Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                RgbChannelSlider(
                    label = stringResource(R.string.tag_color_red),
                    value = red,
                    onValueChange = { r -> updateColor(packRgb(r, green, blue)) }
                )
                RgbChannelSlider(
                    label = stringResource(R.string.tag_color_green),
                    value = green,
                    onValueChange = { g -> updateColor(packRgb(red, g, blue)) }
                )
                RgbChannelSlider(
                    label = stringResource(R.string.tag_color_blue),
                    value = blue,
                    onValueChange = { b -> updateColor(packRgb(red, green, b)) }
                )

                OutlinedTextField(
                    value = hexText,
                    onValueChange = { input ->
                        hexText = input
                        parseRgbHex(input)?.let { parsed ->
                            colorArgb = parsed
                        }
                    },
                    label = { Text(stringResource(R.string.tag_color_hex_label)) },
                    singleLine = true,
                    isError = !isHexValid,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMessage != null) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(normalizedName, colorArgb) },
                enabled = canConfirm,
                shapes = ButtonDefaults.shapes()
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismissRequest,
                enabled = !isSaving,
                shapes = ButtonDefaults.shapes()
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun RgbChannelSlider(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit
) {
    val sliderState = rememberSliderState(
        value = value.toFloat(),
        trackRange = 0f..255f
    )
    LaunchedEffect(sliderState, value) {
        val targetValue = value.toFloat().coerceIn(0f, 255f)
        if (sliderState.value != targetValue) {
            sliderState.value = targetValue
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.labelMedium)
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            state = sliderState,
            onValueChange = { newValue ->
                val rounded = newValue.roundToInt().coerceIn(0, 255)
                sliderState.value = rounded.toFloat()
                onValueChange(rounded)
            }
        )
    }
}

private fun packRgb(r: Int, g: Int, b: Int): Int {
    return (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
}

private fun formatRgbHex(argb: Int): String {
    return String.format("#%06X", argb and 0xFFFFFF)
}

private fun parseRgbHex(raw: String): Int? {
    val cleaned = raw.trim().removePrefix("#")
    if (cleaned.length != 6) return null
    val rgb = cleaned.toIntOrNull(16) ?: return null
    return (0xFF shl 24) or rgb
}
