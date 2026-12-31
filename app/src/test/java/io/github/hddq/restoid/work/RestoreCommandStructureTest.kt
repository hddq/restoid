package io.github.hddq.restoid.work

import io.github.hddq.restoid.data.BATCH_DONE_MARKER
import io.github.hddq.restoid.data.BATCH_FAIL_END_MARKER
import io.github.hddq.restoid.data.BATCH_FAIL_START_PREFIX
import io.github.hddq.restoid.data.CommandResult
import io.github.hddq.restoid.data.CommandRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

class RestoreCommandStructureTest {

    @Test
    fun indexSnapshotPaths_indexesAllPathKindsInSinglePassWithoutRegex() {
        val snapshotPaths = listOf(
            "/apks/com.staged.app",
            "/data/user/0/io.github.hddq.restoid/no_backup/restic-staging/apks/com.legacy.staged/base.apk",
            "/data/app/~~abc123==/com.legacy.app-xyz==/base.apk",
            "/data/app/com.old.app-1",
            "/data/data/com.ce.legacy",
            "/data/user/0/com.ce.modern",
            "/data/user/10/com.ce.modern",
            "/data/user/notanumber/com.ce.bad",
            "/data/user/0/com.ce.modern/nested/ignored",
            "/data/user_de/0/com.de.app",
            "/storage/emulated/0/Android/data/com.ext.app",
            "/storage/emulated/0/Android/obb/com.obb.app",
            "/storage/emulated/0/Android/media/com.media.app"
        )

        val index = indexSnapshotPaths(snapshotPaths)

        assertEquals("/apks/com.staged.app", index.resolveApkIncludePath("com.staged.app"))
        assertEquals("/apks/com.legacy.staged", index.resolveApkIncludePath("com.legacy.staged"))
        assertEquals("/data/app/~~abc123==/com.legacy.app-xyz==/base.apk", index.resolveApkIncludePath("com.legacy.app"))
        assertEquals("/data/app/com.old.app-1", index.resolveApkIncludePath("com.old.app"))
        assertNull(index.resolveApkIncludePath("com.missing.app"))

        assertEquals(listOf("/data/data/com.ce.legacy"), index.ceDataPathsByPackage["com.ce.legacy"])
        assertEquals(listOf("/data/user/0/com.ce.modern", "/data/user/10/com.ce.modern"), index.ceDataPathsByPackage["com.ce.modern"])
        assertNull(index.ceDataPathsByPackage["com.ce.bad"])
        assertEquals(listOf("/data/user_de/0/com.de.app"), index.deDataPathsByPackage["com.de.app"])
        assertEquals(listOf("/storage/emulated/0/Android/data/com.ext.app"), index.externalDataPathsByPackage["com.ext.app"])
        assertEquals(listOf("/storage/emulated/0/Android/obb/com.obb.app"), index.obbPathsByPackage["com.obb.app"])
        assertEquals(listOf("/storage/emulated/0/Android/media/com.media.app"), index.mediaPathsByPackage["com.media.app"])
    }

