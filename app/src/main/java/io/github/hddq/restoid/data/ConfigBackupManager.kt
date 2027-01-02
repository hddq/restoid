package io.github.hddq.restoid.data

import android.content.Context
import androidx.biometric.BiometricManager
import io.github.hddq.restoid.updater.AppUpdateManager
import io.github.hddq.restoid.util.LenientJson
import io.github.hddq.restoid.util.PrettyEncodeDefaultsJson
import io.github.hddq.restoid.util.isValidResticRepositoryId
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class ConfigBackupEnvelope(
    val version: Int = ConfigBackupCodec.CURRENT_SCHEMA_VERSION,
    val encrypted: Boolean,
    val payload: ConfigBackupPayload? = null,
    val crypto: EncryptedBackupPayload? = null
)

@Serializable
data class EncryptedBackupPayload(
    val kdf: String = ConfigBackupCodec.KDF_ALGORITHM_ID,
    val iterations: Int,
    val salt: String,
    val cipher: String = ConfigBackupCodec.CIPHER_ALGORITHM_ID,
    val iv: String,
    val ciphertext: String,
    val compression: String = ConfigBackupCodec.COMPRESSION_GZIP
)

@Serializable
data class ConfigBackupPayload(
    val repositories: List<ExportedRepository>? = null,
    val selectedRepositoryKey: String? = null,
    val knownHosts: List<String>? = null,
    val rcloneConfig: String? = null,
    val options: ExportedOptions? = null
)

@Serializable
data class ExportedRepository(
    val repository: LocalRepository,
    val secrets: ExportedRepositorySecrets? = null
)

@Serializable
data class ExportedRepositorySecrets(
    val repositoryPassword: String? = null,
    val sftpPassword: String? = null,
    val sftpKey: String? = null,
    val sftpKeyPassphrase: String? = null,
    val restUsername: String? = null,
    val restPassword: String? = null,
    val s3AccessKeyId: String? = null,
    val s3SecretAccessKey: String? = null
) {
    fun isEmpty(): Boolean =
        repositoryPassword == null &&
            sftpPassword == null &&
            sftpKey == null &&
            sftpKeyPassphrase == null &&
            restUsername == null &&
            restPassword == null &&
            s3AccessKeyId == null &&
            s3SecretAccessKey == null
}

@Serializable
data class ExportedOptions(
    val requireAppUnlock: Boolean,
    val allowExternalIntents: Boolean,
    val customDeviceHostname: String? = null,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val autoCheckUpdates: Boolean,
    val includePrereleaseUpdates: Boolean
)

data class ConfigExportSelection(
    val includeRepositories: Boolean = true,
    val includeSecrets: Boolean = true,
    val includeRcloneConfig: Boolean = true,
    val includeOptions: Boolean = true
) {
    val hasAnySelection: Boolean
        get() = includeRepositories || includeRcloneConfig || includeOptions
}

data class ConfigImportSelection(
    val importRepositories: Boolean,
    val importRcloneConfig: Boolean,
    val importOptions: Boolean
) {
    val hasAnySelection: Boolean
        get() = importRepositories || importRcloneConfig || importOptions
}

data class ConfigImportPreview(
    val payload: ConfigBackupPayload,
    val repositoryCount: Int,
    val secretRepositoryCount: Int,
    val restorableRepositoryCount: Int = secretRepositoryCount,
    val restorableRepositoryCountWithoutIncomingRclone: Int = restorableRepositoryCount,
    val conflictingRepositoryCount: Int,
    val rcloneRemoteNames: List<String>,
    val conflictingRcloneRemoteCount: Int,
    val newKnownHostSummaries: List<String>,
    val hasRcloneConfig: Boolean,
    val hasOptions: Boolean
) {
    fun restorableRepositoryCount(importRcloneConfig: Boolean): Int =
        if (importRcloneConfig && hasRcloneConfig) restorableRepositoryCount
        else restorableRepositoryCountWithoutIncomingRclone

    fun hasRestorableRepositories(importRcloneConfig: Boolean): Boolean =
        restorableRepositoryCount(importRcloneConfig) > 0
}

data class ConfigImportSummary(
    val importedRepositories: Int,
    val importedRcloneConfig: Boolean,
    val importedOptions: Boolean
)

sealed interface ParsedBackupFile {
    data class Plaintext(val payload: ConfigBackupPayload) : ParsedBackupFile
    data class Encrypted(val envelope: ConfigBackupEnvelope) : ParsedBackupFile
}

