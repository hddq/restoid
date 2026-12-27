package io.github.hddq.restoid.data

import android.content.Context
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.R
import io.github.hddq.restoid.util.buildResticCommand
import io.github.hddq.restoid.util.isValidEnvironmentVariableName
import io.github.hddq.restoid.util.isValidResticOptionName
import io.github.hddq.restoid.util.chownResticDirsToApp
import io.github.hddq.restoid.util.resticCacheDir
import io.github.hddq.restoid.util.shellQuote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Low-level execution engine for Restic commands.
 * Handles:
 * - Constructing the shell command with the binary path
 * - Executing via libsu
 * - Returning Result<T>
 */
class ResticExecutor(
    private val context: Context,
    private val binaryManager: ResticBinaryManager
) {

    fun binaryPath(): String? = binaryManager.getBinaryPath()

    /**
     * Executes a restic command.
     * @param repoPath Path to the repository.
     * @param password Repository password.
     * @param command The restic command arguments (e.g. "snapshots --json").
     * @param failureMessage Default message if the command fails with empty stderr.
     * @param environmentVariables Optional environment variables to prepend.
     * @param resticOptions Optional restic backend options passed via -o.
     * @param stdoutCallback Optional callback for streaming stdout (e.g., for progress).
     * @param stdin Optional text piped to restic's stdin (e.g. for `--new-password-file /dev/stdin`).
     */
    suspend fun execute(
        repoPath: String,
        password: String,
        command: String,
        failureMessage: String = context.getString(R.string.restic_executor_failure_command),
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap(),
        stdoutCallback: CallbackList<String>? = null,
        stdin: String? = null
    ): Result<String> {
        return withContext(Dispatchers.IO) {
            val resticPath = binaryManager.getBinaryPath()
                ?: return@withContext Result.failure(Exception(context.getString(R.string.restic_executor_failure_not_ready)))

            if (environmentVariables.keys.any { !isValidEnvironmentVariableName(it) }) {
                return@withContext Result.failure(Exception(context.getString(R.string.restic_executor_failure_invalid_env_name)))
            }

            if (resticOptions.keys.any { !isValidResticOptionName(it) }) {
                return@withContext Result.failure(Exception(context.getString(R.string.restic_executor_failure_invalid_option_name)))
            }

            try {
                val stdinPrefix = stdin?.let { "printf '%s\\n' ${shellQuote(it)} | " }.orEmpty()
                val fullCommand = stdinPrefix + buildResticCommand(
                    resticPath = resticPath,
                    repoPath = repoPath,
                    password = password,
                    cacheDir = resticCacheDir(context.cacheDir),
                    subcommand = command,
                    environmentVariables = environmentVariables,
                    resticOptions = resticOptions
                )

                val shellTask = Shell.cmd(fullCommand)

                // Attach callback if provided
                val stderr = mutableListOf<String>()
                if (stdoutCallback != null) {
                    shellTask.to(stdoutCallback, stderr)
                } else {
                    // Otherwise just capture stderr normally
                    shellTask.to(ArrayList(), stderr)
                }

                val result = shellTask.exec()

                if (result.isSuccess) {
                    Result.success(result.out.joinToString("\n"))
                } else {
                    val errorOutput = stderr.joinToString("\n")
                    val errorMsg = if (errorOutput.isEmpty()) failureMessage else errorOutput
                    Result.failure(Exception(errorMsg))
                }
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                chownResticDirsToApp(
                    appCacheDir = context.cacheDir,
                    appFilesDir = context.filesDir,
                    includeRcloneConfig = !environmentVariables["RCLONE_CONFIG"].isNullOrBlank()
                )
            }
        }
    }
}
