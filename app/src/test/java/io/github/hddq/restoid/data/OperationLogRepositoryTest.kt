package io.github.hddq.restoid.data

import android.content.SharedPreferences
import io.github.hddq.restoid.ui.operation.OperationLogDateRange
import io.github.hddq.restoid.ui.operation.OperationLogFilterState
import io.github.hddq.restoid.ui.operation.filterOperationLogs
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OperationLogRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var fakePrefs: FakeSharedPreferences
    private lateinit var logsFile: File
    private lateinit var repository: OperationLogRepository

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
        logsFile = File(tempFolder.root, "operation_logs.json")
        repository = OperationLogRepository(fakePrefs, logsFile, Dispatchers.Unconfined)
    }

    @Test
    fun addLog_persistsAndPrependsNewestEntry() {
        val entry1 = repository.addLog(
            operationType = OperationType.BACKUP,
            trigger = OperationTrigger.SCHEDULED,
            status = OperationStatus.SUCCESS,
            actions = listOf(OperationAction.BACKUP),
            scheduleName = "Nightly",
            startTimeMillis = 1000L,
            endTimeMillis = 2000L,
            durationSeconds = 1L,
            stageTitle = "Backup Complete",
            summary = "Added 10 MB",
            error = null
        )

        val entry2 = repository.addLog(
            operationType = OperationType.MAINTENANCE,
            trigger = OperationTrigger.MANUAL,
            status = OperationStatus.FAILED,
            actions = listOf(OperationAction.UNLOCK),
            scheduleName = null,
            startTimeMillis = 3000L,
            endTimeMillis = 4000L,
            durationSeconds = 1L,
            stageTitle = "Maintenance Failed",
            summary = "Failed to unlock",
            error = "Lock exists"
        )

        val logs = repository.logs.value
        assertEquals(2, logs.size)
        assertEquals(entry2.id, logs[0].id)
        assertEquals(entry1.id, logs[1].id)
        assertEquals(OperationType.MAINTENANCE, logs[0].operationType)
        assertEquals("Nightly", logs[1].scheduleName)

        // Verify persistence by reloading from the same file
        val reloadedRepo = OperationLogRepository(fakePrefs, logsFile, Dispatchers.Unconfined)
        val reloadedLogs = reloadedRepo.logs.value
        assertEquals(2, reloadedLogs.size)

        val restoredEntry2 = reloadedLogs[0]
        assertEquals(entry2.id, restoredEntry2.id)
        assertEquals(OperationType.MAINTENANCE, restoredEntry2.operationType)
        assertEquals(OperationStatus.FAILED, restoredEntry2.status)
        assertEquals(OperationTrigger.MANUAL, restoredEntry2.trigger)
        assertEquals("Maintenance Failed", restoredEntry2.stageTitle)
        assertEquals("Failed to unlock", restoredEntry2.summary)
        assertEquals("Lock exists", restoredEntry2.error)
        assertEquals(1L, restoredEntry2.durationSeconds)

        val restoredEntry1 = reloadedLogs[1]
        assertEquals(entry1.id, restoredEntry1.id)
        assertEquals(OperationType.BACKUP, restoredEntry1.operationType)
        assertEquals(OperationStatus.SUCCESS, restoredEntry1.status)
        assertEquals(OperationTrigger.SCHEDULED, restoredEntry1.trigger)
        assertEquals("Nightly", restoredEntry1.scheduleName)
        assertEquals("Backup Complete", restoredEntry1.stageTitle)
        assertEquals("Added 10 MB", restoredEntry1.summary)
        assertNull(restoredEntry1.error)
    }

    @Test
    fun addLog_truncatesLongFields() {
        val longText = "a".repeat(5000)
        val entry = repository.addLog(
            operationType = OperationType.BACKUP,
            status = OperationStatus.FAILED,
            scheduleName = longText,
            presetName = longText,
            repositoryName = longText,
            stageTitle = longText,
            summary = longText,
            error = longText
        )

        assertEquals(OperationLogRepository.MAX_FIELD_LENGTH, entry.stageTitle.length)
        assertEquals(OperationLogRepository.MAX_FIELD_LENGTH, entry.summary.length)
        assertEquals(OperationLogRepository.MAX_FIELD_LENGTH, entry.error?.length)
        assertEquals(OperationLogRepository.MAX_FIELD_LENGTH, entry.scheduleName?.length)
        assertEquals(OperationLogRepository.MAX_FIELD_LENGTH, entry.presetName?.length)
        assertEquals(OperationLogRepository.MAX_FIELD_LENGTH, entry.repositoryName?.length)

        val reloadedRepo = OperationLogRepository(fakePrefs, logsFile, Dispatchers.Unconfined)
        val restored = reloadedRepo.getLogById(entry.id)
        assertNotNull(restored)
        assertEquals(OperationLogRepository.MAX_FIELD_LENGTH, restored?.summary?.length)
        assertEquals(OperationLogRepository.MAX_FIELD_LENGTH, restored?.error?.length)
    }

    @Test
    fun getLogById_returnsMatchingEntry() {
        val entry = repository.addLog(
            operationType = OperationType.RESTORE,
            status = OperationStatus.SUCCESS,
            stageTitle = "Restore Complete",
            summary = "Restored 5 apps"
        )

        val found = repository.getLogById(entry.id)
        assertNotNull(found)
        assertEquals(entry.id, found?.id)
        assertEquals(OperationType.RESTORE, found?.operationType)

        assertNull(repository.getLogById("non_existent_id"))
    }

    @Test
    fun clearLogs_removesAllEntries() {
        repository.addLog(
            operationType = OperationType.BACKUP,
            status = OperationStatus.SUCCESS,
            stageTitle = "Backup Complete",
            summary = "Added 50 MB"
        )
        assertEquals(1, repository.logs.value.size)

        repository.clearLogs()
        assertTrue(repository.logs.value.isEmpty())
        assertFalse(logsFile.exists())
    }

    @Test
    fun addLog_capsAtDefaultMaxEntries() {
        for (i in 1..120) {
            repository.addLog(
                operationType = OperationType.BACKUP,
                status = OperationStatus.SUCCESS,
                stageTitle = "Run $i",
                summary = "Summary $i"
            )
        }

        val logs = repository.logs.value
        assertEquals(OperationLogRepository.DEFAULT_MAX_LOG_ENTRIES, logs.size)
        assertEquals("Run 120", logs.first().stageTitle)
    }

    @Test
    fun saveActiveLog_durableSavesToStoredStateForCrashRecovery() {
        val logId = "recovery-run-1"

        repository.saveActiveLog(
            id = logId,
            operationType = OperationType.BACKUP,
            trigger = OperationTrigger.SCHEDULED,
            scheduleName = "Nightly",
            startTimeMillis = 1000L,
            endTimeMillis = 1000L,
            durationSeconds = 0L,
            stageTitle = "Initializing...",
            summary = "Operation was interrupted.",
            error = "Operation was interrupted.",
            durable = true
        )

        assertTrue(fakePrefs.lastOperationWasCommit)
        assertTrue(repository.logs.value.isEmpty())

        val storedDiskPrefs = fakePrefs.createFromStoredDiskState()
        val recoveredRepo = OperationLogRepository(storedDiskPrefs, logsFile, Dispatchers.Unconfined)

        assertEquals(1, recoveredRepo.logs.value.size)
        val recovered = recoveredRepo.logs.value.first()
        assertEquals(logId, recovered.id)
        assertEquals(OperationType.BACKUP, recovered.operationType)
        assertEquals("Nightly", recovered.scheduleName)
        assertEquals(OperationStatus.CANCELLED, recovered.status)
        assertEquals("Initializing...", recovered.stageTitle)
        assertEquals("Operation was interrupted.", recovered.error)

        assertTrue(logsFile.exists())
        assertNull(storedDiskPrefs.getString(OperationLogRepository.KEY_ACTIVE_LOG, null))
    }

    @Test
    fun saveActiveLog_progressUpdatesActiveLogWithoutRewritingCompletedHistory() {
        repository.addLog(
            operationType = OperationType.BACKUP,
            status = OperationStatus.SUCCESS,
            stageTitle = "Old run",
            summary = "Old summary"
        )
        val originalHistoryJson = logsFile.readText()

        val activeId = "active-run-2"
        repository.saveActiveLog(
            id = activeId,
            operationType = OperationType.BACKUP,
            startTimeMillis = 1000L,
            endTimeMillis = 15000L,
            durationSeconds = 14L,
            stageTitle = "Backing up Apps (4/10)",
            summary = "Operation was interrupted.",
            error = "Operation was interrupted.",
            durable = false
        )

        assertEquals(originalHistoryJson, logsFile.readText())
        assertNotNull(fakePrefs.getString(OperationLogRepository.KEY_ACTIVE_LOG, null))
        assertEquals(1, repository.logs.value.size)
        assertEquals("Old run", repository.logs.value.first().stageTitle)
    }

    @Test
    fun completeActiveLog_finalizesActiveRunAndClearsActiveCheckpoint() {
        val activeId = "active-run-3"
        repository.saveActiveLog(
            id = activeId,
            operationType = OperationType.BACKUP,
            startTimeMillis = 1000L,
            endTimeMillis = 5000L,
            durationSeconds = 4L,
            stageTitle = "Backing up",
            summary = "Operation was interrupted.",
            error = "Operation was interrupted.",
            durable = true
        )

        repository.completeActiveLog(
            id = activeId,
            operationType = OperationType.BACKUP,
            status = OperationStatus.SUCCESS,
            startTimeMillis = 1000L,
            endTimeMillis = 30000L,
            durationSeconds = 29L,
            stageTitle = "Backup Complete",
            summary = "Added 42 MB",
            error = null
        )

        assertNull(fakePrefs.getString(OperationLogRepository.KEY_ACTIVE_LOG, null))
        assertEquals(1, repository.logs.value.size)
        val finalEntry = repository.logs.value.first()
        assertEquals(activeId, finalEntry.id)
        assertEquals(OperationStatus.SUCCESS, finalEntry.status)
        assertEquals("Backup Complete", finalEntry.stageTitle)
        assertEquals(29L, finalEntry.durationSeconds)
        assertEquals("Added 42 MB", finalEntry.summary)
        assertNull(finalEntry.error)
    }

    @Test
    fun saveActiveLog_forceStopAndRapidRestart_doesNotLoseFirstRunIfKilled() {
        val run1Id = "run-1"
        val run2Id = "run-2"

        repository.saveActiveLog(
            id = run1Id,
            operationType = OperationType.BACKUP,
            stageTitle = "Backing up Run 1",
            summary = "Operation was interrupted.",
            error = "Operation was interrupted.",
            durable = true
        )

        repository.saveActiveLog(
            id = run2Id,
            operationType = OperationType.BACKUP,
            stageTitle = "Starting Run 2",
            summary = "Operation was interrupted.",
            error = "Operation was interrupted.",
            durable = true
        )

        val storedPrefs = fakePrefs.createFromStoredDiskState()
        val recoveredRepo = OperationLogRepository(storedPrefs, logsFile, Dispatchers.Unconfined)

        assertEquals(2, recoveredRepo.logs.value.size)
        assertEquals(run2Id, recoveredRepo.logs.value[0].id)
        assertEquals("Starting Run 2", recoveredRepo.logs.value[0].stageTitle)
        assertEquals(run1Id, recoveredRepo.logs.value[1].id)
        assertEquals("Backing up Run 1", recoveredRepo.logs.value[1].stageTitle)
    }

    @Test
    fun recovery_doesNotOverwriteCompletedEntryWithStaleActiveCheckpoint() {
        val logId = "split-store-run"
        repository.saveActiveLog(
            id = logId,
            operationType = OperationType.BACKUP,
            stageTitle = "Backing up...",
            summary = "Operation was interrupted.",
            error = "Operation was interrupted.",
            durable = true
        )
        // Snapshot prefs while active_log still exists (simulating crash before checkpoint removal)
        val stalePrefs = fakePrefs.createFromStoredDiskState()

        repository.completeActiveLog(
            id = logId,
            operationType = OperationType.BACKUP,
            status = OperationStatus.SUCCESS,
            stageTitle = "Backup Complete",
            summary = "Added 10 MB",
            error = null
        )

        val recoveredRepo = OperationLogRepository(stalePrefs, logsFile, Dispatchers.Unconfined)
        assertEquals(1, recoveredRepo.logs.value.size)
        val entry = recoveredRepo.logs.value.first()
        assertEquals(OperationStatus.SUCCESS, entry.status)
        assertEquals("Backup Complete", entry.stageTitle)
        assertNull(entry.error)
        assertNull(stalePrefs.getString(OperationLogRepository.KEY_ACTIVE_LOG, null))
    }

    @Test
    fun setMaxLogEntries_persistsAndTrimsExistingLogs() {
        for (i in 1..80) {
            repository.addLog(
                operationType = OperationType.BACKUP,
                status = OperationStatus.SUCCESS,
                stageTitle = "Run $i",
                summary = "Summary $i"
            )
        }
        assertEquals(80, repository.logs.value.size)

        repository.setMaxLogEntries(50)
        assertEquals(50, repository.maxLogEntries.value)
        assertEquals(50, repository.logs.value.size)
        assertEquals("Run 80", repository.logs.value.first().stageTitle)

        repository.setMaxLogEntries(250)
        val reloaded = OperationLogRepository(fakePrefs, logsFile, Dispatchers.Unconfined)
        assertEquals(250, reloaded.maxLogEntries.value)
        assertEquals(50, reloaded.logs.value.size)
    }

    @Test
    fun deleteLog_andDeleteLogs_removeOnlyMatchingEntries() {
        val e1 = repository.addLog(
            operationType = OperationType.BACKUP,
            status = OperationStatus.SUCCESS,
            stageTitle = "Run 1",
            summary = "OK"
        )
        val e2 = repository.addLog(
            operationType = OperationType.RESTORE,
            status = OperationStatus.FAILED,
            stageTitle = "Run 2",
            summary = "Fail"
        )
        val e3 = repository.addLog(
            operationType = OperationType.MAINTENANCE,
            status = OperationStatus.SUCCESS,
            stageTitle = "Run 3",
            summary = "OK"
        )

        repository.deleteLog(e2.id)
        assertEquals(listOf(e3.id, e1.id), repository.logs.value.map { it.id })

        repository.deleteLogs(setOf(e1.id))
        assertEquals(listOf(e3.id), repository.logs.value.map { it.id })
    }

    @Test
    fun migrateLegacyLogs_normalizesToStrictSchemaAndDeletesPrefsKey() {
        val migratedFile = File(tempFolder.root, "migrated_logs.json")
        val legacyPrefs = FakeSharedPreferences(
            mapOf(
                OperationLogRepository.LEGACY_KEY_LOGS to """
                    [
                      {
                        "id": "legacy-1",
                        "operationType": "BACKUP",
                        "scheduleName": "Old Schedule",
                        "startTimeMillis": 1000,
                        "endTimeMillis": 2000,
                        "durationSeconds": 1,
                        "success": true,
                        "stageTitle": "Complete",
                        "summary": "OK"
                      },
                      {
                        "id": "legacy-2",
                        "operationType": "RESTORE",
                        "startTimeMillis": 3000,
                        "endTimeMillis": 4000,
                        "durationSeconds": 1,
                        "success": false,
                        "stageTitle": "Failed",
                        "summary": "Err",
                        "error": "Disk full"
                      }
                    ]
                """.trimIndent()
            )
        )

        val migratedRepo = OperationLogRepository(legacyPrefs, migratedFile, Dispatchers.Unconfined)
        assertTrue(migratedFile.exists())
        assertNull(legacyPrefs.getString(OperationLogRepository.LEGACY_KEY_LOGS, null))

        // Reload strictly from the migrated file to verify normalized schema
        val reloaded = OperationLogRepository(FakeSharedPreferences(), migratedFile, Dispatchers.Unconfined)
        assertEquals(2, reloaded.logs.value.size)

        val first = reloaded.getLogById("legacy-1")
        assertNotNull(first)
        assertEquals(OperationStatus.SUCCESS, first?.status)
        assertEquals(OperationTrigger.SCHEDULED, first?.trigger)
        assertEquals(listOf(OperationAction.BACKUP), first?.actions)

        val second = reloaded.getLogById("legacy-2")
        assertNotNull(second)
        assertEquals(OperationStatus.FAILED, second?.status)
        assertEquals(OperationTrigger.MANUAL, second?.trigger)
        assertEquals(listOf(OperationAction.RESTORE), second?.actions)
    }

    @Test
    fun migrateLegacyActiveLog_recoversInterruptedRunAsCancelled() {
        val legacyPrefs = FakeSharedPreferences(
            mapOf(
                OperationLogRepository.KEY_ACTIVE_LOG to """
                    {
                      "id": "legacy-active",
                      "operationType": "BACKUP",
                      "startTimeMillis": 1000,
                      "success": false,
                      "stageTitle": "Backing up...",
                      "summary": "Operation was interrupted."
                    }
                """.trimIndent()
            )
        )

        val migratedFile = File(tempFolder.root, "active_migrated.json")
        val migratedRepo = OperationLogRepository(legacyPrefs, migratedFile, Dispatchers.Unconfined)

        val recovered = migratedRepo.getLogById("legacy-active")
        assertEquals(OperationStatus.CANCELLED, recovered?.status)
        assertEquals(listOf(OperationAction.BACKUP), recovered?.actions)
        assertNull(legacyPrefs.getString(OperationLogRepository.KEY_ACTIVE_LOG, null))

        val reloaded = OperationLogRepository(FakeSharedPreferences(), migratedFile, Dispatchers.Unconfined)
        assertEquals(OperationStatus.CANCELLED, reloaded.getLogById("legacy-active")?.status)
    }

    @Test
    fun filterOperationLogs_appliesStatusTriggerActionSourceRepoAndDateFilters() {
        val now = 1_700_000_000_000L
        val dayMs = 86_400_000L
        val entries = listOf(
            OperationLogEntry(
                id = "1",
                operationType = OperationType.RUN_TASKS,
                trigger = OperationTrigger.SCHEDULED,
                status = OperationStatus.SUCCESS,
                actions = listOf(OperationAction.BACKUP, OperationAction.PRUNE),
                scheduleName = "Nightly",
                presetName = "Full Backup",
                repositoryName = "NAS",
                startTimeMillis = now - 1_000L,
                stageTitle = "Done",
                summary = "OK"
            ),
            OperationLogEntry(
                id = "2",
                operationType = OperationType.MAINTENANCE,
                trigger = OperationTrigger.MANUAL,
                status = OperationStatus.FAILED,
                actions = listOf(OperationAction.FORGET_SNAPSHOT),
                repositoryName = "Cloud",
                startTimeMillis = now - 3L * dayMs,
                stageTitle = "Failed",
                summary = "Err",
                error = "Network error"
            ),
            OperationLogEntry(
                id = "3",
                operationType = OperationType.RUN_TASKS,
                trigger = OperationTrigger.EXTERNAL_INTENT,
                status = OperationStatus.CANCELLED,
                actions = listOf(OperationAction.CHECK),
                presetName = "Quick Check",
                repositoryName = "NAS",
                startTimeMillis = now - 20L * dayMs,
                stageTitle = "Cancelled",
                summary = "Interrupted"
            )
        )

        assertEquals(
            listOf("2"),
            filterOperationLogs(
                entries,
                OperationLogFilterState(statuses = setOf(OperationStatus.FAILED)),
                nowMillis = now
            ).map { it.id }
        )

        assertEquals(
            listOf("3"),
            filterOperationLogs(
                entries,
                OperationLogFilterState(triggers = setOf(OperationTrigger.EXTERNAL_INTENT)),
                nowMillis = now
            ).map { it.id }
        )

        assertEquals(
            listOf("1"),
            filterOperationLogs(
                entries,
                OperationLogFilterState(
                    actions = setOf(OperationAction.BACKUP),
                    sourceNames = setOf("Full Backup"),
                    repositoryNames = setOf("NAS"),
                    dateRange = OperationLogDateRange.TODAY
                ),
                nowMillis = now
            ).map { it.id }
        )

        assertEquals(
            listOf("1", "2"),
            filterOperationLogs(
                entries,
                OperationLogFilterState(dateRange = OperationLogDateRange.LAST_7_DAYS),
                nowMillis = now
            ).map { it.id }
        )

        assertFalse(OperationLogFilterState().hasActiveFilters)
        assertEquals(
            2,
            OperationLogFilterState(
                statuses = setOf(OperationStatus.FAILED),
                dateRange = OperationLogDateRange.LAST_7_DAYS
            ).activeFilterCount
        )
    }
}

