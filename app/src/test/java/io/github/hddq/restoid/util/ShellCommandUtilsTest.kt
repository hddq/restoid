package io.github.hddq.restoid.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ShellCommandUtilsTest {

    @Test
    fun buildResticCommand_minimal_includesPasswordCacheRetryLockAndRepo() {
        val command = buildResticCommand(
            resticPath = "/data/restic",
            repoPath = "/sdcard/repo",
            password = "pa'ss",
            cacheDir = "/cache/restic",
            subcommand = "snapshots --json"
        )
        assertEquals(
            "SSL_CERT_DIR='${androidSslCertDir()}' TMPDIR='/cache' " +
                "RESTIC_PASSWORD_FILE= RESTIC_PASSWORD_COMMAND= RESTIC_PASSWORD='pa'\"'\"'ss' RESTIC_CACHE_DIR='/cache/restic' '/data/restic' --retry-lock 5s -r '/sdcard/repo' snapshots --json",
            command
        )
    }

    @Test
    fun buildResticCommand_allOptions_formatsInOrderAndQuotesValues() {
        val command = buildResticCommand(
            resticPath = "/data/res tic",
            repoPath = "s3:host/bucket's",
            password = "pa'ss",
            cacheDir = "/cache/restic-user",
            subcommand = "init",
            environmentVariables = mapOf("HOME" to "/cache", "AWS_SECRET_ACCESS_KEY" to "a'b"),
            resticOptions = mapOf("sftp.args" to "-i key"),
            retryLock = false,
            timeoutSeconds = 5
        )
        assertEquals(
            "AWS_SECRET_ACCESS_KEY='a'\"'\"'b' HOME='/cache' SSL_CERT_DIR='${androidSslCertDir()}' TMPDIR='/cache' " +
                "RESTIC_PASSWORD_FILE= RESTIC_PASSWORD_COMMAND= RESTIC_PASSWORD='pa'\"'\"'ss' RESTIC_CACHE_DIR='/cache/restic-user' " +
                "timeout 5s '/data/res tic' -o 'sftp.args=-i key' -r 's3:host/bucket'\"'\"'s' init",
            command
        )
    }

    @Test
    fun withDefaultTmpDir_setsFallbackAndRespectsUserOverride() {
        val defaults = withDefaultTmpDir(emptyMap(), tmpDir = "/cache")
        assertEquals(mapOf("TMPDIR" to "/cache"), defaults)

        val custom = withDefaultTmpDir(mapOf("TMPDIR" to "/custom/tmp"), tmpDir = "/cache")
        assertEquals(mapOf("TMPDIR" to "/custom/tmp"), custom)

        val blankOverride = withDefaultTmpDir(mapOf("TMPDIR" to "  "), tmpDir = "/cache")
        assertEquals(mapOf("TMPDIR" to "/cache"), blankOverride)

        val noTmpDir = withDefaultTmpDir(emptyMap(), tmpDir = null)
        assertEquals(emptyMap<String, String>(), noTmpDir)
    }

    @Test
    fun withDefaultAndroidSslCertDir_addsUserCaPathAndRespectsUserOverrides() {
        val defaults = withDefaultAndroidSslCertDir(emptyMap(), sslCertDir = androidSslCertDir(userId = 10))
        assertEquals(
            "/apex/com.android.conscrypt/cacerts:/system/etc/security/cacerts:/data/misc/user/10/cacerts-added",
            defaults["SSL_CERT_DIR"]
        )

        val customDir = withDefaultAndroidSslCertDir(mapOf("SSL_CERT_DIR" to "/custom/certs"))
        assertEquals(mapOf("SSL_CERT_DIR" to "/custom/certs"), customDir)

        val customFile = withDefaultAndroidSslCertDir(mapOf("SSL_CERT_FILE" to "/custom/ca.pem"))
        assertEquals(mapOf("SSL_CERT_FILE" to "/custom/ca.pem"), customFile)
    }

    @Test
    fun buildResticCommand_userEnvironmentCannotOverridePasswordOrCacheDir() {
        val command = buildResticCommand(
            resticPath = "/data/restic",
            repoPath = "/repo",
            password = "pa'ss",
            cacheDir = "/cache/restic",
            subcommand = "check",
            environmentVariables = mapOf("RESTIC_PASSWORD" to "/evil", "RESTIC_CACHE_DIR" to "/evil")
        )
        assertTrue(command.indexOf("RESTIC_PASSWORD='/evil'") < command.indexOf("RESTIC_PASSWORD='pa'\"'\"'ss'"))
        assertTrue(command.indexOf("RESTIC_CACHE_DIR='/evil'") < command.indexOf("RESTIC_CACHE_DIR='/cache/restic'"))
    }

    @Test
    fun buildResticExcludeFlags_emptyList_returnsEmptyString() {
        assertEquals("", buildResticExcludeFlags(emptyList()))
    }

    @Test
    fun buildResticExcludeFlags_formatsAndQuotesPatterns() {
        val patterns = listOf(
            "/storage/emulated/0/DCIM/Camera2",
            "/storage/emulated/0/DCIM/Camera 2",
            "/storage/emulated/0/DCIM/Camera's"
        )
        val flags = buildResticExcludeFlags(patterns)
        assertEquals(
            "--exclude '/storage/emulated/0/DCIM/Camera2' --exclude '/storage/emulated/0/DCIM/Camera 2' --exclude '/storage/emulated/0/DCIM/Camera'\"'\"'s'",
            flags
        )
    }

    @Test
    fun buildResticExcludeFlags_deduplicatesPatterns() {
        val patterns = listOf(
            "/storage/emulated/0/DCIM/Camera2",
            "/storage/emulated/0/DCIM/Camera2"
        )
        val flags = buildResticExcludeFlags(patterns)
        assertEquals(
            "--exclude '/storage/emulated/0/DCIM/Camera2'",
            flags
        )
    }

    @Test
    fun escapeResticPattern_escapesSpecialWildcardCharacters() {
        assertEquals("/storage/emulated/0/DCIM/Camera2", escapeResticPattern("/storage/emulated/0/DCIM/Camera2"))
        assertEquals("/storage/emulated/0/Music/\\[Albums\\]", escapeResticPattern("/storage/emulated/0/Music/[Albums]"))
        assertEquals("/storage/emulated/0/Photos/test\\*file\\?", escapeResticPattern("/storage/emulated/0/Photos/test*file?"))
    }

    @Test
    fun customFileRestoreCommand_formatsCorrectly() {
        val command = buildCustomFileRestoreCommand("/cache/staged/file.txt", "/sdcard/Download/file.txt")
        assertEquals(
            "rm -rf '/sdcard/Download/file.txt' && cp -a '/cache/staged/file.txt' '/sdcard/Download/file.txt'",
            command
        )
    }

    @Test
    fun customFileRestoreCommand_stripsTrailingSlashFromTarget() {
        val command = buildCustomFileRestoreCommand("/cache/staged/file.txt", "/sdcard/Download/file.txt/")
        assertEquals(
            "rm -rf '/sdcard/Download/file.txt' && cp -a '/cache/staged/file.txt' '/sdcard/Download/file.txt'",
            command
        )
    }

    @Test
    fun customDirectoryRestoreCommand_formatsCorrectly() {
        val command = buildCustomDirectoryRestoreCommand("/cache/staged/dir", "/sdcard/Download/dir")
        assertTrue(command.contains("rm -rf '/sdcard/Download/dir' && mkdir -p '/sdcard/Download/dir'"))
        assertTrue(command.contains("find . -mindepth 1 -print0 | xargs -0 -r -n 200 sh -c"))
        assertFalse(command.contains("{} +"))
        assertTrue(command.contains("cp -af '/cache/staged/dir/.' '/sdcard/Download/dir/'"))
    }

    @Test
    fun customDirectoryRestoreCommand_preservesRootSlash() {
        val command = buildCustomDirectoryRestoreCommand("/cache/staged", "/")
        assertTrue(command.contains("mkdir -p '/'"))
        assertTrue(command.contains("cp -a --remove-destination '/cache/staged/.' '/'"))
        assertFalse(command.contains("mkdir -p ''"))

        val rawVolumeCommand = buildCustomDirectoryRestoreCommand("/cache/staged/dir", "/mnt/media_rw/1234-5678/dir")
        assertTrue(rawVolumeCommand.contains("cp -a --remove-destination '/cache/staged/dir/.' '/mnt/media_rw/1234-5678/dir/'"))
    }

    @Test
    fun customFileRestore_executesSuccessfullyUnderShell() {
        val tempDir = Files.createTempDirectory("file_restore_test").toFile()
        try {
            val sourceFile = File(tempDir, "staged_file.txt").apply { writeText("new content") }

            // 1. Destination does not exist
            val destNew = File(tempDir, "dest_new.txt")
            val cmdNew = buildCustomFileRestoreCommand(sourceFile.absolutePath, destNew.absolutePath)
            val exitCodeNew = ProcessBuilder("/bin/sh", "-c", cmdNew).start().waitFor()
            assertEquals(0, exitCodeNew)
            assertEquals("new content", destNew.readText())

            // 2. Destination is existing file
            val destExisting = File(tempDir, "dest_existing.txt").apply { writeText("old content") }
            val cmdExisting = buildCustomFileRestoreCommand(sourceFile.absolutePath, destExisting.absolutePath)
            val exitCodeExisting = ProcessBuilder("/bin/sh", "-c", cmdExisting).start().waitFor()
            assertEquals(0, exitCodeExisting)
            assertEquals("new content", destExisting.readText())

            // 3. Destination is a directory (type conflict - Issue 2)
            val destDir = File(tempDir, "dest_dir").apply { mkdirs(); File(this, "old.txt").writeText("old") }
            val cmdDir = buildCustomFileRestoreCommand(sourceFile.absolutePath, destDir.absolutePath)
            val exitCodeDir = ProcessBuilder("/bin/sh", "-c", cmdDir).start().waitFor()
            assertEquals(0, exitCodeDir)
            assertTrue(destDir.isFile)
            assertEquals("new content", destDir.readText())

            // 4. Destination is a symlink (Issue 3)
            val externalFile = File(tempDir, "external.txt").apply { writeText("external content") }
            val destLink = File(tempDir, "dest_link")
            Files.createSymbolicLink(destLink.toPath(), externalFile.toPath())
            val cmdLink = buildCustomFileRestoreCommand(sourceFile.absolutePath, destLink.absolutePath)
            val exitCodeLink = ProcessBuilder("/bin/sh", "-c", cmdLink).start().waitFor()
            assertEquals(0, exitCodeLink)
            assertFalse(Files.isSymbolicLink(destLink.toPath()))
            assertEquals("new content", destLink.readText())
            assertEquals("external content", externalFile.readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun customDirectoryRestore_executesSuccessfullyUnderShell() {
        val tempDir = Files.createTempDirectory("dir_restore_test").toFile()
        try {
            val sourceDir = File(tempDir, "src").apply { mkdirs() }
            File(sourceDir, "normal.txt").writeText("snapshot normal")
            val srcSubDir = File(sourceDir, "subdir").apply { mkdirs() }
            File(srcSubDir, "nested.txt").writeText("snapshot nested")

            // Conflict 1: file in snapshot, directory at destination (Issue 2)
            val srcFileBecomesDir = File(sourceDir, "file_becomes_dir").apply { writeText("restored file") }

            // Conflict 2: directory in snapshot, file at destination (Issue 2)
            val srcDirBecomesFile = File(sourceDir, "dir_becomes_file").apply { mkdirs() }
            File(srcDirBecomesFile, "child.txt").writeText("restored child")

            // Conflict 3: symlink in snapshot over existing regular file at destination
            val srcLinkOverFile = File(sourceDir, "link_over_file")
            Files.createSymbolicLink(srcLinkOverFile.toPath(), File(sourceDir, "normal.txt").toPath())

            // Read-only regular file at destination overwritten via cp
            File(sourceDir, "readonly.txt").writeText("updated readonly")

            // Hard-linked file at destination must not clobber its peer on internal storage
            File(sourceDir, "hardlinked.txt").writeText("restored hardlink")

            // Destination setup
            val destDir = File(tempDir, "dst").apply { mkdirs() }
            File(destDir, "normal.txt").writeText("old normal")
            File(destDir, "absent_from_snapshot.txt").writeText("must be preserved")
            File(File(destDir, "subdir").apply { mkdirs() }, "nested_preserved.txt").writeText("preserve nested")
            File(destDir, "link_over_file").writeText("old regular file")
            File(destDir, "readonly.txt").apply {
                writeText("old readonly")
                setReadOnly()
            }
            val hardlinkPeer = File(destDir, "hardlink_peer.txt").apply { writeText("original peer") }
            Files.createLink(File(destDir, "hardlinked.txt").toPath(), hardlinkPeer.toPath())

            // Create destination conflicts
            val dstFileBecomesDir = File(destDir, "file_becomes_dir").apply { mkdirs() }
            File(dstFileBecomesDir, "old_child.txt").writeText("old child")
            File(destDir, "dir_becomes_file").writeText("old file")

            // Symlink in destination (Issue 3)
            val externalDir = File(tempDir, "external_dir").apply { mkdirs() }
            File(externalDir, "external.txt").writeText("external data")
            val dstLink = File(destDir, "link_to_external")
            Files.createSymbolicLink(dstLink.toPath(), externalDir.toPath())
            File(sourceDir, "link_to_external").apply { mkdirs(); File(this, "restored.txt").writeText("restored") }

            val command = buildCustomDirectoryRestoreCommand(sourceDir.absolutePath, destDir.absolutePath)
            val exitCode = ProcessBuilder("/bin/sh", "-c", command).start().waitFor()
            assertEquals(0, exitCode)

            // Verify merged files
            assertEquals("snapshot normal", File(destDir, "normal.txt").readText())
            assertEquals("snapshot nested", File(destDir, "subdir/nested.txt").readText())
            assertEquals("must be preserved", File(destDir, "absent_from_snapshot.txt").readText())
            assertEquals("preserve nested", File(destDir, "subdir/nested_preserved.txt").readText())

            // Verify resolved type conflicts
            assertTrue(File(destDir, "file_becomes_dir").isFile)
            assertEquals("restored file", File(destDir, "file_becomes_dir").readText())
            assertTrue(File(destDir, "dir_becomes_file").isDirectory)
            assertEquals("restored child", File(destDir, "dir_becomes_file/child.txt").readText())
            assertTrue(Files.isSymbolicLink(File(destDir, "link_over_file").toPath()))
            assertEquals("updated readonly", File(destDir, "readonly.txt").readText())
            assertEquals("restored hardlink", File(destDir, "hardlinked.txt").readText())
            assertEquals("original peer", File(destDir, "hardlink_peer.txt").readText())

            // Verify symlink was replaced safely without affecting external target
            assertFalse(Files.isSymbolicLink(dstLink.toPath()))
            assertTrue(dstLink.isDirectory)
            assertEquals("restored", File(dstLink, "restored.txt").readText())
            assertEquals("external data", File(externalDir, "external.txt").readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun customDirectoryRestore_replacesDestinationRootLink() {
        val tempDir = Files.createTempDirectory("root_link_test").toFile()
        try {
            val sourceDir = File(tempDir, "src").apply { mkdirs() }
            File(sourceDir, "restored.txt").writeText("hello")

            val externalDir = File(tempDir, "external_target").apply { mkdirs() }
            File(externalDir, "external_file.txt").writeText("original external")

            val destLink = File(tempDir, "dest_link")
            Files.createSymbolicLink(destLink.toPath(), externalDir.toPath())

            val command = buildCustomDirectoryRestoreCommand(sourceDir.absolutePath, destLink.absolutePath)
            val exitCode = ProcessBuilder("/bin/sh", "-c", command).start().waitFor()
            assertEquals(0, exitCode)

            // destLink should now be a directory, not a symbolic link
            assertFalse(Files.isSymbolicLink(destLink.toPath()))
            assertTrue(destLink.isDirectory)
            assertEquals("hello", File(destLink, "restored.txt").readText())

            // externalDir must be unharmed
            assertEquals("original external", File(externalDir, "external_file.txt").readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun customDirectoryRestore_handlesSavedSymlinkToDirectoryOverExistingDirectory() {
        val tempDir = Files.createTempDirectory("saved_symlink_test").toFile()
        try {
            val sourceDir = File(tempDir, "src").apply { mkdirs() }
            val realTargetInSnapshot = File(sourceDir, "real_dir").apply { mkdirs(); File(this, "f.txt").writeText("data") }
            val symlinkInSnapshot = File(sourceDir, "link_to_dir")
            Files.createSymbolicLink(symlinkInSnapshot.toPath(), realTargetInSnapshot.toPath())

            val destDir = File(tempDir, "dst").apply { mkdirs() }
            val dirAtDest = File(destDir, "link_to_dir").apply { mkdirs(); File(this, "old.txt").writeText("old") }

            val command = buildCustomDirectoryRestoreCommand(sourceDir.absolutePath, destDir.absolutePath)
            val exitCode = ProcessBuilder("/bin/sh", "-c", command).start().waitFor()
            assertEquals(0, exitCode)

            val destLink = File(destDir, "link_to_dir")
            assertTrue(Files.isSymbolicLink(destLink.toPath()))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun customDirectoryRestore_handlesBatchedCleanupAndFreshDestination() {
        val tempDir = Files.createTempDirectory("batched_dir_restore_test").toFile()
        try {
            val sourceDir = File(tempDir, "src").apply { mkdirs() }
            val srcMedia = File(sourceDir, "collection.media").apply { mkdirs() }
            for (i in 0 until 450) {
                File(srcMedia, "item $i's file.txt").writeText("v$i")
            }

            // 1. Fresh (non-existent) destination
            val freshDest = File(tempDir, "fresh_dst")
            val freshCmd = buildCustomDirectoryRestoreCommand(sourceDir.absolutePath, freshDest.absolutePath)
            assertEquals(0, ProcessBuilder("/bin/sh", "-c", freshCmd).start().waitFor())
            assertEquals("v0", File(freshDest, "collection.media/item 0's file.txt").readText())
            assertEquals("v449", File(freshDest, "collection.media/item 449's file.txt").readText())

            // 2. Existing destination with conflicts across multiple xargs batches
            val existingDest = File(tempDir, "existing_dst").apply { mkdirs() }
            val existingMedia = File(existingDest, "collection.media").apply { mkdirs() }
            File(existingMedia, "item 0's file.txt").apply { mkdirs(); File(this, "stale.txt").writeText("stale") }
            File(existingMedia, "item 449's file.txt").apply { mkdirs(); File(this, "stale.txt").writeText("stale") }
            File(existingMedia, "keep_me.txt").writeText("preserved")

            val mergeCmd = buildCustomDirectoryRestoreCommand(sourceDir.absolutePath, existingDest.absolutePath)
            assertEquals(0, ProcessBuilder("/bin/sh", "-c", mergeCmd).start().waitFor())
            assertTrue(File(existingMedia, "item 0's file.txt").isFile)
            assertEquals("v0", File(existingMedia, "item 0's file.txt").readText())
            assertTrue(File(existingMedia, "item 449's file.txt").isFile)
            assertEquals("v449", File(existingMedia, "item 449's file.txt").readText())
            assertEquals("preserved", File(existingMedia, "keep_me.txt").readText())

            // 3. Empty source directory into existing destination
            val emptySource = File(tempDir, "empty_src").apply { mkdirs() }
            val emptyCmd = buildCustomDirectoryRestoreCommand(emptySource.absolutePath, existingDest.absolutePath)
            assertEquals(0, ProcessBuilder("/bin/sh", "-c", emptyCmd).start().waitFor())
            assertEquals("preserved", File(existingMedia, "keep_me.txt").readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun isExternalStoragePath_classifiesStorageAndSystemPaths() {
        assertTrue(isExternalStoragePath("/sdcard"))
        assertTrue(isExternalStoragePath("/sdcard/Download"))
        assertTrue(isExternalStoragePath("/storage/emulated/0/Documents"))
        assertTrue(isExternalStoragePath("/mnt/media_rw/ABCD-1234/Photos"))

        assertFalse(isExternalStoragePath("/data/adb"))
        assertFalse(isExternalStoragePath("/data/local/tmp"))
        assertFalse(isExternalStoragePath("/sdcard_backup"))
    }

    @Test
    fun isSelinuxXattrError_detectsXattrAndSelinuxMessagesOnly() {
        assertTrue(isSelinuxXattrError(listOf("xattr.LSet /data/adb/file security.selinux: invalid argument")))
        assertTrue(isSelinuxXattrError(listOf("lsetxattr failed: operation not permitted")))
        assertFalse(isSelinuxXattrError(listOf("wrong password or no key found")))
        assertFalse(isSelinuxXattrError(emptyList()))
    }

    @Test
    fun buildCustomSelinuxRestoreCommand_usesRestoreconWhenSnapshotContextsDisabled() {
        assertEquals(
            "restorecon -RF '/data/adb'",
            buildCustomSelinuxRestoreCommand(
                sourcePath = "/cache/staged/data/adb",
                targetPath = "/data/adb/",
                isDirectory = true,
                stagingDefaultContext = "u:object_r:app_data_file:s0:c1,c2",
                useSnapshotContexts = false
            )
        )
        assertEquals(
            "restorecon -F '/data/local/tmp/tool'",
            buildCustomSelinuxRestoreCommand(
                sourcePath = "/cache/staged/data/local/tmp/tool",
                targetPath = "/data/local/tmp/tool",
                isDirectory = false,
                stagingDefaultContext = "u:object_r:app_data_file:s0:c1,c2",
                useSnapshotContexts = false
            )
        )
    }

    @Test
    fun buildCustomSelinuxRestoreCommand_appliesSnapshotContextsAndFallsBackToRestorecon() {
        val tempDir = Files.createTempDirectory("selinux_restore_test").toFile()
        try {
            val binDir = File(tempDir, "bin").apply { mkdirs() }
            val logFile = File(tempDir, "calls.log")

            val srcDir = File(tempDir, "src").apply { mkdirs() }
            val srcCustom = File(srcDir, "custom bin").apply { writeText("a") }
            val srcDefault = File(srcDir, "inherited.txt").apply { writeText("b") }
            val srcFailChcon = File(srcDir, "invalid_ctx.txt").apply { writeText("c") }

            val dstDir = File(tempDir, "dst").apply { mkdirs() }
            val dstCustom = File(dstDir, "custom bin").apply { writeText("a") }
            val dstDefault = File(dstDir, "inherited.txt").apply { writeText("b") }
            val dstFailChcon = File(dstDir, "invalid_ctx.txt").apply { writeText("c") }

            val defaultCtx = "u:object_r:app_data_file:s0:c100,c256"

            File(binDir, "stat").apply {
                writeText(
                    """
                    #!/bin/sh
                    target="${'$'}3"
                    case "${'$'}target" in
                      "${srcDir.absolutePath}") echo "u:object_r:adb_data_file:s0" ;;
                      "${srcCustom.absolutePath}") echo "u:object_r:system_file:s0" ;;
                      "${srcDefault.absolutePath}") echo "$defaultCtx" ;;
                      "${srcFailChcon.absolutePath}") echo "u:object_r:vendor_unknown_file:s0" ;;
                      *) echo "?" ;;
                    esac
                    """.trimIndent()
                )
                setExecutable(true)
            }
            File(binDir, "chcon").apply {
                writeText(
                    """
                    #!/bin/sh
                    echo "chcon ${'$'}1 ${'$'}2 ${'$'}3" >> "${logFile.absolutePath}"
                    if [ "${'$'}2" = "u:object_r:vendor_unknown_file:s0" ]; then
                      exit 1
                    fi
                    exit 0
                    """.trimIndent()
                )
                setExecutable(true)
            }
            File(binDir, "restorecon").apply {
                writeText(
                    """
                    #!/bin/sh
                    echo "restorecon ${'$'}1 ${'$'}2" >> "${logFile.absolutePath}"
                    exit 0
                    """.trimIndent()
                )
                setExecutable(true)
            }

            val dirCmd = buildCustomSelinuxRestoreCommand(
                sourcePath = srcDir.absolutePath,
                targetPath = dstDir.absolutePath,
                isDirectory = true,
                stagingDefaultContext = defaultCtx,
                useSnapshotContexts = true
            )
            assertTrue(dirCmd.contains("find . -print0 | xargs -0 -r -n 200 sh -c"))
            assertFalse(dirCmd.contains("{} +"))
            val pb = ProcessBuilder("/bin/sh", "-c", dirCmd)
            pb.environment()["PATH"] = "${binDir.absolutePath}:${System.getenv("PATH") ?: "/usr/bin:/bin"}"
            val exitCode = pb.start().waitFor()
            assertEquals(0, exitCode)

            val calls = logFile.readLines().toSet()
            assertTrue(calls.contains("chcon -h u:object_r:adb_data_file:s0 ${dstDir.absolutePath}"))
            assertTrue(calls.contains("chcon -h u:object_r:system_file:s0 ${dstCustom.absolutePath}"))
            assertTrue(calls.contains("restorecon -F ${dstDefault.absolutePath}"))
            assertTrue(calls.contains("chcon -h u:object_r:vendor_unknown_file:s0 ${dstFailChcon.absolutePath}"))
            assertTrue(calls.contains("restorecon -F ${dstFailChcon.absolutePath}"))
            assertFalse(calls.any { it.contains(defaultCtx) })

            // Single-file case
            logFile.writeText("")
            val fileCmd = buildCustomSelinuxRestoreCommand(
                sourcePath = srcCustom.absolutePath,
                targetPath = dstCustom.absolutePath,
                isDirectory = false,
                stagingDefaultContext = defaultCtx,
                useSnapshotContexts = true
            )
            val filePb = ProcessBuilder("/bin/sh", "-c", fileCmd)
            filePb.environment()["PATH"] = "${binDir.absolutePath}:${System.getenv("PATH") ?: "/usr/bin:/bin"}"
            assertEquals(0, filePb.start().waitFor())
            assertEquals(listOf("chcon -h u:object_r:system_file:s0 ${dstCustom.absolutePath}"), logFile.readLines())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
