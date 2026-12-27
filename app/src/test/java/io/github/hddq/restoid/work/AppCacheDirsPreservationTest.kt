package io.github.hddq.restoid.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AppCacheDirsPreservationTest {

    @Test
    fun buildDefaultAppExcludePatterns_deviceProtectedDataEnabled_excludesUserDeCaches() {
        val patterns = buildDefaultAppExcludePatterns(
            packageName = "com.example.app",
            backupTypes = BackupTypeSelection(data = false, deviceProtectedData = true, externalData = false),
            currentUserId = 10
        )

        assertEquals(
            listOf(
                "/data/user_de/10/com.example.app/cache",
                "/data/user_de/10/com.example.app/code_cache",
                "/data/user_de/10/com.example.app/shared_prefs/com.google.android.gms.appid.xml",
                "/data/user_de/10/com.example.app/shared_prefs/com.google.android.gms.appid.xml.bak",
                "/data/user_de/10/com.example.app/no_backup"
            ),
            patterns
        )
    }

    @Test
    fun buildDefaultAppExcludePatterns_allDataTypesEnabled_excludesAllCaches() {
        val patterns = buildDefaultAppExcludePatterns(
            packageName = "com.example.app",
            backupTypes = BackupTypeSelection(data = true, deviceProtectedData = true, externalData = true),
            currentUserId = 0
        )

        assertEquals(
            listOf(
                "/data/user/0/com.example.app/cache",
                "/data/user/0/com.example.app/code_cache",
                "/data/user/0/com.example.app/lib",
                "/data/user/0/com.example.app/shared_prefs/com.google.android.gms.appid.xml",
                "/data/user/0/com.example.app/shared_prefs/com.google.android.gms.appid.xml.bak",
                "/data/user/0/com.example.app/no_backup",
                "/data/user_de/0/com.example.app/cache",
                "/data/user_de/0/com.example.app/code_cache",
                "/data/user_de/0/com.example.app/shared_prefs/com.google.android.gms.appid.xml",
                "/data/user_de/0/com.example.app/shared_prefs/com.google.android.gms.appid.xml.bak",
                "/data/user_de/0/com.example.app/no_backup",
                "/storage/emulated/0/Android/data/com.example.app/cache"
            ),
            patterns
        )
    }

    @Test
    fun buildAppDataClearCommand_privateAppData_skipsCacheDirs() {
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
    fun buildAppDataCopyCommand_privateAppData_skipsCacheDirs() {
        val cmd = buildAppDataCopyCommand(
            sourcePath = "/tmp/restore/data/user_de/0/com.example.app",
            destination = "/data/user_de/0/com.example.app",
            isPrivateAppData = true
        )
        assertTrue(
            cmd.contains(
                "find '/tmp/restore/data/user_de/0/com.example.app' -mindepth 1 -maxdepth 1 ! -name 'cache' ! -name 'code_cache' ! -name 'lib' ! -name 'no_backup' -exec sh -c "
            )
        )
        assertTrue(cmd.contains("mv -f --"))
        assertTrue(cmd.contains("cp -a --"))
        assertTrue(cmd.endsWith(" _ '/data/user_de/0/com.example.app' '{}' '+'"))
    }

    @Test
    fun buildPrivateAppDataChownCommand_skipsCacheDirs() {
        val cmd = buildPrivateAppDataChownCommand("/data/user/0/com.example.app", "10123:10123")
        assertEquals(
            "chown '10123:10123' '/data/user/0/com.example.app' && " +
                "find '/data/user/0/com.example.app' -mindepth 1 -maxdepth 1 ! -name 'cache' ! -name 'code_cache' ! -name 'lib' -exec chown -hR '10123:10123' '{}' '+'",
            cmd
        )
    }

    @Test
    fun buildPrivateAppDataRelabelCommand_withContext_skipsCacheDirs() {
        val cmd = buildPrivateAppDataRelabelCommand(
            destination = "/data/user/0/com.example.app",
            destinationContext = "u:object_r:app_data_file:s0:c123,c256,c512,c768"
        )
        assertEquals(
            "chcon -h 'u:object_r:app_data_file:s0:c123,c256,c512,c768' '/data/user/0/com.example.app' && " +
                "find '/data/user/0/com.example.app' -mindepth 1 -maxdepth 1 ! -name 'cache' ! -name 'code_cache' ! -name 'lib' -exec chcon -h -R 'u:object_r:app_data_file:s0:c123,c256,c512,c768' '{}' '+'",
            cmd
        )
    }

    @Test
    fun buildPrivateAppDataRelabelCommand_withoutContext_usesRestoreconSkippingCacheDirs() {
        val cmd = buildPrivateAppDataRelabelCommand(
            destination = "/data/user_de/0/com.example.app",
            destinationContext = null
        )
        assertEquals(
            "restorecon -F '/data/user_de/0/com.example.app' && " +
                "find '/data/user_de/0/com.example.app' -mindepth 1 -maxdepth 1 ! -name 'cache' ! -name 'code_cache' ! -name 'lib' -exec restorecon -RF '{}' '+'",
            cmd
        )
    }

    @Test
    fun privateAppDataClearAndCopy_preservesExistingCacheDirsAndIgnoresSnapshotCaches() {
        val tempDir = Files.createTempDirectory("app_cache_restore_test").toFile()
        try {
            val destDir = File(tempDir, "dest").apply { mkdirs() }
            val destCache = File(destDir, "cache").apply { mkdirs(); File(this, "keep_marker").writeText("installd") }
            val destCodeCache = File(destDir, "code_cache").apply { mkdirs(); File(this, "keep_code").writeText("installd") }
            File(destDir, "stale_dir").apply { mkdirs(); File(this, "old").writeText("old") }

            val sourceDir = File(tempDir, "src").apply { mkdirs() }
            File(sourceDir, "cache").apply { mkdirs(); File(this, "from_snapshot").writeText("snapshot") }
            File(sourceDir, "code_cache").apply { mkdirs(); File(this, "from_snapshot").writeText("snapshot") }
            File(sourceDir, "databases").apply { mkdirs(); File(this, "app.db").writeText("db") }

            val clearExit = ProcessBuilder("/bin/sh", "-c", buildAppDataClearCommand(destDir.absolutePath, isPrivateAppData = true))
                .start().waitFor()
            assertEquals(0, clearExit)
            assertTrue(destCache.isDirectory)
            assertTrue(destCodeCache.isDirectory)
            assertEquals("installd", File(destCache, "keep_marker").readText())
            assertEquals("installd", File(destCodeCache, "keep_code").readText())
            assertFalse(File(destDir, "stale_dir").exists())

            val copyExit = ProcessBuilder("/bin/sh", "-c", buildAppDataCopyCommand(sourceDir.absolutePath, destDir.absolutePath, isPrivateAppData = true))
                .start().waitFor()
            assertEquals(0, copyExit)
            assertFalse(File(destCache, "from_snapshot").exists())
            assertFalse(File(destCodeCache, "from_snapshot").exists())
            assertEquals("db", File(destDir, "databases/app.db").readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun buildAppCacheContentsClearCommand_emptiesCacheDirsButKeepsThem() {
        val tempDir = Files.createTempDirectory("app_cache_contents_test").toFile()
        try {
            val destDir = File(tempDir, "dest").apply { mkdirs() }
            val destCache = File(destDir, "cache").apply { mkdirs(); File(this, "stale/nested").apply { mkdirs() } }
            val destCodeCache = File(destDir, "code_cache").apply { mkdirs(); File(this, "stale").writeText("old") }
            val outside = File(tempDir, "outside").apply { mkdirs(); File(this, "keep").writeText("keep") }
            File(destDir, "lib").let { java.nio.file.Files.createSymbolicLink(it.toPath(), outside.toPath()) }

            val exit = ProcessBuilder("/bin/sh", "-c", buildAppCacheContentsClearCommand(destDir.absolutePath))
                .start().waitFor()
            assertEquals(0, exit)
            assertTrue(destCache.isDirectory && destCache.list().isNullOrEmpty())
            assertTrue(destCodeCache.isDirectory && destCodeCache.list().isNullOrEmpty())
            assertEquals("keep", File(outside, "keep").readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
