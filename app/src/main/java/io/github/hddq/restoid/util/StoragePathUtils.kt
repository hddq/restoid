package io.github.hddq.restoid.util

import android.net.Uri
import android.os.Environment
import java.io.File
import java.net.URI

object StoragePathUtils {

    internal fun primaryExternalStoragePath(userId: Int = 0): String =
        runCatching { Environment.getExternalStorageDirectory()?.absolutePath?.trimEnd('/') }
            .getOrNull()
            .takeUnless { it.isNullOrEmpty() }
            ?: "/storage/emulated/$userId"

    /**
     * Normalizes a user-typed or browsed path (or `file://` URI) into a clean absolute filesystem path.
     * Returns null if the input is blank, relative, or a `content://` URI.
     */
    fun normalizeDirectoryPath(raw: String, trimWhitespace: Boolean = true): String? {
        val candidate = if (trimWhitespace) raw.trim() else raw
        if (candidate.isBlank() || candidate.startsWith("content://")) return null

        val extractedPath = if (candidate.startsWith("file://")) {
            runCatching { URI(candidate).path }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: runCatching { Uri.parse(candidate).path }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                ?: candidate.removePrefix("file://")
        } else {
            candidate
        }

        if (!extractedPath.startsWith("/")) return null
        val segments = ArrayDeque<String>()
        for (part in extractedPath.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) segments.removeLast()
                else -> segments.addLast(part)
            }
        }
        return if (segments.isEmpty()) "/" else "/${segments.joinToString("/")}"
    }

    /**
     * Canonicalizes common Android storage symlinks so paths match the canonical paths used by
     * restic backups (`/data/data` always targets user 0; `/sdcard` targets the current user's
     * shared storage).
     */
    fun canonicalizeAndroidPath(
        path: String,
        userId: Int = runCatching { DeviceUtils.currentUserId() }.getOrDefault(0),
        primaryStoragePath: String = primaryExternalStoragePath(userId)
    ): String = when {
        path == "/data/data" -> "/data/user/0"
        path.startsWith("/data/data/") -> "/data/user/0/${path.removePrefix("/data/data/")}"
        path == "/sdcard" -> primaryStoragePath
        path.startsWith("/sdcard/") -> "$primaryStoragePath/${path.removePrefix("/sdcard/")}"
        else -> path
    }

    /**
     * Resolves any stored custom directory entry (direct path or `file://` URI)
     * into a normalized filesystem path without stripping significant trailing spaces from directory names.
     */
    fun resolveCustomDirectoryPath(entry: String): String? =
        normalizeDirectoryPath(entry, trimWhitespace = false)?.let(::canonicalizeAndroidPath)

    /**
     * Returns a canonical comparison key for a directory entry so equivalent paths
     * (whether added as `file://` URI or direct path) are deduplicated accurately.
     */
    fun resolveCustomDirectoryKey(entry: String): String {
        val resolvedPath = resolveCustomDirectoryPath(entry) ?: return entry
        return runCatching { File(resolvedPath).canonicalPath }.getOrDefault(resolvedPath)
    }
}
