package io.github.hddq.restoid.perf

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
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hddq.restoid.data.CalendarBackupRepository
import io.github.hddq.restoid.data.CallLogsBackupRepository
import io.github.hddq.restoid.data.ContactsBackupRepository
import io.github.hddq.restoid.data.HealthConnectBackupBridgeImpl
import io.github.hddq.restoid.data.HealthConnectBackupRepository
import io.github.hddq.restoid.data.MessagesBackupRepository
import io.github.hddq.restoid.data.PrivilegedBridgeClient
import io.github.hddq.restoid.data.SmsRoleManager
import io.github.hddq.restoid.model.CalendarBackupArchive
import io.github.hddq.restoid.model.CallLogsBackupArchive
import io.github.hddq.restoid.model.ContactsBackupArchive
import io.github.hddq.restoid.model.MessagesBackupArchive
import io.github.hddq.restoid.model.buildCalendarSelectionKey
import io.github.hddq.restoid.model.buildContactAccountSelectionKey
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import io.github.hddq.restoid.util.PrettyLenientJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Random
import java.util.TimeZone
import kotlin.system.measureTimeMillis

/**
 * Opt-in on-device instrumentation benchmark suite for Calendar, Contacts, Call Logs,
 * Health Connect staging ZIP, and SMS/MMS export/restore/re-restore.
 *
 * **Warning:** Mutates device data (intended for disposable test devices only).
 * Skipped during regular `androidTest` runs unless `-e benchmarks true` is passed:
 * ```
 * adb shell am instrument -w -e benchmarks true \
 *   -e class io.github.hddq.restoid.perf.DeviceDataPerfBenchmarkTest \
 *   io.github.hddq.restoid.debug.test/androidx.test.runner.AndroidJUnitRunner
 * ```
 *
 * Note: `bench5_messages` runs last and temporarily acquires `ROLE_SMS` if Restoid is not already
 * the default SMS app; restoring the previous role holder in `finally` causes Android to terminate
 * the instrumentation process after `BENCH|messages_*` results are logged. To avoid that process
 * kill, switch `ROLE_SMS` to Restoid from `adb shell` before invoking `am instrument` and restore
 * it afterward.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class DeviceDataPerfBenchmarkTest {

    @Before
    fun assumeBenchmarksEnabled() {
        assumeTrue(
            "Opt-in destructive device benchmark: pass -e benchmarks true",
            InstrumentationRegistry.getArguments()
                .getString(ARG_BENCHMARKS)
                .equals("true", ignoreCase = true)
        )
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val results = mutableListOf<String>()

    private fun record(name: String, ms: Long, details: String) {
        val line = "BENCH|$name|$ms|$details"
        results.add(line)
        Log.i(TAG, line)
    }

    private fun runShell(cmd: String): String {
        val pfd = instrumentation.uiAutomation.executeShellCommand(cmd)
        return pfd.use { descriptor ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor)
                .bufferedReader()
                .readText()
        }
    }

    private fun uiAutomationSmsRoleManager(): SmsRoleManager {
        val client = object : PrivilegedBridgeClient {
            override fun isAvailable(): Boolean = true
            override suspend fun <T> withBridge(block: suspend (IPrivilegedBridge) -> T): T {
                val bridge = object : IPrivilegedBridge.Default() {
                    override fun setSmsWriteAccess(userId: Int, packageName: String?, allow: Boolean): String {
                        val mode = if (allow) "allow" else "default"
                        runShell("cmd appops set --user $userId $packageName WRITE_SMS $mode")
                        return """{"ok":true}"""
                    }
                }
                return block(bridge)
            }
        }
        return SmsRoleManager(context, bridgeClient = client)
    }

    private fun newWorkDir(name: String): File =
        File(context.cacheDir, "perf-bench-$name-${System.currentTimeMillis()}").apply {
            deleteRecursively()
            mkdirs()
        }

    @Test
    fun bench1_calendar() = runBlocking {
        val dir = newWorkDir("calendar")
        try { benchmarkCalendar(dir) } finally { dir.deleteRecursively() }
    }

    @Test
    fun bench2_contacts() = runBlocking {
        val dir = newWorkDir("contacts")
        try { benchmarkContacts(dir) } finally { dir.deleteRecursively() }
    }

    @Test
    fun bench3_callLogs() = runBlocking {
        val dir = newWorkDir("calllogs")
        try { benchmarkCallLogs(dir) } finally { dir.deleteRecursively() }
    }

    @Test
    fun bench4_healthConnectZip() {
        val dir = newWorkDir("hc")
        try { benchmarkHealthConnectZip(dir) } finally { dir.deleteRecursively() }
    }

    @Test
    fun bench5_messages() = runBlocking {
        // Pre-grant declared SMS runtime permissions before acquiring ROLE_SMS so restoring the
        // previous SMS role holder in finally does not revoke permissions and kill the test process.
        val dir = newWorkDir("messages")
        val pkg = context.packageName
        runShell("pm grant --user 0 $pkg android.permission.READ_SMS")
        runShell("pm grant --user 0 $pkg android.permission.RECEIVE_SMS")
        val prevRole = runShell("cmd role get-role-holders --user 0 android.app.role.SMS").trim()
        runShell("cmd role add-role-holder --user 0 android.app.role.SMS $pkg")
        try {
            benchmarkMessages(dir)
        } finally {
            if (prevRole.isNotBlank() && prevRole != pkg) {
                runShell("cmd role add-role-holder --user 0 android.app.role.SMS $prevRole")
            }
            dir.deleteRecursively()
        }
    }

    // ── 1. Calendar ───────────────────────────────────────────────────────────

    private suspend fun benchmarkCalendar(workDir: File) {
        val repo = CalendarBackupRepository(context)
        val calNameA = "${PREFIX}CalA"
        val calNameB = "${PREFIX}CalB"
        val baseTimeMs = 1_750_000_000_000L

        cleanupCalendars(calNameA, calNameB)
        try {
            val calIdA = createBenchCalendar(calNameA)
            val calIdB = createBenchCalendar(calNameB)

            // Seed Cal A: 200 base events (160 timed, 20 all-day, 20 recurring) + 20 exceptions, each with 2 reminders + 2 attendees
            val recurringParentIds = mutableListOf<Long>()
            val opsA = ArrayList<ContentProviderOperation>()
            fun flushOps(ops: ArrayList<ContentProviderOperation>): List<Long> {
                if (ops.isEmpty()) return emptyList()
                val res = context.contentResolver.applyBatch(CalendarContract.AUTHORITY, ops)
                ops.clear()
                return res.mapNotNull { it.uri?.let { u -> ContentUris.parseId(u) } }
            }

            // Insert 200 base events for Cal A in chunks of 25 events (125 ops)
            for (i in 0 until 200) {
                val eventOpIdx = opsA.size
                val isAllDay = i in 160..179
                val isRecurring = i in 180..199
                val dtStart = baseTimeMs + i * 3_600_000L
                val builder = ContentProviderOperation.newInsert(CalendarContract.Events.CONTENT_URI)
                    .withValue(CalendarContract.Events.CALENDAR_ID, calIdA)
                    .withValue(CalendarContract.Events.TITLE, "${PREFIX}EventA_$i")
                    .withValue(CalendarContract.Events.DESCRIPTION, "Bench description $i")
                    .withValue(CalendarContract.Events.EVENT_LOCATION, "Room ${i % 10}")
                    .withValue(CalendarContract.Events.DTSTART, dtStart)
                    .withValue(CalendarContract.Events.ALL_DAY, if (isAllDay) 1 else 0)
                    .withValue(CalendarContract.Events.EVENT_TIMEZONE, if (isAllDay) "UTC" else "America/New_York")
                    .withValue(CalendarContract.Events.UID_2445, "bench-a-$i@restoid.test")
                    .withValue(CalendarContract.Events.HAS_ALARM, 1)
                    .withValue(CalendarContract.Events.HAS_ATTENDEE_DATA, 1)
                if (isRecurring) {
                    builder.withValue(CalendarContract.Events.RRULE, "FREQ=WEEKLY;COUNT=5")
                    builder.withValue(CalendarContract.Events.DURATION, "PT1H")
                } else {
                    builder.withValue(CalendarContract.Events.DTEND, dtStart + if (isAllDay) 86_400_000L else 3_600_000L)
                }
                opsA.add(builder.build())
                opsA.add(
                    ContentProviderOperation.newInsert(CalendarContract.Reminders.CONTENT_URI)
                        .withValueBackReference(CalendarContract.Reminders.EVENT_ID, eventOpIdx)
                        .withValue(CalendarContract.Reminders.MINUTES, 15)
                        .withValue(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                        .build()
                )
                opsA.add(
                    ContentProviderOperation.newInsert(CalendarContract.Reminders.CONTENT_URI)
                        .withValueBackReference(CalendarContract.Reminders.EVENT_ID, eventOpIdx)
                        .withValue(CalendarContract.Reminders.MINUTES, 60)
                        .withValue(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                        .build()
                )
                opsA.add(
                    ContentProviderOperation.newInsert(CalendarContract.Attendees.CONTENT_URI)
                        .withValueBackReference(CalendarContract.Attendees.EVENT_ID, eventOpIdx)
                        .withValue(CalendarContract.Attendees.ATTENDEE_NAME, "Alice $i")
                        .withValue(CalendarContract.Attendees.ATTENDEE_EMAIL, "alice$i@restoid.test")
                        .withValue(CalendarContract.Attendees.ATTENDEE_RELATIONSHIP, CalendarContract.Attendees.RELATIONSHIP_ATTENDEE)
                        .withValue(CalendarContract.Attendees.ATTENDEE_TYPE, CalendarContract.Attendees.TYPE_REQUIRED)
                        .withValue(CalendarContract.Attendees.ATTENDEE_STATUS, CalendarContract.Attendees.ATTENDEE_STATUS_ACCEPTED)
                        .build()
                )
                opsA.add(
                    ContentProviderOperation.newInsert(CalendarContract.Attendees.CONTENT_URI)
                        .withValueBackReference(CalendarContract.Attendees.EVENT_ID, eventOpIdx)
                        .withValue(CalendarContract.Attendees.ATTENDEE_NAME, "Bob $i")
                        .withValue(CalendarContract.Attendees.ATTENDEE_EMAIL, "bob$i@restoid.test")
                        .withValue(CalendarContract.Attendees.ATTENDEE_RELATIONSHIP, CalendarContract.Attendees.RELATIONSHIP_ATTENDEE)
                        .withValue(CalendarContract.Attendees.ATTENDEE_TYPE, CalendarContract.Attendees.TYPE_OPTIONAL)
                        .withValue(CalendarContract.Attendees.ATTENDEE_STATUS, CalendarContract.Attendees.ATTENDEE_STATUS_TENTATIVE)
                        .build()
                )
                if ((i + 1) % 25 == 0) {
                    val res = context.contentResolver.applyBatch(CalendarContract.AUTHORITY, opsA)
                    if (i >= 180) {
                        val batchStart = i - 24
                        for (k in 0 until 25) {
                            if (batchStart + k >= 180) {
                                val id = ContentUris.parseId(res[k * 5].uri!!)
                                recurringParentIds.add(id)
                            }
                        }
                    }
                    opsA.clear()
                }
            }
            assertEquals(20, recurringParentIds.size)

            // Seed 20 recurrence exceptions for the 20 recurring parents
            val exOps = ArrayList<ContentProviderOperation>()
            recurringParentIds.forEachIndexed { idx, parentId ->
                val opIdx = exOps.size
                val origInst = baseTimeMs + (180 + idx) * 3_600_000L + 7 * 86_400_000L
                val movedStart = origInst + 7_200_000L
                exOps.add(
                    ContentProviderOperation.newInsert(CalendarContract.Events.CONTENT_URI)
                        .withValue(CalendarContract.Events.CALENDAR_ID, calIdA)
                        .withValue(CalendarContract.Events.TITLE, "${PREFIX}ExceptionA_$idx")
                        .withValue(CalendarContract.Events.DTSTART, movedStart)
                        .withValue(CalendarContract.Events.DTEND, movedStart + 3_600_000L)
                        .withValue(CalendarContract.Events.EVENT_TIMEZONE, "America/New_York")
                        .withValue(CalendarContract.Events.ORIGINAL_ID, parentId)
                        .withValue(CalendarContract.Events.ORIGINAL_INSTANCE_TIME, origInst)
                        .withValue(CalendarContract.Events.ORIGINAL_ALL_DAY, 0)
                        .withValue(CalendarContract.Events.UID_2445, "bench-a-${180 + idx}@restoid.test")
                        .withValue(CalendarContract.Events.HAS_ALARM, 1)
                        .withValue(CalendarContract.Events.HAS_ATTENDEE_DATA, 1)
                        .build()
                )
                exOps.add(
                    ContentProviderOperation.newInsert(CalendarContract.Reminders.CONTENT_URI)
                        .withValueBackReference(CalendarContract.Reminders.EVENT_ID, opIdx)
                        .withValue(CalendarContract.Reminders.MINUTES, 10)
                        .withValue(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                        .build()
                )
                exOps.add(
                    ContentProviderOperation.newInsert(CalendarContract.Attendees.CONTENT_URI)
                        .withValueBackReference(CalendarContract.Attendees.EVENT_ID, opIdx)
                        .withValue(CalendarContract.Attendees.ATTENDEE_NAME, "Carol $idx")
                        .withValue(CalendarContract.Attendees.ATTENDEE_EMAIL, "carol$idx@restoid.test")
                        .build()
                )
            }
            flushOps(exOps)

            // Seed Cal B: 100 base events with 1 reminder + 1 attendee each
            val opsB = ArrayList<ContentProviderOperation>()
            for (i in 0 until 100) {
                val opIdx = opsB.size
                val dtStart = baseTimeMs + 500_000_000L + i * 3_600_000L
                opsB.add(
                    ContentProviderOperation.newInsert(CalendarContract.Events.CONTENT_URI)
                        .withValue(CalendarContract.Events.CALENDAR_ID, calIdB)
                        .withValue(CalendarContract.Events.TITLE, "${PREFIX}EventB_$i")
                        .withValue(CalendarContract.Events.DTSTART, dtStart)
                        .withValue(CalendarContract.Events.DTEND, dtStart + 1_800_000L)
                        .withValue(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
                        .withValue(CalendarContract.Events.HAS_ALARM, 1)
                        .withValue(CalendarContract.Events.HAS_ATTENDEE_DATA, 1)
                        .build()
                )
                opsB.add(
                    ContentProviderOperation.newInsert(CalendarContract.Reminders.CONTENT_URI)
                        .withValueBackReference(CalendarContract.Reminders.EVENT_ID, opIdx)
                        .withValue(CalendarContract.Reminders.MINUTES, 30)
                        .withValue(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                        .build()
                )
                opsB.add(
                    ContentProviderOperation.newInsert(CalendarContract.Attendees.CONTENT_URI)
                        .withValueBackReference(CalendarContract.Attendees.EVENT_ID, opIdx)
                        .withValue(CalendarContract.Attendees.ATTENDEE_NAME, "Dave $i")
                        .withValue(CalendarContract.Attendees.ATTENDEE_EMAIL, "dave$i@restoid.test")
                        .build()
                )
                if ((i + 1) % 25 == 0) flushOps(opsB)
            }
            flushOps(opsB)

            // 1a. Full Export
            val fullExportDir = File(workDir, "full_export")
            lateinit var fullExportRes: io.github.hddq.restoid.data.ExportedCalendarResult
            val fullExportMs = measureTimeMillis {
                fullExportRes = repo.exportCalendars(fullExportDir, selectAllCalendars = true, selectedCalendarKeys = emptySet())
            }
            assertEquals(2, fullExportRes.calendarCount)
            assertEquals(320, fullExportRes.eventCount)
            record("calendar_export_full", fullExportMs, "cals=2 events=320")

            // 1b. Partial Export (only Cal B)
            val partialExportDir = File(workDir, "partial_export")
            val calBKey = buildCalendarSelectionKey(CalendarContract.ACCOUNT_TYPE_LOCAL, "Restoid", calNameB, calNameB)
            lateinit var partialExportRes: io.github.hddq.restoid.data.ExportedCalendarResult
            val partialExportMs = measureTimeMillis {
                partialExportRes = repo.exportCalendars(partialExportDir, selectAllCalendars = false, selectedCalendarKeys = setOf(calBKey))
            }
            assertEquals(1, partialExportRes.calendarCount)
            assertEquals(100, partialExportRes.eventCount)
            record("calendar_export_partial", partialExportMs, "cals=1 events=100")

            // 1c. Clear & Fresh Restore
            cleanupCalendars(calNameA, calNameB)
            lateinit var restoreRes: io.github.hddq.restoid.data.ImportedCalendarResult
            val restoreMs = measureTimeMillis {
                restoreRes = repo.importCalendars(fullExportDir)
            }
            assertEquals(320, restoreRes.restoredCount)
            assertEquals(0, restoreRes.skippedCount)
            assertEquals(0, restoreRes.failedCount)
            record("calendar_restore_fresh", restoreMs, "restored=320 skipped=0 failed=0")

            // 1d. Re-Restore (Dedup)
            lateinit var reRestoreRes: io.github.hddq.restoid.data.ImportedCalendarResult
            val reRestoreMs = measureTimeMillis {
                reRestoreRes = repo.importCalendars(fullExportDir)
            }
            assertEquals(0, reRestoreRes.restoredCount)
            assertEquals(320, reRestoreRes.skippedCount)
            assertEquals(0, reRestoreRes.failedCount)
            record("calendar_rerestore_dedup", reRestoreMs, "restored=0 skipped=320 failed=0")

            // 1e. Parity verification via re-export
            val verifyDir = File(workDir, "verify_export")
            val verifyExport = repo.exportCalendars(verifyDir, selectAllCalendars = true, selectedCalendarKeys = emptySet())
            assertEquals(2, verifyExport.calendarCount)
            assertEquals(320, verifyExport.eventCount)
            val origArchive = PrettyLenientJson.decodeFromString<CalendarBackupArchive>(
                File(fullExportDir, CalendarBackupRepository.CALENDAR_FILE_NAME).readText()
            )
            val reArchive = PrettyLenientJson.decodeFromString<CalendarBackupArchive>(
                File(verifyDir, CalendarBackupRepository.CALENDAR_FILE_NAME).readText()
            )
            val origCalA = origArchive.calendars.first { it.displayName == calNameA }
            val reCalA = reArchive.calendars.first { it.displayName == calNameA }
            assertEquals(origCalA.events.size, reCalA.events.size)
            assertEquals(origCalA.events.sumOf { it.reminders.size }, reCalA.events.sumOf { it.reminders.size })
            assertEquals(origCalA.events.sumOf { it.attendees.size }, reCalA.events.sumOf { it.attendees.size })
            val reExceptions = reCalA.events.filter { it.originalSourceEventId != null }
            assertEquals(20, reExceptions.size)
            val reEventIds = reCalA.events.mapNotNullTo(HashSet()) { it.sourceEventId }
            assertTrue("All exception originalSourceEventId must point to restored parent events", reExceptions.all { it.originalSourceEventId in reEventIds })
        } finally {
            cleanupCalendars(calNameA, calNameB)
        }
    }

    private fun createBenchCalendar(name: String): Long {
        val syncUri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, "Restoid")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        val cv = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, "Restoid")
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, name)
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, name)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, "Restoid")
            put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF1E88E5.toInt())
            put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().id)
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
        }
        return ContentUris.parseId(context.contentResolver.insert(syncUri, cv)!!)
    }

    private fun cleanupCalendars(vararg names: String) {
        val syncUri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, "Restoid")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        for (name in names) {
            context.contentResolver.delete(
                syncUri,
                "${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} = ? OR ${CalendarContract.Calendars.NAME} = ?",
                arrayOf(name, name)
            )
        }
    }

    // ── 2. Contacts ───────────────────────────────────────────────────────────

    private suspend fun benchmarkContacts(workDir: File) {
        val repo = ContactsBackupRepository(context)
        val groupTitles = (1..4).map { "${PREFIX}Group_$it" }
        val otherAccountType = "com.restoid.perfbench"
        val otherAccountName = "bench@restoid.test"

        cleanupContacts(groupTitles, otherAccountType)
        try {
            // Create 4 local groups
            val groupIds = groupTitles.map { title ->
                val cv = ContentValues().apply {
                    put(ContactsContract.Groups.TITLE, title)
                    putNull(ContactsContract.Groups.ACCOUNT_NAME)
                    putNull(ContactsContract.Groups.ACCOUNT_TYPE)
                }
                ContentUris.parseId(context.contentResolver.insert(ContactsContract.Groups.CONTENT_URI, cv)!!)
            }

            val smallJpeg = makeJpegBytes(96, 96, Color.rgb(0x1E, 0x88, 0xE5))
            val largeJpeg = makeHighResJpegBytes(900, 900) // > 250KB display photo? Let's verify size or use high quality
            Log.i(TAG, "Contact photo sizes: small=${smallJpeg.size}B, large=${largeJpeg.size}B")

            // Seed 250 local contacts: 0..19 small inline photo, 20..24 high-res DisplayPhoto, 25..249 no photo
            for (i in 0 until 250) {
                val ops = arrayListOf(
                    ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                        .build(),
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, "${PREFIX}Local_$i")
                        .build(),
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, "+1555%07d".format(1000000 + i))
                        .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                        .build(),
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, "555-%03d-%04d".format(200 + (i / 1000), i % 10000))
                        .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_HOME)
                        .build(),
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, "local$i@restoid.test")
                        .build(),
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Note.NOTE, "Note for local contact $i")
                        .build(),
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, groupIds[i % groupIds.size])
                        .build()
                )
                if (i < 20) {
                    ops.add(
                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, smallJpeg)
                            .build()
                    )
                }
                val rawUri = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops).first().uri!!
                if (i in 20..24) {
                    val dpUri = Uri.withAppendedPath(rawUri, ContactsContract.RawContacts.DisplayPhoto.CONTENT_DIRECTORY)
                    context.contentResolver.openAssetFileDescriptor(dpUri, "rw")!!.use { afd ->
                        afd.createOutputStream().use { it.write(largeJpeg) }
                    }
                }
            }

            // Seed 100 contacts in second account for partial export filtering test
            val syncRawUri = ContactsContract.RawContacts.CONTENT_URI.buildUpon()
                .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
                .build()
            val syncDataUri = ContactsContract.Data.CONTENT_URI.buildUpon()
                .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
                .build()
            for (i in 0 until 100) {
                val ops = arrayListOf(
                    ContentProviderOperation.newInsert(syncRawUri)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, otherAccountType)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, otherAccountName)
                        .build(),
                    ContentProviderOperation.newInsert(syncDataUri)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, "${PREFIX}Other_$i")
                        .build(),
                    ContentProviderOperation.newInsert(syncDataUri)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, "+1556%07d".format(3000000 + i))
                        .build(),
                    ContentProviderOperation.newInsert(syncDataUri)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, "other$i@restoid.test")
                        .build()
                )
                context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            }

            // 2a. Full Export (350 contacts)
            val fullExportDir = File(workDir, "full_export")
            lateinit var fullExportRes: io.github.hddq.restoid.data.ExportedContactsResult
            val fullExportMs = measureTimeMillis {
                fullExportRes = repo.exportContacts(fullExportDir, selectAllContactAccounts = true, selectedContactAccountKeys = emptySet())
            }
            assertEquals(350, fullExportRes.contactCount)
            record("contacts_export_full", fullExportMs, "contacts=350 photos=25")

            // 2b. Partial Export (only local account, 250 contacts)
            val partialExportDir = File(workDir, "partial_export")
            val otherKey = buildContactAccountSelectionKey(otherAccountType, otherAccountName)
            val localKey = repo.queryDeviceContactAccounts()
                .first { it.selectionKey != otherKey }
                .selectionKey
            lateinit var partialExportRes: io.github.hddq.restoid.data.ExportedContactsResult
            val partialExportMs = measureTimeMillis {
                partialExportRes = repo.exportContacts(partialExportDir, selectAllContactAccounts = false, selectedContactAccountKeys = setOf(localKey))
            }
            assertEquals(250, partialExportRes.contactCount)
            record("contacts_export_partial", partialExportMs, "contacts=250")

            val exportedArchive = PrettyLenientJson.decodeFromString<ContactsBackupArchive>(
                File(partialExportDir, ContactsBackupRepository.CONTACTS_FILE_NAME).readText()
            )
            val exportedPhotoCount = exportedArchive.contacts.count { !it.photoFileName.isNullOrBlank() }
            assertEquals(25, exportedPhotoCount)
            assertEquals(4, exportedArchive.groups.size)

            // 2c. Clear & Fresh Restore (250 local contacts + 4 groups + 25 photos)
            cleanupContacts(groupTitles, otherAccountType)
            lateinit var restoreRes: io.github.hddq.restoid.data.ImportedContactsResult
            val restoreMs = measureTimeMillis {
                restoreRes = repo.importContacts(partialExportDir)
            }
            assertEquals(250, restoreRes.restoredCount)
            assertEquals(0, restoreRes.skippedCount)
            assertEquals(0, restoreRes.failedCount)
            assertEquals(0, restoreRes.failedGroupCount)
            assertEquals(0, restoreRes.failedPhotoCount)
            record("contacts_restore_fresh", restoreMs, "restored=250 groups=4 photos=25")

            // 2d. Re-Restore (Dedup)
            lateinit var reRestoreRes: io.github.hddq.restoid.data.ImportedContactsResult
            val reRestoreMs = measureTimeMillis {
                reRestoreRes = repo.importContacts(partialExportDir)
            }
            assertEquals(0, reRestoreRes.restoredCount)
            assertEquals(250, reRestoreRes.skippedCount)
            assertEquals(0, reRestoreRes.failedCount)
            record("contacts_rerestore_dedup", reRestoreMs, "restored=0 skipped=250 failed=0")

            // 2e. Parity verification via re-export
            val verifyDir = File(workDir, "verify_export")
            val verifyExport = repo.exportContacts(verifyDir, selectAllContactAccounts = true, selectedContactAccountKeys = emptySet())
            assertEquals(250, verifyExport.contactCount)
            val reArchive = PrettyLenientJson.decodeFromString<ContactsBackupArchive>(
                File(verifyDir, ContactsBackupRepository.CONTACTS_FILE_NAME).readText()
            )
            assertEquals(25, reArchive.contacts.count { !it.photoFileName.isNullOrBlank() })
            assertEquals(4, reArchive.groups.size)
            assertEquals(250, reArchive.contacts.count { it.groupTitles.size == 1 })
            // Verify display photos (contacts 20..24) retained high-res photo bytes
            val hiResExported = reArchive.contacts.filter { it.displayName in (20..24).map { idx -> "${PREFIX}Local_$idx" } }
            assertEquals(5, hiResExported.size)
            for (c in hiResExported) {
                val f = File(File(verifyDir, ContactsBackupRepository.PHOTOS_DIR_NAME), c.photoFileName!!)
                assertTrue("High-res photo should be larger than small thumbnail: ${f.length()}", f.length() > 10_000L)
            }
        } finally {
            cleanupContacts(groupTitles, otherAccountType)
        }
    }

    private fun cleanupContacts(groupTitles: List<String>, otherAccountType: String) {
        val syncRawUri = ContactsContract.RawContacts.CONTENT_URI.buildUpon()
            .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
            .build()
        val syncGroupUri = ContactsContract.Groups.CONTENT_URI.buildUpon()
            .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
            .build()
        context.contentResolver.delete(
            syncRawUri,
            "${ContactsContract.RawContacts.DISPLAY_NAME_PRIMARY} LIKE ? OR ${ContactsContract.RawContacts.ACCOUNT_TYPE} = ?",
            arrayOf("${PREFIX}%", otherAccountType)
        )
        for (title in groupTitles) {
            context.contentResolver.delete(
                syncGroupUri,
                "${ContactsContract.Groups.TITLE} = ?",
                arrayOf(title)
            )
        }
    }

    // ── 3. Messages (SMS + MMS) ───────────────────────────────────────────────

    private suspend fun benchmarkMessages(workDir: File) {
        val smsRoleManager = uiAutomationSmsRoleManager()
        val repo = MessagesBackupRepository(context, smsRoleManager)
        val baseTimeMs = 1_750_100_000_000L
        val phoneNumbers = (0 until 15).map { i ->
            if (i % 2 == 0) "+1555100%04d".format(i) else "555-100-%04d".format(i)
        }

        clearAllMessages()
        try {
            smsRoleManager.withSmsWriteAccess {
                // Seed 300 SMS across 15 repeated numbers
                val ops = ArrayList<ContentProviderOperation>()
                for (i in 0 until 300) {
                    val builder = ContentProviderOperation.newInsert(Telephony.Sms.CONTENT_URI)
                        .withValue(Telephony.Sms.ADDRESS, phoneNumbers[i % phoneNumbers.size])
                        .withValue(Telephony.Sms.BODY, "${PREFIX}SmsBody_$i hello world benchmark payload")
                        .withValue(Telephony.Sms.DATE, baseTimeMs + i * 60_000L)
                        .withValue(Telephony.Sms.TYPE, if (i % 2 == 0) Telephony.Sms.MESSAGE_TYPE_INBOX else Telephony.Sms.MESSAGE_TYPE_SENT)
                        .withValue(Telephony.Sms.READ, 1)
                        .withValue(Telephony.Sms.SEEN, 1)
                    if (Build.VERSION.SDK_INT >= 37) builder.withValue("restricted", 0)
                    ops.add(builder.build())
                    if (ops.size >= 100) {
                        context.contentResolver.applyBatch(Telephony.Sms.CONTENT_URI.authority ?: "sms", ops)
                        ops.clear()
                    }
                }
                if (ops.isNotEmpty()) {
                    context.contentResolver.applyBatch(Telephony.Sms.CONTENT_URI.authority ?: "sms", ops)
                }

                // Seed 30 MMS across 5 group conversations (3 addresses each, text part + ~24KB JPEG attachment)
                val mmsJpegs = (0 until 5).map { idx ->
                    makeJpegBytes(320, 240, Color.rgb(40 + idx * 40, 120, 200 - idx * 30))
                }
                for (i in 0 until 30) {
                    val conv = i % 5
                    val recipients = setOf(
                        "+1555200%04d".format(conv * 2),
                        "+1555200%04d".format(conv * 2 + 1)
                    )
                    val threadId = Telephony.Threads.getOrCreateThreadId(context, recipients)
                    val pduValues = ContentValues().apply {
                        put(Telephony.Mms.THREAD_ID, threadId)
                        put(Telephony.Mms.MESSAGE_BOX, if (i % 2 == 0) Telephony.Mms.MESSAGE_BOX_INBOX else Telephony.Mms.MESSAGE_BOX_SENT)
                        put(Telephony.Mms.DATE, (baseTimeMs / 1000L) + 10_000L + i * 60L)
                        put(Telephony.Mms.MESSAGE_TYPE, if (i % 2 == 0) 132 else 128)
                        put(Telephony.Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related")
                        put(Telephony.Mms.MMS_VERSION, 18)
                        put(Telephony.Mms.READ, 1)
                        put(Telephony.Mms.SEEN, 1)
                        put(Telephony.Mms.SUBJECT, "${PREFIX}MmsSubj_$i")
                        if (Build.VERSION.SDK_INT >= 37) put("restricted", 0)
                    }
                    val pduUri = context.contentResolver.insert(Telephony.Mms.CONTENT_URI, pduValues)!!
                    val mmsId = ContentUris.parseId(pduUri)

                    val addrUri = Uri.parse("content://mms/$mmsId/addr")
                    for ((addrIdx, addr) in recipients.withIndex()) {
                        val av = ContentValues().apply {
                            put(Telephony.Mms.Addr.ADDRESS, addr)
                            put(Telephony.Mms.Addr.TYPE, if (addrIdx == 0) 137 else 151)
                            put(Telephony.Mms.Addr.CHARSET, 106)
                        }
                        context.contentResolver.insert(addrUri, av)
                    }
                    // Extra third address (CC)
                    context.contentResolver.insert(
                        addrUri,
                        ContentValues().apply {
                            put(Telephony.Mms.Addr.ADDRESS, "+15552009999")
                            put(Telephony.Mms.Addr.TYPE, 130)
                            put(Telephony.Mms.Addr.CHARSET, 106)
                        }
                    )

                    val partUri = Uri.parse("content://mms/$mmsId/part")
                    context.contentResolver.insert(
                        partUri,
                        ContentValues().apply {
                            put(Telephony.Mms.Part.SEQ, 0)
                            put(Telephony.Mms.Part.CONTENT_TYPE, "text/plain")
                            put(Telephony.Mms.Part.TEXT, "${PREFIX}MmsText_$i")
                        }
                    )
                    Thread.sleep(2)
                    val binPartUri = context.contentResolver.insert(
                        partUri,
                        ContentValues().apply {
                            put(Telephony.Mms.Part.SEQ, 1)
                            put(Telephony.Mms.Part.CONTENT_TYPE, "image/jpeg")
                            put(Telephony.Mms.Part.NAME, "img_$i.jpg")
                        }
                    )!!
                    context.contentResolver.openOutputStream(binPartUri)!!.use { out ->
                        out.write(mmsJpegs[conv])
                    }
                }
            }

            // 3a. Export (300 SMS + 30 MMS)
            val exportDir = File(workDir, "export")
            lateinit var exportRes: io.github.hddq.restoid.data.ExportedMessagesResult
            val exportMs = measureTimeMillis {
                exportRes = repo.exportMessages(exportDir, includeMms = true)
            }
            assertEquals(300, exportRes.smsCount)
            assertEquals(30, exportRes.mmsCount)
            record("messages_export_sms_mms", exportMs, "sms=300 mms=30")

            // 3b. Clear & Fresh Restore
            clearAllMessages()
            lateinit var restoreRes: io.github.hddq.restoid.data.ImportedMessagesResult
            val restoreMs = measureTimeMillis {
                restoreRes = repo.importMessages(exportDir, includeMms = true)
            }
            assertEquals(330, restoreRes.restoredCount)
            assertEquals(0, restoreRes.skippedCount)
            assertEquals(0, restoreRes.failedCount)
            record("messages_restore_fresh", restoreMs, "restored=330 skipped=0 failed=0")

            // 3c. Re-Restore (Dedup)
            lateinit var reRestoreRes: io.github.hddq.restoid.data.ImportedMessagesResult
            val reRestoreMs = measureTimeMillis {
                reRestoreRes = repo.importMessages(exportDir, includeMms = true)
            }
            assertEquals(0, reRestoreRes.restoredCount)
            assertEquals(330, reRestoreRes.skippedCount)
            assertEquals(0, reRestoreRes.failedCount)
            record("messages_rerestore_dedup", reRestoreMs, "restored=0 skipped=330 failed=0")

            // 3d. Re-export parity check
            val verifyDir = File(workDir, "verify_export")
            val verifyExport = repo.exportMessages(verifyDir, includeMms = true)
            assertEquals(300, verifyExport.smsCount)
            assertEquals(30, verifyExport.mmsCount)
            val origArchive = PrettyLenientJson.decodeFromString<MessagesBackupArchive>(
                File(exportDir, MessagesBackupRepository.MESSAGES_FILE_NAME).readText()
            )
            val reArchive = PrettyLenientJson.decodeFromString<MessagesBackupArchive>(
                File(verifyDir, MessagesBackupRepository.MESSAGES_FILE_NAME).readText()
            )
            assertEquals(origArchive.sms.size, reArchive.sms.size)
            assertEquals(origArchive.mms.size, reArchive.mms.size)
            assertEquals(
                origArchive.mms.map { it.parts.mapNotNull { p -> p.sha256 }.sorted() }.sortedBy { it.joinToString() },
                reArchive.mms.map { it.parts.mapNotNull { p -> p.sha256 }.sorted() }.sortedBy { it.joinToString() }
            )
            assertEquals(
                origArchive.mms.map { it.addresses.size }.sorted(),
                reArchive.mms.map { it.addresses.size }.sorted()
            )
        } finally {
            clearAllMessages()
        }
    }

    private fun clearAllMessages() {
        runShell("cmd appops set --user 0 ${context.packageName} WRITE_SMS allow")
        try {
            context.contentResolver.delete(Telephony.Sms.CONTENT_URI, "${Telephony.Sms.BODY} LIKE ?", arrayOf("${PREFIX}%"))
            context.contentResolver.delete(Telephony.Mms.CONTENT_URI, "${Telephony.Mms.SUBJECT} LIKE ?", arrayOf("${PREFIX}%"))
        } finally {
            runShell("cmd appops set --user 0 ${context.packageName} WRITE_SMS default")
        }
    }

    // ── 4. Call Logs ──────────────────────────────────────────────────────────

    private suspend fun benchmarkCallLogs(workDir: File) {
        val repo = CallLogsBackupRepository(context)
        val baseTimeMs = 1_750_200_000_000L
        val phoneNumbers = (0 until 15).map { i ->
            if (i % 2 == 0) "+1555300%04d".format(i) else "555-300-%04d".format(i)
        }

        cleanupCallLogs()
        try {
            val ops = ArrayList<ContentProviderOperation>()
            for (i in 0 until 300) {
                ops.add(
                    ContentProviderOperation.newInsert(CallLog.Calls.CONTENT_URI)
                        .withValue(CallLog.Calls.NUMBER, phoneNumbers[i % phoneNumbers.size])
                        .withValue(CallLog.Calls.TYPE, (i % 3) + 1)
                        .withValue(CallLog.Calls.DATE, baseTimeMs + i * 60_000L)
                        .withValue(CallLog.Calls.DURATION, (i % 120).toLong())
                        .withValue(CallLog.Calls.CACHED_NAME, "${PREFIX}Caller_${i % 15}")
                        .withValue(CallLog.Calls.COUNTRY_ISO, "US")
                        .withValue(CallLog.Calls.POST_DIAL_DIGITS, ";${i % 10}")
                        .build()
                )
                if (ops.size >= 100) {
                    context.contentResolver.applyBatch(CallLog.AUTHORITY, ops)
                    ops.clear()
                }
            }
            if (ops.isNotEmpty()) {
                context.contentResolver.applyBatch(CallLog.AUTHORITY, ops)
            }

            // 4a. Export (300 call logs)
            val exportDir = File(workDir, "export")
            lateinit var exportRes: io.github.hddq.restoid.data.ExportedCallLogsResult
            val exportMs = measureTimeMillis {
                exportRes = repo.exportCallLogs(exportDir)
            }
            assertEquals(300, exportRes.callLogCount)
            record("calllogs_export", exportMs, "calls=300")

            // 4b. Clear & Fresh Restore
            cleanupCallLogs()
            lateinit var restoreRes: io.github.hddq.restoid.data.ImportedCallLogsResult
            val restoreMs = measureTimeMillis {
                restoreRes = repo.importCallLogs(exportDir)
            }
            assertEquals(300, restoreRes.restoredCount)
            assertEquals(0, restoreRes.skippedCount)
            assertEquals(0, restoreRes.failedCount)
            record("calllogs_restore_fresh", restoreMs, "restored=300 skipped=0 failed=0")

            // 4c. Re-Restore (Dedup)
            lateinit var reRestoreRes: io.github.hddq.restoid.data.ImportedCallLogsResult
            val reRestoreMs = measureTimeMillis {
                reRestoreRes = repo.importCallLogs(exportDir)
            }
            assertEquals(0, reRestoreRes.restoredCount)
            assertEquals(300, reRestoreRes.skippedCount)
            assertEquals(0, reRestoreRes.failedCount)
            record("calllogs_rerestore_dedup", reRestoreMs, "restored=0 skipped=300 failed=0")

            // 4d. Parity check
            val verifyDir = File(workDir, "verify_export")
            val verifyExport = repo.exportCallLogs(verifyDir)
            assertEquals(300, verifyExport.callLogCount)
            val origArchive = PrettyLenientJson.decodeFromString<CallLogsBackupArchive>(
                File(exportDir, CallLogsBackupRepository.CALL_LOGS_FILE_NAME).readText()
            )
            val reArchive = PrettyLenientJson.decodeFromString<CallLogsBackupArchive>(
                File(verifyDir, CallLogsBackupRepository.CALL_LOGS_FILE_NAME).readText()
            )
            assertEquals(origArchive.calls.map { Triple(it.date, it.type, it.duration) }.sortedBy { it.first },
                reArchive.calls.map { Triple(it.date, it.type, it.duration) }.sortedBy { it.first })
        } finally {
            cleanupCallLogs()
        }
    }

    private fun cleanupCallLogs() {
        context.contentResolver.delete(
            CallLog.Calls.CONTENT_URI,
            "${CallLog.Calls.CACHED_NAME} LIKE ?",
            arrayOf("${PREFIX}%")
        )
    }

    // ── 5. Health Connect Staging ZIP ─────────────────────────────────────────

    private fun benchmarkHealthConnectZip(workDir: File) {
        workDir.mkdirs()
        val dbFile = File(workDir, HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME)
        val zipFile = File(workDir, "staging_import.zip")
        val extractedFile = File(workDir, "extracted.db")

        // Create 16 MiB synthetic SQLite-like DB payload (compressible structured pages + varied timestamps/values)
        val rng = Random(42L)
        val page = ByteArray(4096)
        dbFile.outputStream().buffered().use { out ->
            repeat(4096) { pageIdx ->
                val header = "SQLite3_page_${pageIdx}_steps_record_table_io.github.hddq.restoid ".toByteArray()
                var pos = 0
                while (pos < page.size) {
                    val take = minOf(header.size, page.size - pos)
                    System.arraycopy(header, 0, page, pos, take)
                    pos += take
                    if (pos + 16 <= page.size) {
                        for (j in 0 until 16) page[pos + j] = rng.nextInt(256).toByte()
                        pos += 16
                    }
                }
                out.write(page)
            }
        }
        val origSha = sha256File(dbFile)

        // Warmup + measured run (3 iterations averaged or single clean run)
        val zipMs = measureTimeMillis {
            assertTrue(
                HealthConnectBackupRepository.zipSingleEntry(
                    sourceFile = dbFile,
                    entryName = HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME,
                    destZip = zipFile
                )
            )
        }
        val extractMs = measureTimeMillis {
            assertTrue(
                HealthConnectBackupRepository.extractSingleZipEntry(
                    zipFile = zipFile,
                    targetEntryName = HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME,
                    destFile = extractedFile
                )
            )
        }
        assertEquals(origSha, sha256File(extractedFile))
        record("health_connect_stage_zip", zipMs, "dbBytes=${dbFile.length()} zipBytes=${zipFile.length()} extractMs=$extractMs")
    }

    private fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { inp ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = inp.read(buf)
                if (r <= 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun makeJpegBytes(w: Int, h: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun makeHighResJpegBytes(w: Int, h: Int): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rng = Random(1234L)
        val pixels = IntArray(w * h) { Color.rgb(rng.nextInt(256), rng.nextInt(256), rng.nextInt(256)) }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 98, out)
        bmp.recycle()
        return out.toByteArray()
    }

    companion object {
        private const val ARG_BENCHMARKS = "benchmarks"
        private const val TAG = "RestoidPerfBench"
        private const val PREFIX = "RESTOID_PERF_BENCH_"
    }
}
