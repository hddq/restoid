package io.github.hddq.restoid.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.annotation.StringRes
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.BackupTagRules
import io.github.hddq.restoid.util.SftpRepositorySpec
import io.github.hddq.restoid.util.StorageUtils
import io.github.hddq.restoid.util.buildResticCommand
import io.github.hddq.restoid.util.chownRcloneConfigToApp
import io.github.hddq.restoid.util.isValidResticOptionName
import io.github.hddq.restoid.util.isValidResticRepositoryId
import io.github.hddq.restoid.util.resticCacheDir
import io.github.hddq.restoid.util.shellQuote
import io.github.hddq.restoid.work.isRemoteBackend
import io.github.hddq.restoid.util.LenientJson
import io.github.hddq.restoid.util.PrettyLenientJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Base64

// Represents the state of the "Add Repository" operation
sealed class AddRepositoryState {
    object Idle : AddRepositoryState()
    object Initializing : AddRepositoryState()
    data class ConfirmInitialize(val path: String) : AddRepositoryState()
    object Success : AddRepositoryState()
    data class SuccessWithMetadataWarning(val warning: String) : AddRepositoryState()
    data class Error(val message: String) : AddRepositoryState()
}

data class SftpServerTrustInfo(
    val endpoint: String,
    val fingerprints: List<String>,
    val knownHostEntries: List<String>
)

data class RestCredentials(
    val username: String,
    val password: String
)

data class S3Credentials(
    val accessKeyId: String,
    val secretAccessKey: String
)

enum class MissingCredential(@StringRes val errorRes: Int, @StringRes val summaryRes: Int) {
    PASSWORD(R.string.error_password_not_found_for_repository, R.string.summary_password_not_found),
    SFTP(R.string.error_sftp_password_not_found_for_repository, R.string.summary_sftp_password_not_found),
    REST(R.string.error_rest_credentials_not_found_for_repository, R.string.summary_rest_credentials_not_found),
    S3(R.string.error_s3_credentials_not_found_for_repository, R.string.summary_s3_credentials_not_found)
}

