package io.github.hddq.restoid.work

import android.content.ContextWrapper
import android.content.SharedPreferences
import io.github.hddq.restoid.data.PreferencesRepository
import io.github.hddq.restoid.ui.restore.RestoreTypes
import io.github.hddq.restoid.ui.shared.BackupTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class NoBackupAndGmsAppIdExclusionTest {

    @Test
    fun preferencesRepository_noBackupData_defaultsFalseAndPersistsInBackupAndRestoreTypes() {
        val prefs = InMemorySharedPreferences()
        val context = object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
        val repository = PreferencesRepository(context)

        assertFalse(repository.loadBackupTypes().noBackupData)
        assertFalse(repository.loadRestoreTypes().noBackupData)

        repository.saveBackupTypes(BackupTypes(noBackupData = true))
        repository.saveRestoreTypes(RestoreTypes(noBackupData = true))
        assertTrue(repository.loadBackupTypes().noBackupData)
        assertTrue(repository.loadRestoreTypes().noBackupData)

        repository.saveBackupTypes(BackupTypes(noBackupData = false))
        repository.saveRestoreTypes(RestoreTypes(noBackupData = false))
        assertFalse(repository.loadBackupTypes().noBackupData)
        assertFalse(repository.loadRestoreTypes().noBackupData)
    }

    @Test
    fun buildDefaultAppExcludePatterns_default_excludesGmsAppIdAndNoBackup() {
        val patterns = buildDefaultAppExcludePatterns(
            packageName = "com.example.app",
            backupTypes = BackupTypeSelection(data = true, deviceProtectedData = true, externalData = true),
            currentUserId = 10,
            includeNoBackupData = false
        )

        assertEquals(
            listOf(
                "/data/user/10/com.example.app/cache",
                "/data/user/10/com.example.app/code_cache",
                "/data/user/10/com.example.app/lib",
                "/data/user/10/com.example.app/shared_prefs/com.google.android.gms.appid.xml",
                "/data/user/10/com.example.app/shared_prefs/com.google.android.gms.appid.xml.bak",
                "/data/user/10/com.example.app/no_backup",
                "/data/user_de/10/com.example.app/cache",
                "/data/user_de/10/com.example.app/code_cache",
                "/data/user_de/10/com.example.app/shared_prefs/com.google.android.gms.appid.xml",
                "/data/user_de/10/com.example.app/shared_prefs/com.google.android.gms.appid.xml.bak",
                "/data/user_de/10/com.example.app/no_backup",
                "/storage/emulated/10/Android/data/com.example.app/cache"
            ),
            patterns
        )
    }

    @Test
    fun buildDefaultAppExcludePatterns_includeNoBackupEnabled_stillExcludesGmsAppId() {
        val patterns = buildDefaultAppExcludePatterns(
            packageName = "com.example.app",
            backupTypes = BackupTypeSelection(data = true, deviceProtectedData = true, externalData = false),
            currentUserId = 0,
            includeNoBackupData = true
        )

        assertEquals(
            listOf(
                "/data/user/0/com.example.app/cache",
                "/data/user/0/com.example.app/code_cache",
                "/data/user/0/com.example.app/lib",
                "/data/user/0/com.example.app/shared_prefs/com.google.android.gms.appid.xml",
                "/data/user/0/com.example.app/shared_prefs/com.google.android.gms.appid.xml.bak",
                "/data/user_de/0/com.example.app/cache",
                "/data/user_de/0/com.example.app/code_cache",
                "/data/user_de/0/com.example.app/shared_prefs/com.google.android.gms.appid.xml",
                "/data/user_de/0/com.example.app/shared_prefs/com.google.android.gms.appid.xml.bak"
            ),
            patterns
        )
    }

    @Test
    fun buildAppDataClearCommand_respectsIncludeNoBackupData() {
        assertEquals(
            "find '/data/user/0/com.example.app' -mindepth 1 -maxdepth 1 ! -name 'cache' ! -name 'code_cache' ! -name 'lib' ! -name 'no_backup' -exec rm -rf '{}' '+'",
            buildAppDataClearCommand("/data/user/0/com.example.app", isPrivateAppData = true, includeNoBackupData = false)
        )
        assertEquals(
            "find '/data/user/0/com.example.app' -mindepth 1 -maxdepth 1 ! -name 'cache' ! -name 'code_cache' ! -name 'lib' -exec rm -rf '{}' '+'",
            buildAppDataClearCommand("/data/user/0/com.example.app", isPrivateAppData = true, includeNoBackupData = true)
        )
        assertEquals(
            "find '/storage/emulated/0/Android/data/com.example.app' -mindepth 1 -maxdepth 1 -exec rm -rf '{}' '+'",
            buildAppDataClearCommand("/storage/emulated/0/Android/data/com.example.app", isPrivateAppData = false, includeNoBackupData = false)
        )
    }

    @Test
    fun buildAppDataCopyCommand_skipsGmsAppIdAndRespectsIncludeNoBackupData() {
        val cleanupPrefix =
            "if [ ! -L '/tmp/src/shared_prefs' ] && [ -d '/tmp/src/shared_prefs' ]; then " +
                "for f in '/tmp/src/shared_prefs/com.google.android.gms.appid.xml' '/tmp/src/shared_prefs/com.google.android.gms.appid.xml.bak'; do " +
                "if [ -f \"\$f\" ] || [ -L \"\$f\" ]; then rm -f \"\$f\"; fi; " +
                "done; " +
            "fi; "
        val moveFallbackExec =
            "-exec sh -c 'd=\$1; shift; if ! mv -f -- \"\$@\" \"\$d\" 2>/dev/null; then " +
                "for item in \"\$@\"; do if [ -e \"\$item\" ] || [ -L \"\$item\" ]; then cp -a -- \"\$item\" \"\$d\" || exit 1; fi; done; " +
                "fi' _ '/data/user/0/com.example.app' '{}' '+'"
        assertEquals(
            cleanupPrefix +
                "find '/tmp/src' -mindepth 1 -maxdepth 1 ! -name 'cache' ! -name 'code_cache' ! -name 'lib' ! -name 'no_backup' $moveFallbackExec",
            buildAppDataCopyCommand("/tmp/src", "/data/user/0/com.example.app", isPrivateAppData = true, includeNoBackupData = false)
        )
        assertEquals(
            cleanupPrefix +
                "find '/tmp/src' -mindepth 1 -maxdepth 1 ! -name 'cache' ! -name 'code_cache' ! -name 'lib' $moveFallbackExec",
            buildAppDataCopyCommand("/tmp/src", "/data/user/0/com.example.app", isPrivateAppData = true, includeNoBackupData = true)
        )
        assertEquals(
            "find '/tmp/ext' -mindepth 1 -maxdepth 1 -exec sh -c 'd=\$1; shift; cp -a -- \"\$@\" \"\$d\"' _ '/storage/emulated/0/Android/data/com.example.app' '{}' '+'",
            buildAppDataCopyCommand("/tmp/ext", "/storage/emulated/0/Android/data/com.example.app", isPrivateAppData = false, includeNoBackupData = false)
        )
    }

    @Test
    fun restoreCommands_defaultMode_preservesNoBackupAndSkipsGmsAppId() {
        val tempDir = Files.createTempDirectory("nobackup_default_test").toFile()
        try {
            val destDir = File(tempDir, "dest").apply { mkdirs() }
            File(destDir, "no_backup").apply { mkdirs(); File(this, "local.db").writeText("device-local") }
            File(destDir, "shared_prefs").apply { mkdirs(); File(this, "old.xml").writeText("old") }

            val srcDir = File(tempDir, "src").apply { mkdirs() }
            File(srcDir, "no_backup").apply { mkdirs(); File(this, "snapshot.db").writeText("from-snapshot") }
            File(srcDir, "shared_prefs").apply {
                mkdirs()
                File(this, "com.google.android.gms.appid.xml").writeText("stale-fcm-token")
                File(this, "com.google.android.gms.appid.xml.bak").writeText("stale-fcm-token-bak")
                File(this, "app_prefs.xml").writeText("user-prefs")
            }

            assertEquals(
                0,
                ProcessBuilder("/bin/sh", "-c", buildAppDataClearCommand(destDir.absolutePath, isPrivateAppData = true, includeNoBackupData = false))
                    .start().waitFor()
            )
            assertEquals("device-local", File(destDir, "no_backup/local.db").readText())
            assertFalse(File(destDir, "shared_prefs").exists())

            assertEquals(
                0,
                ProcessBuilder("/bin/sh", "-c", buildAppDataCopyCommand(srcDir.absolutePath, destDir.absolutePath, isPrivateAppData = true, includeNoBackupData = false))
                    .start().waitFor()
            )
            assertEquals("device-local", File(destDir, "no_backup/local.db").readText())
            assertFalse(File(destDir, "no_backup/snapshot.db").exists())
            assertFalse(File(destDir, "shared_prefs/com.google.android.gms.appid.xml").exists())
            assertFalse(File(destDir, "shared_prefs/com.google.android.gms.appid.xml.bak").exists())
            assertEquals("user-prefs", File(destDir, "shared_prefs/app_prefs.xml").readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun restoreCommands_includeNoBackupEnabled_restoresNoBackupButStillSkipsGmsAppId() {
        val tempDir = Files.createTempDirectory("nobackup_optin_test").toFile()
        try {
            val destDir = File(tempDir, "dest").apply { mkdirs() }
            File(destDir, "no_backup").apply { mkdirs(); File(this, "local.db").writeText("old-local") }

            val srcDir = File(tempDir, "src").apply { mkdirs() }
            File(srcDir, "no_backup").apply { mkdirs(); File(this, "snapshot.db").writeText("from-snapshot") }
            File(srcDir, "shared_prefs").apply {
                mkdirs()
                File(this, "com.google.android.gms.appid.xml").writeText("stale-fcm-token")
                File(this, "app_prefs.xml").writeText("user-prefs")
            }

            assertEquals(
                0,
                ProcessBuilder("/bin/sh", "-c", buildAppDataClearCommand(destDir.absolutePath, isPrivateAppData = true, includeNoBackupData = true))
                    .start().waitFor()
            )
            assertFalse(File(destDir, "no_backup").exists())

            assertEquals(
                0,
                ProcessBuilder("/bin/sh", "-c", buildAppDataCopyCommand(srcDir.absolutePath, destDir.absolutePath, isPrivateAppData = true, includeNoBackupData = true))
                    .start().waitFor()
            )
            assertFalse(File(destDir, "no_backup/local.db").exists())
            assertEquals("from-snapshot", File(destDir, "no_backup/snapshot.db").readText())
            assertFalse(File(destDir, "shared_prefs/com.google.android.gms.appid.xml").exists())
            assertEquals("user-prefs", File(destDir, "shared_prefs/app_prefs.xml").readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun restoreCopyCommand_missingSharedPrefsDir_stillSucceeds() {
        val tempDir = Files.createTempDirectory("nobackup_missing_prefs_test").toFile()
        try {
            val destDir = File(tempDir, "dest").apply { mkdirs() }
            val srcDir = File(tempDir, "src").apply { mkdirs() }
            File(srcDir, "files").apply { mkdirs(); File(this, "a.txt").writeText("ok") }

            assertEquals(
                0,
                ProcessBuilder("/bin/sh", "-c", buildAppDataCopyCommand(srcDir.absolutePath, destDir.absolutePath, isPrivateAppData = true, includeNoBackupData = false))
                    .start().waitFor()
            )
            assertEquals("ok", File(destDir, "files/a.txt").readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun restoreCopyCommand_symlinkedSharedPrefs_doesNotDeleteOutsideStagedTree() {
        val tempDir = Files.createTempDirectory("nobackup_symlink_prefs_test").toFile()
        try {
            val outsidePrefs = File(tempDir, "outside_prefs").apply { mkdirs() }
            val outsideAppId = File(outsidePrefs, "com.google.android.gms.appid.xml").apply { writeText("keep-me") }
            val outsideAppIdBak = File(outsidePrefs, "com.google.android.gms.appid.xml.bak").apply { writeText("keep-me-bak") }

            val destDir = File(tempDir, "dest").apply { mkdirs() }
            val srcDir = File(tempDir, "src").apply { mkdirs() }
            Files.createSymbolicLink(File(srcDir, "shared_prefs").toPath(), outsidePrefs.toPath())
            File(srcDir, "files").apply { mkdirs(); File(this, "a.txt").writeText("ok") }

            assertEquals(
                0,
                ProcessBuilder("/bin/sh", "-c", buildAppDataCopyCommand(srcDir.absolutePath, destDir.absolutePath, isPrivateAppData = true, includeNoBackupData = false))
                    .start().waitFor()
            )
            assertTrue(outsideAppId.exists())
            assertTrue(outsideAppIdBak.exists())
            assertEquals("ok", File(destDir, "files/a.txt").readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun restoreCopyCommand_directoryAtGmsAppIdPath_doesNotAbortCopy() {
        val tempDir = Files.createTempDirectory("nobackup_dir_appid_test").toFile()
        try {
            val destDir = File(tempDir, "dest").apply { mkdirs() }
            val srcDir = File(tempDir, "src").apply { mkdirs() }
            File(srcDir, "shared_prefs/com.google.android.gms.appid.xml").mkdirs()
            File(srcDir, "files").apply { mkdirs(); File(this, "a.txt").writeText("ok") }

            assertEquals(
                0,
                ProcessBuilder("/bin/sh", "-c", buildAppDataCopyCommand(srcDir.absolutePath, destDir.absolutePath, isPrivateAppData = true, includeNoBackupData = false))
                    .start().waitFor()
            )
            assertEquals("ok", File(destDir, "files/a.txt").readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removals = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values?.toSet() }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) removals.add(key) }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) data.clear()
                removals.forEach { data.remove(it) }
                pending.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
            }
        }
    }
}
