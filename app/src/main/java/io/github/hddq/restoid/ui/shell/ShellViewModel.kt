package io.github.hddq.restoid.ui.shell

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.ResticBinaryManager
import io.github.hddq.restoid.util.buildResticOptionFlags
import io.github.hddq.restoid.util.chownRcloneConfigToApp
import io.github.hddq.restoid.util.isValidEnvironmentVariableName
import io.github.hddq.restoid.util.resticCacheDir
import io.github.hddq.restoid.util.shellQuote
import io.github.hddq.restoid.util.withDefaultAndroidSslCertDir
import io.github.hddq.restoid.util.withDefaultTmpDir
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executor

data class ShellLine(
    val id: Long,
    val text: String
)

internal class ShellLineBuffer(
    private val maxLines: Int = ShellViewModel.MAX_LINES
) {
    private val lock = Any()
    private val deque = ArrayDeque<ShellLine>(minOf(maxLines, 64))
    private var nextId = 0L
    private var dirty = false

    fun append(text: String) {
        synchronized(lock) {
            deque.addLast(ShellLine(id = nextId++, text = text))
            if (deque.size > maxLines) {
                deque.removeFirst()
            }
            dirty = true
        }
    }

    fun snapshotIfDirty(): List<ShellLine>? = synchronized(lock) {
        if (!dirty) return null
        dirty = false
        ArrayList(deque)
    }

    fun snapshot(): List<ShellLine> = synchronized(lock) {
        dirty = false
        ArrayList(deque)
    }
}

/** Persistent shell with `restic` and `rclone` preconfigured for one repository. */
class ShellViewModel(
    private val context: Context,
    private val repositoriesRepository: RepositoriesRepository,
    private val binaryManager: ResticBinaryManager,
    private val repoKey: String
) : ViewModel() {

    private val lineBuffer = ShellLineBuffer(MAX_LINES).apply {
        append(context.getString(R.string.shell_intro))
    }

    private val _lines = MutableStateFlow(lineBuffer.snapshot())
    val lines = _lines.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning = _isRunning.asStateFlow()

    @Volatile private var shell: Shell? = null
    @Volatile private var shellPid: String? = null

    fun run(command: String) {
        if (command.isBlank() || _isRunning.value) return
        _isRunning.value = true
        lineBuffer.append("$ $command")
        flushLinesIfDirty()
        viewModelScope.launch(Dispatchers.IO) {
            val flushJob = launch {
                while (isActive) {
                    delay(FLUSH_INTERVAL_MS)
                    flushLinesIfDirty()
                }
            }
            try {
                // Deliver lines on this thread so they land before the exit code.
                val output = object : CallbackList<String>(Executor { it.run() }) {
                    override fun onAddElement(line: String) = lineBuffer.append(line)
                }
                runCatching {
                    // Detach stdin so commands can't consume libsu's command stream.
                    activeShell().newJob().add("{\n$command\n} </dev/null 2>&1").to(output).exec()
                }.onSuccess { result ->
                    if (result.code != 0) lineBuffer.append(context.getString(R.string.shell_exit_code, result.code))
                }.onFailure { lineBuffer.append(it.message.orEmpty()) }
                chownRcloneConfigToApp(context.filesDir)
            } finally {
                withContext(NonCancellable) { flushJob.cancelAndJoin() }
                flushLinesIfDirty()
                _isRunning.value = false
            }
        }
    }

    private fun flushLinesIfDirty() {
        lineBuffer.snapshotIfDirty()?.let { _lines.value = it }
    }

    private fun activeShell(): Shell = shell?.takeIf { it.isAlive }
        ?: Shell.Builder.create().setFlags(Shell.FLAG_MOUNT_MASTER).build().also {
            shell = it
            shellPid = it.newJob().add(setupScript(), "echo \$\$").to(ArrayList()).exec().out.lastOrNull()?.trim()
        }

    private fun setupScript(): String = buildString {
        val repo = repositoriesRepository.getRepositoryByKey(repoKey)
        val isPasswordless = repo?.insecureNoPassword == true
        val environment = withDefaultTmpDir(
            withDefaultAndroidSslCertDir(
                buildMap {
                    putAll(repositoriesRepository.getExecutionEnvironmentVariables(repoKey))
                    repo?.let { put("RESTIC_REPOSITORY", it.path) }
                    if (isPasswordless) {
                        remove("RESTIC_PASSWORD")
                        remove("RESTIC_PASSWORD_FILE")
                        remove("RESTIC_PASSWORD_COMMAND")
                    } else {
                        repositoriesRepository.getRepositoryPassword(repoKey)?.let {
                            put("RESTIC_PASSWORD", it.trim())
                            remove("RESTIC_PASSWORD_FILE")
                            remove("RESTIC_PASSWORD_COMMAND")
                        }
                    }
                    put("RESTIC_CACHE_DIR", resticCacheDir(context.cacheDir))
                    repositoriesRepository.getRcloneConfigFile().takeIf { it.exists() }
                        ?.let { put("RCLONE_CONFIG", it.absolutePath) }
                }.filterKeys(::isValidEnvironmentVariableName)
            ),
            tmpDir = context.cacheDir.absolutePath
        )

        appendLine("unset RESTIC_PASSWORD RESTIC_PASSWORD_FILE RESTIC_PASSWORD_COMMAND")
        environment.forEach { (name, value) -> appendLine("export $name=${shellQuote(value)}") }
        binaryManager.getBinaryPath()?.let { path ->
            val noPasswordFlag = if (isPasswordless) "--insecure-no-password " else ""
            val options = buildResticOptionFlags(repositoriesRepository.getExecutionResticOptions(repoKey))
            appendLine("restic() { ${shellQuote(path)} $noPasswordFlag$options \"\$@\"; }")
        }
        binaryManager.getRcloneBinaryPath()?.let { path ->
            appendLine("rclone() { ${shellQuote(path)} \"\$@\"; }")
        }
    }

    override fun onCleared() {
        val current = shell ?: return
        val pid = shellPid?.takeIf { pid -> pid.isNotEmpty() && pid.all(Char::isDigit) }
        val killRunningCommand = _isRunning.value && pid != null
        Thread {
            if (killRunningCommand) {
                // The busy shell can't take new jobs, so kill its children from a fresh shell.
                runCatching {
                    Shell.Builder.create().build().use { killer ->
                        killer.newJob().add(
                            "k() { for c in \$(pgrep -P \$1); do k \$c; done; kill -9 \$1 2>/dev/null; }",
                            "for c in \$(pgrep -P $pid); do k \$c; done"
                        ).exec()
                    }
                }
            }
            runCatching { current.close() }
        }.start()
    }

    internal companion object {
        const val MAX_LINES = 5000
        const val FLUSH_INTERVAL_MS = 40L
    }
}
