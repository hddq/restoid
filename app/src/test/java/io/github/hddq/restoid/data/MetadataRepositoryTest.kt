package io.github.hddq.restoid.data

import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.work.RunTasksConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class MetadataRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `pruneOrphanedMetadata deletes stale snapshot files and preserves active snapshots schedules and presets`() = runTest {
        val metadataRoot = tempFolder.newFolder("metadata")
        val repository = MetadataRepository(metadataRoot)
        val repoId = "6102bcf8"
        val repoDir = File(metadataRoot, repoId).apply { mkdirs() }

        val activeId1 = "6fb005a58bd12d7c92ffa63efc0d0747c3db013820203aa6480a23dc11111111"
        val activeId2 = "aabbccddeeff00112233445566778899aabbccddeeff00112233445566778899"
        val staleId1 = "1111111122222222333333334444444455555555666666667777777788888888"
        val staleId2 = "deadbeefcafebabe1234567890abcdef1234567890abcdef1234567890abcdef"

        val sampleMetadata = RestoidMetadata(apps = emptyMap(), customDirectories = emptyMap())
        repository.saveMetadataForSnapshot(repoId, activeId1, sampleMetadata)
        repository.saveMetadataForSnapshot(repoId, activeId2, sampleMetadata)
        repository.saveMetadataForSnapshot(repoId, staleId1, sampleMetadata)
        repository.saveMetadataForSnapshot(repoId, staleId2, sampleMetadata)
        File(repoDir, MetadataRepository.SCHEDULES_FILE_NAME).writeText("[]")
        File(repoDir, MetadataRepository.PRESETS_FILE_NAME).writeText("[]")
        File(repoDir, MetadataRepository.TAGS_FILE_NAME).writeText("[]")
        File(repoDir, "notes.json").writeText("{}")

        val deleted = repository.pruneOrphanedMetadata(repoId, setOf(activeId1, activeId2))

        assertEquals(2, deleted)
        assertTrue(File(repoDir, "$activeId1.json").exists())
        assertTrue(File(repoDir, "$activeId2.json").exists())
        assertFalse(File(repoDir, "$staleId1.json").exists())
        assertFalse(File(repoDir, "$staleId2.json").exists())
        assertTrue(File(repoDir, MetadataRepository.SCHEDULES_FILE_NAME).exists())
        assertTrue(File(repoDir, MetadataRepository.PRESETS_FILE_NAME).exists())
        assertTrue(File(repoDir, MetadataRepository.TAGS_FILE_NAME).exists())
        assertTrue(File(repoDir, "notes.json").exists())
    }

    @Test
    fun `getAllMetadata excludes schedules json and presets json`() = runTest {
        val metadataRoot = tempFolder.newFolder("metadata")
        val repository = MetadataRepository(metadataRoot)
        val repoId = "6102bcf8"
        val snapshotId = "6fb005a58bd12d7c92ffa63efc0d0747c3db013820203aa6480a23dc11111111"

        val sampleMetadata = RestoidMetadata(apps = emptyMap(), customDirectories = emptyMap())
        repository.saveMetadataForSnapshot(repoId, snapshotId, sampleMetadata)
        repository.saveTaskPresets(
            repoId,
            listOf(TaskPreset(id = "p1", name = "Daily", config = RunTasksConfig(checkRepo = true)))
        )
        repository.saveSchedules(repoId, emptyList())
        repository.saveTags(repoId, listOf(BackupTag(name = "work", colorArgb = 0xFF1E88E5.toInt())))

        val allMetadata = repository.getAllMetadata(repoId)

        assertEquals(setOf(snapshotId), allMetadata.keys)
    }

    @Test
    fun `saveTags and getTags round-trip atomically without leaving temp files`() = runTest {
        val metadataRoot = tempFolder.newFolder("metadata")
        val repository = MetadataRepository(metadataRoot)
        val repoId = "6102bcf8"

        val tags = listOf(
            BackupTag(name = "work", colorArgb = 0xFF1E88E5.toInt()),
            BackupTag(name = "photos", colorArgb = 0xFF43A047.toInt())
        )

        assertTrue(repository.saveTags(repoId, tags))
        assertEquals(tags, repository.getTags(repoId))

        val repoDir = File(metadataRoot, repoId)
        val files = repoDir.listFiles()?.map { it.name }?.sorted().orEmpty()
        assertEquals(listOf(MetadataRepository.TAGS_FILE_NAME), files)
    }

    @Test
    fun `saveTaskPresets and getTaskPresets round-trip atomically without leaving temp files`() = runTest {
        val metadataRoot = tempFolder.newFolder("metadata")
        val repository = MetadataRepository(metadataRoot)
        val repoId = "6102bcf8"

        val presets = listOf(
            TaskPreset(
                id = "preset-1",
                name = "Nightly Full",
                config = RunTasksConfig(backupEnabled = true, selectedPackageNames = listOf("com.foo.bar"), pruneRepo = true),
                lastRunTimestamp = 123456L
            ),
            TaskPreset(
                id = "preset-2",
                name = "Weekly Check",
                config = RunTasksConfig(backupEnabled = false, checkRepo = true, readData = true)
            )
        )

        assertTrue(repository.saveTaskPresets(repoId, presets))
        assertEquals(presets, repository.getTaskPresets(repoId))

        val repoDir = File(metadataRoot, repoId)
        val files = repoDir.listFiles()?.map { it.name }?.sorted().orEmpty()
        assertEquals(listOf(MetadataRepository.PRESETS_FILE_NAME), files)
    }

    @Test
    fun `pruneOrphanedMetadata returns zero when repo directory does not exist`() = runTest {
        val metadataRoot = tempFolder.newFolder("metadata")
        val repository = MetadataRepository(metadataRoot)

        val deleted = repository.pruneOrphanedMetadata("nonexistent", setOf("abcd1234"))

        assertEquals(0, deleted)
    }

    @Test
    fun `saveMetadataForSnapshot atomically replaces existing metadata without leaving temp files`() = runTest {
        val metadataRoot = tempFolder.newFolder("metadata")
        val repository = MetadataRepository(metadataRoot)
        val repoId = "6102bcf8"
        val snapshotId = "6fb005a58bd12d7c92ffa63efc0d0747c3db013820203aa6480a23dc11111111"

        val initial = RestoidMetadata(apps = emptyMap(), customDirectories = emptyMap(), deviceData = null)
        val updated = RestoidMetadata(
            apps = emptyMap(),
            customDirectories = emptyMap(),
            deviceData = io.github.hddq.restoid.model.DeviceDataMetadata(
                contacts = io.github.hddq.restoid.model.ContactsBackupMetadata(
                    count = 5,
                    size = 1024L,
                    path = "/staging/contacts"
                )
            )
        )

        assertTrue(repository.saveMetadataForSnapshot(repoId, snapshotId, initial))
        assertTrue(repository.saveMetadataForSnapshot(repoId, snapshotId, updated))
        assertEquals(updated, repository.getMetadataForSnapshot(repoId, snapshotId))

        val repoDir = File(metadataRoot, repoId)
        val files = repoDir.listFiles()?.map { it.name }?.sorted().orEmpty()
        assertEquals(listOf("$snapshotId.json"), files)
    }

    @Test
    fun `renameSnapshotMetadata moves snapshot json to new snapshot id`() = runTest {
        val metadataRoot = tempFolder.newFolder("metadata")
        val repository = MetadataRepository(metadataRoot)
        val repoId = "6102bcf8"
        val oldId = "1111111122222222333333334444444455555555666666667777777788888888"
        val newId = "aaaaaaaa22222222333333334444444455555555666666667777777788888888"
        val metadata = RestoidMetadata(apps = emptyMap(), customDirectories = emptyMap())

        assertTrue(repository.saveMetadataForSnapshot(repoId, oldId, metadata))
        assertTrue(repository.renameSnapshotMetadata(repoId, oldId, newId))

        val repoDir = File(metadataRoot, repoId)
        assertFalse(File(repoDir, "$oldId.json").exists())
        assertTrue(File(repoDir, "$newId.json").exists())
        assertEquals(metadata, repository.getMetadataForSnapshot(repoId, newId))
    }

    @Test
    fun `legacy schedule migration check is cached by file stamp and re-runs when schedules json changes`() = runTest {
        val metadataRoot = tempFolder.newFolder("metadata")
        val repoId = "cached-repo"
        val repoDir = File(metadataRoot, repoId).apply { mkdirs() }
        val schedulesFile = File(repoDir, MetadataRepository.SCHEDULES_FILE_NAME)
        schedulesFile.writeText("[]")
        File(repoDir, MetadataRepository.PRESETS_FILE_NAME).writeText("[]")

        val migrationChecks = AtomicInteger(0)
        val repository = MetadataRepository(
            metadataRoot = metadataRoot,
            migrateLegacySchedules = { dir, writeAtomically ->
                migrationChecks.incrementAndGet()
                LegacyScheduleMigration.migrateIfNeededDetailed(dir, io.github.hddq.restoid.util.LenientJson, writeAtomically)
            }
        )

        repeat(10) {
            repository.getSchedules(repoId)
            repository.getTaskPresets(repoId)
        }
        assertEquals(1, migrationChecks.get())

        // Simulate an external metadata restore modifying schedules.json.
        schedulesFile.writeText("""[{"id":"s1","presetId":"p1","intervalHours":24,"isEnabled":true}]""")
        schedulesFile.setLastModified(schedulesFile.lastModified() + 5_000L)

        val loaded = repository.getSchedules(repoId)
        assertEquals(1, loaded.size)
        assertEquals(2, migrationChecks.get())

        // Subsequent reads hit the updated cache.
        repository.getTaskPresets(repoId)
        repository.getSchedules(repoId)
        assertEquals(2, migrationChecks.get())

        // Explicit invalidation (used after cp -a metadata restores) forces a re-check even
        // when timestamp and length are unchanged.
        MetadataRepository.invalidateLegacyScheduleMigrationCache(metadataRoot)
        repository.getSchedules(repoId)
        assertEquals(3, migrationChecks.get())
    }

    @Test
    fun `blocked legacy schedule migration is not cached and retries after presets json is repaired`() = runTest {
        val metadataRoot = tempFolder.newFolder("metadata_blocked")
        val repoId = "blocked-repo"
        val repoDir = File(metadataRoot, repoId).apply { mkdirs() }
        val schedulesFile = File(repoDir, MetadataRepository.SCHEDULES_FILE_NAME)
        val presetsFile = File(repoDir, MetadataRepository.PRESETS_FILE_NAME)
        schedulesFile.writeText(
            """[{"id":"legacy-1","name":"Nightly","intervalHours":24,"config":{"backupEnabled":true},"isEnabled":true}]"""
        )
        presetsFile.writeText("{corrupted-json")

        val migrationChecks = AtomicInteger(0)
        val repository = MetadataRepository(
            metadataRoot = metadataRoot,
            migrateLegacySchedules = { dir, writeAtomically ->
                migrationChecks.incrementAndGet()
                LegacyScheduleMigration.migrateIfNeededDetailed(dir, io.github.hddq.restoid.util.LenientJson, writeAtomically)
            }
        )

        // First read sees corrupted presets.json -> BLOCKED -> must NOT cache stamp.
        assertEquals(emptyList<io.github.hddq.restoid.model.Schedule>(), repository.getSchedules(repoId))
        assertEquals(1, migrationChecks.get())

        // Repair presets.json without changing schedules.json timestamp or length.
        repository.saveTaskPresets(repoId, emptyList())

        // Next read retries migration and migrates the legacy schedule.
        val migrated = repository.getSchedules(repoId)
        assertEquals(1, migrated.size)
        assertEquals("legacy-1", migrated.single().id)
        assertEquals(2, migrationChecks.get())

        // Subsequent reads use the cached migrated stamp.
        repository.getSchedules(repoId)
        repository.getTaskPresets(repoId)
        assertEquals(2, migrationChecks.get())
    }
}
