package io.github.hddq.restoid.data

import io.github.hddq.restoid.util.LenientJson
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RepositoriesRepositoryHelpersTest {

    @Test
    fun parseRcloneRemotesWithTypes_parsesMultipleSectionsInSinglePassPreservingOrder() {
        val content = """
            # Global comment
            ; Another comment
            [primary_s3]
            type = s3
            provider = AWS

            [gdrive]
            TYPE = drive
            type = ignored_second_type

            [no_type_remote]
            endpoint = https://example.com

            [   ]
            type = invalid

            [a][b]
            type = invalid2

            [local_disk]
            type=local
        """.trimIndent()

        val result = parseRcloneRemotesWithTypes(content)

        assertEquals(listOf("primary_s3", "gdrive", "no_type_remote", "local_disk"), result.keys.toList())
        assertEquals("s3", result["primary_s3"])
        assertEquals("drive", result["gdrive"])
        assertNull(result["no_type_remote"])
        assertEquals("local", result["local_disk"])
    }

    @Test
    fun buildRestoreMetadataCopyCommand_collapsesIntoSingleQuotedShellCommand() {
        val src = File("/cache/metadata_restore_123")
        val dest = File("/data/user/0/app's/files/metadata")

        val rootCmd = buildRestoreMetadataCopyCommand(src, dest, uid = 10123, isRoot = true)
        assertEquals(
            "cp -a '/cache/metadata_restore_123/.' '/data/user/0/app'\"'\"'s/files/metadata/'; _cp_rc=\$?; " +
                "chown -R 10123:10123 '/data/user/0/app'\"'\"'s/files/metadata'; _chown_rc=\$?; " +
                "chmod -R u+rwX '/data/user/0/app'\"'\"'s/files/metadata'; _chmod_rc=\$?; " +
                "rm -rf '/cache/metadata_restore_123' >/dev/null 2>&1 || true; " +
                "[ \"\$_cp_rc\" -eq 0 ] && [ \"\$_chown_rc\" -eq 0 ] && [ \"\$_chmod_rc\" -eq 0 ]",
            rootCmd
        )

        val nonRootCmd = buildRestoreMetadataCopyCommand(src, dest, uid = 10123, isRoot = false)
        assertEquals(
            "chmod -R u+rwX '/cache/metadata_restore_123'; _src_rc=\$?; " +
                "cp -a '/cache/metadata_restore_123/.' '/data/user/0/app'\"'\"'s/files/metadata/'; _cp_rc=\$?; " +
                "chmod -R u+rwX '/data/user/0/app'\"'\"'s/files/metadata'; _chmod_rc=\$?; " +
                "[ \"\$_src_rc\" -eq 0 ] && [ \"\$_cp_rc\" -eq 0 ] && [ \"\$_chmod_rc\" -eq 0 ]",
            nonRootCmd
        )
    }

    @Test
    fun stripLegacySftpArgs_removesArgsFromSftpReposOnly() {
        val sftp = LocalRepository(
            path = "sftp:user@host:/repo",
            backendType = RepositoryBackendType.SFTP,
            resticOptions = mapOf("sftp.args" to "-o X=1", "sftp.connections" to "2")
        )
        val local = LocalRepository(path = "/storage/emulated/0/Restoid", resticOptions = mapOf("sftp.args" to "-o X=1"))
        val localJson = LenientJson.encodeToString(local)

        val migrated = stripLegacySftpArgs(setOf(LenientJson.encodeToString(sftp), localJson))!!

        val decoded = migrated.map { LenientJson.decodeFromString<LocalRepository>(it) }
        assertEquals(mapOf("sftp.connections" to "2"), decoded.single { it.backendType == RepositoryBackendType.SFTP }.resticOptions)
        assertTrue(localJson in migrated)
        assertNull(stripLegacySftpArgs(migrated))
    }

    @Test
    fun verifyErrorField_distinguishesS3CredentialErrorsFromMissingRepository() {
        val invalidAccessKey = "Fatal: unable to open config file: Stat: The AWS Access Key Id you provided does not exist in our records."
        val signatureMismatch = "Fatal: unable to open config file: Stat: The request signature we calculated does not match the signature you provided."
        val accessDenied = "Fatal: unable to open config file: Stat: Access Denied."
        val missingKey = "Fatal: unable to open config file: Stat: The specified key does not exist."
        val restMissing = "Fatal: repository does not exist: unable to open config file\nIs there a repository at the following location?"
        val dnsFailure = "Fatal: unable to open config file: Stat: Head \"https://example.invalid/config\": dial tcp: lookup example.invalid: no such host"

        assertFalse(looksLikeMissingRepositoryError(invalidAccessKey))
        assertFalse(looksLikeMissingRepositoryError(signatureMismatch))
        assertFalse(looksLikeMissingRepositoryError(accessDenied))
        assertFalse(looksLikeMissingRepositoryError(dnsFailure))
        assertTrue(looksLikeMissingRepositoryError(missingKey))
        assertTrue(looksLikeMissingRepositoryError(restMissing))

        assertEquals(RepositoryFormField.CREDENTIALS, verifyErrorField(RepositoryBackendType.S3, invalidAccessKey))
        assertEquals(RepositoryFormField.CREDENTIALS, verifyErrorField(RepositoryBackendType.S3, signatureMismatch))
        assertNull(verifyErrorField(RepositoryBackendType.RCLONE, invalidAccessKey))
        assertNull(verifyErrorField(RepositoryBackendType.S3, accessDenied))
        assertNull(verifyErrorField(RepositoryBackendType.REST, dnsFailure))
        assertEquals(RepositoryFormField.LOCATION, verifyErrorField(RepositoryBackendType.S3, missingKey))
        assertEquals(RepositoryFormField.LOCATION, verifyErrorField(RepositoryBackendType.REST, restMissing))
        assertEquals(RepositoryFormField.CREDENTIALS, verifyErrorField(RepositoryBackendType.REST, "unexpected HTTP response (401)"))
        assertEquals(RepositoryFormField.PASSWORD, verifyErrorField(RepositoryBackendType.S3, "Fatal: wrong password or no key found"))
    }
}
