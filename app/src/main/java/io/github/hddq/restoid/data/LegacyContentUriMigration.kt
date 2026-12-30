package io.github.hddq.restoid.data

// ============================================================================
// LEGACY_CONTENT_URI_MIGRATION — remove in v1.9.0, together with LEGACY_SCHEDULE_MIGRATION.
// Releases before v0.7.0 stored custom directories as SAF tree URIs
// (`content://com.android.externalstorage.documents/tree/primary%3ADocuments`).
// Rewrites them to filesystem paths in user_preferences and in presets.json, which can
// also arrive from restored metadata snapshots (including legacy schedules that
// LEGACY_SCHEDULE_MIGRATION turns into presets).
//
// To remove, search for "LEGACY_CONTENT_URI_MIGRATION" across the codebase, delete this
// file, its hooks in PreferencesRepository and MetadataRepository, and
// LegacyContentUriMigrationTest.
// ============================================================================

import android.content.SharedPreferences
import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.util.StoragePathUtils
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI
import java.net.URLDecoder

internal object LegacyContentUriMigration {

    private val PREF_KEYS = listOf("runtasks_custom_directories_all", "runtasks_custom_directories_selected")

    fun migratePreferences(prefs: SharedPreferences) {
        val updates = PREF_KEYS.mapNotNull { key ->
            val stored = prefs.getStringSet(key, null) ?: return@mapNotNull null
            migrateEntries(stored)?.let { key to it }
        }
        if (updates.isEmpty()) return
        prefs.edit().apply { updates.forEach { (key, entries) -> putStringSet(key, entries) } }.apply()
    }

    fun migratePresetsIfNeeded(repoDir: File, json: Json, writeTextAtomically: (File, String) -> Unit) {
        val presetsFile = File(repoDir, MetadataRepository.PRESETS_FILE_NAME)
        if (!presetsFile.isFile) return
        val rawText = presetsFile.readText()
        if (!rawText.contains("content://")) return
        val presets = json.decodeFromString<List<TaskPreset>>(rawText)
        val migrated = presets.map { preset ->
            val dirs = preset.config.customDirectories.map(::migrateEntry).distinct()
            preset.copy(config = preset.config.copy(customDirectories = dirs))
        }
        if (migrated != presets) writeTextAtomically(presetsFile, json.encodeToString(migrated))
    }

    /** Returns the migrated set, or null when nothing changed. */
    internal fun migrateEntries(entries: Set<String>): Set<String>? {
        if (entries.none { it.startsWith("content://") }) return null
        return entries.mapTo(linkedSetOf(), ::migrateEntry).takeIf { it != entries }
    }

    // Unconvertible URIs stay as-is so backups keep failing on them loudly, as before.
    private fun migrateEntry(entry: String): String = treeUriToPath(entry) ?: entry

    internal fun treeUriToPath(entry: String): String? {
        if (!entry.startsWith("content://")) return null
        val uri = runCatching { URI(entry) }.getOrNull() ?: return null
        val authority = uri.rawAuthority ?: return null
        if (authority.substringAfter('@') != "com.android.externalstorage.documents") return null
        val userId = authority.substringBefore('@', "").takeIf { it.isNotEmpty() && it.all(Char::isDigit) }

        val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
        if (segments.size < 2 || segments[0] != "tree") return null
        // Percent-decode like android.net.Uri: '+' is a literal plus, not a space.
        val docId = URLDecoder.decode(segments[1].replace("+", "%2B"), "UTF-8")
        val type = docId.substringBefore(':', "")
        if (type.isEmpty()) return null

        val path = docId.substringAfter(':').trimStart('/')
        val basePath = when {
            type != "primary" -> "/storage/$type"
            userId != null -> "/storage/emulated/$userId"
            else -> StoragePathUtils.primaryExternalStoragePath()
        }
        return if (path.isEmpty()) basePath else "$basePath/$path"
    }
}
