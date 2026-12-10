package io.github.hddq.restoid.ui.home

import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.model.BackupTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTagFilteringTest {

    private fun snapshot(id: String, tags: List<String>): SnapshotWithMetadata {
        return SnapshotWithMetadata(
            snapshotInfo = SnapshotInfo(
                id = id,
                time = "2026-01-01T00:00:00Z",
                paths = emptyList(),
                tags = tags
            ),
            metadata = null
        )
    }

    @Test
    fun extractAvailableFilterTags_excludesReservedDeduplicatesSortsCaseInsensitivelyAndIncludesExternal() {
        val snapshots = listOf(
            snapshot("s1", listOf("restoid", "backup", "metadata", "Work", "daily")),
            snapshot("s2", listOf("restoid", "backup", "daily", "alpha", "untracked-cli")),
            snapshot("s3", listOf("RESTOID", "BACKUP", "  beta  "))
        )

        val result = extractAvailableFilterTags(snapshots)

        assertEquals(listOf("alpha", "beta", "daily", "untracked-cli", "Work"), result)
    }

    @Test
    fun filterSnapshotsByTags_emptySelectionReturnsAll() {
        val snapshots = listOf(
            snapshot("s1", listOf("restoid", "backup", "daily")),
            snapshot("s2", listOf("restoid", "backup"))
        )

        val result = filterSnapshotsByTags(snapshots, emptySet())

        assertEquals(listOf("s1", "s2"), result.map { it.snapshotInfo.id })
    }

    @Test
    fun filterSnapshotsByTags_singleTagFiltersMatchingSnapshots() {
        val snapshots = listOf(
            snapshot("s1", listOf("restoid", "backup", "daily")),
            snapshot("s2", listOf("restoid", "backup", "weekly")),
            snapshot("s3", listOf("restoid", "backup", "daily", "work"))
        )

        val result = filterSnapshotsByTags(snapshots, setOf("daily"))

        assertEquals(listOf("s1", "s3"), result.map { it.snapshotInfo.id })
    }

    @Test
    fun filterSnapshotsByTags_multipleTagsUsesAndSemantics() {
        val snapshots = listOf(
            snapshot("s1", listOf("restoid", "backup", "daily")),
            snapshot("s2", listOf("restoid", "backup", "work")),
            snapshot("s3", listOf("restoid", "backup", "daily", "work")),
            snapshot("s4", listOf("restoid", "backup", "daily", "work", "extra"))
        )

        val result = filterSnapshotsByTags(snapshots, setOf("daily", "work"))

        assertEquals(listOf("s3", "s4"), result.map { it.snapshotInfo.id })
    }

    @Test
    fun filterSnapshotsByTags_nonMatchingCombinationReturnsEmpty() {
        val snapshots = listOf(
            snapshot("s1", listOf("restoid", "backup", "daily")),
            snapshot("s2", listOf("restoid", "backup", "work"))
        )

        val result = filterSnapshotsByTags(snapshots, setOf("daily", "work"))

        assertEquals(emptyList<SnapshotWithMetadata>(), result)
    }

    @Test
    fun buildBulkTagDraft_classifiesSelectedPartialAndUnselectedIncludingOrphans() {
        val snaps = listOf(
            SnapshotInfo("s1", "2026-01-01T00:00:00Z", emptyList(), listOf("restoid", "backup", "common", "partial", "orphan")),
            SnapshotInfo("s2", "2026-01-02T00:00:00Z", emptyList(), listOf("restoid", "backup", "common"))
        )
        val available = listOf(
            BackupTag("common", 0xFF000000.toInt()),
            BackupTag("partial", 0xFF111111.toInt()),
            BackupTag("unused", 0xFF222222.toInt())
        )

        val draft = buildBulkTagDraft(snaps, available)

        assertEquals(listOf("common"), draft.selectedTags)
        assertEquals(setOf("partial", "orphan"), draft.partialTags)
        assertEquals(1, draft.partialCountFor("partial"))
        assertEquals(1, draft.partialCountFor("orphan"))
        assertNull(draft.partialCountFor("common"))
        assertNull(draft.partialCountFor("unused"))
        assertFalse(draft.hasChanges)
        assertEquals(emptyList<String>() to emptyList<String>(), draft.computeDelta())
    }

    @Test
    fun bulkTagDraft_partialCyclesSelectedUnselectedPartialAndComputesDelta() {
        val snaps = listOf(
            SnapshotInfo("s1", "2026-01-01T00:00:00Z", emptyList(), listOf("restoid", "backup", "common", "partial")),
            SnapshotInfo("s2", "2026-01-02T00:00:00Z", emptyList(), listOf("restoid", "backup", "common"))
        )
        val available = listOf(
            BackupTag("common", 0xFF000000.toInt()),
            BackupTag("partial", 0xFF111111.toInt()),
            BackupTag("unused", 0xFF222222.toInt())
        )

        val initial = buildBulkTagDraft(snaps, available)

        val step1 = initial.toggle("partial")
        assertEquals(listOf("common", "partial"), step1.selectedTags)
        assertEquals(emptySet<String>(), step1.partialTags)
        assertEquals(listOf("partial") to emptyList<String>(), step1.computeDelta())
        assertTrue(step1.hasChanges)

        val step2 = step1.toggle("partial")
        assertEquals(listOf("common"), step2.selectedTags)
        assertEquals(emptySet<String>(), step2.partialTags)
        assertEquals(emptyList<String>() to listOf("partial"), step2.computeDelta())
        assertTrue(step2.hasChanges)

        val step3 = step2.toggle("partial")
        assertEquals(listOf("common"), step3.selectedTags)
        assertEquals(setOf("partial"), step3.partialTags)
        assertEquals(emptyList<String>() to emptyList<String>(), step3.computeDelta())
        assertFalse(step3.hasChanges)
    }

    @Test
    fun bulkTagDraft_singleSnapshotBehavesAsTwoStateAndSupportsCreateAndDelete() {
        val snaps = listOf(
            SnapshotInfo("s1", "2026-01-01T00:00:00Z", emptyList(), listOf("restoid", "backup", "daily"))
        )
        val available = listOf(
            BackupTag("daily", 0xFF000000.toInt()),
            BackupTag("work", 0xFF111111.toInt())
        )

        val draft = buildBulkTagDraft(snaps, available)
            .toggle("daily")
            .toggle("work")
            .withCreatedTag("fresh")

        assertEquals(listOf("work", "fresh"), draft.selectedTags)
        assertEquals(emptySet<String>(), draft.partialTags)
        assertEquals(listOf("work", "fresh") to listOf("daily"), draft.computeDelta())

        val afterDelete = draft.withDeletedTag("daily", removedFromSnapshots = true)
        assertEquals(listOf("work", "fresh") to emptyList<String>(), afterDelete.computeDelta())
        assertFalse("daily" in afterDelete.allTagNames)
    }

    @Test
    fun bulkTagDraft_allTagNamesRetainsUnselectedOrphanForThirdTapCycle() {
        val snaps = listOf(
            SnapshotInfo("s1", "2026-01-01T00:00:00Z", emptyList(), listOf("restoid", "backup", "orphan")),
            SnapshotInfo("s2", "2026-01-02T00:00:00Z", emptyList(), listOf("restoid", "backup"))
        )

        val unselected = buildBulkTagDraft(snaps, emptyList())
            .toggle("orphan") // PARTIAL -> SELECTED
            .toggle("orphan") // SELECTED -> UNSELECTED

        assertTrue("orphan" in unselected.allTagNames)
        assertEquals(emptyList<String>(), unselected.selectedTags)
        assertEquals(emptySet<String>(), unselected.partialTags)
        assertEquals(emptyList<String>() to listOf("orphan"), unselected.computeDelta())

        val restored = unselected.toggle("orphan") // UNSELECTED -> PARTIAL
        assertEquals(setOf("orphan"), restored.partialTags)
        assertFalse(restored.hasChanges)
    }
}
