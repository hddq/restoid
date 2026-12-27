package io.github.hddq.restoid.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AppLibExclusionTest {

    @Test
    fun buildDefaultAppExcludePatterns_dataEnabled_excludesLibAndCaches() {
        val patterns = buildDefaultAppExcludePatterns(
            packageName = "com.example.app",
            backupTypes = BackupTypeSelection(data = true, deviceProtectedData = false, externalData = false),
            currentUserId = 10
        )

        assertEquals(
            listOf(
                "/data/user/10/com.example.app/cache",
                "/data/user/10/com.example.app/code_cache",
                "/data/user/10/com.example.app/lib",
                "/data/user/10/com.example.app/shared_prefs/com.google.android.gms.appid.xml",
                "/data/user/10/com.example.app/shared_prefs/com.google.android.gms.appid.xml.bak",
                "/data/user/10/com.example.app/no_backup"
            ),
            patterns
        )
    }

    @Test
    fun buildDefaultAppExcludePatterns_dataDisabled_omitsPrivateExcludes() {
        val patterns = buildDefaultAppExcludePatterns(
            packageName = "com.example.app",
            backupTypes = BackupTypeSelection(data = false, deviceProtectedData = false, externalData = true),
            currentUserId = 0
        )

        assertEquals(
            listOf("/storage/emulated/0/Android/data/com.example.app/cache"),
            patterns
        )
    }

    @Test
    fun buildAppDataClearCommand_privateAppData_skipsLib() {
        val cmd = buildAppDataClearCommand("/data/user/0/com.example.app", isPrivateAppData = true)
        assertEquals(
            "find '/data/user/0/com.example.app' -mindepth 1 -maxdepth 1 ! -name 'cache' ! -name 'code_cache' ! -name 'lib' ! -name 'no_backup' -exec rm -rf '{}' '+'",
            cmd
        )
    }

    @Test
    fun buildAppDataClearCommand_externalAppData_clearsAllEntries() {
        val cmd = buildAppDataClearCommand("/storage/emulated/0/Android/data/com.example.app", isPrivateAppData = false)
        assertEquals(
            "find '/storage/emulated/0/Android/data/com.example.app' -mindepth 1 -maxdepth 1 -exec rm -rf '{}' '+'",
            cmd
        )
    }

    @Test
    fun buildAppDataCopyCommand_privateAppData_skipsLib() {
        val cmd = buildAppDataCopyCommand(
            sourcePath = "/tmp/restore/data/user/0/com.example.app",
            destination = "/data/user/0/com.example.app",
            isPrivateAppData = true
        )
        assertTrue(
            cmd.contains(
                "find '/tmp/restore/data/user/0/com.example.app' -mindepth 1 -maxdepth 1 ! -name 'cache' ! -name 'code_cache' ! -name 'lib' ! -name 'no_backup' -exec sh -c "
            )
        )
        assertTrue(cmd.endsWith(" _ '/data/user/0/com.example.app' '{}' '+'"))
    }

    @Test
    fun buildAppDataCopyCommand_externalAppData_copiesAllEntries() {
        val cmd = buildAppDataCopyCommand(
            sourcePath = "/tmp/restore/storage/emulated/0/Android/data/com.example.app",
            destination = "/storage/emulated/0/Android/data/com.example.app",
            isPrivateAppData = false
        )
        assertEquals(
            "find '/tmp/restore/storage/emulated/0/Android/data/com.example.app' -mindepth 1 -maxdepth 1 -exec sh -c 'd=\$1; shift; cp -a -- \"\$@\" \"\$d\"' _ '/storage/emulated/0/Android/data/com.example.app' '{}' '+'",
            cmd
        )
    }

    @Test
    fun buildPrivateAppDataChownCommand_skipsLib() {
        val cmd = buildPrivateAppDataChownCommand("/data/user/0/com.example.app", "10123:10123")
        assertEquals(
            "chown '10123:10123' '/data/user/0/com.example.app' && " +
                "find '/data/user/0/com.example.app' -mindepth 1 -maxdepth 1 ! -name 'cache' ! -name 'code_cache' ! -name 'lib' -exec chown -hR '10123:10123' '{}' '+'",
            cmd
        )
    }

    @Test
    fun privateAppDataClearAndCopy_preservesInstalledLibSymlinkAndIgnoresSnapshotLib() {
        val tempDir = Files.createTempDirectory("app_lib_restore_test").toFile()
        try {
            val freshApkLibDir = File(tempDir, "fresh_apk_lib").apply { mkdirs() }
            val staleApkLibDir = File(tempDir, "stale_apk_lib").apply { mkdirs() }

            val destDir = File(tempDir, "dest").apply { mkdirs() }
            val destLibLink = File(destDir, "lib")
            Files.createSymbolicLink(destLibLink.toPath(), freshApkLibDir.toPath())
            File(destDir, "old_prefs").apply { mkdirs(); File(this, "old.xml").writeText("old") }

            val sourceDir = File(tempDir, "src").apply { mkdirs() }
            Files.createSymbolicLink(File(sourceDir, "lib").toPath(), staleApkLibDir.toPath())
            File(sourceDir, "files").apply { mkdirs(); File(this, "data.txt").writeText("restored") }

            val clearExit = ProcessBuilder("/bin/sh", "-c", buildAppDataClearCommand(destDir.absolutePath, isPrivateAppData = true))
                .start().waitFor()
            assertEquals(0, clearExit)
            assertTrue(Files.isSymbolicLink(destLibLink.toPath()))
            assertEquals(freshApkLibDir.toPath(), Files.readSymbolicLink(destLibLink.toPath()))
            assertFalse(File(destDir, "old_prefs").exists())

            val copyExit = ProcessBuilder("/bin/sh", "-c", buildAppDataCopyCommand(sourceDir.absolutePath, destDir.absolutePath, isPrivateAppData = true))
                .start().waitFor()
            assertEquals(0, copyExit)
            assertTrue(Files.isSymbolicLink(destLibLink.toPath()))
            assertEquals(freshApkLibDir.toPath(), Files.readSymbolicLink(destLibLink.toPath()))
            assertEquals("restored", File(destDir, "files/data.txt").readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
