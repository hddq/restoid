package io.github.hddq.restoid.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.util.Log
import android.webkit.MimeTypeMap
import io.github.hddq.restoid.model.BackedUpMmsAddress
import io.github.hddq.restoid.model.BackedUpMmsEntry
import io.github.hddq.restoid.model.BackedUpMmsPart
import io.github.hddq.restoid.model.MMS_INSERT_ADDRESS_TOKEN
import io.github.hddq.restoid.model.borrowSha256Digest
import io.github.hddq.restoid.model.buildMmsDedupKey
import io.github.hddq.restoid.model.buildMmsPartDedupFingerprint
import io.github.hddq.restoid.model.bytesToHex
import io.github.hddq.restoid.model.normalizeMmsAddressesForDedup
import io.github.hddq.restoid.model.normalizeMmsTimestampSeconds
import io.github.hddq.restoid.model.toDedupFingerprint
import io.github.hddq.restoid.util.getIntOrNull
import io.github.hddq.restoid.util.getLongOrNull
import io.github.hddq.restoid.util.getStringOrNull
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.DigestInputStream
import java.util.Locale

internal class MmsBackupHelper(private val context: Context) {

    private var lastBinaryPartInsertMs = 0L

    private data class RawMmsHeader(
        val mmsId: Long,
        val threadId: Long?,
        val msgBox: Int,
        val dateSeconds: Long,
        val dateSentSeconds: Long?,
        val messageType: Int?,
        val contentType: String?,
        val contentLocation: String?,
        val subject: String?,
        val subjectCharset: Int?,
        val read: Int?,
        val seen: Int?,
        val locked: Int?,
        val version: Int?,
        val messageSize: Int?,
        val textOnly: Int?,
        val transactionId: String?,
        val messageId: String?,
        val expiry: Long?,
        val priority: Int?,
        val restricted: Int?
    )

    private data class RawMmsPart(
        val partId: Long,
        val seq: Int?,
        val contentType: String,
        val name: String?,
        val charset: Int?,
        val contentId: String?,
        val contentLocation: String?,
        val filename: String?,
        val dataPath: String?,
        val text: String?
    )

    private data class ExistingMmsCandidate(
        val mmsId: Long,
        val dateSeconds: Long,
        val msgBox: Int,
        val subject: String?,
        val contentLocation: String?,
        val transactionId: String?,
        val addresses: List<BackedUpMmsAddress>,
        val normalizedAddresses: String
    )

