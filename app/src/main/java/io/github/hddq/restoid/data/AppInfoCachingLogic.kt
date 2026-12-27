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

internal fun saveCachedAppIcon(iconCacheDir: File, packageName: String, icon: Drawable): Boolean {
    val target = appIconFile(iconCacheDir, packageName) ?: return false
    return try {
        if (!iconCacheDir.exists() && !iconCacheDir.mkdirs() && !iconCacheDir.isDirectory) {
            return false
        }
        val bitmap = icon.toBitmap(config = Bitmap.Config.ARGB_8888)
        val tmp = File(iconCacheDir, "$packageName.png.tmp")
        val written = tmp.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        if (!written) {
            tmp.delete()
            return false
        }
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return false
            }
        }
        true
    } catch (_: Exception) {
        false
    }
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
