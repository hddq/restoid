package io.github.hddq.restoid.work

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FailedBackupRetentionProtectionTest {

    private fun runTasksRequest(
        backupEnabled: Boolean,
        forgetSnapshots: Boolean,
        pruneRepo: Boolean = false,
        checkRepo: Boolean = false,
        unlockRepo: Boolean = false
    ) = RunTasksWorkRequest(
        repositoryKey = "repo-1",
        backupEnabled = backupEnabled,
        backupTypes = BackupTypeSelection(),
        selectedPackageNames = emptyList(),
        unlockRepo = unlockRepo,
        forgetSnapshots = forgetSnapshots,
        pruneRepo = pruneRepo,
        checkRepo = checkRepo,
        readData = false,
        keepLast = 3,
        keepDaily = 0,
        keepWeekly = 0,
        keepMonthly = 0
    )

    @Test
    fun retryDiagnosticClassifierMatchesResticRetriesOnly() {
        assertTrue(
            isRecoveredResticRetryDiagnostic(
                "Save(<data/1234abcd>) returned error, retrying after 500ms: EOF"
            )
        )
        assertTrue(
            isRecoveredResticRetryDiagnostic(
                "Save(<data/1234abcd>) operation successful after 1 retries"
            )
        )
        assertFalse(
            isRecoveredResticRetryDiagnostic(
                "/data/local/tmp/missing.txt does not exist, skipping"
            )
        )
        assertFalse(
            isRecoveredResticRetryDiagnostic(
                "/data/local/tmp/foo returned error, retrying after 500ms: bar does not exist, skipping"
            )
        )
    }

    @Test
    fun cleanupIncompleteSnapshotSkipsWhenNoSnapshotCreated() = runTest {
        var called = false
        val result = cleanupIncompleteSnapshotIfNeeded(null) {
            called = true
            Result.success(Unit)
        }

        assertFalse(called)
        assertEquals(IncompleteSnapshotCleanupOutcome.NOT_NEEDED, result.outcome)
        assertNull(result.snapshotShortId)
    }

    @Test
    fun cleanupIncompleteSnapshotForgetsPartialSnapshotId() = runTest {
        val forgottenIds = mutableListOf<String>()
        val result = cleanupIncompleteSnapshotIfNeeded("1234567890abcdef") { id ->
            forgottenIds += id
            Result.success(Unit)
        }

        assertEquals(listOf("1234567890abcdef"), forgottenIds)
        assertEquals(IncompleteSnapshotCleanupOutcome.DISCARDED, result.outcome)
        assertEquals("12345678", result.snapshotShortId)
    }

    @Test
    fun cleanupIncompleteSnapshotReportsFailureWhenForgetFails() = runTest {
        val result = cleanupIncompleteSnapshotIfNeeded("abcdef1234567890") {
            Result.failure(IllegalStateException("network unreachable"))
        }

        assertEquals(IncompleteSnapshotCleanupOutcome.FAILED, result.outcome)
        assertEquals("abcdef12", result.snapshotShortId)
        assertEquals("network unreachable", result.errorMessage)
    }

    @Test
    fun maintenancePlanSkipsForgetWhenBackupFailsAndNoOtherMaintenanceEnabled() {
        val request = runTasksRequest(
            backupEnabled = true,
            forgetSnapshots = true
        )

        val plan = buildPostBackupMaintenancePlan(request, backupSucceeded = false)

        assertTrue(plan.skippedForgetDueToFailedBackup)
        assertEquals(0, plan.taskCount)
        assertNull(plan.request)
    }

    @Test
    fun maintenancePlanSkipsForgetButKeepsOtherMaintenanceTasksWhenBackupFails() {
        val request = runTasksRequest(
            backupEnabled = true,
            forgetSnapshots = true,
            pruneRepo = true,
            checkRepo = true
        )

        val plan = buildPostBackupMaintenancePlan(request, backupSucceeded = false)

        assertTrue(plan.skippedForgetDueToFailedBackup)
        assertEquals(2, plan.taskCount)
        assertNotNull(plan.request)
        assertFalse(plan.request!!.forgetSnapshots)
        assertTrue(plan.request.pruneRepo)
        assertTrue(plan.request.checkRepo)
    }

    @Test
    fun maintenancePlanRunsForgetWhenBackupSucceedsOrIsDisabled() {
        val withSuccessfulBackup = buildPostBackupMaintenancePlan(
            runTasksRequest(
                backupEnabled = true,
                forgetSnapshots = true
            ),
            backupSucceeded = true
        )
        assertFalse(withSuccessfulBackup.skippedForgetDueToFailedBackup)
        assertEquals(1, withSuccessfulBackup.taskCount)
        assertTrue(withSuccessfulBackup.request!!.forgetSnapshots)

        val withoutBackup = buildPostBackupMaintenancePlan(
            runTasksRequest(
                backupEnabled = false,
                forgetSnapshots = true
            ),
            backupSucceeded = false
        )
        assertFalse(withoutBackup.skippedForgetDueToFailedBackup)
        assertEquals(1, withoutBackup.taskCount)
        assertTrue(withoutBackup.request!!.forgetSnapshots)
    }

    @Test
    fun shouldSkipPostBackupSnapshotRefreshOnlyWhenBackupFollowedByForgetOrPrune() {
        assertTrue(
            shouldSkipPostBackupSnapshotRefresh(
                runTasksRequest(backupEnabled = true, forgetSnapshots = true)
            )
        )
        assertTrue(
            shouldSkipPostBackupSnapshotRefresh(
                runTasksRequest(backupEnabled = true, forgetSnapshots = false, pruneRepo = true)
            )
        )
        assertFalse(
            shouldSkipPostBackupSnapshotRefresh(
                runTasksRequest(backupEnabled = true, forgetSnapshots = false, pruneRepo = false, checkRepo = true, unlockRepo = true)
            )
        )
        assertFalse(
            shouldSkipPostBackupSnapshotRefresh(
                runTasksRequest(backupEnabled = false, forgetSnapshots = true, pruneRepo = true)
            )
        )
    }

    @Test
    fun shouldInvalidateDeferredSnapshotCacheWhenMaintenanceDoesNotSucceed() {
        assertTrue(
            shouldInvalidateDeferredSnapshotCache(
                backupCompletedSuccessfully = true,
                skippedPostBackupRefresh = true,
                maintenanceSucceeded = false
            )
        )
        assertFalse(
            shouldInvalidateDeferredSnapshotCache(
                backupCompletedSuccessfully = true,
                skippedPostBackupRefresh = true,
                maintenanceSucceeded = true
            )
        )
        assertFalse(
            shouldInvalidateDeferredSnapshotCache(
                backupCompletedSuccessfully = true,
                skippedPostBackupRefresh = false,
                maintenanceSucceeded = false
            )
        )
        assertFalse(
            shouldInvalidateDeferredSnapshotCache(
                backupCompletedSuccessfully = false,
                skippedPostBackupRefresh = true,
                maintenanceSucceeded = false
            )
        )
    }
}
