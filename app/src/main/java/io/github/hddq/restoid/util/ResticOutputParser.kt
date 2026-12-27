package io.github.hddq.restoid.util

import android.content.Context
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.shared.OperationProgress
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

object ResticOutputParser {

    data class JsonError(
        val item: String,
        val message: String
    ) {
        val isSafeBackupError: Boolean
            get() = isSafeBackupError(item, message)
    }

    /**
     * Parses a restic `--json` error line (`{"message_type":"error", ...}`) into its
     * [JsonError] payload, or returns null for non-error or non-JSON lines.
     */
    fun parseJsonError(line: String): JsonError? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("{")) return null
        val json = runCatching { LenientJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
            ?: return null
        if ((json["message_type"] as? JsonPrimitive)?.contentOrNull != "error") return null
        val item = (json["item"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val message = ((json["error"] as? JsonObject)?.get("message") as? JsonPrimitive)
            ?.contentOrNull
            .orEmpty()
        return JsonError(item = item, message = message)
    }

    /**
     * Returns true when a restic backup error is known to be harmless on Android
     * (e.g., unreadable `user.serial` xattr on `/data/user/0`).
     */
    fun isSafeBackupError(item: String, message: String): Boolean =
        item == "/data/user/0" && message.contains("user.serial")

    fun parse(jsonLine: String, context: Context, isRestore: Boolean? = null): OperationProgress? {
        return try {
            val json = JSONObject(jsonLine)
            when (json.optString("message_type")) {
                "status" -> parseStatus(json, context, isRestore)
                "summary" -> parseSummary(json, context)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun parseStatus(json: JSONObject, context: Context, isRestoreHint: Boolean?): OperationProgress {
        // Restore status has restore-specific fields (which may be omitted individually when 0),
        // whereas backup status has "files_done" / "bytes_done".
        val isRestore = isRestoreHint ?: (
            json.has("bytes_restored") ||
                json.has("files_restored") ||
                json.has("files_skipped") ||
                json.has("bytes_skipped")
            )
        val percentDone = json.optDouble("percent_done", 0.0).toFloat()

        return if (isRestore) {
            val filesSkipped = json.optInt("files_skipped", 0)
            val bytesSkipped = json.optLong("bytes_skipped", 0)
            OperationProgress(
                stagePercentage = percentDone,
                totalFiles = json.optInt("total_files", 0) + filesSkipped,
                filesProcessed = json.optInt("files_restored", 0) + filesSkipped,
                totalBytes = json.optLong("total_bytes", 0) + bytesSkipped,
                bytesProcessed = json.optLong("bytes_restored", 0) + bytesSkipped,
                currentFile = "", // Not available in restore status
                stageTitle = context.getString(R.string.restic_stage_restoring_files)
            )
        } else {
            // Assume backup
            OperationProgress(
                stagePercentage = percentDone,
                overallPercentage = percentDone, // For backup, stage and overall are the same
                totalFiles = json.optInt("total_files", 0),
                filesProcessed = json.optInt("files_done", 0),
                totalBytes = json.optLong("total_bytes", 0),
                bytesProcessed = json.optLong("bytes_done", 0),
                currentFile = json.optJSONArray("current_files")?.optString(0) ?: "",
                stageTitle = context.getString(R.string.restic_stage_backing_up)
            )
        }
    }

    private fun parseSummary(json: JSONObject, context: Context): OperationProgress {
        val filesNew = json.optInt("files_new", 0)
        val filesChanged = json.optInt("files_changed", 0)
        val dataAdded = json.optLong("data_added", 0)
        val totalDuration = json.optDouble("total_duration", 0.0)
        val snapshotId = if (json.has("snapshot_id")) json.getString("snapshot_id") else null

        return OperationProgress(
            stagePercentage = 1.0f,
            overallPercentage = 1.0f,
            totalFiles = json.optInt("total_files_processed", 0),
            filesProcessed = json.optInt("total_files_processed", 0),
            totalBytes = json.optLong("total_bytes_processed", 0),
            bytesProcessed = json.optLong("total_bytes_processed", 0),
            stageTitle = context.getString(R.string.restic_stage_finishing),
            isFinished = true,
            finalSummary = formatSummary(json, context), // Use the helper to create the string
            snapshotId = snapshotId,
            // Add the new fields
            filesNew = filesNew,
            filesChanged = filesChanged,
            dataAdded = dataAdded,
            totalDuration = totalDuration
        )
    }

    internal fun formatDuration(totalDurationSeconds: Double): String {
        val seconds = totalDurationSeconds.toLong().coerceAtLeast(0L)
        return String.format(
            Locale.US,
            "%02d:%02d:%02d",
            TimeUnit.SECONDS.toHours(seconds),
            TimeUnit.SECONDS.toMinutes(seconds) % 60,
            seconds % 60
        )
    }

    private fun formatSummary(json: JSONObject, context: Context): String {
        val filesNew = json.optInt("files_new", 0)
        val filesChanged = json.optInt("files_changed", 0)
        val dataAdded = json.optLong("data_added", 0)
        val totalDuration = json.optDouble("total_duration", 0.0)
        val formattedDuration = formatDuration(totalDuration)

        return context.getString(
            R.string.restic_summary_added,
            android.text.format.Formatter.formatShortFileSize(context, dataAdded),
            context.resources.getQuantityString(R.plurals.restic_summary_new_files, filesNew, filesNew),
            context.resources.getQuantityString(R.plurals.restic_summary_changed_files, filesChanged, filesChanged),
            formattedDuration
        )
    }
}