    fun exportMmsEntries(
        outputDir: File,
        shouldStop: () -> Boolean
    ): List<BackedUpMmsEntry> {
        val headers = mutableListOf<RawMmsHeader>()
        val mmsIds = HashSet<Long>()
        var hasAnyThreadId = false
        val cursor = queryMmsWithProjection()
            ?: throw IllegalStateException("MMS query returned null cursor")

        cursor.use { c ->
            val idIdx = c.getColumnIndex(Telephony.Mms._ID)
            val threadIdIdx = c.getColumnIndex(Telephony.Mms.THREAD_ID)
            val msgBoxIdx = c.getColumnIndex(Telephony.Mms.MESSAGE_BOX)
            val dateIdx = c.getColumnIndex(Telephony.Mms.DATE)
            val dateSentIdx = c.getColumnIndex(Telephony.Mms.DATE_SENT)
            val mTypeIdx = c.getColumnIndex(Telephony.Mms.MESSAGE_TYPE)
            val ctIdx = c.getColumnIndex(Telephony.Mms.CONTENT_TYPE)
            val ctLocIdx = c.getColumnIndex(Telephony.Mms.CONTENT_LOCATION)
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
            val restrictedIdx = c.getColumnIndex(RESTRICTED_COLUMN)

            while (c.moveToNext() && !shouldStop()) {
                val mmsId = c.getLongOrNull(idIdx) ?: continue
                val msgBox = c.getIntOrNull(msgBoxIdx) ?: continue
                if (msgBox == Telephony.Mms.MESSAGE_BOX_DRAFTS) continue
                val rawDate = c.getLongOrNull(dateIdx) ?: continue
                val threadId = c.getLongOrNull(threadIdIdx)
                if (threadId != null) hasAnyThreadId = true
                mmsIds.add(mmsId)
                headers.add(
                    RawMmsHeader(
                        mmsId = mmsId,
                        threadId = threadId,
                        msgBox = msgBox,
                        dateSeconds = normalizeMmsTimestampSeconds(rawDate),
                        dateSentSeconds = c.getLongOrNull(dateSentIdx)
                            ?.takeIf { it > 0L }
                            ?.let(::normalizeMmsTimestampSeconds),
                        messageType = c.getIntOrNull(mTypeIdx),
                        contentType = c.getStringOrNull(ctIdx),
                        contentLocation = c.getStringOrNull(ctLocIdx),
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
                        restricted = c.getIntOrNull(restrictedIdx)
                    )
                )
            }
        }
        if (headers.isEmpty() || shouldStop()) return emptyList()

        val attachmentsDir = File(outputDir, ATTACHMENTS_DIR_NAME)
        val threadRecipientsById = if (hasAnyThreadId) loadThreadRecipientsById() else emptyMap()
        val bulkPartsByMmsId = bulkLoadMmsParts(mmsIds, shouldStop)
        val ioBuffer = ByteArray(IO_BUFFER_SIZE)
        val entries = ArrayList<BackedUpMmsEntry>(headers.size)

        for (header in headers) {
            if (shouldStop()) break
            val addresses = queryMmsAddresses(header.mmsId)
            val rawParts = if (bulkPartsByMmsId != null) {
                bulkPartsByMmsId[header.mmsId].orEmpty()
            } else {
                queryRawMmsPartsForMessage(header.mmsId, shouldStop)
            }
            val parts = exportRawMmsParts(rawParts, attachmentsDir, ioBuffer, shouldStop)
            if (shouldStop()) break
            if (addresses.isEmpty() && parts.isEmpty()) continue

            entries.add(
                BackedUpMmsEntry(
                    msgBox = header.msgBox,
                    dateSeconds = header.dateSeconds,
                    dateSentSeconds = header.dateSentSeconds,
                    messageType = header.messageType,
                    contentType = header.contentType,
                    contentLocation = header.contentLocation,
                    subject = header.subject,
                    subjectCharset = header.subjectCharset,
                    read = header.read,
                    seen = header.seen,
                    locked = header.locked,
                    version = header.version,
                    messageSize = header.messageSize,
                    textOnly = header.textOnly,
                    transactionId = header.transactionId,
                    messageId = header.messageId,
                    expiry = header.expiry,
                    priority = header.priority,
                    restricted = header.restricted,
                    threadRecipients = header.threadId?.let { threadRecipientsById[it] }?.takeIf { it.isNotEmpty() },
                    addresses = addresses,
                    parts = parts
                )
            )
        }
        return entries
    }