class WrongBackupPassphraseException : Exception("Wrong passphrase")
class InvalidBackupFileException(message: String, cause: Throwable? = null) : Exception(message, cause)

object ConfigBackupCodec {
    const val CURRENT_SCHEMA_VERSION = 1
    const val KDF_ALGORITHM_ID = "PBKDF2-HMAC-SHA256"
    const val CIPHER_ALGORITHM_ID = "AES-256-GCM"
    const val COMPRESSION_GZIP = "gzip"
    const val DEFAULT_KDF_ITERATIONS = 600_000

    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val MIN_KDF_ITERATIONS = 1_000
    private const val MAX_KDF_ITERATIONS = 5_000_000
    private const val MAX_DECOMPRESSED_BYTES = 16 * 1024 * 1024

    private val secureRandom = SecureRandom()

    fun encode(
        payload: ConfigBackupPayload,
        passphrase: String?,
        kdfIterations: Int = DEFAULT_KDF_ITERATIONS
    ): String {
        val envelope = if (passphrase.isNullOrEmpty()) {
            ConfigBackupEnvelope(
                version = CURRENT_SCHEMA_VERSION,
                encrypted = false,
                payload = payload
            )
        } else {
            val plaintextBytes = LenientJson.encodeToString(payload).toByteArray(Charsets.UTF_8)
            val compressedBytes = gzipCompress(plaintextBytes)

            val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
            val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
            val secretKey = deriveAesKey(passphrase, salt, kdfIterations)

            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val ciphertext = cipher.doFinal(compressedBytes)

            val encoder = Base64.getEncoder()
            ConfigBackupEnvelope(
                version = CURRENT_SCHEMA_VERSION,
                encrypted = true,
                crypto = EncryptedBackupPayload(
                    kdf = KDF_ALGORITHM_ID,
                    iterations = kdfIterations,
                    salt = encoder.encodeToString(salt),
                    cipher = CIPHER_ALGORITHM_ID,
                    iv = encoder.encodeToString(iv),
                    ciphertext = encoder.encodeToString(ciphertext),
                    compression = COMPRESSION_GZIP
                )
            )
        }
        return PrettyEncodeDefaultsJson.encodeToString(envelope)
    }

    fun parse(rawJson: String): ParsedBackupFile {
        val envelope = try {
            LenientJson.decodeFromString<ConfigBackupEnvelope>(rawJson)
        } catch (e: Exception) {
            throw InvalidBackupFileException("Unable to parse configuration backup file", e)
        }

        if (envelope.version != CURRENT_SCHEMA_VERSION) {
            throw InvalidBackupFileException("Unsupported configuration backup version: ${envelope.version}")
        }

        return if (envelope.encrypted) {
            val crypto = envelope.crypto
                ?: throw InvalidBackupFileException("Missing encryption metadata")
            validateCryptoHeader(crypto)
            ParsedBackupFile.Encrypted(envelope)
        } else {
            val payload = envelope.payload
                ?: throw InvalidBackupFileException("Missing backup payload")
            validatePayload(payload)
            ParsedBackupFile.Plaintext(payload)
        }
    }

    fun decrypt(envelope: ConfigBackupEnvelope, passphrase: String): ConfigBackupPayload {
        if (!envelope.encrypted) {
            val payload = envelope.payload ?: throw InvalidBackupFileException("Missing backup payload")
            validatePayload(payload)
            return payload
        }
        val crypto = envelope.crypto ?: throw InvalidBackupFileException("Missing encryption metadata")
        validateCryptoHeader(crypto)

        val decoder = Base64.getDecoder()
        val salt = decodeBase64Strict(decoder, crypto.salt, "salt")
        val iv = decodeBase64Strict(decoder, crypto.iv, "iv")
        val ciphertext = decodeBase64Strict(decoder, crypto.ciphertext, "ciphertext")
        if (salt.isEmpty() || iv.size != IV_BYTES || ciphertext.size < GCM_TAG_BITS / 8) {
            throw InvalidBackupFileException("Malformed encrypted backup parameters")
        }

        val secretKey = deriveAesKey(passphrase, salt, crypto.iterations)
        val decryptedBytes = try {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ciphertext)
        } catch (_: AEADBadTagException) {
            throw WrongBackupPassphraseException()
        } catch (e: Exception) {
            throw InvalidBackupFileException("Failed to decrypt backup", e)
        }

        val jsonBytes = if (crypto.compression == COMPRESSION_GZIP) {
            gzipDecompress(decryptedBytes)
        } else {
            decryptedBytes
        }

