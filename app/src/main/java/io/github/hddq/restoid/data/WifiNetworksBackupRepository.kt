package io.github.hddq.restoid.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.json.JSONObject
import java.io.File

data class ExportedWifiNetworksResult(
    val networkCount: Int,
    val skippedCount: Int,
    val totalSizeBytes: Long,
    val outputDir: File
)

data class ImportedWifiNetworksResult(
    val restoredCount: Int,
    val skippedCount: Int,
    val failedCount: Int
)

class WifiNetworksBackupRepository(
    context: Context,
    private val bridgeClient: PrivilegedBridgeClient = DefaultPrivilegedBridgeClient(context)
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun hasBridgeAccess(): Boolean = bridgeClient.isAvailable()

    suspend fun exportWifiNetworks(
        outputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ExportedWifiNetworksResult = withContext(Dispatchers.IO) {
        if (!hasBridgeAccess()) {
            throw IllegalStateException("Root or Shizuku access is required to back up Wi-Fi networks")
        }
        if (shouldStop()) {
            throw IllegalStateException("Wi-Fi networks export cancelled")
        }

        outputDir.deleteRecursively()
        if (!outputDir.mkdirs() && !outputDir.isDirectory) {
            throw IllegalStateException("Failed to create Wi-Fi networks staging directory: ${outputDir.absolutePath}")
        }

        val rawResponse = bridgeClient.withBridge { bridge ->
            runPrivilegedBridgeCallWithCancellation(bridge, shouldStop) {
                bridge.exportWifiNetworks()
            }
        }
        if (shouldStop()) {
            throw IllegalStateException("Wi-Fi networks export cancelled")
        }

        val response = JSONObject(rawResponse)
        if (!response.optBoolean("ok", false)) {
            throw IllegalStateException(response.optString("error", "Wi-Fi networks export failed"))
        }

        val payloadRaw = response.getString("payload")
        val payload = json.decodeFromString(WifiNetworksBackupPayload.serializer(), payloadRaw)
        val outFile = File(outputDir, WIFI_NETWORKS_FILE_NAME)
        outFile.writeText(json.encodeToString(WifiNetworksBackupPayload.serializer(), payload))

        ExportedWifiNetworksResult(
            networkCount = payload.networks.size,
            skippedCount = payload.skippedCount,
            totalSizeBytes = outFile.length(),
            outputDir = outputDir
        )
    }

    suspend fun importWifiNetworks(
        inputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ImportedWifiNetworksResult = withContext(Dispatchers.IO) {
        if (!hasBridgeAccess()) {
            throw IllegalStateException("Root or Shizuku access is required to restore Wi-Fi networks")
        }
        if (shouldStop()) {
            throw IllegalStateException("Wi-Fi networks restore cancelled")
        }

        val inputFile = File(inputDir, WIFI_NETWORKS_FILE_NAME)
        if (!inputFile.isFile) {
            throw IllegalStateException("Wi-Fi networks backup file not found: ${inputFile.absolutePath}")
        }

        val rawResponse = bridgeClient.withBridge { bridge ->
            runPrivilegedBridgeCallWithCancellation(bridge, shouldStop) {
                bridge.importWifiNetworks(inputFile.readText())
            }
        }
        if (shouldStop()) {
            throw IllegalStateException("Wi-Fi networks restore cancelled")
        }

        val response = JSONObject(rawResponse)
        if (!response.optBoolean("ok", false)) {
            throw IllegalStateException(response.optString("error", "Wi-Fi networks restore failed"))
        }

        ImportedWifiNetworksResult(
            restoredCount = response.optInt("restoredCount", 0),
            skippedCount = response.optInt("skippedCount", 0),
            failedCount = response.optInt("failedCount", 0)
        )
    }

    companion object {
        const val WIFI_NETWORKS_FILE_NAME = "wifi_networks.json"
        const val WIFI_NETWORKS_RELATIVE_STAGING_PATH = "device-data/wifi-networks"
    }
}
