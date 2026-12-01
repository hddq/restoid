package io.github.hddq.restoid.data

import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Parcelable
import android.os.Process
import android.os.UserHandle
import android.system.Os
import android.util.Log
import io.github.hddq.restoid.healthconnect.IHealthConnectBackupBridge
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Privileged bridge for lossless, reboot-free Health Connect backup and restore.
 *
 * Backup takes an atomic SQLite snapshot (`VACUUM INTO`) of Health Connect's database
 * (avoiding AOSP's `getChangesForBackup` 508 KB oneway Binder `TransactionTooLargeException`
 * bug on large record pages). Restore zips `health_connect_export.db` and invokes
 * `IHealthConnectService.runImport`, which merges records, app origins, and priorities
 * live inside `system_server` with automatic schema migration.
 */
class HealthConnectBackupBridgeImpl : IHealthConnectBackupBridge.Stub() {

    private val cancelled = AtomicBoolean(false)

    override fun cancelCurrentOperation() {
        cancelled.set(true)
    }

    override fun isSupported(): Boolean {
        return runCatching {
            val svc = getHealthConnectService() ?: return false
            svc.javaClass.getMethod(
                "runImport",
                UserHandle::class.java,
                Uri::class.java,
                Class.forName(CB_EMPTY)
            )
            File(HC_DB_PATH).isFile
        }.getOrElse { e ->
            Log.w(TAG, "Health Connect backup bridge not supported: ${e.message}")
            false
        }
    }

    override fun exportToDirectory(outputDirPath: String): String {
        cancelled.set(false)
        return try {
            val srcDbFile = File(HC_DB_PATH)
            if (!srcDbFile.isFile) {
                return errorJson("Health Connect database not found at $HC_DB_PATH")
            }

            val outDir = File(outputDirPath)
            outDir.deleteRecursively()
            if (!outDir.mkdirs() && !outDir.isDirectory) {
                return errorJson("Failed to create staging directory: $outputDirPath")
            }

            if (cancelled.get()) return errorJson(ERR_CANCELLED)

            val destDbFile = File(outDir, EXPORT_DB_FILE_NAME)
            snapshotSqliteDatabase(srcDbFile, destDbFile)
            if (cancelled.get()) return errorJson(ERR_CANCELLED)

            destDbFile.setReadable(true, false)

            val (dbVersion, recordCount) = inspectExportedDatabase(destDbFile)
            if (cancelled.get()) return errorJson(ERR_CANCELLED)

            val manifest = JSONObject().apply {
                put("formatVersion", FORMAT_VERSION)
                put("dbVersion", dbVersion)
                put("recordCount", recordCount)
                put("dbSizeBytes", destDbFile.length())
            }
            val manifestFile = File(outDir, MANIFEST_FILE_NAME)
            manifestFile.writeText(manifest.toString(2))
            manifestFile.setReadable(true, false)
            outDir.setReadable(true, false)
            outDir.setExecutable(true, false)

            val totalSizeBytes = outDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L

            JSONObject().apply {
                put("ok", true)
                put("hcVersion", dbVersion)
                put("recordCount", recordCount)
                put("chunkCount", 1)
                put("totalSizeBytes", totalSizeBytes)
            }.toString()
        } catch (t: Throwable) {
            Log.e(TAG, "Health Connect export failed", t)
            errorJson(t.message ?: t.javaClass.simpleName)
        }
    }

