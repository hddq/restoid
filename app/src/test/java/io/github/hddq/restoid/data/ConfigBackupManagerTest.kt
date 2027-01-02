package io.github.hddq.restoid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupManagerTest {

    private fun samplePayload(): ConfigBackupPayload = ConfigBackupPayload(
        repositories = listOf(
            ExportedRepository(
                repository = LocalRepository(
                    path = "sftp:backup@nas.local:/backups/phone",
                    backendType = RepositoryBackendType.SFTP,
                    name = "phone",
                    id = "0123456789abcdef".repeat(4),
                    sftpKeyAuthRequired = true,
                    sftpKeyPassphraseRequired = true,
                    environmentVariables = mapOf("RESTIC_COMPRESSION" to "max"),
                    resticOptions = mapOf("sftp.connections" to "4")
                ),
                secrets = ExportedRepositorySecrets(
                    repositoryPassword = "repo-secret-password",
                    sftpKey = "-----BEGIN OPENSSH PRIVATE KEY-----\nTESTKEY\n-----END OPENSSH PRIVATE KEY-----",
                    sftpKeyPassphrase = "ssh-key-passphrase"
                )
            ),
            ExportedRepository(
                repository = LocalRepository(
                    path = "rclone:gdrive:restoid",
                    backendType = RepositoryBackendType.RCLONE,
                    name = "restoid"
                ),
                secrets = ExportedRepositorySecrets(
                    repositoryPassword = "rclone-repo-password"
                )
            )
        ),
        selectedRepositoryKey = "sftp:backup@nas.local:/backups/phone",
        knownHosts = listOf("nas.local ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITestKey"),
        rcloneConfig = """
            [gdrive]
            type = drive
            token = {"access_token":"super-secret-token"}
        """.trimIndent(),
        options = ExportedOptions(
            requireAppUnlock = true,
            allowExternalIntents = true,
            customDeviceHostname = "pixel-test",
            themeMode = AppThemeMode.DARK,
            autoCheckUpdates = true,
            includePrereleaseUpdates = false
        )
    )

    @Test
    fun plaintextRoundTripPreservesPayload() {
        val original = samplePayload()
        val encoded = ConfigBackupCodec.encode(original, passphrase = null)

        val parsed = ConfigBackupCodec.parse(encoded)
        assertTrue(parsed is ParsedBackupFile.Plaintext)
        assertEquals(original, (parsed as ParsedBackupFile.Plaintext).payload)
    }

    @Test
    fun encryptedRoundTripProtectsSecretsAndDecryptsWithPassphrase() {
        val original = samplePayload()
        val encoded1 = ConfigBackupCodec.encode(original, passphrase = "correct horse battery staple", kdfIterations = 2_000)
        val encoded2 = ConfigBackupCodec.encode(original, passphrase = "correct horse battery staple", kdfIterations = 2_000)

        assertFalse(encoded1.contains("repo-secret-password"))
        assertFalse(encoded1.contains("super-secret-token"))
        assertFalse(encoded1.contains("TESTKEY"))
        assertNotEquals(encoded1, encoded2)

        val parsed = ConfigBackupCodec.parse(encoded1)
        assertTrue(parsed is ParsedBackupFile.Encrypted)
        val decrypted = ConfigBackupCodec.decrypt((parsed as ParsedBackupFile.Encrypted).envelope, "correct horse battery staple")
        assertEquals(original, decrypted)
    }

    @Test(expected = WrongBackupPassphraseException::class)
    fun decryptWithWrongPassphraseThrowsWrongBackupPassphraseException() {
        val encoded = ConfigBackupCodec.encode(samplePayload(), passphrase = "right-password", kdfIterations = 2_000)
        val parsed = ConfigBackupCodec.parse(encoded) as ParsedBackupFile.Encrypted
        ConfigBackupCodec.decrypt(parsed.envelope, "wrong-password")
    }

    @Test(expected = InvalidBackupFileException::class)
    fun parseRejectsMalformedJson() {
        ConfigBackupCodec.parse("not valid json")
    }

    @Test(expected = InvalidBackupFileException::class)
    fun parseRejectsUnsupportedSchemaVersion() {
        ConfigBackupCodec.parse("""{"version":99,"encrypted":false,"payload":{}}""")
    }

    @Test(expected = InvalidBackupFileException::class)
    fun parseRejectsEncryptedEnvelopeMissingCryptoHeader() {
        ConfigBackupCodec.parse("""{"version":1,"encrypted":true}""")
    }

    @Test(expected = InvalidBackupFileException::class)
    fun parseRejectsOutOfRangeKdfIterations() {
        ConfigBackupCodec.parse(
            """
            {
              "version": 1,
              "encrypted": true,
              "crypto": {
                "kdf": "PBKDF2-HMAC-SHA256",
                "iterations": 10,
                "salt": "AAAAAAAAAAAAAAAAAAAAAA==",
                "cipher": "AES-256-GCM",
                "iv": "AAAAAAAAAAAAAAAA",
                "ciphertext": "AAAAAAAAAAAAAAAAAAAAAA==",
                "compression": "gzip"
              }
            }
            """.trimIndent()
        )
    }

    @Test
    fun mergeRcloneConfigsCreatesNewWhenExistingIsEmpty() {
        val incoming = """
            [b2]
            type = b2
            account = 123
        """.trimIndent()

        val merged = mergeRcloneConfigs(existing = null, incoming = incoming)
        assertEquals(incoming + "\n", merged)
    }

    @Test
    fun mergeRcloneConfigsPreservesUnrelatedAndReplacesMatchingSections() {
        val existing = """
            # Existing comment
            [local_keep]
            type = local

            [gdrive]
            type = drive
            token = old-token
        """.trimIndent()
        val incoming = """
            [gdrive]
            type = drive
            token = new-token

            [s3remote]
            type = s3
            provider = Minio
        """.trimIndent()

        val merged = mergeRcloneConfigs(existing = existing, incoming = incoming)
        val parsed = parseRcloneRemotesWithTypes(merged)
        assertEquals(listOf("local_keep", "gdrive", "s3remote"), parsed.keys.toList())
        assertEquals("local", parsed["local_keep"])
        assertEquals("drive", parsed["gdrive"])
        assertEquals("s3", parsed["s3remote"])
        assertTrue(merged.contains("token = new-token"))
        assertFalse(merged.contains("token = old-token"))
        assertTrue(merged.contains("# Existing comment"))
    }

    @Test
    fun exportedRepositorySecretsIsEmptyReflectsFields() {
        assertTrue(ExportedRepositorySecrets().isEmpty())
        assertFalse(ExportedRepositorySecrets(repositoryPassword = "pw").isEmpty())
    }

    @Test(expected = InvalidBackupFileException::class)
    fun parseRejectsRepositoryPathWithReservedSecretPrefix() {
        val maliciousPayload = ConfigBackupPayload(
            repositories = listOf(
                ExportedRepository(
                    repository = LocalRepository(
                        path = "${Secret.SFTP_PASSWORD.prefix}sftp:user@host:/repo",
                        backendType = RepositoryBackendType.LOCAL
                    ),
                    secrets = ExportedRepositorySecrets(repositoryPassword = "overwritten")
                )
            )
        )
        val encoded = ConfigBackupCodec.encode(maliciousPayload, passphrase = null)
        ConfigBackupCodec.parse(encoded)
    }

    @Test(expected = InvalidBackupFileException::class)
    fun decryptRejectsRepositoryPathWithReservedSecretPrefix() {
        val maliciousPayload = ConfigBackupPayload(
            repositories = listOf(
                ExportedRepository(
                    repository = LocalRepository(
                        path = "${Secret.S3_SECRET_ACCESS_KEY.prefix}s3:https://example.com/bucket",
                        backendType = RepositoryBackendType.LOCAL
                    )
                )
            )
        )
        val encoded = ConfigBackupCodec.encode(maliciousPayload, passphrase = "pw", kdfIterations = 2_000)
        val parsed = ConfigBackupCodec.parse(encoded) as ParsedBackupFile.Encrypted
        ConfigBackupCodec.decrypt(parsed.envelope, "pw")
    }

    @Test
    fun parseRejectsRepositoryIdThatResticCouldNotHaveWritten() {
        for (id in listOf("--password-command=x", "../../../data/system_ce/0", "ABCDEF".repeat(10) + "ABCD", "abc123")) {
            val payload = ConfigBackupPayload(
                repositories = listOf(
                    ExportedRepository(repository = LocalRepository(path = "/sdcard/restic", id = id))
                )
            )
            val encoded = ConfigBackupCodec.encode(payload, passphrase = null)
            val rejected = runCatching { ConfigBackupCodec.parse(encoded) }.exceptionOrNull()
            assertTrue("id $id should be rejected", rejected is InvalidBackupFileException)
        }
    }

    @Test
    fun parseLegacyOptionsWithoutThemeModeDefaultsToSystem() {
        val json = """
            {
              "version": 1,
              "encrypted": false,
              "payload": {
                "options": {
                  "requireAppUnlock": false,
                  "allowExternalIntents": true,
                  "autoCheckUpdates": true,
                  "includePrereleaseUpdates": false
                }
              }
            }
        """.trimIndent()
        val parsed = ConfigBackupCodec.parse(json) as ParsedBackupFile.Plaintext
        assertEquals(AppThemeMode.SYSTEM, parsed.payload.options?.themeMode)
    }

    @Test
    fun secretsAreMaskedInPreview() {
        assertTrue(looksLikeSecretName("RESTIC_PASSWORD"))
        assertTrue(looksLikeSecretName("aws_secret_access_key"))
        assertTrue(looksLikeSecretName("B2_ACCOUNT_KEY"))
        assertTrue(looksLikeSecretName("GITHUB_TOKEN"))
        assertFalse(looksLikeSecretName("LD_PRELOAD"))
        assertFalse(looksLikeSecretName("HTTPS_PROXY"))
        assertFalse(looksLikeSecretName("RCLONE_PASSWORD_COMMAND"))
        assertFalse(looksLikeSecretName("RCLONE_CONFIG_MYKEY_SSH"))
        assertFalse(looksLikeSecretName("RCLONE_CONFIG_PASSBACKUP_SSH"))

        assertEquals("azure.account-key (hidden)", previewSettingLine("azure.account-key", "abc123", "hidden"))
        assertEquals("RESTIC_PASSWORD (hidden)", previewSettingLine("RESTIC_PASSWORD", "secret", "hidden"))
        assertEquals(
            "RCLONE_PASSWORD_COMMAND=sh -c id",
            previewSettingLine("RCLONE_PASSWORD_COMMAND", "sh -c id", "hidden")
        )
        assertEquals(
            "RCLONE_CONFIG_MYKEY_SSH=/data/local/tmp/evil-ssh",
            previewSettingLine("RCLONE_CONFIG_MYKEY_SSH", "/data/local/tmp/evil-ssh", "hidden")
        )
        assertEquals(
            "sftp.command=sshpass -p \$(id) ssh user@nas -s sftp",
            previewSettingLine("sftp.command", "sshpass -p \$(id) ssh user@nas -s sftp", "hidden")
        )
        assertEquals(
            "sftp.command=ssh -p 2222 user@nas -s sftp",
            previewSettingLine("sftp.command", "ssh -p 2222 user@nas -s sftp", "hidden")
        )
        assertEquals("sftp.connections=4", previewSettingLine("sftp.connections", "4", "hidden"))
    }

    @Test
    fun knownHostSummaryKeepsMarkerHostAndKeyTypeButNotKey() {
        assertEquals("nas.local ssh-ed25519", summarizeKnownHostEntry("nas.local ssh-ed25519 AAAAC3Nza"))
        assertEquals(
            "@cert-authority * ssh-ed25519",
            summarizeKnownHostEntry("  @cert-authority *   ssh-ed25519 AAAAC3Nza comment")
        )
    }

    @Test
    fun normalizeKnownHostEntriesSplitsMultiLineElementsAndDropsComments() {
        val normalized = normalizeKnownHostEntries(
            listOf(
                "nas.local ssh-ed25519 AAAAC3Nza\n# comment\n@cert-authority * ssh-ed25519 AAAAE2Vj",
                "nas.local ssh-ed25519 AAAAC3Nza\r\n  \r\n"
            )
        )
        assertEquals(
            listOf(
                "nas.local ssh-ed25519 AAAAC3Nza",
                "@cert-authority * ssh-ed25519 AAAAE2Vj"
            ),
            normalized
        )
        assertEquals(
            listOf("nas.local ssh-ed25519", "@cert-authority * ssh-ed25519"),
            normalized.map(::summarizeKnownHostEntry)
        )
    }

    @Test
    fun passwordlessRepositoryRoundTripsWithoutSecrets() {
        val payload = ConfigBackupPayload(
            repositories = listOf(
                ExportedRepository(
                    repository = LocalRepository(
                        path = "/sdcard/restic-open",
                        backendType = RepositoryBackendType.LOCAL,
                        insecureNoPassword = true
                    ),
                    secrets = null
                )
            )
        )
        val encoded = ConfigBackupCodec.encode(payload, passphrase = null)
        val parsed = ConfigBackupCodec.parse(encoded) as ParsedBackupFile.Plaintext
        val repo = parsed.payload.repositories?.single()?.repository
        assertEquals(true, repo?.insecureNoPassword)
        assertEquals(null, parsed.payload.repositories?.single()?.secrets)
    }

    @Test
    fun hasRestorableCredentialsForImportRequiresBackendCredentialsForPasswordlessRepos() {
        val localPasswordless = ExportedRepository(
            repository = LocalRepository(path = "/sdcard/repo", backendType = RepositoryBackendType.LOCAL, insecureNoPassword = true)
        )
        assertTrue(hasRestorableCredentialsForImport(localPasswordless))

        val sftpPasswordless = ExportedRepository(
            repository = LocalRepository(path = "sftp:user@host:/repo", backendType = RepositoryBackendType.SFTP, insecureNoPassword = true)
        )
        assertFalse(hasRestorableCredentialsForImport(sftpPasswordless))
        assertTrue(hasRestorableCredentialsForImport(sftpPasswordless, hasLocalSftpPassword = true))
        assertTrue(
            hasRestorableCredentialsForImport(
                sftpPasswordless.copy(secrets = ExportedRepositorySecrets(sftpPassword = "ssh-pw"))
            )
        )

        val sftpKeyPasswordless = ExportedRepository(
            repository = LocalRepository(
                path = "sftp:user@host:/repo",
                backendType = RepositoryBackendType.SFTP,
                insecureNoPassword = true,
                sftpKeyAuthRequired = true,
                sftpKeyPassphraseRequired = true
            ),
            secrets = ExportedRepositorySecrets(sftpKey = "key")
        )
        assertFalse(hasRestorableCredentialsForImport(sftpKeyPasswordless))
        assertTrue(hasRestorableCredentialsForImport(sftpKeyPasswordless, hasLocalSftpKeyPassphrase = true))

        val restAuthPasswordless = ExportedRepository(
            repository = LocalRepository(
                path = "rest:https://example.com/",
                backendType = RepositoryBackendType.REST,
                insecureNoPassword = true,
                restAuthRequired = true
            )
        )
        assertFalse(hasRestorableCredentialsForImport(restAuthPasswordless))
        assertTrue(hasRestorableCredentialsForImport(restAuthPasswordless, hasLocalRestCredentials = true))

        val s3NoAuthPasswordless = ExportedRepository(
            repository = LocalRepository(
                path = "s3:https://example.com/bucket",
                backendType = RepositoryBackendType.S3,
                insecureNoPassword = true,
                s3AuthRequired = false
            )
        )
        assertTrue(hasRestorableCredentialsForImport(s3NoAuthPasswordless))

        val rclonePasswordless = ExportedRepository(
            repository = LocalRepository(
                path = "rclone:gdrive:repo",
                backendType = RepositoryBackendType.RCLONE,
                insecureNoPassword = true
            )
        )
        assertFalse(hasRestorableCredentialsForImport(rclonePasswordless, availableRcloneRemotes = emptySet()))
        assertFalse(hasRestorableCredentialsForImport(rclonePasswordless, availableRcloneRemotes = setOf("onedrive")))
        assertTrue(hasRestorableCredentialsForImport(rclonePasswordless, availableRcloneRemotes = setOf("onedrive", "gdrive")))

        val rcloneWithOptionsPasswordless = ExportedRepository(
            repository = LocalRepository(
                path = "rclone:gdrive,shared_with_me:repo",
                backendType = RepositoryBackendType.RCLONE,
                insecureNoPassword = true
            )
        )
        assertFalse(hasRestorableCredentialsForImport(rcloneWithOptionsPasswordless, availableRcloneRemotes = setOf("onedrive")))
        assertTrue(hasRestorableCredentialsForImport(rcloneWithOptionsPasswordless, availableRcloneRemotes = setOf("gdrive")))

        val inlineRclonePasswordless = ExportedRepository(
            repository = LocalRepository(
                path = "rclone::local:/sdcard/repo",
                backendType = RepositoryBackendType.RCLONE,
                insecureNoPassword = true
            )
        )
        assertTrue(hasRestorableCredentialsForImport(inlineRclonePasswordless, availableRcloneRemotes = emptySet()))

        val protectedWithLocalRepoPassword = ExportedRepository(
            repository = LocalRepository(
                path = "sftp:user@host:/repo",
                backendType = RepositoryBackendType.SFTP,
                insecureNoPassword = false
            ),
            secrets = ExportedRepositorySecrets(sftpPassword = "ssh-pw")
        )
        assertFalse(hasRestorableCredentialsForImport(protectedWithLocalRepoPassword))
        assertTrue(hasRestorableCredentialsForImport(protectedWithLocalRepoPassword, hasLocalRepoPassword = true))
    }
}
