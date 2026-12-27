package io.github.hddq.restoid.data

import android.content.Context
import android.os.Build
import io.github.hddq.restoid.util.DeviceUtils
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

data class ExportedAndroidSettingsResult(
    val settingCount: Int,
    val totalSizeBytes: Long,
    val outputDir: File,
    val skippedNamespaces: List<String> = emptyList()
)

data class ImportedAndroidSettingsResult(
    val restoredCount: Int,
    val skippedCount: Int,
    val failedCount: Int
)

class AndroidSettingsBackupRepository internal constructor(
    private val bridgeClient: PrivilegedBridgeClient,
    private val isSdkSupported: () -> Boolean,
    private val userIdProvider: () -> Int
) {
    constructor(
        context: Context,
        bridgeClient: PrivilegedBridgeClient = DefaultPrivilegedBridgeClient(context)
    ) : this(
        bridgeClient = bridgeClient,
        isSdkSupported = ::isSupportedSdk,
        userIdProvider = DeviceUtils::currentUserId
    )

    fun hasBridgeAccess(): Boolean = bridgeClient.isAvailable()

    suspend fun exportSettings(
        outputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ExportedAndroidSettingsResult {
        val result = PrivilegedJsonBackupHelper.exportPayload(
            bridgeClient = bridgeClient,
            label = LABEL,
            outputDir = outputDir,
            fileName = SETTINGS_FILE_NAME,
            serializer = AndroidSettingsBackupPayload.serializer(),
            shouldStop = shouldStop,
            preCheck = {
                if (!isSdkSupported()) {
                    throw IllegalStateException("Android settings backup requires Android 11 or newer")
                }
            },
            bridgeCall = { bridge ->
                val requestJson = buildJsonObject {
                    put("userId", userIdProvider())
                }.toString()
                bridge.exportSettings(requestJson)
            }
        )
        val skippedNamespaces = (result.response["skippedNamespaces"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank) }
            .orEmpty()
        return ExportedAndroidSettingsResult(
            settingCount = result.payload.entries.size,
            totalSizeBytes = result.outputFile.length(),
            outputDir = outputDir,
            skippedNamespaces = skippedNamespaces
        )
    }

    suspend fun importSettings(
        inputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ImportedAndroidSettingsResult {
        val counts = PrivilegedJsonBackupHelper.importPayload(
            bridgeClient = bridgeClient,
            label = LABEL,
            inputDir = inputDir,
            fileName = SETTINGS_FILE_NAME,
            shouldStop = shouldStop,
            preCheck = {
                if (!isSdkSupported()) {
                    throw IllegalStateException("Android settings restore requires Android 11 or newer")
                }
            },
            bridgeCall = { bridge, payloadText ->
                val wrapper = buildJsonObject {
                    put("userId", userIdProvider())
                    put("payload", payloadText)
                }.toString()
                bridge.importSettings(wrapper)
            }
        )
        return ImportedAndroidSettingsResult(
            restoredCount = counts.restoredCount,
            skippedCount = counts.skippedCount,
            failedCount = counts.failedCount
        )
    }

    companion object {
        private const val LABEL = "Android settings"
        const val MIN_SUPPORTED_SDK = Build.VERSION_CODES.R
        const val SETTINGS_FILE_NAME = "settings.json"
        const val SETTINGS_RELATIVE_STAGING_PATH = "device-data/android-settings"

        fun isSupportedSdk(): Boolean = Build.VERSION.SDK_INT >= MIN_SUPPORTED_SDK
    }
}
