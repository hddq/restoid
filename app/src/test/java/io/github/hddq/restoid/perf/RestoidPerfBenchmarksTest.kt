package io.github.hddq.restoid.perf

import android.graphics.drawable.ColorDrawable
import io.github.hddq.restoid.data.HealthConnectBackupRepository
import io.github.hddq.restoid.data.LegacyScheduleMigration
import io.github.hddq.restoid.data.MetadataRepository
import io.github.hddq.restoid.data.PrivilegedBridgeImpl
import io.github.hddq.restoid.data.SsaidPatchTarget
import io.github.hddq.restoid.data.SsaidXmlCodec
import io.github.hddq.restoid.data.parseResticLsFileEntry
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackedUpCalendarEvent
import io.github.hddq.restoid.model.CalendarEventDedupIndex
import io.github.hddq.restoid.model.memoizeE164Formatter
import io.github.hddq.restoid.model.prepareDedup
import io.github.hddq.restoid.model.sha256Hex
import io.github.hddq.restoid.ui.shared.AppSortOrder
import io.github.hddq.restoid.ui.shared.TaskConfigEditorState
import io.github.hddq.restoid.ui.shared.hasTaskConfigChanges
import io.github.hddq.restoid.ui.shared.sortApps
import io.github.hddq.restoid.ui.shared.toggleBackupAppsSelectionInState
import io.github.hddq.restoid.ui.shell.ShellLineBuffer
import io.github.hddq.restoid.util.ApkSnapshotPaths
import io.github.hddq.restoid.work.indexSnapshotPaths
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.Random
import kotlin.system.measureNanoTime

/**
 * Opt-in JVM microbenchmark suite covering the core hot paths optimized across Restoid.
 *
 * Skipped during regular `./gradlew testStandardDebugUnitTest` and CI runs.
 * Run explicitly with:
 * ```
 * ./gradlew testStandardDebugUnitTest -Prestoid.benchmarks=true \
 *   --tests 'io.github.hddq.restoid.perf.RestoidPerfBenchmarksTest'
 * ```
 */
class RestoidPerfBenchmarksTest {

    @Before
    fun assumeBenchmarksEnabled() {
        assumeTrue(
            "Opt-in benchmark suite: pass -Prestoid.benchmarks=true (or -Drestoid.benchmarks=true)",
            System.getProperty("restoid.benchmarks").equals("true", ignoreCase = true)
        )
    }

    private fun measureBenchmark(
        name: String,
        details: String,
        warmup: Int = 3,
        iterations: Int = 11,
        block: () -> Unit
    ) {
        repeat(warmup) { block() }
        val samplesMs = DoubleArray(iterations) {
            measureNanoTime { block() } / 1_000_000.0
        }
        samplesMs.sort()
        val median = samplesMs[iterations / 2]
        val min = samplesMs.first()
        val max = samplesMs.last()
        println(
            String.format(
                Locale.US,
                "BENCH|%-38s|median=%8.3f ms|min=%8.3f ms|max=%8.3f ms|%s",
                name,
                median,
                min,
                max,
                details
            )
        )
    }

    @Test
    fun benchmark_restoreSnapshotIndexing() {
        val paths = ArrayList<String>(100_000)
        for (pkgIdx in 0 until 200) {
            val pkg = "com.example.app$pkgIdx"
            paths.add("/${ApkSnapshotPaths.STAGING_DIR_NAME}/${ApkSnapshotPaths.APKS_DIR_NAME}/$pkg/base.apk")
            paths.add("/data/user/0/$pkg")
            for (fileIdx in 0 until 248) {
                paths.add("/data/user/0/$pkg/files/chunk_$fileIdx.dat")
            }
            paths.add("/data/user_de/0/$pkg/shared_prefs/prefs.xml")
            for (fileIdx in 0 until 249) {
                paths.add("/storage/emulated/0/Android/data/$pkg/files/asset_$fileIdx.bin")
            }
        }

        var indexedCount = 0
        measureBenchmark(
            name = "restore_index_snapshot_paths",
            details = "paths=${paths.size} packages=200"
        ) {
            val index = indexSnapshotPaths(paths)
            indexedCount = index.stagedApkPackages.size
        }
        assertEquals(200, indexedCount)
    }

