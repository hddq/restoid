package io.github.hddq.restoid.data

import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.util.LenientJson
import io.github.hddq.restoid.work.BackupTypeSelection
import io.github.hddq.restoid.work.RunTasksConfig
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LegacyContentUriMigrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val primaryUri = "content://com.android.externalstorage.documents/tree/primary%3ADCIM%2FCamera"

    @Test
    fun treeUriToPath_convertsPrimaryUserAndVolumeUris() {
        assertEquals("/storage/emulated/0/DCIM/Camera", LegacyContentUriMigration.treeUriToPath(primaryUri))
        assertEquals(
            "/storage/emulated/10/Music",
            LegacyContentUriMigration.treeUriToPath("content://10@com.android.externalstorage.documents/tree/primary%3AMusic")
        )
        assertEquals(
            "/storage/1A2B-3C4D/a+b c",
            LegacyContentUriMigration.treeUriToPath("content://com.android.externalstorage.documents/tree/1A2B-3C4D%3Aa+b%20c")
        )
        assertEquals(
            "/storage/emulated/0",
            LegacyContentUriMigration.treeUriToPath("content://com.android.externalstorage.documents/tree/primary%3A")
        )
    }

    @Test
    fun treeUriToPath_rejectsOtherProvidersAndPlainPaths() {
        assertNull(LegacyContentUriMigration.treeUriToPath("content://com.android.providers.downloads.documents/tree/downloads"))
        assertNull(LegacyContentUriMigration.treeUriToPath("/storage/emulated/0/DCIM"))
    }

    @Test
    fun migrateEntries_rewritesUrisAndKeepsUnconvertibleOnes() {
        val other = "content://com.android.providers.downloads.documents/tree/downloads"
        val migrated = LegacyContentUriMigration.migrateEntries(
            setOf(primaryUri, "/storage/emulated/0/DCIM/Camera", "/storage/emulated/0/Music", other)
        )
        assertEquals(setOf("/storage/emulated/0/DCIM/Camera", "/storage/emulated/0/Music", other), migrated)
        assertNull(LegacyContentUriMigration.migrateEntries(setOf("/storage/emulated/0/Music")))
        assertNull(LegacyContentUriMigration.migrateEntries(setOf(other)))
    }

    @Test
    fun migratePresetsIfNeeded_rewritesCustomDirectoriesOnly() {
        val repoDir = tempFolder.newFolder("repo")
        val presetsFile = File(repoDir, MetadataRepository.PRESETS_FILE_NAME)
        val preset = TaskPreset(
            id = "p1",
            name = "Photos",
            config = RunTasksConfig(
                backupEnabled = true,
                backupTypes = BackupTypeSelection(),
                customDirectories = listOf(primaryUri, "/storage/emulated/0/DCIM/Camera"),
                excludedCustomDirectories = listOf("/storage/emulated/0/DCIM/Camera/.thumbnails")
            )
        )
        presetsFile.writeText(LenientJson.encodeToString(listOf(preset)))

        LegacyContentUriMigration.migratePresetsIfNeeded(repoDir, LenientJson) { file, text -> file.writeText(text) }

        val migrated = LenientJson.decodeFromString<List<TaskPreset>>(presetsFile.readText()).single()
        assertEquals(listOf("/storage/emulated/0/DCIM/Camera"), migrated.config.customDirectories)
        assertEquals(preset.config.excludedCustomDirectories, migrated.config.excludedCustomDirectories)
        assertEquals(preset.copy(config = migrated.config), migrated)
    }

    @Test
    fun migratePresetsIfNeeded_skipsWriteWithoutContentUris() {
        val repoDir = tempFolder.newFolder("repo")
        File(repoDir, MetadataRepository.PRESETS_FILE_NAME).writeText("[]")
        LegacyContentUriMigration.migratePresetsIfNeeded(repoDir, LenientJson) { _, _ -> error("unexpected write") }
    }
}
