package io.github.hddq.restoid.ui.presets

import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.work.RunTasksConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetSharedTagsTest {

    private fun preset(
        id: String,
        tags: List<String> = emptyList(),
        apps: Boolean = true,
        dirs: List<String> = emptyList()
    ) = TaskPreset(
        id = id,
        name = id,
        config = RunTasksConfig(backupEnabled = apps, customDirectories = dirs, backupTags = tags)
    )

    @Test
    fun `untagged presets share tags`() {
        assertTrue(sharesBackupTags(preset("a"), listOf(preset("b"))))
    }

    @Test
    fun `same tags in different order are shared`() {
        assertTrue(sharesBackupTags(preset("a", listOf("x", "y")), listOf(preset("b", listOf("y", "x")))))
    }

    @Test
    fun `different tags are not shared`() {
        assertFalse(sharesBackupTags(preset("a", listOf("x")), listOf(preset("b"), preset("c", listOf("x", "y")))))
    }

    @Test
    fun `the preset itself is ignored`() {
        val a = preset("a")
        assertFalse(sharesBackupTags(a, listOf(a)))
    }

    @Test
    fun `directory-only backups count as backups`() {
        val dirsOnly = preset("a", apps = false, dirs = listOf("/sdcard/DCIM"))
        assertTrue(sharesBackupTags(dirsOnly, listOf(preset("b"))))
    }

    @Test
    fun `presets without any backup are ignored`() {
        val maintenanceOnly = preset("m", apps = false)
        assertFalse(sharesBackupTags(maintenanceOnly, listOf(preset("b"))))
        assertFalse(sharesBackupTags(preset("a"), listOf(maintenanceOnly)))
    }
}
