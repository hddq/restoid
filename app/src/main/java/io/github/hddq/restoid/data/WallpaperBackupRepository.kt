package io.github.hddq.restoid.data

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Environment
import android.os.Process
import androidx.core.content.ContextCompat
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.util.DeviceUtils
import io.github.hddq.restoid.util.shellQuote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

@Serializable
data class WallpaperBackupPayload(
    val formatVersion: Int = FORMAT_VERSION,
    val hasHome: Boolean = false,
    val hasLock: Boolean = false,
    val lockSharesHome: Boolean = false,
    val homeFileName: String? = null,
    val lockFileName: String? = null
) {
    companion object {
        const val FORMAT_VERSION = 1
    }
}

data class ExportedWallpaperResult(
    val hasHome: Boolean,
    val hasLock: Boolean,
    val lockSharesHome: Boolean = hasHome && !hasLock,
    val totalSizeBytes: Long,
    val outputDir: File
)

data class ImportedWallpaperResult(
    val restoredHome: Boolean,
    val restoredLock: Boolean
)

internal interface WallpaperPlatform {
    fun hasLiveWallpaper(): Boolean
    fun hasStorageAccess(): Boolean
    fun hasRootAccess(): Boolean
    fun isSetWallpaperAllowed(): Boolean
    fun openWallpaperStream(which: Int): InputStream?
    fun copySystemWallpaperViaRoot(which: Int, destination: File): Boolean
    fun exportBuiltInWallpaper(destination: File): Boolean
    fun applyWallpaperStream(input: InputStream, which: Int): Int
}

internal class AndroidWallpaperPlatform(
    private val context: Context
) : WallpaperPlatform {
    private val wallpaperManager: WallpaperManager
        get() = WallpaperManager.getInstance(context)

    override fun hasLiveWallpaper(): Boolean {
        val manager = wallpaperManager
        if (manager.wallpaperInfo != null) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK) != null) return true
        }
        return false
    }

    override fun hasStorageAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    override fun hasRootAccess(): Boolean {
        return runCatching { Shell.getShell().isRoot }.getOrDefault(false)
    }

    override fun isSetWallpaperAllowed(): Boolean {
        return wallpaperManager.isSetWallpaperAllowed
    }

    @SuppressLint("MissingPermission")
    override fun openWallpaperStream(which: Int): InputStream? {
        val pfd = wallpaperManager.getWallpaperFile(which) ?: return null
        return object : FileInputStream(pfd.fileDescriptor) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    try {
                        pfd.close()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    override fun copySystemWallpaperViaRoot(which: Int, destination: File): Boolean {
        val userId = DeviceUtils.currentUserId()
        val systemDir = "/data/system/users/$userId"
        val candidates = if (which == WallpaperManager.FLAG_LOCK) {
            listOf("$systemDir/wallpaper_lock_orig", "$systemDir/wallpaper_lock")
        } else {
            listOf("$systemDir/wallpaper_orig", "$systemDir/wallpaper")
        }
        val uid = Process.myUid()
        val quotedDst = shellQuote(destination.absolutePath)
        var sawExistingFailure = false
        for (src in candidates) {
            val quotedSrc = shellQuote(src)
            val result = Shell.cmd(
                "if [ -s $quotedSrc ]; then cp -f $quotedSrc $quotedDst && chown $uid:$uid $quotedDst && chmod 600 $quotedDst; else printf '__MISSING__\\n'; fi"
            ).exec()
            if (result.isSuccess && destination.isFile && destination.length() > 0L) {
                return true
            }
            destination.delete()
            if (!result.isSuccess || result.out.none { it == "__MISSING__" }) {
                sawExistingFailure = true
            }
        }
        if (sawExistingFailure) {
            val target = if (which == WallpaperManager.FLAG_LOCK) "lock" else "home"
            throw IllegalStateException("Failed to copy existing $target wallpaper via root")
        }
        return false
    }

    override fun exportBuiltInWallpaper(destination: File): Boolean {
        val drawable = wallpaperManager.builtInDrawable ?: return false
        var allocatedBitmap: Bitmap? = null
        val bitmap = if (drawable is BitmapDrawable) {
            drawable.bitmap ?: return false
        } else {
            val width = drawable.intrinsicWidth.takeIf { it > 0 }
                ?: wallpaperManager.desiredMinimumWidth.takeIf { it > 0 }
                ?: return false
            val height = drawable.intrinsicHeight.takeIf { it > 0 }
                ?: wallpaperManager.desiredMinimumHeight.takeIf { it > 0 }
                ?: return false
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bmp ->
                allocatedBitmap = bmp
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
            }
        }
        return try {
            val compressed = destination.outputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            }
            if (compressed && destination.isFile && destination.length() > 0L) {
                true
            } else {
                destination.delete()
                false
            }
        } finally {
            allocatedBitmap?.recycle()
        }
    }

    override fun applyWallpaperStream(input: InputStream, which: Int): Int {
        return wallpaperManager.setStream(input, null, true, which)
    }
}

