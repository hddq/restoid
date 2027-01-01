package io.github.hddq.restoid.ui.snapshot

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.ResticRepository
import io.github.hddq.restoid.data.SnapshotNode
import io.github.hddq.restoid.util.LenientJson
import io.github.hddq.restoid.util.PrettyLenientJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

const val MAX_PREVIEW_FILE_SIZE = 16L * 1024 * 1024
private const val MAX_PDF_BITMAP_WIDTH = 2048

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
private const val MAX_TEXT_LINE_LENGTH = 2_000

internal fun computePdfBitmapSize(pageWidth: Int, pageHeight: Int, targetWidth: Int): Pair<Int, Int> {
    val safePageWidth = pageWidth.coerceAtLeast(1)
    val safePageHeight = pageHeight.coerceAtLeast(1)
    val maxWidth = targetWidth.coerceIn(1, MAX_PDF_BITMAP_WIDTH)
    val maxHeight = maxWidth * 2
    val scale = minOf(maxWidth.toDouble() / safePageWidth, maxHeight.toDouble() / safePageHeight)
    val bitmapWidth = (safePageWidth * scale).roundToInt().coerceIn(1, maxWidth)
    val bitmapHeight = (safePageHeight * scale).roundToInt().coerceIn(1, maxHeight)
    return bitmapWidth to bitmapHeight
}

private class RepoAccess(
    val path: String,
    val password: String,
    val environment: Map<String, String>,
    val options: Map<String, String>
)

private suspend fun RepositoriesRepository.selectedRepoAccess(application: Application): RepoAccess =
    withContext(Dispatchers.IO) {
        val key = selectedRepository.value
        val path = key?.let { getRepositoryByKey(it)?.path }
        val password = key?.let { getRepositoryPassword(it) }
        if (key == null || path == null || password == null) {
            throw IllegalStateException(application.getString(R.string.error_repository_password_or_id_not_found))
        }
        RepoAccess(path, password, getExecutionEnvironmentVariables(key), getExecutionResticOptions(key))
    }

data class SnapshotBrowserUiState(
    val isLoading: Boolean = true,
    val nodes: List<SnapshotNode> = emptyList(),
    val error: String? = null
)

class SnapshotBrowserViewModel(
    private val application: Application,
    private val repositoriesRepository: RepositoriesRepository,
    private val resticRepository: ResticRepository,
    private val snapshotId: String,
    private val dir: String
) : ViewModel() {

    private val _uiState = MutableStateFlow(SnapshotBrowserUiState())
    val uiState: StateFlow<SnapshotBrowserUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun load() {
        _uiState.value = SnapshotBrowserUiState()
        viewModelScope.launch {
            val result = runCatching { repositoriesRepository.selectedRepoAccess(application) }.mapCatching { access ->
                resticRepository.listDirectory(
                    access.path, access.password, snapshotId, dir, access.environment, access.options
                ).getOrThrow()
            }
            _uiState.value = result.fold(
                onSuccess = { SnapshotBrowserUiState(isLoading = false, nodes = it) },
                onFailure = { SnapshotBrowserUiState(isLoading = false, error = it.message.orEmpty()) }
            )
        }
    }
}

sealed interface FilePreview {
    data object Loading : FilePreview
    data class Text(val lines: List<String>) : FilePreview
    data class Image(val file: File) : FilePreview
    data class Pdf(val pageCount: Int) : FilePreview
    data object Unsupported : FilePreview
    data class Error(val message: String) : FilePreview
}

class SnapshotFilePreviewViewModel(
    private val application: Application,
    private val repositoriesRepository: RepositoriesRepository,
    private val resticRepository: ResticRepository,
    private val snapshotId: String,
    private val filePath: String
) : ViewModel() {

    private val _preview = MutableStateFlow<FilePreview>(FilePreview.Loading)
    val preview: StateFlow<FilePreview> = _preview.asStateFlow()

    // One directory per preview, so a closing preview never deletes the next one's file.
    private val previewDir = File(application.cacheDir, "snapshot_preview/${UUID.randomUUID()}")
    private val pdfLock = Any()
    private var pdfRenderer: PdfRenderer? = null
    private var pdfCleared = false

    init {
        load()
    }

    fun load() {
        _preview.value = FilePreview.Loading
        viewModelScope.launch {
            _preview.value = runCatching { loadPreview() }.getOrElse { FilePreview.Error(it.message.orEmpty()) }
        }
    }

    private suspend fun loadPreview(): FilePreview {
        val access = repositoriesRepository.selectedRepoAccess(application)
        val extension = filePath.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        val target = withContext(Dispatchers.IO) {
            previewDir.deleteRecursively()
            previewDir.mkdirs()
            File(previewDir, "preview.$extension")
        }
        val file = resticRepository.dumpToFile(
            access.path, access.password, snapshotId, filePath, target, access.environment, access.options
        ).getOrThrow()
        return withContext(Dispatchers.IO) {
            // The size from `ls` is snapshot metadata; check the dumped file too before reading it.
            if (file.length() > MAX_PREVIEW_FILE_SIZE) return@withContext FilePreview.Unsupported
            when (extension) {
                in IMAGE_EXTENSIONS -> FilePreview.Image(file)
                "pdf" -> {
                    val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    val renderer = try {
                        PdfRenderer(pfd)
                    } catch (e: Throwable) {
                        runCatching { pfd.close() }
                        throw e
                    }
                    val pageCount = synchronized(pdfLock) {
                        if (pdfCleared) {
                            renderer.close()
                            return@withContext FilePreview.Unsupported
                        }
                        pdfRenderer?.close()
                        pdfRenderer = renderer
                        renderer.pageCount
                    }
                    FilePreview.Pdf(pageCount)
                }
                else -> readTextPreview(file, extension)
            }
        }
    }

    private fun readTextPreview(file: File, extension: String): FilePreview {
        val bytes = file.readBytes()
        // A NUL byte near the start means a binary file, not text.
        if ((0 until minOf(bytes.size, 8192)).any { bytes[it] == 0.toByte() }) return FilePreview.Unsupported
        var text = bytes.decodeToString()
        if (extension == "json") {
            text = runCatching {
                PrettyLenientJson.encodeToString(JsonElement.serializer(), LenientJson.parseToJsonElement(text))
            }.getOrDefault(text)
        }
        // Split very long lines so one huge line (e.g. minified data) doesn't stall text layout.
        val lines = text.lines().flatMap { line ->
            if (line.length <= MAX_TEXT_LINE_LENGTH) listOf(line) else line.chunked(MAX_TEXT_LINE_LENGTH)
        }
        return FilePreview.Text(lines)
    }

    suspend fun renderPdfPage(index: Int, width: Int): Bitmap? = withContext(Dispatchers.IO) {
        synchronized(pdfLock) {
            val renderer = pdfRenderer ?: return@synchronized null
            renderer.openPage(index).use { page ->
                // Cap dimensions uniformly so crafted tall pages can't allocate huge bitmaps or distort aspect ratio.
                val (bitmapWidth, bitmapHeight) = computePdfBitmapSize(page.width, page.height, width)
                Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888).also { bitmap ->
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
    }

    override fun onCleared() {
        synchronized(pdfLock) {
            pdfCleared = true
            pdfRenderer?.close()
            pdfRenderer = null
        }
        previewDir.deleteRecursively()
    }
}
