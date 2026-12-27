package io.github.hddq.restoid.work

import android.content.Context
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.OperationType
import io.github.hddq.restoid.data.PrivilegedBridgeClient
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import io.github.hddq.restoid.ui.shared.OperationProgress
import kotlinx.coroutines.CancellationException

object OperationWorkContract {
    const val UNIQUE_WORK_NAME = "restoid_heavy_operation"
    const val TAG_HEAVY_OPERATION = "restoid_heavy_operation"

    const val INPUT_OPERATION_TYPE = "input_operation_type"
    const val INPUT_REQUEST_ID = "input_request_id"

    fun parseOperationType(raw: String?): OperationType? {
        return raw?.let { value -> runCatching { OperationType.valueOf(value) }.getOrNull() }
    }
}

class OperationCancelledException(message: String) : CancellationException(message)

data class OperationStageContext(
    val completedStagesBefore: Int,
    val totalStages: Int
) {
    fun absoluteStage(localStage: Int): Int = completedStagesBefore + localStage
}

data class OperationRunResult(
    val success: Boolean,
    val progress: OperationProgress
)

/** Keeps one Shizuku connection for the whole operation; a failed bind fails the operation instead of crashing it. */
internal suspend fun withShizukuBridge(
    context: Context,
    client: PrivilegedBridgeClient,
    block: suspend (IPrivilegedBridge) -> OperationRunResult
): OperationRunResult = try {
    client.withBridge(block)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    val message = context.getString(R.string.error_privileged_access_required)
    OperationRunResult(
        success = false,
        progress = OperationProgress(isFinished = true, error = message, finalSummary = e.message ?: message)
    )
}

/** Fails an operation that includes items it has no access for; only a confirmed skip prompt removes them. */
internal fun missingAccessResult(context: Context, missing: List<MissingAccess>): OperationRunResult {
    val items = missing.joinToString(", ") { "${context.getString(it.item.labelRes)} (${context.getString(it.reasonRes)})" }
    val message = context.getString(R.string.error_app_types_access_missing, items)
    return OperationRunResult(
        success = false,
        progress = OperationProgress(isFinished = true, error = message, finalSummary = message)
    )
}
