package io.github.hddq.restoid.data

import android.content.Context
import android.content.SharedPreferences
import io.github.hddq.restoid.util.CryptoHelper

/** Stored secret kinds; [prefix] + repository key is the SharedPreferences key and must never change. */
enum class Secret(val prefix: String) {
    REPOSITORY_PASSWORD(""),
    SFTP_PASSWORD("sftp_ssh_password::"),
    SFTP_KEY("sftp_ssh_key::"),
    SFTP_KEY_PASSPHRASE("sftp_ssh_key_passphrase::"),
    REST_USERNAME("rest_http_username::"),
    REST_PASSWORD("rest_http_password::"),
    S3_ACCESS_KEY_ID("s3_access_key_id::"),
    S3_SECRET_ACCESS_KEY("s3_secret_access_key::"),
}

class PasswordManager(context: Context) {

    private val lock = Any()
    private val temporaryPasswords = mutableMapOf<String, String>()

    private val prefs: SharedPreferences = context.getSharedPreferences("repository_passwords_native", Context.MODE_PRIVATE)

    /** Keeps [value] in memory; also persists it encrypted when [persist] is true. */
    fun save(secret: Secret, repositoryKey: String, value: String, persist: Boolean = true) {
        val key = secret.prefix + repositoryKey
        val encrypted = if (persist) CryptoHelper.encrypt(value) else null
        synchronized(lock) {
            temporaryPasswords[key] = value
            if (encrypted != null) prefs.edit().putString(key, encrypted).apply()
        }
    }

    fun get(secret: Secret, repositoryKey: String): String? {
        val key = secret.prefix + repositoryKey
        synchronized(lock) { temporaryPasswords[key] }?.let { return it }
        return decryptStored(key)
    }

    fun has(secret: Secret, repositoryKey: String): Boolean {
        synchronized(lock) {
            if (temporaryPasswords.containsKey(secret.prefix + repositoryKey)) return true
        }
        return hasStored(secret, repositoryKey)
    }

    /**
     * A stored entry is not an available credential while KeyStore is unavailable.
     * Callers that only need to know whether an entry exists use [hasStoredEntry] instead.
     */
    fun hasStored(secret: Secret, repositoryKey: String): Boolean =
        decryptStored(secret.prefix + repositoryKey) != null

    /** Checks whether an encrypted entry exists in storage, regardless of whether decryption succeeds. */
    fun hasStoredEntry(secret: Secret, repositoryKey: String): Boolean {
        synchronized(lock) {
            return prefs.contains(secret.prefix + repositoryKey)
        }
    }

    fun remove(secret: Secret, repositoryKey: String) {
        val key = secret.prefix + repositoryKey
        synchronized(lock) {
            temporaryPasswords.remove(key)
            prefs.edit().remove(key).apply()
        }
    }

    fun clearTemporaryPasswords() {
        synchronized(lock) {
            temporaryPasswords.clear()
        }
    }

    private fun decryptStored(key: String): String? {
        val encrypted = synchronized(lock) { prefs.getString(key, null) } ?: return null
        return when (val result = CryptoHelper.decryptDetailed(encrypted)) {
            is CryptoHelper.DecryptionResult.Success -> result.value
            is CryptoHelper.DecryptionResult.Invalid -> {
                // Cannot decrypt stored password (e.g. keystore changed after backup restore or corrupted).
                // Only clean up if the stored entry still matches the failed value to avoid deleting a concurrent user save.
                synchronized(lock) {
                    if (prefs.getString(key, null) == encrypted) {
                        prefs.edit().remove(key).apply()
                    }
                }
                null
            }
            // Temporary KeyStore / system error; do NOT delete the stored password, as it may be recoverable later.
            is CryptoHelper.DecryptionResult.FailedTemporarily -> null
        }
    }
}
