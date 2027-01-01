package io.github.hddq.restoid.data

import io.github.hddq.restoid.model.Schedule
import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.work.RunTasksConfig
import io.github.hddq.restoid.work.RunTasksWorkRequest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TaskPresetRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createFixture(
        enqueueResult: Boolean = true,
        metadataRoot: File = tempFolder.newFolder()
    ): Triple<TaskPresetRepository, ScheduleRepository, MutableList<String>> {
        val metadataRepository = MetadataRepository(metadataRoot)
        val cancelledScheduleIds = mutableListOf<String>()
        val scheduleRepository = ScheduleRepository(
            metadataRepository = metadataRepository,
            repositoriesRepository = null,
            workManagerProvider = null,
            onCancelWorkOverride = { scheduleId -> cancelledScheduleIds.add(scheduleId) }
        )
        val presetRepository = TaskPresetRepository(
            metadataRepository = metadataRepository,
            scheduleRepository = scheduleRepository,
            enqueueRunTasks = { enqueueResult }
        )
        return Triple(presetRepository, scheduleRepository, cancelledScheduleIds)
    }

    @Test
    fun `savePreset creates updates and preserves existing lastRunTimestamp`() = runTest {
        val (presetRepo, _, _) = createFixture()
        val repoId = "repo-1"

        val initial = TaskPreset(
            id = "p-1",
            name = "Nightly",
            config = RunTasksConfig(backupEnabled = false, checkRepo = true),
            lastRunTimestamp = 1_700_000_000_000L
        )
        presetRepo.savePreset(repoId, initial)

        // Update preset name/config with null lastRunTimestamp -> must preserve original timestamp
        val edited = initial.copy(
            name = "Nightly Updated",
            config = RunTasksConfig(backupEnabled = false, checkRepo = true, pruneRepo = true),
            lastRunTimestamp = null
        )
        val saved = presetRepo.savePreset(repoId, edited)

        assertNotNull(saved)
        assertEquals("Nightly Updated", saved!!.name)
        assertEquals(1_700_000_000_000L, saved.lastRunTimestamp)
        assertTrue(saved.config.pruneRepo)

        val loaded = presetRepo.getPresetById(repoId, "p-1")
        assertEquals(saved, loaded)
    }

    @Test
    fun `deletePreset cascades deletion and work cancellation to linked schedules only`() = runTest {
        val (presetRepo, scheduleRepo, cancelledIds) = createFixture()
        val repoKey = "local:/repo"
        val repoId = "repo-1"

        val presetA = TaskPreset(id = "p-a", name = "Preset A", config = RunTasksConfig(checkRepo = true))
        val presetB = TaskPreset(id = "p-b", name = "Preset B", config = RunTasksConfig(pruneRepo = true))
        presetRepo.savePreset(repoId, presetA)
        presetRepo.savePreset(repoId, presetB)

        val schedA1 = Schedule(id = "s-a1", presetId = presetA.id, intervalHours = 12)
        val schedA2 = Schedule(id = "s-a2", presetId = presetA.id, intervalHours = 24)
        val schedB1 = Schedule(id = "s-b1", presetId = presetB.id, intervalHours = 48)
        scheduleRepo.saveSchedule(repoKey, repoId, schedA1)
        scheduleRepo.saveSchedule(repoKey, repoId, schedA2)
        scheduleRepo.saveSchedule(repoKey, repoId, schedB1)

        val deletedCount = presetRepo.deletePreset(repoId, presetA.id)

        assertEquals(2, deletedCount)
        assertEquals(listOf("s-a1", "s-a2"), cancelledIds)
        assertEquals(listOf(presetB), presetRepo.getPresets(repoId))
        assertEquals(listOf(schedB1), scheduleRepo.getSchedules(repoId))
        assertTrue(scheduleRepo.getSchedulesForPreset(repoId, presetA.id).isEmpty())
        assertEquals(listOf(schedB1), scheduleRepo.getSchedulesForPreset(repoId, presetB.id))
    }

    @Test
    fun `runPresetNow enqueues request with presetName and updates lastRunTimestamp only when enqueued`() = runTest {
        val metadataRoot = tempFolder.newFolder()
        val metadataRepository = MetadataRepository(metadataRoot)
        val scheduleRepository = ScheduleRepository(
            metadataRepository = metadataRepository,
            repositoriesRepository = null,
            workManagerProvider = null
        )
        val capturedRequests = mutableListOf<RunTasksWorkRequest>()
        var shouldSucceed = false
        val presetRepo = TaskPresetRepository(
            metadataRepository = metadataRepository,
            scheduleRepository = scheduleRepository,
            enqueueRunTasks = { req ->
                capturedRequests.add(req)
                shouldSucceed
            }
        )

        val repoId = "repo-1"
        val preset = TaskPreset(
            id = "p-run",
            name = "Quick Check",
            config = RunTasksConfig(backupEnabled = false, checkRepo = true)
        )
        presetRepo.savePreset(repoId, preset)

        // When enqueue fails (blocked), lastRunTimestamp stays null
        val blockedResult = presetRepo.runPresetNow("local:/repo", repoId, preset)
        assertFalse(blockedResult)
        assertNull(presetRepo.getPresetById(repoId, preset.id)?.lastRunTimestamp)

        // When enqueue succeeds, presetName is attached and lastRunTimestamp is updated
        shouldSucceed = true
        val okResult = presetRepo.runPresetNow("local:/repo", repoId, preset)
        assertTrue(okResult)
        assertEquals("Quick Check", capturedRequests.last().presetName)
        assertNull(capturedRequests.last().scheduleName)
        assertNotNull(presetRepo.getPresetById(repoId, preset.id)?.lastRunTimestamp)
    }

    @Test
    fun `savePreset and load preserve backupTags`() = runTest {
        val (presetRepo, _, _) = createFixture()
        val repoId = "repo-1"

        val original = TaskPreset(
            id = "p-tags",
            name = "Tagged Backup",
            config = RunTasksConfig(
                backupEnabled = true,
                backupTags = listOf("weekly", "photos")
            )
        )
        val saved = presetRepo.savePreset(repoId, original)
        assertNotNull(saved)
        assertEquals(listOf("weekly", "photos"), saved!!.config.backupTags)

        val loaded = presetRepo.getPresetById(repoId, "p-tags")
        assertEquals(listOf("weekly", "photos"), loaded?.config?.backupTags)
    }

    @Test
    fun `unreadable schedules json is never overwritten and keeps its jobs`() = runTest {
        val metadataRoot = tempFolder.newFolder()
        val (presetRepo, scheduleRepo, cancelledIds) = createFixture(metadataRoot = metadataRoot)
        val repoId = "repo-1"
        val preset = TaskPreset(id = "p-a", name = "Preset A", config = RunTasksConfig(checkRepo = true))
        presetRepo.savePreset(repoId, preset)
        val schedulesFile = File(File(metadataRoot, repoId), MetadataRepository.SCHEDULES_FILE_NAME)
        schedulesFile.writeText("""[{"id":"s-1","presetId":"p-a","intervalHours":""")
        val originalBytes = schedulesFile.readBytes()

        assertNull(scheduleRepo.getSchedules(repoId))
        assertFalse(scheduleRepo.saveSchedule("local:/repo", repoId, Schedule(id = "s-new", presetId = preset.id, intervalHours = 24)))
        scheduleRepo.toggleSchedule("local:/repo", repoId, "s-1", isEnabled = false)
        scheduleRepo.updateLastRunTimestamp(repoId, "s-1", 1L)
        assertFalse(scheduleRepo.deleteSchedule("local:/repo", repoId, "s-1"))
        assertNull(scheduleRepo.deleteSchedulesForPreset(repoId, preset.id))
        val presetsFile = File(File(metadataRoot, repoId), MetadataRepository.PRESETS_FILE_NAME)
        val presetBytes = presetsFile.readBytes()
        assertNull(presetRepo.deletePreset(repoId, preset.id))
        assertTrue(presetBytes.contentEquals(presetsFile.readBytes()))

        assertTrue(originalBytes.contentEquals(schedulesFile.readBytes()))
        assertTrue(cancelledIds.isEmpty())
    }

    @Test
    fun `unreadable presets json is never overwritten and keeps linked schedules`() = runTest {
        val metadataRoot = tempFolder.newFolder()
        val (presetRepo, scheduleRepo, cancelledIds) = createFixture(metadataRoot = metadataRoot)
        val repoId = "repo-1"
        val schedule = Schedule(id = "s-1", presetId = "p-a", intervalHours = 24)
        scheduleRepo.saveSchedule("local:/repo", repoId, schedule)
        val presetsFile = File(File(metadataRoot, repoId), MetadataRepository.PRESETS_FILE_NAME)
        presetsFile.writeText("{corrupted-json")
        val originalBytes = presetsFile.readBytes()

        val newPreset = TaskPreset(id = "p-new", name = "New", config = RunTasksConfig(checkRepo = true))
        assertNull(presetRepo.savePreset(repoId, newPreset))
        assertNull(presetRepo.deletePreset(repoId, "p-a"))
        assertNull(presetRepo.removeTagFromAllPresets(repoId, "work"))
        presetRepo.updateLastRunTimestamp(repoId, "p-a", 1L)

        assertTrue(originalBytes.contentEquals(presetsFile.readBytes()))
        assertEquals(listOf(schedule), scheduleRepo.getSchedules(repoId))
        assertTrue(cancelledIds.isEmpty())
    }
}
