package io.github.hddq.restoid.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toBitmap
import io.github.hddq.restoid.model.AppInfo
import kotlinx.serialization.Serializable
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal const val APP_INFO_CACHE_FILE = "app_info_cache_v2.json"
internal const val LEGACY_APP_INFO_CACHE_FILE = "app_info_cache.json"
internal const val APP_ICONS_CACHE_DIR = "app_icons"

@Serializable
data class CachedAppInfo(
    val name: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val apkPaths: List<String>,
    val firstInstallTime: Long = 0L,
    val isSystemApp: Boolean = false,
    val isLaunchable: Boolean = true,
    val isArchived: Boolean = false
)

fun CachedAppInfo.toAppInfo(icon: Drawable): AppInfo {
    return AppInfo(
        name = this.name,
        packageName = this.packageName,
        versionName = this.versionName,
        versionCode = this.versionCode,
        apkPaths = this.apkPaths,
        icon = icon,
        firstInstallTime = this.firstInstallTime,
        isSystemApp = this.isSystemApp,
        isLaunchable = this.isLaunchable,
        isArchived = this.isArchived
    )
}

fun AppInfo.toCachedAppInfo(): CachedAppInfo {
    return CachedAppInfo(
        name = this.name,
        packageName = this.packageName,
        versionName = this.versionName,
        versionCode = this.versionCode,
        apkPaths = this.apkPaths,
        firstInstallTime = this.firstInstallTime,
        isSystemApp = this.isSystemApp,
        isLaunchable = this.isLaunchable,
        isArchived = this.isArchived
    )
}

internal fun appIconFile(iconCacheDir: File, packageName: String): File? {
    if (
        packageName.isBlank() ||
        packageName.contains('/') ||
        packageName.contains('\\') ||
        packageName.contains("..")
    ) {
        return null
    }
    val file = File(iconCacheDir, "$packageName.png")
    return file.takeIf { it.parentFile == iconCacheDir }
}

internal fun stageCachedAppIcon(iconCacheDir: File, packageName: String, icon: Drawable): File? {
    if (appIconFile(iconCacheDir, packageName) == null) return null
    var tmp: File? = null
    return try {
        if (!iconCacheDir.exists() && !iconCacheDir.mkdirs() && !iconCacheDir.isDirectory) {
            return null
        }
        val bitmap = icon.toBitmap(config = Bitmap.Config.ARGB_8888)
        tmp = File.createTempFile("$packageName.", ".png.tmp", iconCacheDir)
        val written = tmp.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        if (!written) {
            tmp.delete()
            null
        } else {
            tmp
        }
    } catch (_: Exception) {
        tmp?.delete()
        null
    }
}

internal fun commitStagedAppIcon(stagedFile: File, iconCacheDir: File, packageName: String): Boolean {
    val target = appIconFile(iconCacheDir, packageName) ?: run {
        stagedFile.delete()
        return false
    }
    return try {
        Files.move(stagedFile.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        true
    } catch (_: Exception) {
        false
    } finally {
        if (stagedFile.exists()) {
            stagedFile.delete()
        }
    }
}

internal fun saveCachedAppIcon(iconCacheDir: File, packageName: String, icon: Drawable): Boolean {
    val staged = stageCachedAppIcon(iconCacheDir, packageName, icon) ?: return false
    return commitStagedAppIcon(staged, iconCacheDir, packageName)
}

internal fun loadCachedAppIcon(context: Context, iconCacheDir: File, packageName: String): Drawable? {
    val file = appIconFile(iconCacheDir, packageName) ?: return null
    if (!file.isFile) return null
    return try {
        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return null
        BitmapDrawable(context.resources, bitmap)
    } catch (_: Exception) {
        null
    }
}

internal fun deleteCachedAppIcon(iconCacheDir: File, packageName: String) {
    appIconFile(iconCacheDir, packageName)?.delete()
}

// One-time cleanup for the legacy Base64 icon cache (`app_info_cache.json`); remove in v1.6.0.
internal fun cleanupLegacyAppInfoCache(filesDir: File) {
    val legacyFile = File(filesDir, LEGACY_APP_INFO_CACHE_FILE)
    if (legacyFile.exists()) {
        legacyFile.delete()
    }
}
