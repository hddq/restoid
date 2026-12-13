package io.github.hddq.restoid.work

import io.github.hddq.restoid.data.SnapshotInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParentSnapshotSelectionTest {

    private fun snapshot(
        id: String,
        time: String,
        paths: List<String>,
        tags: List<String> = listOf("restoid", "backup"),
        hostname: String = "phone"
    ) = SnapshotInfo(id = id, time = time, paths = paths, tags = tags, hostname = hostname)

    @Test
    fun picksSnapshotWithMostSharedTargetsWhenATargetWasAdded() {
        val snapshots = listOf(
            snapshot("appsPreset", "2026-12-01T10:00:00Z", listOf("/a", "/b", "/c")),
            snapshot("dirsPreset", "2026-12-02T10:00:00Z", listOf("/x"))
        )

        assertEquals("appsPreset", selectParentSnapshot(snapshots, "phone", listOf("/a", "/b", "/c", "/new")))
    }

    @Test
    fun prefersNewestOnEqualOverlap() {
        val snapshots = listOf(
            snapshot("latest", "2026-12-01T10:00:00.5Z", listOf("/a", "/b")),
            snapshot("earlier", "2026-12-01T10:00:00.123456789Z", listOf("/a", "/b")),
            snapshot("earliest", "2026-12-01T11:00:00+02:00", listOf("/a", "/b"))
        )

        assertEquals("latest", selectParentSnapshot(snapshots, "phone", listOf("/a", "/b")))
    }

    @Test
    fun ignoresOtherHostsAndNonBackupSnapshots() {
        val snapshots = listOf(
            snapshot("otherHost", "2026-12-01T10:00:00Z", listOf("/a"), hostname = "tablet"),
            snapshot("metadata", "2026-12-01T10:00:00Z", listOf("/a"), tags = listOf("restoid", "metadata"))
        )

        assertNull(selectParentSnapshot(snapshots, "phone", listOf("/a")))
    }

    @Test
    fun returnsNullWithoutSharedTargets() {
        val snapshots = listOf(snapshot("unrelated", "2026-12-01T10:00:00Z", listOf("/x")))

        assertNull(selectParentSnapshot(snapshots, "phone", listOf("/a")))
    }
}
