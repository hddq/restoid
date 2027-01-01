package io.github.hddq.restoid.data

import android.content.ContextWrapper
import io.github.hddq.restoid.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ResticRepositoryForgetCommandTest {

    private class FakeContext : ContextWrapper(null)

    private fun createRepository(): ResticRepository {
        val context = FakeContext()
        val binaryManager = ResticBinaryManager(
            context = context,
            nativeLibDirProvider = { File(".") },
            stringResolver = { "unknown" }
        )
        val executor = ResticExecutor(context = context, binaryManager = binaryManager)
        return ResticRepository(
            context = context,
            executor = executor,
            stringResolver = { resId ->
                when (resId) {
                    R.string.restic_failure_no_forget_policy -> "no_forget_policy"
                    R.string.restic_failure_no_forget_hosts -> "no_forget_hosts"
                    else -> "error_$resId"
                }
            }
        )
    }

    @Test
    fun buildForgetCommand_allHosts_omitsHostFlagsEvenIfListNonEmpty() {
        val repository = createRepository()

        val result = repository.buildForgetCommand(
            keepLast = 5,
            keepDaily = 7,
            keepWeekly = 4,
            keepMonthly = 6,
            forgetAllHosts = true,
            forgetHosts = listOf("Pixel-8")
        )

        assertTrue(result.isSuccess)
        assertEquals(
            "forget --keep-last 5 --keep-daily 7 --keep-weekly 4 --keep-monthly 6 --group-by host,tags --tag 'restoid,backup'",
            result.getOrNull()
        )
    }

    @Test
    fun buildForgetCommand_keepYearly_includesKeepYearlyFlag() {
        val repository = createRepository()

        val result = repository.buildForgetCommand(
            keepLast = 0,
            keepDaily = 0,
            keepWeekly = 0,
            keepMonthly = 0,
            keepYearly = 3,
            forgetAllHosts = true
        )

        assertTrue(result.isSuccess)
        assertEquals(
            "forget --keep-yearly 3 --group-by host,tags --tag 'restoid,backup'",
            result.getOrNull()
        )
    }

    @Test
    fun buildForgetCommand_selectedHosts_quotesAndDeduplicatesHosts() {
        val repository = createRepository()

        val result = repository.buildForgetCommand(
            keepLast = 3,
            keepDaily = 0,
            keepWeekly = 0,
            keepMonthly = 0,
            forgetAllHosts = false,
            forgetHosts = listOf("  Pixel 8  ", "", "Bob's Phone", "Pixel 8")
        )

        assertTrue(result.isSuccess)
        assertEquals(
            "forget --keep-last 3 --host 'Pixel 8' --host 'Bob'\"'\"'s Phone' --group-by host,tags --tag 'restoid,backup'",
            result.getOrNull()
        )
    }

    @Test
    fun buildForgetCommand_selectedTags_emitsCombinedOrTagListsAndSanitizes() {
        val repository = createRepository()

        val result = repository.buildForgetCommand(
            keepLast = 5,
            keepDaily = 0,
            keepWeekly = 0,
            keepMonthly = 0,
            forgetAllHosts = true,
            forgetHosts = emptyList(),
            forgetTags = listOf(" daily ", "restoid", "bad,tag", "daily", "Bob's Tag")
        )

        assertTrue(result.isSuccess)
        assertEquals(
            "forget --keep-last 5 --group-by host,tags --tag 'restoid,backup,daily' --tag 'restoid,backup,Bob'\"'\"'s Tag'",
            result.getOrNull()
        )
    }

    @Test
    fun buildForgetCommand_groupByHostOnly_emitsHostGrouping() {
        val repository = createRepository()

        val result = repository.buildForgetCommand(
            keepLast = 5,
            keepDaily = 0,
            keepWeekly = 0,
            keepMonthly = 0,
            forgetAllHosts = true,
            forgetTags = listOf("daily"),
            forgetGroupByHost = true,
            forgetGroupByTags = false
        )

        assertTrue(result.isSuccess)
        assertEquals(
            "forget --keep-last 5 --group-by host --tag 'restoid,backup,daily'",
            result.getOrNull()
        )
    }

    @Test
    fun buildForgetCommand_groupByTagsOnly_emitsTagsGrouping() {
        val repository = createRepository()

        val result = repository.buildForgetCommand(
            keepLast = 5,
            keepDaily = 0,
            keepWeekly = 0,
            keepMonthly = 0,
            forgetAllHosts = true,
            forgetGroupByHost = false,
            forgetGroupByTags = true
        )

        assertTrue(result.isSuccess)
        assertEquals(
            "forget --keep-last 5 --group-by tags --tag 'restoid,backup'",
            result.getOrNull()
        )
    }

    @Test
    fun buildForgetCommand_groupByNone_emitsEmptyGroupBy() {
        val repository = createRepository()

        val result = repository.buildForgetCommand(
            keepLast = 5,
            keepDaily = 0,
            keepWeekly = 0,
            keepMonthly = 0,
            forgetAllHosts = true,
            forgetGroupByHost = false,
            forgetGroupByTags = false
        )

        assertTrue(result.isSuccess)
        assertEquals(
            "forget --keep-last 5 --group-by '' --tag 'restoid,backup'",
            result.getOrNull()
        )
    }

    @Test
    fun buildForgetCommand_selectedHostsWithNoValidEntries_returnsFailure() {
        val repository = createRepository()

        val result = repository.buildForgetCommand(
            keepLast = 5,
            keepDaily = 0,
            keepWeekly = 0,
            keepMonthly = 0,
            forgetAllHosts = false,
            forgetHosts = listOf("", "   ")
        )

        assertTrue(result.isFailure)
        assertEquals("no_forget_hosts", result.exceptionOrNull()?.message)
    }

    @Test
    fun buildForgetCommand_noKeepPolicy_returnsFailure() {
        val repository = createRepository()

        val result = repository.buildForgetCommand(
            keepLast = 0,
            keepDaily = 0,
            keepWeekly = 0,
            keepMonthly = 0,
            forgetAllHosts = false,
            forgetHosts = listOf("Pixel-8")
        )

        assertTrue(result.isFailure)
        assertEquals("no_forget_policy", result.exceptionOrNull()?.message)
    }

    @Test
    fun buildForgetCommand_dryRunJsonNoLock_appendsExpectedFlags() {
        val repository = createRepository()

        val result = repository.buildForgetCommand(
            keepLast = 2,
            keepDaily = 0,
            keepWeekly = 0,
            keepMonthly = 0,
            forgetAllHosts = false,
            forgetHosts = listOf("Pixel-8"),
            forgetTags = listOf("daily"),
            dryRun = true,
            jsonOutput = true,
            noLock = true
        )

        assertTrue(result.isSuccess)
        assertEquals(
            "forget --keep-last 2 --host 'Pixel-8' --group-by host,tags --tag 'restoid,backup,daily' --dry-run --json --no-lock",
            result.getOrNull()
        )
    }

    @Test
    fun parseForgetDryRunJson_parsesGroupsKeepRemoveAndReasons() {
        val repository = createRepository()
        val sampleJson = """
            [
              {
                "host": "Pixel-8",
                "tags": ["restoid", "backup", "daily"],
                "keep": [
                  {"id": "aaaa11112222", "short_id": "aaaa1111", "time": "2026-11-26T10:00:00Z", "hostname": "Pixel-8", "tags": ["restoid", "backup", "daily"]}
                ],
                "remove": [
                  {"id": "bbbb33334444", "short_id": "bbbb3333", "time": "2026-11-25T10:00:00Z", "hostname": "Pixel-8", "tags": ["restoid", "backup", "daily"]}
                ],
                "reasons": [
                  {"snapshot": {"id": "aaaa11112222", "short_id": "aaaa1111"}, "matches": ["last snapshot", "daily snapshot"]}
                ]
              }
            ]
        """.trimIndent()

        val parsed = repository.parseForgetDryRunJson(sampleJson)
        assertTrue(parsed.isSuccess)
        val result = parsed.getOrThrow()
        assertEquals(1, result.groups.size)
        assertEquals(1, result.totalKeep)
        assertEquals(1, result.totalRemove)
        assertEquals("Pixel-8", result.groups[0].host)
        assertEquals(listOf("last snapshot", "daily snapshot"), result.groups[0].keep[0].keepReasons)
        assertEquals("bbbb3333", result.groups[0].remove[0].shortId)
    }

    @Test
    fun parseForgetDryRunJson_emptyOutput_returnsEmptyGroups() {
        val repository = createRepository()
        val parsed = repository.parseForgetDryRunJson("   ")
        assertTrue(parsed.isSuccess)
        assertEquals(0, parsed.getOrThrow().groups.size)
    }

    @Test
    fun parseForgetDryRunJson_nonArrayJson_returnsFailure() {
        val repository = createRepository()
        val parsed = repository.parseForgetDryRunJson("""{"unexpected": true}""")
        assertTrue(parsed.isFailure)
    }

    @Test
    fun normalizeForgetSnapshotIds_trimsDropsBlankAndDeduplicatesPreservingOrder() {
        val normalized = normalizeForgetSnapshotIds(
            listOf("  abc12345  ", "", "   ", "def67890", "abc12345")
        )
        assertEquals(listOf("abc12345", "def67890"), normalized)
    }

    @Test
    fun buildForgetSnapshotsCommand_joinsAllIdsInSingleCommand() {
        val command = buildForgetSnapshotsCommand(listOf("aaa11111", "bbb22222", "ccc33333"))
        assertEquals("forget -- 'aaa11111' 'bbb22222' 'ccc33333'", command)
    }

    @Test
    fun buildForgetSnapshotsCommand_keepsShellMetacharactersLiteral() {
        val ids = listOf("aaa11111", "x'; echo pwned \$HOME `id` #")
        val args = buildForgetSnapshotsCommand(ids).removePrefix("forget -- ")
        val process = ProcessBuilder("/bin/sh", "-c", "printf '%s\\n' $args").start()
        val output = process.inputStream.bufferedReader().readLines()
        assertEquals(0, process.waitFor())
        assertEquals(ids, output)
    }

    @Test
    fun removeForgottenSnapshots_removesExactAndShortPrefixMatchesAndKeepsOthers() {
        val fullId1 = "a".repeat(64)
        val fullId2 = "b".repeat(64)
        val fullId3 = "c".repeat(64)
        val existing = listOf(
            SnapshotInfo(id = fullId1, time = "2026-01-01T00:00:00Z", paths = emptyList(), tags = emptyList()),
            SnapshotInfo(id = fullId2, time = "2026-01-02T00:00:00Z", paths = emptyList(), tags = emptyList()),
            SnapshotInfo(id = fullId3, time = "2026-01-03T00:00:00Z", paths = emptyList(), tags = emptyList())
        )

        val remaining = removeForgottenSnapshots(
            existing = existing,
            forgottenIds = listOf(fullId1, "bbbbbbbb")
        )

        assertEquals(listOf(fullId3), remaining.map { it.id })
    }

    @Test
    fun buildTagSnapshotCommand_emitsAddAndRemoveFlagsWithQuoting() {
        val command = buildTagSnapshotCommand(
            snapshotId = "abc12345",
            addTags = listOf("daily", "Bob's Tag", "daily"),
            removeTags = listOf("old", "")
        )
        assertEquals(
            "tag --add 'daily' --add 'Bob'\"'\"'s Tag' --remove 'old' -- 'abc12345'",
            command
        )
    }

    @Test
    fun buildTagSnapshotCommand_noChanges_returnsNull() {
        assertEquals(null, buildTagSnapshotCommand("abc12345", emptyList(), emptyList()))
        assertEquals(null, buildTagSnapshotCommand("   ", listOf("daily"), emptyList()))
    }

    @Test
    fun buildTagSnapshotsCommand_joinsMultipleIdsAndDeduplicates() {
        val command = buildTagSnapshotsCommand(
            snapshotIds = listOf("aaa11111", " bbb22222 ", "aaa11111", ""),
            addTags = listOf("daily"),
            removeTags = listOf("old")
        )
        assertEquals(
            "tag --add 'daily' --remove 'old' -- 'aaa11111' 'bbb22222'",
            command
        )
        assertEquals(null, buildTagSnapshotsCommand(emptyList(), listOf("daily"), emptyList()))
    }

    @Test
    fun buildRemoveTagsFromAllSnapshotsCommand_targetsAllMatchingSpellings() {
        assertEquals(
            "tag --remove 'Daily' --remove 'daily' --remove 'Bob'\"'\"'s Tag' --tag 'Daily' --tag 'daily' --tag 'Bob'\"'\"'s Tag'",
            buildRemoveTagsFromAllSnapshotsCommand(listOf(" Daily ", "daily", "Daily", "Bob's Tag", ""))
        )
        assertEquals(null, buildRemoveTagsFromAllSnapshotsCommand(listOf("   ", "")))
    }

    @Test
    fun matchRetaggedSnapshotIds_matchesByTreeTimeHostnameAndPaths() {
        val unchanged = SnapshotInfo(
            id = "1111",
            time = "2026-01-01T00:00:00Z",
            paths = listOf("/data/a"),
            tags = listOf("restoid", "backup"),
            hostname = "Pixel-8",
            tree = "tree-1"
        )
        val oldTagged = SnapshotInfo(
            id = "2222",
            time = "2026-01-02T00:00:00Z",
            paths = listOf("/data/b"),
            tags = listOf("restoid", "backup", "old"),
            hostname = "Pixel-8",
            tree = "tree-2"
        )
        val newTagged = oldTagged.copy(
            id = "3333",
            tags = listOf("restoid", "backup", "new")
        )

        val matches = matchRetaggedSnapshotIds(
            before = listOf(unchanged, oldTagged),
            after = listOf(unchanged, newTagged)
        )

        assertEquals(mapOf("2222" to "3333"), matches)
    }

    @Test
    fun buildForgetMetadataSnapshotsCommand_requiresBothTagsAndGroupsByHost() {
        val repository = createRepository()

        assertEquals(
            "forget --keep-last 5 --group-by host --tag 'restoid,metadata'",
            repository.buildForgetMetadataSnapshotsCommand()
        )
    }
}
