package io.github.hddq.restoid.data

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.text.format.Formatter
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.hddq.restoid.MainActivity
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.shared.OperationProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class NotificationPermissionState {
    object Granted : NotificationPermissionState()
    object Denied : NotificationPermissionState()
    object NotRequested : NotificationPermissionState()
}

class NotificationRepository(private val context: Context) {

    private val _permissionState = MutableStateFlow<NotificationPermissionState>(NotificationPermissionState.NotRequested)
    val permissionState = _permissionState.asStateFlow()

    companion object {
        const val EXTRA_OPEN_OPERATION_PROGRESS = "extra_open_operation_progress"
        const val EXTRA_OPEN_OPERATION_LOG_ID = "extra_open_operation_log_id"
        const val PROGRESS_CHANNEL_ID = "progress_channel"
        const val SUCCESS_CHANNEL_ID = "success_channel"
        const val ERROR_CHANNEL_ID = "error_channel"
        const val WARNING_CHANNEL_ID = "warning_channel"

        const val PROGRESS_NOTIFICATION_ID = 1
        const val SUCCESS_NOTIFICATION_ID = 2
        const val ERROR_NOTIFICATION_ID = 3
        const val DEFAULT_SMS_WARNING_NOTIFICATION_ID = 4

        private val STAGE_PREFIX_REGEX = Regex("^\\[(\\d+)/(\\d+)\\]")

        internal fun parseStageProgress(stageTitle: String): Pair<Int, Int> {
            val match = STAGE_PREFIX_REGEX.find(stageTitle)
            val currentStage = match?.groupValues?.get(1)?.toIntOrNull() ?: 1
            val totalStages = match?.groupValues?.get(2)?.toIntOrNull() ?: 1
            return currentStage to totalStages
        }

        fun finishedNotificationChannelId(success: Boolean): String =
            if (success) SUCCESS_CHANNEL_ID else ERROR_CHANNEL_ID

        fun finishedNotificationId(success: Boolean): Int =
            if (success) SUCCESS_NOTIFICATION_ID else ERROR_NOTIFICATION_ID

        internal fun formatProgressContentText(
            context: Context,
            progress: OperationProgress
        ): String {
            return formatProgressContentText(
                progress = progress,
                formatFileSize = { bytes -> Formatter.formatFileSize(context, bytes) },
                formatFilesProgress = { processed, total ->
                    context.resources.getQuantityString(
                        R.plurals.notification_files_progress,
                        total,
                        processed,
                        total
                    )
                },
                formatActivityItemsProgress = { activity, processed, total ->
                    context.getString(
                        R.string.notification_activity_items_progress,
                        activity,
                        processed,
                        total
                    )
                },
                inProgressText = context.getString(R.string.progress_in_progress),
                scanningFilesText = context.getString(R.string.notification_scanning_files)
            )
        }

        internal fun formatProgressContentText(
            progress: OperationProgress,
            formatFileSize: (Long) -> String,
            formatFilesProgress: (processed: Int, total: Int) -> String,
            formatActivityItemsProgress: (activity: String, processed: Int, total: Int) -> String,
            inProgressText: String,
            scanningFilesText: String
        ): String {
            return when {
                progress.totalFiles > 0 && progress.totalBytes > 0 -> {
                    val filesText = formatFilesProgress(progress.filesProcessed, progress.totalFiles)
                    val processedSize = formatFileSize(progress.bytesProcessed)
                    val totalSize = formatFileSize(progress.totalBytes)
                    "$filesText | $processedSize / $totalSize"
                }
                progress.totalFiles > 0 && progress.currentActivity.isNotBlank() -> {
                    formatActivityItemsProgress(
                        progress.currentActivity,
                        progress.filesProcessed,
                        progress.totalFiles
                    )
                }
                progress.totalFiles > 0 -> {
                    formatFilesProgress(progress.filesProcessed, progress.totalFiles)
                }
                progress.currentActivity.isNotBlank() -> progress.currentActivity
                progress.currentFile.isNotBlank() -> progress.currentFile
                progress.isStageIndeterminate || progress.isOverallIndeterminate -> inProgressText
                else -> scanningFilesText
            }
        }
    }

    fun createNotificationChannels() {
        val notificationManager: NotificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Low importance channel for silent progress updates
        val progressChannel = NotificationChannel(
            PROGRESS_CHANNEL_ID,
            context.getString(R.string.channel_ongoing_operations),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_ongoing_description)
        }
        notificationManager.createNotificationChannel(progressChannel)

