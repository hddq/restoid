package io.github.hddq.restoid.ui.snapshot

import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.ui.shared.AppSortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotDetailsUiStateTest {

    @Test
    fun `default state initializes cleanly and updates atomically`() {
        val initial = SnapshotDetailsUiState()
        assertNull(initial.snapshot)
        assertNull(initial.metadata)
        assertTrue(initial.backupDetails.isEmpty())
        assertTrue(initial.availableTags.isEmpty())
        assertEquals(AppSortOrder.SIZE_DESCENDING, initial.sortOrder)
        assertFalse(initial.isLoading)
        assertNull(initial.error)
        assertFalse(initial.showConfirmForgetDialog)
        assertFalse(initial.isForgetting)
        assertEquals(ForgetResult.Idle, initial.forgetResult)
        assertFalse(initial.isUpdatingTags)
        assertNull(initial.updateTagsError)

        val snapshot = SnapshotInfo(
            id = "abcdef1234567890",
            time = "2026-01-01T00:00:00Z",
            paths = listOf("/data/app/com.example"),
            tags = listOf("restoid", "backup", "daily")
        )
        val tags = listOf(BackupTag("daily", 0xFF00AAFF.toInt()))
        val loaded = initial.copy(
            snapshot = snapshot,
            availableTags = tags,
            isLoading = false,
            error = null
        )
        assertEquals(snapshot, loaded.snapshot)
        assertEquals(tags, loaded.availableTags)
        assertFalse(loaded.isLoading)
    }
}
