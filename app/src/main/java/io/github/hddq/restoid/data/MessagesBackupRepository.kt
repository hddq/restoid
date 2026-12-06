package io.github.hddq.restoid.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Telephony
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import io.github.hddq.restoid.model.BackedUpMmsAddress
import io.github.hddq.restoid.model.BackedUpMmsEntry
import io.github.hddq.restoid.model.BackedUpMmsPart
import io.github.hddq.restoid.model.BackedUpSmsEntry
import io.github.hddq.restoid.model.MessagesBackupArchive
import io.github.hddq.restoid.model.buildMmsDedupKey
import io.github.hddq.restoid.model.buildMmsPartDedupFingerprint
import io.github.hddq.restoid.model.buildSmsDedupKey
import io.github.hddq.restoid.model.bytesToHex
import io.github.hddq.restoid.model.normalizeMessageAddressForDedup
import io.github.hddq.restoid.model.normalizeMmsTimestampSeconds
import io.github.hddq.restoid.model.toDedupKey
import io.github.hddq.restoid.util.PrettyLenientJson
import io.github.hddq.restoid.util.getIntOrNull
import io.github.hddq.restoid.util.getLongOrNull
import io.github.hddq.restoid.util.getStringOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Locale

data class ExportedMessagesResult(
    val smsCount: Int,
    val mmsCount: Int,
    val attachmentCount: Int,
    val totalSizeBytes: Long,
    val outputDir: File
)

data class ImportedMessagesResult(
    val restoredCount: Int,
    val skippedCount: Int,
    val failedCount: Int
)