    @Test
    fun buildAppDataCopyCommand_sameFsPrivateDataUsesAtomicMovePreservingInode() {
        val tempDir = Files.createTempDirectory("same_fs_mv_test").toFile()
        try {
            val srcDir = File(tempDir, "src").apply { mkdirs() }
            val destDir = File(tempDir, "dest").apply { mkdirs() }
            val srcPayload = File(srcDir, "files/big.bin").apply {
                parentFile?.mkdirs()
                writeText("payload-bytes")
            }
            File(srcDir, "cache/skip.tmp").apply { parentFile?.mkdirs(); writeText("skip") }
            val srcFileKey = Files.readAttributes(srcPayload.toPath(), BasicFileAttributes::class.java).fileKey()

            val exit = ProcessBuilder(
                "/bin/sh",
                "-c",
                buildAppDataCopyCommand(srcDir.absolutePath, destDir.absolutePath, isPrivateAppData = true)
            ).start().waitFor()

            assertEquals(0, exit)
            val movedPayload = File(destDir, "files/big.bin")
            assertTrue(movedPayload.isFile)
            assertEquals("payload-bytes", movedPayload.readText())
            // Source was moved, not copied, and inode is identical
            assertFalse(srcPayload.exists())
            val destFileKey = Files.readAttributes(movedPayload.toPath(), BasicFileAttributes::class.java).fileKey()
            assertEquals(srcFileKey, destFileKey)
            // Excluded cache entry was not moved
            assertFalse(File(destDir, "cache").exists())
            assertTrue(File(srcDir, "cache/skip.tmp").isFile)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun indexStagedAppDirs_scansAllDataCategoriesInOneShellCall() {
        val tempDir = Files.createTempDirectory("staged_index_test").toFile()
        try {
            File(tempDir, "data/data/com.legacy").mkdirs()
            File(tempDir, "data/user/0/com.modern").mkdirs()
            File(tempDir, "data/user_de/0/com.modern").mkdirs()
            File(tempDir, "storage/emulated/0/Android/data/com.modern").mkdirs()
            File(tempDir, "storage/emulated/0/Android/obb/com.modern").mkdirs()
            File(tempDir, "storage/emulated/0/Android/media/com.modern").mkdirs()

            var shellCalls = 0
            val index = indexStagedAppDirs(tempDir) { cmd ->
                shellCalls++
                val proc = ProcessBuilder("/bin/sh", "-c", cmd).start()
                val out = proc.inputStream.bufferedReader().readLines()
                val err = proc.errorStream.bufferedReader().readLines()
                CommandResult(proc.waitFor(), out, err)
            }

            assertEquals(1, shellCalls)
            assertNotNull(index)
            index!!
            assertEquals(File(tempDir, "data/data/com.legacy"), index.legacyDataByPackage["com.legacy"])
            assertEquals(File(tempDir, "data/user/0/com.modern"), index.userDataByPackage["com.modern"])
            assertEquals(File(tempDir, "data/user_de/0/com.modern"), index.userDeDataByPackage["com.modern"])
            assertEquals(File(tempDir, "storage/emulated/0/Android/data/com.modern"), index.externalDataByPackage["com.modern"])
            assertEquals(File(tempDir, "storage/emulated/0/Android/obb/com.modern"), index.obbByPackage["com.modern"])
            assertEquals(File(tempDir, "storage/emulated/0/Android/media/com.modern"), index.mediaByPackage["com.modern"])
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun resolveDeviceDataCandidateDirs_andScopedChmod_avoidTempDirWalkAndFullChmod() {
        val stagingRoot = File("/data/user/0/io.github.hddq.restoid/no_backup/staging/restic-restore-1")
        val candidates = resolveDeviceDataCandidateDirs(
            stagingDir = stagingRoot,
            backupPath = null,
            snapshotPaths = listOf(
                "/data/user/0/com.other.app",
                "/data/user/0/io.github.hddq.restoid/no_backup/staging/device-data/contacts"
            ),
            cachedTreePaths = null,
            type = DeviceDataType.CONTACTS
        )
        assertEquals(
            listOf(File(stagingRoot, "data/user/0/io.github.hddq.restoid/no_backup/staging/device-data/contacts")),
            candidates
        )

        val chmodCmd = buildScopedDeviceDataChmodCommand(stagingRoot, candidates)
        assertNotNull(chmodCmd)
        chmodCmd!!
        // Must traverse ancestor directories with non-recursive chmod a+X and only recursively chmod device-data dir
        assertTrue(chmodCmd.contains("chmod a+X '${stagingRoot.absolutePath}/data'"))
        assertTrue(chmodCmd.contains("chmod -R a+rX '${stagingRoot.absolutePath}/data/user/0/io.github.hddq.restoid/no_backup/staging/device-data/contacts'"))
        assertFalse(chmodCmd.contains("chmod -R a+rX '${stagingRoot.absolutePath}'"))
        assertFalse(chmodCmd.contains("com.other.app"))
    }

    @Test
    fun restoreGrantedRuntimePermissionsBatch_batchesInOneCallAndReportsPerPermissionErrors() {
        val executed = mutableListOf<String>()
        val runner = CommandRunner { cmd ->
            executed.add(cmd)
            CommandResult(
                code = 0,
                out = listOf(
                    "${BATCH_FAIL_START_PREFIX}1",
                    "Operation not allowed",
                    BATCH_FAIL_END_MARKER,
                    BATCH_DONE_MARKER
                ),
                err = emptyList()
            )
        }

        val failures = restoreGrantedRuntimePermissionsBatch(
            commandRunner = runner,
            userId = 0,
            packageName = "com.example.app",
            permissions = listOf(
                "android.permission.CAMERA",
                "android.permission.READ_CONTACTS",
                "android.permission.POST_NOTIFICATIONS"
            )
        )

        assertEquals(1, executed.size)
        assertEquals(listOf("android.permission.READ_CONTACTS (Operation not allowed)"), failures)
    }

    @Test
    fun isSsaidOnlyRestore_returnsFalseWhenSoftwareKeysSelected() {
        val ssaidOnly = RestoreTypeSelection(
            apk = false,
            data = false,
            deviceProtectedData = false,
            externalData = false,
            obb = false,
            media = false,
            permissions = false,
            specialAccess = false,
            accessibility = false,
            networkPolicy = false,
            ssaid = true,
            softwareKeys = false
        )
        assertTrue(isSsaidOnlyRestore(ssaidOnly))
        assertFalse(isSsaidOnlyRestore(ssaidOnly.copy(softwareKeys = true)))
    }

    @Test
    fun buildBatchedAppDataRestoreCommand_hasNoBareExitAndGroupsPrivateCopy() {
        val script = buildBatchedAppDataRestoreCommand(
            packageName = "com.example.app",
            currentUserId = 0,
            ownerStatTarget = "/data/user/0/com.example.app",
            mappings = listOf(
                AppDataRestoreMapping("/tmp/stage/data/user/0/com.example.app", "/data/user/0/com.example.app", isPrivateAppData = true),
                AppDataRestoreMapping("/tmp/stage/storage/emulated/0/Android/data/com.example.app", "/storage/emulated/0/Android/data/com.example.app", isPrivateAppData = false)
            ),
            includeNoBackupData = false
        )

        // Never run bare exit in persistent root shell (only inside single-quoted child `sh -c '...'` payloads)
        val topLevelScript = stripSingleQuotedShellStrings(script)
        val bareExitRegex = Regex("""(^|[;&|\n(\s])exit(\s|$|[;&|)])""")
        assertFalse(
            "Top-level shell script must not invoke bare exit: $topLevelScript",
            bareExitRegex.containsMatchIn(topLevelScript)
        )
        assertTrue(
            "Guard regex must reject inline top-level exit",
            bareExitRegex.containsMatchIn(stripSingleQuotedShellStrings("$script; exit 1"))
        )
        assertTrue(script.contains(APP_DATA_RESTORE_OK_MARKER))
        assertTrue(script.contains(APP_DATA_RESTORE_FAIL_MARKER))
        assertTrue(script.contains(APP_DATA_RESTORE_OWNER_ERR_MARKER))
        assertTrue(script.contains("&& { if [ ! -L"))
        assertFalse(script.contains("printf"))
    }

    @Test
    fun buildScopedDeviceDataChmodCommand_rejectsParentTraversalOutsideStagingRoot() {
        val tempRoot = java.nio.file.Files.createTempDirectory("restoid_stage_test_").toFile()
        try {
            val validDir = File(tempRoot, "data/user/0/io.github.hddq.restoid/cache/contacts_backup")
            val escapedDir = File(tempRoot, "../../../../data/user/0/com.victim")
            val cmd = buildScopedDeviceDataChmodCommand(tempRoot, listOf(validDir, escapedDir))
            assertTrue(cmd != null)
            assertTrue(cmd!!.contains("contacts_backup"))
            assertFalse(cmd.contains("com.victim"))

            val onlyEscaped = buildScopedDeviceDataChmodCommand(tempRoot, listOf(escapedDir))
            assertEquals(null, onlyEscaped)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun buildIndexStagedAppDirsCommand_propagatesFailureWhenEarlierFindFails() {
        val tempRoot = java.nio.file.Files.createTempDirectory("restoid_idx_test_").toFile()
        try {
            File(tempRoot, "data/data/com.a").mkdirs()
            File(tempRoot, "data/user/0/com.b").mkdirs()
            val script = buildIndexStagedAppDirsCommand(tempRoot)
            val stubbed = """
                find() {
                  case "${'$'}1" in
                    */data/data) return 1 ;;
                    *) command find "${'$'}@" ;;
                  esac
                }
                $script
            """.trimIndent()
            val proc = ProcessBuilder("/bin/sh", "-c", stubbed).start()
            val exitCode = proc.waitFor()
            assertFalse("Expected non-zero exit when an earlier find fails", exitCode == 0)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    private fun stripSingleQuotedShellStrings(script: String): String {
        val sb = StringBuilder(script.length)
        var inSingleQuote = false
        for (ch in script) {
            if (ch == '\'') {
                inSingleQuote = !inSingleQuote
            } else if (!inSingleQuote) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }
}