class RepositoriesRepository(
    private val context: Context,
    private val passwordManager: PasswordManager,
    private val binaryManager: ResticBinaryManager,
    private val operationLogRepository: OperationLogRepository? = null
) {
    private companion object {
        private const val MISSING_S3_BUCKET_ERROR = "The specified bucket does not exist"
        // Timeout for S3 repo existence check — restic retries indefinitely when bucket is missing
        private const val S3_CHECK_TIMEOUT_SECONDS = 5
        private const val SSH_KEY_PASSPHRASE_ENV = "RESTOID_SSH_KEY_PASSPHRASE"
        private const val MAX_INITIALIZATION_ERROR_LENGTH = 2000
    }

    private val prefs = context.getSharedPreferences("repositories", Context.MODE_PRIVATE)
    private val REPOS_KEY = "repositories_json_v2"
    private val SELECTED_REPO_KEY = "selected_repo_key"

    private val _repositories = MutableStateFlow<List<LocalRepository>>(emptyList())
    val repositories = _repositories.asStateFlow()

    private val _selectedRepository = MutableStateFlow<String?>(null)
    val selectedRepository = _selectedRepository.asStateFlow()

    private fun readStoredRepositories(): List<LocalRepository> {
        return prefs.getStringSet(REPOS_KEY, emptySet()).orEmpty().mapNotNull { jsonString ->
            try {
                LenientJson.decodeFromString<LocalRepository>(jsonString).let { repo ->
                    // Keep the repository but never use an id restic could not have written: its
                    // operations then fail as "id not found" until the id is read from the repo again.
                    if (repo.id != null && !isValidResticRepositoryId(repo.id)) repo.copy(id = null) else repo
                }
            } catch (_: Exception) {
                null
            }
        }.sortedBy { it.name }
    }

    fun hasAnyConfiguredRepositories(): Boolean = readStoredRepositories().isNotEmpty()

    fun loadRepositories() {
        prefs.getStringSet(REPOS_KEY, null)?.let(::stripLegacySftpArgs)?.let { migrated ->
            prefs.edit().putStringSet(REPOS_KEY, migrated).apply()
        }
        _repositories.value = readStoredRepositories()

        val selectedKey = prefs.getString(SELECTED_REPO_KEY, null)
        if (selectedKey != null && _repositories.value.any { repositoryKey(it) == selectedKey }) {
            _selectedRepository.value = selectedKey
        } else {
            _selectedRepository.value = null
            prefs.edit().remove(SELECTED_REPO_KEY).apply()
        }
    }

    fun selectRepository(key: String) {
        if (_repositories.value.none { repositoryKey(it) == key }) {
            prefs.edit().remove(SELECTED_REPO_KEY).apply()
            _selectedRepository.value = null
            return
        }

        prefs.edit().putString(SELECTED_REPO_KEY, key).apply()
        _selectedRepository.value = key
    }

    fun getRepositoryPassword(key: String): String? = passwordManager.get(Secret.REPOSITORY_PASSWORD, key)
    fun hasRepositoryPassword(key: String): Boolean = passwordManager.has(Secret.REPOSITORY_PASSWORD, key)
    fun hasStoredRepositoryPassword(key: String): Boolean = passwordManager.hasStored(Secret.REPOSITORY_PASSWORD, key)
    fun hasStoredRepositoryPasswordEntry(key: String): Boolean = passwordManager.hasStoredEntry(Secret.REPOSITORY_PASSWORD, key)
    fun saveRepositoryPasswordTemporary(key: String, password: String) = passwordManager.save(Secret.REPOSITORY_PASSWORD, key, password, persist = false)
    fun saveRepositoryPassword(key: String, password: String) = passwordManager.save(Secret.REPOSITORY_PASSWORD, key, password)
    fun forgetPassword(key: String) = passwordManager.remove(Secret.REPOSITORY_PASSWORD, key)

    fun getSftpPassword(key: String): String? = passwordManager.get(Secret.SFTP_PASSWORD, key)
    fun hasSftpPassword(key: String): Boolean = passwordManager.has(Secret.SFTP_PASSWORD, key)
    fun hasStoredSftpPassword(key: String): Boolean = passwordManager.hasStored(Secret.SFTP_PASSWORD, key)
    fun saveSftpPasswordTemporary(key: String, password: String) = passwordManager.save(Secret.SFTP_PASSWORD, key, password, persist = false)
    fun saveSftpPassword(key: String, password: String) = passwordManager.save(Secret.SFTP_PASSWORD, key, password)
    fun forgetSftpPassword(key: String) = passwordManager.remove(Secret.SFTP_PASSWORD, key)

    fun getSftpKey(key: String): String? = passwordManager.get(Secret.SFTP_KEY, key)
    fun hasSftpKey(key: String): Boolean = passwordManager.has(Secret.SFTP_KEY, key)
    fun hasStoredSftpKey(key: String): Boolean = passwordManager.hasStored(Secret.SFTP_KEY, key)
    fun saveSftpKeyTemporary(key: String, keyContent: String) = passwordManager.save(Secret.SFTP_KEY, key, keyContent, persist = false)
    fun saveSftpKey(key: String, keyContent: String) = passwordManager.save(Secret.SFTP_KEY, key, keyContent)
    fun getSftpKeyPassphrase(key: String): String? = passwordManager.get(Secret.SFTP_KEY_PASSPHRASE, key)
    fun hasSftpKeyPassphrase(key: String): Boolean = passwordManager.has(Secret.SFTP_KEY_PASSPHRASE, key)
    fun hasStoredSftpKeyPassphrase(key: String): Boolean = passwordManager.hasStored(Secret.SFTP_KEY_PASSPHRASE, key)
    fun saveSftpKeyPassphraseTemporary(key: String, passphrase: String) = passwordManager.save(Secret.SFTP_KEY_PASSPHRASE, key, passphrase, persist = false)
    fun saveSftpKeyPassphrase(key: String, passphrase: String) = passwordManager.save(Secret.SFTP_KEY_PASSPHRASE, key, passphrase)
    fun forgetSftpKey(key: String) {
        passwordManager.remove(Secret.SFTP_KEY, key)
        passwordManager.remove(Secret.SFTP_KEY_PASSPHRASE, key)
    }

    fun hasSftpCredentials(key: String): Boolean {
        val repo = getRepositoryByKey(key) ?: return false
        return if (repo.sftpKeyAuthRequired) {
            hasSftpKey(key) && (!repo.sftpKeyPassphraseRequired || hasSftpKeyPassphrase(key))
        } else {
            hasSftpPassword(key)
        }
    }

    fun hasStoredSftpCredentials(key: String): Boolean {
        val repo = getRepositoryByKey(key) ?: return false
        return if (repo.sftpKeyAuthRequired) {
            hasStoredSftpKey(key) && (!repo.sftpKeyPassphraseRequired || hasStoredSftpKeyPassphrase(key))
        } else {
            hasStoredSftpPassword(key)
        }
    }

    fun hasStoredSftpCredentialsEntry(key: String): Boolean {
        val repo = getRepositoryByKey(key) ?: return false
        return if (repo.sftpKeyAuthRequired) {
            passwordManager.hasStoredEntry(Secret.SFTP_KEY, key) &&
                (!repo.sftpKeyPassphraseRequired || passwordManager.hasStoredEntry(Secret.SFTP_KEY_PASSPHRASE, key))
        } else {
            passwordManager.hasStoredEntry(Secret.SFTP_PASSWORD, key)
        }
    }

    fun getRestUsername(key: String): String? = passwordManager.get(Secret.REST_USERNAME, key)
    fun getRestPassword(key: String): String? = passwordManager.get(Secret.REST_PASSWORD, key)

    fun getRestCredentials(key: String): RestCredentials? {
        val username = getRestUsername(key)
        val password = getRestPassword(key)
        return if (username.isNullOrBlank() || password.isNullOrBlank()) {
            null
        } else {
            RestCredentials(username = username, password = password)
        }
    }

    fun hasRestCredentials(key: String): Boolean = getRestCredentials(key) != null

    fun hasStoredRestCredentials(key: String): Boolean {
        return passwordManager.hasStored(Secret.REST_USERNAME, key) && passwordManager.hasStored(Secret.REST_PASSWORD, key)
    }

    fun hasStoredRestCredentialsEntry(key: String): Boolean {
        return passwordManager.hasStoredEntry(Secret.REST_USERNAME, key) && passwordManager.hasStoredEntry(Secret.REST_PASSWORD, key)
    }

    fun saveRestCredentialsTemporary(key: String, username: String, password: String) {
        passwordManager.save(Secret.REST_USERNAME, key, username, persist = false)
        passwordManager.save(Secret.REST_PASSWORD, key, password, persist = false)
    }

    fun saveRestCredentials(key: String, username: String, password: String) {
        passwordManager.save(Secret.REST_USERNAME, key, username)
        passwordManager.save(Secret.REST_PASSWORD, key, password)
    }

    fun forgetRestCredentials(key: String) {
        passwordManager.remove(Secret.REST_USERNAME, key)
        passwordManager.remove(Secret.REST_PASSWORD, key)
    }

    fun getS3AccessKeyId(key: String): String? = passwordManager.get(Secret.S3_ACCESS_KEY_ID, key)
    fun getS3SecretAccessKey(key: String): String? = passwordManager.get(Secret.S3_SECRET_ACCESS_KEY, key)

    fun getS3Credentials(key: String): S3Credentials? {
        val accessKeyId = getS3AccessKeyId(key)
        val secretAccessKey = getS3SecretAccessKey(key)
        return if (accessKeyId.isNullOrBlank() || secretAccessKey.isNullOrBlank()) {
            null
        } else {
            S3Credentials(accessKeyId = accessKeyId, secretAccessKey = secretAccessKey)
        }
    }

    fun hasS3Credentials(key: String): Boolean = getS3Credentials(key) != null

    fun missingCredential(key: String, repository: LocalRepository, includePassword: Boolean = true): MissingCredential? = when {
        includePassword && getRepositoryPassword(key) == null -> MissingCredential.PASSWORD
        repository.backendType == RepositoryBackendType.SFTP && !hasSftpCredentials(key) -> MissingCredential.SFTP
        repository.backendType == RepositoryBackendType.REST && repository.restAuthRequired && !hasRestCredentials(key) -> MissingCredential.REST
        repository.backendType == RepositoryBackendType.S3 && repository.s3AuthRequired && !hasS3Credentials(key) -> MissingCredential.S3
        else -> null
    }

    fun hasStoredS3Credentials(key: String): Boolean {
        return passwordManager.hasStored(Secret.S3_ACCESS_KEY_ID, key) && passwordManager.hasStored(Secret.S3_SECRET_ACCESS_KEY, key)
    }

    fun hasStoredS3CredentialsEntry(key: String): Boolean {
        return passwordManager.hasStoredEntry(Secret.S3_ACCESS_KEY_ID, key) && passwordManager.hasStoredEntry(Secret.S3_SECRET_ACCESS_KEY, key)
    }

    fun saveS3CredentialsTemporary(key: String, accessKeyId: String, secretAccessKey: String) {
        passwordManager.save(Secret.S3_ACCESS_KEY_ID, key, accessKeyId, persist = false)
        passwordManager.save(Secret.S3_SECRET_ACCESS_KEY, key, secretAccessKey, persist = false)
    }

    fun saveS3Credentials(key: String, accessKeyId: String, secretAccessKey: String) {
        passwordManager.save(Secret.S3_ACCESS_KEY_ID, key, accessKeyId)
        passwordManager.save(Secret.S3_SECRET_ACCESS_KEY, key, secretAccessKey)
    }

    fun forgetS3Credentials(key: String) {
        passwordManager.remove(Secret.S3_ACCESS_KEY_ID, key)
        passwordManager.remove(Secret.S3_SECRET_ACCESS_KEY, key)
    }

    fun getExecutionEnvironmentVariables(key: String): Map<String, String> {
        val repository = getRepositoryByKey(key) ?: return emptyMap()
        var executionEnvironment = repository.environmentVariables

        if (repository.backendType == RepositoryBackendType.SFTP) {
            val knownHostsFile = ensureSftpKnownHostsFile().getOrNull()
            val sftpKeyFilePath = if (repository.sftpKeyAuthRequired) {
                val sftpKey = getSftpKey(key)
                if (sftpKey.isNullOrBlank()) {
                    null
                } else {
                    ensureSftpKeyFile(key, sftpKey)
                    sftpKeyFileForRepository(key).absolutePath
                }
            } else {
                null
            }
            executionEnvironment = buildSshBridgeEnvironment(
                baseEnvironmentVariables = executionEnvironment,
                repoPath = repository.path,
                knownHostsFile = knownHostsFile,
                sftpKeyFilePath = sftpKeyFilePath,
                sftpPassword = if (!repository.sftpKeyAuthRequired) getSftpPassword(key) else null,
                sftpKeyPassphrase = if (repository.sftpKeyAuthRequired && repository.sftpKeyPassphraseRequired) {
                    getSftpKeyPassphrase(key)
                } else {
                    null
                }
            )
        }

        if (repository.backendType == RepositoryBackendType.REST) {
            val restCredentials = getRestCredentials(key)
            if (restCredentials != null) {
                executionEnvironment = executionEnvironment + mapOf(
                    "RESTIC_REST_USERNAME" to restCredentials.username,
                    "RESTIC_REST_PASSWORD" to restCredentials.password
                )
            }
        }

        if (repository.backendType == RepositoryBackendType.S3) {
            val s3Credentials = getS3Credentials(key)
            if (s3Credentials != null) {
                executionEnvironment = executionEnvironment + mapOf(
                    "AWS_ACCESS_KEY_ID" to s3Credentials.accessKeyId,
                    "AWS_SECRET_ACCESS_KEY" to s3Credentials.secretAccessKey
                )
            }
        }

        if (repository.backendType == RepositoryBackendType.RCLONE) {
            val rcloneConfigFile = getRcloneConfigFile()
            if (rcloneConfigFile.exists()) {
                executionEnvironment = executionEnvironment + mapOf(
                    "RCLONE_CONFIG" to rcloneConfigFile.absolutePath
                )
            }
        }

        return executionEnvironment
    }

    private fun withBundledRcloneProgram(options: Map<String, String>): Map<String, String> {
        val bundledPath = binaryManager.getRcloneBinaryPath() ?: return options
        val saved = options["rclone.program"]
        // Keep a user-chosen custom program; replace missing or stale bundled paths.
        val isStaleBundled = saved != null &&
            (File(saved).name == "librclone.so" || !File(saved).exists())
        return if (saved == null || isStaleBundled) options + ("rclone.program" to bundledPath) else options
    }

    private fun withBundledSshCommand(options: Map<String, String>): Map<String, String> {
        val bundledPath = binaryManager.getSshBridgePath() ?: return options
        val saved = options["sftp.command"]
        val isStaleBundled = saved != null && File(saved).name == "librestoid_ssh.so"
        if (saved != null && !isStaleBundled) return options
        return options + ("sftp.command" to bundledPath)
    }

    fun getExecutionResticOptions(key: String): Map<String, String> {
        val repository = getRepositoryByKey(key) ?: return emptyMap()
        return when (repository.backendType) {
            RepositoryBackendType.RCLONE -> withBundledRcloneProgram(repository.resticOptions)
            RepositoryBackendType.SFTP -> withBundledSshCommand(repository.resticOptions)
            else -> repository.resticOptions
        }
    }

    fun getRepositoryByKey(key: String): LocalRepository? {
        return repositories.value.find { repositoryKey(it) == key }
    }

    fun repositoryKey(repository: LocalRepository): String {
        return repository.path
    }

    fun deleteRepository(key: String) {
        val currentJsonSet = prefs.getStringSet(REPOS_KEY, emptySet())?.toMutableSet() ?: mutableSetOf()
        val repoToRemoveJson = currentJsonSet.find {
            try {
                val decoded = LenientJson.decodeFromString<LocalRepository>(it)
                repositoryKey(decoded) == key
            } catch (_: Exception) {
                false
            }
        }

        if (repoToRemoveJson != null && currentJsonSet.remove(repoToRemoveJson)) {
            prefs.edit().putStringSet(REPOS_KEY, currentJsonSet).apply()
            Secret.entries.forEach { passwordManager.remove(it, key) }
            deleteSftpKeyFile(key)

            if (_selectedRepository.value == key) {
                prefs.edit().remove(SELECTED_REPO_KEY).apply()
                _selectedRepository.value = null
            }
            loadRepositories()
        }
    }

    suspend fun probeSftpServerTrust(
        path: String
    ): Result<SftpServerTrustInfo> {
        return withContext(Dispatchers.IO) {
            val normalizedPath = normalizeRepositoryPath(path, RepositoryBackendType.SFTP)
            val parsedSpec = SftpRepositorySpec.parse(normalizedPath)
                ?: return@withContext Result.failure(IllegalStateException(context.getString(R.string.repo_error_sftp_fingerprint_probe_failed)))
            val sshBridgePath = binaryManager.getSshBridgePath()
                ?: return@withContext Result.failure(IllegalStateException(context.getString(R.string.repo_error_sftp_ssh_binary_not_found)))

            val tempKnownHostsFile = File.createTempFile("sftp-known-hosts", ".tmp", context.cacheDir)
            try {
                val process = ProcessBuilder(
                    sshBridgePath,
                    "-probe",
                    "-host", parsedSpec.host,
                    "-port", parsedSpec.port,
                    "-known-hosts", tempKnownHostsFile.absolutePath
                ).start()
                val stderr = process.errorStream.bufferedReader().use { it.readText().trim() }
                val exitCode = process.waitFor()

                val knownHostEntries = readKnownHostEntries(tempKnownHostsFile)
                if (exitCode != 0 || knownHostEntries.isEmpty()) {
                    val message = if (stderr.isBlank()) {
                        context.getString(R.string.repo_error_sftp_fingerprint_probe_failed)
                    } else {
                        stderr
                    }
                    return@withContext Result.failure(IllegalStateException(message))
                }

                val fingerprints = knownHostEntries
                    .mapNotNull(::parseFingerprintFromKnownHostEntry)
                    .distinct()

                if (fingerprints.isEmpty()) {
                    return@withContext Result.failure(IllegalStateException(context.getString(R.string.repo_error_sftp_fingerprint_probe_failed)))
                }

                Result.success(
                    SftpServerTrustInfo(
                        endpoint = buildSftpEndpointLabel(normalizedPath),
                        fingerprints = fingerprints,
                        knownHostEntries = knownHostEntries
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                tempKnownHostsFile.delete()
            }
        }
    }

    fun trustSftpServer(knownHostEntries: List<String>): Result<Unit> {
        val normalizedEntries = knownHostEntries
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .distinct()

        if (normalizedEntries.isEmpty()) {
            return Result.failure(IllegalStateException(context.getString(R.string.repo_error_sftp_fingerprint_probe_failed)))
        }

        val knownHostsResult = ensureSftpKnownHostsFile()
        if (knownHostsResult.isFailure) {
            return Result.failure(
                IllegalStateException(
                    knownHostsResult.exceptionOrNull()?.message
                        ?: context.getString(R.string.repo_error_sftp_known_hosts_setup_failed)
                )
            )
        }

        val knownHostsFile = knownHostsResult.getOrThrow()
        return runCatching {
            val existingEntries = readKnownHostEntries(knownHostsFile).toMutableSet()
            val newEntries = normalizedEntries.filter { !existingEntries.contains(it) }

            if (newEntries.isNotEmpty()) {
                val separator = if (knownHostsFile.length() > 0L) "\n" else ""
                knownHostsFile.appendText(separator + newEntries.joinToString("\n") + "\n")
            }
        }
    }

    fun hasTrustedSftpServer(knownHostEntries: List<String>): Boolean {
        val normalizedEntries = knownHostEntries
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .distinct()
        if (normalizedEntries.isEmpty()) return false

        val knownHostsFile = ensureSftpKnownHostsFile().getOrNull() ?: return false
        val existingEntries = readKnownHostEntries(knownHostsFile).toSet()
        return normalizedEntries.all { it in existingEntries }
    }

    fun readKnownHostEntries(): Result<List<String>> {
        val knownHostsFile = File(File(context.filesDir, "ssh"), "known_hosts")
        if (!knownHostsFile.exists()) return Result.success(emptyList())
        return runCatching {
            knownHostsFile.readLines()
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("#") }
        }
    }

    fun readSecretForExport(secret: Secret, key: String): String? {
        val value = passwordManager.get(secret, key)
        if (value == null && passwordManager.hasStoredEntry(secret, key)) {
            throw IllegalStateException("Unable to read saved credentials for $key")
        }
        return value
    }

    fun readAllStoredRepositories(): List<LocalRepository> = readStoredRepositories()

    fun getSelectedRepositoryKey(): String? = prefs.getString(SELECTED_REPO_KEY, null)

    fun importRepositories(
        entries: List<ExportedRepository>,
        preferredSelectedKey: String?
    ) {
        if (entries.isEmpty()) return
        for (entry in entries) {
            ConfigBackupCodec.validateRepositoryPath(repositoryKey(entry.repository))
            ConfigBackupCodec.validateRepositoryId(entry.repository.id)
        }
        val byKey = linkedMapOf<String, LocalRepository>()
        for (existing in readStoredRepositories()) {
            byKey[repositoryKey(existing)] = existing
        }

        for (entry in entries) {
            val repo = entry.repository
            val key = repositoryKey(repo)
            byKey[key] = repo

            val secrets = entry.secrets
            if (secrets != null) {
                secrets.repositoryPassword?.takeIf { it.isNotBlank() }?.let {
                    passwordManager.save(Secret.REPOSITORY_PASSWORD, key, it, persist = true)
                }
                secrets.sftpPassword?.takeIf { it.isNotBlank() }?.let {
                    passwordManager.save(Secret.SFTP_PASSWORD, key, it, persist = true)
                }
                secrets.sftpKey?.takeIf { it.isNotBlank() }?.let {
                    deleteSftpKeyFile(key)
                    passwordManager.save(Secret.SFTP_KEY, key, it, persist = true)
                }
                secrets.sftpKeyPassphrase?.takeIf { it.isNotBlank() }?.let {
                    passwordManager.save(Secret.SFTP_KEY_PASSPHRASE, key, it, persist = true)
                }
                secrets.restUsername?.takeIf { it.isNotBlank() }?.let {
                    passwordManager.save(Secret.REST_USERNAME, key, it, persist = true)
                }
                secrets.restPassword?.takeIf { it.isNotBlank() }?.let {
                    passwordManager.save(Secret.REST_PASSWORD, key, it, persist = true)
                }
                secrets.s3AccessKeyId?.takeIf { it.isNotBlank() }?.let {
                    passwordManager.save(Secret.S3_ACCESS_KEY_ID, key, it, persist = true)
                }
                secrets.s3SecretAccessKey?.takeIf { it.isNotBlank() }?.let {
                    passwordManager.save(Secret.S3_SECRET_ACCESS_KEY, key, it, persist = true)
                }
            }
        }

        val encodedSet = byKey.values.mapTo(mutableSetOf()) { LenientJson.encodeToString(it) }
        val editor = prefs.edit().putStringSet(REPOS_KEY, encodedSet)
        val currentSelected = prefs.getString(SELECTED_REPO_KEY, null)
        if (currentSelected == null || currentSelected !in byKey) {
            val nextSelected = preferredSelectedKey?.takeIf { it in byKey }
                ?: entries.firstOrNull()?.let { repositoryKey(it.repository) }
            if (nextSelected != null) {
                editor.putString(SELECTED_REPO_KEY, nextSelected)
            }
        }
        editor.apply()
        loadRepositories()
    }

    fun updateRepositoryId(key: String, repoId: String) {
        if (!isValidResticRepositoryId(repoId)) return
        val existing = getRepositoryByKey(key) ?: return
        if (existing.id == repoId) return
        replaceRepository(key, existing.copy(id = repoId))
        loadRepositories()
    }

    suspend fun addRepository(
        path: String,
        backendType: RepositoryBackendType,
        password: String,
        environmentVariables: Map<String, String>,
        resticOptions: Map<String, String>,
        sftpPassword: String,
        sftpKey: String,
        sftpKeyAuthRequired: Boolean,
        sftpKeyPassphrase: String,
        s3AccessKeyId: String,
        s3SecretAccessKey: String,
        restUsername: String,
        restPassword: String,
        resticRepository: ResticRepository,
        savePassword: Boolean,
        confirmInitialize: Boolean = false
    ): AddRepositoryState = saveOrUpdateRepository(
        existingKey = null,
        path = path,
        backendType = backendType,
        password = password,
        environmentVariables = environmentVariables,
        resticOptions = resticOptions,
        sftpPassword = sftpPassword,
        sftpKey = sftpKey,
        sftpKeyAuthRequired = sftpKeyAuthRequired,
        sftpKeyPassphrase = sftpKeyPassphrase,
        s3AccessKeyId = s3AccessKeyId,
        s3SecretAccessKey = s3SecretAccessKey,
        restUsername = restUsername,
        restPassword = restPassword,
        resticRepository = resticRepository,
        savePassword = savePassword,
        confirmInitialize = confirmInitialize
    )

    suspend fun updateRepository(
        existingKey: String,
        path: String,
        backendType: RepositoryBackendType,
        password: String,
        environmentVariables: Map<String, String>,
        resticOptions: Map<String, String>,
        sftpPassword: String,
        sftpKey: String,
        sftpKeyAuthRequired: Boolean,
        sftpKeyPassphrase: String,
        s3AccessKeyId: String,
        s3SecretAccessKey: String,
        restUsername: String,
        restPassword: String,
        resticRepository: ResticRepository,
        savePassword: Boolean,
        preserveExistingSecretPersistence: Boolean = false
    ): AddRepositoryState = saveOrUpdateRepository(
        existingKey = existingKey,
        path = path,
        backendType = backendType,
        password = password,
        environmentVariables = environmentVariables,
        resticOptions = resticOptions,
        sftpPassword = sftpPassword,
        sftpKey = sftpKey,
        sftpKeyAuthRequired = sftpKeyAuthRequired,
        sftpKeyPassphrase = sftpKeyPassphrase,
        s3AccessKeyId = s3AccessKeyId,
        s3SecretAccessKey = s3SecretAccessKey,
        restUsername = restUsername,
        restPassword = restPassword,
        resticRepository = resticRepository,
        savePassword = savePassword,
        preserveExistingSecretPersistence = preserveExistingSecretPersistence
    )

    private suspend fun saveOrUpdateRepository(
        existingKey: String?,
        path: String,
        backendType: RepositoryBackendType,
        password: String,
        environmentVariables: Map<String, String>,
        resticOptions: Map<String, String>,
        sftpPassword: String,
        sftpKey: String,
        sftpKeyAuthRequired: Boolean,
        sftpKeyPassphrase: String,
        s3AccessKeyId: String,
        s3SecretAccessKey: String,
        restUsername: String,
        restPassword: String,
        resticRepository: ResticRepository,
        savePassword: Boolean,
        preserveExistingSecretPersistence: Boolean = false,
        confirmInitialize: Boolean = false
    ): AddRepositoryState {
        return withContext(Dispatchers.IO) {
            val existingRepository = existingKey?.let { getRepositoryByKey(it) }
            if (existingKey != null && existingRepository == null) {
                return@withContext AddRepositoryState.Error(context.getString(R.string.repo_error_not_found))
            }

            if (backendType == RepositoryBackendType.LOCAL) {
                val isRoot = runCatching { Shell.getShell().isRoot }.getOrDefault(false)
                val hasStoragePermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Environment.isExternalStorageManager()
                } else {
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        context,
                        android.Manifest.permission.READ_EXTERNAL_STORAGE
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                }
                if (!isRoot && !hasStoragePermission) {
                    return@withContext AddRepositoryState.Error(context.getString(R.string.storage_permission_disabled))
                }
            }

            val normalizedPath = normalizeRepositoryPath(path, backendType)
            val resolvedPath = if (backendType == RepositoryBackendType.LOCAL) {
                StorageUtils.resolvePathForShell(normalizedPath)
            } else {
                normalizedPath
            }

            val knownHostsFile = if (backendType == RepositoryBackendType.SFTP) {
                val knownHostsResult = ensureSftpKnownHostsFile()
                if (knownHostsResult.isFailure) {
                    return@withContext AddRepositoryState.Error(
                        knownHostsResult.exceptionOrNull()?.message
                            ?: context.getString(R.string.repo_error_sftp_known_hosts_setup_failed)
                    )
                }
                knownHostsResult.getOrThrow()
            } else {
                null
            }

            val tempSftpKeyFile = if (backendType == RepositoryBackendType.SFTP && sftpKeyAuthRequired && sftpKey.isNotBlank()) {
                val keyFile = File.createTempFile("sftp-key", ".tmp", context.cacheDir)
                keyFile.writeText(sftpKey.trimEnd() + "\n")
                keyFile.setReadable(false, false)
                keyFile.setWritable(false, false)
                keyFile.setExecutable(false, false)
                keyFile.setReadable(true, true)
                keyFile.setWritable(true, true)
                keyFile
            } else {
                null
            }

            val hasRestAuthCredentials = backendType == RepositoryBackendType.REST &&
                    restUsername.isNotBlank() &&
                    restPassword.isNotBlank()
            val hasS3AuthCredentials = backendType == RepositoryBackendType.S3 &&
                    s3AccessKeyId.isNotBlank() &&
                    s3SecretAccessKey.isNotBlank()

            if (backendType == RepositoryBackendType.SFTP && binaryManager.getSshBridgePath() == null) {
                tempSftpKeyFile?.delete()
                return@withContext AddRepositoryState.Error(context.getString(R.string.repo_error_sftp_ssh_binary_not_found))
            }

            if (backendType == RepositoryBackendType.RCLONE) {
                if (binaryManager.getRcloneBinaryPath() == null) {
                    tempSftpKeyFile?.delete()
                    return@withContext AddRepositoryState.Error(context.getString(R.string.repo_error_rclone_binary_not_ready))
                }
                if (!getRcloneConfigFile().exists()) {
                    tempSftpKeyFile?.delete()
                    return@withContext AddRepositoryState.Error(context.getString(R.string.repo_error_rclone_config_missing))
                }
            }

            // Bundled rclone/ssh-bridge paths are resolved on every run, never persisted,
            // because nativeLibraryDir changes when the app is updated.
            val persistedResticOptions = if (
                resticOptions.isEmpty() &&
                existingRepository != null &&
                existingRepository.backendType == backendType
            ) {
                existingRepository.resticOptions
            } else {
                resticOptions
            }
            val executionResticOptions = when (backendType) {
                RepositoryBackendType.RCLONE -> withBundledRcloneProgram(persistedResticOptions)
                RepositoryBackendType.SFTP -> withBundledSshCommand(persistedResticOptions)
                else -> persistedResticOptions
            }

            val persistedEnvironmentVariables = environmentVariables
            val executionEnvironmentVariables = if (hasRestAuthCredentials) {
                persistedEnvironmentVariables + mapOf(
                    "RESTIC_REST_USERNAME" to restUsername,
                    "RESTIC_REST_PASSWORD" to restPassword
                )
            } else if (hasS3AuthCredentials) {
                persistedEnvironmentVariables + mapOf(
                    "AWS_ACCESS_KEY_ID" to s3AccessKeyId,
                    "AWS_SECRET_ACCESS_KEY" to s3SecretAccessKey
                )
            } else if (backendType == RepositoryBackendType.RCLONE) {
                val rcloneConfigFile = getRcloneConfigFile()
                if (rcloneConfigFile.exists()) {
                    persistedEnvironmentVariables + mapOf("RCLONE_CONFIG" to rcloneConfigFile.absolutePath)
                } else {
                    persistedEnvironmentVariables
                }
            } else if (backendType == RepositoryBackendType.SFTP) {
                buildSshBridgeEnvironment(
                    baseEnvironmentVariables = persistedEnvironmentVariables,
                    repoPath = resolvedPath,
                    knownHostsFile = knownHostsFile,
                    sftpKeyFilePath = tempSftpKeyFile?.absolutePath,
                    sftpPassword = if (!sftpKeyAuthRequired) sftpPassword else null,
                    sftpKeyPassphrase = if (sftpKeyAuthRequired) sftpKeyPassphrase else null
                )
            } else {
                persistedEnvironmentVariables
            }

            val draftRepository = LocalRepository(
                path = resolvedPath,
                backendType = backendType,
                restAuthRequired = hasRestAuthCredentials,
                s3AuthRequired = hasS3AuthCredentials,
                sftpKeyAuthRequired = sftpKeyAuthRequired,
                sftpKeyPassphraseRequired = sftpKeyPassphrase.isNotBlank(),
                environmentVariables = persistedEnvironmentVariables,
                resticOptions = persistedResticOptions
            )
            val persistedRepositoryKey = repositoryKey(draftRepository)

            if (persistedResticOptions.keys.any { !isValidResticOptionName(it) }) {
                tempSftpKeyFile?.delete()
                return@withContext AddRepositoryState.Error(context.getString(R.string.settings_error_invalid_restic_options))
            }

            if (repositories.value.any { val key = repositoryKey(it); key == persistedRepositoryKey && key != existingKey }) {
                tempSftpKeyFile?.delete()
                return@withContext AddRepositoryState.Error(context.getString(R.string.repo_error_exists))
            }

            val resticPath = binaryManager.getBinaryPath()
            if (resticPath == null) {
                tempSftpKeyFile?.delete()
                return@withContext AddRepositoryState.Error(context.getString(R.string.repo_error_binary_not_ready))
            }

            val addRepositoryEnvironment = executionEnvironmentVariables + ("HOME" to context.cacheDir.absolutePath)
            fun addRepositoryCommand(subcommand: String, timeoutSeconds: Int? = null) = buildResticCommand(
                resticPath = resticPath,
                repoPath = resolvedPath,
                password = password,
                cacheDir = resticCacheDir(context.cacheDir),
                subcommand = subcommand,
                environmentVariables = addRepositoryEnvironment,
                resticOptions = executionResticOptions,
                retryLock = false,
                timeoutSeconds = timeoutSeconds
            )

            try {
                if (backendType == RepositoryBackendType.LOCAL) {
                    val repoExists = Shell.cmd("[ -f ${shellQuote(resolvedPath)}/config ]").exec().isSuccess
                    val directoryExists = Shell.cmd("[ -d ${shellQuote(resolvedPath)} ]").exec().isSuccess

                    if (repoExists) {
                        val checkResult = Shell.cmd(addRepositoryCommand("list keys --no-lock")).exec()
                        if (checkResult.isSuccess) {
                            handleSuccessfulRepoSave(
                                existingKey = existingKey,
                                existingRepoId = existingRepository?.id,
                                repo = draftRepository,
                                password = password,
                                resticRepository = resticRepository,
                                executionEnvironmentVariables = executionEnvironmentVariables,
                                executionResticOptions = executionResticOptions,
                                savePassword = savePassword,
                                preserveExistingSecretPersistence = preserveExistingSecretPersistence,
                                sftpPassword = sftpPassword,
                                sftpKey = sftpKey,
                                sftpKeyPassphrase = sftpKeyPassphrase,
                                s3AccessKeyId = s3AccessKeyId,
                                s3SecretAccessKey = s3SecretAccessKey,
                                restUsername = restUsername,
                                restPassword = restPassword
                            )
                        } else {
                            AddRepositoryState.Error(context.getString(R.string.repo_error_invalid_password_or_corrupted))
                        }
                    } else if (existingKey != null) {
                        AddRepositoryState.Error(context.getString(R.string.repo_error_directory_not_repository))
                    } else {
                        if (directoryExists) {
                            val directoryHasEntries = Shell.cmd("find ${shellQuote(resolvedPath)} -mindepth 1 -print -quit | grep -q .").exec().isSuccess
                            if (directoryHasEntries) {
                                return@withContext AddRepositoryState.Error(context.getString(R.string.repo_error_directory_not_repository))
                            }
                        }
                        if (!confirmInitialize) {
                            return@withContext AddRepositoryState.ConfirmInitialize(normalizedPath)
                        }
                        if (!directoryExists) {
                            val mkdirResult = Shell.cmd("mkdir -p ${shellQuote(resolvedPath)}").exec()
                            if (!mkdirResult.isSuccess) {
                                return@withContext AddRepositoryState.Error(context.getString(R.string.repo_error_failed_create_directory))
                            }
                        }

                        val initResult = Shell.cmd(addRepositoryCommand("init")).exec()
                        if (initResult.isSuccess) {
                            handleSuccessfulRepoSave(
                                existingKey = null,
                                existingRepoId = null,
                                repo = draftRepository,
                                password = password,
                                resticRepository = resticRepository,
                                executionEnvironmentVariables = executionEnvironmentVariables,
                                executionResticOptions = executionResticOptions,
                                savePassword = savePassword,
                                preserveExistingSecretPersistence = preserveExistingSecretPersistence,
                                sftpPassword = sftpPassword,
                                sftpKey = sftpKey,
                                sftpKeyPassphrase = sftpKeyPassphrase,
                                s3AccessKeyId = s3AccessKeyId,
                                s3SecretAccessKey = s3SecretAccessKey,
                                restUsername = restUsername,
                                restPassword = restPassword
                            )
                        } else {
                            if (!directoryExists) {
                                Shell.cmd("rm -rf ${shellQuote(resolvedPath)}").exec()
                            }
                            AddRepositoryState.Error(context.getString(R.string.repo_error_failed_initialize))
                        }
                    }
                } else {
                    // For S3: wrap list keys with a timeout so a missing/nonexistent bucket
                    // doesn't cause infinite retrying. `timeout` returns exit code 124 when it kills the process.
                    val checkCommand = addRepositoryCommand(
                        "list keys --no-lock",
                        timeoutSeconds = S3_CHECK_TIMEOUT_SECONDS.takeIf { backendType == RepositoryBackendType.S3 }
                    )
                    val (checkResult, checkErrorOutput) = execShellWithCapturedError(checkCommand)

                    if (checkResult.isSuccess) {
                        handleSuccessfulRepoSave(
                            existingKey = existingKey,
                            existingRepoId = existingRepository?.id,
                            repo = draftRepository,
                            password = password,
                            resticRepository = resticRepository,
                            executionEnvironmentVariables = executionEnvironmentVariables,
                            executionResticOptions = executionResticOptions,
                            savePassword = savePassword,
                            preserveExistingSecretPersistence = preserveExistingSecretPersistence,
                            sftpPassword = sftpPassword,
                            sftpKey = sftpKey,
                            sftpKeyPassphrase = sftpKeyPassphrase,
                            s3AccessKeyId = s3AccessKeyId,
                            s3SecretAccessKey = s3SecretAccessKey,
                            restUsername = restUsername,
                            restPassword = restPassword
                        )
                    } else {
                        // exit code 124 = killed by timeout, or stderr explicitly says bucket missing
                        var isMissingS3Bucket = false
                        if (backendType == RepositoryBackendType.S3) {
                            val timedOut = checkResult.code == 124
                            val bucketMissing = checkErrorOutput.contains(MISSING_S3_BUCKET_ERROR, ignoreCase = true)
                            isMissingS3Bucket = timedOut || bucketMissing
                        }

                        if (existingKey != null) {
                            if (isMissingS3Bucket) {
                                AddRepositoryState.Error(context.getString(R.string.repo_error_s3_bucket_not_found))
                            } else {
                                AddRepositoryState.Error(
                                    formatResticError(
                                        context.getString(R.string.repo_error_failed_verify),
                                        checkResult.code,
                                        checkErrorOutput
                                    )
                                )
                            }
                        } else if (!confirmInitialize) {
                            if (isMissingS3Bucket) {
                                AddRepositoryState.Error(context.getString(R.string.repo_error_s3_bucket_not_found))
                            } else if (looksLikeMissingRepositoryError(checkErrorOutput)) {
                                AddRepositoryState.ConfirmInitialize(normalizedPath)
                            } else {
                                AddRepositoryState.Error(
                                    formatResticError(
                                        context.getString(R.string.repo_error_failed_verify),
                                        checkResult.code,
                                        checkErrorOutput
                                    )
                                )
                            }
                        } else {
                            val initCommand = addRepositoryCommand("init")
                            val (initResult, initErrorOutput) = execShellWithCapturedError(initCommand)

                            if (initResult.isSuccess) {
                                handleSuccessfulRepoSave(
                                    existingKey = null,
                                    existingRepoId = null,
                                    repo = draftRepository,
                                    password = password,
                                    resticRepository = resticRepository,
                                    executionEnvironmentVariables = executionEnvironmentVariables,
                                    executionResticOptions = executionResticOptions,
                                    savePassword = savePassword,
                                    sftpPassword = sftpPassword,
                                    sftpKey = sftpKey,
                                    sftpKeyPassphrase = sftpKeyPassphrase,
                                    s3AccessKeyId = s3AccessKeyId,
                                    s3SecretAccessKey = s3SecretAccessKey,
                                    restUsername = restUsername,
                                    restPassword = restPassword
                                )
                            } else {
                                if (isMissingS3Bucket) {
                                    AddRepositoryState.Error(context.getString(R.string.repo_error_s3_bucket_not_found))
                                } else {
                                    AddRepositoryState.Error(
                                        formatResticError(
                                            context.getString(R.string.repo_error_failed_initialize),
                                            initResult.code,
                                            initErrorOutput
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            } finally {
                tempSftpKeyFile?.delete()
                if (backendType == RepositoryBackendType.RCLONE) {
                    chownRcloneConfigToApp(context.filesDir)
                }
            }
        }
    }

    private fun looksLikeMissingRepositoryError(errorOutput: String): Boolean {
        val lower = errorOutput.lowercase()
        if (lower.contains("unexpected http response (401)") ||
            lower.contains("unexpected http response (403)") ||
            lower.contains("unauthorized") ||
            lower.contains("forbidden") ||
            lower.contains("wrong password") ||
            lower.contains("permission denied") ||
            lower.contains("connection refused")
        ) {
            return false
        }
        return lower.contains("is there a repository at the following location") ||
            lower.contains("unable to open config file") ||
            lower.contains("config does not exist") ||
            lower.contains("does not exist") ||
            lower.contains("no such file") ||
            lower.contains("404")
    }

    private suspend fun handleSuccessfulRepoSave(
        existingKey: String?,
        existingRepoId: String?,
        repo: LocalRepository,
        password: String,
        resticRepository: ResticRepository,
        executionEnvironmentVariables: Map<String, String>,
        executionResticOptions: Map<String, String>,
        savePassword: Boolean,
        preserveExistingSecretPersistence: Boolean = false,
        sftpPassword: String,
        sftpKey: String,
        sftpKeyPassphrase: String,
        s3AccessKeyId: String,
        s3SecretAccessKey: String,
        restUsername: String,
        restPassword: String
    ): AddRepositoryState {
        val configResult = resticRepository.getConfig(
            repo.path,
            password,
            executionEnvironmentVariables,
            executionResticOptions
        )
        if (configResult.isSuccess) {
            val repoId = configResult.getOrNull()?.id
            var metadataRestoreSuccess = true
            val shouldRestoreMetadata = repoId != null && (existingKey == null || repoId != existingRepoId)
            if (shouldRestoreMetadata) {
                val restoreResult = restoreMetadataForRepo(
                    repoId,
                    repo.path,
                    password,
                    resticRepository,
                    executionEnvironmentVariables,
                    executionResticOptions
                )
                if (restoreResult.isFailure) {
                    metadataRestoreSuccess = false
                }
            }
            if (existingKey != null && existingKey != repo.path) {
                resticRepository.clearSnapshots(existingKey)
            }
            resticRepository.clearSnapshots(repo.path)
            persistRepository(
                existingKey = existingKey,
                repo = repo.copy(id = repoId),
                password = password,
                sftpPassword = sftpPassword,
                sftpKey = sftpKey,
                sftpKeyPassphrase = sftpKeyPassphrase,
                s3AccessKeyId = s3AccessKeyId,
                s3SecretAccessKey = s3SecretAccessKey,
                restUsername = restUsername,
                restPassword = restPassword,
                save = savePassword,
                preserveExistingSecretPersistence = preserveExistingSecretPersistence
            )
            return if (metadataRestoreSuccess) {
                AddRepositoryState.Success
            } else {
                AddRepositoryState.SuccessWithMetadataWarning(context.getString(R.string.repo_warning_metadata_restore_failed))
            }
        }
        return AddRepositoryState.Error(context.getString(R.string.repo_error_failed_get_id))
    }

    suspend fun restoreMetadataForRepo(
        repoId: String,
        repoPath: String,
        password: String,
        resticRepository: ResticRepository,
        environmentVariables: Map<String, String>,
        resticOptions: Map<String, String>,
        snapshotId: String? = null,
        prefetchedSnapshots: List<SnapshotInfo>? = null
    ): Result<Unit> {
        val tempRestoreDir = File(context.cacheDir, "metadata_restore_${System.currentTimeMillis()}").also { it.mkdirs() }
        return try {
            val snapshots = prefetchedSnapshots ?: run {
                val snapshotsResult = resticRepository.getSnapshots(repoPath, password, environmentVariables, resticOptions)
                if (snapshotsResult.isFailure) {
                    return Result.failure(Exception("Failed to load snapshots for metadata restoration: ${snapshotsResult.exceptionOrNull()?.message}"))
                }
                snapshotsResult.getOrNull()
            }

            val targetSnapshotId = snapshotId ?: snapshots
                ?.filter { it.tags.contains("restoid") && it.tags.contains("metadata") }
                ?.maxWithOrNull(
                    compareBy<SnapshotInfo> { parseSnapshotInstant(it.time) ?: Instant.MIN }
                        .thenBy { it.time }
                )
                ?.id

            val restoreOutcome = if (targetSnapshotId != null) {
                val restoreResult = resticRepository.restore(
                    repoPath = repoPath,
                    password = password,
                    snapshotId = targetSnapshotId,
                    targetPath = tempRestoreDir.absolutePath,
                    pathsToRestore = emptyList(),
                    environmentVariables = environmentVariables,
                    resticOptions = resticOptions
                )

                if (restoreResult.isSuccess) {
                    val finalMetadataParentDir = File(context.filesDir, "metadata")
                    if (!finalMetadataParentDir.exists()) finalMetadataParentDir.mkdirs()

                    val isRoot = runCatching { Shell.getShell().isRoot }.getOrDefault(false)
                    val copyCommand = buildRestoreMetadataCopyCommand(
                        tempRestoreDir = tempRestoreDir,
                        finalMetadataParentDir = finalMetadataParentDir,
                        uid = android.os.Process.myUid(),
                        isRoot = isRoot
                    )
                    val copyResult = Shell.cmd(copyCommand).exec()
                    if (copyResult.isSuccess) {
                        Result.success(Unit)
                    } else {
                        Result.failure(Exception("Failed to copy or set permissions on metadata files"))
                    }
                } else {
                    Result.failure(Exception("Restic restore command failed"))
                }
            } else {
                Result.success(Unit) // No metadata to restore, which is fine
            }

            if (restoreOutcome.isSuccess) {
                val latestBackupSnapshot = snapshots
                    ?.filter { it.tags.contains("restoid") && it.tags.contains("backup") }
                    ?.maxByOrNull { it.time }

                if (latestBackupSnapshot != null) {
                    val repoMetadataDir = File(context.filesDir, "metadata/$repoId").also {
                        if (!it.exists()) it.mkdirs()
                    }
                    val latestMetadataFile = File(repoMetadataDir, "${latestBackupSnapshot.id}.json")
                    if (!latestMetadataFile.exists()) {
                        resticRepository.recoverMetadataFromSnapshot(
                            repoPath = repoPath,
                            password = password,
                            snapshotId = latestBackupSnapshot.id,
                            environmentVariables = environmentVariables,
                            resticOptions = resticOptions
                        ).onSuccess { recovered ->
                            latestMetadataFile.writeText(PrettyLenientJson.encodeToString(io.github.hddq.restoid.model.RestoidMetadata.serializer(), recovered))
                        }
                    } else {
                        try {
                            val existing = LenientJson.decodeFromString<io.github.hddq.restoid.model.RestoidMetadata>(latestMetadataFile.readText())
                            val needsSizes = existing.apps.values.any {
                                it.size == 0L && it.detailedSizes.isEmpty() && it.types.any { type ->
                                    type !in io.github.hddq.restoid.model.AppMetadata.METADATA_ONLY_BACKUP_TYPES
                                }
                            } || existing.customDirectories.values.any { it.size == 0L }
                            if (needsSizes) {
                                resticRepository.populateMetadataSizes(
                                    repoPath = repoPath,
                                    password = password,
                                    snapshotId = latestBackupSnapshot.id,
                                    metadata = existing,
                                    environmentVariables = environmentVariables,
                                    resticOptions = resticOptions
                                ).onSuccess { updated ->
                                    latestMetadataFile.writeText(PrettyLenientJson.encodeToString(io.github.hddq.restoid.model.RestoidMetadata.serializer(), updated))
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            if (restoreOutcome.isSuccess) {
                resticRepository.clearSnapshots(repoPath)
            }

            restoreOutcome
        } catch (e: Exception) {
            Log.e("RepoRepo", "Error during metadata restore", e)
            Result.failure(e)
        } finally {
            if (tempRestoreDir.exists() && !tempRestoreDir.deleteRecursively() &&
                runCatching { Shell.getShell().isRoot }.getOrDefault(false)
            ) {
                Shell.cmd("rm -rf ${shellQuote(tempRestoreDir.absolutePath)}").exec()
            }
        }
    }

    private fun parseSnapshotInstant(rawTime: String): Instant? =
        runCatching { OffsetDateTime.parse(rawTime).toInstant() }
            .recoverCatching { Instant.parse(rawTime) }
            .getOrNull()

    suspend fun forgetSnapshot(
        snapshotId: String,
        resticRepository: ResticRepository,
        metadataRepository: MetadataRepository
    ): Result<Unit> = forgetSnapshots(
        snapshotIds = listOf(snapshotId),
        resticRepository = resticRepository,
        metadataRepository = metadataRepository
    )

    suspend fun forgetSnapshots(
        snapshotIds: Collection<String>,
        resticRepository: ResticRepository,
        metadataRepository: MetadataRepository
    ): Result<Unit> {
        val ids = snapshotIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (ids.isEmpty()) return Result.success(Unit)

        val selectedRepoKey = _selectedRepository.value
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))
        val repo = getRepositoryByKey(selectedRepoKey)
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))
        val repoPath = repo.path
        val password = getRepositoryPassword(selectedRepoKey)
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))
        val repoId = repo.id
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))

        val startTimeMillis = System.currentTimeMillis()
        val executionEnvironment = getExecutionEnvironmentVariables(selectedRepoKey)
        val resticOptions = getExecutionResticOptions(selectedRepoKey)

        val result = resticRepository.forgetSnapshots(
            repoPath,
            password,
            ids,
            executionEnvironment,
            resticOptions
        )

        val endTimeMillis = System.currentTimeMillis()
        val durationSeconds = ((endTimeMillis - startTimeMillis) / 1000L).coerceAtLeast(0L)
        val shortIds = ids.joinToString(", ") { it.take(8) }

        return result.fold(
            onSuccess = {
                ids.forEach { snapshotId ->
                    try {
                        metadataRepository.deleteMetadataForSnapshot(repoId, snapshotId)
                    } catch (e: Exception) {
                        Log.w("RepoRepo", "Failed to delete metadata after forgetting snapshot $snapshotId", e)
                    }
                }
                withContext(Dispatchers.IO) {
                    operationLogRepository?.addLog(
                        operationType = OperationType.MAINTENANCE,
                        trigger = OperationTrigger.MANUAL,
                        status = OperationStatus.SUCCESS,
                        actions = listOf(OperationAction.FORGET_SNAPSHOT),
                        repositoryName = repo.name,
                        repositoryKey = selectedRepoKey,
                        startTimeMillis = startTimeMillis,
                        endTimeMillis = endTimeMillis,
                        durationSeconds = durationSeconds,
                        stageTitle = context.getString(R.string.operation_log_forget_snapshot_complete),
                        summary = context.resources.getQuantityString(
                            R.plurals.operation_log_forget_snapshot_summary,
                            ids.size,
                            ids.size,
                            shortIds
                        )
                    )
                }
                Result.success(Unit)
            },
            onFailure = { error ->
                val errorMessage = error.message ?: context.getString(R.string.error_unknown)
                withContext(Dispatchers.IO) {
                    operationLogRepository?.addLog(
                        operationType = OperationType.MAINTENANCE,
                        trigger = OperationTrigger.MANUAL,
                        status = OperationStatus.FAILED,
                        actions = listOf(OperationAction.FORGET_SNAPSHOT),
                        repositoryName = repo.name,
                        repositoryKey = selectedRepoKey,
                        startTimeMillis = startTimeMillis,
                        endTimeMillis = endTimeMillis,
                        durationSeconds = durationSeconds,
                        stageTitle = context.getString(R.string.operation_log_forget_snapshot_failed),
                        summary = context.resources.getQuantityString(
                            R.plurals.operation_log_forget_snapshot_failed_summary,
                            ids.size,
                            ids.size,
                            shortIds
                        ),
                        error = errorMessage
                    )
                }
                Result.failure(error)
            }
        )
    }

    suspend fun updateSnapshotTags(
        snapshotId: String,
        desiredUserTags: List<String>,
        resticRepository: ResticRepository,
        metadataRepository: MetadataRepository
    ): Result<SnapshotInfo?> {
        val selectedRepoKey = _selectedRepository.value
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))
        val repo = getRepositoryByKey(selectedRepoKey)
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))
        val repoPath = repo.path
        val password = getRepositoryPassword(selectedRepoKey)
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))
        val repoId = repo.id
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))

        val executionEnvironment = getExecutionEnvironmentVariables(selectedRepoKey)
        val resticOptions = getExecutionResticOptions(selectedRepoKey)

        val beforeSnapshots = resticRepository.getSnapshotsForRepo(repoPath)
            ?: resticRepository.getSnapshots(repoPath, password, executionEnvironment, resticOptions)
                .getOrElse { return Result.failure(it) }
        val targetSnapshot = beforeSnapshots.find { it.id == snapshotId || it.id.startsWith(snapshotId) }
            ?: return Result.failure(Exception(context.getString(R.string.snapshot_not_found)))

        val currentUserTags = BackupTagRules.filterUserTags(targetSnapshot.tags)
        val desiredNormalized = BackupTagRules.sanitizeBackupTags(desiredUserTags)
        val currentLower = currentUserTags.mapTo(HashSet()) { it.lowercase() }
        val desiredLower = desiredNormalized.mapTo(HashSet()) { it.lowercase() }

        val addTags = desiredNormalized.filter { it.lowercase() !in currentLower }
        val removeTags = currentUserTags.filter { it.lowercase() !in desiredLower }
        if (addTags.isEmpty() && removeTags.isEmpty()) {
            return Result.success(targetSnapshot)
        }

        val result = resticRepository.updateSnapshotTags(
            repoPath = repoPath,
            password = password,
            snapshotId = targetSnapshot.id,
            addTags = addTags,
            removeTags = removeTags,
            environmentVariables = executionEnvironment,
            resticOptions = resticOptions
        )

        return result.mapCatching { afterSnapshots ->
            val idMap = matchRetaggedSnapshotIds(beforeSnapshots, afterSnapshots)
            idMap.forEach { (oldId, newId) ->
                try {
                    if (!metadataRepository.renameSnapshotMetadata(repoId, oldId, newId)) {
                        Log.w("RepoRepo", "Failed to migrate metadata $oldId -> $newId")
                    }
                } catch (e: Exception) {
                    Log.w("RepoRepo", "Failed to migrate metadata $oldId -> $newId", e)
                }
            }
            val updatedId = idMap[targetSnapshot.id] ?: targetSnapshot.id
            val updatedSnapshot = afterSnapshots.find { it.id == updatedId }
                ?: throw IllegalStateException(context.getString(R.string.restic_failure_update_tags))
            val updatedTags = updatedSnapshot.tags.toSet()
            if (!addTags.all { it in updatedTags } || removeTags.any { it in updatedTags }) {
                throw IllegalStateException(context.getString(R.string.restic_failure_update_tags))
            }
            updatedSnapshot
        }
    }

    suspend fun updateSnapshotsTags(
        snapshotIds: Collection<String>,
        addTags: List<String>,
        removeTags: List<String>,
        resticRepository: ResticRepository,
        metadataRepository: MetadataRepository
    ): Result<Map<String, String>> {
        val ids = snapshotIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (ids.isEmpty()) return Result.success(emptyMap())

        val selectedRepoKey = _selectedRepository.value
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))
        val repo = getRepositoryByKey(selectedRepoKey)
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))
        val repoPath = repo.path
        val password = getRepositoryPassword(selectedRepoKey)
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))
        val repoId = repo.id
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))

        val executionEnvironment = getExecutionEnvironmentVariables(selectedRepoKey)
        val resticOptions = getExecutionResticOptions(selectedRepoKey)

        val beforeSnapshots = resticRepository.getSnapshotsForRepo(repoPath)
            ?: resticRepository.getSnapshots(repoPath, password, executionEnvironment, resticOptions)
                .getOrElse { return Result.failure(it) }

        val targetSnapshots = ids.mapNotNull { id ->
            beforeSnapshots.find { it.id == id || it.id.startsWith(id) }
        }.distinctBy { it.id }
        if (targetSnapshots.isEmpty()) {
            return Result.failure(Exception(context.getString(R.string.snapshot_not_found)))
        }

        val normalizedAdds = BackupTagRules.sanitizeBackupTags(addTags)
        val removeLower = removeTags
            .map { BackupTagRules.normalizeTagName(it).lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        val actualAdds = normalizedAdds.filter { tag ->
            targetSnapshots.any { snap ->
                BackupTagRules.filterUserTags(snap.tags).none { it.equals(tag, ignoreCase = true) }
            }
        }
        val actualRemoves = targetSnapshots
            .asSequence()
            .flatMap { BackupTagRules.filterUserTags(it.tags).asSequence() }
            .filter { it.lowercase() in removeLower }
            .distinct()
            .toList()

        if (actualAdds.isEmpty() && actualRemoves.isEmpty()) {
            return Result.success(emptyMap())
        }

        val result = resticRepository.updateSnapshotsTags(
            repoPath = repoPath,
            password = password,
            snapshotIds = targetSnapshots.map { it.id },
            addTags = actualAdds,
            removeTags = actualRemoves,
            environmentVariables = executionEnvironment,
            resticOptions = resticOptions
        )

        return result.mapCatching { afterSnapshots ->
            val idMap = matchRetaggedSnapshotIds(beforeSnapshots, afterSnapshots)
            idMap.forEach { (oldId, newId) ->
                try {
                    if (!metadataRepository.renameSnapshotMetadata(repoId, oldId, newId)) {
                        Log.w("RepoRepo", "Failed to migrate metadata $oldId -> $newId")
                    }
                } catch (e: Exception) {
                    Log.w("RepoRepo", "Failed to migrate metadata $oldId -> $newId", e)
                }
            }
            targetSnapshots.forEach { target ->
                val updatedId = idMap[target.id] ?: target.id
                val updatedSnapshot = afterSnapshots.find { it.id == updatedId }
                    ?: throw IllegalStateException(context.getString(R.string.restic_failure_update_tags))
                val updatedTags = updatedSnapshot.tags.toSet()
                if (!actualAdds.all { it in updatedTags } || actualRemoves.any { it in updatedTags }) {
                    throw IllegalStateException(context.getString(R.string.restic_failure_update_tags))
                }
            }
            idMap
        }
    }

    suspend fun removeTagFromAllSnapshots(
        tagName: String,
        resticRepository: ResticRepository,
        metadataRepository: MetadataRepository
    ): Result<Map<String, String>> {
        val normalizedTag = BackupTagRules.normalizeTagName(tagName)
        if (normalizedTag.isEmpty()) return Result.success(emptyMap())

        val selectedRepoKey = _selectedRepository.value
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))
        val repo = getRepositoryByKey(selectedRepoKey)
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))
        val repoPath = repo.path
        val password = getRepositoryPassword(selectedRepoKey)
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))
        val repoId = repo.id
            ?: return Result.failure(Exception(context.getString(R.string.error_repository_password_or_id_not_found)))

        val executionEnvironment = getExecutionEnvironmentVariables(selectedRepoKey)
        val resticOptions = getExecutionResticOptions(selectedRepoKey)

        val beforeSnapshots = resticRepository.getSnapshots(repoPath, password, executionEnvironment, resticOptions)
            .getOrElse { return Result.failure(it) }

        val matchingSpellings = beforeSnapshots
            .asSequence()
            .flatMap { BackupTagRules.filterUserTags(it.tags).asSequence() }
            .filter { it.equals(normalizedTag, ignoreCase = true) }
            .distinct()
            .toList()
        if (matchingSpellings.isEmpty()) return Result.success(emptyMap())

        val result = resticRepository.removeTagsFromAllSnapshots(
            repoPath = repoPath,
            password = password,
            tagNames = matchingSpellings,
            environmentVariables = executionEnvironment,
            resticOptions = resticOptions
        )

        return result.mapCatching { afterSnapshots ->
            val idMap = matchRetaggedSnapshotIds(beforeSnapshots, afterSnapshots)
            idMap.forEach { (oldId, newId) ->
                try {
                    if (!metadataRepository.renameSnapshotMetadata(repoId, oldId, newId)) {
                        Log.w("RepoRepo", "Failed to migrate metadata $oldId -> $newId")
                    }
                } catch (e: Exception) {
                    Log.w("RepoRepo", "Failed to migrate metadata $oldId -> $newId", e)
                }
            }
            val spellingsSet = matchingSpellings.toSet()
            if (afterSnapshots.any { snap -> snap.tags.any { it in spellingsSet } }) {
                throw IllegalStateException(context.getString(R.string.restic_failure_update_tags))
            }
            idMap
        }
    }

    private fun persistRepository(
        existingKey: String?,
        repo: LocalRepository,
        password: String,
        sftpPassword: String,
        sftpKey: String,
        sftpKeyPassphrase: String,
        s3AccessKeyId: String,
        s3SecretAccessKey: String,
        restUsername: String,
        restPassword: String,
        save: Boolean,
        preserveExistingSecretPersistence: Boolean
    ) {
        val key = repositoryKey(repo)
        val existingRepository = existingKey?.let { getRepositoryByKey(it) }
        val persistRepoPassword = if (existingKey != null && preserveExistingSecretPersistence) {
            passwordManager.hasStoredEntry(Secret.REPOSITORY_PASSWORD, existingKey)
        } else {
            save
        }
        val sameBackend = existingRepository?.backendType == repo.backendType
        val sameSftpAuth = repo.backendType != RepositoryBackendType.SFTP ||
            existingRepository?.sftpKeyAuthRequired == repo.sftpKeyAuthRequired
        val persistBackendCredentials = if (existingKey != null && preserveExistingSecretPersistence && sameBackend && sameSftpAuth) {
            when (repo.backendType) {
                RepositoryBackendType.SFTP -> if (repo.sftpKeyAuthRequired) {
                    passwordManager.hasStoredEntry(Secret.SFTP_KEY, existingKey)
                } else {
                    passwordManager.hasStoredEntry(Secret.SFTP_PASSWORD, existingKey)
                }
                RepositoryBackendType.S3 -> hasStoredS3CredentialsEntry(existingKey)
                RepositoryBackendType.REST -> hasStoredRestCredentialsEntry(existingKey)
                else -> save
            }
        } else {
            save
        }
        val persistSftpPassphrase = if (existingKey != null && preserveExistingSecretPersistence && sameBackend && sameSftpAuth) {
            passwordManager.hasStoredEntry(Secret.SFTP_KEY_PASSPHRASE, existingKey) || persistBackendCredentials
        } else {
            save
        }
        if (existingKey != null) {
            replaceRepository(existingKey, repo)
            Secret.entries.forEach { passwordManager.remove(it, existingKey) }
            deleteSftpKeyFile(existingKey)
            if (key != existingKey) {
                Secret.entries.forEach { passwordManager.remove(it, key) }
                deleteSftpKeyFile(key)
            }
        } else {
            saveRepository(repo)
        }
        passwordManager.save(Secret.REPOSITORY_PASSWORD, key, password, persist = persistRepoPassword)

        if (repo.backendType == RepositoryBackendType.SFTP) {
            if (repo.sftpKeyAuthRequired && sftpKey.isNotBlank()) {
                passwordManager.save(Secret.SFTP_KEY, key, sftpKey, persist = persistBackendCredentials)
                if (repo.sftpKeyPassphraseRequired && sftpKeyPassphrase.isNotBlank()) {
                    passwordManager.save(Secret.SFTP_KEY_PASSPHRASE, key, sftpKeyPassphrase, persist = persistSftpPassphrase)
                }
            } else if (!repo.sftpKeyAuthRequired && sftpPassword.isNotBlank()) {
                passwordManager.save(Secret.SFTP_PASSWORD, key, sftpPassword, persist = persistBackendCredentials)
            }
        }

        if (repo.backendType == RepositoryBackendType.S3 && s3AccessKeyId.isNotBlank() && s3SecretAccessKey.isNotBlank()) {
            passwordManager.save(Secret.S3_ACCESS_KEY_ID, key, s3AccessKeyId, persist = persistBackendCredentials)
            passwordManager.save(Secret.S3_SECRET_ACCESS_KEY, key, s3SecretAccessKey, persist = persistBackendCredentials)
        }

        if (repo.backendType == RepositoryBackendType.REST && restUsername.isNotBlank() && restPassword.isNotBlank()) {
            passwordManager.save(Secret.REST_USERNAME, key, restUsername, persist = persistBackendCredentials)
            passwordManager.save(Secret.REST_PASSWORD, key, restPassword, persist = persistBackendCredentials)
        }

        loadRepositories()
        if (existingKey == null) {
            selectRepository(key)
        }
    }

    // Captures stderr separately so callers can inspect the error message,
    // e.g. to distinguish a missing S3 bucket from a wrong password.
    private fun execShellWithCapturedError(command: String): Pair<Shell.Result, String> {
        val stdout = ArrayList<String>()
        val stderr = ArrayList<String>()
        val result = Shell.cmd(command).to(stdout, stderr).exec()
        val errorOutput = stderr.joinToString("\n").trim().ifBlank {
            result.err.joinToString("\n").trim()
        }
        return result to errorOutput
    }

    private fun formatResticError(header: String, exitCode: Int, errorOutput: String): String {
        val details = errorOutput.trim().take(MAX_INITIALIZATION_ERROR_LENGTH)
        val diagnostic = details.ifBlank { "Restic exited with code $exitCode and returned no error details." }
        return "$header (exit code $exitCode)\n\n$diagnostic"
    }

    private fun saveRepository(repository: LocalRepository) {
        val currentJsonSet = prefs.getStringSet(REPOS_KEY, emptySet())?.toMutableSet() ?: mutableSetOf()
        val repoJson = LenientJson.encodeToString(repository)
        currentJsonSet.add(repoJson)
        prefs.edit().putStringSet(REPOS_KEY, currentJsonSet).apply()
    }

    private fun replaceRepository(existingKey: String, repository: LocalRepository) {
        val currentJsonSet = prefs.getStringSet(REPOS_KEY, emptySet()).orEmpty().filterNot {
            try {
                repositoryKey(LenientJson.decodeFromString<LocalRepository>(it)) == existingKey
            } catch (_: Exception) {
                false
            }
        }.toMutableSet()
        currentJsonSet.add(LenientJson.encodeToString(repository))
        val editor = prefs.edit().putStringSet(REPOS_KEY, currentJsonSet)
        if (prefs.getString(SELECTED_REPO_KEY, null) == existingKey) {
            editor.putString(SELECTED_REPO_KEY, repositoryKey(repository))
        }
        editor.apply()
    }

    private fun normalizeRepositoryPath(path: String, backendType: RepositoryBackendType): String {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return trimmed

        return when (backendType) {
            RepositoryBackendType.LOCAL -> trimmed
            RepositoryBackendType.SFTP -> if (trimmed.startsWith("sftp:")) trimmed else "sftp:$trimmed"
            RepositoryBackendType.REST -> if (trimmed.startsWith("rest:")) trimmed else "rest:$trimmed"
            RepositoryBackendType.S3 -> if (trimmed.startsWith("s3:")) trimmed else "s3:$trimmed"
            RepositoryBackendType.RCLONE -> {
                val withoutPrefix = trimmed.removePrefix("rclone:")
                if (trimmed.startsWith("rclone:") && withoutPrefix.contains(":")) {
                    trimmed
                } else {
                    "rclone:$trimmed"
                }
            }
        }
    }

    private fun buildSshBridgeEnvironment(
        baseEnvironmentVariables: Map<String, String>,
        repoPath: String,
        knownHostsFile: File?,
        sftpKeyFilePath: String?,
        sftpPassword: String?,
        sftpKeyPassphrase: String?
    ): Map<String, String> {
        val result = linkedMapOf<String, String>()
        result.putAll(baseEnvironmentVariables)

        SftpRepositorySpec.parse(repoPath)?.let { parsed ->
            result["RESTOID_SSH_HOST"] = parsed.host
            result["RESTOID_SSH_PORT"] = parsed.port
            if (parsed.user.isNotBlank()) {
                result["RESTOID_SSH_USER"] = parsed.user
            }
        }
        if (knownHostsFile != null) {
            result["RESTOID_SSH_KNOWN_HOSTS"] = knownHostsFile.absolutePath
        }
        if (!sftpKeyFilePath.isNullOrBlank()) {
            result["RESTOID_SSH_IDENTITY_FILE"] = sftpKeyFilePath
        }
        if (!sftpPassword.isNullOrBlank()) {
            result["RESTOID_SSH_PASSWORD"] = sftpPassword
        }
        if (!sftpKeyPassphrase.isNullOrBlank()) {
            result[SSH_KEY_PASSPHRASE_ENV] = sftpKeyPassphrase
        }
        return result
    }

    private fun ensureSftpKnownHostsFile(): Result<File> {
        val sshDir = File(context.filesDir, "ssh")
        val knownHostsFile = File(sshDir, "known_hosts")

        return runCatching {
            if (!sshDir.exists() && !sshDir.mkdirs()) {
                throw IllegalStateException(context.getString(R.string.repo_error_sftp_known_hosts_setup_failed))
            }
            if (!knownHostsFile.exists() && !knownHostsFile.createNewFile()) {
                throw IllegalStateException(context.getString(R.string.repo_error_sftp_known_hosts_setup_failed))
            }

            sshDir.setExecutable(true, true)
            sshDir.setReadable(true, true)
            sshDir.setWritable(true, true)
            knownHostsFile.setReadable(true, true)
            knownHostsFile.setWritable(true, true)

            knownHostsFile
        }
    }

    private fun ensureSftpKeyFile(repositoryKey: String, sftpKey: String?): Result<File?> {
        if (sftpKey.isNullOrBlank()) return Result.success(null)

        val keysDir = File(context.filesDir, "sftp-keys")
        val keyFile = sftpKeyFileForRepository(repositoryKey)

        return runCatching {
            if (!keysDir.exists() && !keysDir.mkdirs()) {
                throw IllegalStateException(context.getString(R.string.repo_error_sftp_key_storage_failed))
            }
            if (!keyFile.exists() && !keyFile.createNewFile()) {
                throw IllegalStateException(context.getString(R.string.repo_error_sftp_key_storage_failed))
            }

            keyFile.writeText(sftpKey.trimEnd() + "\n")

            keysDir.setExecutable(true, true)
            keysDir.setReadable(true, true)
            keysDir.setWritable(true, true)
            
            // Owner read/write only
            keyFile.setReadable(false, false)
            keyFile.setWritable(false, false)
            keyFile.setExecutable(false, false)
            keyFile.setReadable(true, true)
            keyFile.setWritable(true, true)

            keyFile
        }
    }

    private fun deleteSftpKeyFile(repositoryKey: String) {
        val keyFile = sftpKeyFileForRepository(repositoryKey)
        if (keyFile.exists()) {
            keyFile.delete()
        }
    }

    private fun sftpKeyFileForRepository(repositoryKey: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(repositoryKey.toByteArray())
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        return File(File(context.filesDir, "sftp-keys"), "${hash.take(32)}_id")
    }

    private fun readKnownHostEntries(file: File): List<String> {
        if (!file.exists()) return emptyList()

        return runCatching {
            file.readLines()
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("#") }
        }.getOrDefault(emptyList())
    }

    private fun parseFingerprintFromKnownHostEntry(entry: String): String? {
        val parts = entry.split(Regex("\\s+"))
        if (parts.size < 3) return null

        val keyTypeIndex = if (parts.firstOrNull()?.startsWith("@") == true) 2 else 1
        val keyIndex = keyTypeIndex + 1
        if (parts.size <= keyIndex) return null

        val algorithm = parts[keyTypeIndex]
        val keyBase64 = parts[keyIndex]
        val decoded = runCatching { Base64.getDecoder().decode(keyBase64) }.getOrNull() ?: return null
        val digest = MessageDigest.getInstance("SHA-256").digest(decoded)
        val fingerprint = Base64.getEncoder().withoutPadding().encodeToString(digest)

        return "$algorithm SHA256:$fingerprint"
    }

    private fun buildSftpEndpointLabel(path: String): String {
        if (path.startsWith("sftp://")) {
            val withoutScheme = path.removePrefix("sftp://")
            val authority = withoutScheme.substringBefore('/')
            return authority.substringAfterLast('@', authority).removeSuffix(":22")
        }

        val withoutScheme = path.removePrefix("sftp:")
        val authority = withoutScheme.substringBefore(":/")
        val hostPort = authority.substringAfterLast('@', authority)

        if (hostPort.startsWith("[")) {
            val closingBracket = hostPort.indexOf(']')
            if (closingBracket > 0) {
                return hostPort.substring(0, closingBracket + 1)
            }
        }

        return hostPort.substringBefore(':')
    }

    fun getRcloneConfigFile(): File {
        return File(File(context.filesDir, "rclone"), "rclone.conf")
    }

    fun hasRcloneConfig(): Boolean = getRcloneConfigFile().exists()

    fun readRcloneConfigContent(): Result<String?> {
        val file = getRcloneConfigFile()
        if (!file.exists()) return Result.success(null)
        if (!file.canRead()) {
            chownRcloneConfigToApp(context.filesDir)
        }
        return runCatching { file.readText() }
            .onFailure { Log.w("RepositoriesRepository", "Failed to read rclone.conf", it) }
    }

    fun getRcloneConfigContent(): String? = readRcloneConfigContent().getOrNull()

    fun saveRcloneConfig(content: String): Result<Unit> {
        return runCatching {
            val file = getRcloneConfigFile()
            file.parentFile?.mkdirs()
            val atomicFile = android.util.AtomicFile(file)
            val out = atomicFile.startWrite()
            try {
                out.write(content.toByteArray(Charsets.UTF_8))
                atomicFile.finishWrite(out)
            } catch (e: Throwable) {
                atomicFile.failWrite(out)
                throw e
            }
        }
    }

    fun deleteRcloneConfig(): Boolean {
        return getRcloneConfigFile().delete()
    }

    fun readRcloneRemotesWithTypes(): Map<String, String?> {
        val content = getRcloneConfigContent() ?: return emptyMap()
        return parseRcloneRemotesWithTypes(content)
    }

    fun getRcloneRemotes(): List<String> = readRcloneRemotesWithTypes().keys.toList()

    fun extractRcloneRemote(path: String): String? {
        val withoutPrefix = path.trim().removePrefix("rclone:")
        return if (withoutPrefix.contains(":")) {
            withoutPrefix.substringBefore(":").trim().ifEmpty { null }
        } else {
            null
        }
    }

    fun getRcloneRemoteType(remoteName: String): String? {
        return readRcloneRemotesWithTypes()[remoteName.trim()]
    }

    fun isRemoteRepository(repository: LocalRepository?): Boolean {
        val isRcloneLocal = if (repository?.backendType == RepositoryBackendType.RCLONE) {
            val remote = extractRcloneRemote(repository.path)
            val type = remote?.let { getRcloneRemoteType(it) }
            type.equals("local", ignoreCase = true)
        } else {
            false
        }
        return isRemoteBackend(repository?.backendType, isRcloneLocal)
    }
}

