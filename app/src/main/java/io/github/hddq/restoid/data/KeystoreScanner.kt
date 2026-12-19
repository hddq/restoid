package io.github.hddq.restoid.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.os.Process
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.util.shellQuote
import java.io.File

/**
 * Finds apps owning Android Keystore keys. Restored data encrypted with those keys can't be decrypted,
 * because the keys stay in keystore2 and never travel with the app's files. Root and Android 12+ only.
 */
object KeystoreScanner {
    private const val KEYSTORE_DIR = "/data/misc/keystore"
    private const val DOMAIN_APP = 0
    private const val STATE_LIVE = 1

    fun packagesWithKeys(context: Context, userId: Int): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return emptySet()
        if (runCatching { !Shell.getShell().isRoot }.getOrDefault(true)) return emptySet()

        val dir = File(context.cacheDir, "keystore_scan")
        return try {
            dir.deleteRecursively()
            dir.mkdirs()
            val uid = Process.myUid()
            val target = shellQuote(dir.absolutePath)
            val copied = Shell.cmd(
                "cp $KEYSTORE_DIR/persistent.sqlite* $target/ && chown $uid:$uid $target/* && chmod 600 $target/*"
            ).exec().isSuccess
            if (!copied) return emptySet()

            val uids = SQLiteDatabase.openDatabase(
                File(dir, "persistent.sqlite").path,
                null,
                SQLiteDatabase.OPEN_READWRITE
            ).use { db ->
                db.rawQuery(
                    "SELECT DISTINCT namespace FROM keyentry WHERE domain = ? AND state = ?",
                    arrayOf(DOMAIN_APP.toString(), STATE_LIVE.toString())
                ).use { cursor ->
                    buildSet { while (cursor.moveToNext()) add(cursor.getInt(0)) }
                }
            }
            uids.filter { it / 100000 == userId }
                .flatMap { context.packageManager.getPackagesForUid(it).orEmpty().asList() }
                .toSet()
        } catch (_: Exception) {
            emptySet()
        } finally {
            dir.deleteRecursively()
        }
    }
}