    fun importMmsEntries(
        inputDir: File,
        mmsEntries: List<BackedUpMmsEntry>,
        countryIso: String?,
        e164Formatter: (String, String) -> String?,
        processedOffset: Int,
        totalOverall: Int,
        shouldStop: () -> Boolean,
        onMessageProcessed: (processed: Int, total: Int, label: String?) -> Unit
    ): ImportedMessagesResult {
        val subjectsByHeader = HashMap<Pair<Long, Int>, HashSet<String>>(mmsEntries.size)
        val addressesByHeaderAndSubject = HashMap<Triple<Long, Int, String>, HashSet<String>>(mmsEntries.size)
        val precomputedAddresses = ArrayList<String>(mmsEntries.size)

        for (entry in mmsEntries) {
            val dateSec = normalizeMmsTimestampSeconds(entry.dateSeconds)
            val subjectKey = entry.subject.orEmpty()
            val normalizedAddresses = normalizeMmsAddressesForDedup(entry.addresses, countryIso, e164Formatter)
            precomputedAddresses.add(normalizedAddresses)
            subjectsByHeader.getOrPut(dateSec to entry.msgBox) { HashSet() }.add(subjectKey)
            addressesByHeaderAndSubject
                .getOrPut(Triple(dateSec, entry.msgBox, subjectKey)) { HashSet() }
                .add(normalizedAddresses)
        }

        val existingKeys = loadExistingMmsDedupKeys(
            subjectsByHeader = subjectsByHeader,
            addressesByHeaderAndSubject = addressesByHeaderAndSubject,
            countryIso = countryIso,
            e164Formatter = e164Formatter,
            shouldStop = shouldStop
        ).toMutableSet()
        if (shouldStop()) return ImportedMessagesResult(0, 0, 0)

        val threadIdCache = HashMap<Set<String>, Long>()
        val ioBuffer = ByteArray(IO_BUFFER_SIZE)
        var restoredCount = 0
        var skippedCount = 0
        var failedCount = 0

        for ((index, entry) in mmsEntries.withIndex()) {
            if (shouldStop()) {
                return ImportedMessagesResult(restoredCount, skippedCount, failedCount)
            }
            val label = entry.addresses
                .firstOrNull { !it.address.equals(MMS_INSERT_ADDRESS_TOKEN, ignoreCase = true) }
                ?.address
                ?.takeIf { it.isNotBlank() }
            onMessageProcessed(processedOffset + index + 1, totalOverall, label)

            val dedupKey = buildMmsDedupKey(
                addresses = entry.addresses,
                dateSeconds = entry.dateSeconds,
                msgBox = entry.msgBox,
                subject = entry.subject,
                partFingerprints = entry.parts.mapNotNull { it.toDedupFingerprint() },
                contentLocation = entry.contentLocation,
                transactionId = entry.transactionId,
                defaultCountryIso = countryIso,
                e164Formatter = e164Formatter,
                precomputedNormalizedAddresses = precomputedAddresses[index]
            )
            if (!existingKeys.add(dedupKey)) {
                skippedCount++
                continue
            }

            val inserted = try {
                insertSingleMms(inputDir, entry, threadIdCache, ioBuffer, shouldStop)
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

        return ImportedMessagesResult(restoredCount, skippedCount, failedCount)
    }

    private fun queryMmsWithProjection() = try {
        context.contentResolver.query(
            Telephony.Mms.CONTENT_URI,
            MMS_EXPORT_PROJECTION,
            "${Telephony.Mms.MESSAGE_BOX} != ?",
            arrayOf(Telephony.Mms.MESSAGE_BOX_DRAFTS.toString()),
            "${Telephony.Mms.DATE} ASC"
        )
    } catch (e: Exception) {
        Log.w(TAG, "Explicit MMS projection failed, falling back to full projection", e)
        context.contentResolver.query(
            Telephony.Mms.CONTENT_URI,
            null,
            null,
            null,
            "${Telephony.Mms.DATE} ASC"
        )
    }

    private fun loadThreadRecipientsById(): Map<Long, List<String>> {
        val recipientIdsByThread = HashMap<Long, String>()
        runCatching {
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
                    if (recipientIds.isNotEmpty()) {
                        recipientIdsByThread[threadId] = recipientIds
                    }
                }
            }
        }.onFailure { Log.w(TAG, "Failed to query MMS conversation recipients", it) }
        if (recipientIdsByThread.isEmpty()) return emptyMap()

        val canonicalById = HashMap<Long, String>()
        runCatching {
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
        }.onFailure { Log.w(TAG, "Failed to query canonical addresses", it) }
        if (canonicalById.isEmpty()) return emptyMap()

        val result = HashMap<Long, List<String>>()
        for ((threadId, recipientIds) in recipientIdsByThread) {
            val addresses = resolveRecipientIds(recipientIds, canonicalById)
            if (!addresses.isNullOrEmpty()) {
                result[threadId] = addresses
            }
        }
        return result
    }

    private fun queryMmsAddresses(mmsId: Long): List<BackedUpMmsAddress> {
        val addresses = mutableListOf<BackedUpMmsAddress>()
        val cursor = context.contentResolver.query(
            Uri.parse("content://mms/$mmsId/addr"),
            arrayOf(Telephony.Mms.Addr.ADDRESS, Telephony.Mms.Addr.TYPE, Telephony.Mms.Addr.CHARSET),
            null,
            null,
            null
        ) ?: throw IllegalStateException("MMS addr query returned null cursor for message $mmsId")
        cursor.use { c ->
            while (c.moveToNext()) {
                val address = c.getStringOrNull(0)?.trim().orEmpty()
                val type = c.getIntOrNull(1) ?: continue
                if (address.isEmpty() || address.equals(MMS_INSERT_ADDRESS_TOKEN, ignoreCase = true)) continue
                addresses.add(BackedUpMmsAddress(address = address, type = type, charset = c.getIntOrNull(2)))
            }
        }
        return addresses
    }

