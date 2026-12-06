package io.github.hddq.restoid.data

import io.github.hddq.restoid.model.BackedUpMmsAddress
import io.github.hddq.restoid.model.BackedUpMmsEntry
import io.github.hddq.restoid.model.BackedUpMmsPart
import io.github.hddq.restoid.model.BackedUpSmsEntry
import io.github.hddq.restoid.model.DeviceDataMetadata
import io.github.hddq.restoid.model.MessagesBackupArchive
import io.github.hddq.restoid.model.MessagesBackupMetadata
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.model.buildMmsDedupKey
import io.github.hddq.restoid.model.buildSmsDedupKey
import io.github.hddq.restoid.model.normalizeMessageAddressForDedup
import io.github.hddq.restoid.model.normalizeMmsTimestampSeconds
import io.github.hddq.restoid.model.toDedupKey
import io.github.hddq.restoid.util.PrettyLenientJson
import io.github.hddq.restoid.work.DeviceDataBackupSelection
import io.github.hddq.restoid.work.DeviceDataRestoreSelection
import io.github.hddq.restoid.work.DeviceDataType
import io.github.hddq.restoid.work.enabledTypes
import io.github.hddq.restoid.work.pathFor
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessagesSerializationTest {

    @Test
    fun `sms archive round-trips with full fields`() {
        val archive = MessagesBackupArchive(
            version = 1,
            countryIso = "US",
            sms = listOf(
                BackedUpSmsEntry(
                    address = "+1 555-123-4567",
                    body = "Hello there!",
                    date = 1_710_000_000_000L,
                    dateSent = 1_709_999_999_000L,
                    type = 1,
                    read = 1,
                    seen = 1,
                    status = -1,
                    locked = 0,
                    subject = null,
                    protocol = 0,
                    serviceCenter = "+15550001111",
                    replyPathPresent = 0,
                    errorCode = 0
                ),
                BackedUpSmsEntry(
                    address = "BankAlert",
                    body = "Your code is 123456",
                    date = 1_710_000_100_000L,
                    type = 1
                )
            )
        )

        val encoded = PrettyLenientJson.encodeToString(archive)
        val decoded = PrettyLenientJson.decodeFromString<MessagesBackupArchive>(encoded)

        assertEquals(archive, decoded)
    }

    @Test
    fun `sms dedup normalizes phone numbers and preserves alphanumeric sender case-insensitively`() {
        val e164: (String, String) -> String? = { raw, country ->
            val digits = raw.filter { it.isDigit() }
            if (country == "US" && digits.length == 10) "+1$digits"
            else if (digits.length == 11 && digits.startsWith("1")) "+$digits"
            else null
        }

        val entry1 = BackedUpSmsEntry(
            address = "(555) 123-4567",
            body = "Same body",
            date = 1_710_000_000_000L,
            type = 1
        )
        val entry2 = BackedUpSmsEntry(
            address = "+1 555-123-4567",
            body = "Same body",
            date = 1_710_000_000_000L,
            type = 1
        )
        assertEquals(entry1.toDedupKey("US", e164), entry2.toDedupKey("US", e164))

        val differentBody = entry2.copy(body = "Different body")
        assertNotEquals(entry1.toDedupKey("US", e164), differentBody.toDedupKey("US", e164))

        val alpha1 = buildSmsDedupKey("BankAlert", 1_710_000_000_000L, 1, "Hi")
        val alpha2 = buildSmsDedupKey("bankalert", 1_710_000_000_000L, 1, "Hi")
        assertEquals(alpha1, alpha2)
        assertEquals("user@example.com", normalizeMessageAddressForDedup("User@Example.com"))
    }

    @Test
    fun `restoid metadata and selections remain backwards compatible when messages omitted`() {
        val legacyMetadataJson = """{"apps":{},"deviceData":{"callLogs":{"count":3,"size":100,"path":"/cache/call-logs"}}}"""
        val decodedMetadata = PrettyLenientJson.decodeFromString<RestoidMetadata>(legacyMetadataJson)
        assertNull(decodedMetadata.deviceData?.messages)

        val legacySelectionJson = """{"contacts":true,"callLogs":false}"""
        val decodedBackup = PrettyLenientJson.decodeFromString<DeviceDataBackupSelection>(legacySelectionJson)
        assertFalse(decodedBackup.messages)

        val decodedRestore = PrettyLenientJson.decodeFromString<DeviceDataRestoreSelection>(legacySelectionJson)
        assertFalse(decodedRestore.messages)

        val withMessages = DeviceDataMetadata(
            messages = MessagesBackupMetadata(smsCount = 42, size = 4096L, path = "/cache/device-data/messages")
        )
        assertEquals("/cache/device-data/messages", withMessages.pathFor(DeviceDataType.MESSAGES))
        assertTrue(DeviceDataType.MESSAGES in DeviceDataBackupSelection(messages = true).enabledTypes())
        assertTrue(DeviceDataType.MESSAGES in DeviceDataRestoreSelection(messages = true).enabledTypes())
    }

    @Test
    fun `SmsRoleManager bridge JSON parser handles ok and error responses`() {
        assertTrue(SmsRoleManager.parseBridgeOk("""{"ok":true}"""))
        assertFalse(SmsRoleManager.parseBridgeOk("""{"ok":false,"error":"denied"}"""))
        assertFalse(SmsRoleManager.parseBridgeOk("not json"))
    }

    @Test
    fun `mms archive round-trips with addresses and attachment parts`() {
        val archive = MessagesBackupArchive(
            version = 1,
            sms = emptyList(),
            mms = listOf(
                BackedUpMmsEntry(
                    msgBox = 1,
                    dateSeconds = 1_710_000_000L,
                    dateSentSeconds = 1_709_999_995L,
                    messageType = 132,
                    contentType = "application/vnd.wap.multipart.related",
                    subject = "Trip photos",
                    read = 1,
                    seen = 1,
                    addresses = listOf(
                        BackedUpMmsAddress(address = "+15551234567", type = 137, charset = 106),
                        BackedUpMmsAddress(address = "+15559876543", type = 151, charset = 106)
                    ),
                    parts = listOf(
                        BackedUpMmsPart(
                            seq = 0,
                            contentType = "text/plain",
                            text = "Check this out"
                        ),
                        BackedUpMmsPart(
                            seq = 1,
                            contentType = "image/jpeg",
                            name = "photo.jpg",
                            attachmentFile = "attachments/abcdef012345.jpg",
                            sha256 = "abcdef012345",
                            sizeBytes = 12_345L
                        )
                    )
                )
            )
        )

        val encoded = PrettyLenientJson.encodeToString(archive)
        val decoded = PrettyLenientJson.decodeFromString<MessagesBackupArchive>(encoded)
        assertEquals(archive, decoded)

        // PR 1 archives without "mms" field decode cleanly with empty mms list.
        val pr1Json = """{"version":1,"sms":[]}"""
        val decodedPr1 = PrettyLenientJson.decodeFromString<MessagesBackupArchive>(pr1Json)
        assertTrue(decodedPr1.mms.isEmpty())
    }

    @Test
    fun `mms dedup normalizes timestamps, ignores insert-address-token and smil, and sorts participants`() {
        assertEquals(1_710_000_000L, normalizeMmsTimestampSeconds(1_710_000_000L))
        assertEquals(1_710_000_000L, normalizeMmsTimestampSeconds(1_710_000_000_000L))

        val e164: (String, String) -> String? = { raw, country ->
            val digits = raw.filter { it.isDigit() }
            if (country == "US" && digits.length == 10) "+1$digits"
            else if (digits.length == 11 && digits.startsWith("1")) "+$digits"
            else null
        }

        val entry1 = BackedUpMmsEntry(
            msgBox = 1,
            dateSeconds = 1_710_000_000L,
            subject = "Group",
            addresses = listOf(
                BackedUpMmsAddress("(555) 123-4567", 137),
                BackedUpMmsAddress("insert-address-token", 151),
                BackedUpMmsAddress("+1 555-987-6543", 151)
            ),
            parts = listOf(
                BackedUpMmsPart(contentType = "application/smil", text = "<smil/>"),
                BackedUpMmsPart(contentType = "image/jpeg", sha256 = "hash123"),
                BackedUpMmsPart(contentType = "text/plain", text = "Hello")
            )
        )
        val entry2 = BackedUpMmsEntry(
            msgBox = 1,
            dateSeconds = 1_710_000_000_000L, // ms variant normalizes to seconds
            subject = "Group",
            addresses = listOf(
                BackedUpMmsAddress("555-987-6543", 151),
                BackedUpMmsAddress("+15551234567", 137)
            ),
            parts = listOf(
                BackedUpMmsPart(contentType = "text/plain", text = "Hello"),
                BackedUpMmsPart(contentType = "image/jpeg", sha256 = "hash123")
            )
        )

        assertEquals(entry1.toDedupKey("US", e164), entry2.toDedupKey("US", e164))

        // Changing only the attachment digest must produce a different dedup key.
        val differentDigest = entry1.copy(
            parts = entry1.parts.map { part ->
                if (part.contentType == "image/jpeg") part.copy(sha256 = "different") else part
            }
        )
        assertNotEquals(entry1.toDedupKey("US", e164), differentDigest.toDedupKey("US", e164))

        // Swapping FROM/TO address roles must produce a different dedup key.
        val swappedSender = entry1.copy(
            addresses = listOf(
                BackedUpMmsAddress("(555) 123-4567", 151),
                BackedUpMmsAddress("+1 555-987-6543", 137)
            )
        )
        assertNotEquals(entry1.toDedupKey("US", e164), swappedSender.toDedupKey("US", e164))

        // Different part sequence numbers must produce a different dedup key.
        val sequenced1 = entry1.copy(
            parts = listOf(
                BackedUpMmsPart(seq = 0, contentType = "image/jpeg", sha256 = "hashA"),
                BackedUpMmsPart(seq = 1, contentType = "image/jpeg", sha256 = "hashB")
            )
        )
        val sequenced2 = entry1.copy(
            parts = listOf(
                BackedUpMmsPart(seq = 0, contentType = "image/jpeg", sha256 = "hashB"),
                BackedUpMmsPart(seq = 1, contentType = "image/jpeg", sha256 = "hashA")
            )
        )
        assertNotEquals(sequenced1.toDedupKey("US", e164), sequenced2.toDedupKey("US", e164))
    }

    @Test
    fun `mms attachment extension resolver prefers valid filename extension and falls back to mime`() {
        assertEquals("png", MessagesBackupRepository.resolveAttachmentExtension("image/jpeg", "IMG_001.PNG"))
        assertEquals("png", MessagesBackupRepository.resolveAttachmentExtension("image/png", null))
        assertEquals("mp4", MessagesBackupRepository.resolveAttachmentExtension("video/mp4", "clip"))
        assertEquals("bin", MessagesBackupRepository.resolveAttachmentExtension("application/octet-stream", null))
    }

    @Test
    fun `resolveSafeAttachmentFile blocks path traversal, absolute paths, and symlinks`() {
        val tempRoot = java.nio.file.Files.createTempDirectory("mms-attach-test").toFile()
        try {
            val inputDir = java.io.File(tempRoot, "staged").apply { mkdirs() }
            val attachmentsDir = java.io.File(inputDir, MessagesBackupRepository.ATTACHMENTS_DIR_NAME).apply { mkdirs() }
            val validFile = java.io.File(attachmentsDir, "abc123.jpg").apply { writeText("img") }
            val outsideFile = java.io.File(tempRoot, "secret.conf").apply { writeText("secret") }
            val symlinkFile = java.io.File(attachmentsDir, "link.jpg")
            java.nio.file.Files.createSymbolicLink(symlinkFile.toPath(), outsideFile.toPath())

            assertEquals(
                validFile.canonicalFile,
                MessagesBackupRepository.resolveSafeAttachmentFile(inputDir, "attachments/abc123.jpg")?.canonicalFile
            )
            assertNull(MessagesBackupRepository.resolveSafeAttachmentFile(inputDir, "attachments/link.jpg"))
            assertNull(MessagesBackupRepository.resolveSafeAttachmentFile(inputDir, "../secret.conf"))
            assertNull(MessagesBackupRepository.resolveSafeAttachmentFile(inputDir, "attachments/../secret.conf"))
            assertNull(MessagesBackupRepository.resolveSafeAttachmentFile(inputDir, outsideFile.absolutePath))
            assertNull(MessagesBackupRepository.resolveSafeAttachmentFile(inputDir, "attachments/sub/abc123.jpg"))
            assertNull(MessagesBackupRepository.resolveSafeAttachmentFile(inputDir, "abc123.jpg"))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `resolveMmsThreadRecipients prefers saved threadRecipients and avoids self on 1-to-1 incoming fallback`() {
        val savedGroup = BackedUpMmsEntry(
            msgBox = 1,
            dateSeconds = 1_710_000_000L,
            threadRecipients = listOf("+15551111111", "+15552222222"),
            addresses = listOf(
                BackedUpMmsAddress("+15551111111", 137),
                BackedUpMmsAddress("+15559999999", 151),
                BackedUpMmsAddress("+15552222222", 151)
            )
        )
        assertEquals(
            setOf("+15551111111", "+15552222222"),
            MessagesBackupRepository.resolveMmsThreadRecipients(savedGroup)
        )

        val incomingOneToOne = BackedUpMmsEntry(
            msgBox = 1,
            dateSeconds = 1_710_000_000L,
            addresses = listOf(
                BackedUpMmsAddress("+15551111111", 137),
                BackedUpMmsAddress("+15559999999", 151)
            )
        )
        assertEquals(
            setOf("+15551111111"),
            MessagesBackupRepository.resolveMmsThreadRecipients(incomingOneToOne)
        )

        val outgoing = BackedUpMmsEntry(
            msgBox = 2,
            dateSeconds = 1_710_000_000L,
            addresses = listOf(
                BackedUpMmsAddress("+15559999999", 137),
                BackedUpMmsAddress("+15551111111", 151)
            )
        )
        assertEquals(
            setOf("+15551111111"),
            MessagesBackupRepository.resolveMmsThreadRecipients(outgoing)
        )
    }
}
