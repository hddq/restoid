package io.github.hddq.restoid.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import io.github.hddq.restoid.model.BackedUpSmsEntry
import io.github.hddq.restoid.model.MessagesBackupArchive
import io.github.hddq.restoid.model.buildSmsDedupKey
import io.github.hddq.restoid.model.memoizeE164Formatter
import io.github.hddq.restoid.model.toDedupKey
import io.github.hddq.restoid.util.PrettyLenientJson
import io.github.hddq.restoid.util.getIntOrNull
import io.github.hddq.restoid.util.getLongOrNull
import io.github.hddq.restoid.util.getStringOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.Locale

data class ExportedMessagesResult(
    val smsCount: Int,
    val mmsCount: Int = 0,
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
    private val mmsBackupHelper = MmsBackupHelper(context)

    fun hasReadSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    fun canWriteSms(): Boolean = smsRoleManager.isDefaultSmsApp() || smsRoleManager.canUsePrivilegedAccess()

    suspend fun exportMessages(
        outputDir: File,
        includeMms: Boolean = true,
        shouldStop: () -> Boolean = { false }
    ): ExportedMessagesResult = withContext(Dispatchers.IO) {
        outputDir.deleteRecursively()
        outputDir.mkdirs()

        val entries = mutableListOf<BackedUpSmsEntry>()
        val cursor = querySmsWithProjection()
            ?: throw IllegalStateException("SMS query returned null cursor")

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
            val restrictedIdx = c.getColumnIndex(RESTRICTED_COLUMN)

            while (c.moveToNext() && !shouldStop()) {
                val date = c.getLongOrNull(dateIdx) ?: continue
                val type = c.getIntOrNull(typeIdx) ?: continue
                // Drafts are skipped: inserting one makes the provider delete existing drafts in that thread.
                if (type == Telephony.Sms.MESSAGE_TYPE_DRAFT) continue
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
                        errorCode = c.getIntOrNull(errorCodeIdx),
                        restricted = c.getIntOrNull(restrictedIdx)
                    )
                )
            }
        }

        val mmsEntries = if (includeMms && !shouldStop()) {
            mmsBackupHelper.exportMmsEntries(outputDir, shouldStop)
        } else {
            emptyList()
        }

        val archive = MessagesBackupArchive(
            version = 1,
            countryIso = resolveDeviceCountryIso(),
            sms = entries,
            mms = mmsEntries
        )
        val archiveFile = File(outputDir, MESSAGES_FILE_NAME)
        archiveFile.writeText(PrettyLenientJson.encodeToString(archive))

        val totalSizeBytes = outputDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        ExportedMessagesResult(
            smsCount = entries.size,
            mmsCount = mmsEntries.size,
            totalSizeBytes = totalSizeBytes,
            outputDir = outputDir
        )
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
        val smsEntries = archive.sms.filter { it.type != Telephony.Sms.MESSAGE_TYPE_DRAFT }
        val mmsEntries = if (includeMms) {
            archive.mms.filter { it.msgBox != Telephony.Mms.MESSAGE_BOX_DRAFTS }
        } else {
            emptyList()
        }
        val totalOverall = smsEntries.size + mmsEntries.size
        if (totalOverall == 0) {
            return@withContext ImportedMessagesResult(0, 0, 0)
        }

        // Use one country for archived and on-device addresses so national-format numbers
        // produce matching dedup keys when the backup came from another country.
        val countryIso = archive.countryIso?.takeIf { it.length == 2 } ?: resolveDeviceCountryIso()
        val e164Formatter = memoizeE164Formatter { number, country ->
            PhoneNumberUtils.formatNumberToE164(number, country)
        }

        smsRoleManager.withSmsWriteAccess {
            val smsResult = if (smsEntries.isNotEmpty()) {
                importSmsEntries(
                    smsEntries = smsEntries,
                    countryIso = countryIso,
                    e164Formatter = e164Formatter,
                    totalOverall = totalOverall,
                    shouldStop = shouldStop,
                    onMessageProcessed = onMessageProcessed
                )
            } else {
                ImportedMessagesResult(0, 0, 0)
            }
            val mmsResult = if (mmsEntries.isNotEmpty() && !shouldStop()) {
                mmsBackupHelper.importMmsEntries(
                    inputDir = inputDir,
                    mmsEntries = mmsEntries,
                    countryIso = countryIso,
                    e164Formatter = e164Formatter,
                    processedOffset = smsEntries.size,
                    totalOverall = totalOverall,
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
        countryIso: String?,
        e164Formatter: (String, String) -> String?,
        totalOverall: Int,
        shouldStop: () -> Boolean,
        onMessageProcessed: (processed: Int, total: Int, label: String?) -> Unit
    ): ImportedMessagesResult {
        val resolver = context.contentResolver
        val authority = Telephony.Sms.CONTENT_URI.authority ?: "sms"
        val existingKeys = loadExistingSmsKeys(countryIso, e164Formatter).toMutableSet()

        var restoredCount = 0
        var skippedCount = 0
        var failedCount = 0
        var useOptionalColumns = true
        val total = smsEntries.size
        val pendingEntries = mutableListOf<Pair<BackedUpSmsEntry, String>>()

        fun applySmsBatch(
            entries: List<Pair<BackedUpSmsEntry, String>>,
            includeOptionalColumns: Boolean
        ): Boolean {
            val ops = ArrayList<ContentProviderOperation>(entries.size)
            entries.forEach { (entry, _) ->
                ops.add(buildSmsInsertOperation(entry, includeOptionalColumns = includeOptionalColumns))
            }
            val results = resolver.applyBatch(authority, ops)
            if (results.size == entries.size) {
                entries.forEachIndexed { idx, (_, key) ->
                    val uri = results[idx].uri
                    if (uri != null && uri.lastPathSegment != "0") {
                        existingKeys.add(key)
                        restoredCount++
                    } else {
                        failedCount++
                    }
                }
            } else {
                entries.forEach { (_, key) -> existingKeys.add(key) }
                restoredCount += entries.size
            }
            return true
        }

        fun flushBatch() {
            if (pendingEntries.isEmpty()) return
            try {
                applySmsBatch(pendingEntries, includeOptionalColumns = useOptionalColumns)
            } catch (batchEx: Exception) {
                android.util.Log.w(TAG, "SMS batch insert failed, falling back to single inserts", batchEx)
                val reloadedKeys = loadExistingSmsKeys(countryIso, e164Formatter)
                existingKeys.addAll(reloadedKeys)
                val remaining = ArrayList<Pair<BackedUpSmsEntry, String>>(pendingEntries.size)
                for (pair in pendingEntries) {
                    if (pair.second in reloadedKeys) {
                        restoredCount++
                    } else {
                        remaining.add(pair)
                    }
                }

                var optionalSucceeded = 0
                var minimalFallbackSucceeded = 0
                var postTailReloadedKeys: Set<String>? = null
                var idx = 0
                while (idx < remaining.size) {
                    if (shouldStop()) break
                    val (entry, key) = remaining[idx]
                    if (postTailReloadedKeys != null && key in postTailReloadedKeys) {
                        restoredCount++
                        idx++
                        continue
                    }
                    val inserted = if (useOptionalColumns) {
                        val optionalResult = runCatching {
                            val uri = resolver.applyBatch(
                                authority,
                                arrayListOf(buildSmsInsertOperation(entry, includeOptionalColumns = true))
                            ).firstOrNull()?.uri
                            uri != null && uri.lastPathSegment != "0"
                        }
                        if (optionalResult.isSuccess) {
                            if (optionalResult.getOrDefault(false)) optionalSucceeded++
                            optionalResult.getOrDefault(false)
                        } else {
                            runCatching {
                                val uri = resolver.applyBatch(
                                    authority,
                                    arrayListOf(buildSmsInsertOperation(entry, includeOptionalColumns = false))
                                ).firstOrNull()?.uri
                                uri != null && uri.lastPathSegment != "0"
                            }.onFailure { singleEx ->
                                android.util.Log.w(TAG, "Failed to import SMS at ${entry.date}", singleEx)
                            }.getOrDefault(false).also { minimalOk ->
                                if (minimalOk) minimalFallbackSucceeded++
                            }
                        }
                    } else {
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
                    idx++

                    if (useOptionalColumns &&
                        optionalSucceeded == 0 &&
                        minimalFallbackSucceeded >= OPTIONAL_FALLBACK_LATCH_THRESHOLD
                    ) {
                        useOptionalColumns = false
                        if (idx < remaining.size && !shouldStop()) {
                            val tail = remaining.subList(idx, remaining.size)
                            val tailBatched = runCatching {
                                applySmsBatch(tail, includeOptionalColumns = false)
                            }.getOrDefault(false)
                            if (tailBatched) break
                            postTailReloadedKeys = loadExistingSmsKeys(countryIso, e164Formatter)
                            existingKeys.addAll(postTailReloadedKeys)
                        }
                    }
                }
                if (useOptionalColumns && optionalSucceeded == 0 && minimalFallbackSucceeded > 0) {
                    useOptionalColumns = false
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
            if (index == 0 || (index + 1) % PROGRESS_CALLBACK_STRIDE == 0 || index + 1 == total) {
                onMessageProcessed(index + 1, totalOverall, entry.address?.takeIf { it.isNotBlank() })
            }

            val dedupKey = entry.toDedupKey(countryIso, e164Formatter)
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
                    if (Build.VERSION.SDK_INT >= 37) withValue(RESTRICTED_COLUMN, entry.restricted ?: 0)
                }
            }
            .build()
    }

    private fun loadExistingSmsKeys(
        defaultCountryIso: String?,
        e164Formatter: (String, String) -> String?
    ): Set<String> {
        val keys = HashSet<String>()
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
        return keys
    }

    private fun querySmsWithProjection() = try {
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            SMS_EXPORT_PROJECTION,
            "${Telephony.Sms.TYPE} != ?",
            arrayOf(Telephony.Sms.MESSAGE_TYPE_DRAFT.toString()),
            "${Telephony.Sms.DATE} ASC"
        )
    } catch (e: Exception) {
        android.util.Log.w(TAG, "Explicit SMS projection failed, falling back to full projection", e)
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            null,
            null,
            null,
            "${Telephony.Sms.DATE} ASC"
        )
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
        private const val TAG = "MessagesBackupRepository"
        // Android 17+ column; rows inserted without it default to restricted (hidden from apps
        // that are not the default SMS app), so restore writes the backed-up value or 0.
        private const val RESTRICTED_COLUMN = "restricted"
        private const val INSERT_BATCH_SIZE = 100
        private const val PROGRESS_CALLBACK_STRIDE = 10
        private const val OPTIONAL_FALLBACK_LATCH_THRESHOLD = 3

        private val SMS_EXPORT_PROJECTION: Array<String> = buildList {
            add(Telephony.Sms.ADDRESS)
            add(Telephony.Sms.BODY)
            add(Telephony.Sms.DATE)
            add(Telephony.Sms.DATE_SENT)
            add(Telephony.Sms.TYPE)
            add(Telephony.Sms.READ)
            add(Telephony.Sms.SEEN)
            add(Telephony.Sms.STATUS)
            add(Telephony.Sms.LOCKED)
            add(Telephony.Sms.SUBJECT)
            add(Telephony.Sms.PROTOCOL)
            add(Telephony.Sms.SERVICE_CENTER)
            add(Telephony.Sms.REPLY_PATH_PRESENT)
            add(Telephony.Sms.ERROR_CODE)
            if (Build.VERSION.SDK_INT >= 37) add(RESTRICTED_COLUMN)
        }.toTypedArray()
    }
}