        val payload = try {
            LenientJson.decodeFromString<ConfigBackupPayload>(String(jsonBytes, Charsets.UTF_8))
        } catch (e: Exception) {
            throw InvalidBackupFileException("Decrypted backup payload is invalid", e)
        }
        validatePayload(payload)
        return payload
    }

    internal fun validateRepositoryPath(path: String) {
        if (path.isBlank() || hasReservedSecretPrefix(path)) {
            throw InvalidBackupFileException("Invalid repository path in backup")
        }
    }

    internal fun validateRepositoryId(id: String?) {
        if (id != null && !isValidResticRepositoryId(id)) {
            throw InvalidBackupFileException("Invalid repository id in backup")
        }
    }

    internal fun hasReservedSecretPrefix(path: String): Boolean =
        Secret.entries.any { it.prefix.isNotEmpty() && path.startsWith(it.prefix) }

    private fun validatePayload(payload: ConfigBackupPayload) {
        payload.repositories?.forEach { entry ->
            validateRepositoryPath(entry.repository.path)
            validateRepositoryId(entry.repository.id)
        }
    }

    private fun validateCryptoHeader(crypto: EncryptedBackupPayload) {
        if (crypto.kdf != KDF_ALGORITHM_ID) {
            throw InvalidBackupFileException("Unsupported KDF: ${crypto.kdf}")
        }
        if (crypto.cipher != CIPHER_ALGORITHM_ID) {
            throw InvalidBackupFileException("Unsupported cipher: ${crypto.cipher}")
        }
        if (crypto.compression != COMPRESSION_GZIP && crypto.compression != "none") {
            throw InvalidBackupFileException("Unsupported compression: ${crypto.compression}")
        }
        if (crypto.iterations !in MIN_KDF_ITERATIONS..MAX_KDF_ITERATIONS) {
            throw InvalidBackupFileException("Invalid KDF iterations: ${crypto.iterations}")
        }
    }

    private fun decodeBase64Strict(decoder: Base64.Decoder, value: String, field: String): ByteArray {
        return try {
            decoder.decode(value)
        } catch (e: IllegalArgumentException) {
            throw InvalidBackupFileException("Invalid Base64 for $field", e)
        }
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val chars = passphrase.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
            val keyBytes = factory.generateSecret(spec).encoded
            SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    private fun gzipCompress(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(data) }
        return out.toByteArray()
    }

    private fun gzipDecompress(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        try {
            GZIPInputStream(ByteArrayInputStream(data)).use { gzip ->
                while (true) {
                    val read = gzip.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > MAX_DECOMPRESSED_BYTES) {
                        throw InvalidBackupFileException("Backup payload exceeds maximum size")
                    }
                    out.write(buffer, 0, read)
                }
            }
        } catch (e: InvalidBackupFileException) {
            throw e
        } catch (e: Exception) {
            throw InvalidBackupFileException("Failed to decompress backup payload", e)
        }
        return out.toByteArray()
    }
}

