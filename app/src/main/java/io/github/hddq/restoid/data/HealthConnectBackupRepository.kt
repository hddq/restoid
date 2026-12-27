package io.github.hddq.restoid.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import io.github.hddq.restoid.util.DeviceUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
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

class HealthConnectFileProvider : FileProvider()

class HealthConnectBackupRepository(
    private val context: Context,
    private val bridgeClient: HealthConnectBridgeClient = DefaultHealthConnectBridgeClient(context),
    private val inspectDatabase: (File) -> Pair<Int, Int> = HealthConnectBackupBridgeImpl::inspectExportedDatabase,
    private val contentUriProvider: (File) -> String = { file ->
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file).toString()
    },
    private val grantUriPermission: (String, Int) -> Unit = { uri, flags ->
        context.grantUriPermission(SYSTEM_SERVER_PACKAGE, Uri.parse(uri), flags)
    },
    private val revokeUriPermission: (String, Int) -> Unit = { uri, flags ->
        context.revokeUriPermission(SYSTEM_SERVER_PACKAGE, Uri.parse(uri), flags)
    },
    private val isEnvironmentSupported: () -> Boolean = ::isSupportedEnvironment,
    private val userIdProvider: () -> Int = DeviceUtils::currentUserId
) {

    private val currentUserId: Int
        get() = userIdProvider()

    fun hasBridgeAccess(): Boolean =
        isEnvironmentSupported() && bridgeClient.isAvailable()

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
            throw IllegalStateException("Root or Shizuku access is required to back up Health Connect data")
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
        bridgeClient.withBridge { bridge ->
            if (bridge.isRootProcess()) {
                val rawResult = runBridgeCallWithCancellation(bridge, shouldStop) {
                    bridge.exportToDirectory(outputDir.absolutePath, userId)
                }
                val json = Json.parseToJsonElement(rawResult).jsonObject
                if (json["ok"]?.jsonPrimitive?.booleanOrNull != true) {
                    throw IllegalStateException(
                        json["error"]?.jsonPrimitive?.contentOrNull ?: "Health Connect export failed"
                    )
                }
                ExportedHealthConnectResult(
                    recordCount = json["recordCount"]?.jsonPrimitive?.intOrNull ?: 0,
                    chunkCount = json["chunkCount"]?.jsonPrimitive?.intOrNull ?: 0,
                    hcVersion = json["hcVersion"]?.jsonPrimitive?.intOrNull ?: 0,
                    totalSizeBytes = json["totalSizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                    outputDir = outputDir
                )
            } else {
                exportViaContentUri(bridge, outputDir, userId, shouldStop)
            }
        }
    }

    suspend fun importHealthConnect(
        inputDir: File,
        shouldStop: () -> Boolean = { false }
    ): ImportedHealthConnectResult = withContext(Dispatchers.IO) {
        if (!hasBridgeAccess()) {
            throw IllegalStateException("Root or Shizuku access is required to restore Health Connect data")
        }
        if (shouldStop()) {
            throw IllegalStateException(HealthConnectBackupBridgeImpl.ERR_CANCELLED)
        }

        val userId = currentUserId
        bridgeClient.withBridge { bridge ->
            if (bridge.isRootProcess()) {
                val rawResult = runBridgeCallWithCancellation(bridge, shouldStop) {
                    bridge.importFromDirectory(inputDir.absolutePath, userId)
                }
                val json = Json.parseToJsonElement(rawResult).jsonObject
                if (json["ok"]?.jsonPrimitive?.booleanOrNull != true) {
                    throw IllegalStateException(
                        json["error"]?.jsonPrimitive?.contentOrNull ?: "Health Connect restore failed"
                    )
                }
                ImportedHealthConnectResult(
                    restoredCount = json["restoredCount"]?.jsonPrimitive?.intOrNull ?: 0,
                    failedCount = json["failedCount"]?.jsonPrimitive?.intOrNull ?: 0
                )
            } else {
                importViaContentUri(bridge, inputDir, userId, shouldStop)
            }
        }
    }

    private suspend fun exportViaContentUri(
        bridge: io.github.hddq.restoid.healthconnect.IHealthConnectBackupBridge,
        outputDir: File,
        userId: Int,
        shouldStop: () -> Boolean
    ): ExportedHealthConnectResult {
        val transferDir = File(context.cacheDir, HEALTH_CONNECT_TRANSFER_RELATIVE_PATH)
        if (!transferDir.exists() && !transferDir.mkdirs()) {
            throw IllegalStateException("Failed to create Health Connect transfer directory: ${transferDir.absolutePath}")
        }
        val transferZip = File(transferDir, "export_${System.currentTimeMillis()}.zip")
        if (transferZip.exists()) transferZip.delete()
        if (!transferZip.createNewFile()) {
            throw IllegalStateException("Failed to create Health Connect transfer file: ${transferZip.absolutePath}")
        }

        val grantFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val contentUri = contentUriProvider(transferZip)
        try {
            grantUriPermission(contentUri, grantFlags)
            val rawResult = try {
                runBridgeCallWithCancellation(bridge, shouldStop) {
                    bridge.exportToContentUri(contentUri, userId)
                }
            } finally {
                try {
                    revokeUriPermission(contentUri, grantFlags)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }

            val json = Json.parseToJsonElement(rawResult).jsonObject
            if (json["ok"]?.jsonPrimitive?.booleanOrNull != true) {
                throw IllegalStateException(
                    json["error"]?.jsonPrimitive?.contentOrNull ?: "Health Connect export failed"
                )
            }

            if (!transferZip.isFile || transferZip.length() == 0L) {
                throw IllegalStateException("Health Connect export produced an empty archive")
            }

            val destDbFile = File(outputDir, HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME)
            val extracted = extractSingleZipEntry(
                zipFile = transferZip,
                targetEntryName = HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME,
                destFile = destDbFile,
                shouldStop = shouldStop
            )
            if (!extracted) {
                destDbFile.delete()
                if (shouldStop()) {
                    throw IllegalStateException(HealthConnectBackupBridgeImpl.ERR_CANCELLED)
                }
                throw IllegalStateException(
                    "Health Connect export archive is missing ${HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME}"
                )
            }

            val (dbVersion, recordCount) = inspectDatabase(destDbFile)
            if (shouldStop()) {
                destDbFile.delete()
                throw IllegalStateException(HealthConnectBackupBridgeImpl.ERR_CANCELLED)
            }
            val populatedRecordTypes = json["populatedRecordTypes"]?.jsonPrimitive?.intOrNull ?: 0
            if (recordCount == 0 && populatedRecordTypes > 0) {
                destDbFile.delete()
                throw IllegalStateException(
                    "Health Connect produced an empty export although it reports data for " +
                        "$populatedRecordTypes record type(s)"
                )
            }

            val manifest = buildJsonObject {
                put("formatVersion", HealthConnectBackupBridgeImpl.FORMAT_VERSION)
                put("dbVersion", dbVersion)
                put("recordCount", recordCount)
                put("dbSizeBytes", destDbFile.length())
            }
            val manifestFile = File(outputDir, HealthConnectBackupBridgeImpl.MANIFEST_FILE_NAME)
            manifestFile.writeText(prettyJson.encodeToString(manifest))

            val totalSizeBytes = outputDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
            return ExportedHealthConnectResult(
                recordCount = recordCount,
                chunkCount = 1,
                hcVersion = dbVersion,
                totalSizeBytes = totalSizeBytes,
                outputDir = outputDir
            )
        } finally {
            transferZip.delete()
        }
    }

    private suspend fun importViaContentUri(
        bridge: io.github.hddq.restoid.healthconnect.IHealthConnectBackupBridge,
        inputDir: File,
        userId: Int,
        shouldStop: () -> Boolean
    ): ImportedHealthConnectResult {
        val dbFile = File(inputDir, HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME)
        if (!dbFile.isFile) {
            throw IllegalStateException(
                "Health Connect backup database (${HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME}) is missing"
            )
        }

        val manifestFile = File(inputDir, HealthConnectBackupBridgeImpl.MANIFEST_FILE_NAME)
        val expectedRecords = if (manifestFile.isFile) {
            runCatching {
                Json.parseToJsonElement(manifestFile.readText()).jsonObject["recordCount"]
                    ?.jsonPrimitive?.intOrNull ?: 0
            }.getOrDefault(0)
        } else {
            0
        }

        val transferDir = File(context.cacheDir, HEALTH_CONNECT_TRANSFER_RELATIVE_PATH)
        if (!transferDir.exists() && !transferDir.mkdirs()) {
            throw IllegalStateException("Failed to create Health Connect transfer directory: ${transferDir.absolutePath}")
        }
        val transferZip = File(transferDir, "import_${System.currentTimeMillis()}.zip")
        if (transferZip.exists()) transferZip.delete()

        val grantFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            if (!zipSingleEntry(dbFile, HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME, transferZip, shouldStop)) {
                throw IllegalStateException(HealthConnectBackupBridgeImpl.ERR_CANCELLED)
            }
            val contentUri = contentUriProvider(transferZip)
            grantUriPermission(contentUri, grantFlags)
            val rawResult = try {
                runBridgeCallWithCancellation(bridge, shouldStop) {
                    bridge.importFromContentUri(contentUri, userId)
                }
            } finally {
                try {
                    revokeUriPermission(contentUri, grantFlags)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }

            val json = Json.parseToJsonElement(rawResult).jsonObject
            if (json["ok"]?.jsonPrimitive?.booleanOrNull != true) {
                throw IllegalStateException(
                    json["error"]?.jsonPrimitive?.contentOrNull ?: "Health Connect restore failed"
                )
            }

            return ImportedHealthConnectResult(
                restoredCount = expectedRecords,
                failedCount = 0
            )
        } finally {
            transferZip.delete()
        }
    }

    private suspend fun <T> runBridgeCallWithCancellation(
        bridge: io.github.hddq.restoid.healthconnect.IHealthConnectBackupBridge,
        shouldStop: () -> Boolean,
        call: () -> T
    ): T = coroutineScope {
        val parentJob = coroutineContext.job
        val cancelWatcher = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (parentJob.isCancelled) {
                    try {
                        bridge.cancelCurrentOperation()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
            }
        }
        try {
            if (shouldStop()) {
                bridge.cancelCurrentOperation()
                throw IllegalStateException(HealthConnectBackupBridgeImpl.ERR_CANCELLED)
            }
            call()
        } finally {
            cancelWatcher.cancel()
        }
    }

    companion object {
        private const val SYSTEM_SERVER_PACKAGE = "android"
        private val prettyJson = Json { prettyPrint = true }

        /**
         * Health Connect export/import requires Android 16 (API 36 / Baklava) or newer.
         *
         * On AOSP Android 14/15 builds without Google Play System (Mainline APEX) updates
         * (e.g. LineageOS 22.2), `Flags.exportImport()` is compiled as `false`, leaving
         * `HealthConnectServiceImpl.mImportManager == null` so `runImport()` silently
         * returns without invoking its callback. Android 16+ enables export/import in AOSP
         * by default.
         */
        const val MIN_SUPPORTED_SDK = Build.VERSION_CODES.BAKLAVA

        const val HEALTH_CONNECT_MANIFEST_FILE_NAME = HealthConnectBackupBridgeImpl.MANIFEST_FILE_NAME
        const val HEALTH_CONNECT_RELATIVE_STAGING_PATH = "device-data/health-connect"
        internal const val HEALTH_CONNECT_TRANSFER_RELATIVE_PATH = "device-data/health-connect-transfer"

        fun isSupportedSdk(): Boolean = Build.VERSION.SDK_INT >= MIN_SUPPORTED_SDK

        fun isSupportedEnvironment(): Boolean =
            isSupportedSdk() && DeviceUtils.currentUserId() == 0

        internal fun zipSingleEntry(
            sourceFile: File,
            entryName: String,
            destZip: File,
            shouldStop: () -> Boolean = { false }
        ): Boolean {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(destZip))).use { zos ->
                zos.setLevel(Deflater.NO_COMPRESSION)
                zos.putNextEntry(ZipEntry(entryName))
                BufferedInputStream(FileInputStream(sourceFile)).use { fis ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (shouldStop()) return false
                        val read = fis.read(buf)
                        if (read <= 0) break
                        zos.write(buf, 0, read)
                    }
                }
                zos.closeEntry()
            }
            return !shouldStop()
        }

        internal fun extractSingleZipEntry(
            zipFile: File,
            targetEntryName: String,
            destFile: File,
            shouldStop: () -> Boolean = { false }
        ): Boolean {
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                while (true) {
                    if (shouldStop()) return false
                    val entry = zis.nextEntry ?: break
                    val normalizedName = entry.name.substringAfterLast('/')
                    if (!entry.isDirectory && normalizedName == targetEntryName) {
                        BufferedOutputStream(FileOutputStream(destFile)).use { fos ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                if (shouldStop()) return false
                                val read = zis.read(buf)
                                if (read <= 0) break
                                fos.write(buf, 0, read)
                            }
                        }
                        return !shouldStop() && destFile.isFile && destFile.length() > 0L
                    }
                }
            }
            return false
        }
    }
}
