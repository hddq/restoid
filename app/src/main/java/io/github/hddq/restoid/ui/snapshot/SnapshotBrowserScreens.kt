package io.github.hddq.restoid.ui.snapshot

import android.content.ClipData
import android.graphics.Bitmap
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import io.github.hddq.restoid.R
import io.github.hddq.restoid.RestoidApplication
import io.github.hddq.restoid.data.SnapshotNode
import io.github.hddq.restoid.ui.components.ExpressiveEmptyState
import io.github.hddq.restoid.ui.components.expressiveListItemColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val modifiedAtFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

const val SNAPSHOT_BROWSER_ROUTE = "snapshot_browser/{snapshotId}?path={path}"
const val SNAPSHOT_FILE_PREVIEW_ROUTE = "snapshot_file/{snapshotId}?path={path}"

fun snapshotBrowserRoute(snapshotId: String, dir: String) = "snapshot_browser/$snapshotId?path=${Uri.encode(dir)}"

fun snapshotFilePreviewRoute(snapshotId: String, path: String) = "snapshot_file/$snapshotId?path=${Uri.encode(path)}"

/** Whether [node] can be opened: folders always, regular files up to [MAX_PREVIEW_FILE_SIZE]. */
fun SnapshotNode.canOpen(): Boolean = isDirectory || (type == "file" && size <= MAX_PREVIEW_FILE_SIZE)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SnapshotBrowserScreen(
    snapshotId: String,
    dir: String,
    onOpenNode: (SnapshotNode) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val application = LocalContext.current.applicationContext as RestoidApplication
    val viewModel: SnapshotBrowserViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                SnapshotBrowserViewModel(
                    application,
                    application.repositoriesRepository,
                    application.resticRepository,
                    snapshotId,
                    dir
                )
            }
        }
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    when {
        uiState.isLoading -> CenteredBox(modifier) { LoadingIndicator() }
        uiState.error != null -> CenteredBox(modifier) { LoadErrorState(uiState.error.orEmpty(), viewModel::load) }
        uiState.nodes.isEmpty() -> CenteredBox(modifier) {
            ExpressiveEmptyState(icon = Icons.Outlined.FolderOff, title = stringResource(R.string.snapshot_browser_empty))
        }
        else -> LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = 16.dp + contentPadding.calculateBottomPadding()
            ),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            itemsIndexed(uiState.nodes, key = { _, node -> node.path }) { index, node ->
                SnapshotNodeItem(
                    node = node,
                    shapes = ListItemDefaults.segmentedShapes(index = index, count = uiState.nodes.size),
                    onClick = { onOpenNode(node) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SnapshotNodeItem(
    node: SnapshotNode,
    shapes: ListItemShapes,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val copiedText = stringResource(R.string.path_copied_to_clipboard)
    val modifiedAt = remember(node.modifiedAt) {
        runCatching { OffsetDateTime.parse(node.modifiedAt).format(modifiedAtFormatter) }.getOrDefault("")
    }
    val canOpen = node.canOpen()
    val contentModifier = if (canOpen) Modifier else Modifier.alpha(0.38f)
    val details = when {
        node.isDirectory -> modifiedAt
        node.type != "file" -> stringResource(R.string.snapshot_browser_no_preview)
        node.size > MAX_PREVIEW_FILE_SIZE -> stringResource(
            R.string.snapshot_browser_too_large,
            Formatter.formatShortFileSize(context, node.size)
        )
        else -> listOf(Formatter.formatShortFileSize(context, node.size), modifiedAt)
            .filter { it.isNotEmpty() }
            .joinToString(" • ")
    }
    val copyPath: () -> Unit = {
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Path", node.path)))
            Toast.makeText(context, copiedText, Toast.LENGTH_SHORT).show()
        }
    }
    val leading: @Composable () -> Unit = {
        Icon(
            if (node.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = contentModifier
        )
    }
    val supporting: (@Composable () -> Unit)? = details.takeIf { it.isNotEmpty() }?.let {
        { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, modifier = contentModifier) }
    }
    val content: @Composable () -> Unit = {
        Text(node.name, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 2, modifier = contentModifier)
    }
    if (canOpen) {
        SegmentedListItem(
            onClick = onClick,
            onLongClick = copyPath,
            shapes = shapes,
            modifier = modifier,
            colors = expressiveListItemColors(),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = leading,
            supportingContent = supporting,
            content = content
        )
    } else {
        // Non-clickable overload omits OnClick from TalkBack while keeping long-press to copy the path.
        SegmentedListItem(
            shapes = shapes,
            modifier = modifier
                .pointerInput(node.path) {
                    detectTapGestures(
                        onLongPress = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            copyPath()
                        }
                    )
                }
                .semantics(mergeDescendants = true) {
                    onLongClick {
                        copyPath()
                        true
                    }
                },
            colors = expressiveListItemColors(),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = leading,
            supportingContent = supporting,
            content = content
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SnapshotFilePreviewScreen(
    snapshotId: String,
    filePath: String,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val application = LocalContext.current.applicationContext as RestoidApplication
    val viewModel: SnapshotFilePreviewViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                SnapshotFilePreviewViewModel(
                    application,
                    application.repositoriesRepository,
                    application.resticRepository,
                    snapshotId,
                    filePath
                )
            }
        }
    )
    val preview by viewModel.preview.collectAsStateWithLifecycle()

    when (val current = preview) {
        FilePreview.Loading -> CenteredBox(modifier) { LoadingIndicator() }
        is FilePreview.Error -> CenteredBox(modifier) { LoadErrorState(current.message, viewModel::load) }
        FilePreview.Unsupported -> CenteredBox(modifier) { NoPreviewState() }
        is FilePreview.Text -> TextPreview(current.lines, contentPadding, modifier)
        is FilePreview.Image -> ImagePreview(current.file, modifier)
        is FilePreview.Pdf -> PdfPreview(current.pageCount, viewModel::renderPdfPage, contentPadding, modifier)
    }
}

@Composable
private fun TextPreview(lines: List<String>, contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 8.dp,
            end = 16.dp,
            bottom = 16.dp + contentPadding.calculateBottomPadding()
        )
    ) {
        items(lines) { line ->
            Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun ImagePreview(file: File, modifier: Modifier = Modifier) {
    var failed by remember(file) { mutableStateOf(false) }
    var scale by remember(file) { mutableFloatStateOf(1f) }
    var offset by remember(file) { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { _, zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 8f)
        offset = if (scale == 1f) Offset.Zero else offset + panChange * scale
    }
    if (failed) {
        CenteredBox(modifier) { NoPreviewState() }
        return
    }
    val context = LocalContext.current
    val request = remember(file) {
        ImageRequest.Builder(context)
            .data(file)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = file.name,
        contentScale = ContentScale.Fit,
        onError = { failed = true },
        modifier = modifier
            .fillMaxSize()
            .transformable(transformState)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
    )
}

private sealed interface PdfPageState {
    data object Loading : PdfPageState
    data class Ready(val bitmap: Bitmap) : PdfPageState
    data object Failed : PdfPageState
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PdfPreview(
    pageCount: Int,
    renderPage: suspend (index: Int, width: Int) -> Bitmap?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val pageWidthPx = with(LocalDensity.current) { (maxWidth - 32.dp).roundToPx() }.coerceIn(1, 2048)
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = 16.dp + contentPadding.calculateBottomPadding()
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(pageCount) { index ->
                val pageState by produceState<PdfPageState>(PdfPageState.Loading, index, pageWidthPx) {
                    value = try {
                        renderPage(index, pageWidthPx)?.let(PdfPageState::Ready) ?: PdfPageState.Failed
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        PdfPageState.Failed
                    }
                }
                when (val state = pageState) {
                    PdfPageState.Loading -> Box(
                        Modifier.fillMaxWidth().aspectRatio(1f / 1.414f),
                        contentAlignment = Alignment.Center
                    ) {
                        LoadingIndicator()
                    }
                    PdfPageState.Failed -> Box(
                        Modifier.fillMaxWidth().aspectRatio(1f / 1.414f),
                        contentAlignment = Alignment.Center
                    ) {
                        ExpressiveEmptyState(
                            icon = Icons.Outlined.ErrorOutline,
                            title = stringResource(R.string.snapshot_browser_load_failed),
                            iconTint = MaterialTheme.colorScheme.error
                        )
                    }
                    is PdfPageState.Ready -> Image(
                        bitmap = state.bitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.snapshot_preview_pdf_page, index + 1, pageCount),
                        modifier = Modifier.fillMaxWidth().aspectRatio(state.bitmap.width.toFloat() / state.bitmap.height)
                    )
                }
            }
        }
    }
}

@Composable
private fun CenteredBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier = modifier.fillMaxSize().padding(bottom = 48.dp), contentAlignment = Alignment.Center) {
        content()
    }
}

@Composable
private fun NoPreviewState() {
    ExpressiveEmptyState(icon = Icons.Outlined.VisibilityOff, title = stringResource(R.string.snapshot_browser_no_preview))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoadErrorState(message: String, onRetry: () -> Unit) {
    ExpressiveEmptyState(
        icon = Icons.Outlined.ErrorOutline,
        title = stringResource(R.string.snapshot_browser_load_failed),
        subtitle = message.ifEmpty { null },
        iconTint = MaterialTheme.colorScheme.error,
        action = {
            FilledTonalButton(onClick = onRetry, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_retry))
            }
        }
    )
}
