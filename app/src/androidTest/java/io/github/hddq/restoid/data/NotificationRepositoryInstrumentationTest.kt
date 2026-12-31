package io.github.hddq.restoid.data

import android.app.PendingIntent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hddq.restoid.ui.shared.OperationProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class NotificationRepositoryInstrumentationTest {

    private fun nextDistinctMillis(previousMs: Long): Long {
        var now = System.currentTimeMillis()
        while (now == previousMs) {
            Thread.sleep(1)
            now = System.currentTimeMillis()
        }
        return now
    }

    @Test
    fun progressNotificationsReuseSinglePendingIntentAcrossUpdates() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        val repository = NotificationRepository(context)
        val created = LinkedHashSet<PendingIntent>()
        var lastMs = System.currentTimeMillis()

        try {
            repeat(50) { index ->
                lastMs = nextDistinctMillis(lastMs)
                val contentIntent = repository.buildOperationProgressNotification(
                    operationName = "Backup",
                    progress = OperationProgress(
                        stageTitle = "[1/2] Backing up",
                        filesProcessed = index,
                        totalFiles = 50,
                        overallPercentage = index / 50f,
                        stagePercentage = index / 50f,
                        isOverallIndeterminate = false,
                        isStageIndeterminate = false
                    )
                ).contentIntent
                assertNotNull(contentIntent)
                created.add(contentIntent!!)
            }

            repeat(5_200) { index ->
                val contentIntent = repository.buildOperationProgressNotification(
                    operationName = "Backup",
                    progress = OperationProgress(
                        stageTitle = "[2/2] Backing up",
                        filesProcessed = index,
                        totalFiles = 5_200,
                        overallPercentage = index / 5_200f,
                        stagePercentage = index / 5_200f,
                        isOverallIndeterminate = false,
                        isStageIndeterminate = false
                    )
                ).contentIntent
                assertNotNull(contentIntent)
                created.add(contentIntent!!)
            }

            assertEquals(1, created.size)
        } finally {
            created.forEach { it.cancel() }
        }
    }

    @Test
    fun finishedNotificationsReusePendingIntentPerOutcomeAndStayDistinct() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        val repository = NotificationRepository(context)
        val created = LinkedHashSet<PendingIntent>()

        try {
            val progressIntent = repository.buildOperationProgressNotification(
                operationName = "Backup",
                progress = OperationProgress(stageTitle = "Running")
            ).contentIntent!!
            created.add(progressIntent)

            val successIntents = LinkedHashSet<PendingIntent>()
            val errorIntents = LinkedHashSet<PendingIntent>()

            repeat(20) { index ->
                val logId = if (index == 0) null else UUID.randomUUID().toString()
                val successIntent = repository.buildOperationFinishedNotification(
                    operationName = "Backup",
                    success = true,
                    summary = "Finished $index",
                    logId = logId
                ).contentIntent!!
                val errorIntent = repository.buildOperationFinishedNotification(
                    operationName = "Backup",
                    success = false,
                    summary = "Failed $index",
                    logId = logId
                ).contentIntent!!

                successIntents.add(successIntent)
                errorIntents.add(errorIntent)
                created.add(successIntent)
                created.add(errorIntent)
                Thread.sleep(2)
            }

            assertEquals(1, successIntents.size)
            assertEquals(1, errorIntents.size)
            assertNotEquals(progressIntent, successIntents.first())
            assertNotEquals(progressIntent, errorIntents.first())
            assertNotEquals(successIntents.first(), errorIntents.first())
        } finally {
            created.forEach { it.cancel() }
        }
    }
}
