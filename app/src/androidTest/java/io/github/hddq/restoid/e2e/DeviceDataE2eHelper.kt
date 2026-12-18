package io.github.hddq.restoid.e2e

import android.app.Activity
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.data.HealthConnectBackupBridgeImpl
import io.github.hddq.restoid.util.shellQuote
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.TimeZone

internal class E2eAuditLog(private val stageName: String) {
    private val lines = mutableListOf<String>()

    fun log(section: String, message: String) {
        val line = "[$stageName][$section] $message"
        lines.add(line)
        println(line)
    }

    fun writeTo(path: String) {
        val file = File(path)
        file.parentFile?.mkdirs()
        file.writeText(lines.joinToString("\n") + "\n")
    }
}

internal data class DeviceDataSeedManifest(
    val token: String,
    val contactName: String,
    val contactPhone: String,
    val contactEmail: String,
    val contactNote: String,
    val callNumber: String,
    val callIncomingDate: Long,
    val callMissedDate: Long,
    val smsAddress: String,
    val smsInboxBody: String,
    val smsSentBody: String,
    val smsInboxDate: Long,
    val smsSentDate: Long,
    val calendarName: String,
    val eventTitle: String,
    val eventDescription: String,
    val eventLocation: String,
    val eventStartMs: Long,
    val eventEndMs: Long,
    val wifiSsid: String,
    val wifiPassphrase: String,
    val hcSteps: Long,
    val hcStartMs: Long,
    val hcEndMs: Long,
    val customStoragePayloadHash: String,
    val customAdbPayloadHash: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("token", token)
        put("contactName", contactName)
        put("contactPhone", contactPhone)
        put("contactEmail", contactEmail)
        put("contactNote", contactNote)
        put("callNumber", callNumber)
        put("callIncomingDate", callIncomingDate)
        put("callMissedDate", callMissedDate)
        put("smsAddress", smsAddress)
        put("smsInboxBody", smsInboxBody)
        put("smsSentBody", smsSentBody)
        put("smsInboxDate", smsInboxDate)
        put("smsSentDate", smsSentDate)
        put("calendarName", calendarName)
        put("eventTitle", eventTitle)
        put("eventDescription", eventDescription)
        put("eventLocation", eventLocation)
        put("eventStartMs", eventStartMs)
        put("eventEndMs", eventEndMs)
        put("wifiSsid", wifiSsid)
        put("wifiPassphrase", wifiPassphrase)
        put("hcSteps", hcSteps)
        put("hcStartMs", hcStartMs)
        put("hcEndMs", hcEndMs)
        put("customStoragePayloadHash", customStoragePayloadHash)
        put("customAdbPayloadHash", customAdbPayloadHash)
    }

    companion object {
        fun fromJson(json: JSONObject): DeviceDataSeedManifest = DeviceDataSeedManifest(
            token = json.getString("token"),
            contactName = json.getString("contactName"),
            contactPhone = json.getString("contactPhone"),
            contactEmail = json.getString("contactEmail"),
            contactNote = json.getString("contactNote"),
            callNumber = json.getString("callNumber"),
            callIncomingDate = json.getLong("callIncomingDate"),
            callMissedDate = json.getLong("callMissedDate"),
            smsAddress = json.getString("smsAddress"),
            smsInboxBody = json.getString("smsInboxBody"),
            smsSentBody = json.getString("smsSentBody"),
            smsInboxDate = json.getLong("smsInboxDate"),
            smsSentDate = json.getLong("smsSentDate"),
            calendarName = json.getString("calendarName"),
            eventTitle = json.getString("eventTitle"),
            eventDescription = json.getString("eventDescription"),
            eventLocation = json.getString("eventLocation"),
            eventStartMs = json.getLong("eventStartMs"),
            eventEndMs = json.getLong("eventEndMs"),
            wifiSsid = json.getString("wifiSsid"),
            wifiPassphrase = json.getString("wifiPassphrase"),
            hcSteps = json.getLong("hcSteps"),
            hcStartMs = json.getLong("hcStartMs"),
            hcEndMs = json.getLong("hcEndMs"),
            customStoragePayloadHash = json.getString("customStoragePayloadHash"),
            customAdbPayloadHash = json.getString("customAdbPayloadHash")
        )
    }
}

internal object DeviceDataE2eHelper {

    const val CUSTOM_STORAGE_DIR = "/storage/emulated/0/restoid-e2e-custom"
    const val CUSTOM_STORAGE_EXCLUDED_DIR = "/storage/emulated/0/restoid-e2e-custom/excluded_sub"
    const val CUSTOM_ADB_DIR = "/data/adb/restoid-e2e-test"

    private const val CUSTOM_STORAGE_PAYLOAD_REL = "nested/custom_payload.bin"
    private const val CUSTOM_STORAGE_EXCLUDED_REL = "excluded_sub/skip_custom.bin"
    private const val CUSTOM_ADB_CONF_REL = "secret_module.conf"
    private const val CUSTOM_ADB_SYMLINK_REL = "link_to_conf"

    private const val SETTING_SYSTEM_KEY = "screen_off_timeout"
    private const val SETTING_SYSTEM_VAL = "123456"
    private const val SETTING_SYSTEM_CORRUPT = "60000"

    private const val SETTING_SECURE_KEY = "long_press_timeout"
    private const val SETTING_SECURE_VAL = "750"
    private const val SETTING_SECURE_CORRUPT = "400"

    private const val SETTING_GLOBAL_KEY = "auto_time_zone"
    private const val SETTING_GLOBAL_VAL = "0"
    private const val SETTING_GLOBAL_CORRUPT = "1"

