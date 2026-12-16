package io.github.hddq.restoid.work

import io.github.hddq.restoid.ui.shared.OperationProgress

data class OperationRunResult(
    val success: Boolean,
    val progress: OperationProgress
)

/** Keeps one Shizuku connection for the whole operation; a failed bind fails the operation instead of crashing it. */
internal suspend fun withShizukuBridge(
    context: android.content.Context,
    client: io.github.hddq.restoid.data.PrivilegedBridgeClient,
    block: suspend (io.github.hddq.restoid.privileged.IPrivilegedBridge) -> OperationRunResult
): OperationRunResult = try {
    client.withBridge(block)
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    val message = context.getString(io.github.hddq.restoid.R.string.error_privileged_access_required)
    OperationRunResult(
        success = false,
        progress = OperationProgress(isFinished = true, error = message, finalSummary = e.message ?: message)
    )
}