    private fun bulkLoadMmsParts(
        mmsIds: Set<Long>,
        shouldStop: () -> Boolean
    ): Map<Long, List<RawMmsPart>>? {
        if (mmsIds.isEmpty()) return emptyMap()
        // For small candidate sets, per-message URI queries avoid building an IN clause or scanning broadly.
        if (mmsIds.size <= BULK_MMS_PART_MIN_IDS) return null
        return runCatching {
            val map = HashMap<Long, MutableList<RawMmsPart>>(mmsIds.size)
            val projection = arrayOf(
                Telephony.Mms.Part.MSG_ID,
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
            )
            val partUri = Uri.parse("content://mms/part")
            val sortOrder = "${Telephony.Mms.Part.MSG_ID} ASC, ${Telephony.Mms.Part.SEQ} ASC, ${Telephony.Mms.Part._ID} ASC"
            for (chunk in mmsIds.chunked(MMS_PART_QUERY_IN_CHUNK_SIZE)) {
                if (shouldStop()) return null
                val placeholders = Array(chunk.size) { "?" }.joinToString(",")
                val selection = "${Telephony.Mms.Part.MSG_ID} IN ($placeholders)"
                val selectionArgs = Array(chunk.size) { idx -> chunk[idx].toString() }
                val cursor = context.contentResolver.query(
                    partUri,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                ) ?: return null
                cursor.use { c ->
                    while (c.moveToNext()) {
                        if (shouldStop()) return null
                        val mid = c.getLongOrNull(0) ?: continue
                        if (mid !in mmsIds) continue
                        val partId = c.getLongOrNull(1) ?: continue
                        val contentType = c.getStringOrNull(3)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        map.getOrPut(mid) { mutableListOf() }.add(
                            RawMmsPart(
                                partId = partId,
                                seq = c.getIntOrNull(2),
                                contentType = contentType,
                                name = c.getStringOrNull(4),
                                charset = c.getIntOrNull(5),
                                contentId = c.getStringOrNull(6),
                                contentLocation = c.getStringOrNull(7),
                                filename = c.getStringOrNull(8),
                                dataPath = c.getStringOrNull(9),
                                text = c.getStringOrNull(10)
                            )
                        )
                    }
                }
            }
            map
        }.onFailure {
            Log.w(TAG, "Bulk MMS part query failed, falling back to per-message part queries", it)
        }.getOrNull()
    }

    private fun queryRawMmsPartsForMessage(
        mmsId: Long,
        shouldStop: () -> Boolean
    ): List<RawMmsPart> {
        val parts = mutableListOf<RawMmsPart>()
        val cursor = context.contentResolver.query(
            Uri.parse("content://mms/$mmsId/part"),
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
            "${Telephony.Mms.Part.SEQ} ASC, ${Telephony.Mms.Part._ID} ASC"
        ) ?: throw IllegalStateException("MMS part query returned null cursor for message $mmsId")
        cursor.use { c ->
            while (c.moveToNext() && !shouldStop()) {
                val partId = c.getLongOrNull(0) ?: continue
                val contentType = c.getStringOrNull(2)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                parts.add(
                    RawMmsPart(
                        partId = partId,
                        seq = c.getIntOrNull(1),
                        contentType = contentType,
                        name = c.getStringOrNull(3),
                        charset = c.getIntOrNull(4),
                        contentId = c.getStringOrNull(5),
                        contentLocation = c.getStringOrNull(6),
                        filename = c.getStringOrNull(7),
                        dataPath = c.getStringOrNull(8),
                        text = c.getStringOrNull(9)
                    )
                )
            }
        }
        return parts
    }