class ConfigBackupManager(
    private val context: Context,
    private val repositoriesRepository: RepositoriesRepository,
    private val preferencesRepository: PreferencesRepository,
    private val appUpdateManager: AppUpdateManager? = null
) {
    fun buildExportJson(
        selection: ConfigExportSelection,
        passphrase: String?
    ): String {
        val payload = buildPayload(selection)
        return ConfigBackupCodec.encode(payload, passphrase)
    }

    fun buildPayload(selection: ConfigExportSelection): ConfigBackupPayload {
        val exportedRepos = if (selection.includeRepositories) {
            repositoriesRepository.readAllStoredRepositories().map { repo ->
                val key = repositoriesRepository.repositoryKey(repo)
                val sanitizedRepo = if (selection.includeSecrets) {
                    repo
                } else {
                    repo.copy(environmentVariables = emptyMap())
                }
                val secrets = if (selection.includeSecrets) {
                    ExportedRepositorySecrets(
                        repositoryPassword = repositoriesRepository.readSecretForExport(Secret.REPOSITORY_PASSWORD, key),
                        sftpPassword = repositoriesRepository.readSecretForExport(Secret.SFTP_PASSWORD, key),
                        sftpKey = repositoriesRepository.readSecretForExport(Secret.SFTP_KEY, key),
                        sftpKeyPassphrase = repositoriesRepository.readSecretForExport(Secret.SFTP_KEY_PASSPHRASE, key),
                        restUsername = repositoriesRepository.readSecretForExport(Secret.REST_USERNAME, key),
                        restPassword = repositoriesRepository.readSecretForExport(Secret.REST_PASSWORD, key),
                        s3AccessKeyId = repositoriesRepository.readSecretForExport(Secret.S3_ACCESS_KEY_ID, key),
                        s3SecretAccessKey = repositoriesRepository.readSecretForExport(Secret.S3_SECRET_ACCESS_KEY, key)
                    ).takeUnless { it.isEmpty() }
                } else {
                    null
                }
                ExportedRepository(repository = sanitizedRepo, secrets = secrets)
            }
        } else {
            null
        }

        val knownHosts = if (selection.includeRepositories) {
            repositoriesRepository.readKnownHostEntries().getOrThrow().takeIf { it.isNotEmpty() }
        } else {
            null
        }

        val rcloneConfig = if (selection.includeRcloneConfig) {
            repositoriesRepository.readRcloneConfigContent().getOrThrow()?.takeIf { it.isNotBlank() }
        } else {
            null
        }

        val options = if (selection.includeOptions) {
            ExportedOptions(
                requireAppUnlock = preferencesRepository.loadRequireAppUnlock(),
                allowExternalIntents = preferencesRepository.loadAllowExternalIntents(),
                customDeviceHostname = preferencesRepository.getCustomDeviceHostname(),
                themeMode = preferencesRepository.loadThemeMode(),
                autoCheckUpdates = preferencesRepository.loadAutoCheckUpdates(),
                includePrereleaseUpdates = preferencesRepository.loadIncludePrereleaseUpdates()
            )
        } else {
            null
        }

        return ConfigBackupPayload(
            repositories = exportedRepos,
            selectedRepositoryKey = if (selection.includeRepositories) {
                repositoriesRepository.getSelectedRepositoryKey()
            } else {
                null
            },
            knownHosts = knownHosts,
            rcloneConfig = rcloneConfig,
            options = options
        )
    }

    fun inspectPreview(payload: ConfigBackupPayload): ConfigImportPreview {
        val existingRepoKeys = repositoriesRepository.readAllStoredRepositories()
            .mapTo(mutableSetOf()) { repositoriesRepository.repositoryKey(it) }
        val repos = payload.repositories.orEmpty()
        val conflictingRepos = repos.count { repositoriesRepository.repositoryKey(it.repository) in existingRepoKeys }
        val reposWithSecrets = repos.count { it.secrets != null && !it.secrets.isEmpty() }
        val incomingRclone = payload.rcloneConfig?.takeIf { it.isNotBlank() }
        val incomingRemotes = incomingRclone?.let(::parseRcloneRemotesWithTypes).orEmpty()
        val existingRemotes = repositoriesRepository.readRcloneRemotesWithTypes().keys
        val conflictingRemotes = incomingRemotes.keys.count { it in existingRemotes }
        val existingHosts = repositoriesRepository.readKnownHostEntries().getOrDefault(emptyList()).toSet()
        val newKnownHosts = normalizeKnownHostEntries(payload.knownHosts.orEmpty())
            .filter { it !in existingHosts }
        val combinedRcloneRemotes = existingRemotes + incomingRemotes.keys
        val restorableReposWithIncomingRclone = repos.count { entry ->
            hasRestorableCredentials(entry, combinedRcloneRemotes)
        }
        val restorableReposWithoutIncomingRclone = repos.count { entry ->
            hasRestorableCredentials(entry, existingRemotes)
        }

        return ConfigImportPreview(
            payload = payload,
            repositoryCount = repos.size,
            secretRepositoryCount = reposWithSecrets,
            restorableRepositoryCount = restorableReposWithIncomingRclone,
            restorableRepositoryCountWithoutIncomingRclone = restorableReposWithoutIncomingRclone,
            conflictingRepositoryCount = conflictingRepos,
            rcloneRemoteNames = incomingRemotes.keys.toList(),
            conflictingRcloneRemoteCount = conflictingRemotes,
            newKnownHostSummaries = newKnownHosts.map(::summarizeKnownHostEntry),
            hasRcloneConfig = incomingRclone != null,
            hasOptions = payload.options != null
        )
    }

    private fun hasRestorableCredentials(
        entry: ExportedRepository,
        availableRcloneRemotes: Set<String>
    ): Boolean {
        val repo = entry.repository
        val key = repositoriesRepository.repositoryKey(repo)
        return hasRestorableCredentialsForImport(
            entry = entry,
            hasLocalRepoPassword = repositoriesRepository.hasRepositoryPasswordSecret(key),
            hasLocalSftpPassword = repositoriesRepository.hasSftpPassword(key),
            hasLocalSftpKey = repositoriesRepository.hasSftpKey(key),
            hasLocalSftpKeyPassphrase = repositoriesRepository.hasSftpKeyPassphrase(key),
            hasLocalRestCredentials = repositoriesRepository.hasRestCredentials(key),
            hasLocalS3Credentials = repositoriesRepository.hasS3Credentials(key),
            availableRcloneRemotes = availableRcloneRemotes
        )
    }

    fun applyImport(
        payload: ConfigBackupPayload,
        selection: ConfigImportSelection
    ): ConfigImportSummary {
        val reposToImport = if (selection.importRepositories) payload.repositories.orEmpty() else emptyList()
        for (entry in reposToImport) {
            ConfigBackupCodec.validateRepositoryPath(repositoriesRepository.repositoryKey(entry.repository))
        }
        val mergedRclone = if (selection.importRcloneConfig) {
            payload.rcloneConfig?.takeIf { it.isNotBlank() }?.let { incomingRclone ->
                val existingRclone = repositoriesRepository.readRcloneConfigContent().getOrThrow()
                mergeRcloneConfigs(existing = existingRclone, incoming = incomingRclone)
            }
        } else {
            null
        }

        var importedReposCount = 0
        if (selection.importRepositories) {
            val knownHosts = normalizeKnownHostEntries(payload.knownHosts.orEmpty())
            if (knownHosts.isNotEmpty()) {
                repositoriesRepository.trustSftpServer(knownHosts).getOrThrow()
            }
            if (reposToImport.isNotEmpty()) {
                repositoriesRepository.importRepositories(
                    entries = reposToImport,
                    preferredSelectedKey = payload.selectedRepositoryKey
                )
                importedReposCount = reposToImport.size
            }
        }

        var importedRclone = false
        if (mergedRclone != null) {
            repositoriesRepository.saveRcloneConfig(mergedRclone).getOrThrow()
            importedRclone = true
        }

        var importedOptions = false
        if (selection.importOptions && payload.options != null) {
            val opts = payload.options
            val canAuthenticate = BiometricManager.from(context).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            ) == BiometricManager.BIOMETRIC_SUCCESS
            preferencesRepository.saveRequireAppUnlock(opts.requireAppUnlock && canAuthenticate)
            preferencesRepository.saveAllowExternalIntents(opts.allowExternalIntents)
            preferencesRepository.saveDeviceHostname(opts.customDeviceHostname)
            preferencesRepository.saveThemeMode(opts.themeMode)
            if (appUpdateManager != null && appUpdateManager.isSupported) {
                appUpdateManager.setAutoCheckEnabled(opts.autoCheckUpdates)
                appUpdateManager.setIncludePrereleases(opts.includePrereleaseUpdates)
            } else {
                preferencesRepository.saveAutoCheckUpdates(opts.autoCheckUpdates)
                preferencesRepository.saveIncludePrereleaseUpdates(opts.includePrereleaseUpdates)
            }
            importedOptions = true
        }

        return ConfigImportSummary(
            importedRepositories = importedReposCount,
            importedRcloneConfig = importedRclone,
            importedOptions = importedOptions
        )
    }
}