class MessagesBackupRepository(
    private val context: Context,
    private val smsRoleManager: SmsRoleManager = SmsRoleManager(context)
) {

    fun hasReadSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    fun isDefaultSmsApp(): Boolean = smsRoleManager.isDefaultSmsApp()

    fun canAutoSwapDefaultSmsRole(): Boolean = smsRoleManager.canAutoSwapRole()

    suspend fun exportMessages(
        outputDir: File,
        includeMms: Boolean = true,
        shouldStop: () -> Boolean = { false }
    ): ExportedMessagesResult = withContext(Dispatchers.IO) {
        outputDir.deleteRecursively()
        outputDir.mkdirs()

        val smsEntries = exportSmsEntries(shouldStop)
        val exportedAttachmentHashes = HashSet<String>()
        val mmsEntries = if (includeMms && !shouldStop()) {
            exportMmsEntries(outputDir, exportedAttachmentHashes, shouldStop)
        } else {
            emptyList()
        }

        val archive = MessagesBackupArchive(
            version = 1,
            countryIso = resolveDeviceCountryIso(),
            sms = smsEntries,
            mms = mmsEntries
        )
        val archiveFile = File(outputDir, MESSAGES_FILE_NAME)
        archiveFile.writeText(PrettyLenientJson.encodeToString(archive))

        val totalSizeBytes = outputDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        ExportedMessagesResult(
            smsCount = smsEntries.size,
            mmsCount = mmsEntries.size,
            attachmentCount = exportedAttachmentHashes.size,
            totalSizeBytes = totalSizeBytes,
            outputDir = outputDir
        )
    }

    private fun exportSmsEntries(shouldStop: () -> Boolean): List<BackedUpSmsEntry> {
        val entries = mutableListOf<BackedUpSmsEntry>()
        val cursor = context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            null,
            null,
            null,
            "${Telephony.Sms.DATE} ASC"
        ) ?: throw IllegalStateException("SMS query returned null cursor")

        cursor.use { c ->
            val addressIdx = c.getColumnIndex(Telephony.Sms.ADDRESS)
            val bodyIdx = c.getColumnIndex(Telephony.Sms.BODY)
            val dateIdx = c.getColumnIndex(Telephony.Sms.DATE)
            val dateSentIdx = c.getColumnIndex(Telephony.Sms.DATE_SENT)
            val typeIdx = c.getColumnIndex(Telephony.Sms.TYPE)
            val readIdx = c.getColumnIndex(Telephony.Sms.READ)
            val seenIdx = c.getColumnIndex(Telephony.Sms.SEEN)
            val statusIdx = c.getColumnIndex(Telephony.Sms.STATUS)
            val lockedIdx = c.getColumnIndex(Telephony.Sms.LOCKED)
            val subjectIdx = c.getColumnIndex(Telephony.Sms.SUBJECT)
            val protocolIdx = c.getColumnIndex(Telephony.Sms.PROTOCOL)
            val serviceCenterIdx = c.getColumnIndex(Telephony.Sms.SERVICE_CENTER)
            val replyPathIdx = c.getColumnIndex(Telephony.Sms.REPLY_PATH_PRESENT)
            val errorCodeIdx = c.getColumnIndex(Telephony.Sms.ERROR_CODE)

            while (c.moveToNext() && !shouldStop()) {
                val date = c.getLongOrNull(dateIdx) ?: continue
                val type = c.getIntOrNull(typeIdx) ?: continue
                entries.add(
                    BackedUpSmsEntry(
                        address = c.getStringOrNull(addressIdx),
                        body = c.getStringOrNull(bodyIdx),
                        date = date,
                        dateSent = c.getLongOrNull(dateSentIdx),
                        type = type,
                        read = c.getIntOrNull(readIdx),
                        seen = c.getIntOrNull(seenIdx),
                        status = c.getIntOrNull(statusIdx),
                        locked = c.getIntOrNull(lockedIdx),
                        subject = c.getStringOrNull(subjectIdx),
                        protocol = c.getIntOrNull(protocolIdx),
                        serviceCenter = c.getStringOrNull(serviceCenterIdx),
                        replyPathPresent = c.getIntOrNull(replyPathIdx),
                        errorCode = c.getIntOrNull(errorCodeIdx)
                    )
                )
            }
        }
        return entries
    }

    private fun exportMmsEntries(
        outputDir: File,
        exportedAttachmentHashes: MutableSet<String>,
        shouldStop: () -> Boolean
    ): List<BackedUpMmsEntry> {
        val entries = mutableListOf<BackedUpMmsEntry>()
        val attachmentsDir = File(outputDir, ATTACHMENTS_DIR_NAME)
        val threadRecipientsById = loadThreadRecipientsById()
        val cursor = context.contentResolver.query(
            Telephony.Mms.CONTENT_URI,
            null,
            null,
            null,
            "${Telephony.Mms.DATE} ASC"
        ) ?: throw IllegalStateException("MMS query returned null cursor")

        cursor.use { c ->
            val idIdx = c.getColumnIndex(Telephony.Mms._ID)
            val threadIdIdx = c.getColumnIndex(Telephony.Mms.THREAD_ID)
            val msgBoxIdx = c.getColumnIndex(Telephony.Mms.MESSAGE_BOX)
            val dateIdx = c.getColumnIndex(Telephony.Mms.DATE)
            val dateSentIdx = c.getColumnIndex(Telephony.Mms.DATE_SENT)
            val mTypeIdx = c.getColumnIndex(Telephony.Mms.MESSAGE_TYPE)
            val ctIdx = c.getColumnIndex(Telephony.Mms.CONTENT_TYPE)
            val subIdx = c.getColumnIndex(Telephony.Mms.SUBJECT)
            val subCsIdx = c.getColumnIndex(Telephony.Mms.SUBJECT_CHARSET)
            val readIdx = c.getColumnIndex(Telephony.Mms.READ)
            val seenIdx = c.getColumnIndex(Telephony.Mms.SEEN)
            val lockedIdx = c.getColumnIndex(Telephony.Mms.LOCKED)
            val vIdx = c.getColumnIndex(Telephony.Mms.MMS_VERSION)
            val mSizeIdx = c.getColumnIndex(Telephony.Mms.MESSAGE_SIZE)
            val textOnlyIdx = c.getColumnIndex(Telephony.Mms.TEXT_ONLY)
            val trIdIdx = c.getColumnIndex(Telephony.Mms.TRANSACTION_ID)
            val mIdIdx = c.getColumnIndex(Telephony.Mms.MESSAGE_ID)
            val expIdx = c.getColumnIndex(Telephony.Mms.EXPIRY)
            val priIdx = c.getColumnIndex(Telephony.Mms.PRIORITY)

            while (c.moveToNext() && !shouldStop()) {
                val mmsId = c.getLongOrNull(idIdx) ?: continue
                val threadId = c.getLongOrNull(threadIdIdx)
                val msgBox = c.getIntOrNull(msgBoxIdx) ?: continue
                val rawDate = c.getLongOrNull(dateIdx) ?: continue
                val rawDateSent = c.getLongOrNull(dateSentIdx)
                val addresses = queryMmsAddresses(mmsId)
                val parts = queryMmsParts(mmsId, attachmentsDir, exportedAttachmentHashes, shouldStop)
                if (shouldStop()) break
                if (addresses.isEmpty() && parts.isEmpty()) continue

                entries.add(
                    BackedUpMmsEntry(
                        msgBox = msgBox,
                        dateSeconds = normalizeMmsTimestampSeconds(rawDate),
                        dateSentSeconds = rawDateSent?.takeIf { it > 0L }?.let(::normalizeMmsTimestampSeconds),
                        messageType = c.getIntOrNull(mTypeIdx),
                        contentType = c.getStringOrNull(ctIdx),
                        subject = c.getStringOrNull(subIdx),
                        subjectCharset = c.getIntOrNull(subCsIdx),
                        read = c.getIntOrNull(readIdx),
                        seen = c.getIntOrNull(seenIdx),
                        locked = c.getIntOrNull(lockedIdx),
                        version = c.getIntOrNull(vIdx),
                        messageSize = c.getIntOrNull(mSizeIdx),
                        textOnly = c.getIntOrNull(textOnlyIdx),
                        transactionId = c.getStringOrNull(trIdIdx),
                        messageId = c.getStringOrNull(mIdIdx),
                        expiry = c.getLongOrNull(expIdx),
                        priority = c.getIntOrNull(priIdx),
                        threadRecipients = threadId?.let { threadRecipientsById[it] }?.takeIf { it.isNotEmpty() },
                        addresses = addresses,
                        parts = parts
                    )
                )
            }
        }
        return entries
    }

    private fun loadThreadRecipientsById(): Map<Long, List<String>> {
        val canonicalById = HashMap<Long, String>()
        try {
            context.contentResolver.query(
                Uri.parse("content://mms-sms/canonical-addresses"),
                arrayOf("_id", "address"),
                null,
                null,
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLongOrNull(0) ?: continue
                    val addr = c.getStringOrNull(1)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    canonicalById[id] = addr
                }
            }
        } catch (_: Throwable) {
            // Best-effort lookup; falls back to MMS address headers.
        }
        if (canonicalById.isEmpty()) return emptyMap()

        val result = HashMap<Long, List<String>>()
        try {
            context.contentResolver.query(
                Uri.parse("content://mms-sms/conversations?simple=true"),
                arrayOf("_id", "recipient_ids"),
                null,
                null,
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val threadId = c.getLongOrNull(0) ?: continue
                    val recipientIds = c.getStringOrNull(1)?.trim().orEmpty()
                    if (recipientIds.isEmpty()) continue
                    val addresses = recipientIds.split(' ')
                        .mapNotNull { it.trim().toLongOrNull()?.let(canonicalById::get) }
                        .filter { it.isNotEmpty() && !it.equals(MMS_INSERT_ADDRESS_TOKEN, ignoreCase = true) }
                        .distinct()
                    if (addresses.isNotEmpty()) {
                        result[threadId] = addresses
                    }
                }
            }
        } catch (_: Throwable) {
            // Best-effort lookup; falls back to MMS address headers.
        }
        return result
    }

    private fun queryMmsAddresses(mmsId: Long): List<BackedUpMmsAddress> {
        val uri = Uri.parse("content://mms/$mmsId/addr")
        val addresses = mutableListOf<BackedUpMmsAddress>()
        val cursor = context.contentResolver.query(
            uri,
            arrayOf(Telephony.Mms.Addr.ADDRESS, Telephony.Mms.Addr.TYPE, Telephony.Mms.Addr.CHARSET),
            null,
            null,
            null
        ) ?: throw IllegalStateException("MMS addresses query returned null cursor for message $mmsId")

        cursor.use { c ->
            while (c.moveToNext()) {
                val address = c.getStringOrNull(0)?.trim() ?: continue
                if (address.isEmpty() || address.equals(MMS_INSERT_ADDRESS_TOKEN, ignoreCase = true)) continue
                val type = c.getIntOrNull(1) ?: continue
                val charset = c.getIntOrNull(2)
                addresses.add(BackedUpMmsAddress(address = address, type = type, charset = charset))
            }
        }
        return addresses
    }

    private fun queryMmsParts(
        mmsId: Long,
        attachmentsDir: File,
        exportedAttachmentHashes: MutableSet<String>,
        shouldStop: () -> Boolean
    ): List<BackedUpMmsPart> {
        val uri = Uri.parse("content://mms/$mmsId/part")
        val parts = mutableListOf<BackedUpMmsPart>()
        val cursor = context.contentResolver.query(
            uri,
            arrayOf(
                Telephony.Mms.Part._ID,
                Telephony.Mms.Part.SEQ,
                Telephony.Mms.Part.CONTENT_TYPE,
                Telephony.Mms.Part.NAME,
                Telephony.Mms.Part.CHARSET,
                Telephony.Mms.Part.CONTENT_ID,
                Telephony.Mms.Part.CONTENT_LOCATION,
                Telephony.Mms.Part.FILENAME,
                Telephony.Mms.Part._DATA,
                Telephony.Mms.Part.TEXT
            ),
            null,
            null,
            null
        ) ?: throw IllegalStateException("MMS parts query returned null cursor for message $mmsId")

        cursor.use { c ->
            while (c.moveToNext() && !shouldStop()) {
                val partId = c.getLongOrNull(0) ?: continue
                val seq = c.getIntOrNull(1)
                val contentType = c.getStringOrNull(2)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val name = c.getStringOrNull(3)
                val charset = c.getIntOrNull(4)
                val contentId = c.getStringOrNull(5)
                val contentLocation = c.getStringOrNull(6)
                val filename = c.getStringOrNull(7)
                val dataPath = c.getStringOrNull(8)
                val text = c.getStringOrNull(9)

                val isBinaryPart = !dataPath.isNullOrBlank() ||
                    (!contentType.equals("text/plain", ignoreCase = true) &&
                        !contentType.equals("application/smil", ignoreCase = true))

                var attachmentRelativePath: String? = null
                var sha256: String? = null
                var sizeBytes: Long? = null

                if (isBinaryPart) {
                    val exported = exportMmsPartBinary(
                        partId = partId,
                        contentType = contentType,
                        suggestedName = filename ?: name,
                        attachmentsDir = attachmentsDir,
                        hasTextFallback = text != null,
                        shouldStop = shouldStop
                    )
                    if (shouldStop()) break
                    if (exported != null) {
                        attachmentRelativePath = exported.relativePath
                        sha256 = exported.sha256
                        sizeBytes = exported.sizeBytes
                        exportedAttachmentHashes.add(exported.sha256)
                    } else if (text == null) {
                        continue
                    }
                }

                parts.add(
                    BackedUpMmsPart(
                        seq = seq,
                        contentType = contentType,
                        name = name,
                        charset = charset,
                        contentId = contentId,
                        contentLocation = contentLocation,
                        filename = filename,
                        text = if (attachmentRelativePath == null) text else null,
                        attachmentFile = attachmentRelativePath,
                        sha256 = sha256,
                        sizeBytes = sizeBytes
                    )
                )
            }
        }
        return parts
    }

    private data class ExportedBinaryPart(
        val relativePath: String,
        val sha256: String,
        val sizeBytes: Long
    )

    private fun exportMmsPartBinary(
        partId: Long,
        contentType: String,
        suggestedName: String?,
        attachmentsDir: File,
        hasTextFallback: Boolean,
        shouldStop: () -> Boolean
    ): ExportedBinaryPart? {
        val partUri = Uri.parse("content://mms/part/$partId")
        val inputStream = try {
            context.contentResolver.openInputStream(partUri)
        } catch (e: Exception) {
            if (hasTextFallback) return null
            throw IllegalStateException("Failed to open MMS attachment part $partId ($contentType)", e)
        }
        if (inputStream == null) {
            if (hasTextFallback) return null
            throw IllegalStateException("MMS attachment stream returned null for part $partId ($contentType)")
        }
        if (!attachmentsDir.exists()) {
            attachmentsDir.mkdirs()
        }
        val tempFile = File.createTempFile("mms-part-", ".tmp", attachmentsDir)
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            inputStream.use { rawIn ->
                DigestInputStream(rawIn, digest).use { dis ->
                    FileOutputStream(tempFile).use { out ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            if (shouldStop()) {
                                tempFile.delete()
                                return null
                            }
                            val read = dis.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            totalBytes += read
                        }
                    }
                }
            }
            if (totalBytes == 0L) {
                tempFile.delete()
                return null
            }
            val hash = bytesToHex(digest.digest())
            val ext = resolveAttachmentExtension(contentType, suggestedName)
            val fileName = if (ext.isNotEmpty()) "$hash.$ext" else hash
            val targetFile = File(attachmentsDir, fileName)
            if (targetFile.exists()) {
                tempFile.delete()
            } else if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            ExportedBinaryPart(
                relativePath = "$ATTACHMENTS_DIR_NAME/$fileName",
                sha256 = hash,
                sizeBytes = totalBytes
            )
        } catch (e: Exception) {
            tempFile.delete()
            if (hasTextFallback) {
                android.util.Log.w(TAG, "Failed to export MMS part $partId ($contentType), using text fallback", e)
                null
            } else {
                throw IllegalStateException("Failed to export MMS attachment part $partId ($contentType)", e)
            }
        }
    }

    suspend fun importMessages(
        inputDir: File,
        includeMms: Boolean = true,
        shouldStop: () -> Boolean = { false },
        onMessageProcessed: (processed: Int, total: Int, label: String?) -> Unit = { _, _, _ -> }
    ): ImportedMessagesResult = withContext(Dispatchers.IO) {
        val archiveFile = File(inputDir, MESSAGES_FILE_NAME)
        require(archiveFile.exists()) { "Messages backup file not found: ${archiveFile.absolutePath}" }

        val archive = PrettyLenientJson.decodeFromString<MessagesBackupArchive>(archiveFile.readText())
        val mmsToImport = if (includeMms) archive.mms else emptyList()
        val totalItems = archive.sms.size + mmsToImport.size
        if (totalItems == 0) {
            return@withContext ImportedMessagesResult(0, 0, 0)
        }

        smsRoleManager.withTemporaryDefaultSmsRole {
            val smsResult = if (archive.sms.isNotEmpty()) {
                importSmsEntries(
                    smsEntries = archive.sms,
                    archiveCountryIso = archive.countryIso,
                    totalOverall = totalItems,
                    shouldStop = shouldStop,
                    onMessageProcessed = onMessageProcessed
                )
            } else {
                ImportedMessagesResult(0, 0, 0)
            }

            val mmsResult = if (mmsToImport.isNotEmpty() && !shouldStop()) {
                importMmsEntries(
                    inputDir = inputDir,
                    mmsEntries = mmsToImport,
                    archiveCountryIso = archive.countryIso,
                    processedOffset = archive.sms.size,
                    totalOverall = totalItems,
                    shouldStop = shouldStop,
                    onMessageProcessed = onMessageProcessed
                )
            } else {
                ImportedMessagesResult(0, 0, 0)
            }

            ImportedMessagesResult(
                restoredCount = smsResult.restoredCount + mmsResult.restoredCount,
                skippedCount = smsResult.skippedCount + mmsResult.skippedCount,
                failedCount = smsResult.failedCount + mmsResult.failedCount
            )
        }
    }

    private fun importSmsEntries(
        smsEntries: List<BackedUpSmsEntry>,
        archiveCountryIso: String?,
        totalOverall: Int,
        shouldStop: () -> Boolean,
        onMessageProcessed: (processed: Int, total: Int, label: String?) -> Unit
    ): ImportedMessagesResult {
        val resolver = context.contentResolver
        val authority = Telephony.Sms.CONTENT_URI.authority ?: "sms"
        val deviceCountryIso = resolveDeviceCountryIso()
        val entryCountryIso = archiveCountryIso?.takeIf { it.length == 2 } ?: deviceCountryIso
        val e164Formatter: (String, String) -> String? = { number, country ->
            PhoneNumberUtils.formatNumberToE164(number, country)
        }

        val (existingKeysRaw, existingDraftAddressesRaw) = loadExistingSmsState(deviceCountryIso, e164Formatter)
        val existingKeys = existingKeysRaw.toMutableSet()
        val existingDraftAddresses = existingDraftAddressesRaw.toMutableSet()

        var restoredCount = 0
        var skippedCount = 0
        var failedCount = 0
        val pendingEntries = mutableListOf<Pair<BackedUpSmsEntry, String>>()

        fun flushBatch() {
            if (pendingEntries.isEmpty()) return
            val ops = ArrayList<ContentProviderOperation>(pendingEntries.size)
            pendingEntries.forEach { (entry, _) ->
                ops.add(buildSmsInsertOperation(entry, includeOptionalColumns = true))
            }
            try {
                val results = resolver.applyBatch(authority, ops)
                if (results.size == pendingEntries.size) {
                    pendingEntries.forEachIndexed { idx, (_, key) ->
                        val uri = results[idx].uri
                        if (uri != null && uri.lastPathSegment != "0") {
                            existingKeys.add(key)
                            restoredCount++
                        } else {
                            failedCount++
                        }
                    }
                } else {
                    pendingEntries.forEach { (_, key) -> existingKeys.add(key) }
                    restoredCount += pendingEntries.size
                }
            } catch (batchEx: Exception) {
                android.util.Log.w(TAG, "SMS batch insert failed, falling back to single inserts", batchEx)
                val (reloadedKeys, reloadedDrafts) = loadExistingSmsState(deviceCountryIso, e164Formatter)
                existingKeys.addAll(reloadedKeys)
                existingDraftAddresses.addAll(reloadedDrafts)
                pendingEntries.forEach { (entry, key) ->
                    if (shouldStop()) return@forEach
                    if (key in reloadedKeys) {
                        restoredCount++
                        return@forEach
                    }
                    val inserted = runCatching {
                        val uri = resolver.applyBatch(
                            authority,
                            arrayListOf(buildSmsInsertOperation(entry, includeOptionalColumns = true))
                        ).firstOrNull()?.uri
                        uri != null && uri.lastPathSegment != "0"
                    }.getOrElse {
                        runCatching {
                            val uri = resolver.applyBatch(
                                authority,
                                arrayListOf(buildSmsInsertOperation(entry, includeOptionalColumns = false))
                            ).firstOrNull()?.uri
                            uri != null && uri.lastPathSegment != "0"
                        }.onFailure { singleEx ->
                            android.util.Log.w(TAG, "Failed to import SMS at ${entry.date}", singleEx)
                        }.getOrDefault(false)
                    }
                    if (inserted) {
                        existingKeys.add(key)
                        restoredCount++
                    } else {
                        failedCount++
                    }
                }
            } finally {
                pendingEntries.clear()
            }
        }

        for ((index, entry) in smsEntries.withIndex()) {
            if (shouldStop()) {
                return ImportedMessagesResult(
                    restoredCount = restoredCount,
                    skippedCount = skippedCount,
                    failedCount = failedCount
                )
            }
            val processed = index + 1
            if (index == 0 || processed % PROGRESS_CALLBACK_STRIDE == 0 || processed == smsEntries.size) {
                onMessageProcessed(processed, totalOverall, entry.address?.takeIf { it.isNotBlank() })
            }

            val dedupKey = entry.toDedupKey(entryCountryIso, e164Formatter)
            if (entry.type == Telephony.Sms.MESSAGE_TYPE_DRAFT) {
                val draftAddr = normalizeMessageAddressForDedup(entry.address, entryCountryIso, e164Formatter)
                if (!existingDraftAddresses.add(draftAddr)) {
                    skippedCount++
                    continue
                }
            }
            if (!existingKeys.add(dedupKey)) {
                skippedCount++
                continue
            }
            pendingEntries.add(entry to dedupKey)
            if (pendingEntries.size >= INSERT_BATCH_SIZE) {
                flushBatch()
            }
        }

        flushBatch()

        return ImportedMessagesResult(
            restoredCount = restoredCount,
            skippedCount = skippedCount,
            failedCount = failedCount
        )
    }

    private class MmsImportCancelledException : RuntimeException()

    private fun importMmsEntries(
        inputDir: File,
        mmsEntries: List<BackedUpMmsEntry>,
        archiveCountryIso: String?,
        processedOffset: Int,
        totalOverall: Int,
        shouldStop: () -> Boolean,
        onMessageProcessed: (processed: Int, total: Int, label: String?) -> Unit
    ): ImportedMessagesResult {
        val deviceCountryIso = resolveDeviceCountryIso()
        val entryCountryIso = archiveCountryIso?.takeIf { it.length == 2 } ?: deviceCountryIso
        val e164Formatter: (String, String) -> String? = { number, country ->
            PhoneNumberUtils.formatNumberToE164(number, country)
        }
        val candidateHeaders = mmsEntries.mapTo(HashSet()) { entry ->
            normalizeMmsTimestampSeconds(entry.dateSeconds) to entry.msgBox
        }
        val existingKeys = loadExistingMmsDedupKeys(
            candidateHeaders = candidateHeaders,
            defaultCountryIso = deviceCountryIso,
            e164Formatter = e164Formatter,
            shouldStop = shouldStop
        ).toMutableSet()
        if (shouldStop()) {
            return ImportedMessagesResult(0, 0, 0)
        }

        var restoredCount = 0
        var skippedCount = 0
        var failedCount = 0

        for ((index, entry) in mmsEntries.withIndex()) {
            if (shouldStop()) {
                return ImportedMessagesResult(restoredCount, skippedCount, failedCount)
            }
            val processed = processedOffset + index + 1
            val label = entry.addresses.firstOrNull()?.address?.takeIf { it.isNotBlank() }
            onMessageProcessed(processed, totalOverall, label)

            val dedupKey = entry.toDedupKey(entryCountryIso, e164Formatter)
            if (!existingKeys.add(dedupKey)) {
                skippedCount++
                continue
            }

            val inserted = try {
                insertSingleMms(inputDir, entry, shouldStop)
            } catch (_: MmsImportCancelledException) {
                existingKeys.remove(dedupKey)
                return ImportedMessagesResult(restoredCount, skippedCount, failedCount)
            }
            if (inserted) {
                restoredCount++
            } else {
                existingKeys.remove(dedupKey)
                failedCount++
            }
        }

        return ImportedMessagesResult(
            restoredCount = restoredCount,
            skippedCount = skippedCount,
            failedCount = failedCount
        )
    }

    private fun insertSingleMms(
        inputDir: File,
        entry: BackedUpMmsEntry,
        shouldStop: () -> Boolean
    ): Boolean {
        val resolver = context.contentResolver
        val recipientSet = resolveMmsThreadRecipients(entry)

        val threadId = if (recipientSet.isNotEmpty()) {
            val resolved = try {
                Telephony.Threads.getOrCreateThreadId(context, recipientSet)
            } catch (e: Exception) {
                android.util.Log.w(TAG, "Failed to resolve MMS thread ID for ${recipientSet.size} recipient(s)", e)
                return false
            }
            if (resolved <= 0L) {
                android.util.Log.w(TAG, "Invalid MMS thread ID ($resolved) for ${recipientSet.size} recipient(s)")
                return false
            }
            resolved
        } else {
            null
        }

        val pduValues = ContentValues().apply {
            if (threadId != null && threadId > 0L) {
                put(Telephony.Mms.THREAD_ID, threadId)
            }
            put(Telephony.Mms.MESSAGE_BOX, entry.msgBox)
            put(Telephony.Mms.DATE, normalizeMmsTimestampSeconds(entry.dateSeconds))
            entry.dateSentSeconds?.let { put(Telephony.Mms.DATE_SENT, normalizeMmsTimestampSeconds(it)) }
            put(
                Telephony.Mms.MESSAGE_TYPE,
                entry.messageType ?: if (entry.msgBox == Telephony.Mms.MESSAGE_BOX_INBOX) 132 else 128
            )
            put(Telephony.Mms.CONTENT_TYPE, entry.contentType ?: DEFAULT_MMS_CONTENT_TYPE)
            put(Telephony.Mms.MMS_VERSION, entry.version ?: 18)
            put(Telephony.Mms.READ, entry.read ?: 1)
            put(Telephony.Mms.SEEN, entry.seen ?: 1)
            entry.locked?.let { put(Telephony.Mms.LOCKED, it) }
            entry.subject?.let { put(Telephony.Mms.SUBJECT, it) }
            entry.subjectCharset?.let { put(Telephony.Mms.SUBJECT_CHARSET, it) }
            entry.messageSize?.let { put(Telephony.Mms.MESSAGE_SIZE, it) }
            entry.textOnly?.let { put(Telephony.Mms.TEXT_ONLY, it) }
            entry.transactionId?.let { put(Telephony.Mms.TRANSACTION_ID, it) }
            entry.messageId?.let { put(Telephony.Mms.MESSAGE_ID, it) }
            entry.expiry?.let { put(Telephony.Mms.EXPIRY, it) }
            entry.priority?.let { put(Telephony.Mms.PRIORITY, it) }
        }

        if (shouldStop()) throw MmsImportCancelledException()

        val pduUri = runCatching { resolver.insert(Telephony.Mms.CONTENT_URI, pduValues) }.getOrNull()
        val mmsId = pduUri?.lastPathSegment?.toLongOrNull()
        if (pduUri == null || mmsId == null || mmsId <= 0L) {
            return false
        }

        fun rollbackPdu() {
            try {
                val deleted = resolver.delete(pduUri, null, null)
                if (deleted <= 0) {
                    android.util.Log.w(TAG, "Rollback of MMS PDU $pduUri deleted 0 rows")
                }
            } catch (rollbackEx: Throwable) {
                android.util.Log.w(TAG, "Failed to roll back MMS PDU $pduUri", rollbackEx)
            }
        }

        return try {
            val addrUri = Uri.parse("content://mms/$mmsId/addr")
            for (addr in entry.addresses) {
                if (shouldStop()) throw MmsImportCancelledException()
                val addrValues = ContentValues().apply {
                    put(Telephony.Mms.Addr.MSG_ID, mmsId)
                    put(Telephony.Mms.Addr.ADDRESS, addr.address)
                    put(Telephony.Mms.Addr.TYPE, addr.type)
                    put(Telephony.Mms.Addr.CHARSET, addr.charset ?: 106)
                }
                resolver.insert(addrUri, addrValues)
                    ?: throw IllegalStateException("Failed to insert MMS address (${addr.type})")
            }

            val partUriBase = Uri.parse("content://mms/$mmsId/part")
            for (part in entry.parts) {
                if (shouldStop()) throw MmsImportCancelledException()
                val sourceFile = part.attachmentFile?.let { relPath ->
                    resolveSafeAttachmentFile(inputDir, relPath)
                        ?: throw IllegalStateException("Invalid or missing MMS attachment file: $relPath")
                }

                val partValues = ContentValues().apply {
                    put(Telephony.Mms.Part.MSG_ID, mmsId)
                    put(Telephony.Mms.Part.CONTENT_TYPE, part.contentType)
                    part.seq?.let { put(Telephony.Mms.Part.SEQ, it) }
                    part.name?.let { put(Telephony.Mms.Part.NAME, it) }
                    part.charset?.let { put(Telephony.Mms.Part.CHARSET, it) }
                    part.contentId?.let { put(Telephony.Mms.Part.CONTENT_ID, it) }
                    part.contentLocation?.let { put(Telephony.Mms.Part.CONTENT_LOCATION, it) }
                    part.filename?.let { put(Telephony.Mms.Part.FILENAME, it) }
                    if (sourceFile == null) {
                        part.text?.let { put(Telephony.Mms.Part.TEXT, it) }
                    }
                }
                val insertedPartUri = resolver.insert(partUriBase, partValues)
                    ?: throw IllegalStateException("Failed to insert MMS part (${part.contentType})")

                if (sourceFile != null) {
                    resolver.openOutputStream(insertedPartUri)?.use { out ->
                        sourceFile.inputStream().use { input ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                if (shouldStop()) throw MmsImportCancelledException()
                                val read = input.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                            }
                        }
                    } ?: throw IllegalStateException("Failed to open OutputStream for MMS part $insertedPartUri")
                }
            }
            true
        } catch (cancelled: MmsImportCancelledException) {
            rollbackPdu()
            throw cancelled
        } catch (e: Exception) {
            android.util.Log.w(TAG, "Failed to restore MMS at ${entry.dateSeconds}; rolling back PDU $pduUri", e)
            rollbackPdu()
            false
        }
    }

    private fun buildSmsInsertOperation(
        entry: BackedUpSmsEntry,
        includeOptionalColumns: Boolean
    ): ContentProviderOperation {
        return ContentProviderOperation.newInsert(Telephony.Sms.CONTENT_URI)
            .withValue(Telephony.Sms.DATE, entry.date)
            .withValue(Telephony.Sms.TYPE, entry.type)
            .apply {
                entry.address?.let { withValue(Telephony.Sms.ADDRESS, it) }
                entry.body?.let { withValue(Telephony.Sms.BODY, it) }
                entry.read?.let { withValue(Telephony.Sms.READ, it) }
                entry.seen?.let { withValue(Telephony.Sms.SEEN, it) }
                if (includeOptionalColumns) {
                    entry.dateSent?.let { withValue(Telephony.Sms.DATE_SENT, it) }
                    entry.status?.let { withValue(Telephony.Sms.STATUS, it) }
                    entry.locked?.let { withValue(Telephony.Sms.LOCKED, it) }
                    entry.subject?.let { withValue(Telephony.Sms.SUBJECT, it) }
                    entry.protocol?.let { withValue(Telephony.Sms.PROTOCOL, it) }
                    entry.serviceCenter?.let { withValue(Telephony.Sms.SERVICE_CENTER, it) }
                    entry.replyPathPresent?.let { withValue(Telephony.Sms.REPLY_PATH_PRESENT, it) }
                    entry.errorCode?.let { withValue(Telephony.Sms.ERROR_CODE, it) }
                }
            }
            .build()
    }

    private fun loadExistingSmsState(
        defaultCountryIso: String?,
        e164Formatter: (String, String) -> String?
    ): Pair<Set<String>, Set<String>> {
        val keys = HashSet<String>()
        val draftAddresses = HashSet<String>()
        val cursor = context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(
                Telephony.Sms.ADDRESS,
                Telephony.Sms.DATE,
                Telephony.Sms.TYPE,
                Telephony.Sms.BODY
            ),
            null,
            null,
            null
        ) ?: throw IllegalStateException("SMS query returned null cursor")

        cursor.use { c ->
            while (c.moveToNext()) {
                val address = c.getStringOrNull(0)
                val date = c.getLongOrNull(1) ?: continue
                val type = c.getIntOrNull(2) ?: continue
                val body = c.getStringOrNull(3)
                if (type == Telephony.Sms.MESSAGE_TYPE_DRAFT) {
                    draftAddresses.add(normalizeMessageAddressForDedup(address, defaultCountryIso, e164Formatter))
                }
                keys.add(
                    buildSmsDedupKey(
                        address = address,
                        date = date,
                        type = type,
                        body = body,
                        defaultCountryIso = defaultCountryIso,
                        e164Formatter = e164Formatter
                    )
                )
            }
        }
        return keys to draftAddresses
    }

    private fun loadExistingMmsDedupKeys(
        candidateHeaders: Set<Pair<Long, Int>>,
        defaultCountryIso: String?,
        e164Formatter: (String, String) -> String?,
        shouldStop: () -> Boolean
    ): Set<String> {
        if (candidateHeaders.isEmpty() || shouldStop()) return emptySet()
        val keys = HashSet<String>()
        val cursor = context.contentResolver.query(
            Telephony.Mms.CONTENT_URI,
            arrayOf(
                Telephony.Mms._ID,
                Telephony.Mms.DATE,
                Telephony.Mms.MESSAGE_BOX,
                Telephony.Mms.SUBJECT
            ),
            null,
            null,
            null
        ) ?: throw IllegalStateException("Existing MMS query returned null cursor")

        cursor.use { c ->
            while (c.moveToNext() && !shouldStop()) {
                val mmsId = c.getLongOrNull(0) ?: continue
                val date = c.getLongOrNull(1) ?: continue
                val msgBox = c.getIntOrNull(2) ?: continue
                if ((normalizeMmsTimestampSeconds(date) to msgBox) !in candidateHeaders) continue
                val subject = c.getStringOrNull(3)
                val addresses = queryMmsAddresses(mmsId)
                val fingerprints = queryExistingMmsPartFingerprints(mmsId, shouldStop)
                if (shouldStop()) break
                keys.add(
                    buildMmsDedupKey(
                        addresses = addresses,
                        dateSeconds = date,
                        msgBox = msgBox,
                        subject = subject,
                        partFingerprints = fingerprints,
                        defaultCountryIso = defaultCountryIso,
                        e164Formatter = e164Formatter
                    )
                )
            }
        }
        return keys
    }

    private fun queryExistingMmsPartFingerprints(
        mmsId: Long,
        shouldStop: () -> Boolean
    ): List<String> {
        val uri = Uri.parse("content://mms/$mmsId/part")
        val fingerprints = mutableListOf<String>()
        val cursor = context.contentResolver.query(
            uri,
            arrayOf(
                Telephony.Mms.Part._ID,
                Telephony.Mms.Part.SEQ,
                Telephony.Mms.Part.CONTENT_TYPE,
                Telephony.Mms.Part.NAME,
                Telephony.Mms.Part._DATA,
                Telephony.Mms.Part.TEXT
            ),
            null,
            null,
            null
        ) ?: throw IllegalStateException("Existing MMS parts query returned null cursor for message $mmsId")

        cursor.use { c ->
            while (c.moveToNext() && !shouldStop()) {
                val partId = c.getLongOrNull(0) ?: continue
                val seq = c.getIntOrNull(1)
                val ct = c.getStringOrNull(2)?.trim()?.lowercase() ?: continue
                if (ct == "application/smil") continue
                val name = c.getStringOrNull(3)
                val dataPath = c.getStringOrNull(4)
                val text = c.getStringOrNull(5)

                val isBinary = !dataPath.isNullOrBlank() || ct != "text/plain"
                val hash = if (isBinary) hashMmsPartBinary(partId, shouldStop) else null
                if (shouldStop()) break
                buildMmsPartDedupFingerprint(
                    seq = seq,
                    contentType = ct,
                    sha256 = hash,
                    text = text,
                    name = name
                )?.let(fingerprints::add)
            }
        }
        return fingerprints
    }

    private fun hashMmsPartBinary(partId: Long, shouldStop: () -> Boolean): String? {
        val partUri = Uri.parse("content://mms/part/$partId")
        val inputStream = runCatching { context.contentResolver.openInputStream(partUri) }.getOrNull() ?: return null
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            inputStream.use { rawIn ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    if (shouldStop()) return null
                    val read = rawIn.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                    total += read
                }
            }
            if (total > 0L) bytesToHex(digest.digest()) else null
        }.getOrNull()
    }

    private fun resolveDeviceCountryIso(): String? {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        val simOrNetwork = telephony?.simCountryIso?.takeIf { it.length == 2 }
            ?: telephony?.networkCountryIso?.takeIf { it.length == 2 }
        val country = simOrNetwork ?: Locale.getDefault().country.takeIf { it.length == 2 }
        return country?.uppercase(Locale.US)
    }

    companion object {
        const val MESSAGES_FILE_NAME = "messages.json"
        const val MESSAGES_RELATIVE_STAGING_PATH = "device-data/messages"
        const val ATTACHMENTS_DIR_NAME = "attachments"
        private const val MMS_ADDR_TYPE_FROM = 137
        private const val MMS_ADDR_TYPE_TO = 151
        private const val MMS_ADDR_TYPE_CC = 130
        private const val MMS_ADDR_TYPE_BCC = 129
        private const val MMS_INSERT_ADDRESS_TOKEN = "insert-address-token"
        private const val DEFAULT_MMS_CONTENT_TYPE = "application/vnd.wap.multipart.related"
        private const val TAG = "MessagesBackupRepository"
        private const val INSERT_BATCH_SIZE = 100
        private const val PROGRESS_CALLBACK_STRIDE = 10

        internal fun resolveSafeAttachmentFile(inputDir: File, attachmentFile: String): File? {
            val prefix = "$ATTACHMENTS_DIR_NAME/"
            if (!attachmentFile.startsWith(prefix)) return null
            val fileName = attachmentFile.removePrefix(prefix)
            if (fileName.isEmpty() || fileName == "." || fileName == ".." || '/' in fileName || '\\' in fileName) {
                return null
            }
            return runCatching {
                val attachmentsRoot = File(inputDir, ATTACHMENTS_DIR_NAME).canonicalFile
                val candidate = File(attachmentsRoot, fileName)
                if (Files.isSymbolicLink(candidate.toPath()) || !candidate.isFile) {
                    return null
                }
                if (candidate.canonicalFile.parentFile != attachmentsRoot) {
                    return null
                }
                candidate
            }.getOrNull()
        }

        internal fun resolveMmsThreadRecipients(entry: BackedUpMmsEntry): Set<String> {
            val saved = entry.threadRecipients
                ?.asSequence()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && !it.equals(MMS_INSERT_ADDRESS_TOKEN, ignoreCase = true) }
                ?.toSet()
            if (!saved.isNullOrEmpty()) return saved

            val valid = entry.addresses
                .mapNotNull { addr ->
                    val cleaned = addr.address.trim()
                    if (cleaned.isEmpty() || cleaned.equals(MMS_INSERT_ADDRESS_TOKEN, ignoreCase = true)) {
                        null
                    } else {
                        addr.type to cleaned
                    }
                }
            if (valid.isEmpty()) return emptySet()

            val from = valid.filter { it.first == MMS_ADDR_TYPE_FROM }.map { it.second }
            val to = valid.filter { it.first == MMS_ADDR_TYPE_TO }.map { it.second }
            val cc = valid.filter { it.first == MMS_ADDR_TYPE_CC }.map { it.second }
            val bcc = valid.filter { it.first == MMS_ADDR_TYPE_BCC }.map { it.second }

            return if (entry.msgBox == Telephony.Mms.MESSAGE_BOX_INBOX) {
                // For 1:1 incoming MMS (single TO, no CC), TO is the device owner's own number;
                // only FROM identifies the conversation thread.
                if (from.isNotEmpty() && to.size <= 1 && cc.isEmpty()) {
                    from.toSet()
                } else {
                    (from + to + cc).toSet().ifEmpty { valid.map { it.second }.toSet() }
                }
            } else {
                (to + cc + bcc).toSet().ifEmpty { valid.map { it.second }.toSet() }
            }
        }

        internal fun resolveAttachmentExtension(contentType: String, suggestedName: String?): String {
            val fromName = suggestedName?.substringAfterLast('.', "")
                ?.lowercase(Locale.US)
                ?.takeIf { it.length in 1..10 && it.all { ch -> ch.isLetterOrDigit() } }
            if (fromName != null) return fromName
            val fromMime = runCatching {
                MimeTypeMap.getSingleton().getExtensionFromMimeType(contentType.lowercase(Locale.US))
            }.getOrNull()?.lowercase(Locale.US)
            if (!fromMime.isNullOrBlank()) return fromMime
            return when (contentType.lowercase(Locale.US)) {
                "image/jpeg", "image/jpg" -> "jpg"
                "image/png" -> "png"
                "image/gif" -> "gif"
                "image/webp" -> "webp"
                "video/mp4" -> "mp4"
                "video/3gpp" -> "3gp"
                "audio/mpeg" -> "mp3"
                "audio/amr" -> "amr"
                "text/vcard", "text/x-vcard" -> "vcf"
                else -> "bin"
            }
        }
    }
}
