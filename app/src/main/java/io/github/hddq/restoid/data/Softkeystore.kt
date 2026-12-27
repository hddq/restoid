package io.github.hddq.restoid.data

import android.content.Context
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.util.LenientJson
import io.github.hddq.restoid.util.shellQuote
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/**
 * The optional softkeystore root module (github.com/hddq/softkeystore): it keeps selected apps'
 * Android Keystore keys in a software KeyMint, so they can be backed up and restored with the app.
 * Everything goes through the module's `softkeystore` command, as root. All calls block.
 */
object Softkeystore {
    private const val MODULE = "/data/adb/modules/softkeystore"
    // Absolute: /system/bin/softkeystore only exists once the module has been through a boot.
    private const val CLI = "$MODULE/system/bin/softkeystore"
    private const val TEMP_PREFIX = "softkeystore_"

    data class KeyCounts(val software: Int, val hardware: Int)

    /** Refused because the phone already has software keys under another identity. */
    class IdentityConflictException(message: String) : Exception(message)

    private val _available = MutableStateFlow(false)

    /** Last known availability, for UI code that must not block on a root shell. */
    val available: StateFlow<Boolean> = _available.asStateFlow()

    /** Root, the module installed and not disabled. Updates [available]. */
    fun refresh(): Boolean {
        val ok = runCatching {
            Shell.getShell().isRoot &&
                Shell.cmd("[ -x $CLI ] && [ ! -f $MODULE/disable ] && [ ! -f $MODULE/remove ]").exec().isSuccess
        }.getOrDefault(false)
        _available.value = ok
        return ok
    }

    /** Runs [script] in a subshell: libsu's root shell is shared, so it must never `exit`. */
    private fun run(script: String): List<String> {
        val out = mutableListOf<String>()
        val err = mutableListOf<String>()
        val result = Shell.cmd("( $script )").to(out, err).exec()
        if (!result.isSuccess) {
            val message = (err + out).joinToString("\n").removePrefix("softkeystore: ")
            throw IllegalStateException(message.ifBlank { "exit code ${result.code}" })
        }
        return out
    }

    /** Key counts per package for every app of [userId] that has keys. */
    fun keyCounts(userId: Int): Map<String, KeyCounts> =
        run("$CLI status --user $userId").mapNotNull { line ->
            val f = line.trim().split(' ')
            if (f.size != 3) return@mapNotNull null
            val software = f[1].toIntOrNull() ?: return@mapNotNull null
            val hardware = f[2].toIntOrNull() ?: return@mapNotNull null
            f[0] to KeyCounts(software, hardware)
        }.toMap()

    /**
     * Provides a temporary file under app-owned `context.cacheDir`.
     * Import paths create app-owned files deleted directly via [File.delete], while export paths
     * inline `rm -f` inside the root subshell so no extra root `Shell.cmd` is needed in the normal path.
     */
    private inline fun <T> withTempFile(context: Context, block: (File) -> T): T {
        val file = File(context.cacheDir, TEMP_PREFIX + UUID.randomUUID())
        return try {
            block(file)
        } finally {
            if (file.exists() && !file.delete()) {
                Shell.cmd("rm -f ${shellQuote(file.absolutePath)}").exec()
            }
        }
    }

    internal fun buildExportKeysScript(userId: Int, tempFilePath: String, packages: Collection<String>): String {
        val args = packages.joinToString(" ") { shellQuote(it) }
        val path = shellQuote(tempFilePath)
        return "$CLI export --user $userId $path $args && cat $path; _rc=\$?; rm -f $path; (exit \$_rc)"
    }

    internal fun buildExportIdentityScript(tempFilePath: String): String {
        val path = shellQuote(tempFilePath)
        return "$CLI identity export $path && base64 -w 0 $path; _rc=\$?; rm -f $path; (exit \$_rc)"
    }

    /**
     * The software keys of [packages] as separate keys files (the command's format), one per package
     * that has any. Hardware keys are never included.
     */
    fun exportKeys(context: Context, packages: Collection<String>, userId: Int): Map<String, String> {
        if (packages.isEmpty()) return emptyMap()
        val text = withTempFile(context) { file ->
            run(buildExportKeysScript(userId, file.absolutePath, packages)).joinToString("\n")
        }
        val root = LenientJson.parseToJsonElement(text).jsonObject
        val byPackage = root["packages"]?.jsonObject ?: return emptyMap()
        return byPackage.mapValues { (pkg, keys) ->
            val single = buildJsonObject {
                root.forEach { (k, v) -> if (k != "packages") put(k, v) }
                put("packages", JsonObject(mapOf(pkg to keys)))
            }
            LenientJson.encodeToString(JsonObject.serializer(), single)
        }
    }

    /** Stores the keys of [packageName] from [keysFile] (see [exportKeys]) under its current uid. */
    fun importKeys(context: Context, packageName: String, keysFile: String, userId: Int) {
        withTempFile(context) { file ->
            file.writeText(keysFile)
            run("$CLI import --user $userId ${shellQuote(file.absolutePath)} ${shellQuote(packageName)}")
        }
    }

    /** The identity, base64. The module creates one if the phone has none yet. */
    fun exportIdentity(context: Context): String = withTempFile(context) { file ->
        run(buildExportIdentityScript(file.absolutePath)).joinToString("").trim()
    }

    /** Installs a base64 identity from [exportIdentity]. Restarts keystore2. */
    fun importIdentity(context: Context, identityBase64: String) {
        withTempFile(context) { file ->
            file.writeBytes(android.util.Base64.decode(identityBase64, android.util.Base64.DEFAULT))
            try {
                run("$CLI identity import ${shellQuote(file.absolutePath)}")
            } catch (e: IllegalStateException) {
                if ("software keys exist" in e.message.orEmpty()) throw IdentityConflictException(e.message.orEmpty())
                throw e
            }
        }
    }
}
