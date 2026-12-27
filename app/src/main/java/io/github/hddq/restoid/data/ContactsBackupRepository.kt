package io.github.hddq.restoid.data

import android.Manifest
import android.accounts.AccountManager
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.BackedUpContactAccountSummary
import io.github.hddq.restoid.model.BackedUpContactDataRow
import io.github.hddq.restoid.model.BackedUpContactGroup
import io.github.hddq.restoid.model.BackedUpRawContact
import io.github.hddq.restoid.model.ContactAccountInfo
import io.github.hddq.restoid.model.ContactsBackupArchive
import io.github.hddq.restoid.model.buildContactAccountSelectionKey
import io.github.hddq.restoid.model.buildContactDedupKeys
import io.github.hddq.restoid.model.coalesceContactsForImport
import io.github.hddq.restoid.model.extractDedupKeys
import io.github.hddq.restoid.model.filterContactsArchiveForRestore
import io.github.hddq.restoid.model.memoizeE164Formatter
import io.github.hddq.restoid.model.selectExportedContactGroups
import io.github.hddq.restoid.model.summarizeBackedUpContactAccounts
import io.github.hddq.restoid.util.PrettyLenientJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.Locale

data class ExportedContactsResult(
    val contactCount: Int,
    val totalSizeBytes: Long,
    val outputDir: File,
    val accounts: List<BackedUpContactAccountSummary> = emptyList()
)

data class ImportedContactsResult(
    val restoredCount: Int,
    val skippedCount: Int,
    val failedCount: Int,
    val failedGroupCount: Int = 0,
    val failedPhotoCount: Int = 0,
    val unmatchedSelection: Boolean = false
)

private data class EnsureLocalGroupsResult(
    val titleToId: Map<String, Long>,
    val failedTitles: Set<String>
)

private data class PendingContactInsert(
    val contact: BackedUpRawContact,
    val dedupKeys: Set<String>,
    val photoBytes: ByteArray?,
    val photoReadFailed: Boolean,
    val rawContactOpIndex: Int
)

internal fun resolveSafePhotoFile(photosDir: File, photoFileName: String): File? {
    if (photoFileName.isBlank()) return null
    val photosPath = photosDir.toPath().normalize()
    if (!Files.isDirectory(photosPath, LinkOption.NOFOLLOW_LINKS)) return null
    if (photosPath.parent?.let { Files.isSymbolicLink(it) } == true) return null
    val photosRealPath = runCatching { photosPath.toRealPath() }.getOrNull() ?: return null
    val candidatePath = runCatching { photosRealPath.resolve(photoFileName).normalize() }.getOrNull() ?: return null
    if (!candidatePath.startsWith(photosRealPath) || candidatePath == photosRealPath) return null

    var current: Path? = candidatePath
    while (current != null && current != photosRealPath) {
        if (Files.isSymbolicLink(current)) return null
        current = current.parent
    }

    val realCandidate = runCatching { candidatePath.toRealPath() }.getOrNull() ?: return null
    if (!realCandidate.startsWith(photosRealPath) || realCandidate == photosRealPath) return null
    if (!Files.isRegularFile(realCandidate, LinkOption.NOFOLLOW_LINKS)) return null
    return realCandidate.toFile()
}

class ContactsBackupRepository(private val context: Context) {

    fun hasReadContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun hasWriteContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED

