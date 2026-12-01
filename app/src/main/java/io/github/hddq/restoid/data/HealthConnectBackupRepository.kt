package io.github.hddq.restoid.data

import android.content.Context
import android.os.Build
import android.os.Process
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.coroutineContext

data class ExportedHealthConnectResult(
    val recordCount: Int,
    val chunkCount: Int,
    val hcVersion: Int,
    val totalSizeBytes: Long,
    val outputDir: File
)

data class ImportedHealthConnectResult(
    val restoredCount: Int,
    val failedCount: Int
)

class HealthConnectBackupRepository(
    private val context: Context,
    private val bridgeClient: HealthConnectBridgeClient = RootHealthConnectBridgeClient(context)
) {

    private val currentUserId: Int
        get() = Process.myUid() / PER_USER_RANGE

    fun hasBridgeAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && bridgeClient.isAvailable()

    suspend fun isSupported(): Boolean {
        if (!hasBridgeAccess()) return false
        val userId = currentUserId
        return runCatching {
            bridgeClient.withBridge { bridge -> bridge.isSupported(userId) }
        }.getOrDefault(false)
    }

    suspend fun exportHealthConnect(
        outputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ExportedHealthConnectResult = withContext(Dispatchers.IO) {
        if (!hasBridgeAccess()) {
            throw IllegalStateException("Root access is required to back up Health Connect data")
        }
        if (shouldStop()) {
            throw IllegalStateException(HealthConnectBackupBridgeImpl.ERR_CANCELLED)
        }

        // Prepare staging directory as the app UID so cleanup and sibling device-data exports stay app-owned.
        outputDir.deleteRecursively()
        if (!outputDir.mkdirs() && !outputDir.isDirectory) {
            throw IllegalStateException("Failed to create Health Connect staging directory: ${outputDir.absolutePath}")
        }

        val userId = currentUserId
        val rawResult = bridgeClient.withBridge { bridge ->
            val cancelHandle = coroutineContext.job.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    runCatching { bridge.cancelCurrentOperation() }
                }
            }
            try {
                if (shouldStop()) {
                    bridge.cancelCurrentOperation()
                    throw IllegalStateException(HealthConnectBackupBridgeImpl.ERR_CANCELLED)
                }
                bridge.exportToDirectory(outputDir.absolutePath, userId)
            } finally {
                cancelHandle.dispose()
            }
        }

        val json = JSONObject(rawResult)
        if (!json.optBoolean("ok", false)) {
            throw IllegalStateException(json.optString("error", "Health Connect export failed"))
        }

        ExportedHealthConnectResult(
            recordCount = json.optInt("recordCount", 0),
            chunkCount = json.optInt("chunkCount", 0),
            hcVersion = json.optInt("hcVersion", 0),
            totalSizeBytes = json.optLong("totalSizeBytes", 0L),
            outputDir = outputDir
        )
    }

    suspend fun importHealthConnect(
        inputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ImportedHealthConnectResult = withContext(Dispatchers.IO) {
        if (!hasBridgeAccess()) {
            throw IllegalStateException("Root access is required to restore Health Connect data")
        }
        if (shouldStop()) {
            throw IllegalStateException(HealthConnectBackupBridgeImpl.ERR_CANCELLED)
        }

        val userId = currentUserId
        val rawResult = bridgeClient.withBridge { bridge ->
            val cancelHandle = coroutineContext.job.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    runCatching { bridge.cancelCurrentOperation() }
                }
            }
            try {
                if (shouldStop()) {
                    bridge.cancelCurrentOperation()
                    throw IllegalStateException(HealthConnectBackupBridgeImpl.ERR_CANCELLED)
                }
                bridge.importFromDirectory(inputDir.absolutePath, userId)
            } finally {
                cancelHandle.dispose()
            }
        }

        val json = JSONObject(rawResult)
        if (!json.optBoolean("ok", false)) {
            throw IllegalStateException(json.optString("error", "Health Connect restore failed"))
        }

        ImportedHealthConnectResult(
            restoredCount = json.optInt("restoredCount", 0),
            failedCount = json.optInt("failedCount", 0)
        )
    }

    companion object {
        private const val PER_USER_RANGE = 100_000
        const val HEALTH_CONNECT_MANIFEST_FILE_NAME = HealthConnectBackupBridgeImpl.MANIFEST_FILE_NAME
        const val HEALTH_CONNECT_RELATIVE_STAGING_PATH = "device-data/health-connect"
    }
}
