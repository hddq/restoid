package io.github.hddq.restoid.data

import io.github.hddq.restoid.util.androidSslCertDir
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/**
 * Drives rclone's own non-interactive config state machine (`rclone config create/update --non-interactive`),
 * so rclone decides which questions to ask and writes rclone.conf itself.
 */
class RcloneConfigurator(
    private val binaryManager: ResticBinaryManager,
    private val configFile: File
) {
    data class Provider(val name: String, val description: String)

    data class Example(val value: String, val help: String)

    data class Option(
        val name: String,
        val help: String,
        val type: String,
        val value: String,
        val required: Boolean,
        val isPassword: Boolean,
        val exclusive: Boolean,
        val examples: List<Example>
    ) {
        // rclone also flags hosts, users and IDs as "Sensitive" (log redaction), so mask only real secrets.
        val isSecret: Boolean get() = isPassword || (SECRET_NAME_REGEX.containsMatchIn(name) && !name.startsWith("public"))
    }

    /** One rclone question; [option] is null once configuration is complete. */
    data class Step(val state: String, val option: Option?, val error: String?)

    class RcloneException(message: String) : Exception(message)

    suspend fun providers(): List<Provider> {
        val array = JSONArray(run(listOf("config", "providers")))
        return (0 until array.length()).map(array::getJSONObject)
            .filterNot { it.optBoolean("Hide") }
            .map { Provider(it.getString("Name"), it.optString("Description")) }
            .sortedBy { it.description.lowercase() }
    }

    suspend fun create(name: String, type: String): Step =
        parseStep(run(listOf("config", "create", name, type, "--non-interactive", "--all")))

    suspend fun edit(name: String): Step =
        parseStep(run(listOf("config", "update", name, "--non-interactive", "--all")))

    /** [onAuthUrl] receives the local OAuth URL when rclone waits for a browser sign-in. */
    suspend fun answer(name: String, state: String, result: String, onAuthUrl: (String) -> Unit): Step {
        val output = run(
            listOf("config", "update", name, "--continue", "--state=$state", "--result=$result"),
            onStderrLine = { line -> AUTH_URL_REGEX.find(line)?.let { onAuthUrl(it.groupValues[1]) } }
        )
        return parseStep(output)
    }

    /** rclone ignores `--obscure` for `--result`, so passwords must be obscured before answering. */
    suspend fun obscure(password: String): String = run(listOf("obscure", "-"), stdin = password).trim()

    suspend fun delete(name: String) {
        run(listOf("config", "delete", name))
    }

    /** Lists the remote's top level once, failing fast, to check that the saved config can connect. */
    suspend fun test(name: String) {
        run(
            listOf(
                "lsf", "$name:", "--max-depth=1", "--retries=1", "--low-level-retries=1",
                "--contimeout=15s", "--timeout=30s"
            )
        )
    }

    private fun parseStep(output: String): Step {
        val json = JSONObject(output)
        return Step(
            state = json.optString("State"),
            option = json.optJSONObject("Option")?.let(::parseOption),
            error = json.optString("Error").ifBlank { null }
        )
    }

    private fun parseOption(json: JSONObject): Option {
        val type = json.optString("Type")
        val examples = json.optJSONArray("Examples")?.let { array ->
            (0 until array.length()).map(array::getJSONObject)
                .map { Example(it.getString("Value"), it.optString("Help")) }
        }.orEmpty()
        return Option(
            name = json.getString("Name"),
            help = json.optString("Help").trim(),
            type = type,
            value = json.optString("ValueStr"),
            required = json.optBoolean("Required"),
            isPassword = json.optBoolean("IsPassword"),
            exclusive = json.optBoolean("Exclusive") && examples.isNotEmpty(),
            examples = examples
        )
    }

    private suspend fun run(
        args: List<String>,
        stdin: String? = null,
        onStderrLine: (String) -> Unit = {}
    ): String = withContext(Dispatchers.IO) {
        val binary = binaryManager.getRcloneBinaryPath() ?: throw RcloneException("rclone binary is not ready")
        configFile.parentFile?.mkdirs()
        val process = ProcessBuilder(listOf(binary) + args)
            .apply {
                environment()["RCLONE_CONFIG"] = configFile.absolutePath
                if (environment()["SSL_CERT_DIR"].isNullOrBlank() && environment()["SSL_CERT_FILE"].isNullOrBlank()) {
                    environment()["SSL_CERT_DIR"] = androidSslCertDir()
                }
                if (environment()["TMPDIR"].isNullOrBlank()) {
                    configFile.parentFile?.let { environment()["TMPDIR"] = it.absolutePath }
                }
            }
            .start()
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        // On cancel, destroy() closes the streams under the readers; that read error only means rclone is gone.
        val readers = listOf(
            thread { runCatching { process.inputStream.bufferedReader().forEachLine { stdout.appendLine(it) } } },
            thread {
                runCatching {
                    process.errorStream.bufferedReader().forEachLine {
                        stderr.appendLine(it)
                        onStderrLine(it)
                    }
                }
            }
        )
        // Cancelling interrupts waitFor and kills rclone, e.g. while it waits for an OAuth redirect.
        // On normal exit the readers must drain first: destroy() closes the pipes and would cut the output.
        val exitCode = try {
            process.outputStream.bufferedWriter().use { writer -> stdin?.let(writer::write) }
            runInterruptible { process.waitFor() }
        } catch (e: Throwable) {
            process.destroy()
            throw e
        }
        readers.forEach { it.join() }
        if (exitCode != 0) {
            val message = stderr.lineSequence().lastOrNull { it.isNotBlank() }?.replace(LOG_PREFIX_REGEX, "")
            throw RcloneException(message ?: "rclone exited with code $exitCode")
        }
        stdout.toString()
    }

    private companion object {
        val SECRET_NAME_REGEX = Regex("""secret|token|pass|2fa|credentials|sas_url|(^|_)key(_base64)?$""")
        val AUTH_URL_REGEX = Regex("""go to the following link: (\S+)""")
        val LOG_PREFIX_REGEX = Regex("""^\d{4}/\d{2}/\d{2} \d{2}:\d{2}:\d{2} \w+\s*: """)
    }
}