class WallpaperBackupRepository internal constructor(
    private val platform: WallpaperPlatform
) {
    constructor(context: Context) : this(AndroidWallpaperPlatform(context.applicationContext))

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    suspend fun exportWallpaper(
        outputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ExportedWallpaperResult = withContext(Dispatchers.IO) {
        if (shouldStop()) {
            throw IllegalStateException("Wallpaper export cancelled")
        }
        if (platform.hasLiveWallpaper()) {
            throw IllegalStateException("Live wallpapers are not supported for wallpaper backup")
        }

        val hasStorageAccess = platform.hasStorageAccess()
        val hasRootAccess = platform.hasRootAccess()
        if (!hasStorageAccess && !hasRootAccess) {
            throw IllegalStateException("Root or All Files Access is required to back up wallpaper")
        }

        outputDir.deleteRecursively()
        if (!outputDir.mkdirs() && !outputDir.isDirectory) {
            throw IllegalStateException("Failed to create wallpaper staging directory: ${outputDir.absolutePath}")
        }

        try {
            val homeFile = File(outputDir, HOME_WALLPAPER_FILE_NAME)
            val lockFile = File(outputDir, LOCK_WALLPAPER_FILE_NAME)

            var hasHome = exportTarget(WallpaperManager.FLAG_SYSTEM, homeFile, hasStorageAccess, hasRootAccess, shouldStop)
            if (shouldStop()) {
                throw IllegalStateException("Wallpaper export cancelled")
            }
            val hasLock = exportTarget(WallpaperManager.FLAG_LOCK, lockFile, hasStorageAccess, hasRootAccess, shouldStop)
            if (shouldStop()) {
                throw IllegalStateException("Wallpaper export cancelled")
            }

            if (!hasHome) {
                hasHome = platform.exportBuiltInWallpaper(homeFile)
                if (shouldStop()) {
                    throw IllegalStateException("Wallpaper export cancelled")
                }
            }

            if (!hasHome && !hasLock) {
                throw IllegalStateException("No static wallpaper found to back up")
            }

            val payload = WallpaperBackupPayload(
                hasHome = hasHome,
                hasLock = hasLock,
                lockSharesHome = hasHome && !hasLock,
                homeFileName = if (hasHome) HOME_WALLPAPER_FILE_NAME else null,
                lockFileName = if (hasLock) LOCK_WALLPAPER_FILE_NAME else null
            )
            val manifestFile = File(outputDir, WALLPAPER_MANIFEST_FILE_NAME)
            manifestFile.writeText(json.encodeToString(WallpaperBackupPayload.serializer(), payload))

            val totalSize = manifestFile.length() +
                (if (hasHome) homeFile.length() else 0L) +
                (if (hasLock) lockFile.length() else 0L)

            ExportedWallpaperResult(
                hasHome = hasHome,
                hasLock = hasLock,
                lockSharesHome = payload.lockSharesHome,
                totalSizeBytes = totalSize,
                outputDir = outputDir
            )
        } catch (t: Throwable) {
            outputDir.deleteRecursively()
            throw t
        }
    }

    private fun exportTarget(
        which: Int,
        destination: File,
        hasStorageAccess: Boolean,
        hasRootAccess: Boolean,
        shouldStop: () -> Boolean
    ): Boolean {
        if (hasStorageAccess) {
            try {
                val stream = platform.openWallpaperStream(which)
                if (stream != null) {
                    stream.use { input ->
                        destination.outputStream().use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                if (shouldStop()) {
                                    throw IllegalStateException("Wallpaper export cancelled")
                                }
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    if (destination.isFile && destination.length() > 0L) {
                        return true
                    }
                    destination.delete()
                }
            } catch (se: SecurityException) {
                destination.delete()
                if (!hasRootAccess) {
                    throw IllegalStateException("Permission denied while reading wallpaper", se)
                }
            }
        }
        if (hasRootAccess) {
            if (shouldStop()) {
                throw IllegalStateException("Wallpaper export cancelled")
            }
            return platform.copySystemWallpaperViaRoot(which, destination)
        }
        return false
    }

    suspend fun importWallpaper(
        inputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ImportedWallpaperResult = withContext(Dispatchers.IO) {
        if (shouldStop()) {
            throw IllegalStateException("Wallpaper restore cancelled")
        }
        if (!platform.isSetWallpaperAllowed()) {
            throw IllegalStateException("Setting wallpaper is not allowed on this device")
        }

        val manifestFile = File(inputDir, WALLPAPER_MANIFEST_FILE_NAME)
        if (!manifestFile.isFile) {
            throw IllegalStateException("Wallpaper backup manifest not found: ${manifestFile.absolutePath}")
        }
        val payload = json.decodeFromString(WallpaperBackupPayload.serializer(), manifestFile.readText())
        if (!payload.hasHome && !payload.hasLock) {
            throw IllegalStateException("Wallpaper backup contains no wallpaper images")
        }

        val homeFile = if (payload.hasHome) {
            resolveWallpaperImageFile(
                inputDir = inputDir,
                fileName = payload.homeFileName ?: HOME_WALLPAPER_FILE_NAME,
                allowedFileName = HOME_WALLPAPER_FILE_NAME,
                label = "Home"
            )
        } else {
            null
        }
        val lockFile = if (payload.hasLock) {
            resolveWallpaperImageFile(
                inputDir = inputDir,
                fileName = payload.lockFileName ?: LOCK_WALLPAPER_FILE_NAME,
                allowedFileName = LOCK_WALLPAPER_FILE_NAME,
                label = "Lock"
            )
        } else {
            null
        }

        var restoredHome = false
        var restoredLock = false

        if (homeFile != null) {
            if (shouldStop()) throw IllegalStateException("Wallpaper restore cancelled")
            val which = if (payload.lockSharesHome && !payload.hasLock) {
                WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
            } else {
                WallpaperManager.FLAG_SYSTEM
            }
            homeFile.inputStream().use { input ->
                val id = platform.applyWallpaperStream(input, which)
                if (id == 0) {
                    throw IllegalStateException("Failed to apply home wallpaper (WallpaperManager returned 0)")
                }
            }
            restoredHome = true
            if (payload.lockSharesHome && !payload.hasLock) {
                restoredLock = true
            }
        }

        if (lockFile != null) {
            if (shouldStop()) throw IllegalStateException("Wallpaper restore cancelled")
            lockFile.inputStream().use { input ->
                val id = platform.applyWallpaperStream(input, WallpaperManager.FLAG_LOCK)
                if (id == 0) {
                    throw IllegalStateException("Failed to apply lock wallpaper (WallpaperManager returned 0)")
                }
            }
            restoredLock = true
        }

        ImportedWallpaperResult(
            restoredHome = restoredHome,
            restoredLock = restoredLock
        )
    }

    private fun resolveWallpaperImageFile(
        inputDir: File,
        fileName: String,
        allowedFileName: String,
        label: String
    ): File {
        if (fileName != allowedFileName || fileName.contains('/') || fileName.contains('\\') || fileName.contains("..")) {
            throw IllegalStateException("Invalid $label wallpaper file name: $fileName")
        }
        val canonicalDir = inputDir.canonicalFile
        val resolved = File(canonicalDir, fileName).canonicalFile
        if (resolved.parentFile != canonicalDir) {
            throw IllegalStateException("$label wallpaper path escapes backup directory: $fileName")
        }
        if (!resolved.isFile || resolved.length() == 0L) {
            throw IllegalStateException("$label wallpaper image not found: ${resolved.absolutePath}")
        }
        return resolved
    }

    companion object {
        const val WALLPAPER_MANIFEST_FILE_NAME = "wallpaper.json"
        const val WALLPAPER_RELATIVE_STAGING_PATH = "device-data/wallpaper"
        const val HOME_WALLPAPER_FILE_NAME = "wallpaper_home"
        const val LOCK_WALLPAPER_FILE_NAME = "wallpaper_lock"
    }
}
