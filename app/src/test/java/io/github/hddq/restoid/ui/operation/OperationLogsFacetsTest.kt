package io.github.hddq.restoid.ui.operation

import io.github.hddq.restoid.data.OperationAction
import io.github.hddq.restoid.data.OperationLogEntry
import io.github.hddq.restoid.data.OperationStatus
import io.github.hddq.restoid.data.OperationTrigger
import io.github.hddq.restoid.data.OperationType
import org.junit.Assert.assertEquals
import org.junit.Test

class OperationLogsFacetsTest {

    @Test
    fun `computeLogsWithFacets deduplicates sorts and ignores blank names`() {
        val entries = listOf(
            OperationLogEntry(
                id = "1",
                operationType = OperationType.RUN_TASKS,
                trigger = OperationTrigger.SCHEDULED,
                status = OperationStatus.SUCCESS,
                actions = listOf(OperationAction.BACKUP),
                scheduleName = "Nightly",
                presetName = "Apps",
                repositoryName = "NAS",
                startTimeMillis = 1000L,
                stageTitle = "Done",
                summary = "OK"
            ),
            OperationLogEntry(
                id = "2",
                operationType = OperationType.BACKUP,
                trigger = OperationTrigger.MANUAL,
                status = OperationStatus.FAILED,
                actions = listOf(OperationAction.BACKUP),
                scheduleName = "  ",
                presetName = "Apps",
                repositoryName = "Cloud",
                startTimeMillis = 2000L,
                stageTitle = "Failed",
                summary = "Err"
            ),
            OperationLogEntry(
                id = "3",
                operationType = OperationType.MAINTENANCE,
                trigger = OperationTrigger.MANUAL,
                status = OperationStatus.SUCCESS,
                actions = listOf(OperationAction.CHECK),
                scheduleName = null,
                presetName = null,
                repositoryName = "   ",
                startTimeMillis = 3000L,
                stageTitle = "Done",
                summary = "OK"
            )
        )

        val facets = computeLogsWithFacets(entries)
        assertEquals(entries, facets.allLogs)
        assertEquals(listOf("Apps", "Nightly"), facets.availableSources)
        assertEquals(listOf("Cloud", "NAS"), facets.availableRepositories)
    }
}