    override fun importFromDirectory(inputDirPath: String): String {
        cancelled.set(false)
        var stagedZip: File? = null
        return try {
            val svc = getHealthConnectService()
                ?: return errorJson("Health Connect system service not available")

            val inDir = File(inputDirPath)
            val dbFile = File(inDir, EXPORT_DB_FILE_NAME)
            if (!dbFile.isFile) {
                return errorJson("Health Connect backup database ($EXPORT_DB_FILE_NAME) is missing")
            }

            val manifestFile = File(inDir, MANIFEST_FILE_NAME)
            val expectedRecords = if (manifestFile.isFile) {
                runCatching { JSONObject(manifestFile.readText()).optInt("recordCount", 0) }.getOrDefault(0)
            } else {
                0
            }

            if (cancelled.get()) return errorJson(ERR_CANCELLED)

            val exportImportDir = File(HC_EXPORT_IMPORT_DIR)
            if (!exportImportDir.isDirectory) {
                exportImportDir.mkdirs()
                runCatching { Os.chown(exportImportDir.absolutePath, SYSTEM_UID, SYSTEM_UID) }
                runCatching { Os.chmod(exportImportDir.absolutePath, 448) } // 0700
            }

            val zipFile = File(exportImportDir, STAGED_IMPORT_ZIP_NAME)
            stagedZip = zipFile
            zipFile.delete()
            zipSingleEntry(dbFile, EXPORT_DB_FILE_NAME, zipFile)

            Os.chown(zipFile.absolutePath, SYSTEM_UID, SYSTEM_UID)
            Os.chmod(zipFile.absolutePath, 384) // 0600
            runCatching {
                Runtime.getRuntime().exec(arrayOf("restorecon", zipFile.absolutePath)).waitFor()
            }

            if (cancelled.get()) return errorJson(ERR_CANCELLED)

            val userHandle = Process.myUserHandle()
            val uri = Uri.fromFile(zipFile)

            invokeAidlWithCallback(
                cbInterface = CB_EMPTY,
                resultParcelableClass = null
            ) { cb ->
                svc.javaClass.getMethod(
                    "runImport",
                    UserHandle::class.java,
                    Uri::class.java,
                    Class.forName(CB_EMPTY)
                ).invoke(svc, userHandle, uri, cb)
            }

            val importState = queryImportState(svc, userHandle)
            if (importState != 0) {
                val reason = when (importState) {
                    2 -> "Invalid Health Connect backup file"
                    3 -> "Backup database version is newer than this device's Health Connect version"
                    else -> "Health Connect import failed (state=$importState)"
                }
                return errorJson(reason)
            }

            JSONObject().apply {
                put("ok", true)
                put("restoredCount", expectedRecords)
                put("failedCount", 0)
            }.toString()
        } catch (t: Throwable) {
            Log.e(TAG, "Health Connect import failed", t)
            errorJson(t.message ?: t.javaClass.simpleName)
        } finally {
            stagedZip?.delete()
        }
    }

    private fun snapshotSqliteDatabase(srcDbFile: File, destDbFile: File) {
        destDbFile.delete()
        val vacuumSucceeded = runCatching {
            SQLiteDatabase.openDatabase(
                srcDbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            ).use { db ->
                db.execSQL("VACUUM INTO ?", arrayOf(destDbFile.absolutePath))
            }
            destDbFile.isFile && destDbFile.length() > 0L
        }.onFailure { e ->
            Log.w(TAG, "VACUUM INTO failed, falling back to direct copy: ${e.message}")
            destDbFile.delete()
        }.getOrDefault(false)

        if (!vacuumSucceeded) {
            FileInputStream(srcDbFile).use { input ->
                FileOutputStream(destDbFile).use { output ->
                    input.copyTo(output)
                }
            }
        }
    }

