package io.github.hddq.restoid.data

import android.content.AttributionSource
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
import java.util.zip.Deflater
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

    override fun destroy() {
        // No-op: RootService lifecycle is managed by libsu.
    }

    override fun cancelCurrentOperation() {
        cancelled.set(true)
    }

    override fun isRootProcess(): Boolean = Process.myUid() == 0

    override fun isSupported(userId: Int): Boolean {
        if (userId != 0) return false
        return runCatching {
            val svc = getHealthConnectService() ?: return false
            svc.javaClass.getMethod(
                "runImport",
                UserHandle::class.java,
                Uri::class.java,
                Class.forName(CB_EMPTY)
            )
            if (isRootProcess()) {
                File(hcDbPath(userId)).isFile
            } else {
                svc.javaClass.getMethod(
                    "runImmediateExport",
                    Uri::class.java,
                    Class.forName(CB_EMPTY)
                )
                svc.javaClass.getMethod(
                    "configureScheduledExport",
                    Class.forName(CLS_SCHEDULED_EXPORT_SETTINGS),
                    UserHandle::class.java
                )
                true
            }
        }.getOrElse { e ->
            Log.w(TAG, "Health Connect backup bridge not supported: ${e.message}")
            false
        }
    }

    override fun exportToDirectory(outputDirPath: String, userId: Int): String {
        cancelled.set(false)
        return try {
            if (userId != 0) return errorJson(ERR_PRIMARY_USER_ONLY)

            val srcDbPath = hcDbPath(userId)
            val srcDbFile = File(srcDbPath)
            if (!srcDbFile.isFile) {
                return errorJson("Health Connect database not found at $srcDbPath")
            }

            val outDir = File(outputDirPath)
            if (!outDir.isDirectory) {
                return errorJson("Staging directory does not exist: $outputDirPath")
            }
            val dirStat = Os.stat(outDir.absolutePath)

            if (cancelled.get()) return errorJson(ERR_CANCELLED)

            val destDbFile = File(outDir, EXPORT_DB_FILE_NAME)
            snapshotSqliteDatabase(srcDbFile, destDbFile)
            if (cancelled.get()) {
                destDbFile.delete()
                return errorJson(ERR_CANCELLED)
            }

            Os.chown(destDbFile.absolutePath, dirStat.st_uid, dirStat.st_gid)
            Os.chmod(destDbFile.absolutePath, 384) // 0600

            val (dbVersion, recordCount) = inspectExportedDatabase(destDbFile)
            if (cancelled.get()) {
                destDbFile.delete()
                return errorJson(ERR_CANCELLED)
            }

            val manifest = JSONObject().apply {
                put("formatVersion", FORMAT_VERSION)
                put("dbVersion", dbVersion)
                put("recordCount", recordCount)
                put("dbSizeBytes", destDbFile.length())
            }
            val manifestFile = File(outDir, MANIFEST_FILE_NAME)
            manifestFile.writeText(manifest.toString(2))
            Os.chown(manifestFile.absolutePath, dirStat.st_uid, dirStat.st_gid)
            Os.chmod(manifestFile.absolutePath, 384) // 0600
            copySelinuxContext(outDir, destDbFile, manifestFile)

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

    override fun exportToContentUri(contentUriString: String, userId: Int): String {
        cancelled.set(false)
        var configuredTemporaryExport = false
        var svcRef: Any? = null
        var userHandleRef: UserHandle? = null
        return try {
            if (userId != 0) return errorJson(ERR_PRIMARY_USER_ONLY)
            if (cancelled.get()) return errorJson(ERR_CANCELLED)

            val svc = getHealthConnectService()
                ?: return errorJson("Health Connect system service not available")
            val userHandle = UserHandle.getUserHandleForUid(userId * PER_USER_RANGE)
            svcRef = svc
            userHandleRef = userHandle

            val existingPeriod = queryScheduledExportPeriodInDays(svc, userHandle)
                ?: return errorJson("Unable to verify Health Connect scheduled export settings")
            if (existingPeriod > 0) {
                return errorJson(ERR_SCHEDULED_EXPORT_ACTIVE)
            }

            val uri = Uri.parse(contentUriString)
            val configureMethod = svc.javaClass.getMethod(
                "configureScheduledExport",
                Class.forName(CLS_SCHEDULED_EXPORT_SETTINGS),
                UserHandle::class.java
            )
            val runImmediateExportMethod = svc.javaClass.getMethod(
                "runImmediateExport",
                Uri::class.java,
                Class.forName(CB_EMPTY)
            )

            if (cancelled.get()) return errorJson(ERR_CANCELLED)

            // Health Connect's own export can silently produce an empty database; capture which
            // record types hold data beforehand so the caller can reject such an export.
            val populatedRecordTypes = queryPopulatedRecordTypeCount(svc)
            Log.i(TAG, "Health Connect reports data for $populatedRecordTypes record type(s) before export")

            val settings = createScheduledExportSettings(uri, periodInDays = 0)
            configureMethod.invoke(svc, settings, userHandle)
            configuredTemporaryExport = true
            // configureScheduledExport queues a task on Health Connect's single-threaded internal
            // executor that may delete export_import/health_connect_export.db. If it runs while
            // runImmediateExport copies and reopens that file, Health Connect exports a fresh empty
            // database. getHealthConnectDataState replies from the same executor, so once it replies
            // the delete has finished.
            awaitInternalTasks(svc)

            if (cancelled.get()) return errorJson(ERR_CANCELLED)

            invokeAidlWithCallback(
                cbInterface = CB_EMPTY,
                resultParcelableClass = null
            ) { cb ->
                runImmediateExportMethod.invoke(svc, uri, cb)
            }

            if (cancelled.get()) return errorJson(ERR_CANCELLED)

            JSONObject().apply {
                put("ok", true)
                if (populatedRecordTypes != null) put("populatedRecordTypes", populatedRecordTypes)
            }.toString()
        } catch (t: Throwable) {
            val cause = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
            Log.e(TAG, "Health Connect content URI export failed", cause)
            errorJson(cause.message ?: cause.javaClass.simpleName)
        } finally {
            if (configuredTemporaryExport) {
                val svc = svcRef
                val userHandle = userHandleRef
                if (svc != null && userHandle != null) {
                    try {
                        svc.javaClass.getMethod(
                            "configureScheduledExport",
                            Class.forName(CLS_SCHEDULED_EXPORT_SETTINGS),
                            UserHandle::class.java
                        ).invoke(svc, null, userHandle)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    override fun importFromDirectory(inputDirPath: String, userId: Int): String {
        cancelled.set(false)
        var stagedZip: File? = null
        return try {
            if (userId != 0) return errorJson(ERR_PRIMARY_USER_ONLY)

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

            val exportImportDir = File(hcExportImportDir(userId))
            if (!exportImportDir.isDirectory) {
                exportImportDir.mkdirs()
                try {
                    Os.chown(exportImportDir.absolutePath, SYSTEM_UID, SYSTEM_UID)
                } catch (_: Exception) {
                }
                try {
                    Os.chmod(exportImportDir.absolutePath, 448) // 0700
                } catch (_: Exception) {
                }
            }

            val zipFile = File(exportImportDir, STAGED_IMPORT_ZIP_NAME)
            stagedZip = zipFile
            zipFile.delete()
            if (!zipSingleEntry(dbFile, EXPORT_DB_FILE_NAME, zipFile)) {
                return errorJson(ERR_CANCELLED)
            }

            Os.chown(zipFile.absolutePath, SYSTEM_UID, SYSTEM_UID)
            Os.chmod(zipFile.absolutePath, 384) // 0600
            try {
                Runtime.getRuntime().exec(arrayOf("restorecon", zipFile.absolutePath)).waitFor()
            } catch (_: Exception) {
            }

            if (cancelled.get()) return errorJson(ERR_CANCELLED)

            val userHandle = UserHandle.getUserHandleForUid(userId * PER_USER_RANGE)
            val uri = Uri.fromFile(zipFile)

            runImportAndVerify(svc, userHandle, uri)?.let { return errorJson(it) }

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

    override fun importFromContentUri(contentUriString: String, userId: Int): String {
        cancelled.set(false)
        return try {
            if (userId != 0) return errorJson(ERR_PRIMARY_USER_ONLY)
            if (cancelled.get()) return errorJson(ERR_CANCELLED)

            val svc = getHealthConnectService()
                ?: return errorJson("Health Connect system service not available")

            val userHandle = UserHandle.getUserHandleForUid(userId * PER_USER_RANGE)
            val uri = Uri.parse(contentUriString)

            runImportAndVerify(svc, userHandle, uri)?.let { return errorJson(it) }

            JSONObject().apply {
                put("ok", true)
            }.toString()
        } catch (t: Throwable) {
            val cause = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
            Log.e(TAG, "Health Connect content URI import failed", cause)
            errorJson(cause.message ?: cause.javaClass.simpleName)
        }
    }

    private fun copySelinuxContext(referenceDir: File, vararg targets: File) {
        val selinux = runCatching { Class.forName("android.os.SELinux") }.getOrNull()
        val context = runCatching {
            selinux?.getMethod("getFileContext", String::class.java)
                ?.invoke(null, referenceDir.absolutePath) as? String
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return

        val setContext = runCatching {
            selinux?.getMethod("setFileContext", String::class.java, String::class.java)
        }.getOrNull()

        for (target in targets) {
            val applied = if (setContext != null) {
                runCatching { setContext.invoke(null, target.absolutePath, context) as? Boolean == true }
                    .getOrDefault(false)
            } else {
                false
            }
            if (!applied) {
                try {
                    Runtime.getRuntime().exec(arrayOf("chcon", context, target.absolutePath)).waitFor()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun snapshotSqliteDatabase(srcDbFile: File, destDbFile: File) {
        destDbFile.delete()
        SQLiteDatabase.openDatabase(
            srcDbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        ).use { db ->
            db.execSQL("VACUUM INTO ?", arrayOf(destDbFile.absolutePath))
        }
        if (!destDbFile.isFile || destDbFile.length() == 0L) {
            throw IllegalStateException("SQLite VACUUM INTO produced an empty snapshot")
        }
    }

    private fun zipSingleEntry(sourceFile: File, entryName: String, destZip: File): Boolean {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(destZip))).use { zos ->
            zos.setLevel(Deflater.NO_COMPRESSION)
            zos.putNextEntry(ZipEntry(entryName))
            BufferedInputStream(FileInputStream(sourceFile)).use { fis ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    if (cancelled.get()) return false
                    val read = fis.read(buf)
                    if (read <= 0) break
                    zos.write(buf, 0, read)
                }
            }
            zos.closeEntry()
        }
        return !cancelled.get()
    }

    private fun queryScheduledExportPeriodInDays(svc: Any, userHandle: UserHandle): Int? {
        return runCatching {
            val method = svc.javaClass.getMethod("getScheduledExportPeriodInDays", UserHandle::class.java)
            method.invoke(svc, userHandle) as? Int
        }.getOrNull()
    }

    /** Number of record types Health Connect reports as holding data, or null if it can't be queried. */
    private fun queryPopulatedRecordTypeCount(svc: Any): Int? = runCatching {
        val response = invokeServiceWithCallback(
            svc = svc,
            methodName = "queryAllRecordTypesInfo",
            cbInterface = CB_RECORD_TYPE_INFO,
            resultParcelableClass = CLS_RECORD_TYPE_INFO_RESPONSE
        ) as Parcelable
        // Re-serialize through the public Parcelable API instead of reading hidden fields:
        // [count, (recordType: Int, contributingPackages: List<String>)...]
        val parcel = Parcel.obtain()
        try {
            response.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            var populated = 0
            repeat(parcel.readInt()) {
                parcel.readInt()
                if (!parcel.createStringArrayList().isNullOrEmpty()) populated++
            }
            populated
        } finally {
            parcel.recycle()
        }
    }.onFailure { e ->
        Log.w(TAG, "Unable to query Health Connect record types: ${e.message}")
    }.getOrNull()

    private fun awaitInternalTasks(svc: Any) {
        try {
            invokeServiceWithCallback(
                svc = svc,
                methodName = "getHealthConnectDataState",
                cbInterface = CB_DATA_STATE,
                resultParcelableClass = null,
                timeoutSeconds = CALLBACK_TIMEOUT_SECONDS,
                abortOnCancel = true
            )
        } catch (e: NoSuchMethodException) {
            // Builds without this API keep the previous behavior. Timeouts and Health Connect
            // errors propagate, because the export would race with the pending delete.
            Log.w(TAG, "Health Connect internal task wait is unavailable: ${e.message}")
        } catch (e: ClassNotFoundException) {
            Log.w(TAG, "Health Connect internal task wait is unavailable: ${e.message}")
        }
    }

    /** Calls a callback-style Health Connect service method; newer builds prepend an AttributionSource. */
    private fun invokeServiceWithCallback(
        svc: Any,
        methodName: String,
        cbInterface: String,
        resultParcelableClass: String?,
        timeoutSeconds: Long = STATUS_TIMEOUT_SECONDS,
        abortOnCancel: Boolean = false
    ): Any? {
        val cbClass = Class.forName(cbInterface)
        val withAttribution = runCatching {
            svc.javaClass.getMethod(methodName, AttributionSource::class.java, cbClass)
        }.getOrNull()
        val method = withAttribution ?: svc.javaClass.getMethod(methodName, cbClass)
        return invokeAidlWithCallback(
            cbInterface = cbInterface,
            resultParcelableClass = resultParcelableClass,
            timeoutSeconds = timeoutSeconds,
            abortOnCancel = abortOnCancel
        ) { cb ->
            if (withAttribution != null) {
                val source = AttributionSource.Builder(Process.myUid())
                    .setPackageName(callerPackageName())
                    .build()
                method.invoke(svc, source, cb)
            } else {
                method.invoke(svc, cb)
            }
        }
    }

    private fun callerPackageName(): String =
        if (Process.myUid() == SHELL_UID) "com.android.shell" else "android"

    private fun createScheduledExportSettings(uri: Uri, periodInDays: Int): Any {
        val cls = Class.forName(CLS_SCHEDULED_EXPORT_SETTINGS)
        val builderCls = runCatching { Class.forName("$CLS_SCHEDULED_EXPORT_SETTINGS\$Builder") }.getOrNull()
        if (builderCls != null) {
            val builder = builderCls.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            builderCls.getMethod("setUri", Uri::class.java).invoke(builder, uri)
            builderCls.getMethod("setPeriodInDays", Int::class.javaPrimitiveType).invoke(builder, periodInDays)
            return builderCls.getMethod("build").invoke(builder)!!
        }
        val ctor = cls.getDeclaredConstructor(Uri::class.java, Int::class.javaPrimitiveType)
        ctor.isAccessible = true
        return ctor.newInstance(uri, periodInDays)
    }

    private fun runImportAndVerify(svc: Any, userHandle: UserHandle, uri: Uri): String? {
        invokeAidlWithCallback(
            cbInterface = CB_EMPTY,
            resultParcelableClass = null,
            startupCheckSeconds = IMPORT_START_CHECK_SECONDS,
            onStartupCheck = { isCompleted ->
                val status = runCatching { queryImportStatus(svc, userHandle, STATUS_TIMEOUT_SECONDS) }.getOrNull()
                if (!isCompleted() && status != null && !status.second) {
                    throw IllegalStateException(ERR_IMPORT_NOT_ENABLED)
                }
            }
        ) { cb ->
            svc.javaClass.getMethod(
                "runImport",
                UserHandle::class.java,
                Uri::class.java,
                Class.forName(CB_EMPTY)
            ).invoke(svc, userHandle, uri, cb)
        }

        val importState = queryImportStatus(svc, userHandle)?.first ?: 0
        if (importState != 0) {
            return when (importState) {
                2 -> "Invalid Health Connect backup file"
                3 -> "Backup database version is newer than this device's Health Connect version"
                else -> "Health Connect import failed (state=$importState)"
            }
        }
        return null
    }

    private fun queryImportStatus(
        svc: Any,
        userHandle: UserHandle,
        timeoutSeconds: Long = CALLBACK_TIMEOUT_SECONDS
    ): Pair<Int, Boolean>? {
        val getImportStatusMethod = try {
            svc.javaClass.getMethod(
                "getImportStatus",
                UserHandle::class.java,
                Class.forName(CB_IMPORT_STATUS)
            )
        } catch (_: NoSuchMethodException) {
            return null
        } catch (_: ClassNotFoundException) {
            return null
        }

        val status = invokeAidlWithCallback(
            cbInterface = CB_IMPORT_STATUS,
            resultParcelableClass = CLS_IMPORT_STATUS,
            timeoutSeconds = timeoutSeconds
        ) { cb ->
            getImportStatusMethod.invoke(svc, userHandle, cb)
        } ?: throw IllegalStateException("Health Connect returned null import status")

        val stateMethod = runCatching { status.javaClass.getMethod("getDataImportState") }.getOrNull()
            ?: status.javaClass.getMethod("getDataImportError")
        val state = stateMethod.invoke(status) as Int
        val ongoing = runCatching {
            status.javaClass.getMethod("isImportOngoing").invoke(status) as? Boolean
        }.getOrNull() ?: true
        return state to ongoing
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
        timeoutSeconds: Long = CALLBACK_TIMEOUT_SECONDS,
        startupCheckSeconds: Long = 0L,
        onStartupCheck: ((() -> Boolean) -> Unit)? = null,
        abortOnCancel: Boolean = false,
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

        val completed = if (startupCheckSeconds > 0L && onStartupCheck != null && startupCheckSeconds < timeoutSeconds) {
            if (latch.await(startupCheckSeconds, TimeUnit.SECONDS)) {
                true
            } else {
                onStartupCheck { latch.count == 0L }
                latch.await(timeoutSeconds - startupCheckSeconds, TimeUnit.SECONDS)
            }
        } else if (abortOnCancel) {
            // Poll in short slices so cancelCurrentOperation() is honored during long waits.
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
            var done = false
            while (!done && System.nanoTime() < deadline) {
                if (cancelled.get()) throw IllegalStateException(ERR_CANCELLED)
                done = latch.await(1, TimeUnit.SECONDS)
            }
            done
        } else {
            latch.await(timeoutSeconds, TimeUnit.SECONDS)
        }

        if (!completed) {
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
        const val FORMAT_VERSION = 2
        private const val SYSTEM_UID = 1000
        private const val SHELL_UID = 2000
        private const val PER_USER_RANGE = 100_000
        private const val CALLBACK_TIMEOUT_SECONDS = 300L
        private const val IMPORT_START_CHECK_SECONDS = 5L
        private const val STATUS_TIMEOUT_SECONDS = 5L

        private const val STAGED_IMPORT_ZIP_NAME = "restoid_import.zip"

        const val MANIFEST_FILE_NAME = "manifest.json"
        const val EXPORT_DB_FILE_NAME = "health_connect_export.db"
        const val ERR_CANCELLED = "Cancelled"
        private const val ERR_PRIMARY_USER_ONLY = "Health Connect backup and restore is only supported for the primary Android user"
        private const val ERR_SCHEDULED_EXPORT_ACTIVE =
            "Disable Health Connect scheduled export in system settings before backing up with Shizuku, or use root access"
        private const val ERR_IMPORT_NOT_ENABLED =
            "Health Connect import is not enabled on this Android build"

        private const val CB_EMPTY = "android.health.connect.aidl.IEmptyResponseCallback"
        private const val CB_IMPORT_STATUS = "android.health.connect.exportimport.IImportStatusCallback"
        private const val CLS_IMPORT_STATUS = "android.health.connect.exportimport.ImportStatus"
        private const val CB_DATA_STATE = "android.health.connect.aidl.IGetHealthConnectDataStateCallback"
        private const val CB_RECORD_TYPE_INFO = "android.health.connect.aidl.IRecordTypeInfoResponseCallback"
        private const val CLS_RECORD_TYPE_INFO_RESPONSE = "android.health.connect.aidl.RecordTypeInfoResponseParcel"
        private const val CLS_SCHEDULED_EXPORT_SETTINGS = "android.health.connect.exportimport.ScheduledExportSettings"

        private fun hcDbPath(userId: Int): String = "/data/system_ce/$userId/healthconnect/healthconnect.db"
        private fun hcExportImportDir(userId: Int): String = "/data/system_ce/$userId/healthconnect/export_import"

        internal fun inspectExportedDatabase(dbFile: File): Pair<Int, Int> {
            return SQLiteDatabase.openDatabase(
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
                    db.rawQuery("SELECT COUNT(*) FROM \"$table\"", null).use { c ->
                        if (c.moveToFirst()) {
                            totalRecords += c.getInt(0)
                        }
                    }
                }
                version to totalRecords
            }
        }
    }
}