    suspend fun queryDeviceContactAccounts(): List<ContactAccountInfo> = withContext(Dispatchers.IO) {
        if (!hasReadContactsPermission()) return@withContext emptyList()

        val resolver = context.contentResolver
        val readOnlyAccountTypes = ContentResolver.getSyncAdapterTypes()
            .filter { it.authority == ContactsContract.AUTHORITY && !it.supportsUploading() }
            .mapTo(hashSetOf()) { it.accountType }

        val authenticatorLabelByType = resolveAuthenticatorLabels()
        val localDisplayName = context.getString(R.string.device_data_contacts_local_account)
        val accountsByKey = linkedMapOf<String, ContactAccountInfo>()

        resolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            arrayOf(
                ContactsContract.RawContacts.ACCOUNT_TYPE,
                ContactsContract.RawContacts.ACCOUNT_NAME
            ),
            "${ContactsContract.RawContacts.DELETED} = 0",
            null,
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val accountType = cursor.getString(0).orEmpty()
                val accountName = cursor.getString(1).orEmpty()
                val selectionKey = buildContactAccountSelectionKey(accountType, accountName)
                if (selectionKey in accountsByKey) continue

                val isLocal = accountType.isEmpty() && accountName.isEmpty()
                val isReadOnly = !isLocal && accountType in readOnlyAccountTypes
                val accountTypeLabel = if (isLocal) {
                    null
                } else {
                    authenticatorLabelByType[accountType] ?: accountType.trim().ifEmpty { null }
                }
                val trimmedAccountName = accountName.trim()
                val displayName = when {
                    isLocal -> localDisplayName
                    trimmedAccountName.isNotEmpty() -> trimmedAccountName
                    else -> accountTypeLabel ?: accountType.trim().ifEmpty { accountName }
                }

                accountsByKey[selectionKey] = ContactAccountInfo(
                    selectionKey = selectionKey,
                    accountName = accountName,
                    accountType = accountType,
                    displayName = displayName,
                    accountTypeLabel = accountTypeLabel,
                    isLocal = isLocal,
                    isReadOnly = isReadOnly
                )
            }
        }

        accountsByKey.values.sortedWith(
            compareBy<ContactAccountInfo> { !it.isLocal }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.displayName }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.accountType }
        )
    }

    private fun resolveAuthenticatorLabels(): Map<String, String> {
        val packageManager = context.packageManager
        val authenticators = runCatching {
            AccountManager.get(context).authenticatorTypes
        }.getOrDefault(emptyArray())

        val labels = HashMap<String, String>(authenticators.size)
        for (auth in authenticators) {
            if (auth.type.isNullOrBlank() || auth.labelId == 0) continue
            val label = runCatching {
                packageManager.getText(auth.packageName, auth.labelId, null)
                    ?.toString()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            }.getOrNull()
            if (label != null) {
                labels.putIfAbsent(auth.type, label)
            }
        }
        return labels
    }

    suspend fun exportContacts(
        outputDir: File,
        selectAllContactAccounts: Boolean,
        selectedContactAccountKeys: Set<String>,
        shouldStop: () -> Boolean = { false }
    ): ExportedContactsResult = withContext(Dispatchers.IO) {
        if (!selectAllContactAccounts && selectedContactAccountKeys.isEmpty()) {
            throw IllegalStateException(context.getString(R.string.error_contacts_none_selected))
        }

        outputDir.deleteRecursively()
        outputDir.mkdirs()

        val resolver = context.contentResolver
        val readOnlyAccountTypes = ContentResolver.getSyncAdapterTypes()
            .filter { it.authority == ContactsContract.AUTHORITY && !it.supportsUploading() }
            .mapTo(hashSetOf()) { it.accountType }

        val groupById = mutableMapOf<Long, BackedUpContactGroup>()
        resolver.query(
            ContactsContract.Groups.CONTENT_URI,
            arrayOf(
                ContactsContract.Groups._ID,
                ContactsContract.Groups.TITLE,
                ContactsContract.Groups.NOTES,
                ContactsContract.Groups.ACCOUNT_NAME,
                ContactsContract.Groups.ACCOUNT_TYPE
            ),
            "${ContactsContract.Groups.DELETED} = 0",
            null,
            null
        )?.use { cursor ->
            while (cursor.moveToNext() && !shouldStop()) {
                val title = cursor.getString(1)?.trim().orEmpty()
                if (title.isEmpty()) continue
                val accountName = cursor.getString(3)
                val accountType = cursor.getString(4)
                val groupSelectionKey = buildContactAccountSelectionKey(accountType, accountName)
                if (!selectAllContactAccounts && groupSelectionKey !in selectedContactAccountKeys) continue
                groupById[cursor.getLong(0)] = BackedUpContactGroup(
                    title = title,
                    notes = cursor.getString(2),
                    accountName = accountName,
                    accountType = accountType
                )
            }
        }

        val rawHeaders = linkedMapOf<Long, BackedUpRawContact>()
        var totalRawContacts = 0
        resolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            arrayOf(
                ContactsContract.RawContacts._ID,
                ContactsContract.RawContacts.ACCOUNT_NAME,
                ContactsContract.RawContacts.ACCOUNT_TYPE,
                ContactsContract.RawContacts.STARRED,
                ContactsContract.RawContacts.CUSTOM_RINGTONE,
                ContactsContract.RawContacts.SEND_TO_VOICEMAIL,
                ContactsContract.RawContacts.DISPLAY_NAME_PRIMARY
            ),
            "${ContactsContract.RawContacts.DELETED} = 0",
            null,
            "${ContactsContract.RawContacts._ID} ASC"
        )?.use { cursor ->
            while (cursor.moveToNext() && !shouldStop()) {
                totalRawContacts++
                val accountName = cursor.getString(1)
                val accountType = cursor.getString(2)
                val isReadOnly = accountType != null && accountType in readOnlyAccountTypes
                val selectionKey = buildContactAccountSelectionKey(accountType, accountName)
                if (!selectAllContactAccounts && selectionKey !in selectedContactAccountKeys) continue
                rawHeaders[cursor.getLong(0)] = BackedUpRawContact(
                    accountName = accountName,
                    accountType = accountType,
                    readOnly = isReadOnly,
                    starred = cursor.getInt(3) == 1,
                    customRingtone = cursor.getString(4),
                    sendToVoicemail = cursor.getInt(5) == 1,
                    displayName = cursor.getString(6)
                )
            }
        }

        val dataRowsByRawId = mutableMapOf<Long, MutableList<BackedUpContactDataRow>>()
        val groupIdsByRawId = mutableMapOf<Long, MutableSet<Long>>()
        val thumbnailsByRawId = mutableMapOf<Long, ByteArray>()
        val rawIdsWithDisplayPhoto = HashSet<Long>()
        val isPartialExport = !selectAllContactAccounts && rawHeaders.size < totalRawContacts

        if (rawHeaders.isNotEmpty() && !shouldStop()) {
            val dataColumns = (1..15).map { "data$it" }.toTypedArray()
            val projection = arrayOf(
                ContactsContract.Data.RAW_CONTACT_ID,
                ContactsContract.Data.MIMETYPE,
                ContactsContract.Data.IS_PRIMARY,
                ContactsContract.Data.IS_SUPER_PRIMARY,
                *dataColumns
            )
            val dataQueries: List<Pair<String?, Array<String>?>> = if (isPartialExport) {
                rawHeaders.keys.chunked(QUERY_IN_CHUNK_SIZE).map { chunk ->
                    val placeholders = chunk.joinToString(",") { "?" }
                    "${ContactsContract.Data.RAW_CONTACT_ID} IN ($placeholders)" to
                        chunk.map { it.toString() }.toTypedArray()
                }
            } else {
                listOf(null to null)
            }
            for ((selection, selectionArgs) in dataQueries) {
                if (shouldStop()) break
                resolver.query(
                    ContactsContract.Data.CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    "${ContactsContract.Data._ID} ASC"
                )?.use { cursor ->
                    while (cursor.moveToNext() && !shouldStop()) {
                        val rawId = cursor.getLong(0)
                        if (rawId !in rawHeaders) continue
                        val mimeType = cursor.getString(1) ?: continue

                        when (mimeType) {
                            ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE -> {
                                val photoFileIdCol = 4 + 13 // data14 = Photo.PHOTO_FILE_ID
                                if (!cursor.isNull(photoFileIdCol) && cursor.getLong(photoFileIdCol) > 0L) {
                                    rawIdsWithDisplayPhoto.add(rawId)
                                }
                                val photoCol = 4 + 14 // data15 = Photo.PHOTO
                                if (cursor.getType(photoCol) == Cursor.FIELD_TYPE_BLOB) {
                                    cursor.getBlob(photoCol)?.takeIf { it.isNotEmpty() }?.let {
                                        thumbnailsByRawId[rawId] = it
                                    }
                                }
                            }
                            ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE -> {
                                val groupCol = 4 // data1 = GroupMembership.GROUP_ROW_ID
                                if (!cursor.isNull(groupCol)) {
                                    val groupId = cursor.getLong(groupCol)
                                    if (groupId in groupById) {
                                        groupIdsByRawId.getOrPut(rawId) { linkedSetOf() }.add(groupId)
                                    }
                                }
                            }
                            else -> {
                                val dataMap = sortedMapOf<String, String>()
                                for (i in dataColumns.indices) {
                                    val colIdx = 4 + i
                                    if (cursor.isNull(colIdx)) continue
                                    val value = when (cursor.getType(colIdx)) {
                                        Cursor.FIELD_TYPE_STRING -> cursor.getString(colIdx)
                                        Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(colIdx).toString()
                                        Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(colIdx).toString()
                                        else -> null
                                    }
                                    if (value != null) dataMap[dataColumns[i]] = value
                                }
                                if (dataMap.isNotEmpty()) {
                                    dataRowsByRawId.getOrPut(rawId) { mutableListOf() }.add(
                                        BackedUpContactDataRow(
                                            mimeType = mimeType,
                                            isPrimary = cursor.getInt(2) == 1,
                                            isSuperPrimary = cursor.getInt(3) == 1,
                                            data = dataMap
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val photosDir = File(outputDir, PHOTOS_DIR_NAME)
        val referencedGroupIds = linkedSetOf<Long>()
        val exportedContacts = rawHeaders.entries.mapNotNull { (rawId, header) ->
            if (shouldStop()) return@mapNotNull null
            val rows = dataRowsByRawId[rawId].orEmpty()
            if (rows.isEmpty() && header.displayName.isNullOrBlank()) return@mapNotNull null

            val photoBytes = if (rawId in rawIdsWithDisplayPhoto) {
                readDisplayPhotoBytes(rawId) ?: thumbnailsByRawId[rawId]
            } else {
                thumbnailsByRawId[rawId]
            }
            val photoFileName = if (photoBytes != null && photoBytes.isNotEmpty()) {
                photosDir.mkdirs()
                val fileName = "contact_$rawId.jpg"
                File(photosDir, fileName).writeBytes(photoBytes)
                fileName
            } else {
                null
            }

            val resolvedName = header.displayName?.takeIf { it.isNotBlank() }
                ?: rows.firstOrNull { it.mimeType == ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE }
                    ?.data?.get(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME)

            val contactGroupIds = groupIdsByRawId[rawId].orEmpty()
            referencedGroupIds.addAll(contactGroupIds)
            val groupTitles = contactGroupIds.mapNotNull { groupById[it]?.title }.toSortedSet().toList()

            header.copy(
                displayName = resolvedName,
                photoFileName = photoFileName,
                groupTitles = groupTitles,
                dataRows = rows
            )
        }

        val referencedGroupTitles = exportedContacts.flatMapTo(linkedSetOf()) { it.groupTitles }
        val referencedGroups = groupById.entries
            .filter { it.key in referencedGroupIds }
            .map { it.value }
        val archive = ContactsBackupArchive(
            version = 1,
            groups = selectExportedContactGroups(
                groups = referencedGroups,
                referencedGroupTitles = referencedGroupTitles,
                selectAllContactAccounts = selectAllContactAccounts,
                selectedContactAccountKeys = selectedContactAccountKeys
            ),
            contacts = exportedContacts
        )
        File(outputDir, CONTACTS_FILE_NAME).writeText(PrettyLenientJson.encodeToString(archive))

        val totalSizeBytes = outputDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val accountSummaries = summarizeBackedUpContactAccounts(
            contacts = exportedContacts,
            localDisplayName = context.getString(R.string.device_data_contacts_local_account),
            authenticatorLabelByType = resolveAuthenticatorLabels(),
            readOnlyAccountTypes = readOnlyAccountTypes
        )
        ExportedContactsResult(exportedContacts.size, totalSizeBytes, outputDir, accountSummaries)
    }

    fun parseContactAccountsFromArchiveJson(content: String): List<BackedUpContactAccountSummary> {
        val archive = PrettyLenientJson.decodeFromString<ContactsBackupArchive>(content)
        // Backwards compatibility: legacy snapshots lack contact account summaries in restoid.json;
        // resolve authenticator labels on the restoring device as a best-effort fallback.
        return summarizeBackedUpContactAccounts(
            contacts = archive.contacts,
            localDisplayName = context.getString(R.string.device_data_contacts_local_account),
            authenticatorLabelByType = resolveAuthenticatorLabels()
        )
    }

    suspend fun importContacts(
        inputDir: File,
        selectAllContactAccounts: Boolean = true,
        selectedContactAccountKeys: Set<String> = emptySet(),
        shouldStop: () -> Boolean = { false },
        onContactProcessed: (processed: Int, total: Int, displayName: String?) -> Unit = { _, _, _ -> }
    ): ImportedContactsResult = withContext(Dispatchers.IO) {
        if (!selectAllContactAccounts && selectedContactAccountKeys.isEmpty()) {
            throw IllegalStateException(context.getString(R.string.restore_error_contacts_none_selected))
        }
        val archiveFile = File(inputDir, CONTACTS_FILE_NAME)
        require(archiveFile.exists()) { "Contacts backup file not found: ${archiveFile.absolutePath}" }

        val rawArchive = PrettyLenientJson.decodeFromString<ContactsBackupArchive>(archiveFile.readText())
        val archive = filterContactsArchiveForRestore(
            archive = rawArchive,
            selectAllContactAccounts = selectAllContactAccounts,
            selectedContactAccountKeys = selectedContactAccountKeys
        )
        if (!selectAllContactAccounts && archive.contacts.isEmpty()) {
            return@withContext ImportedContactsResult(
                restoredCount = 0,
                skippedCount = 0,
                failedCount = 0,
                unmatchedSelection = true
            )
        }
        val photosDir = File(inputDir, PHOTOS_DIR_NAME)
        val resolver = context.contentResolver
        val deviceCountryIso = resolveDeviceCountryIso()
        val e164Formatter = memoizeE164Formatter { number, country ->
            PhoneNumberUtils.formatNumberToE164(number, country)
        }

        val contactsToImport = coalesceContactsForImport(archive.contacts, deviceCountryIso, e164Formatter)
        val existingKeys = if (hasReadContactsPermission()) {
            loadExistingDedupKeys(deviceCountryIso, e164Formatter).toMutableSet()
        } else {
            mutableSetOf()
        }
        val groupsResult = ensureLocalGroups(archive.groups, shouldStop)
        val failedGroupTitles = groupsResult.failedTitles.toMutableSet()

        var restoredCount = 0
        var skippedCount = 0
        var failedCount = 0
        var failedPhotoCount = 0
        val total = contactsToImport.size

        val pendingBatch = ArrayList<PendingContactInsert>()
        val pendingOps = ArrayList<ContentProviderOperation>()
        var pendingInlinePhotoBytes = 0

        fun appendContactOps(
            targetOps: MutableList<ContentProviderOperation>,
            contact: BackedUpRawContact,
            photoBytes: ByteArray?,
            rawContactOpIndex: Int,
            recordMissingGroups: Boolean
        ) {
            targetOps.add(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withYieldAllowed(true)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                    .withValue(ContactsContract.RawContacts.STARRED, if (contact.starred) 1 else 0)
                    .withValue(ContactsContract.RawContacts.SEND_TO_VOICEMAIL, if (contact.sendToVoicemail) 1 else 0)
                    .apply {
                        if (!contact.customRingtone.isNullOrEmpty()) {
                            withValue(ContactsContract.RawContacts.CUSTOM_RINGTONE, contact.customRingtone)
                        }
                    }
                    .build()
            )

            contact.dataRows.forEach { row ->
                val builder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactOpIndex)
                    .withValue(ContactsContract.Data.MIMETYPE, row.mimeType)
                    .withValue(ContactsContract.Data.IS_PRIMARY, if (row.isPrimary) 1 else 0)
                    .withValue(ContactsContract.Data.IS_SUPER_PRIMARY, if (row.isSuperPrimary) 1 else 0)
                row.data.forEach { (col, value) -> builder.withValue(col, value) }
                targetOps.add(builder.build())
            }

            contact.groupTitles.forEach { rawTitle ->
                val title = rawTitle.trim()
                if (title.isEmpty()) return@forEach
                val groupId = groupsResult.titleToId[title]
                if (groupId == null) {
                    if (recordMissingGroups) {
                        android.util.Log.w(TAG, "Missing local group ID for '$title' on contact ${contact.displayName}")
                        failedGroupTitles.add(title)
                    }
                    return@forEach
                }
                targetOps.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactOpIndex)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, groupId)
                        .build()
                )
            }

            if (photoBytes != null && photoBytes.size <= INLINE_PHOTO_LIMIT_BYTES) {
                targetOps.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactOpIndex)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, photoBytes)
                        .build()
                )
            }
        }

        fun flushContactBatch() {
            if (pendingBatch.isEmpty()) return
            try {
                val results = resolver.applyBatch(ContactsContract.AUTHORITY, pendingOps)
                for (item in pendingBatch) {
                    val insertedRawUri = results.getOrNull(item.rawContactOpIndex)?.uri
                    if (insertedRawUri == null) {
                        android.util.Log.w(TAG, "Contact insert returned no URI for ${item.contact.displayName}")
                        failedCount++
                        continue
                    }
                    var contactPhotoFailed = item.photoReadFailed
                    if (item.photoBytes != null && item.photoBytes.size > INLINE_PHOTO_LIMIT_BYTES) {
                        if (!writeDisplayPhotoBytes(insertedRawUri, item.photoBytes)) {
                            contactPhotoFailed = true
                        }
                    }
                    if (contactPhotoFailed) {
                        failedPhotoCount++
                    }
                    existingKeys.addAll(item.dedupKeys)
                    restoredCount++
                }
            } catch (batchEx: Exception) {
                android.util.Log.w(TAG, "Contacts batch insert failed (${pendingBatch.size} contacts), falling back per contact", batchEx)
                val reloadedKeys = if (hasReadContactsPermission()) {
                    loadExistingDedupKeys(deviceCountryIso, e164Formatter)
                } else {
                    emptySet()
                }
                existingKeys.addAll(reloadedKeys)

                for (item in pendingBatch) {
                    if (shouldStop()) break
                    if (item.dedupKeys.isNotEmpty() && item.dedupKeys.any { it in reloadedKeys }) {
                        // Already committed before a yield point in the failed batch.
                        if (item.photoReadFailed) failedPhotoCount++
                        restoredCount++
                        continue
                    }
                    val singleOps = ArrayList<ContentProviderOperation>()
                    appendContactOps(
                        targetOps = singleOps,
                        contact = item.contact,
                        photoBytes = item.photoBytes,
                        rawContactOpIndex = 0,
                        recordMissingGroups = false
                    )
                    try {
                        val insertedRawUri = resolver.applyBatch(ContactsContract.AUTHORITY, singleOps).firstOrNull()?.uri
                        if (insertedRawUri == null) {
                            android.util.Log.w(TAG, "Contact insert returned no URI for ${item.contact.displayName}")
                            failedCount++
                            continue
                        }
                        var contactPhotoFailed = item.photoReadFailed
                        if (item.photoBytes != null && item.photoBytes.size > INLINE_PHOTO_LIMIT_BYTES) {
                            if (!writeDisplayPhotoBytes(insertedRawUri, item.photoBytes)) {
                                contactPhotoFailed = true
                            }
                        }
                        if (contactPhotoFailed) {
                            failedPhotoCount++
                        }
                        existingKeys.addAll(item.dedupKeys)
                        restoredCount++
                    } catch (e: Exception) {
                        android.util.Log.w(TAG, "Failed to import contact ${item.contact.displayName}", e)
                        failedCount++
                    }
                }
            } finally {
                pendingBatch.clear()
                pendingOps.clear()
                pendingInlinePhotoBytes = 0
            }
        }

        contactsToImport.forEachIndexed { index, contact ->
            if (shouldStop()) {
                return@withContext ImportedContactsResult(
                    restoredCount = restoredCount,
                    skippedCount = skippedCount,
                    failedCount = failedCount,
                    failedGroupCount = failedGroupTitles.size,
                    failedPhotoCount = failedPhotoCount
                )
            }
            onContactProcessed(index + 1, total, contact.displayName)

            val dedupKeys = contact.extractDedupKeys(deviceCountryIso, e164Formatter)

            if (dedupKeys.isNotEmpty() && dedupKeys.any { it in existingKeys }) {
                skippedCount++
                return@forEachIndexed
            }

            var photoBytes: ByteArray? = null
            var contactPhotoFailed = false
            val photoFileName = contact.photoFileName?.takeIf { it.isNotBlank() }
            if (photoFileName != null) {
                val safePhotoFile = resolveSafePhotoFile(photosDir, photoFileName)
                if (safePhotoFile == null) {
                    android.util.Log.w(TAG, "Rejected or missing contact photo path: $photoFileName")
                    contactPhotoFailed = true
                } else {
                    photoBytes = runCatching { safePhotoFile.readBytes() }.onFailure { e ->
                        android.util.Log.w(TAG, "Failed to read contact photo: $photoFileName", e)
                    }.getOrNull()
                    if (photoBytes == null) {
                        contactPhotoFailed = true
                    }
                }
            }

            val hasLargeDisplayPhoto = photoBytes != null && photoBytes.size > INLINE_PHOTO_LIMIT_BYTES
            val inlineBytes = if (photoBytes != null && !hasLargeDisplayPhoto) photoBytes.size else 0
            val estimatedOps = 1 + contact.dataRows.size + contact.groupTitles.size + if (inlineBytes > 0) 1 else 0
            if (pendingOps.isNotEmpty() &&
                (hasLargeDisplayPhoto ||
                    pendingOps.size + estimatedOps > MAX_CONTACT_BATCH_OPS ||
                    pendingInlinePhotoBytes + inlineBytes > MAX_CONTACT_BATCH_INLINE_PHOTO_BYTES)
            ) {
                flushContactBatch()
            }

            val rawContactOpIndex = pendingOps.size
            appendContactOps(
                targetOps = pendingOps,
                contact = contact,
                photoBytes = photoBytes,
                rawContactOpIndex = rawContactOpIndex,
                recordMissingGroups = true
            )
            pendingInlinePhotoBytes += inlineBytes
            pendingBatch.add(
                PendingContactInsert(
                    contact = contact,
                    dedupKeys = dedupKeys,
                    photoBytes = photoBytes,
                    photoReadFailed = contactPhotoFailed,
                    rawContactOpIndex = rawContactOpIndex
                )
            )
            existingKeys.addAll(dedupKeys)
            // Keep contacts needing a post-batch DisplayPhoto write in their own batch so a
            // mid-batch yield+failure on another contact can never orphan their high-res photo.
            if (hasLargeDisplayPhoto) {
                flushContactBatch()
            }
        }

        flushContactBatch()

        ImportedContactsResult(
            restoredCount = restoredCount,
            skippedCount = skippedCount,
            failedCount = failedCount,
            failedGroupCount = failedGroupTitles.size,
            failedPhotoCount = failedPhotoCount
        )
    }

    private fun resolveDeviceCountryIso(): String? {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        val simOrNetwork = telephony?.simCountryIso?.takeIf { it.length == 2 }
            ?: telephony?.networkCountryIso?.takeIf { it.length == 2 }
        val country = simOrNetwork ?: Locale.getDefault().country.takeIf { it.length == 2 }
        return country?.uppercase(Locale.US)
    }

    private fun loadExistingDedupKeys(
        defaultCountryIso: String?,
        e164Formatter: (String, String) -> String?
    ): Set<String> {
        val phonesByContact = mutableMapOf<Long, MutableList<String>>()
        val emailsByContact = mutableMapOf<Long, MutableList<String>>()
        val namesByContact = mutableMapOf<Long, String>()

        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(
                ContactsContract.Data.CONTACT_ID,
                ContactsContract.Data.MIMETYPE,
                ContactsContract.Data.DATA1,
                ContactsContract.Data.DISPLAY_NAME_PRIMARY
            ),
            "${ContactsContract.Data.MIMETYPE} IN (?, ?, ?)",
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
            ),
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val cid = cursor.getLong(0)
                val mime = cursor.getString(1) ?: continue
                val data1 = cursor.getString(2)
                val displayName = cursor.getString(3)
                if (!displayName.isNullOrBlank()) namesByContact.putIfAbsent(cid, displayName)
                if (data1.isNullOrBlank()) continue
                when (mime) {
                    ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE ->
                        phonesByContact.getOrPut(cid) { mutableListOf() }.add(data1)
                    ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE ->
                        emailsByContact.getOrPut(cid) { mutableListOf() }.add(data1)
                    ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE ->
                        namesByContact.putIfAbsent(cid, data1)
                }
            }
        }

        val allIds = phonesByContact.keys + emailsByContact.keys + namesByContact.keys
        return allIds.flatMapTo(HashSet()) { cid ->
            buildContactDedupKeys(
                displayName = namesByContact[cid],
                phones = phonesByContact[cid].orEmpty(),
                emails = emailsByContact[cid].orEmpty(),
                defaultCountryIso = defaultCountryIso,
                e164Formatter = e164Formatter
            )
        }
    }

    private fun ensureLocalGroups(
        groups: List<BackedUpContactGroup>,
        shouldStop: () -> Boolean
    ): EnsureLocalGroupsResult {
        val result = mutableMapOf<String, Long>()
        val failedTitles = linkedSetOf<String>()
        val resolver = context.contentResolver

        if (hasReadContactsPermission()) {
            resolver.query(
                ContactsContract.Groups.CONTENT_URI,
                arrayOf(ContactsContract.Groups._ID, ContactsContract.Groups.TITLE),
                "${ContactsContract.Groups.DELETED} = 0 AND ${ContactsContract.Groups.ACCOUNT_NAME} IS NULL AND ${ContactsContract.Groups.ACCOUNT_TYPE} IS NULL",
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val title = cursor.getString(1)?.trim()
                    if (!title.isNullOrEmpty()) result.putIfAbsent(title, cursor.getLong(0))
                }
            }
        }

        val toCreate = linkedMapOf<String, BackedUpContactGroup>()
        groups.forEach { group ->
            val title = group.title.trim()
            if (title.isNotEmpty() && title !in result) {
                toCreate.putIfAbsent(title, group)
            }
        }
        if (toCreate.isEmpty() || shouldStop()) {
            return EnsureLocalGroupsResult(result, failedTitles)
        }

        fun buildGroupOp(title: String, notes: String?): ContentProviderOperation =
            ContentProviderOperation.newInsert(ContactsContract.Groups.CONTENT_URI)
                .withYieldAllowed(true)
                .withValue(ContactsContract.Groups.TITLE, title)
                .withValue(ContactsContract.Groups.ACCOUNT_NAME, null)
                .withValue(ContactsContract.Groups.ACCOUNT_TYPE, null)
                .apply {
                    if (!notes.isNullOrEmpty()) withValue(ContactsContract.Groups.NOTES, notes)
                }
                .build()

        toCreate.entries.chunked(MAX_CONTACT_BATCH_OPS).forEach { chunk ->
            if (shouldStop()) return EnsureLocalGroupsResult(result, failedTitles)
            val ops = ArrayList<ContentProviderOperation>(chunk.size)
            chunk.forEach { (title, group) -> ops.add(buildGroupOp(title, group.notes)) }
            try {
                val results = resolver.applyBatch(ContactsContract.AUTHORITY, ops)
                chunk.forEachIndexed { idx, (title, _) ->
                    val groupId = results.getOrNull(idx)?.uri?.let { ContentUris.parseId(it) } ?: -1L
                    if (groupId > 0L) {
                        result[title] = groupId
                    } else {
                        android.util.Log.w(TAG, "Creating local group '$title' returned no valid URI")
                        failedTitles.add(title)
                    }
                }
            } catch (batchEx: Exception) {
                android.util.Log.w(TAG, "Batched local group creation failed (${chunk.size} groups), falling back per group", batchEx)
                if (hasReadContactsPermission()) {
                    resolver.query(
                        ContactsContract.Groups.CONTENT_URI,
                        arrayOf(ContactsContract.Groups._ID, ContactsContract.Groups.TITLE),
                        "${ContactsContract.Groups.DELETED} = 0 AND ${ContactsContract.Groups.ACCOUNT_NAME} IS NULL AND ${ContactsContract.Groups.ACCOUNT_TYPE} IS NULL",
                        null,
                        null
                    )?.use { cursor ->
                        while (cursor.moveToNext()) {
                            val existingTitle = cursor.getString(1)?.trim()
                            if (!existingTitle.isNullOrEmpty()) result.putIfAbsent(existingTitle, cursor.getLong(0))
                        }
                    }
                }
                for ((title, group) in chunk) {
                    if (shouldStop()) return EnsureLocalGroupsResult(result, failedTitles)
                    if (title in result) continue
                    try {
                        val uri = resolver.applyBatch(
                            ContactsContract.AUTHORITY,
                            arrayListOf(buildGroupOp(title, group.notes))
                        ).firstOrNull()?.uri
                        val groupId = uri?.let { ContentUris.parseId(it) } ?: -1L
                        if (groupId > 0L) {
                            result[title] = groupId
                        } else {
                            android.util.Log.w(TAG, "Creating local group '$title' returned no valid URI")
                            failedTitles.add(title)
                        }
                    } catch (e: Exception) {
                        android.util.Log.w(TAG, "Failed to create local group '$title'", e)
                        failedTitles.add(title)
                    }
                }
            }
        }
        return EnsureLocalGroupsResult(result, failedTitles)
    }

    private fun readDisplayPhotoBytes(rawContactId: Long): ByteArray? {
        val uri = Uri.withAppendedPath(
            ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, rawContactId),
            ContactsContract.RawContacts.DisplayPhoto.CONTENT_DIRECTORY
        )
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.createInputStream().readBytes() }
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun writeDisplayPhotoBytes(rawContactUri: Uri, bytes: ByteArray): Boolean {
        val uri = Uri.withAppendedPath(rawContactUri, ContactsContract.RawContacts.DisplayPhoto.CONTENT_DIRECTORY)
        return try {
            val afd = context.contentResolver.openAssetFileDescriptor(uri, "rw")
            if (afd == null) {
                android.util.Log.w(TAG, "DisplayPhoto descriptor was null for $rawContactUri")
                false
            } else {
                afd.use { descriptor ->
                    descriptor.createOutputStream().use { it.write(bytes) }
                }
                true
            }
        } catch (e: Exception) {
            android.util.Log.w(TAG, "Failed to write display photo for $rawContactUri", e)
            false
        }
    }

    companion object {
        const val CONTACTS_FILE_NAME = "contacts.json"
        const val PHOTOS_DIR_NAME = "photos"
        const val CONTACTS_RELATIVE_STAGING_PATH = "device-data/contacts"
        private const val TAG = "ContactsBackupRepository"
        private const val INLINE_PHOTO_LIMIT_BYTES = 250_000
        private const val QUERY_IN_CHUNK_SIZE = 400
        private const val MAX_CONTACT_BATCH_OPS = 200
        private const val MAX_CONTACT_BATCH_INLINE_PHOTO_BYTES = 400_000
    }
}