    private fun inspectExportedDatabase(dbFile: File): Pair<Int, Int> {
        return runCatching {
            SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            ).use { db ->
                val version = db.version
                var totalRecords = 0
                val recordTables = ArrayList<String>()
                db.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name LIKE '%_record_table'",
                    null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        recordTables.add(cursor.getString(0))
                    }
                }
                for (table in recordTables) {
                    runCatching {
                        db.rawQuery("SELECT COUNT(*) FROM \"$table\"", null).use { c ->
                            if (c.moveToFirst()) {
                                totalRecords += c.getInt(0)
                            }
                        }
                    }
                }
                version to totalRecords
            }
        }.getOrDefault(0 to 0)
    }

    private fun zipSingleEntry(sourceFile: File, entryName: String, destZip: File) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(destZip))).use { zos ->
            zos.putNextEntry(ZipEntry(entryName))
            BufferedInputStream(FileInputStream(sourceFile)).use { fis ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = fis.read(buf)
                    if (read <= 0) break
                    zos.write(buf, 0, read)
                }
            }
            zos.closeEntry()
        }
    }

    private fun queryImportState(svc: Any, userHandle: UserHandle): Int {
        return runCatching {
            val status = invokeAidlWithCallback(
                cbInterface = CB_IMPORT_STATUS,
                resultParcelableClass = CLS_IMPORT_STATUS
            ) { cb ->
                svc.javaClass.getMethod(
                    "getImportStatus",
                    UserHandle::class.java,
                    Class.forName(CB_IMPORT_STATUS)
                ).invoke(svc, userHandle, cb)
            } ?: return 0
            status.javaClass.getMethod("getDataImportState").invoke(status) as Int
        }.getOrElse { e ->
            Log.w(TAG, "Unable to query Health Connect import status: ${e.message}")
            0
        }
    }

    private fun getHealthConnectService(): Any? {
        val sm = Class.forName("android.os.ServiceManager")
        val binder = sm.getMethod("getService", String::class.java).invoke(null, "healthconnect") as IBinder?
            ?: return null
        val stub = Class.forName("android.health.connect.aidl.IHealthConnectService\$Stub")
        return stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
    }

    private fun invokeAidlWithCallback(
        cbInterface: String,
        resultParcelableClass: String?,
        invoke: (Any) -> Unit
    ): Any? {
        val out = AtomicReference<Any?>()
        val errOut = AtomicReference<String?>()
        val latch = CountDownLatch(1)

        val binder = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                return try {
                    when (code) {
                        FIRST_CALL_TRANSACTION -> {
                            data.enforceInterface(cbInterface)
                            if (resultParcelableClass == null) {
                                out.set(true)
                            } else {
                                out.set(readParcelable(data, resultParcelableClass))
                            }
                            latch.countDown()
                            true
                        }
                        FIRST_CALL_TRANSACTION + 1 -> {
                            data.enforceInterface(cbInterface)
                            val hasParcel = data.readInt()
                            val errCode = if (hasParcel != 0) data.readInt() else -1
                            val errMsg = if (hasParcel != 0) data.readString() else null
                            errOut.set("Health Connect error (code=$errCode): ${errMsg ?: "unknown"}")
                            latch.countDown()
                            true
                        }
                        else -> super.onTransact(code, data, reply, flags)
                    }
                } catch (t: Throwable) {
                    errOut.set(t.message ?: t.javaClass.simpleName)
                    latch.countDown()
                    false
                }
            }
        }

        val stub = Class.forName("$cbInterface\$Stub")
        val cbProxy = stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
        invoke(cbProxy)

        if (!latch.await(CALLBACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            throw IllegalStateException("Timed out waiting for Health Connect service response")
        }
        errOut.get()?.let { throw IllegalStateException(it) }
        return out.get()
    }

    @Suppress("UNCHECKED_CAST")
    private fun readParcelable(data: Parcel, className: String): Any? {
        if (data.readInt() == 0) return null
        val cls = Class.forName(className)
        val creator = cls.getField("CREATOR").get(null) as Parcelable.Creator<*>
        return creator.createFromParcel(data)
    }

    private fun errorJson(message: String): String =
        JSONObject().apply {
            put("ok", false)
            put("error", message)
        }.toString()

    companion object {
        private const val TAG = "HealthConnectBridge"
        private const val FORMAT_VERSION = 2
        private const val SYSTEM_UID = 1000
        private const val CALLBACK_TIMEOUT_SECONDS = 300L

        private const val HC_DB_PATH = "/data/system_ce/0/healthconnect/healthconnect.db"
        private const val HC_EXPORT_IMPORT_DIR = "/data/system_ce/0/healthconnect/export_import"
        private const val STAGED_IMPORT_ZIP_NAME = "restoid_import.zip"

        const val MANIFEST_FILE_NAME = "manifest.json"
        const val EXPORT_DB_FILE_NAME = "health_connect_export.db"
        const val ERR_CANCELLED = "Cancelled"

        private const val CB_EMPTY = "android.health.connect.aidl.IEmptyResponseCallback"
        private const val CB_IMPORT_STATUS = "android.health.connect.exportimport.IImportStatusCallback"
        private const val CLS_IMPORT_STATUS = "android.health.connect.exportimport.ImportStatus"
    }
}
