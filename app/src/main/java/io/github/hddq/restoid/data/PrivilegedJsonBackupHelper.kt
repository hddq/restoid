package io.github.hddq.restoid.data

import io.github.hddq.restoid.privileged.IPrivilegedBridge
import io.github.hddq.restoid.util.LenientJson
import io.github.hddq.restoid.util.PrettyEncodeDefaultsJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

internal data class PrivilegedJsonExportResult<P>(
    val payload: P,
    val response: JsonObject,
    val outputFile: File
)

internal data class PrivilegedJsonImportCounts(
    val restoredCount: Int,
    val skippedCount: Int,
    val failedCount: Int
)

internal object PrivilegedJsonBackupHelper {
    suspend fun <P> exportPayload(
        bridgeClient: PrivilegedBridgeClient,
        label: String,
        outputDir: File,
        fileName: String,
        serializer: KSerializer<P>,
        shouldStop: () -> Boolean,
        preCheck: () -> Unit = {},
        bridgeCall: (IPrivilegedBridge) -> String
    ): PrivilegedJsonExportResult<P> = withContext(Dispatchers.IO) {
        preCheck()
        if (!bridgeClient.isAvailable()) {
            throw IllegalStateException("Root or Shizuku access is required to back up $label")
        }
        if (shouldStop()) {
            throw IllegalStateException("$label export cancelled")
        }

        outputDir.deleteRecursively()
        if (!outputDir.mkdirs() && !outputDir.isDirectory) {
            throw IllegalStateException("Failed to create $label staging directory: ${outputDir.absolutePath}")
        }

        val response = invokeAndParseResponse(
            bridgeClient = bridgeClient,
            shouldStop = shouldStop,
            cancelledMessage = "$label export cancelled",
            defaultErrorMessage = "$label export failed",
            bridgeCall = bridgeCall
        )

        val payloadRaw = response["payload"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalStateException("Missing payload in $label export response")
        val payload = PrettyEncodeDefaultsJson.decodeFromString(serializer, payloadRaw)
        val outFile = File(outputDir, fileName)
        outFile.writeText(PrettyEncodeDefaultsJson.encodeToString(serializer, payload))

        PrivilegedJsonExportResult(
            payload = payload,
            response = response,
            outputFile = outFile
        )
    }

    suspend fun importPayload(
        bridgeClient: PrivilegedBridgeClient,
        label: String,
        inputDir: File,
        fileName: String,
        shouldStop: () -> Boolean,
        preCheck: () -> Unit = {},
        bridgeCall: (IPrivilegedBridge, String) -> String
    ): PrivilegedJsonImportCounts = withContext(Dispatchers.IO) {
        preCheck()
        if (!bridgeClient.isAvailable()) {
            throw IllegalStateException("Root or Shizuku access is required to restore $label")
        }
        if (shouldStop()) {
            throw IllegalStateException("$label restore cancelled")
        }

        val inputFile = File(inputDir, fileName)
        if (!inputFile.isFile) {
            throw IllegalStateException("$label backup file not found: ${inputFile.absolutePath}")
        }

        val payloadText = inputFile.readText()
        val response = invokeAndParseResponse(
            bridgeClient = bridgeClient,
            shouldStop = shouldStop,
            cancelledMessage = "$label restore cancelled",
            defaultErrorMessage = "$label restore failed",
            bridgeCall = { bridge -> bridgeCall(bridge, payloadText) }
        )

        PrivilegedJsonImportCounts(
            restoredCount = response["restoredCount"]?.jsonPrimitive?.intOrNull ?: 0,
            skippedCount = response["skippedCount"]?.jsonPrimitive?.intOrNull ?: 0,
            failedCount = response["failedCount"]?.jsonPrimitive?.intOrNull ?: 0
        )
    }

    private suspend fun invokeAndParseResponse(
        bridgeClient: PrivilegedBridgeClient,
        shouldStop: () -> Boolean,
        cancelledMessage: String,
        defaultErrorMessage: String,
        bridgeCall: (IPrivilegedBridge) -> String
    ): JsonObject {
        val rawResponse = bridgeClient.withBridge { bridge ->
            runPrivilegedBridgeCallWithCancellation(bridge, shouldStop) {
                bridgeCall(bridge)
            }
        }
        if (shouldStop()) {
            throw IllegalStateException(cancelledMessage)
        }
        val response = LenientJson.parseToJsonElement(rawResponse).jsonObject
        if (response["ok"]?.jsonPrimitive?.booleanOrNull != true) {
            val error = response["error"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotEmpty() }
                ?: defaultErrorMessage
            throw IllegalStateException(error)
        }
        return response
    }
}