    private const val CALENDAR_ACCOUNT_NAME = "restoid_e2e_local"
    private const val EVENT_RRULE = "FREQ=WEEKLY;COUNT=3"
    private const val REMINDER_MINUTES = 15

    private const val FIXTURE_PKG = "io.github.hddq.restoid.e2efixture"
    private const val ACTION_SEED_HC = "$FIXTURE_PKG.ACTION_SEED_HC"
    private const val ACTION_CLEAR_HC = "$FIXTURE_PKG.ACTION_CLEAR_HC"
    private const val ACTION_VERIFY_HC = "$FIXTURE_PKG.ACTION_VERIFY_HC"
    private const val EXTRA_HC_STEPS = "hc_steps"
    private const val EXTRA_HC_START_MS = "hc_start_ms"
    private const val EXTRA_HC_END_MS = "hc_end_ms"
    private const val EXTRA_HC_EXPECT_ABSENT = "hc_expect_absent"

    fun seedAll(context: Context, audit: E2eAuditLog): DeviceDataSeedManifest {
        val random = SecureRandom()
        val tokenBytes = ByteArray(4).also(random::nextBytes)
        val token = tokenBytes.joinToString("") { "%02x".format(it) }
        val digits = "%07d".format(random.nextInt(10_000_000))
        val nowMs = System.currentTimeMillis()

        val contactName = "Restoid E2E $token"
        val contactPhone = "+1555$digits"
        val contactEmail = "e2e-$token@restoid.test"
        val contactNote = "note-$token"
        seedContact(context, contactName, contactPhone, contactEmail, contactNote)
        audit.log("SEED", "Contact: $contactName ($contactPhone, $contactEmail, with PNG photo)")

        val callNumber = "+1556$digits"
        val callIncomingDate = nowMs - 3_600_000L
        val callMissedDate = nowMs - 1_800_000L
        seedCallLogs(context, callNumber, callIncomingDate, callMissedDate)
        audit.log("SEED", "CallLogs: 2 entries for $callNumber")

        val smsAddress = "+1557$digits"
        val smsInboxBody = "Restoid E2E Inbox $token"
        val smsSentBody = "Restoid E2E Sent $token"
        val smsInboxDate = nowMs - 7_200_000L
        val smsSentDate = nowMs - 7_100_000L
        seedSms(context, token, smsAddress, smsInboxBody, smsSentBody, smsInboxDate, smsSentDate)
        audit.log("SEED", "Messages: 2 SMS entries for $smsAddress (WRITE_SMS reset to default, verified visible)")

        val calendarName = "Restoid E2E Cal $token"
        val eventTitle = "E2E Event $token"
        val eventDescription = "desc-$token"
        val eventLocation = "Lab $token"
        val eventStartMs = ((nowMs + 86_400_000L) / 60_000L) * 60_000L
        val eventEndMs = eventStartMs + 3_600_000L
        seedCalendar(context, calendarName, eventTitle, eventDescription, eventLocation, eventStartMs, eventEndMs)
        audit.log("SEED", "Calendar: '$calendarName' with recurring event '$eventTitle' + ${REMINDER_MINUTES}m reminder")

        seedSettings()
        audit.log(
            "SEED",
            "Settings: system/$SETTING_SYSTEM_KEY=$SETTING_SYSTEM_VAL, " +
                "secure/$SETTING_SECURE_KEY=$SETTING_SECURE_VAL, global/$SETTING_GLOBAL_KEY=$SETTING_GLOBAL_VAL"
        )

        val wifiSsid = "RestoidE2E_$token"
        val wifiPassphrase = "Pass_${token}_9876"
        seedWifiNetwork(wifiSsid, wifiPassphrase)
        audit.log("SEED", "Wi-Fi: WPA2 network '$wifiSsid'")

        val hcSteps = 1000L + random.nextInt(8999)
        val hcEndMs = ((nowMs - 1_800_000L) / 60_000L) * 60_000L
        val hcStartMs = hcEndMs - 600_000L
        seedHealthConnect(hcSteps, hcStartMs, hcEndMs)
        audit.log("SEED", "HealthConnect: StepsRecord count=$hcSteps ($hcStartMs..$hcEndMs)")

        val (storageHash, adbHash) = seedCustomDirectories(random)
        audit.log("SEED", "CustomDirs: $CUSTOM_STORAGE_DIR (sha256=$storageHash) and $CUSTOM_ADB_DIR (sha256=$adbHash, 0600 root:root + symlink)")

        return DeviceDataSeedManifest(
            token = token,
            contactName = contactName,
            contactPhone = contactPhone,
            contactEmail = contactEmail,
            contactNote = contactNote,
            callNumber = callNumber,
            callIncomingDate = callIncomingDate,
            callMissedDate = callMissedDate,
            smsAddress = smsAddress,
            smsInboxBody = smsInboxBody,
            smsSentBody = smsSentBody,
            smsInboxDate = smsInboxDate,
            smsSentDate = smsSentDate,
            calendarName = calendarName,
            eventTitle = eventTitle,
            eventDescription = eventDescription,
            eventLocation = eventLocation,
            eventStartMs = eventStartMs,
            eventEndMs = eventEndMs,
            wifiSsid = wifiSsid,
            wifiPassphrase = wifiPassphrase,
            hcSteps = hcSteps,
            hcStartMs = hcStartMs,
            hcEndMs = hcEndMs,
            customStoragePayloadHash = storageHash,
            customAdbPayloadHash = adbHash
        )
    }

