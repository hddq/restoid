package io.github.hddq.restoid.data

import io.github.hddq.restoid.model.BackedUpSmsEntry
import io.github.hddq.restoid.model.DeviceDataMetadata
import io.github.hddq.restoid.model.MessagesBackupArchive
import io.github.hddq.restoid.model.MessagesBackupMetadata
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.model.buildSmsDedupKey
import io.github.hddq.restoid.model.normalizeMessageAddressForDedup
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
    fun `parseRoleHoldersOutput handles multiline and semicolon separated output`() {
        assertEquals(
            listOf("com.android.messaging"),
            PrivilegedBridgeImpl.parseRoleHoldersOutput("com.android.messaging\n")
        )
        assertEquals(
            listOf("com.a.sms", "com.b.sms"),
            PrivilegedBridgeImpl.parseRoleHoldersOutput("com.a.sms; com.b.sms\n")
        )
        assertEquals(
            emptyList<String>(),
            PrivilegedBridgeImpl.parseRoleHoldersOutput("  \n\t ")
        )
    }

    @Test
    fun `SmsRoleManager bridge JSON parsers handle ok and error responses`() {
        assertTrue(SmsRoleManager.parseBridgeOk("""{"ok":true}"""))
        assertFalse(SmsRoleManager.parseBridgeOk("""{"ok":false,"error":"denied"}"""))
        assertFalse(SmsRoleManager.parseBridgeOk("not json"))

        assertEquals(
            "com.android.messaging",
            SmsRoleManager.parseBridgePackage("""{"ok":true,"packageName":"com.android.messaging"}""")
        )
        assertEquals(
            SmsRoleManager.BridgeRoleLookup(null),
            SmsRoleManager.parseBridgeRoleLookup("""{"ok":true,"packageName":""}""")
        )
        assertNull(SmsRoleManager.parseBridgeRoleLookup("""{"ok":false,"error":"failed"}"""))
        assertNull(SmsRoleManager.parseBridgePackage("""{"ok":true,"packageName":""}"""))
        assertNull(SmsRoleManager.parseBridgePackage("""{"ok":false,"error":"failed"}"""))
    }
}