    private fun exportRawMmsParts(
        rawParts: List<RawMmsPart>,
        attachmentsDir: File,
        ioBuffer: ByteArray,
        shouldStop: () -> Boolean
    ): List<BackedUpMmsPart> {
        val parts = ArrayList<BackedUpMmsPart>(rawParts.size)
        for (raw in rawParts) {
            if (shouldStop()) break
            val isBinary = !raw.dataPath.isNullOrBlank() || (!isTextContentType(raw.contentType) && raw.text == null)
            var attachmentFile: String? = null
            var sha256: String? = null
            var sizeBytes: Long? = null

            if (isBinary) {
                val exported = exportMmsPartBinary(
                    partId = raw.partId,
                    contentType = raw.contentType,
                    suggestedName = raw.filename ?: raw.name ?: raw.contentLocation,
                    attachmentsDir = attachmentsDir,
                    hasTextFallback = raw.text != null,
                    ioBuffer = ioBuffer,
                    shouldStop = shouldStop
                )
                if (shouldStop()) break
                if (exported != null) {
                    attachmentFile = exported.relativePath
                    sha256 = exported.sha256
                    sizeBytes = exported.sizeBytes
                } else if (raw.text == null) {
                    continue
                }
            }

            parts.add(
                BackedUpMmsPart(
                    seq = raw.seq,
                    contentType = raw.contentType,
                    name = raw.name,
                    charset = raw.charset,
                    contentId = raw.contentId,
                    contentLocation = raw.contentLocation,
                    filename = raw.filename,
                    text = if (attachmentFile == null) raw.text else null,
                    attachmentFile = attachmentFile,
                    sha256 = sha256,
                    sizeBytes = sizeBytes
                )
            )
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
        ioBuffer: ByteArray,
        shouldStop: () -> Boolean
    ): ExportedBinaryPart? {
        val partUri = Uri.parse("content://mms/part/$partId")
        val inputStream = try {
            context.contentResolver.openInputStream(partUri)
        } catch (e: Exception) {
            if (hasTextFallback) return null
            throw IllegalStateException("Failed to open MMS attachment part $partId ($contentType)", e)
        } ?: run {
            if (hasTextFallback) return null
            throw IllegalStateException("MMS attachment stream returned null for part $partId ($contentType)")
        }

        return inputStream.use { rawIn ->
            if (!attachmentsDir.exists()) attachmentsDir.mkdirs()
            val tempFile = File.createTempFile("mms-part-", ".tmp", attachmentsDir)
            try {
                val digest = borrowSha256Digest()
                var totalBytes = 0L
                DigestInputStream(rawIn, digest).use { dis ->
                    FileOutputStream(tempFile).use { out ->
                        while (true) {
                            if (shouldStop()) {
                                tempFile.delete()
                                return@use
                            }
                            val read = dis.read(ioBuffer)
                            if (read <= 0) break
                            out.write(ioBuffer, 0, read)
                            totalBytes += read
                        }
                    }
                }
                if (shouldStop() || totalBytes == 0L) {
                    tempFile.delete()
                    return@use null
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
                    Log.w(TAG, "Failed to export MMS part $partId ($contentType), using text fallback", e)
                    null
                } else {
                    throw IllegalStateException("Failed to export MMS attachment part $partId ($contentType)", e)
                }
            }
        }
    }

    private fun insertSingleMms(
        inputDir: File,
        entry: BackedUpMmsEntry,
        threadIdCache: MutableMap<Set<String>, Long>,
        ioBuffer: ByteArray,
        shouldStop: () -> Boolean
    ): Boolean {
        val resolver = context.contentResolver
        val recipientSet = resolveMmsThreadRecipients(entry)
        val threadId = if (recipientSet.isNotEmpty()) {
            threadIdCache[recipientSet] ?: run {
                val resolved = runCatching {
                    Telephony.Threads.getOrCreateThreadId(context, recipientSet)
                }.onFailure {
                    Log.w(TAG, "Failed to resolve MMS thread ID for ${recipientSet.size} recipient(s)", it)
                }.getOrNull() ?: return false
                if (resolved <= 0L) return false
                threadIdCache[recipientSet] = resolved
                resolved
            }
        } else {
            null
        }

        val pduValues = ContentValues().apply {
            threadId?.let { put(Telephony.Mms.THREAD_ID, it) }
            put(Telephony.Mms.MESSAGE_BOX, entry.msgBox)
            put(Telephony.Mms.DATE, normalizeMmsTimestampSeconds(entry.dateSeconds))
            entry.dateSentSeconds?.let { put(Telephony.Mms.DATE_SENT, normalizeMmsTimestampSeconds(it)) }
            put(
                Telephony.Mms.MESSAGE_TYPE,
                entry.messageType ?: if (entry.msgBox == Telephony.Mms.MESSAGE_BOX_INBOX) 132 else 128
            )
            put(Telephony.Mms.CONTENT_TYPE, entry.contentType ?: DEFAULT_MMS_CONTENT_TYPE)
            entry.contentLocation?.let { put(Telephony.Mms.CONTENT_LOCATION, it) }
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
            if (Build.VERSION.SDK_INT >= 37) put(RESTRICTED_COLUMN, entry.restricted ?: 0)
        }

        val pduUri = runCatching { resolver.insert(Telephony.Mms.CONTENT_URI, pduValues) }
            .onFailure { Log.w(TAG, "Failed to insert MMS PDU at ${entry.dateSeconds}", it) }
            .getOrNull() ?: return false
        val mmsId = runCatching { ContentUris.parseId(pduUri) }.getOrDefault(-1L)
        if (mmsId <= 0L) {
            deletePduQuietly(pduUri)
            return false
        }

        try {
            val addrUri = Uri.parse("content://mms/$mmsId/addr")
            for (addr in entry.addresses) {
                if (shouldStop()) throw MmsImportCancelledException()
                val addrValues = ContentValues().apply {
                    put(Telephony.Mms.Addr.ADDRESS, addr.address)
                    put(Telephony.Mms.Addr.TYPE, addr.type)
                    put(Telephony.Mms.Addr.CHARSET, addr.charset ?: DEFAULT_CHARSET_UTF8)
                }
                if (resolver.insert(addrUri, addrValues) == null) {
                    throw IllegalStateException("MMS addr insert returned null")
                }
            }

            val partUriBase = Uri.parse("content://mms/$mmsId/part")
            for (part in entry.parts) {
                if (shouldStop()) throw MmsImportCancelledException()
                val attachmentFile = part.attachmentFile?.let { relPath ->
                    resolveAttachmentFile(inputDir, relPath)
                        ?: throw IllegalStateException("Invalid or missing MMS attachment: $relPath")
                }
                val partValues = ContentValues().apply {
                    part.seq?.let { put(Telephony.Mms.Part.SEQ, it) }
                    put(Telephony.Mms.Part.CONTENT_TYPE, part.contentType)
                    part.name?.let { put(Telephony.Mms.Part.NAME, it) }
                    part.charset?.let { put(Telephony.Mms.Part.CHARSET, it) }
                    part.contentId?.let { put(Telephony.Mms.Part.CONTENT_ID, it) }
                    part.contentLocation?.let { put(Telephony.Mms.Part.CONTENT_LOCATION, it) }
                    part.filename?.let { put(Telephony.Mms.Part.FILENAME, it) }
                    if (attachmentFile == null) {
                        part.text?.let { put(Telephony.Mms.Part.TEXT, it) }
                    }
                }
                if (attachmentFile != null) {
                    // MmsProvider names binary part files using System.currentTimeMillis();
                    // wait for the next millisecond tick so consecutive inserts cannot share a backing file.
                    while (System.currentTimeMillis() == lastBinaryPartInsertMs) {
                        if (shouldStop()) throw MmsImportCancelledException()
                        Thread.sleep(1)
                    }
                }
                val insertedPartUri = resolver.insert(partUriBase, partValues)
                    ?: throw IllegalStateException("MMS part insert returned null")

                if (attachmentFile != null) {
                    lastBinaryPartInsertMs = System.currentTimeMillis()
                    FileInputStream(attachmentFile).use { input ->
                        val outStream = resolver.openOutputStream(insertedPartUri)
                            ?: throw IllegalStateException("Failed to open output stream for $insertedPartUri")
                        outStream.use { output ->
                            while (true) {
                                if (shouldStop()) throw MmsImportCancelledException()
                                val read = input.read(ioBuffer)
                                if (read <= 0) break
                                output.write(ioBuffer, 0, read)
                            }
                        }
                    }
                }
            }
            return true
        } catch (cancelled: MmsImportCancelledException) {
            deletePduQuietly(pduUri)
            throw cancelled
        } catch (e: Exception) {
            Log.w(TAG, "Rolling back MMS $mmsId after failure", e)
            deletePduQuietly(pduUri)
            return false
        }
    }

    private fun deletePduQuietly(pduUri: Uri) {
        try {
            context.contentResolver.delete(pduUri, null, null)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to delete rolled-back MMS $pduUri", e)
        }
    }

    private fun loadExistingMmsDedupKeys(
        subjectsByHeader: Map<Pair<Long, Int>, Set<String>>,
        addressesByHeaderAndSubject: Map<Triple<Long, Int, String>, Set<String>>,
        countryIso: String?,
        e164Formatter: (String, String) -> String?,
        shouldStop: () -> Boolean
    ): Set<String> {
        if (subjectsByHeader.isEmpty() || shouldStop()) return emptySet()

        val matchedCandidates = mutableListOf<ExistingMmsCandidate>()
        val matchedMmsIds = HashSet<Long>()
        val cursor = context.contentResolver.query(
            Telephony.Mms.CONTENT_URI,
            arrayOf(
                Telephony.Mms._ID,
                Telephony.Mms.DATE,
                Telephony.Mms.MESSAGE_BOX,
                Telephony.Mms.SUBJECT,
                Telephony.Mms.CONTENT_LOCATION,
                Telephony.Mms.TRANSACTION_ID
            ),
            "${Telephony.Mms.MESSAGE_BOX} != ?",
            arrayOf(Telephony.Mms.MESSAGE_BOX_DRAFTS.toString()),
            null
        ) ?: throw IllegalStateException("Existing MMS query returned null cursor")

        cursor.use { c ->
            while (c.moveToNext() && !shouldStop()) {
                val mmsId = c.getLongOrNull(0) ?: continue
                val date = c.getLongOrNull(1) ?: continue
                val msgBox = c.getIntOrNull(2) ?: continue
                if (msgBox == Telephony.Mms.MESSAGE_BOX_DRAFTS) continue
                val dateSec = normalizeMmsTimestampSeconds(date)
                val expectedSubjects = subjectsByHeader[dateSec to msgBox] ?: continue
                val subject = c.getStringOrNull(3)
                val subjectKey = subject.orEmpty()
                if (subjectKey !in expectedSubjects) continue

                val expectedAddresses = addressesByHeaderAndSubject[Triple(dateSec, msgBox, subjectKey)] ?: continue
                val addresses = queryMmsAddresses(mmsId)
                val normalizedAddresses = normalizeMmsAddressesForDedup(addresses, countryIso, e164Formatter)
                if (normalizedAddresses !in expectedAddresses) continue

                matchedMmsIds.add(mmsId)
                matchedCandidates.add(
                    ExistingMmsCandidate(
                        mmsId = mmsId,
                        dateSeconds = dateSec,
                        msgBox = msgBox,
                        subject = subject,
                        contentLocation = c.getStringOrNull(4),
                        transactionId = c.getStringOrNull(5),
                        addresses = addresses,
                        normalizedAddresses = normalizedAddresses
                    )
                )
            }
        }
        if (matchedCandidates.isEmpty() || shouldStop()) return emptySet()

        val bulkPartsByMmsId = bulkLoadMmsParts(matchedMmsIds, shouldStop)
        val ioBuffer = ByteArray(IO_BUFFER_SIZE)
        val keys = HashSet<String>(matchedCandidates.size)

        for (candidate in matchedCandidates) {
            if (shouldStop()) break
            val rawParts = if (bulkPartsByMmsId != null) {
                bulkPartsByMmsId[candidate.mmsId].orEmpty()
            } else {
                queryRawMmsPartsForMessage(candidate.mmsId, shouldStop)
            }
            val fingerprints = buildExistingMmsPartFingerprints(rawParts, ioBuffer, shouldStop)
            if (shouldStop()) break
            keys.add(
                buildMmsDedupKey(
                    addresses = candidate.addresses,
                    dateSeconds = candidate.dateSeconds,
                    msgBox = candidate.msgBox,
                    subject = candidate.subject,
                    partFingerprints = fingerprints,
                    contentLocation = candidate.contentLocation,
                    transactionId = candidate.transactionId,
                    defaultCountryIso = countryIso,
                    e164Formatter = e164Formatter,
                    precomputedNormalizedAddresses = candidate.normalizedAddresses
                )
            )
        }
        return keys
    }

    private fun buildExistingMmsPartFingerprints(
        rawParts: List<RawMmsPart>,
        ioBuffer: ByteArray,
        shouldStop: () -> Boolean
    ): List<String> {
        val fingerprints = ArrayList<String>(rawParts.size)
        for (raw in rawParts) {
            if (shouldStop()) break
            if (raw.contentType.equals("application/smil", ignoreCase = true)) continue
            val sha256 = if (!raw.dataPath.isNullOrBlank() || (!isTextContentType(raw.contentType) && raw.text == null)) {
                hashExistingPart(raw.partId, ioBuffer, shouldStop)
            } else {
                null
            }
            if (shouldStop()) break
            buildMmsPartDedupFingerprint(
                seq = raw.seq,
                contentType = raw.contentType,
                sha256 = sha256,
                text = if (sha256 == null) raw.text else null,
                name = raw.name
            )?.let(fingerprints::add)
        }
        return fingerprints
    }

    private fun hashExistingPart(partId: Long, ioBuffer: ByteArray, shouldStop: () -> Boolean): String? = runCatching {
        context.contentResolver.openInputStream(Uri.parse("content://mms/part/$partId"))?.use { input ->
            val digest = borrowSha256Digest()
            var totalBytes = 0L
            while (true) {
                if (shouldStop()) return null
                val read = input.read(ioBuffer)
                if (read <= 0) break
                digest.update(ioBuffer, 0, read)
                totalBytes += read
            }
            if (totalBytes > 0L) bytesToHex(digest.digest()) else null
        }
    }.getOrNull()

    private fun resolveMmsThreadRecipients(entry: BackedUpMmsEntry): Set<String> {
        val fromThread = entry.threadRecipients
            .orEmpty()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(MMS_INSERT_ADDRESS_TOKEN, ignoreCase = true) }
            .toSet()
        if (fromThread.isNotEmpty()) return fromThread

        val valid = entry.addresses
            .filter { it.address.isNotBlank() && !it.address.equals(MMS_INSERT_ADDRESS_TOKEN, ignoreCase = true) }
        if (valid.isEmpty()) return emptySet()

        if (entry.msgBox != Telephony.Mms.MESSAGE_BOX_INBOX) {
            val recipients = valid.filter { it.type != PDU_HEADER_FROM }.mapTo(LinkedHashSet()) { it.address.trim() }
            if (recipients.isNotEmpty()) return recipients
        }
        return valid.mapTo(LinkedHashSet()) { it.address.trim() }
    }