    @Test
    fun benchmark_resticLsZeroDomParser() {
        val lines = ArrayList<String>(50_000)
        for (i in 0 until 50_000) {
            val type = if (i % 10 == 0) "dir" else "file"
            lines.add(
                """{"name":"file_$i.dat","type":"$type","path":"/data/user/0/com.example.app${i % 100}/files/f_$i.dat","uid":10200,"gid":10200,"size":${(i + 1) * 512L},"mode":420,"mtime":"2026-01-01T00:00:00Z","struct_type":"node"}"""
            )
        }

        var fileCount = 0
        var totalSize = 0L
        measureBenchmark(
            name = "restic_ls_zero_dom_parse",
            details = "lines=${lines.size}"
        ) {
            var count = 0
            var size = 0L
            for (line in lines) {
                val entry = parseResticLsFileEntry(line) ?: continue
                count++
                size += entry.size
            }
            fileCount = count
            totalSize = size
        }
        assertEquals(45_000, fileCount)
        assertTrue(totalSize > 0L)
    }

    @Test
    fun benchmark_legacyScheduleMigrationFastPath() {
        val tempDir = Files.createTempDirectory("restoid-bench-sched").toFile()
        try {
            val schedulesJson = buildString {
                append('[')
                for (i in 0 until 200) {
                    if (i > 0) append(',')
                    append("""{"id":"sched-$i","name":"Nightly $i","presetId":"preset-$i","enabled":true,"intervalHours":24}""")
                }
                append(']')
            }
            File(tempDir, MetadataRepository.SCHEDULES_FILE_NAME).writeText(schedulesJson)
            val json = Json { ignoreUnknownKeys = true }

            var migrated = true
            measureBenchmark(
                name = "legacy_schedule_migration_fast_path",
                details = "modern_schedules=200"
            ) {
                migrated = LegacyScheduleMigration.migrateIfNeeded(tempDir, json) { _, _ -> }
            }
            assertFalse(migrated)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun benchmark_ssaidXmlCodec() {
        val xml = buildString {
            append("""<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>""")
            append("\n<settings version=\"-1\">\n")
            append("""  <setting id="0" name="userkey" value="0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF" package="android" defaultValue="0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF" defaultSysSet="true" tag="null" />""")
            append('\n')
            for (i in 1..400) {
                val uid = 10_000 + i
                val hex = String.format(Locale.US, "%016x", i.toLong())
                append("""  <setting id="$i" name="$uid" value="$hex" package="com.example.pkg$i" defaultValue="$hex" defaultSysSet="false" tag="null" />""")
                append('\n')
            }
            append("</settings>\n")
        }
        val installedUids = (1..400).associate { i -> "com.example.pkg$i" to (10_000 + i) }
        val patchTargets = (1..200).associate { i ->
            "com.example.pkg$i" to SsaidPatchTarget(
                uid = 10_000 + i,
                ssaid = String.format(Locale.US, "abcd%012x", i.toLong())
            )
        }

        var resolvedCount = 0
        measureBenchmark(
            name = "ssaid_resolve_package_ssaids",
            details = "entries=400"
        ) {
            resolvedCount = SsaidXmlCodec.resolvePackageSsaids(xml, installedUids).size
        }
        assertEquals(400, resolvedCount)

        var patchedLength = 0
        measureBenchmark(
            name = "ssaid_patch_xml",
            details = "entries=400 targets=200"
        ) {
            patchedLength = SsaidXmlCodec.patchSsaidXml(xml, patchTargets).length
        }
        assertTrue(patchedLength > 0)
    }

    @Test
    fun benchmark_privilegedBridgeBatchScriptAndParse() {
        val commands = List(500) { i ->
            listOf("cmd", "appops", "set", "--user", "0", "com.example.pkg$i", "MANAGE_EXTERNAL_STORAGE", "allow")
        }
        val sentinel = "__RESTOID_BENCH_SENTINEL__"

        var script = ""
        measureBenchmark(
            name = "privileged_bridge_build_batch_script",
            details = "commands=500"
        ) {
            script = PrivilegedBridgeImpl.buildBatchedShellScript(commands, sentinel)
        }
        assertTrue(script.isNotEmpty())

        val simulatedStdout = buildString {
            for (i in commands.indices) {
                append(sentinel).append(":BEGIN:").append(i).append('\n')
                append("ok\n\n")
                append(sentinel).append(":END:").append(i).append(":0\n")
            }
        }
        var parsedCount = 0
        measureBenchmark(
            name = "privileged_bridge_parse_batch_output",
            details = "commands=500"
        ) {
            parsedCount = PrivilegedBridgeImpl.parseBatchedShellOutput(simulatedStdout, commands.size, sentinel).size
        }
        assertEquals(500, parsedCount)
    }

    @Test
    fun benchmark_uiShellLineBuffer() {
        var finalSize = 0
        measureBenchmark(
            name = "ui_shell_line_buffer_10k",
            details = "lines=10000 maxLines=2000"
        ) {
            val buffer = ShellLineBuffer(maxLines = 2_000)
            for (i in 0 until 10_000) {
                buffer.append("restic progress line $i: backing up /data/user/0/com.example.app/file_$i")
                if (i % 500 == 0) {
                    buffer.snapshotIfDirty()
                }
            }
            finalSize = buffer.snapshot().size
        }
        assertEquals(2_000, finalSize)
    }

    @Test
    fun benchmark_uiAppSortingSelectionAndDiff() {
        val icon = ColorDrawable(0)
        val apps = List(400) { i ->
            AppInfo(
                name = "App ${(i * 37) % 400}",
                packageName = "com.example.app$i",
                versionName = "1.0.$i",
                versionCode = i.toLong(),
                icon = icon,
                apkPaths = listOf("/data/app/com.example.app$i/base.apk"),
                isSelected = i % 2 == 0,
                firstInstallTime = 1_700_000_000_000L + ((i * 997L) % 400) * 1000L
            )
        }

        var sortedSize = 0
        measureBenchmark(
            name = "ui_sort_apps_400",
            details = "apps=400 order=NAME_ASC"
        ) {
            sortedSize = sortApps(apps, AppSortOrder.NAME_ASCENDING).size
        }
        assertEquals(400, sortedSize)

        val initialState = TaskConfigEditorState(apps = apps)
        var toggledCount = 0
        measureBenchmark(
            name = "ui_select_all_apps_400",
            details = "apps=400"
        ) {
            val next = toggleBackupAppsSelectionInState(initialState)
            toggledCount = next.apps.count { it.isSelected }
        }
        assertEquals(400, toggledCount)

        val copyState = initialState.copy(apps = apps.toList())
        var changed = true
        measureBenchmark(
            name = "ui_has_task_config_changes_400",
            details = "apps=400 unchanged"
        ) {
            changed = hasTaskConfigChanges(copyState, initialState)
        }
        assertFalse(changed)
    }

    @Test
    fun benchmark_deviceDataDedupModels() {
        val baseTimeMs = 1_750_000_000_000L
        val events = List(1_000) { i ->
            BackedUpCalendarEvent(
                sourceEventId = i.toLong(),
                title = "Meeting $i",
                eventLocation = "Room ${i % 20}",
                dtStart = baseTimeMs + i * 3_600_000L,
                dtEnd = baseTimeMs + (i + 1) * 3_600_000L,
                eventTimezone = "America/New_York",
                uid2445 = "evt-$i@restoid.test"
            )
        }

        var matchedCount = 0
        measureBenchmark(
            name = "device_data_calendar_prepare_dedup",
            details = "events=1000"
        ) {
            val index = CalendarEventDedupIndex("America/New_York")
            var matches = 0
            for (event in events) {
                val prepared = event.prepareDedup(calendarTimezone = "America/New_York")
                index.register(event.sourceEventId!!, prepared)
                if (index.findDuplicateEventId(prepared) != null) matches++
            }
            matchedCount = matches
        }
        assertEquals(1_000, matchedCount)

        val rawNumbers = List(5_000) { i -> "+1 (555) 010-${String.format(Locale.US, "%04d", i % 250)}" }
        var underlyingCalls = 0
        var formattedCount = 0
        measureBenchmark(
            name = "device_data_memoize_e164",
            details = "lookups=5000 distinct=250"
        ) {
            underlyingCalls = 0
            val formatter = memoizeE164Formatter { raw, _ ->
                underlyingCalls++
                raw.filter { it.isDigit() || it == '+' }
            }
            var count = 0
            for (num in rawNumbers) {
                if (formatter(num, "US") != null) count++
            }
            formattedCount = count
        }
        assertEquals(5_000, formattedCount)
        assertEquals(250, underlyingCalls)

        val payloads = List(5_000) { i -> "mms-part-dedup-fingerprint-payload-$i" }
        var lastHash: String? = null
        measureBenchmark(
            name = "device_data_sha256_hex_threadlocal",
            details = "hashes=5000"
        ) {
            for (p in payloads) {
                lastHash = sha256Hex(p)
            }
        }
        assertNotNull(lastHash)
    }

    @Test
    fun benchmark_healthConnectStagingZip() {
        val tempDir = Files.createTempDirectory("restoid-bench-hc").toFile()
        try {
            val dbFile = File(tempDir, "health_connect.db")
            val zipFile = File(tempDir, "health_connect.zip")
            val data = ByteArray(4 * 1024 * 1024)
            Random(42L).nextBytes(data)
            dbFile.writeBytes(data)

            var zipSize = 0L
            measureBenchmark(
                name = "health_connect_staging_zip_4mib",
                details = "bytes=${data.size} level=NO_COMPRESSION"
            ) {
                HealthConnectBackupRepository.zipSingleEntry(dbFile, "health_connect.db", zipFile)
                zipSize = zipFile.length()
            }
            assertTrue(zipSize >= data.size.toLong())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
