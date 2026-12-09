package io.github.hddq.restoid.data

import android.content.Context
import android.os.Build
import io.github.hddq.restoid.util.DeviceUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.json.JSONObject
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

class AndroidSettingsBackupRepository(
    context: Context,
    private val bridgeClient: PrivilegedBridgeClient = DefaultPrivilegedBridgeClient(context)
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun hasBridgeAccess(): Boolean = bridgeClient.isAvailable()

    suspend fun exportSettings(
        outputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ExportedAndroidSettingsResult = withContext(Dispatchers.IO) {
        if (!isSupportedSdk()) {
            throw IllegalStateException("Android settings backup requires Android 11 or newer")
        }
        if (!hasBridgeAccess()) {
            throw IllegalStateException("Root or Shizuku access is required to back up Android settings")
        }
        if (shouldStop()) {
            throw IllegalStateException("Android settings export cancelled")
        }

        outputDir.deleteRecursively()
        if (!outputDir.mkdirs() && !outputDir.isDirectory) {
            throw IllegalStateException("Failed to create Android settings staging directory: ${outputDir.absolutePath}")
        }

        val requestJson = JSONObject().apply {
            put("userId", DeviceUtils.currentUserId())
        }.toString()

        val rawResponse = bridgeClient.withBridge { bridge ->
            runPrivilegedBridgeCallWithCancellation(bridge, shouldStop) {
                bridge.exportSettings(requestJson)
            }
        }
        if (shouldStop()) {
            throw IllegalStateException("Android settings export cancelled")
        }

        val response = JSONObject(rawResponse)
        if (!response.optBoolean("ok", false)) {
            throw IllegalStateException(response.optString("error", "Android settings export failed"))
        }

        val payloadRaw = response.getString("payload")
        val payload = json.decodeFromString(AndroidSettingsBackupPayload.serializer(), payloadRaw)
        val skippedNamespaces = response.optJSONArray("skippedNamespaces")?.let { arr ->
            List(arr.length()) { index -> arr.optString(index) }.filter { it.isNotBlank() }
        }.orEmpty()
        val outFile = File(outputDir, SETTINGS_FILE_NAME)
        outFile.writeText(json.encodeToString(AndroidSettingsBackupPayload.serializer(), payload))

        ExportedAndroidSettingsResult(
            settingCount = payload.entries.size,
            totalSizeBytes = outFile.length(),
            outputDir = outputDir,
            skippedNamespaces = skippedNamespaces
        )
    }

    suspend fun importSettings(
        inputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ImportedAndroidSettingsResult = withContext(Dispatchers.IO) {
        if (!isSupportedSdk()) {
            throw IllegalStateException("Android settings restore requires Android 11 or newer")
        }
        if (!hasBridgeAccess()) {
            throw IllegalStateException("Root or Shizuku access is required to restore Android settings")
        }
        if (shouldStop()) {
            throw IllegalStateException("Android settings restore cancelled")
        }

        val inputFile = File(inputDir, SETTINGS_FILE_NAME)
        if (!inputFile.isFile) {
            throw IllegalStateException("Android settings backup file not found: ${inputFile.absolutePath}")
        }

        val wrapper = JSONObject().apply {
            put("userId", DeviceUtils.currentUserId())
            put("payload", inputFile.readText())
        }.toString()

        val rawResponse = bridgeClient.withBridge { bridge ->
            runPrivilegedBridgeCallWithCancellation(bridge, shouldStop) {
                bridge.importSettings(wrapper)
            }
        }
        if (shouldStop()) {
            throw IllegalStateException("Android settings restore cancelled")
        }

        val response = JSONObject(rawResponse)
        if (!response.optBoolean("ok", false)) {
            throw IllegalStateException(response.optString("error", "Android settings restore failed"))
        }

        ImportedAndroidSettingsResult(
            restoredCount = response.optInt("restoredCount", 0),
            skippedCount = response.optInt("skippedCount", 0),
            failedCount = response.optInt("failedCount", 0)
        )
    }

    companion object {
        const val MIN_SUPPORTED_SDK = Build.VERSION_CODES.R
        const val SETTINGS_FILE_NAME = "settings.json"
        const val SETTINGS_RELATIVE_STAGING_PATH = "device-data/android-settings"

        fun isSupportedSdk(): Boolean = Build.VERSION.SDK_INT >= MIN_SUPPORTED_SDK
    }
}
