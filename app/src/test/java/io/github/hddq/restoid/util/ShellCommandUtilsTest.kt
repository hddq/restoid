package io.github.hddq.restoid.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ShellCommandUtilsTest {

    @Test
    fun isValidResticRepositoryId_acceptsOnlyLowercaseHexOfResticLength() {
        assertTrue(isValidResticRepositoryId("0123456789abcdef".repeat(4)))
        assertFalse(isValidResticRepositoryId("0123456789ABCDEF".repeat(4)))
        assertFalse(isValidResticRepositoryId("0123456789abcdef".repeat(4).dropLast(1)))
        assertFalse(isValidResticRepositoryId("0123456789abcdef".repeat(4) + "0"))
        assertFalse(isValidResticRepositoryId("--x"))
        assertFalse(isValidResticRepositoryId("../x"))
        assertFalse(isValidResticRepositoryId(""))
    }

    @Test
    fun isValidPackageName_followsAndroidPackageNameRules() {
        assertTrue(isValidPackageName("com.example.app"))
        assertTrue(isValidPackageName("org.Foo_2.bar"))
        assertTrue(isValidPackageName("android"))
        assertFalse(isValidPackageName(".."))
        assertFalse(isValidPackageName("../x.y"))
        assertFalse(isValidPackageName("-x.y"))
        assertFalse(isValidPackageName("com..example"))
        assertFalse(isValidPackageName("com.1example"))
        assertFalse(isValidPackageName("example"))
        assertFalse(isValidPackageName("com.example/x"))
        assertFalse(isValidPackageName(""))
    }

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
    fun buildResticCommand_emptyPassword_usesInsecureNoPasswordAndClearsEnvPassword() {
        val command = buildResticCommand(
            resticPath = "/data/restic",
            repoPath = "/sdcard/repo",
            password = "   ",
            cacheDir = "/cache/restic",
            subcommand = "init",
            environmentVariables = mapOf("RESTIC_PASSWORD" to "leaked"),
            retryLock = false
        )
        assertEquals(
            "RESTIC_PASSWORD='leaked' SSL_CERT_DIR='${androidSslCertDir()}' TMPDIR='/cache' " +
                "RESTIC_PASSWORD_FILE= RESTIC_PASSWORD_COMMAND= RESTIC_PASSWORD= RESTIC_CACHE_DIR='/cache/restic' " +
                "'/data/restic' --insecure-no-password -r '/sdcard/repo' init",
            command
        )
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
    fun buildResticExcludeFlags_preservesRepeatedExcludesAcrossNegationBarrier() {
        val patterns = listOf(
            "/storage/emulated/0/Android/data/com.app/cache",
            "/storage/emulated/0/Android/data/com.app/cache",
            "!/storage/emulated/0/Android/data/com.app",
            "!/storage/emulated/0/Android/data/com.app",
            "/storage/emulated/0/Android/data/com.app/cache"
        )
        val flags = buildResticExcludeFlags(patterns)
        assertEquals(
            "--exclude '/storage/emulated/0/Android/data/com.app/cache' " +
                "--exclude '!/storage/emulated/0/Android/data/com.app' " +
                "--exclude '/storage/emulated/0/Android/data/com.app/cache'",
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
    fun validateResticExcludePattern_acceptsValidGlobsAndRejectsInvalidOrNegated() {
        assertEquals(null, validateResticExcludePattern(".stversions/"))
        assertEquals(null, validateResticExcludePattern(".cache"))
        assertEquals(null, validateResticExcludePattern("*.img"))
        assertEquals(null, validateResticExcludePattern("sub/**/file?.tmp"))
        assertEquals(null, validateResticExcludePattern("img_[0-9a-f].png"))
        assertEquals(null, validateResticExcludePattern("[^a]*.bak"))
        assertEquals(null, validateResticExcludePattern("/.cache"))
        assertEquals(null, validateResticExcludePattern("file\\[1\\].txt"))

        assertEquals(ExcludePatternError.EMPTY, validateResticExcludePattern(""))
        assertEquals(ExcludePatternError.EMPTY, validateResticExcludePattern("   "))
        assertEquals(ExcludePatternError.NEGATION_UNSUPPORTED, validateResticExcludePattern("!keep.img"))
        assertEquals(ExcludePatternError.NEGATION_UNSUPPORTED, validateResticExcludePattern(" !keep.img"))
        assertEquals(ExcludePatternError.INVALID_SYNTAX, validateResticExcludePattern("/"))
        assertEquals(ExcludePatternError.INVALID_SYNTAX, validateResticExcludePattern("///"))
        assertEquals(ExcludePatternError.INVALID_SYNTAX, validateResticExcludePattern(".."))
        assertEquals(ExcludePatternError.INVALID_SYNTAX, validateResticExcludePattern("../data"))
        assertEquals(ExcludePatternError.INVALID_SYNTAX, validateResticExcludePattern("foo/./bar"))
        assertEquals(ExcludePatternError.INVALID_SYNTAX, validateResticExcludePattern("bad["))
        assertEquals(ExcludePatternError.INVALID_SYNTAX, validateResticExcludePattern("bad[]"))
        assertEquals(ExcludePatternError.INVALID_SYNTAX, validateResticExcludePattern("bad[^]"))
        assertEquals(ExcludePatternError.INVALID_SYNTAX, validateResticExcludePattern("bad[a-]"))
        assertEquals(ExcludePatternError.INVALID_SYNTAX, validateResticExcludePattern("trailing\\"))
    }

    @Test
    fun expandScopedExcludePatterns_scopesPatternsStrictlyUnderIncludedDirectoryRoots() {
        val expanded = expandScopedExcludePatterns(
            patterns = listOf(".stversions/", ".cache", "*.img", "/.top-only", "**/.tmp", "!ignored"),
            includedDirectoryRoots = listOf(
                "/storage/emulated/0/Sync",
                "/storage/emulated/0/My [Docs]/"
            )
        )
        assertEquals(
            listOf(
                "/storage/emulated/0/Sync/**/.stversions",
                "/storage/emulated/0/My \\[Docs\\]/**/.stversions",
                "/storage/emulated/0/Sync/**/.cache",
                "/storage/emulated/0/My \\[Docs\\]/**/.cache",
                "/storage/emulated/0/Sync/**/*.img",
                "/storage/emulated/0/My \\[Docs\\]/**/*.img",
                "/storage/emulated/0/Sync/.top-only",
                "/storage/emulated/0/My \\[Docs\\]/.top-only",
                "/storage/emulated/0/Sync/**/.tmp",
                "/storage/emulated/0/My \\[Docs\\]/**/.tmp"
            ),
            expanded
        )
    }

    @Test
    fun expandScopedExcludePatterns_handlesRootSlashAndEmptyInputs() {
        assertEquals(emptyList<String>(), expandScopedExcludePatterns(listOf("*.img"), emptyList()))
        assertEquals(emptyList<String>(), expandScopedExcludePatterns(emptyList(), listOf("/storage/emulated/0/Sync")))
        assertEquals(
            listOf("/**/.stversions", "/.cache"),
            expandScopedExcludePatterns(listOf(".stversions/", "/.cache"), listOf("/"))
        )
    }

    @Test
    fun expandScopedExcludePatterns_protectsOverlappingAppAndStagingPathsOnly() {
        val expanded = expandScopedExcludePatterns(
            patterns = listOf("*.img"),
            includedDirectoryRoots = listOf("/storage/emulated/0"),
            protectedPaths = listOf(
                "/storage/emulated/0/Android/media/com.example.app",
                "/data/user/0/com.example.app",
                "/data/user/0/io.github.hddq.restoid/no_backup/staging"
            )
        )
        assertEquals(
            listOf(
                "/storage/emulated/0/**/*.img",
                "!/storage/emulated/0/Android/media/com.example.app"
            ),
            expanded
        )

        val rootOverlap = expandScopedExcludePatterns(
            patterns = listOf("*.json"),
            includedDirectoryRoots = listOf("/"),
            protectedPaths = listOf("/data/user/0/io.github.hddq.restoid/no_backup/staging")
        )
        assertEquals(
            listOf(
                "/**/*.json",
                "!/data/user/0/io.github.hddq.restoid/no_backup/staging"
            ),
            rootOverlap
        )

        val nestedCustomRootOverlap = expandScopedExcludePatterns(
            patterns = listOf("*.img"),
            includedDirectoryRoots = listOf("/storage/emulated/0/Android/media/com.example.app/Sync"),
            protectedPaths = listOf(
                "/storage/emulated/0/Android/media/com.example.app",
                "/storage/emulated/0/Android/media/com.example.app2"
            )
        )
        assertEquals(
            listOf(
                "/storage/emulated/0/Android/media/com.example.app/Sync/**/*.img",
                "!/storage/emulated/0/Android/media/com.example.app"
            ),
            nestedCustomRootOverlap
        )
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
        assertTrue(isSelinuxXattrError(listOf("xattr.LRemove /data/local/tmp/f security.selinux: permission denied")))
        assertFalse(isSelinuxXattrError(listOf("open /data/local/tmp/xattr_notes.txt: permission denied")))
        assertFalse(isSelinuxXattrError(listOf("wrong password or no key found")))
        assertFalse(isSelinuxXattrError(emptyList()))
    }

    @Test
    fun buildChownDirsToAppCommand_targetsOnlyNonAppOwnedFilesInSingleCommand() {
        assertEquals(null, buildChownDirsToAppCommand(emptyList(), uid = 10123))

        val cacheOnly = buildChownDirsToAppCommand(
            dirs = listOf(File("/data/user/0/app/cache/restic")),
            uid = 10123
        )
        assertEquals(
            "if [ -d '/data/user/0/app/cache/restic' ]; then find '/data/user/0/app/cache/restic' ! -user 10123 -exec chown -h 10123:10123 {} + 2>/dev/null; fi",
            cacheOnly
        )

        val cacheAndRclone = buildChownDirsToAppCommand(
            dirs = listOf(File("/cache/restic"), File("/files/rclone")),
            uid = 10456
        )
        assertEquals(
            "if [ -d '/cache/restic' ]; then find '/cache/restic' ! -user 10456 -exec chown -h 10456:10456 {} + 2>/dev/null; fi; " +
                "if [ -d '/files/rclone' ]; then find '/files/rclone' ! -user 10456 -exec chown -h 10456:10456 {} + 2>/dev/null; fi",
            cacheAndRclone
        )
    }
}
