package io.github.hddq.restoid.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PartialRestorePmClearTest {

    private val ce = "/data/user/0/com.example.app"
    private val de = "/data/user_de/0/com.example.app"
    private val ext = "/storage/emulated/0/Android/data/com.example.app"
    private val media = "/storage/emulated/0/Android/media/com.example.app"
    private val obb = "/storage/emulated/0/Android/obb/com.example.app"

    @Test
    fun noPrivateDataSelected_neverRunsPmClear() {
        var probed = false
        val result = shouldRunPmClearBeforeRestore(
            restoredDestinations = setOf(ext, obb),
            ceDataPath = ce,
            deDataPath = de,
            externalDataPath = ext,
            mediaDataPath = media,
            hasExistingUnselectedData = {
                probed = true
                false
            }
        )

        assertFalse(result)
        assertFalse(probed)
    }

    @Test
    fun allPmClearScopesRestored_runsPmClearWithoutProbing() {
        var probed = false
        val result = shouldRunPmClearBeforeRestore(
            restoredDestinations = setOf(ce, de, ext, media),
            ceDataPath = ce,
            deDataPath = de,
            externalDataPath = ext,
            mediaDataPath = media,
            hasExistingUnselectedData = {
                probed = true
                true
            }
        )

        assertTrue(result)
        assertFalse(probed)
    }

    @Test
    fun onlyCeDataRestored_unselectedDeHasExistingData_skipsPmClear() {
        val probed = mutableListOf<String>()
        val result = shouldRunPmClearBeforeRestore(
            restoredDestinations = setOf(ce),
            ceDataPath = ce,
            deDataPath = de,
            externalDataPath = ext,
            mediaDataPath = media,
            hasExistingUnselectedData = { path ->
                probed.add(path)
                path == de
            }
        )

        assertFalse(result)
        assertEquals(listOf(de), probed)
    }

    @Test
    fun onlyCeAndDeRestored_unselectedExternalHasExistingData_skipsPmClear() {
        val probed = mutableListOf<String>()
        val result = shouldRunPmClearBeforeRestore(
            restoredDestinations = setOf(ce, de),
            ceDataPath = ce,
            deDataPath = de,
            externalDataPath = ext,
            mediaDataPath = media,
            hasExistingUnselectedData = { path ->
                probed.add(path)
                path == ext
            }
        )

        assertFalse(result)
        assertEquals(listOf(ext), probed)
    }

    @Test
    fun ceDeAndExternalRestored_unselectedMediaHasExistingData_skipsPmClear() {
        val probed = mutableListOf<String>()
        val result = shouldRunPmClearBeforeRestore(
            restoredDestinations = setOf(ce, de, ext),
            ceDataPath = ce,
            deDataPath = de,
            externalDataPath = ext,
            mediaDataPath = media,
            hasExistingUnselectedData = { path ->
                probed.add(path)
                path == media
            }
        )

        assertFalse(result)
        assertEquals(listOf(media), probed)
    }

    @Test
    fun onlyDeDataRestored_unselectedCeHasExistingData_skipsPmClear() {
        val probed = mutableListOf<String>()
        val result = shouldRunPmClearBeforeRestore(
            restoredDestinations = setOf(de),
            ceDataPath = ce,
            deDataPath = de,
            externalDataPath = ext,
            mediaDataPath = media,
            hasExistingUnselectedData = { path ->
                probed.add(path)
                path == ce
            }
        )

        assertFalse(result)
        assertEquals(listOf(ce), probed)
    }

    @Test
    fun partialRestore_allUnselectedDirsEmptyOrMissing_runsPmClear() {
        val probed = mutableListOf<String>()
        val result = shouldRunPmClearBeforeRestore(
            restoredDestinations = setOf(ce),
            ceDataPath = ce,
            deDataPath = de,
            externalDataPath = ext,
            mediaDataPath = media,
            hasExistingUnselectedData = { path ->
                probed.add(path)
                false
            }
        )

        assertTrue(result)
        assertEquals(listOf(de, ext, media), probed)
    }

    @Test
    fun buildHasExistingAppDataCommand_detectsRealDataAndIgnoresMissingOrCacheOnly() {
        val tempDir = Files.createTempDirectory("pm_clear_probe_test").toFile()
        try {
            fun runProbe(path: String, scope: PmClearProbeScope): Boolean {
                val cmd = buildHasExistingAppDataCommand(path, scope)
                val proc = ProcessBuilder("/bin/sh", "-c", cmd).start()
                val out = proc.inputStream.bufferedReader().readLines()
                assertEquals(0, proc.waitFor())
                return out.any { it.isNotBlank() }
            }

            // Missing dir -> false
            assertFalse(runProbe(File(tempDir, "missing").absolutePath, PmClearProbeScope.PRIVATE))
            assertFalse(runProbe(File(tempDir, "missing_ext").absolutePath, PmClearProbeScope.EXTERNAL_DATA))
            assertFalse(runProbe(File(tempDir, "missing_media").absolutePath, PmClearProbeScope.MEDIA))

            // Private dir with only cache/code_cache/lib -> false
            val privateCacheOnly = File(tempDir, "private_cache_only").apply {
                mkdirs()
                File(this, "cache").mkdirs()
                File(this, "code_cache").mkdirs()
                File(this, "lib").mkdirs()
            }
            assertFalse(runProbe(privateCacheOnly.absolutePath, PmClearProbeScope.PRIVATE))

            // Private dir with shared_prefs -> true
            File(privateCacheOnly, "shared_prefs").mkdirs()
            assertTrue(runProbe(privateCacheOnly.absolutePath, PmClearProbeScope.PRIVATE))

            // External dir with only cache -> false
            val extDir = File(tempDir, "ext_dir").apply {
                mkdirs()
                File(this, "cache").mkdirs()
            }
            assertFalse(runProbe(extDir.absolutePath, PmClearProbeScope.EXTERNAL_DATA))

            // External dir with files -> true
            File(extDir, "files").mkdirs()
            assertTrue(runProbe(extDir.absolutePath, PmClearProbeScope.EXTERNAL_DATA))

            // Media dir with a "cache" entry -> true (media has no Android-managed cache dir)
            val mediaDir = File(tempDir, "media_dir").apply {
                mkdirs()
                File(this, "cache").mkdirs()
            }
            assertTrue(runProbe(mediaDir.absolutePath, PmClearProbeScope.MEDIA))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