    fun corruptOrClearAll(context: Context, manifest: DeviceDataSeedManifest, audit: E2eAuditLog) {
        clearContact(context, manifest.contactName)
        assertFalse("Contact '${manifest.contactName}' still present after clear", contactExists(context, manifest.contactName))

        clearCallLogs(context, manifest.callNumber)
        assertEquals("Call logs still present after clear", 0, queryCallLogCount(context, manifest.callNumber))

        clearSms(context, manifest.token)
        assertEquals("SMS still present after clear", 0, querySmsCount(context, manifest.token))

        clearCalendar(context, manifest.calendarName)
        assertFalse("Calendar event still present after clear", calendarEventExists(context, manifest.eventTitle))

        corruptSettings()
        assertEquals("system/$SETTING_SYSTEM_KEY not corrupted", SETTING_SYSTEM_CORRUPT, readSetting("system", SETTING_SYSTEM_KEY))
        assertEquals("secure/$SETTING_SECURE_KEY not corrupted", SETTING_SECURE_CORRUPT, readSetting("secure", SETTING_SECURE_KEY))
        assertEquals("global/$SETTING_GLOBAL_KEY not corrupted", SETTING_GLOBAL_CORRUPT, readSetting("global", SETTING_GLOBAL_KEY))

        forgetWifiNetwork(manifest.wifiSsid)
        assertFalse("Wi-Fi SSID '${manifest.wifiSsid}' still listed after forget-network", wifiNetworkListed(manifest.wifiSsid))

        clearHealthConnect()
        assertHealthConnectStepsAbsent(manifest)

        corruptCustomDirectories()
        audit.log("CORRUPT", "Cleared/corrupted and verified absence of all 7 Device Data types and 2 Custom Directories")
    }

    fun clearForCleanStage2(context: Context, manifest: DeviceDataSeedManifest, audit: E2eAuditLog) {
        corruptOrClearAll(context, manifest, audit)
        val rmRes = Shell.cmd("rm -rf ${shellQuote(CUSTOM_STORAGE_DIR)} ${shellQuote(CUSTOM_ADB_DIR)}").exec()
        assertTrue("Failed to remove custom dirs for clean stage 2: ${rmRes.err}", rmRes.isSuccess)
        audit.log("CLEAN_STAGE2", "Removed custom directories after stage 1 for single-device stage 2 precheck")
    }

    fun assertAbsentBeforeCleanRestore(context: Context, manifest: DeviceDataSeedManifest, audit: E2eAuditLog) {
        assertFalse(
            "Contact '${manifest.contactName}' must NOT exist on clean VM before restore",
            contactExists(context, manifest.contactName)
        )
        assertEquals(
            "Call logs for ${manifest.callNumber} must NOT exist on clean VM before restore",
            0,
            queryCallLogCount(context, manifest.callNumber)
        )
        assertEquals(
            "SMS with token ${manifest.token} must NOT exist on clean VM before restore",
            0,
            querySmsCount(context, manifest.token)
        )
        assertFalse(
            "Calendar event '${manifest.eventTitle}' must NOT exist on clean VM before restore",
            calendarEventExists(context, manifest.eventTitle)
        )
        assertNotEquals(
            "system/$SETTING_SYSTEM_KEY should not already equal seeded value on clean VM",
            SETTING_SYSTEM_VAL,
            readSetting("system", SETTING_SYSTEM_KEY)
        )
        assertNotEquals(
            "secure/$SETTING_SECURE_KEY should not already equal seeded value on clean VM",
            SETTING_SECURE_VAL,
            readSetting("secure", SETTING_SECURE_KEY)
        )
        assertNotEquals(
            "global/$SETTING_GLOBAL_KEY should not already equal seeded value on clean VM",
            SETTING_GLOBAL_VAL,
            readSetting("global", SETTING_GLOBAL_KEY)
        )
        assertFalse(
            "Wi-Fi SSID '${manifest.wifiSsid}' must NOT exist on clean VM before restore",
            wifiNetworkListed(manifest.wifiSsid)
        )
        val preHcRecords = inspectDeviceHealthConnectRecordCount()
        assertEquals(
            "Health Connect DB on clean VM must have 0 records before restore",
            0,
            preHcRecords
        )
        assertFalse(
            "Custom storage dir must NOT exist on clean VM before restore",
            Shell.cmd("[ -e ${shellQuote(CUSTOM_STORAGE_DIR)} ]").exec().isSuccess
        )
        assertFalse(
            "Custom /data/adb dir must NOT exist on clean VM before restore",
            Shell.cmd("[ -e ${shellQuote(CUSTOM_ADB_DIR)} ]").exec().isSuccess
        )
        audit.log("PRE_CHECK", "Verified ALL 7 Device Data types and 2 Custom Directories are absent on wiped VM #2")
    }