        // Default importance channel for finished notifications to alert in notification shade
        val successChannel = NotificationChannel(
            SUCCESS_CHANNEL_ID,
            context.getString(R.string.channel_successful_operations),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.channel_successful_description)
        }
        notificationManager.createNotificationChannel(successChannel)

        // High importance channel for errors to make them pop up
        val errorChannel = NotificationChannel(
            ERROR_CHANNEL_ID,
            context.getString(R.string.channel_failed_operations),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_failed_description)
        }
        notificationManager.createNotificationChannel(errorChannel)

        // High importance channel for warnings that need user action, e.g. switching the default SMS app back
        val warningChannel = NotificationChannel(
            WARNING_CHANNEL_ID,
            context.getString(R.string.channel_warnings),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_warnings_description)
        }
        notificationManager.createNotificationChannel(warningChannel)
    }

    private fun createPendingIntent(requestCode: Int, logId: String? = null): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (logId != null) {
                putExtra(EXTRA_OPEN_OPERATION_LOG_ID, logId)
            } else {
                putExtra(EXTRA_OPEN_OPERATION_PROGRESS, true)
            }
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    fun buildOperationProgressNotification(operationName: String, progress: OperationProgress): Notification {
        val isOverallIndeterminate = progress.isOverallIndeterminate
        val overallPercent = (progress.overallPercentage.coerceIn(0f, 1f) * 100).toInt()
        val stagePercent = (progress.stagePercentage.coerceIn(0f, 1f) * 100).toInt()

        val contentText = formatProgressContentText(context, progress)

        val title = if (progress.isStageIndeterminate) {
            progress.stageTitle
        } else {
            "${progress.stageTitle} ($stagePercent%)"
        }

        val tickerText = if (isOverallIndeterminate) {
            context.getString(R.string.progress_in_progress)
        } else {
            "$overallPercent%"
        }

        val builder = NotificationCompat.Builder(context, PROGRESS_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_notification)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, overallPercent, isOverallIndeterminate)
            .setTicker(tickerText)
            .setShortCriticalText(tickerText)
            .addExtras(android.os.Bundle().apply {
                putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, true)
            })
            .setContentIntent(createPendingIntent(PROGRESS_NOTIFICATION_ID))

        if (!isOverallIndeterminate) {
            builder.setStyle(buildProgressStyle(progress.stageTitle, overallPercent))
        }

        return builder.build()
    }

    private fun buildProgressStyle(
        stageTitle: String,
        overallPercent: Int
    ): NotificationCompat.ProgressStyle {
        val (currentStage, totalStages) = parseStageProgress(stageTitle)
        val progressStyle = NotificationCompat.ProgressStyle()
        if (totalStages > 1) {
            val segments = mutableListOf<NotificationCompat.ProgressStyle.Segment>()
            val points = mutableListOf<NotificationCompat.ProgressStyle.Point>()
            val weight = 100 / totalStages
            for (i in 0 until totalStages) {
                val segmentColor = when {
                    i < currentStage - 1 -> android.graphics.Color.DKGRAY
                    i == currentStage - 1 -> android.graphics.Color.BLUE
                    else -> android.graphics.Color.LTGRAY
                }
                segments.add(NotificationCompat.ProgressStyle.Segment(weight).setColor(segmentColor))

                if (i < totalStages - 1) {
                    val pointPos = weight * (i + 1)
                    val pointColor = if (i < currentStage - 1) android.graphics.Color.GREEN else android.graphics.Color.GRAY
                    points.add(NotificationCompat.ProgressStyle.Point(pointPos).setColor(pointColor))
                }
            }
            progressStyle.setProgressSegments(segments)
            progressStyle.setProgressPoints(points)
        }
        progressStyle.setProgress(overallPercent)
        return progressStyle
    }

    fun buildOperationFinishedNotification(
        operationName: String,
        success: Boolean,
        summary: String,
        logId: String? = null
    ): Notification {
        val title = if (success) {
            context.getString(R.string.notification_operation_finished_success, operationName)
        } else {
            context.getString(R.string.notification_operation_finished_failure, operationName)
        }

        val channelId = finishedNotificationChannelId(success)
        val notificationId = finishedNotificationId(success)
        val priority = if (success) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH

        return NotificationCompat.Builder(context, channelId)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setSmallIcon(R.drawable.ic_notification)
            .setPriority(priority)
            .setAutoCancel(true)
            .setContentIntent(createPendingIntent(notificationId, logId))
            .build()
    }

    fun cancelProgressNotification() {
        NotificationManagerCompat.from(context).cancel(PROGRESS_NOTIFICATION_ID)
    }

    fun showOperationFinishedNotification(
        operationName: String,
        success: Boolean,
        summary: String,
        logId: String? = null
    ) {
        cancelProgressNotification()

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val notificationId = finishedNotificationId(success)
        NotificationManagerCompat.from(context)
            .notify(notificationId, buildOperationFinishedNotification(operationName, success, summary, logId))
    }

    fun showDefaultSmsWarningNotification() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val settingsIntent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            DEFAULT_SMS_WARNING_NOTIFICATION_ID,
            settingsIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val body = context.getString(R.string.notification_default_sms_warning_body)
        val notification = NotificationCompat.Builder(context, WARNING_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notification_default_sms_warning_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSmallIcon(R.drawable.ic_notification)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(context)
            .notify(DEFAULT_SMS_WARNING_NOTIFICATION_ID, notification)
    }


    fun checkPermissionStatus() {
        when {
            android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU -> {
                _permissionState.value = NotificationPermissionState.Granted
            }
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED -> {
                _permissionState.value = NotificationPermissionState.Granted
            }
            else -> {
                _permissionState.value = NotificationPermissionState.Denied
            }
        }
    }
}
