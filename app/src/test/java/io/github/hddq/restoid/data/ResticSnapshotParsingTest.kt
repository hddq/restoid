package io.github.hddq.restoid.data

import android.content.ContextWrapper
import io.github.hddq.restoid.model.RestoidMetadata
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ResticSnapshotParsingTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeContext : ContextWrapper(null)

    private fun createRepository(): ResticRepository {
        val context = FakeContext()
        val binaryManager = ResticBinaryManager(
            context = context,
            nativeLibDirProvider = { java.io.File(".") },
            stringResolver = { "unknown" }
        )
        val executor = ResticExecutor(context = context, binaryManager = binaryManager)
        return ResticRepository(context = context, executor = executor)
    }

    @Test
    fun parseSnapshotsJson_withHostname_populatesHostnameCorrectly() {
        val repository = createRepository()
        val jsonOutput = """
            [
              {
                "time": "2026-11-10T12:00:00.000000000Z",
                "parent": "12345678",
                "tree": "abcdef12",
                "paths": ["/data/app/org.fdroid.fdroid-1"],
                "hostname": "Pixel-8-Pro",
                "username": "root",
                "id": "a1b2c3d4e5f67890",
                "short_id": "a1b2c3d4"
              }
            ]
        """.trimIndent()

        val snapshots = repository.parseSnapshotsJson(jsonOutput)

        assertEquals(1, snapshots.size)
        val snapshot = snapshots.first()
        assertEquals("a1b2c3d4e5f67890", snapshot.id)
        assertEquals("2026-11-10T12:00:00.000000000Z", snapshot.time)
        assertEquals(listOf("/data/app/org.fdroid.fdroid-1"), snapshot.paths)
        assertEquals("Pixel-8-Pro", snapshot.hostname)
    }

    @Test
    fun parseSnapshotsJson_withoutHostname_defaultsToNull() {
        val repository = createRepository()
        val jsonOutput = """
            [
              {
                "time": "2026-10-01T08:30:00.000000000Z",
                "paths": ["/storage/emulated/0/DCIM"],
                "id": "fedcba9876543210"
              }
            ]
        """.trimIndent()

        val snapshots = repository.parseSnapshotsJson(jsonOutput)

        assertEquals(1, snapshots.size)
        val snapshot = snapshots.first()
        assertEquals("fedcba9876543210", snapshot.id)
        assertNull(snapshot.hostname)
    }

    @Test
    fun snapshotInfo_constructorDefaultHostname_isNull() {
        val snapshot = SnapshotInfo(
            id = "test_id",
            time = "test_time",
            paths = emptyList(),
            tags = emptyList()
        )
        assertNull(snapshot.hostname)
    }

    @Test
    fun parseSnapshotsJson_withQuotesAndBackslashesInHostname_decodesAccurately() {
        val repository = createRepository()
        val jsonOutput = """
            [
              {
                "id": "12345678abcdef",
                "time": "2026-11-10T12:00:00Z",
                "paths": ["/data"],
                "hostname": "My \"Pixel\" with \\backslash"
              }
            ]
        """.trimIndent()

        val snapshots = repository.parseSnapshotsJson(jsonOutput)

        assertEquals(1, snapshots.size)
        assertEquals("My \"Pixel\" with \\backslash", snapshots.first().hostname)
    }

    @Test
    fun parseSnapshotObject_withEscapedQuotesAndBackslashes_decodesAccurately() {
        val repository = createRepository()
        val jsonObj = """{"id":"abc123","time":"2026-11-10T12:00:00Z","hostname":"Device with \"quotes\" and \\slash and \u0041"}"""

        val snapshot = repository.parseSnapshotObject(jsonObj)

        assertNotNull(snapshot)
        assertEquals("Device with \"quotes\" and \\slash and A", snapshot?.hostname)
    }

    @Test
    fun parseSnapshotsJson_ndjsonWithEscapes_decodesAccurately() {
        val repository = createRepository()
        val ndjsonOutput = """
            {"id":"snap1","time":"2026-11-10T10:00:00Z","hostname":"Host \"One\""}
            {"id":"snap2","time":"2026-11-10T11:00:00Z","hostname":"Host\\Two"}
        """.trimIndent()

        val snapshots = repository.parseSnapshotsJson(ndjsonOutput)

        assertEquals(2, snapshots.size)
        assertEquals("Host \"One\"", snapshots[0].hostname)
        assertEquals("Host\\Two", snapshots[1].hostname)
    }

    @Test
    fun parseSnapshotsJson_brokenArrayTail_returnsEmptyList() {
        val repository = createRepository()

        val snapshots = repository.parseSnapshotsJson(
            """[{"id":"snap1","time":"2026-11-10T10:00:00Z"},{"id":"snap2","time":"""
        )

        assertTrue(snapshots.isEmpty())
    }

    @Test
    fun parseSnapshotsJsonStrict_rejectsMalformedAndIncompleteOutput() {
        val repository = createRepository()

        assertTrue(repository.parseSnapshotsJsonStrict("").isFailure)
        assertTrue(repository.parseSnapshotsJsonStrict("Fatal: unable to open repo").isFailure)
        assertTrue(repository.parseSnapshotsJsonStrict("""[{"id":"a1b2c3d4"""").isFailure)
        assertTrue(repository.parseSnapshotsJsonStrict("""[{"time":"2026-11-10T12:00:00Z"}]""").isFailure)
        assertTrue(
            repository.parseSnapshotsJsonStrict(
                """[{"id":"a1b2c3d4"},{"time":"2026-11-10T12:00:00Z"}]"""
            ).isFailure
        )
    }

    @Test
    fun parseSnapshotsJsonStrict_acceptsValidEmptyArray() {
        val repository = createRepository()

        val result = repository.parseSnapshotsJsonStrict("[]")

        assertTrue(result.isSuccess)
        assertEquals(emptyList<SnapshotInfo>(), result.getOrNull())
    }

    @Test
    fun parseSnapshotsJsonStrict_malformedOutputPreventsMetadataDeletionWhileEmptyArrayAllowsIt() = runTest {
        val repository = createRepository()
        val metadataRoot = tempFolder.newFolder("metadata")
        val metadataRepository = MetadataRepository(metadataRoot)
        val repoId = "6102bcf8"
        val snapshotId = "6fb005a58bd12d7c92ffa63efc0d0747c3db013820203aa6480a23dc11111111"
        val sampleMetadata = RestoidMetadata(apps = emptyMap(), customDirectories = emptyMap())
        metadataRepository.saveMetadataForSnapshot(repoId, snapshotId, sampleMetadata)
        val metadataFile = File(File(metadataRoot, repoId), "$snapshotId.json")
        assertTrue(metadataFile.exists())

        // Malformed output must fail strict parsing and skip cleanup.
        val malformedIds = repository.parseSnapshotsJsonStrict("""[{"id":"$snapshotId"""").getOrNull()?.map { it.id }?.toSet()
        assertNull(malformedIds)
        assertTrue(metadataFile.exists())

        // Valid empty array "[]" succeeds and allows cleanup.
        val emptyIds = repository.parseSnapshotsJsonStrict("[]").getOrNull()?.map { it.id }?.toSet()
        assertNotNull(emptyIds)
        metadataRepository.pruneOrphanedMetadata(repoId, emptyIds!!)
        assertFalse(metadataFile.exists())
    }

    @Test
    fun extractJsonStringField_handlesEscapedQuotesBackslashesUnicodeAndNestedObjects() {
        val withEscapes = """{"name":"a\"b","type":"file","path":"/storage/emulated/0/My \"Photos\"\\dir\u0041/pic.jpg","size":42}"""
        assertEquals(
            """/storage/emulated/0/My "Photos"\dirA/pic.jpg""",
            extractJsonStringField(withEscapes, "path")
        )

        val trailingBackslash = """{"path":"C:\\"}"""
        assertEquals("""C:\""", extractJsonStringField(trailingBackslash, "path"))

        val nestedIgnored = """{"nested":{"path":"/wrong"},"arr":[{"path":"/also-wrong"}],"path":"/right"}"""
        assertEquals("/right", extractJsonStringField(nestedIgnored, "path"))

        val snapshotHeader = """{"message_type":"snapshot","paths":["/data/user/0"],"id":"abc123"}"""
        assertNull(extractJsonStringField(snapshotHeader, "path"))
        assertNull(extractJsonStringField("""{"path":null}""", "path"))
        assertNull(extractJsonStringField("not json at all", "path"))
    }

    @Test
    fun parseResticLsFileEntry_parsesFilesSkipsNonFilesAndHandlesFieldOrders() {
        val fileLine = """{"name":"base.apk","type":"file","path":"/restoid-apks/com.example/base.apk","uid":1000,"size":1048576,"mtime":"2026-04-01T00:00:00Z"}"""
        assertEquals(
            ResticLsFileEntry(path = "/restoid-apks/com.example/base.apk", size = 1048576L),
            parseResticLsFileEntry(fileLine)
        )

        val dirLine = """{"name":"com.example","type":"dir","path":"/data/user/0/com.example","size":0}"""
        assertNull(parseResticLsFileEntry(dirLine))

        val snapshotLine = """{"message_type":"snapshot","struct_type":"snapshot","paths":["/data"],"id":"abc"}"""
        assertNull(parseResticLsFileEntry(snapshotLine))

        val restoidJsonWithoutSize = """{"type":"file","path":"/tmp/staging/restoid.json"}"""
        assertEquals(
            ResticLsFileEntry(path = "/tmp/staging/restoid.json", size = 0L),
            parseResticLsFileEntry(restoidJsonWithoutSize)
        )

        val reversedOrderWithEscapes = """{"size":999,"extra":{"type":"dir","size":1},"path":"/data/My \"File\".txt","type":"file"}"""
        assertEquals(
            ResticLsFileEntry(path = """/data/My "File".txt""", size = 999L),
            parseResticLsFileEntry(reversedOrderWithEscapes)
        )
    }

    @Test
    fun buildLsCommand_respectsNoLockFlagAndQuotesSnapshotId() {
        assertEquals("ls --json --no-lock -- 'abc123'", buildLsCommand("abc123", noLock = true))
        assertEquals("ls --json -- 'abc123'", buildLsCommand("abc123", noLock = false))
    }

    @Test
    fun buildDumpCommand_endsOptionsBeforeArgumentsAndRejectsRelativePaths() {
        assertEquals(
            "dump --no-lock -- 'abc123' '/data/staging/identity'",
            buildDumpCommand("abc123", "/data/staging/identity", noLock = true)
        )
        assertEquals("dump -- 'abc123' '/a b'", buildDumpCommand("abc123", "/a b", noLock = false))
        assertNull(buildDumpCommand("abc123", "--password-command=x", noLock = true))
        assertNull(buildDumpCommand("abc123", "data/staging/identity", noLock = true))
        assertEquals(
            "dump --no-lock --target '/cache/p.txt' -- 'abc123' '/a b'",
            buildDumpCommand("abc123", "/a b", noLock = true, target = "/cache/p.txt")
        )
    }

    @Test
    fun buildLsCommand_quotesDirectoryAfterSnapshotId() {
        assertEquals("ls --json --no-lock -- 'abc123' '/data/my dir'", buildLsCommand("abc123", noLock = true, dir = "/data/my dir"))
    }

    @Test
    fun parseLsDirectoryJson_keepsDirectChildrenFoldersFirst() {
        val output = """
            {"time":"2024-01-01T00:00:00Z","tree":"t","paths":["/data"],"id":"abc","message_type":"snapshot","struct_type":"snapshot"}
            {"name":"data","type":"dir","path":"/data","mtime":"2024-01-01T00:00:00Z","message_type":"node","struct_type":"node"}
            {"name":"b.txt","type":"file","path":"/data/b.txt","size":12,"mtime":"2024-01-02T00:00:00Z","message_type":"node","struct_type":"node"}
            {"name":"Apps","type":"dir","path":"/data/Apps","mtime":"2024-01-03T00:00:00Z","message_type":"node","struct_type":"node"}
            {"name":"a.txt","type":"file","path":"/data/a.txt","size":3,"mtime":"2024-01-04T00:00:00Z","message_type":"node","struct_type":"node"}
        """.trimIndent()

        val nodes = parseLsDirectoryJson(output, "/data")

        assertEquals(listOf("/data/Apps", "/data/a.txt", "/data/b.txt"), nodes.map { it.path })
        assertEquals(12L, nodes.last().size)
        assertEquals(listOf("/data"), parseLsDirectoryJson(output, "/").map { it.path })
    }

    @Test
    fun shouldForgetMetadataSnapshots_skipsWhenPostBackupCountWithinKeepLimit() {
        fun metaSnap(id: String, host: String) = SnapshotInfo(
            id = id,
            time = "2026-04-01T00:00:00Z",
            paths = listOf("repo"),
            tags = listOf("restoid", "metadata"),
            hostname = host
        )
        fun backupSnap(id: String, host: String) = SnapshotInfo(
            id = id,
            time = "2026-04-01T00:00:00Z",
            paths = listOf("/data"),
            tags = listOf("restoid", "backup"),
            hostname = host
        )

        // Null snapshots -> fall back to running forget.
        assertTrue(shouldForgetMetadataSnapshots(null, "Pixel-9"))

        // 4 existing metadata snapshots + 1 new = 5 <= 5 -> skip forget (backup snapshots ignored).
        val fourExisting = (1..4).map { metaSnap("m$it", "Pixel-9") } +
            (1..10).map { backupSnap("b$it", "Pixel-9") }
        assertFalse(shouldForgetMetadataSnapshots(fourExisting, "Pixel-9"))

        // 5 existing metadata snapshots + 1 new = 6 > 5 -> must forget.
        val fiveExisting = (1..5).map { metaSnap("m$it", "Pixel-9") }
        assertTrue(shouldForgetMetadataSnapshots(fiveExisting, "Pixel-9"))

        // Multi-host: other host has 5 (<= 5), current host has 2 (+1 = 3 <= 5) -> skip.
        val multiHostWithinLimit = (1..5).map { metaSnap("o$it", "Tablet") } +
            (1..2).map { metaSnap("p$it", "Pixel-9") }
        assertFalse(shouldForgetMetadataSnapshots(multiHostWithinLimit, "Pixel-9"))

        // Multi-host: other host already has 6 (> 5) -> must forget.
        val multiHostOverLimit = (1..6).map { metaSnap("o$it", "Tablet") } +
            listOf(metaSnap("p1", "Pixel-9"))
        assertTrue(shouldForgetMetadataSnapshots(multiHostOverLimit, "Pixel-9"))
    }
}