    fun verifyAllRestored(
        context: Context,
        manifest: DeviceDataSeedManifest,
        expectExcludedCustomFileAbsent: Boolean,
        audit: E2eAuditLog
    ) {
        verifyContact(context, manifest)
        audit.log("VERIFY", "Contacts OK: ${manifest.contactName} (phone, email, note, photo)")

        verifyCallLogs(context, manifest)
        audit.log("VERIFY", "CallLogs OK: 2 entries for ${manifest.callNumber}")

        verifySms(context, manifest)
        audit.log("VERIFY", "Messages OK: 2 SMS entries for ${manifest.smsAddress}")

        verifyCalendar(context, manifest)
        audit.log("VERIFY", "Calendar OK: '${manifest.eventTitle}' (description, location, RRULE, reminder)")

        assertEquals("system/$SETTING_SYSTEM_KEY mismatch", SETTING_SYSTEM_VAL, readSetting("system", SETTING_SYSTEM_KEY))
        assertEquals("secure/$SETTING_SECURE_KEY mismatch", SETTING_SECURE_VAL, readSetting("secure", SETTING_SECURE_KEY))
        assertEquals("global/$SETTING_GLOBAL_KEY mismatch", SETTING_GLOBAL_VAL, readSetting("global", SETTING_GLOBAL_KEY))
        audit.log("VERIFY", "AndroidSettings OK: system/secure/global values restored")

        assertTrue("Wi-Fi SSID '${manifest.wifiSsid}' not found in cmd wifi list-networks", wifiNetworkListed(manifest.wifiSsid))
        audit.log("VERIFY", "WifiNetworks OK: '${manifest.wifiSsid}' present in saved networks")

        verifyHealthConnect(manifest)
        audit.log("VERIFY", "HealthConnect OK: StepsRecord count=${manifest.hcSteps} read back via HealthConnectManager")

        verifyCustomDirectories(manifest, expectExcludedCustomFileAbsent)
        audit.log("VERIFY", "CustomDirs OK: $CUSTOM_STORAGE_DIR + $CUSTOM_ADB_DIR (hashes, 0600 root:root, symlink, exclusion)")
    }

    // ── Contacts ──────────────────────────────────────────────────────────────

    private fun seedContact(
        context: Context,
        name: String,
        phone: String,
        email: String,
        note: String
    ) {
        val photoBytes = ByteArrayOutputStream().use { out ->
            val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.rgb(0x2E, 0x7D, 0x32))
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            bmp.recycle()
            out.toByteArray()
        }

