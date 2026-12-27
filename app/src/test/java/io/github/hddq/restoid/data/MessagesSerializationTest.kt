package io.github.hddq.restoid.data

import io.github.hddq.restoid.model.BackedUpMmsAddress
import io.github.hddq.restoid.model.BackedUpMmsEntry
import io.github.hddq.restoid.model.BackedUpMmsPart
import io.github.hddq.restoid.model.BackedUpSmsEntry
import io.github.hddq.restoid.model.DeviceDataMetadata
import io.github.hddq.restoid.model.MMS_INSERT_ADDRESS_TOKEN
import io.github.hddq.restoid.model.MessagesBackupArchive
import io.github.hddq.restoid.model.MessagesBackupMetadata
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.model.buildMmsDedupKey
import io.github.hddq.restoid.model.buildSmsDedupKey
import io.github.hddq.restoid.model.normalizeMessageAddressForDedup
import io.github.hddq.restoid.model.normalizeMmsAddressesForDedup
import io.github.hddq.restoid.model.normalizeMmsTimestampSeconds
import io.github.hddq.restoid.model.sha256Hex
import io.github.hddq.restoid.model.toDedupFingerprint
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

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
    fun `mms archive round-trips and remains backwards compatible with sms-only archives`() {
        val archive = MessagesBackupArchive(
            version = 1,
            countryIso = "US",
            mms = listOf(
                BackedUpMmsEntry(
                    msgBox = 1,
                    dateSeconds = 1_710_000_000L,
                    dateSentSeconds = 1_709_999_995L,
                    messageType = 132,
                    contentType = "application/vnd.wap.multipart.related",
                    contentLocation = "http://mmsc.example.invalid/msg/42",
                    subject = "Weekend photos",
                    read = 1,
                    seen = 1,
                    restricted = 0,
                    threadRecipients = listOf("+15551234567", "+15559876543"),
                    addresses = listOf(
                        BackedUpMmsAddress("+15551234567", type = 137, charset = 106),
                        BackedUpMmsAddress("+15559876543", type = 151, charset = 106)
                    ),
                    parts = listOf(
                        BackedUpMmsPart(seq = 0, contentType = "text/plain", text = "Look at this!"),
                        BackedUpMmsPart(
                            seq = 1,
                            contentType = "image/jpeg",
                            name = "photo.jpg",
                            attachmentFile = "attachments/abcdef0123456789.jpg",
                            sha256 = "abcdef0123456789",
                            sizeBytes = 2048L
                        )
                    )
                )
            )
        )

        val decoded = PrettyLenientJson.decodeFromString<MessagesBackupArchive>(PrettyLenientJson.encodeToString(archive))
        assertEquals(archive, decoded)

        val smsOnlyJson = """{"version":1,"sms":[]}"""
        val decodedSmsOnly = PrettyLenientJson.decodeFromString<MessagesBackupArchive>(smsOnlyJson)
        assertTrue(decodedSmsOnly.mms.isEmpty())

        val legacyMeta = PrettyLenientJson.decodeFromString<MessagesBackupMetadata>(
            """{"smsCount":10,"size":1234,"path":"/cache/device-data/messages"}"""
        )
        assertEquals(0, legacyMeta.mmsCount)

        val legacySelection = PrettyLenientJson.decodeFromString<DeviceDataBackupSelection>("""{"messages":true}""")
        assertTrue(legacySelection.includeMms)
        val legacyRestoreSelection = PrettyLenientJson.decodeFromString<DeviceDataRestoreSelection>("""{"messages":true}""")
        assertTrue(legacyRestoreSelection.includeMms)
    }

    @Test
    fun `mms dedup ignores smil and insert-address-token and normalizes timestamps and addresses`() {
        val e164: (String, String) -> String? = { raw, country ->
            val digits = raw.filter { it.isDigit() }
            if (country == "US" && digits.length == 10) "+1$digits"
            else if (digits.length == 11 && digits.startsWith("1")) "+$digits"
            else null
        }

        assertEquals(1_710_000_000L, normalizeMmsTimestampSeconds(1_710_000_000L))
        assertEquals(1_710_000_000L, normalizeMmsTimestampSeconds(1_710_000_000_000L))

        val entry1 = BackedUpMmsEntry(
            msgBox = 1,
            dateSeconds = 1_710_000_000L,
            subject = "Pic",
            addresses = listOf(
                BackedUpMmsAddress("(555) 123-4567", type = 137),
                BackedUpMmsAddress(MMS_INSERT_ADDRESS_TOKEN, type = 151),
                BackedUpMmsAddress("+1 555-987-6543", type = 151)
            ),
            parts = listOf(
                BackedUpMmsPart(seq = 0, contentType = "application/smil", text = "<smil/>"),
                BackedUpMmsPart(seq = 1, contentType = "image/jpeg", sha256 = "deadbeef"),
                BackedUpMmsPart(seq = 2, contentType = "text/plain", text = "Hello")
            )
        )
        val entry2 = entry1.copy(
            dateSeconds = 1_710_000_000_000L,
            addresses = listOf(
                BackedUpMmsAddress("+15559876543", type = 151),
                BackedUpMmsAddress("+15551234567", type = 137)
            ),
            parts = listOf(
                BackedUpMmsPart(seq = 2, contentType = "text/plain", text = "Hello"),
                BackedUpMmsPart(seq = 1, contentType = "image/jpeg", sha256 = "deadbeef")
            )
        )

        assertEquals(entry1.toDedupKey("US", e164), entry2.toDedupKey("US", e164))
        assertNotEquals(
            entry1.toDedupKey("US", e164),
            entry2.copy(subject = "Different").toDedupKey("US", e164)
        )

        val pending1 = BackedUpMmsEntry(
            msgBox = 1,
            dateSeconds = 1_710_000_000L,
            messageType = 130,
            contentLocation = "http://mmsc.example.invalid/msg/1",
            transactionId = "tx-1",
            addresses = listOf(BackedUpMmsAddress("+15551234567", type = 137))
        )
        val pending2 = pending1.copy(
            contentLocation = "http://mmsc.example.invalid/msg/2",
            transactionId = "tx-2"
        )
        assertNotEquals(pending1.toDedupKey("US", e164), pending2.toDedupKey("US", e164))
    }

    @Test
    fun `resolveRecipientIds rejects incomplete recipient sets`() {
        val canonical = mapOf(1L to "+15551234567", 2L to "+15559876543")
        assertEquals(
            listOf("+15551234567", "+15559876543"),
            MmsBackupHelper.resolveRecipientIds("1 2", canonical)
        )
        assertNull(MmsBackupHelper.resolveRecipientIds("1 3", canonical))
        assertNull(MmsBackupHelper.resolveRecipientIds("1 invalid", canonical))
        assertNull(MmsBackupHelper.resolveRecipientIds("   ", canonical))
    }

    @Test
    fun `resolveAttachmentFile allows files inside attachments and rejects traversal`() {
        val tempRoot = Files.createTempDirectory("mms-attach-test").toFile()
        try {
            val attachmentsDir = File(tempRoot, MmsBackupHelper.ATTACHMENTS_DIR_NAME).apply { mkdirs() }
            val validFile = File(attachmentsDir, "abc123.jpg").apply { writeText("img") }
            val outsideFile = File(tempRoot, "messages.json").apply { writeText("{}") }

            assertNotNull(MmsBackupHelper.resolveAttachmentFile(tempRoot, "attachments/abc123.jpg"))
            assertEquals(validFile.canonicalFile, MmsBackupHelper.resolveAttachmentFile(tempRoot, "attachments/abc123.jpg"))
            assertNull(MmsBackupHelper.resolveAttachmentFile(tempRoot, "messages.json"))
            assertNull(MmsBackupHelper.resolveAttachmentFile(tempRoot, "attachments/../messages.json"))
            assertNull(MmsBackupHelper.resolveAttachmentFile(tempRoot, "../${outsideFile.name}"))
            assertNull(MmsBackupHelper.resolveAttachmentFile(tempRoot, "attachments/missing.jpg"))
            assertNull(MmsBackupHelper.resolveAttachmentFile(tempRoot, "attachments"))
            assertNull(MmsBackupHelper.resolveAttachmentFile(tempRoot, ""))

            val outsideDir = Files.createTempDirectory("mms-outside-test").toFile()
            try {
                val secretFile = File(outsideDir, "secret.txt").apply { writeText("top-secret") }

                val symlinkedFile = File(attachmentsDir, "linked.jpg")
                Files.createSymbolicLink(symlinkedFile.toPath(), secretFile.toPath())
                assertNull(MmsBackupHelper.resolveAttachmentFile(tempRoot, "attachments/linked.jpg"))

                val symlinkedRootParent = Files.createTempDirectory("mms-symlink-root-test").toFile()
                try {
                    Files.createSymbolicLink(
                        File(symlinkedRootParent, MmsBackupHelper.ATTACHMENTS_DIR_NAME).toPath(),
                        outsideDir.toPath()
                    )
                    assertNull(MmsBackupHelper.resolveAttachmentFile(symlinkedRootParent, "attachments/secret.txt"))
                } finally {
                    symlinkedRootParent.deleteRecursively()
                }
            } finally {
                outsideDir.deleteRecursively()
            }
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `sha256Hex ThreadLocal digest and precomputed MMS addresses match direct dedup computation`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            sha256Hex("")
        )
        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            sha256Hex("hello")
        )
        // Re-hash empty string to confirm digest state was reset properly
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            sha256Hex("")
        )

        val entry = BackedUpMmsEntry(
            msgBox = 1,
            dateSeconds = 1_710_000_000L,
            subject = "Vacation",
            addresses = listOf(
                BackedUpMmsAddress("+1 555-987-6543", type = 151),
                BackedUpMmsAddress(MMS_INSERT_ADDRESS_TOKEN, type = 151),
                BackedUpMmsAddress("(555) 123-4567", type = 137)
            ),
            parts = listOf(
                BackedUpMmsPart(seq = 0, contentType = "text/plain", text = "Hello")
            )
        )
        val precomputed = normalizeMmsAddressesForDedup(entry.addresses, defaultCountryIso = "US")
        val withPrecomputed = buildMmsDedupKey(
            addresses = entry.addresses,
            dateSeconds = entry.dateSeconds,
            msgBox = entry.msgBox,
            subject = entry.subject,
            partFingerprints = entry.parts.mapNotNull { it.toDedupFingerprint() },
            defaultCountryIso = "US",
            precomputedNormalizedAddresses = precomputed
        )
        assertEquals(entry.toDedupKey(defaultCountryIso = "US"), withPrecomputed)
    }
}
