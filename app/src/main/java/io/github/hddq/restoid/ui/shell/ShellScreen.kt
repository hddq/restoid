package io.github.hddq.restoid.ui.shell

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hddq.restoid.LocalAppBarActions
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.components.expressiveListItemColors

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShellScreen(
    viewModel: ShellViewModel
) {
    val lines by viewModel.lines.collectAsStateWithLifecycle()
    val isRunning by viewModel.isRunning.collectAsStateWithLifecycle()
    var command by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    var wordWrap by rememberSaveable { mutableStateOf(true) }

    val appBarActions = LocalAppBarActions.current
    DisposableEffect(wordWrap) {
        appBarActions.value = {
            IconToggleButton(
                checked = wordWrap,
                onCheckedChange = { wordWrap = it },
                shapes = IconButtonDefaults.toggleableShapes()
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.WrapText,
                    contentDescription = stringResource(R.string.shell_word_wrap)
                )
            }
        }
        onDispose { appBarActions.value = null }
    }

    // Follow new output only while the previous last line is on screen, so scrolling back stays put.
    val lastLineId = lines.lastOrNull()?.id
    var previousLastLineId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(lastLineId) {
        val previous = previousLastLineId
        previousLastLineId = lastLineId
        val wasAtBottom = previous == null || listState.layoutInfo.visibleItemsInfo.any { it.key == previous }
        if (lines.isNotEmpty() && wasAtBottom) listState.scrollToItem(lines.lastIndex)
    }

    val submit = {
        if (!isRunning && command.isNotBlank()) {
            viewModel.run(command)
            command = ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp)
    ) {
        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            val viewportWidth = maxWidth
            SelectionContainer {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxHeight()
                        .then(if (wordWrap) Modifier else Modifier.horizontalScroll(rememberScrollState()))
                        .widthIn(min = viewportWidth)
                ) {
                    items(lines, key = { it.id }) { line ->
                        Text(
                            text = line.text,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            softWrap = wordWrap
                        )
                    }
                }
            }
        }
        SegmentedListItem(
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
            colors = expressiveListItemColors(),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .windowInsetsPadding(
                    WindowInsets.navigationBars.exclude(WindowInsets.ime).union(WindowInsets(bottom = 12.dp))
                )
                .padding(top = 12.dp),
            trailingContent = {
                if (isRunning) {
                    LoadingIndicator(modifier = Modifier.size(24.dp))
                } else {
                    IconButton(onClick = submit, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = stringResource(R.string.shell_run))
                    }
                }
            }
        ) {
            OutlinedTextField(
                value = command,
                onValueChange = { command = it },
                label = { Text(stringResource(R.string.shell_command_label)) },
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Send
                ),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