private class FakeSharedPreferences(
    initialData: Map<String, Any?> = emptyMap()
) : SharedPreferences {
    private val diskStorage = mutableMapOf<String, Any?>().apply { putAll(initialData) }
    private val liveCache = mutableMapOf<String, Any?>().apply { putAll(initialData) }

    var lastOperationWasCommit: Boolean = false
        private set

    fun createFromStoredDiskState(): FakeSharedPreferences = FakeSharedPreferences(diskStorage)

    override fun getAll(): MutableMap<String, *> = liveCache.toMutableMap()
    override fun getString(key: String?, defValue: String?): String? = liveCache[key] as? String ?: defValue
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        @Suppress("UNCHECKED_CAST") (liveCache[key] as? MutableSet<String> ?: defValues)
    override fun getInt(key: String?, defValue: Int): Int = liveCache[key] as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = liveCache[key] as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = liveCache[key] as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = liveCache[key] as? Boolean ?: defValue
    override fun contains(key: String?): Boolean = liveCache.containsKey(key)
    override fun edit(): SharedPreferences.Editor = FakeEditor()
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    private inner class FakeEditor : SharedPreferences.Editor {
        private val temp = mutableMapOf<String, Any?>()
        private val removed = mutableSetOf<String>()
        private var clear = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
            if (key != null) temp[key] = value
            return this
        }
        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
            if (key != null) temp[key] = values
            return this
        }
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
            if (key != null) temp[key] = value
            return this
        }
        override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
            if (key != null) temp[key] = value
            return this
        }
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
            if (key != null) temp[key] = value
            return this
        }
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
            if (key != null) temp[key] = value
            return this
        }
        override fun remove(key: String?): SharedPreferences.Editor {
            if (key != null) removed.add(key)
            return this
        }
        override fun clear(): SharedPreferences.Editor {
            clear = true
            return this
        }
        override fun commit(): Boolean {
            apply()
            flushPendingToDisk()
            lastOperationWasCommit = true
            return true
        }
        override fun apply() {
            if (clear) liveCache.clear()
            removed.forEach { liveCache.remove(it) }
            liveCache.putAll(temp)
            lastOperationWasCommit = false
        }
        private fun flushPendingToDisk() {
            if (clear) diskStorage.clear()
            removed.forEach { diskStorage.remove(it) }
            diskStorage.putAll(temp)
        }
    }
}
