package io.github.hddq.restoid.model

import kotlinx.serialization.Serializable
import java.security.MessageDigest

@Serializable
data class MessagesBackupArchive(
    val version: Int = 1,
    val countryIso: String? = null,
    val sms: List<BackedUpSmsEntry> = emptyList()
)

@Serializable
data class BackedUpSmsEntry(
    val address: String? = null,
    val body: String? = null,
    val date: Long,
    val dateSent: Long? = null,
    val type: Int,
    val read: Int? = null,
    val seen: Int? = null,
    val status: Int? = null,
    val locked: Int? = null,
    val subject: String? = null,
    val protocol: Int? = null,
    val serviceCenter: String? = null,
    val replyPathPresent: Int? = null,
    val errorCode: Int? = null,
    val restricted: Int? = null
)

internal fun normalizeMessageAddressForDedup(
    address: String?,
    defaultCountryIso: String? = null,
    e164Formatter: ((String, String) -> String?)? = null
): String {
    val trimmed = address?.trim().orEmpty()
    if (trimmed.isEmpty()) return ""
    if (trimmed.any { it.isLetter() } || '@' in trimmed) {
        return trimmed.lowercase()
    }
    return normalizePhoneForDedup(trimmed, defaultCountryIso, e164Formatter).ifEmpty { trimmed }
}

internal fun sha256Hex(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return buildString(digest.size * 2) {
        for (b in digest) {
            append(HEX_CHARS[(b.toInt() ushr 4) and 0x0F])
            append(HEX_CHARS[b.toInt() and 0x0F])
        }
    }
}

private val HEX_CHARS = charArrayOf(
    '0', '1', '2', '3', '4', '5', '6', '7',
    '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
)

internal fun buildSmsDedupKey(
    address: String?,
    date: Long,
    type: Int,
    body: String?,
    defaultCountryIso: String? = null,
    e164Formatter: ((String, String) -> String?)? = null
): String {
    val normalizedAddress = normalizeMessageAddressForDedup(address, defaultCountryIso, e164Formatter)
    val bodyHash = sha256Hex(body.orEmpty())
    return "sms|$normalizedAddress|$date|$type|$bodyHash"
}

internal fun BackedUpSmsEntry.toDedupKey(
    defaultCountryIso: String? = null,
    e164Formatter: ((String, String) -> String?)? = null
): String = buildSmsDedupKey(
    address = address,
    date = date,
    type = type,
    body = body,
    defaultCountryIso = defaultCountryIso,
    e164Formatter = e164Formatter
)
