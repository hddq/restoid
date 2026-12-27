package io.github.hddq.restoid.data

import android.content.Context
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class WifiNetworkEntry(
    val ssid: String,
    val securityType: String,
    val preSharedKey: String? = null,
    val hiddenSsid: Boolean = false,
    val metered: Boolean = false,
    val autoJoin: Boolean = true,
    val shared: Boolean = true,
    val macRandomization: String? = null
)

@Serializable
data class WifiNetworksBackupPayload(
    val formatVersion: Int = FORMAT_VERSION,
    val sdkInt: Int = 0,
    val deviceModel: String = "",
    val networks: List<WifiNetworkEntry> = emptyList(),
    val skippedCount: Int = 0
) {
    companion object {
        const val FORMAT_VERSION = 1
    }
}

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

class WifiNetworksBackupRepository internal constructor(
    private val bridgeClient: PrivilegedBridgeClient
) {
    constructor(
        context: Context,
        bridgeClient: PrivilegedBridgeClient = DefaultPrivilegedBridgeClient(context)
    ) : this(bridgeClient = bridgeClient)

    fun hasBridgeAccess(): Boolean = bridgeClient.isAvailable()

    suspend fun exportWifiNetworks(
        outputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ExportedWifiNetworksResult {
        val result = PrivilegedJsonBackupHelper.exportPayload(
            bridgeClient = bridgeClient,
            label = LABEL,
            outputDir = outputDir,
            fileName = WIFI_NETWORKS_FILE_NAME,
            serializer = WifiNetworksBackupPayload.serializer(),
            shouldStop = shouldStop,
            bridgeCall = { bridge -> bridge.exportWifiNetworks() }
        )
        return ExportedWifiNetworksResult(
            networkCount = result.payload.networks.size,
            skippedCount = result.payload.skippedCount,
            totalSizeBytes = result.outputFile.length(),
            outputDir = outputDir
        )
    }

    suspend fun importWifiNetworks(
        inputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ImportedWifiNetworksResult {
        val counts = PrivilegedJsonBackupHelper.importPayload(
            bridgeClient = bridgeClient,
            label = LABEL,
            inputDir = inputDir,
            fileName = WIFI_NETWORKS_FILE_NAME,
            shouldStop = shouldStop,
            bridgeCall = { bridge, payloadText -> bridge.importWifiNetworks(payloadText) }
        )
        return ImportedWifiNetworksResult(
            restoredCount = counts.restoredCount,
            skippedCount = counts.skippedCount,
            failedCount = counts.failedCount
        )
    }

    companion object {
        private const val LABEL = "Wi-Fi networks"
        const val WIFI_NETWORKS_FILE_NAME = "wifi_networks.json"
        const val WIFI_NETWORKS_RELATIVE_STAGING_PATH = "device-data/wifi-networks"
    }
}