    private fun isTextContentType(contentType: String): Boolean {
        val lower = contentType.trim().lowercase(Locale.US)
        return lower == "text/plain" || lower == "application/smil"
    }

    private fun resolveAttachmentExtension(contentType: String, suggestedName: String?): String {
        val fromMime = MimeTypeMap.getSingleton()
            .getExtensionFromMimeType(contentType.substringBefore(';').trim().lowercase(Locale.US))
            ?.takeIf { it.isNotBlank() && it.all { ch -> ch.isLetterOrDigit() } }
        if (fromMime != null) return fromMime.lowercase(Locale.US)

        val rawExt = suggestedName?.substringAfterLast('.', "")?.trim().orEmpty()
        return rawExt
            .takeIf { it.length in 1..10 && it.all { ch -> ch.isLetterOrDigit() } }
            ?.lowercase(Locale.US)
            .orEmpty()
    }

    private class MmsImportCancelledException : Exception()

    companion object {
        const val ATTACHMENTS_DIR_NAME = "attachments"
        private const val TAG = "MmsBackupHelper"
        private const val RESTRICTED_COLUMN = "restricted"
        private const val DEFAULT_MMS_CONTENT_TYPE = "application/vnd.wap.multipart.related"
        private const val DEFAULT_CHARSET_UTF8 = 106
        private const val PDU_HEADER_FROM = 137
        private const val IO_BUFFER_SIZE = 16 * 1024
        private const val BULK_MMS_PART_MIN_IDS = 4
        private const val MMS_PART_QUERY_IN_CHUNK_SIZE = 400
        private val WHITESPACE_REGEX = Regex("\\s+")

        private val MMS_EXPORT_PROJECTION: Array<String> = buildList {
            add(Telephony.Mms._ID)
            add(Telephony.Mms.THREAD_ID)
            add(Telephony.Mms.MESSAGE_BOX)
            add(Telephony.Mms.DATE)
            add(Telephony.Mms.DATE_SENT)
            add(Telephony.Mms.MESSAGE_TYPE)
            add(Telephony.Mms.CONTENT_TYPE)
            add(Telephony.Mms.CONTENT_LOCATION)
            add(Telephony.Mms.SUBJECT)
            add(Telephony.Mms.SUBJECT_CHARSET)
            add(Telephony.Mms.READ)
            add(Telephony.Mms.SEEN)
            add(Telephony.Mms.LOCKED)
            add(Telephony.Mms.MMS_VERSION)
            add(Telephony.Mms.MESSAGE_SIZE)
            add(Telephony.Mms.TEXT_ONLY)
            add(Telephony.Mms.TRANSACTION_ID)
            add(Telephony.Mms.MESSAGE_ID)
            add(Telephony.Mms.EXPIRY)
            add(Telephony.Mms.PRIORITY)
            if (Build.VERSION.SDK_INT >= 37) add(RESTRICTED_COLUMN)
        }.toTypedArray()

        internal fun resolveRecipientIds(
            recipientIds: String,
            canonicalById: Map<Long, String>
        ): List<String>? {
            val tokens = recipientIds.trim().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return null
            val resolved = ArrayList<String>(tokens.size)
            for (token in tokens) {
                val address = token.toLongOrNull()?.let(canonicalById::get) ?: return null
                if (!address.equals(MMS_INSERT_ADDRESS_TOKEN, ignoreCase = true)) {
                    resolved.add(address)
                }
            }
            return resolved.distinct().takeIf { it.isNotEmpty() }
        }

        internal fun resolveAttachmentFile(inputDir: File, relativePath: String): File? {
            if (relativePath.isBlank()) return null
            val expectedRoot = File(inputDir.canonicalFile, ATTACHMENTS_DIR_NAME)
            if (expectedRoot.canonicalFile != expectedRoot) return null
            val candidate = File(inputDir, relativePath).canonicalFile
            val rootPrefix = expectedRoot.path + File.separator
            if (!candidate.path.startsWith(rootPrefix)) return null
            return candidate.takeIf { it.isFile }
        }
    }
}
