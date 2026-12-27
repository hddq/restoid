package io.github.hddq.restoid.data

import android.content.Context
import android.content.SharedPreferences
import io.github.hddq.restoid.util.LenientJson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

class OperationLogRepository(
    private val prefs: SharedPreferences,
    private val logsFile: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    constructor(context: Context, ioDispatcher: CoroutineDispatcher = Dispatchers.IO) : this(
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        logsFile = File(context.applicationContext.filesDir, LOGS_FILE_NAME),
        ioDispatcher = ioDispatcher
    )

    private val lock = Any()
    private var isLoaded = false
    private var activeLogId: String? = null
    private val _logs = MutableStateFlow<List<OperationLogEntry>>(emptyList())
    val logs: StateFlow<List<OperationLogEntry>> = _logs.asStateFlow()

    private val _maxLogEntries = MutableStateFlow(loadMaxLogEntriesLocked())
    val maxLogEntries: StateFlow<Int> = _maxLogEntries.asStateFlow()

    init {
        CoroutineScope(ioDispatcher).launch {
            synchronized(lock) {
                ensureLoadedLocked()
            }
        }
    }

    fun setMaxLogEntries(limit: Int) = synchronized(lock) {
        ensureLoadedLocked()
        val sanitized = sanitizeMaxLogEntries(limit)
        if (_maxLogEntries.value == sanitized && prefs.contains(KEY_MAX_LOG_ENTRIES)) return@synchronized
        _maxLogEntries.value = sanitized
        prefs.edit().putInt(KEY_MAX_LOG_ENTRIES, sanitized).apply()
        val current = _logs.value
        if (current.size > sanitized) {
            val trimmed = current.take(sanitized)
            _logs.value = trimmed
            persistLogsLocked(trimmed)
        }
    }

    fun addLog(
        operationType: OperationType,
        trigger: OperationTrigger = OperationTrigger.MANUAL,
        status: OperationStatus,
        actions: List<OperationAction> = emptyList(),
        scheduleName: String? = null,
        presetName: String? = null,
        repositoryName: String? = null,
        repositoryKey: String? = null,
        startTimeMillis: Long = System.currentTimeMillis(),
        endTimeMillis: Long = System.currentTimeMillis(),
        durationSeconds: Long = 0L,
        stageTitle: String,
        summary: String,
        error: String? = null
    ): OperationLogEntry = completeActiveLog(
        id = UUID.randomUUID().toString(),
        operationType = operationType,
        trigger = trigger,
        status = status,
        actions = actions,
        scheduleName = scheduleName,
        presetName = presetName,
        repositoryName = repositoryName,
        repositoryKey = repositoryKey,
        startTimeMillis = startTimeMillis,
        endTimeMillis = endTimeMillis,
        durationSeconds = durationSeconds,
        stageTitle = stageTitle,
        summary = summary,
        error = error
    )

    fun saveActiveLog(
        id: String,
        operationType: OperationType,
        trigger: OperationTrigger = OperationTrigger.MANUAL,
        status: OperationStatus = OperationStatus.CANCELLED,
        actions: List<OperationAction> = emptyList(),
        scheduleName: String? = null,
        presetName: String? = null,
        repositoryName: String? = null,
        repositoryKey: String? = null,
        startTimeMillis: Long = System.currentTimeMillis(),
        endTimeMillis: Long = System.currentTimeMillis(),
        durationSeconds: Long = 0L,
        stageTitle: String,
        summary: String,
        error: String? = null,
        durable: Boolean = false
    ): OperationLogEntry = synchronized(lock) {
        ensureLoadedLocked()
        val editor = prefs.edit()
        val previousActive = loadActiveLogLocked()
        if (previousActive != null && previousActive.id != id) {
            val updated = (listOf(previousActive) + _logs.value.filterNot { it.id == previousActive.id })
                .take(_maxLogEntries.value)
            _logs.value = updated
            persistLogsLocked(updated)
        }
        activeLogId = id
        val entry = sanitizeEntry(
            id = id,
            operationType = operationType,
            trigger = trigger,
            status = status,
            actions = actions,
            scheduleName = scheduleName,
            presetName = presetName,
            repositoryName = repositoryName,
            repositoryKey = repositoryKey,
            startTimeMillis = startTimeMillis,
            endTimeMillis = endTimeMillis,
            durationSeconds = durationSeconds,
            stageTitle = stageTitle,
            summary = summary,
            error = error
        )
        val encoded = runCatching { LenientJson.encodeToString(entry) }.getOrNull()
        if (encoded != null) {
            editor.putString(KEY_ACTIVE_LOG, encoded)
        } else {
            editor.remove(KEY_ACTIVE_LOG)
        }
        if (durable) {
            editor.commit()
        } else {
            editor.apply()
        }
        entry
    }

    fun completeActiveLog(
        id: String,
        operationType: OperationType,
        trigger: OperationTrigger = OperationTrigger.MANUAL,
        status: OperationStatus,
        actions: List<OperationAction> = emptyList(),
        scheduleName: String? = null,
        presetName: String? = null,
        repositoryName: String? = null,
        repositoryKey: String? = null,
        startTimeMillis: Long = System.currentTimeMillis(),
        endTimeMillis: Long = System.currentTimeMillis(),
        durationSeconds: Long = 0L,
        stageTitle: String,
        summary: String,
        error: String? = null
    ): OperationLogEntry = synchronized(lock) {
        ensureLoadedLocked()
        val entry = sanitizeEntry(
            id = id,
            operationType = operationType,
            trigger = trigger,
            status = status,
            actions = actions,
            scheduleName = scheduleName,
            presetName = presetName,
            repositoryName = repositoryName,
            repositoryKey = repositoryKey,
            startTimeMillis = startTimeMillis,
            endTimeMillis = endTimeMillis,
            durationSeconds = durationSeconds,
            stageTitle = stageTitle,
            summary = summary,
            error = error
        )
        val current = _logs.value
        val existingIndex = current.indexOfFirst { it.id == id }
        val limit = _maxLogEntries.value
        val updated = if (existingIndex >= 0) {
            current.toMutableList().apply { set(existingIndex, entry) }.take(limit)
        } else {
            (listOf(entry) + current).take(limit)
        }
        _logs.value = updated
        persistLogsLocked(updated)
        val clearActive = activeLogId == id || loadActiveLogLocked()?.id == id
        if (clearActive) {
            activeLogId = null
            prefs.edit().remove(KEY_ACTIVE_LOG).apply()
        }
        entry
    }

    fun getLogById(id: String): OperationLogEntry? = synchronized(lock) {
        ensureLoadedLocked()
        _logs.value.find { it.id == id } ?: loadActiveLogLocked()?.takeIf { it.id == id }
    }

    fun deleteLog(id: String) = deleteLogs(setOf(id))

    fun deleteLogs(ids: Set<String>) = synchronized(lock) {
        if (ids.isEmpty()) return@synchronized
        ensureLoadedLocked()
        val updated = _logs.value.filterNot { it.id in ids }
        if (updated.size == _logs.value.size) return@synchronized
        if (persistLogsLocked(updated)) _logs.value = updated
    }

    fun clearLogs() = synchronized(lock) {
        ensureLoadedLocked()
        if (persistLogsLocked(emptyList())) _logs.value = emptyList()
    }

    private fun ensureLoadedLocked() {
        if (!isLoaded) {
            val loadedLogs = loadLogsLocked().take(_maxLogEntries.value)
            val activeLog = loadActiveLogLocked() ?: decodeLegacyActiveLogLocked()
            if (activeLog != null && activeLog.id != activeLogId) {
                // A completed entry wins over a stale checkpoint left by a crash right after completion.
                if (loadedLogs.any { it.id == activeLog.id }) {
                    _logs.value = loadedLogs
                } else {
                    val merged = (listOf(activeLog) + loadedLogs).take(_maxLogEntries.value)
                    _logs.value = merged
                    persistLogsLocked(merged)
                }
                prefs.edit().remove(KEY_ACTIVE_LOG).apply()
            } else {
                _logs.value = loadedLogs
            }
            isLoaded = true
        }
    }

    private fun loadLogsLocked(): List<OperationLogEntry> {
        if (logsFile.exists()) {
            val fileRaw = runCatching { logsFile.readText() }.getOrNull()
            if (!fileRaw.isNullOrBlank()) {
                return runCatching {
                    LenientJson.decodeFromString<List<OperationLogEntry>>(fileRaw)
                }.getOrDefault(emptyList())
            }
        }
        return migrateLegacyLogsLocked()
    }

    // Legacy migration (SharedPreferences KEY_LOGS -> operation_logs.json); remove in next minor release.
    private fun migrateLegacyLogsLocked(): List<OperationLogEntry> {
        val legacyRaw = prefs.getString(LEGACY_KEY_LOGS, null) ?: return emptyList()
        val migrated = runCatching {
            LenientJson.decodeFromString<List<LegacyOperationLogEntry>>(legacyRaw)
                .map { it.toOperationLogEntry() }
        }.getOrDefault(emptyList())
        if (migrated.isEmpty() || writeLogsFileLocked(migrated)) {
            prefs.edit().remove(LEGACY_KEY_LOGS).apply()
        }
        return migrated
    }

    // Legacy migration (pre-1.4 active_log checkpoint without trigger/status); remove in next minor release.
    private fun decodeLegacyActiveLogLocked(): OperationLogEntry? {
        val raw = prefs.getString(KEY_ACTIVE_LOG, null) ?: return null
        return runCatching {
            LenientJson.decodeFromString<LegacyOperationLogEntry>(raw).toOperationLogEntry()
                .copy(status = OperationStatus.CANCELLED)
        }.getOrNull()
    }

    private fun persistLogsLocked(entries: List<OperationLogEntry>): Boolean {
        val persisted = if (entries.isEmpty()) {
            try {
                !logsFile.exists() || logsFile.delete()
            } catch (_: Exception) {
                false
            }
        } else {
            writeLogsFileLocked(entries)
        }
        if (persisted && prefs.contains(LEGACY_KEY_LOGS)) {
            prefs.edit().remove(LEGACY_KEY_LOGS).apply()
        }
        return persisted
    }

    private fun sanitizeEntry(
        id: String,
        operationType: OperationType,
        trigger: OperationTrigger,
        status: OperationStatus,
        actions: List<OperationAction>,
        scheduleName: String?,
        presetName: String?,
        repositoryName: String?,
        repositoryKey: String?,
        startTimeMillis: Long,
        endTimeMillis: Long,
        durationSeconds: Long,
        stageTitle: String,
        summary: String,
        error: String?
    ): OperationLogEntry = OperationLogEntry(
        id = id,
        operationType = operationType,
        trigger = trigger,
        status = status,
        actions = actions.distinct(),
        scheduleName = scheduleName?.take(MAX_FIELD_LENGTH),
        presetName = presetName?.take(MAX_FIELD_LENGTH),
        repositoryName = repositoryName?.take(MAX_FIELD_LENGTH),
        repositoryKey = repositoryKey?.take(MAX_FIELD_LENGTH),
        startTimeMillis = startTimeMillis,
        endTimeMillis = endTimeMillis,
        durationSeconds = durationSeconds,
        stageTitle = stageTitle.take(MAX_FIELD_LENGTH),
        summary = summary.take(MAX_FIELD_LENGTH),
        error = error?.take(MAX_FIELD_LENGTH)
    )

    private fun writeLogsFileLocked(entries: List<OperationLogEntry>): Boolean {
        val encoded = runCatching { LenientJson.encodeToString(entries) }.getOrNull() ?: return false
        return runCatching {
            val parentDir = logsFile.parentFile
            if (parentDir != null && !parentDir.exists()) {
                parentDir.mkdirs()
            }
            val tmpPrefix = "${logsFile.name}.".let { if (it.length < 3) "${it}tmp" else it }
            val tmp = File.createTempFile(tmpPrefix, ".tmp", parentDir)
            try {
                FileOutputStream(tmp).use { fos ->
                    fos.write(encoded.toByteArray(Charsets.UTF_8))
                    fos.flush()
                    try {
                        fos.fd.sync()
                    } catch (_: Exception) {
                    }
                }
                try {
                    Files.move(
                        tmp.toPath(),
                        logsFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(
                        tmp.toPath(),
                        logsFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )
                }
                true
            } catch (e: Exception) {
                tmp.delete()
                throw e
            }
        }.getOrDefault(false)
    }

    private fun loadActiveLogLocked(): OperationLogEntry? {
        val raw = prefs.getString(KEY_ACTIVE_LOG, null) ?: return null
        return runCatching {
            LenientJson.decodeFromString<OperationLogEntry>(raw)
        }.getOrNull()
    }

    private fun loadMaxLogEntriesLocked(): Int {
        val stored = prefs.getInt(KEY_MAX_LOG_ENTRIES, DEFAULT_MAX_LOG_ENTRIES)
        return sanitizeMaxLogEntries(stored)
    }

    private fun sanitizeMaxLogEntries(limit: Int): Int {
        return limit.coerceIn(MIN_LOG_ENTRIES, MAX_ALLOWED_LOG_ENTRIES)
    }

    @Serializable
    private data class LegacyOperationLogEntry(
        val id: String,
        val operationType: OperationType,
        val scheduleName: String? = null,
        val presetName: String? = null,
        val startTimeMillis: Long,
        val endTimeMillis: Long = System.currentTimeMillis(),
        val durationSeconds: Long = 0L,
        val success: Boolean,
        val stageTitle: String,
        val summary: String,
        val error: String? = null
    ) {
        fun toOperationLogEntry(): OperationLogEntry = OperationLogEntry(
            id = id,
            operationType = operationType,
            trigger = if (!scheduleName.isNullOrBlank()) OperationTrigger.SCHEDULED else OperationTrigger.MANUAL,
            status = if (success) OperationStatus.SUCCESS else OperationStatus.FAILED,
            actions = when (operationType) {
                OperationType.BACKUP -> listOf(OperationAction.BACKUP)
                OperationType.RESTORE -> listOf(OperationAction.RESTORE)
                OperationType.RUN_TASKS, OperationType.MAINTENANCE -> emptyList()
            },
            scheduleName = scheduleName,
            presetName = presetName,
            startTimeMillis = startTimeMillis,
            endTimeMillis = endTimeMillis,
            durationSeconds = durationSeconds,
            stageTitle = stageTitle,
            summary = summary,
            error = error
        )
    }

    companion object {
        const val PREFS_NAME = "operation_logs"
        const val LOGS_FILE_NAME = "operation_logs.json"
        const val LEGACY_KEY_LOGS = "logs"
        const val KEY_ACTIVE_LOG = "active_log"
        const val KEY_MAX_LOG_ENTRIES = "max_log_entries"
        const val DEFAULT_MAX_LOG_ENTRIES = 100
        const val MIN_LOG_ENTRIES = 10
        const val MAX_ALLOWED_LOG_ENTRIES = 1000
        val RETENTION_OPTIONS = listOf(50, 100, 250, 500, 1000)
        const val MAX_FIELD_LENGTH = 4000
    }
}