private val secretNameMarkers = listOf("PASS", "TOKEN", "KEY", "SECRET")
private val commandNameSuffixes = listOf("_COMMAND", ".COMMAND", "_CMD", ".CMD", "_SSH", "_PROGRAM", ".PROGRAM")

/** True when an environment variable or restic option name suggests a credential rather than an executable command. */
internal fun looksLikeSecretName(name: String): Boolean {
    val upper = name.uppercase()
    if (commandNameSuffixes.any { upper.endsWith(it) }) return false
    return secretNameMarkers.any { it in upper }
}

/**
 * Formats an imported option or environment variable for the import preview: secret-looking names show only
 * [hiddenLabel]; other values are shown verbatim so untrusted backup files cannot disguise command content.
 */
internal fun previewSettingLine(name: String, value: String, hiddenLabel: String): String =
    if (looksLikeSecretName(name)) "$name ($hiddenLabel)" else "$name=$value"

/** Splits raw known_hosts strings into trimmed, non-blank, non-comment physical lines. */
internal fun normalizeKnownHostEntries(entries: List<String>): List<String> =
    entries.asSequence()
        .flatMap { it.lineSequence() }
        .map { it.trim() }
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .distinct()
        .toList()

/** Returns a known_hosts line's marker (if any), host pattern and key type, without the key itself. */
internal fun summarizeKnownHostEntry(entry: String): String {
    val parts = entry.trim().split(Regex("\\s+"))
    return parts.take(if (parts.first().startsWith("@")) 3 else 2).joinToString(" ")
}

