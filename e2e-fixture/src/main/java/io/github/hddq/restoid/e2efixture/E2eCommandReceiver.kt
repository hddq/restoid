package io.github.hddq.restoid.e2efixture

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.InsertRecordsResponse
import android.health.connect.ReadRecordsRequestUsingFilters
import android.health.connect.ReadRecordsResponse
import android.health.connect.TimeInstantRangeFilter
import android.health.connect.datatypes.DataOrigin
import android.health.connect.datatypes.Metadata
import android.health.connect.datatypes.StepsRecord
import android.os.Build
import android.os.OutcomeReceiver
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.system.Os
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

class E2eCommandReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        try {
            when (intent.action) {
                ACTION_SEED -> {
                    val manifest = seedAll(context)
                    val encoded = Base64.encodeToString(
                        manifest.toString().toByteArray(Charsets.UTF_8),
                        Base64.NO_WRAP
                    )
                    setResult(Activity.RESULT_OK, encoded, null)
                }

                ACTION_CORRUPT -> {
                    val obbOnly = intent.getBooleanExtra(EXTRA_OBB_ONLY, false)
                    corruptAll(context, obbOnly = obbOnly)
                    if (intent.getBooleanExtra(EXTRA_UNSELECTED_MUTATED, false)) {
                        unselectedByDataOnlyFiles(context).forEach {
                            it.parentFile?.mkdirs()
                            it.writeBytes(MUTATED_BYTES)
                        }
                    }
                    setResult(Activity.RESULT_OK, "CORRUPTED", null)
                }

                ACTION_VERIFY -> {
                    val manifestB64 = intent.getStringExtra(EXTRA_MANIFEST_B64)
                        ?: error("Missing $EXTRA_MANIFEST_B64 extra")
                    val checkSsaid = intent.getBooleanExtra(EXTRA_CHECK_SSAID, false)
                    val checkPermissions = intent.getBooleanExtra(EXTRA_CHECK_PERMISSIONS, true)
                    val obbOnly = intent.getBooleanExtra(EXTRA_OBB_ONLY, false)
                    val checkKeystore = intent.getBooleanExtra(EXTRA_CHECK_KEYSTORE, false)
                    val unselectedMutated = intent.getBooleanExtra(EXTRA_UNSELECTED_MUTATED, false)
                    val manifestJson = String(
                        Base64.decode(manifestB64, Base64.DEFAULT),
                        Charsets.UTF_8
                    )
                    val errors = verifyAll(
                        context = context,
                        manifest = JSONObject(manifestJson),
                        checkSsaid = checkSsaid,
                        checkPermissions = checkPermissions,
                        obbOnly = obbOnly,
                        checkKeystore = checkKeystore,
                        unselectedMutated = unselectedMutated
                    )
                    if (errors.isEmpty()) {
                        setResult(Activity.RESULT_OK, "OK", null)
                    } else {
                        setResult(Activity.RESULT_CANCELED, errors.joinToString(" | "), null)
                    }
                }

                ACTION_SEED_HC -> {
                    val steps = intent.getLongExtra(EXTRA_HC_STEPS, -1L)
                    val startEpochMs = intent.getLongExtra(EXTRA_HC_START_MS, -1L)
                    val endEpochMs = intent.getLongExtra(EXTRA_HC_END_MS, -1L)
                    require(steps > 0 && startEpochMs > 0 && endEpochMs > startEpochMs) {
                        "Invalid Health Connect seed args: steps=$steps start=$startEpochMs end=$endEpochMs"
                    }
                    seedHealthConnect(context, steps, startEpochMs, endEpochMs)
                    setResult(Activity.RESULT_OK, "HC_SEEDED:$steps", null)
                }

                ACTION_CLEAR_HC -> {
                    clearHealthConnect(context)
                    setResult(Activity.RESULT_OK, "HC_CLEARED", null)
                }

                ACTION_VERIFY_HC -> {
                    val expectedSteps = intent.getLongExtra(EXTRA_HC_STEPS, -1L)
                    val startEpochMs = intent.getLongExtra(EXTRA_HC_START_MS, -1L)
                    val endEpochMs = intent.getLongExtra(EXTRA_HC_END_MS, -1L)
                    val expectAbsent = intent.getBooleanExtra(EXTRA_HC_EXPECT_ABSENT, false)
                    require(expectedSteps > 0 && startEpochMs > 0 && endEpochMs > startEpochMs) {
                        "Invalid Health Connect verify args"
                    }
                    val actualCounts = readHealthConnectSteps(context, startEpochMs - 60_000L, endEpochMs + 60_000L)
                    if (expectAbsent) {
                        if (expectedSteps !in actualCounts) {
                            setResult(Activity.RESULT_OK, "HC_ABSENT:$actualCounts", null)
                        } else {
                            setResult(
                                Activity.RESULT_CANCELED,
                                "Expected steps=$expectedSteps to be absent, but found in Health Connect records: $actualCounts",
                                null
                            )
                        }
                    } else if (actualCounts == listOf(expectedSteps)) {
                        setResult(Activity.RESULT_OK, "HC_OK:$actualCounts", null)
                    } else {
                        setResult(
                            Activity.RESULT_CANCELED,
                            "Expected exactly one steps=$expectedSteps record, got Health Connect records: $actualCounts",
                            null
                        )
                    }
                }

                else -> setResult(Activity.RESULT_CANCELED, "Unknown action: ${intent.action}", null)
            }
        } catch (t: Throwable) {
            setResult(
                Activity.RESULT_CANCELED,
                "${t.javaClass.simpleName}: ${t.message}",
                null
            )
        }
    }

    @SuppressLint("HardwareIds")
    private fun seedAll(context: Context): JSONObject {
        val random = SecureRandom()
        val hashes = JSONObject()

        fun writeRandom(file: File, sizeBytes: Int, mode: Int? = null): String {
            file.parentFile?.mkdirs()
            val bytes = ByteArray(sizeBytes).also(random::nextBytes)
            file.writeBytes(bytes)
            if (mode != null) {
                Os.chmod(file.absolutePath, mode)
            }
            return sha256(bytes)
        }

        // 0. Data encrypted with an Android Keystore key, which never leaves the device
        seedKeystoreCiphertext(context)

        // 1. CE private data: nested binary file, 0600 secret file, symlink, SharedPreferences, SQLite DB, excluded file
        val cePayload = File(context.filesDir, CE_PAYLOAD_REL)
        hashes.put("ce_payload", writeRandom(cePayload, 8192))

        val ceSecret = File(context.filesDir, CE_SECRET_REL)
        hashes.put("ce_secret", writeRandom(ceSecret, 256, mode = 0x180)) // 0600

        val ceSymlink = File(context.filesDir, CE_SYMLINK_REL)
        ceSymlink.delete()
        Os.symlink(CE_PAYLOAD_REL, ceSymlink.absolutePath)

        val excludedFile = File(context.filesDir, CE_EXCLUDED_REL)
        writeRandom(excludedFile, 1024)

        val prefToken = sha256(ByteArray(32).also(random::nextBytes))
        context.getSharedPreferences(CE_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_KEY_TOKEN, prefToken)
            .commit()
        hashes.put("ce_pref_token", prefToken)

        val dbValue = "db-" + sha256(ByteArray(16).also(random::nextBytes))
        val dbFile = context.getDatabasePath(CE_DB_NAME)
        dbFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS kv (k TEXT PRIMARY KEY, v TEXT NOT NULL)")
            db.execSQL("INSERT OR REPLACE INTO kv (k, v) VALUES (?, ?)", arrayOf("seed", dbValue))
        }
        hashes.put("ce_db_value", dbValue)

        // 2. DE device-protected data
        val deContext = context.createDeviceProtectedStorageContext()
        val dePayload = File(deContext.filesDir, DE_PAYLOAD_REL)
        hashes.put("de_payload", writeRandom(dePayload, 4096))
        val dePrefToken = sha256(ByteArray(24).also(random::nextBytes))
        deContext.getSharedPreferences(DE_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_KEY_TOKEN, dePrefToken)
            .commit()
        hashes.put("de_pref_token", dePrefToken)

        // 2b. no_backup (CE + DE) and GMS app-id prefs, which Restoid excludes by default
        writeRandom(File(context.noBackupFilesDir, NO_BACKUP_PAYLOAD_REL), 1024)
        writeRandom(File(deContext.noBackupFilesDir, NO_BACKUP_PAYLOAD_REL), 1024)
        val sharedPrefsDir = File(context.dataDir, "shared_prefs").apply { mkdirs() }
        listOf(GMS_APP_ID_PREFS_FILE, "$GMS_APP_ID_PREFS_FILE.bak").forEach {
            File(sharedPrefsDir, it).writeText("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map />\n")
        }

        // 3. External app data
        val extRoot = requireNotNull(context.getExternalFilesDir(null)) { "External files dir unavailable" }
        hashes.put("ext_payload", writeRandom(File(extRoot, EXT_PAYLOAD_REL), 4096))

        // 4. OBB
        val obbRoot = requireNotNull(context.obbDir) { "OBB dir unavailable" }
        hashes.put("obb_payload", writeRandom(File(obbRoot, OBB_PAYLOAD_REL), 4096))

        // 5. Media
        hashes.put("media_payload", writeRandom(File(mediaRoot(context), MEDIA_PAYLOAD_REL), 4096))

        // 6. SSAID (reading ANDROID_ID also ensures settings_ssaid.xml records this package)
        val ssaid = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?.takeIf { it.isNotBlank() }
            ?: error("ANDROID_ID was blank")

        val grantedPerms = JSONArray()
        for (perm in expectedRuntimePermissions()) {
            if (context.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) {
                grantedPerms.put(perm)
            }
        }

        return JSONObject().apply {
            put("hashes", hashes)
            put("ssaid", ssaid)
            put("permissions", grantedPerms)
        }
    }

    private fun corruptAll(context: Context, obbOnly: Boolean = false) {
        if (obbOnly) {
            val obbDir = requireNotNull(context.obbDir) { "obbDir was null in obbOnly corrupt mode" }
            val obbFile = File(obbDir, OBB_PAYLOAD_REL)
            if (obbFile.exists()) {
                check(obbFile.delete() && !obbFile.exists()) {
                    "Failed to delete OBB payload: ${obbFile.absolutePath}"
                }
            }
            return
        }
        File(context.filesDir, CE_PAYLOAD_REL).writeBytes("corrupted".toByteArray())
        File(context.filesDir, CE_SECRET_REL).delete()
        File(context.filesDir, KEYSTORE_CIPHERTEXT_REL).delete()
        File(context.filesDir, CE_SYMLINK_REL).delete()
        context.getSharedPreferences(CE_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_KEY_TOKEN, "corrupted")
            .commit()
        val dbFile = context.getDatabasePath(CE_DB_NAME)
        if (dbFile.exists()) {
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
                db.execSQL("INSERT OR REPLACE INTO kv (k, v) VALUES ('seed', 'corrupted')")
            }
        }

        val deContext = context.createDeviceProtectedStorageContext()
        File(deContext.filesDir, DE_PAYLOAD_REL).delete()
        deContext.getSharedPreferences(DE_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_KEY_TOKEN, CORRUPTED_VALUE)
            .commit()

        context.getExternalFilesDir(null)?.let { File(it, EXT_PAYLOAD_REL).delete() }
        context.obbDir?.let { File(it, OBB_PAYLOAD_REL).delete() }
        @Suppress("DEPRECATION")
        context.externalMediaDirs.firstOrNull()?.let { File(it, MEDIA_PAYLOAD_REL).delete() }
    }

    @SuppressLint("HardwareIds")
    private fun verifyAll(
        context: Context,
        manifest: JSONObject,
        checkSsaid: Boolean,
        checkPermissions: Boolean,
        obbOnly: Boolean = false,
        checkKeystore: Boolean = false,
        unselectedMutated: Boolean = false
    ): List<String> {
        val errors = mutableListOf<String>()
        val hashes = manifest.getJSONObject("hashes")

        fun checkFileHash(label: String, file: File, expectedHash: String) {
            if (!file.exists()) {
                errors.add("$label missing (${file.absolutePath})")
                return
            }
            if (!file.canRead()) {
                errors.add("$label unreadable (${file.absolutePath})")
                return
            }
            val actual = sha256(file.readBytes())
            if (actual != expectedHash) {
                errors.add("$label hash mismatch")
            }
        }

        if (!obbOnly) {
            // CE files
            checkFileHash("ce_payload", File(context.filesDir, CE_PAYLOAD_REL), hashes.getString("ce_payload"))

            val secretFile = File(context.filesDir, CE_SECRET_REL)
            checkFileHash("ce_secret", secretFile, hashes.getString("ce_secret"))
            if (secretFile.exists()) {
                val mode = Os.stat(secretFile.absolutePath).st_mode and 0x1ff
                if (mode != 0x180) {
                    errors.add("ce_secret mode expected 0600 got 0${mode.toString(8)}")
                }
            }

            val symlinkFile = File(context.filesDir, CE_SYMLINK_REL)
            val linkTarget = runCatching { Os.readlink(symlinkFile.absolutePath) }.getOrNull()
            if (linkTarget != CE_PAYLOAD_REL) {
                errors.add("ce_symlink target expected '$CE_PAYLOAD_REL' got '$linkTarget'")
            } else {
                checkFileHash("ce_symlink_content", symlinkFile, hashes.getString("ce_payload"))
            }

            val excludedFile = File(context.filesDir, CE_EXCLUDED_REL)
            if (excludedFile.exists()) {
                errors.add("excluded file should not exist after restore (${excludedFile.absolutePath})")
            }

            val cePrefActual = context.getSharedPreferences(CE_PREFS_NAME, Context.MODE_PRIVATE)
                .getString(PREF_KEY_TOKEN, null)
            if (cePrefActual != hashes.getString("ce_pref_token")) {
                errors.add("ce_pref_token mismatch (got '$cePrefActual')")
            }

            val dbFile = context.getDatabasePath(CE_DB_NAME)
            if (!dbFile.exists()) {
                errors.add("ce_db missing")
            } else {
                val dbActual = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                    db.rawQuery("SELECT v FROM kv WHERE k = 'seed'", null).use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                }
                if (dbActual != hashes.getString("ce_db_value")) {
                    errors.add("ce_db_value mismatch (got '$dbActual')")
                }
            }

            // DE files
            val deContext = context.createDeviceProtectedStorageContext()
            if (!unselectedMutated) {
                checkFileHash("de_payload", File(deContext.filesDir, DE_PAYLOAD_REL), hashes.getString("de_payload"))
            }
            val expectedDePref = if (unselectedMutated) CORRUPTED_VALUE else hashes.getString("de_pref_token")
            val dePrefActual = deContext.getSharedPreferences(DE_PREFS_NAME, Context.MODE_PRIVATE)
                .getString(PREF_KEY_TOKEN, null)
            if (dePrefActual != expectedDePref) {
                errors.add("de_pref_token mismatch (got '$dePrefActual')")
            }

            // External
            val extRoot = context.getExternalFilesDir(null)
            if (extRoot == null) {
                errors.add("extRoot null")
            } else if (!unselectedMutated) {
                checkFileHash("ext_payload", File(extRoot, EXT_PAYLOAD_REL), hashes.getString("ext_payload"))
            }
        }

        // OBB (supported in both Root and Shizuku/non-root modes)
        val obbRoot = context.obbDir
        if (obbRoot == null) {
            errors.add("obbRoot null")
        } else if (!unselectedMutated) {
            checkFileHash("obb_payload", File(obbRoot, OBB_PAYLOAD_REL), hashes.getString("obb_payload"))
        }

        if (!obbOnly && !unselectedMutated) {
            checkFileHash("media_payload", File(mediaRoot(context), MEDIA_PAYLOAD_REL), hashes.getString("media_payload"))
        }

        // After a CE-only restore, the unselected DE/external/OBB/media/no_backup data must keep the mutated values.
        if (unselectedMutated) {
            unselectedByDataOnlyFiles(context).forEach {
                checkFileHash("unselected ${it.absolutePath}", it, sha256(MUTATED_BYTES))
            }
        }

        if (checkKeystore) {
            readKeystoreCiphertext(context).onFailure { errors.add("keystore ciphertext unreadable: $it") }
        }

        // Runtime permissions
        if (checkPermissions) {
            val perms = manifest.getJSONArray("permissions")
            for (i in 0 until perms.length()) {
                val perm = perms.getString(i)
                if (context.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
                    errors.add("runtime permission not granted: $perm")
                }
            }
        }

        // SSAID — only read after reboot so we never trigger lazy generation before reboot!
        if (checkSsaid) {
            val expectedSsaid = manifest.getString("ssaid")
            val actualSsaid = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            if (actualSsaid != expectedSsaid) {
                errors.add("ssaid mismatch: expected '$expectedSsaid' got '$actualSsaid'")
            }
        }

        return errors
    }

    private fun seedKeystoreCiphertext(context: Context) {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        keyStore.deleteEntry(KEYSTORE_ALIAS)
        val key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(KEYSTORE_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
        }.generateKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val ciphertext = cipher.doFinal(KEYSTORE_PLAINTEXT)
        File(context.filesDir, KEYSTORE_CIPHERTEXT_REL).writeBytes(byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + ciphertext)
    }

    private fun readKeystoreCiphertext(context: Context): Result<Unit> = runCatching {
        val bytes = File(context.filesDir, KEYSTORE_CIPHERTEXT_REL).readBytes()
        val ivSize = bytes[0].toInt()
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = keyStore.getKey(KEYSTORE_ALIAS, null) ?: error("key '$KEYSTORE_ALIAS' is missing")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 1, ivSize))
        }
        val plaintext = cipher.doFinal(bytes, 1 + ivSize, bytes.size - 1 - ivSize)
        check(plaintext.contentEquals(KEYSTORE_PLAINTEXT)) { "decrypted value mismatch" }
    }

    private fun expectedRuntimePermissions(): List<String> = buildList {
        add(android.Manifest.permission.READ_CONTACTS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    @Suppress("DEPRECATION")
    private fun mediaRoot(context: Context): File = context.externalMediaDirs.firstOrNull()
        ?: File("/storage/emulated/0/Android/media/${context.packageName}")

    /** Files a restore with only CE `data` selected must leave alone. */
    private fun unselectedByDataOnlyFiles(context: Context): List<File> {
        val deContext = context.createDeviceProtectedStorageContext()
        return listOfNotNull(
            File(deContext.filesDir, DE_PAYLOAD_REL),
            context.getExternalFilesDir(null)?.let { File(it, EXT_PAYLOAD_REL) },
            context.obbDir?.let { File(it, OBB_PAYLOAD_REL) },
            File(mediaRoot(context), MEDIA_PAYLOAD_REL),
            File(context.noBackupFilesDir, NO_BACKUP_PAYLOAD_REL),
            File(deContext.noBackupFilesDir, NO_BACKUP_PAYLOAD_REL)
        )
    }

    private fun seedHealthConnect(context: Context, steps: Long, startEpochMs: Long, endEpochMs: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            error("Health Connect requires API 34+")
        }
        val hc = context.getSystemService(HealthConnectManager::class.java)
            ?: error("HealthConnectManager unavailable")
        val record = StepsRecord.Builder(
            Metadata.Builder().setClientRecordId("restoid-e2e-$startEpochMs").build(),
            Instant.ofEpochMilli(startEpochMs),
            Instant.ofEpochMilli(endEpochMs),
            steps
        ).build()
        awaitHealthConnect<InsertRecordsResponse> { executor, callback ->
            hc.insertRecords(listOf(record), executor, callback)
        }
    }

    private fun clearHealthConnect(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            error("Health Connect requires API 34+")
        }
        val hc = context.getSystemService(HealthConnectManager::class.java)
            ?: error("HealthConnectManager unavailable")
        val filter = TimeInstantRangeFilter.Builder()
            .setStartTime(Instant.EPOCH)
            .setEndTime(Instant.now().plusSeconds(86_400L))
            .build()
        awaitHealthConnect<Void> { executor, callback ->
            hc.deleteRecords(StepsRecord::class.java, filter, executor, callback)
        }
    }

    private fun readHealthConnectSteps(context: Context, startEpochMs: Long, endEpochMs: Long): List<Long> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            error("Health Connect requires API 34+")
        }
        val hc = context.getSystemService(HealthConnectManager::class.java)
            ?: error("HealthConnectManager unavailable")
        val req = ReadRecordsRequestUsingFilters.Builder(StepsRecord::class.java)
            .addDataOrigins(DataOrigin.Builder().setPackageName(context.packageName).build())
            .setTimeRangeFilter(
                TimeInstantRangeFilter.Builder()
                    .setStartTime(Instant.ofEpochMilli(startEpochMs))
                    .setEndTime(Instant.ofEpochMilli(endEpochMs))
                    .build()
            )
            .build()
        val response = awaitHealthConnect<ReadRecordsResponse<StepsRecord>> { executor, callback ->
            hc.readRecords(req, executor, callback)
        }
        return response.records.map { it.count }
    }

    private fun <T> awaitHealthConnect(
        call: (java.util.concurrent.Executor, OutcomeReceiver<T, HealthConnectException>) -> Unit
    ): T {
        val executor = Executors.newSingleThreadExecutor()
        val latch = CountDownLatch(1)
        val resultRef = AtomicReference<T?>()
        val errorRef = AtomicReference<Throwable?>()
        try {
            call(
                executor,
                object : OutcomeReceiver<T, HealthConnectException> {
                    override fun onResult(result: T) {
                        resultRef.set(result)
                        latch.countDown()
                    }

                    override fun onError(error: HealthConnectException) {
                        errorRef.set(error)
                        latch.countDown()
                    }
                }
            )
            if (!latch.await(15, TimeUnit.SECONDS)) {
                error("Timed out waiting for HealthConnectManager callback")
            }
            errorRef.get()?.let { throw it }
            @Suppress("UNCHECKED_CAST")
            return resultRef.get() as T
        } finally {
            executor.shutdownNow()
        }
    }

    companion object {
        const val ACTION_SEED = "io.github.hddq.restoid.e2efixture.ACTION_SEED"
        const val ACTION_CORRUPT = "io.github.hddq.restoid.e2efixture.ACTION_CORRUPT"
        const val ACTION_VERIFY = "io.github.hddq.restoid.e2efixture.ACTION_VERIFY"
        const val ACTION_SEED_HC = "io.github.hddq.restoid.e2efixture.ACTION_SEED_HC"
        const val ACTION_CLEAR_HC = "io.github.hddq.restoid.e2efixture.ACTION_CLEAR_HC"
        const val ACTION_VERIFY_HC = "io.github.hddq.restoid.e2efixture.ACTION_VERIFY_HC"

        const val EXTRA_MANIFEST_B64 = "manifest_b64"
        const val EXTRA_CHECK_SSAID = "check_ssaid"
        const val EXTRA_CHECK_PERMISSIONS = "check_permissions"
        const val EXTRA_OBB_ONLY = "obb_only"
        const val EXTRA_CHECK_KEYSTORE = "check_keystore"
        /** ACTION_CORRUPT: also overwrite data a CE-only restore must keep; ACTION_VERIFY: expect those values. */
        const val EXTRA_UNSELECTED_MUTATED = "unselected_mutated"
        const val EXTRA_HC_STEPS = "hc_steps"
        const val EXTRA_HC_START_MS = "hc_start_ms"
        const val EXTRA_HC_END_MS = "hc_end_ms"
        const val EXTRA_HC_EXPECT_ABSENT = "hc_expect_absent"

        private const val CE_PAYLOAD_REL = "nested/payload.bin"
        private const val CE_SECRET_REL = "secret.key"
        private const val CE_SYMLINK_REL = "link_to_payload"
        private const val CE_EXCLUDED_REL = "excluded/skip_me.bin"
        private const val CE_PREFS_NAME = "e2e_prefs"
        private const val CE_DB_NAME = "e2e.db"

        private const val DE_PAYLOAD_REL = "de_nested/de_payload.bin"
        private const val DE_PREFS_NAME = "e2e_de_prefs"

        private const val NO_BACKUP_PAYLOAD_REL = "nb_payload.bin"
        private const val GMS_APP_ID_PREFS_FILE = "com.google.android.gms.appid.xml"

        private const val EXT_PAYLOAD_REL = "ext_nested/ext_payload.bin"
        private const val OBB_PAYLOAD_REL = "main.1.obb"
        private const val MEDIA_PAYLOAD_REL = "media_nested/media_payload.bin"

        private const val PREF_KEY_TOKEN = "token"
        private const val CORRUPTED_VALUE = "corrupted"
        private val MUTATED_BYTES = "restoid-e2e-unselected-mutated".toByteArray()

        private const val KEYSTORE_ALIAS = "e2e_keystore_key"
        private const val KEYSTORE_CIPHERTEXT_REL = "keystore_ciphertext.bin"
        private val KEYSTORE_PLAINTEXT = "restoid-e2e-keystore".toByteArray()
    }
}
