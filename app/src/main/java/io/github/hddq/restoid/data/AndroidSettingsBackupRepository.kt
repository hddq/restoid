package io.github.hddq.restoid.data

import android.content.Context
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ExportedAndroidSettingsResult(
    val settingCount: Int,
    val categories: List<String>,
    val categoryCounts: Map<String, Int>,
    val totalSizeBytes: Long,
    val outputDir: File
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

    suspend fun hasLineageSettings(): Boolean = withContext(Dispatchers.IO) {
        if (!hasBridgeAccess()) return@withContext false
        runCatching {
            bridgeClient.withBridge { bridge -> bridge.hasLineageSettings() }
        }.getOrDefault(false)
    }

    suspend fun exportSettings(
        outputDir: File,
        selectAllCategories: Boolean = true,
        selectedCategoryKeys: Set<String> = emptySet(),
        shouldStop: () -> Boolean = { false }
    ): ExportedAndroidSettingsResult = withContext(Dispatchers.IO) {
        if (!hasBridgeAccess()) {
            throw IllegalStateException("Root or Shizuku access is required to back up Android settings")
        }
        if (shouldStop()) {
            throw IllegalStateException("Android settings export cancelled")
        }

        val targetCategories = if (selectAllCategories) {
            AndroidSettingsCategory.allKeys
        } else {
            selectedCategoryKeys.filterTo(linkedSetOf()) { AndroidSettingsCategory.fromKey(it) != null }
        }
        if (targetCategories.isEmpty()) {
            throw IllegalStateException("No Android settings categories selected")
        }

        outputDir.deleteRecursively()
        if (!outputDir.mkdirs() && !outputDir.isDirectory) {
            throw IllegalStateException("Failed to create Android settings staging directory: ${outputDir.absolutePath}")
        }

        val requestJson = JSONObject().apply {
            put("userId", currentAndroidUserId())
            put("categories", JSONArray(targetCategories.toList()))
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
        val outFile = File(outputDir, SETTINGS_FILE_NAME)
        outFile.writeText(json.encodeToString(AndroidSettingsBackupPayload.serializer(), payload))

        val categoryCounts = payload.entries
            .groupingBy { it.category }
            .eachCount()
            .toSortedMap()

        ExportedAndroidSettingsResult(
            settingCount = payload.entries.size,
            categories = categoryCounts.keys.toList(),
            categoryCounts = categoryCounts,
            totalSizeBytes = outFile.length(),
            outputDir = outputDir
        )
    }

    suspend fun importSettings(
        inputDir: File,
        selectAllCategories: Boolean = true,
        selectedCategoryKeys: Set<String> = emptySet(),
        shouldStop: () -> Boolean = { false }
    ): ImportedAndroidSettingsResult = withContext(Dispatchers.IO) {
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

        val targetCategories = if (selectAllCategories) {
            AndroidSettingsCategory.allKeys
        } else {
            selectedCategoryKeys.filterTo(linkedSetOf()) { AndroidSettingsCategory.fromKey(it) != null }
        }
        if (targetCategories.isEmpty()) {
            return@withContext ImportedAndroidSettingsResult(restoredCount = 0, skippedCount = 0, failedCount = 0)
        }

        val wrapper = JSONObject().apply {
            put("userId", currentAndroidUserId())
            put("payload", inputFile.readText())
            put("categories", JSONArray(targetCategories.toList()))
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
        private const val PER_USER_RANGE = 100_000
        const val SETTINGS_FILE_NAME = "settings.json"
        const val SETTINGS_RELATIVE_STAGING_PATH = "device-data/android-settings"

        fun currentAndroidUserId(): Int = Process.myUid() / PER_USER_RANGE
    }
}