        val ops = arrayListOf(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                .build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone)
                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                .build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email)
                .withValue(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_WORK)
                .build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Note.NOTE, note)
                .build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, photoBytes)
                .build()
        )
        context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
    }

    private fun findRawContactId(context: Context, displayName: String): Long? {
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.RAW_CONTACT_ID),
            "${ContactsContract.Data.MIMETYPE} = ? AND ${ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME} = ?",
            arrayOf(ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE, displayName),
            null
        )?.use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        return null
    }

    private fun contactExists(context: Context, displayName: String): Boolean =
        findRawContactId(context, displayName) != null

    private fun clearContact(context: Context, displayName: String) {
        val rawId = findRawContactId(context, displayName) ?: return
        val uri = ContactsContract.RawContacts.CONTENT_URI.buildUpon()
            .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
            .build()
        context.contentResolver.delete(uri, "${ContactsContract.RawContacts._ID} = ?", arrayOf(rawId.toString()))
    }

    private fun verifyContact(context: Context, manifest: DeviceDataSeedManifest) {
        val rawId = findRawContactId(context, manifest.contactName)
        assertTrue("Restored contact '${manifest.contactName}' not found", rawId != null)

        var foundPhone = false
        var foundEmail = false
        var foundNote = false
        var foundPhoto = false

        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(
                ContactsContract.Data.MIMETYPE,
                ContactsContract.Data.DATA1,
                ContactsContract.CommonDataKinds.Photo.PHOTO
            ),
            "${ContactsContract.Data.RAW_CONTACT_ID} = ?",
            arrayOf(rawId.toString()),
            null
        )?.use { c ->
            while (c.moveToNext()) {
                when (c.getString(0)) {
                    ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE -> {
                        if (c.getString(1)?.replace(Regex("[^+0-9]"), "") == manifest.contactPhone) {
                            foundPhone = true
                        }
                    }
                    ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE -> {
                        if (c.getString(1) == manifest.contactEmail) foundEmail = true
                    }
                    ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE -> {
                        if (c.getString(1) == manifest.contactNote) foundNote = true
                    }
                    ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE -> {
                        val bytes = c.getBlob(2)
                        if (bytes != null && bytes.isNotEmpty()) foundPhoto = true
                    }
                }
            }
        }
        if (!foundPhoto && rawId != null) {
            val displayPhotoUri = Uri.withAppendedPath(
                ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, rawId),
                ContactsContract.RawContacts.DisplayPhoto.CONTENT_DIRECTORY
            )
            foundPhoto = runCatching {
                context.contentResolver.openAssetFileDescriptor(displayPhotoUri, "r")
                    ?.use { it.createInputStream().readBytes().isNotEmpty() } == true
            }.getOrDefault(false)
        }
        assertTrue("Contact phone '${manifest.contactPhone}' missing", foundPhone)
        assertTrue("Contact email '${manifest.contactEmail}' missing", foundEmail)
        assertTrue("Contact note '${manifest.contactNote}' missing", foundNote)
        assertTrue("Contact photo bytes missing", foundPhoto)
    }

    // ── Call Logs ─────────────────────────────────────────────────────────────

    private fun seedCallLogs(context: Context, number: String, incomingDate: Long, missedDate: Long) {
        val entries = listOf(
            ContentValues().apply {
                put(CallLog.Calls.NUMBER, number)
                put(CallLog.Calls.TYPE, CallLog.Calls.INCOMING_TYPE)
                put(CallLog.Calls.DATE, incomingDate)
                put(CallLog.Calls.DURATION, 42L)
            },
            ContentValues().apply {
                put(CallLog.Calls.NUMBER, number)
                put(CallLog.Calls.TYPE, CallLog.Calls.MISSED_TYPE)
                put(CallLog.Calls.DATE, missedDate)
                put(CallLog.Calls.DURATION, 0L)
            }
        )
        entries.forEach { cv ->
            val inserted = context.contentResolver.insert(CallLog.Calls.CONTENT_URI, cv)
            assertTrue("Failed to insert call log entry", inserted != null)
        }
    }

    private fun queryCallLogCount(context: Context, number: String): Int {
        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls._ID),
            "${CallLog.Calls.NUMBER} = ?",
            arrayOf(number),
            null
        )?.use { return it.count }
        return 0
    }

    private fun clearCallLogs(context: Context, number: String) {
        context.contentResolver.delete(CallLog.Calls.CONTENT_URI, "${CallLog.Calls.NUMBER} = ?", arrayOf(number))
    }

    private fun verifyCallLogs(context: Context, manifest: DeviceDataSeedManifest) {
        val rows = mutableListOf<Triple<Int, Long, Long>>()
        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION),
            "${CallLog.Calls.NUMBER} = ?",
            arrayOf(manifest.callNumber),
            null
        )?.use { c ->
            while (c.moveToNext()) {
                rows.add(Triple(c.getInt(0), c.getLong(1), c.getLong(2)))
            }
        }
        assertTrue(
            "Expected incoming call log entry in $rows",
            Triple(CallLog.Calls.INCOMING_TYPE, manifest.callIncomingDate, 42L) in rows
        )
        assertTrue(
            "Expected missed call log entry in $rows",
            Triple(CallLog.Calls.MISSED_TYPE, manifest.callMissedDate, 0L) in rows
        )
    }

    // ── Messages (SMS) ────────────────────────────────────────────────────────

    private fun setAppWriteSmsOp(context: Context, mode: String) {
        val res = Shell.cmd("cmd appops set --user 0 ${shellQuote(context.packageName)} WRITE_SMS $mode").exec()
        assertTrue("Failed to set WRITE_SMS=$mode: ${res.err}", res.isSuccess)
    }

    private fun seedSms(
        context: Context,
        token: String,
        address: String,
        inboxBody: String,
        sentBody: String,
        inboxDate: Long,
        sentDate: Long
    ) {
        setAppWriteSmsOp(context, "allow")
        try {
            val inbox = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, address)
                put(Telephony.Sms.BODY, inboxBody)
                put(Telephony.Sms.DATE, inboxDate)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.SEEN, 1)
                // Android 17+: rows without restricted=0 default to restricted (hidden from non-default SMS apps)
                if (Build.VERSION.SDK_INT >= 37) put("restricted", 0)
            }
            val sent = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, address)
                put(Telephony.Sms.BODY, sentBody)
                put(Telephony.Sms.DATE, sentDate)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT)
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.SEEN, 1)
                if (Build.VERSION.SDK_INT >= 37) put("restricted", 0)
            }
            val inboxUri = context.contentResolver.insert(Telephony.Sms.CONTENT_URI, inbox)
            val sentUri = context.contentResolver.insert(Telephony.Sms.CONTENT_URI, sent)
            assertTrue("Failed to insert inbox SMS (uri=$inboxUri)", inboxUri != null && inboxUri.lastPathSegment != "0")
            assertTrue("Failed to insert sent SMS (uri=$sentUri)", sentUri != null && sentUri.lastPathSegment != "0")
        } finally {
            // Reset WRITE_SMS so RestoreOperationRunner genuinely exercises PrivilegedBridge.setSmsWriteAccess.
            setAppWriteSmsOp(context, "default")
        }
        assertEquals(
            "Seeded SMS rows should be readable immediately after seeding",
            2,
            querySmsCount(context, token)
        )
    }

    private fun querySmsCount(context: Context, token: String): Int {
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID),
            "${Telephony.Sms.BODY} LIKE ?",
            arrayOf("%$token%"),
            null
        )?.use { return it.count }
        return 0
    }

    private fun clearSms(context: Context, token: String) {
        setAppWriteSmsOp(context, "allow")
        try {
            context.contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms.BODY} LIKE ?",
                arrayOf("%$token%")
            )
        } finally {
            setAppWriteSmsOp(context, "default")
        }
    }

    private fun verifySms(context: Context, manifest: DeviceDataSeedManifest) {
        val rows = mutableListOf<Triple<String, String, Int>>()
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.TYPE),
            "${Telephony.Sms.BODY} LIKE ?",
            arrayOf("%${manifest.token}%"),
            null
        )?.use { c ->
            while (c.moveToNext()) {
                rows.add(Triple(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getInt(2)))
            }
        }
        assertTrue(
            "Expected inbox SMS in $rows",
            Triple(manifest.smsAddress, manifest.smsInboxBody, Telephony.Sms.MESSAGE_TYPE_INBOX) in rows
        )
        assertTrue(
            "Expected sent SMS in $rows",
            Triple(manifest.smsAddress, manifest.smsSentBody, Telephony.Sms.MESSAGE_TYPE_SENT) in rows
        )
    }

    // ── Calendar ──────────────────────────────────────────────────────────────

    private fun syncAdapterUri(base: Uri): Uri = base.buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, CALENDAR_ACCOUNT_NAME)
        .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
        .build()

    private fun seedCalendar(
        context: Context,
        calendarName: String,
        eventTitle: String,
        description: String,
        location: String,
        startMs: Long,
        endMs: Long
    ) {
        val calCv = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, CALENDAR_ACCOUNT_NAME)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, calendarName)
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, calendarName)
            put(CalendarContract.Calendars.CALENDAR_COLOR, Color.BLUE)
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, CALENDAR_ACCOUNT_NAME)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
            put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().id)
        }
        val calUri = context.contentResolver.insert(syncAdapterUri(CalendarContract.Calendars.CONTENT_URI), calCv)
            ?: error("Failed to insert local calendar")
        val calId = ContentUris.parseId(calUri)

        val eventCv = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.TITLE, eventTitle)
            put(CalendarContract.Events.DESCRIPTION, description)
            put(CalendarContract.Events.EVENT_LOCATION, location)
            put(CalendarContract.Events.DTSTART, startMs)
            put(CalendarContract.Events.DURATION, "PT1H")
            put(CalendarContract.Events.RRULE, EVENT_RRULE)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
        }
        val eventUri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, eventCv)
            ?: error("Failed to insert calendar event")
        val eventId = ContentUris.parseId(eventUri)

        val remCv = ContentValues().apply {
            put(CalendarContract.Reminders.EVENT_ID, eventId)
            put(CalendarContract.Reminders.MINUTES, REMINDER_MINUTES)
            put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
        }
        assertTrue(
            "Failed to insert calendar reminder",
            context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, remCv) != null
        )
    }

    private fun calendarEventExists(context: Context, title: String): Boolean {
        context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(CalendarContract.Events._ID),
            "${CalendarContract.Events.TITLE} = ? AND ${CalendarContract.Events.DELETED} = 0",
            arrayOf(title),
            null
        )?.use { return it.count > 0 }
        return false
    }

    private fun clearCalendar(context: Context, calendarName: String) {
        context.contentResolver.delete(
            syncAdapterUri(CalendarContract.Calendars.CONTENT_URI),
            "${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} = ?",
            arrayOf(calendarName)
        )
    }

    private fun verifyCalendar(context: Context, manifest: DeviceDataSeedManifest) {
        var eventId: Long? = null
        var actualDesc: String? = null
        var actualLoc: String? = null
        var actualRrule: String? = null

        context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(
                CalendarContract.Events._ID,
                CalendarContract.Events.DESCRIPTION,
                CalendarContract.Events.EVENT_LOCATION,
                CalendarContract.Events.RRULE
            ),
            "${CalendarContract.Events.TITLE} = ? AND ${CalendarContract.Events.DELETED} = 0",
            arrayOf(manifest.eventTitle),
            null
        )?.use { c ->
            if (c.moveToFirst()) {
                eventId = c.getLong(0)
                actualDesc = c.getString(1)
                actualLoc = c.getString(2)
                actualRrule = c.getString(3)
            }
        }
        assertTrue("Restored calendar event '${manifest.eventTitle}' not found", eventId != null)
        assertEquals("Calendar event description mismatch", manifest.eventDescription, actualDesc)
        assertEquals("Calendar event location mismatch", manifest.eventLocation, actualLoc)
        assertEquals("Calendar event RRULE mismatch", EVENT_RRULE, actualRrule)

        var foundReminder = false
        context.contentResolver.query(
            CalendarContract.Reminders.CONTENT_URI,
            arrayOf(CalendarContract.Reminders.MINUTES),
            "${CalendarContract.Reminders.EVENT_ID} = ?",
            arrayOf(eventId.toString()),
            null
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getInt(0) == REMINDER_MINUTES) foundReminder = true
            }
        }
        assertTrue("Calendar event reminder (${REMINDER_MINUTES}m) missing", foundReminder)
    }

    // ── Android Settings ──────────────────────────────────────────────────────

    private fun writeSetting(namespace: String, key: String, value: String) {
        val res = Shell.cmd("settings put --user 0 $namespace ${shellQuote(key)} ${shellQuote(value)}").exec()
        assertTrue("settings put $namespace/$key=$value failed: ${res.err}", res.isSuccess)
    }

    private fun readSetting(namespace: String, key: String): String {
        val res = Shell.cmd("settings get --user 0 $namespace ${shellQuote(key)}").exec()
        assertTrue("settings get $namespace/$key failed: ${res.err}", res.isSuccess)
        return res.out.joinToString("\n").trim()
    }

    private fun seedSettings() {
        writeSetting("system", SETTING_SYSTEM_KEY, SETTING_SYSTEM_VAL)
        writeSetting("secure", SETTING_SECURE_KEY, SETTING_SECURE_VAL)
        writeSetting("global", SETTING_GLOBAL_KEY, SETTING_GLOBAL_VAL)
    }

    private fun corruptSettings() {
        writeSetting("system", SETTING_SYSTEM_KEY, SETTING_SYSTEM_CORRUPT)
        writeSetting("secure", SETTING_SECURE_KEY, SETTING_SECURE_CORRUPT)
        writeSetting("global", SETTING_GLOBAL_KEY, SETTING_GLOBAL_CORRUPT)
    }

    // ── Wi-Fi Networks ────────────────────────────────────────────────────────

    private fun seedWifiNetwork(ssid: String, passphrase: String) {
        val res = Shell.cmd("cmd wifi add-network ${shellQuote(ssid)} wpa2 ${shellQuote(passphrase)}").exec()
        val combined = (res.out + res.err).joinToString("\n")
        assertTrue("cmd wifi add-network failed: $combined", res.isSuccess)
        assertTrue("Expected '$ssid' in cmd wifi list-networks after seeding", wifiNetworkListed(ssid))
    }

    private fun wifiNetworkListed(ssid: String): Boolean {
        val res = Shell.cmd("cmd wifi list-networks").exec()
        val combined = (res.out + res.err).joinToString("\n")
        assertTrue("cmd wifi list-networks failed (code=${res.code}): $combined", res.isSuccess)
        return res.out.any { line ->
            line.trim().split(Regex("\\s+")).getOrNull(1) == ssid
        }
    }

    private fun forgetWifiNetwork(ssid: String) {
        val res = Shell.cmd("cmd wifi list-networks").exec()
        val combined = (res.out + res.err).joinToString("\n")
        assertTrue("cmd wifi list-networks failed before forget (code=${res.code}): $combined", res.isSuccess)
        for (line in res.out) {
            val cols = line.trim().split(Regex("\\s+"))
            if (cols.getOrNull(1) == ssid) {
                val netId = cols[0]
                if (netId.all { it.isDigit() } && netId.isNotEmpty()) {
                    val forgetRes = Shell.cmd("cmd wifi forget-network $netId").exec()
                    val forgetOut = (forgetRes.out + forgetRes.err).joinToString("\n")
                    assertTrue("cmd wifi forget-network $netId failed: $forgetOut", forgetRes.isSuccess)
                }
            }
        }
        assertFalse("Wi-Fi SSID '$ssid' remained in saved networks after forget-network", wifiNetworkListed(ssid))
    }

    // ── Health Connect (via e2e-fixture) ──────────────────────────────────────

    private fun sendHcBroadcast(action: String, extras: List<String> = emptyList()): Shell.Result {
        val parts = mutableListOf(
            "am", "broadcast",
            "-a", shellQuote(action),
            "-n", shellQuote("$FIXTURE_PKG/.E2eCommandReceiver"),
            "-f", "0x01000020"
        )
        var i = 0
        while (i < extras.size) {
            parts.add(extras[i])
            if (i + 1 < extras.size) parts.add(shellQuote(extras[i + 1]))
            if (i + 2 < extras.size) parts.add(shellQuote(extras[i + 2]))
            i += 3
        }
        return Shell.cmd(parts.joinToString(" ")).exec()
    }

    private fun assertHcBroadcastOk(result: Shell.Result, label: String) {
        val out = (result.out + result.err).joinToString("\n")
        assertTrue("$label broadcast failed (code=${result.code}): $out", result.isSuccess)
        assertTrue("$label did not return RESULT_OK: $out", out.contains("result=${Activity.RESULT_OK}"))
    }

    private fun grantFixtureHealthPermissions() {
        Shell.cmd("pm grant --user 0 $FIXTURE_PKG android.permission.health.READ_STEPS").exec()
        Shell.cmd("pm grant --user 0 $FIXTURE_PKG android.permission.health.WRITE_STEPS").exec()
        Shell.cmd("pm grant --user 0 $FIXTURE_PKG android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND").exec()
    }

    private fun seedHealthConnect(steps: Long, startMs: Long, endMs: Long) {
        grantFixtureHealthPermissions()
        val res = sendHcBroadcast(
            ACTION_SEED_HC,
            listOf(
                "--el", EXTRA_HC_STEPS, steps.toString(),
                "--el", EXTRA_HC_START_MS, startMs.toString(),
                "--el", EXTRA_HC_END_MS, endMs.toString()
            )
        )
        assertHcBroadcastOk(res, "ACTION_SEED_HC")
    }

    private fun clearHealthConnect() {
        grantFixtureHealthPermissions()
        val res = sendHcBroadcast(ACTION_CLEAR_HC)
        assertHcBroadcastOk(res, "ACTION_CLEAR_HC")
    }

    private fun verifyHealthConnect(manifest: DeviceDataSeedManifest) {
        grantFixtureHealthPermissions()
        val res = sendHcBroadcast(
            ACTION_VERIFY_HC,
            listOf(
                "--el", EXTRA_HC_STEPS, manifest.hcSteps.toString(),
                "--el", EXTRA_HC_START_MS, manifest.hcStartMs.toString(),
                "--el", EXTRA_HC_END_MS, manifest.hcEndMs.toString()
            )
        )
        assertHcBroadcastOk(res, "ACTION_VERIFY_HC")
    }

    private fun assertHealthConnectStepsAbsent(manifest: DeviceDataSeedManifest) {
        grantFixtureHealthPermissions()
        val res = sendHcBroadcast(
            ACTION_VERIFY_HC,
            listOf(
                "--el", EXTRA_HC_STEPS, manifest.hcSteps.toString(),
                "--el", EXTRA_HC_START_MS, manifest.hcStartMs.toString(),
                "--el", EXTRA_HC_END_MS, manifest.hcEndMs.toString(),
                "--ez", EXTRA_HC_EXPECT_ABSENT, "true"
            )
        )
        assertHcBroadcastOk(res, "ACTION_VERIFY_HC(expect_absent)")
        val out = (res.out + res.err).joinToString("\n")
        assertTrue(
            "Expected explicit HC_ABSENT confirmation after clear, got: $out",
            out.contains("HC_ABSENT:")
        )
    }

    private fun inspectDeviceHealthConnectRecordCount(): Int {
        val dbPath = "/data/system_ce/0/healthconnect/healthconnect.db"
        val checkRes = Shell.cmd("if [ -f ${shellQuote(dbPath)} ]; then echo EXISTS; else echo MISSING; fi").exec()
        val checkOut = checkRes.out.joinToString("\n").trim()
        assertTrue(
            "Failed to check Health Connect DB existence (code=${checkRes.code}): ${checkRes.err}",
            checkRes.isSuccess && (checkOut == "EXISTS" || checkOut == "MISSING")
        )
        if (checkOut == "MISSING") {
            return 0
        }
        val tmpCopy = File("/data/local/tmp/restoid-e2e-hc-precheck.db")
        return try {
            val copyRes = Shell.cmd(
                "cp ${shellQuote(dbPath)} ${shellQuote(tmpCopy.absolutePath)} && chmod 0644 ${shellQuote(tmpCopy.absolutePath)}"
            ).exec()
            assertTrue(
                "Failed to copy existing Health Connect DB for precheck (code=${copyRes.code}): ${(copyRes.out + copyRes.err).joinToString("\n")}",
                copyRes.isSuccess
            )
            HealthConnectBackupBridgeImpl.inspectExportedDatabase(tmpCopy).second
        } finally {
            Shell.cmd("rm -f ${shellQuote(tmpCopy.absolutePath)}").exec()
        }
    }

    // ── Custom Directories (/storage/emulated/0/... & /data/adb/...) ──────────

    private fun seedCustomDirectories(random: SecureRandom): Pair<String, String> {
        Shell.cmd("rm -rf ${shellQuote(CUSTOM_STORAGE_DIR)} ${shellQuote(CUSTOM_ADB_DIR)}").exec()

        val storagePayloadBytes = ByteArray(4096).also(random::nextBytes)
        val storagePayloadHash = sha256(storagePayloadBytes)
        val storagePayload = File(CUSTOM_STORAGE_DIR, CUSTOM_STORAGE_PAYLOAD_REL)
        storagePayload.parentFile?.mkdirs()
        storagePayload.writeBytes(storagePayloadBytes)

        val excludedFile = File(CUSTOM_STORAGE_DIR, CUSTOM_STORAGE_EXCLUDED_REL)
        excludedFile.parentFile?.mkdirs()
        excludedFile.writeBytes(ByteArray(1024).also(random::nextBytes))

        val adbPayloadBytes = ByteArray(512).also(random::nextBytes)
        val adbPayloadHash = sha256(adbPayloadBytes)
        val tmpAdbFile = File("/data/local/tmp/restoid-e2e-adb-seed.bin")
        val adbConfPath = "$CUSTOM_ADB_DIR/$CUSTOM_ADB_CONF_REL"
        val adbLinkPath = "$CUSTOM_ADB_DIR/$CUSTOM_ADB_SYMLINK_REL"
        // Write to app-writable temp or push via base64 into root shell so /data/adb stays root:root 0600
        val adbB64 = android.util.Base64.encodeToString(adbPayloadBytes, android.util.Base64.NO_WRAP)
        val adbSeedRes = Shell.cmd(
            "mkdir -p ${shellQuote(CUSTOM_ADB_DIR)} && " +
                "printf '%s' ${shellQuote(adbB64)} | base64 -d > ${shellQuote(adbConfPath)} && " +
                "chown 0:0 ${shellQuote(adbConfPath)} && " +
                "chmod 0600 ${shellQuote(adbConfPath)} && " +
                "ln -sf ${shellQuote(CUSTOM_ADB_CONF_REL)} ${shellQuote(adbLinkPath)} && " +
                "rm -f ${shellQuote(tmpAdbFile.absolutePath)}"
        ).exec()
        assertTrue("Failed to seed $CUSTOM_ADB_DIR: ${adbSeedRes.err}", adbSeedRes.isSuccess)

        return storagePayloadHash to adbPayloadHash
    }

    private fun corruptCustomDirectories() {
        val res = Shell.cmd(
            "rm -f ${shellQuote("$CUSTOM_STORAGE_DIR/$CUSTOM_STORAGE_PAYLOAD_REL")} " +
                "${shellQuote("$CUSTOM_ADB_DIR/$CUSTOM_ADB_CONF_REL")} " +
                "${shellQuote("$CUSTOM_ADB_DIR/$CUSTOM_ADB_SYMLINK_REL")}"
        ).exec()
        assertTrue("Failed to corrupt custom dirs: ${res.err}", res.isSuccess)
    }

    private fun verifyCustomDirectories(manifest: DeviceDataSeedManifest, expectExcludedAbsent: Boolean) {
        val storagePayloadPath = "$CUSTOM_STORAGE_DIR/$CUSTOM_STORAGE_PAYLOAD_REL"
        val storageHashRes = Shell.cmd("sha256sum ${shellQuote(storagePayloadPath)}").exec()
        assertTrue("Missing restored custom storage payload: ${storageHashRes.err}", storageHashRes.isSuccess)
        val actualStorageHash = storageHashRes.out.firstOrNull().orEmpty().substringBefore(' ').trim()
        assertEquals("Custom storage payload hash mismatch", manifest.customStoragePayloadHash, actualStorageHash)

        if (expectExcludedAbsent) {
            val excludedExists = Shell.cmd("[ -e ${shellQuote("$CUSTOM_STORAGE_DIR/$CUSTOM_STORAGE_EXCLUDED_REL")} ]").exec().isSuccess
            assertFalse("Excluded custom directory file must NOT be restored", excludedExists)
        }

        val adbConfPath = "$CUSTOM_ADB_DIR/$CUSTOM_ADB_CONF_REL"
        val adbHashRes = Shell.cmd("sha256sum ${shellQuote(adbConfPath)}").exec()
        assertTrue("Missing restored /data/adb payload: ${adbHashRes.err}", adbHashRes.isSuccess)
        val actualAdbHash = adbHashRes.out.firstOrNull().orEmpty().substringBefore(' ').trim()
        assertEquals("/data/adb payload hash mismatch", manifest.customAdbPayloadHash, actualAdbHash)

        val statRes = Shell.cmd("stat -c '%a %u:%g' ${shellQuote(adbConfPath)}").exec()
        assertTrue("stat on $adbConfPath failed: ${statRes.err}", statRes.isSuccess)
        assertEquals("/data/adb file mode/owner mismatch", "600 0:0", statRes.out.firstOrNull().orEmpty().trim())

        val adbLinkPath = "$CUSTOM_ADB_DIR/$CUSTOM_ADB_SYMLINK_REL"
        val linkRes = Shell.cmd("readlink ${shellQuote(adbLinkPath)}").exec()
        assertTrue("readlink on $adbLinkPath failed: ${linkRes.err}", linkRes.isSuccess)
        assertEquals("/data/adb symlink target mismatch", CUSTOM_ADB_CONF_REL, linkRes.out.firstOrNull().orEmpty().trim())
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
