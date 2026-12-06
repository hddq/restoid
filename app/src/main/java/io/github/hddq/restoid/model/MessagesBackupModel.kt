package io.github.hddq.restoid.model

import kotlinx.serialization.Serializable
import java.security.MessageDigest

@Serializable
data class MessagesBackupArchive(
    val version: Int = 1,
    val countryIso: String? = null,
    val sms: List<BackedUpSmsEntry> = emptyList(),
    val mms: List<BackedUpMmsEntry> = emptyList()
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
    val errorCode: Int? = null
)

@Serializable
data class BackedUpMmsAddress(
    val address: String,
    val type: Int,
    val charset: Int? = null
)

@Serializable
data class BackedUpMmsPart(
    val seq: Int? = null,
    val contentType: String,
    val name: String? = null,
    val charset: Int? = null,
    val contentId: String? = null,
    val contentLocation: String? = null,
    val filename: String? = null,
    val text: String? = null,
    val attachmentFile: String? = null,
    val sha256: String? = null,
    val sizeBytes: Long? = null
)

@Serializable
data class BackedUpMmsEntry(
    val msgBox: Int,
    val dateSeconds: Long,
    val dateSentSeconds: Long? = null,
    val messageType: Int? = null,
    val contentType: String? = null,
    val subject: String? = null,
    val subjectCharset: Int? = null,
    val read: Int? = null,
    val seen: Int? = null,
    val locked: Int? = null,
    val version: Int? = null,
    val messageSize: Int? = null,
    val textOnly: Int? = null,
    val transactionId: String? = null,
    val messageId: String? = null,
    val expiry: Long? = null,
    val priority: Int? = null,
    val addresses: List<BackedUpMmsAddress> = emptyList(),
    val parts: List<BackedUpMmsPart> = emptyList()
)

private const val MMS_INSERT_ADDRESS_TOKEN = "insert-address-token"
private const val MILLIS_THRESHOLD = 10_000_000_000L

internal fun normalizeMmsTimestampSeconds(raw: Long): Long =
    if (raw > MILLIS_THRESHOLD) raw / 1000L else raw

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

internal fun sha256Hex(value: String): String =
    bytesToHex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)))

internal fun bytesToHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
    for (b in bytes) {
        append(HEX_CHARS[(b.toInt() ushr 4) and 0x0F])
        append(HEX_CHARS[b.toInt() and 0x0F])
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

internal fun buildMmsDedupKey(
    addresses: Collection<String>,
    dateSeconds: Long,
    msgBox: Int,
    subject: String?,
    partFingerprints: Collection<String>,
    defaultCountryIso: String? = null,
    e164Formatter: ((String, String) -> String?)? = null
): String {
    val normalizedAddresses = addresses
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.equals(MMS_INSERT_ADDRESS_TOKEN, ignoreCase = true) }
        .map { normalizeMessageAddressForDedup(it, defaultCountryIso, e164Formatter) }
        .filter { it.isNotEmpty() }
        .distinct()
        .sorted()
        .joinToString(",")
    val normalizedParts = partFingerprints
        .asSequence()
        .filter { it.isNotEmpty() }
        .sorted()
        .joinToString(";")
    val contentHash = sha256Hex("${subject.orEmpty()}|$normalizedParts")
    return "mms|$normalizedAddresses|${normalizeMmsTimestampSeconds(dateSeconds)}|$msgBox|$contentHash"
}

internal fun BackedUpMmsPart.toDedupFingerprint(): String? {
    val ct = contentType.trim().lowercase()
    if (ct == "application/smil") return null
    return when {
        !sha256.isNullOrBlank() -> "bin:$ct:$sha256"
        !text.isNullOrEmpty() -> "txt:$ct:${sha256Hex(text)}"
        else -> "part:$ct:${name.orEmpty()}"
    }
}

internal fun BackedUpMmsEntry.toDedupKey(
    defaultCountryIso: String? = null,
    e164Formatter: ((String, String) -> String?)? = null
): String = buildMmsDedupKey(
    addresses = addresses.map { it.address },
    dateSeconds = dateSeconds,
    msgBox = msgBox,
    subject = subject,
    partFingerprints = parts.mapNotNull { it.toDedupFingerprint() },
    defaultCountryIso = defaultCountryIso,
    e164Formatter = e164Formatter
)