internal fun hasRestorableCredentialsForImport(
    entry: ExportedRepository,
    hasLocalRepoPassword: Boolean = false,
    hasLocalSftpPassword: Boolean = false,
    hasLocalSftpKey: Boolean = false,
    hasLocalSftpKeyPassphrase: Boolean = false,
    hasLocalRestCredentials: Boolean = false,
    hasLocalS3Credentials: Boolean = false,
    availableRcloneRemotes: Set<String> = emptySet()
): Boolean {
    val repo = entry.repository
    val secrets = entry.secrets
    val hasRepoPassword = repo.insecureNoPassword ||
        !secrets?.repositoryPassword.isNullOrBlank() ||
        hasLocalRepoPassword
    if (!hasRepoPassword) return false

    return when (repo.backendType) {
        RepositoryBackendType.LOCAL -> true
        RepositoryBackendType.RCLONE -> extractRcloneRemoteName(repo.path)?.let { it in availableRcloneRemotes } ?: true
        RepositoryBackendType.SFTP -> if (repo.sftpKeyAuthRequired) {
            (!secrets?.sftpKey.isNullOrBlank() || hasLocalSftpKey) &&
                (!repo.sftpKeyPassphraseRequired || !secrets?.sftpKeyPassphrase.isNullOrBlank() || hasLocalSftpKeyPassphrase)
        } else {
            !secrets?.sftpPassword.isNullOrBlank() || hasLocalSftpPassword
        }
        RepositoryBackendType.REST -> !repo.restAuthRequired ||
            (!secrets?.restUsername.isNullOrBlank() && !secrets.restPassword.isNullOrBlank()) ||
            hasLocalRestCredentials
        RepositoryBackendType.S3 -> !repo.s3AuthRequired ||
            (!secrets?.s3AccessKeyId.isNullOrBlank() && !secrets.s3SecretAccessKey.isNullOrBlank()) ||
            hasLocalS3Credentials
    }
}

/**
 * Merges INI sections from [incoming] into [existing] by `[section]` name.
 * Matching sections are replaced with [incoming]'s definition; unrelated sections in [existing] are preserved.
 */
internal fun mergeRcloneConfigs(existing: String?, incoming: String): String {
    if (existing.isNullOrBlank()) {
        return incoming.trim() + "\n"
    }
    val existingParsed = parseIniSections(existing)
    val incomingParsed = parseIniSections(incoming)
    if (incomingParsed.sections.isEmpty()) {
        return existing.trimEnd() + "\n"
    }

    val mergedSections = linkedMapOf<String, List<String>>()
    mergedSections.putAll(existingParsed.sections)
    for ((name, lines) in incomingParsed.sections) {
        mergedSections[name] = lines
    }

    val parts = mutableListOf<String>()
    val preamble = existingParsed.preamble.ifEmpty { incomingParsed.preamble }
    if (preamble.isNotEmpty()) {
        parts += preamble.joinToString("\n")
    }
    for (lines in mergedSections.values) {
        parts += lines.joinToString("\n")
    }
    return parts.joinToString("\n\n").trimEnd() + "\n"
}

private data class ParsedIni(
    val preamble: List<String>,
    val sections: LinkedHashMap<String, List<String>>
)

private fun parseIniSections(content: String): ParsedIni {
    val preamble = mutableListOf<String>()
    val sections = linkedMapOf<String, MutableList<String>>()
    var currentSection: String? = null

    for (rawLine in content.lines()) {
        val trimmed = rawLine.trim()
        if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.indexOf(']') == trimmed.lastIndex) {
            val name = trimmed.substring(1, trimmed.lastIndex).trim()
            if (name.isNotEmpty()) {
                currentSection = name
                sections[name] = mutableListOf(trimmed)
                continue
            }
        }
        if (currentSection == null) {
            if (trimmed.isNotEmpty()) preamble += rawLine
        } else {
            sections.getValue(currentSection) += rawLine
        }
    }

    val trimmedSections = linkedMapOf<String, List<String>>()
    for ((name, lines) in sections) {
        val cleaned = lines.dropLastWhile { it.isBlank() }
        if (cleaned.isNotEmpty()) {
            trimmedSections[name] = cleaned
        }
    }
    return ParsedIni(preamble, trimmedSections)
}