internal fun parseRcloneRemotesWithTypes(content: String): Map<String, String?> {
    val remotes = linkedMapOf<String, String?>()
    var currentSection: String? = null
    for (line in content.lineSequence()) {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) continue
        if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.indexOf(']') == trimmed.lastIndex) {
            val sectionName = trimmed.substring(1, trimmed.lastIndex).trim()
            if (sectionName.isNotEmpty()) {
                currentSection = sectionName
                remotes.putIfAbsent(sectionName, null)
            } else {
                currentSection = null
            }
        } else if (currentSection != null && remotes[currentSection] == null) {
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0 && trimmed.substring(0, eqIdx).trim().equals("type", ignoreCase = true)) {
                remotes[currentSection] = trimmed.substring(eqIdx + 1).trim()
            }
        }
    }
    return remotes
}

internal fun buildRestoreMetadataCopyCommand(
    tempRestoreDir: File,
    finalMetadataParentDir: File,
    uid: Int,
    isRoot: Boolean
): String {
    val srcDir = shellQuote(tempRestoreDir.absolutePath)
    val src = shellQuote("${tempRestoreDir.absolutePath}/.")
    val dest = shellQuote("${finalMetadataParentDir.absolutePath}/")
    val destDir = shellQuote(finalMetadataParentDir.absolutePath)
    return if (isRoot) {
        "cp -a $src $dest; _cp_rc=\$?; chown -R $uid:$uid $destDir; _chown_rc=\$?; chmod -R u+rwX $destDir; _chmod_rc=\$?; rm -rf $srcDir >/dev/null 2>&1 || true; [ \"\$_cp_rc\" -eq 0 ] && [ \"\$_chown_rc\" -eq 0 ] && [ \"\$_chmod_rc\" -eq 0 ]"
    } else {
        "chmod -R u+rwX $srcDir; _src_rc=\$?; cp -a $src $dest; _cp_rc=\$?; chmod -R u+rwX $destDir; _chmod_rc=\$?; [ \"\$_src_rc\" -eq 0 ] && [ \"\$_cp_rc\" -eq 0 ] && [ \"\$_chmod_rc\" -eq 0 ]"
    }
}

// Legacy migration (pre-1.0 SFTP repos persisted OpenSSH `sftp.args`, which restic rejects next to the
// ssh-bridge `sftp.command`); remove in v1.8.0. Returns the rewritten set, or null when nothing changed.
internal fun stripLegacySftpArgs(storedRepositories: Set<String>): Set<String>? {
    if (storedRepositories.none { "sftp.args" in it }) return null
    var changed = false
    val migrated = storedRepositories.mapTo(linkedSetOf()) { raw ->
        val repository = runCatching { LenientJson.decodeFromString<LocalRepository>(raw) }.getOrNull()
        if (repository?.backendType != RepositoryBackendType.SFTP || "sftp.args" !in repository.resticOptions) {
            raw
        } else {
            changed = true
            LenientJson.encodeToString(repository.copy(resticOptions = repository.resticOptions - "sftp.args"))
        }
    }
    return migrated.takeIf { changed }
}
