package io.github.hddq.restoid.data

import android.content.Context
import android.os.Build
import android.util.Log
import io.github.hddq.restoid.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Responsible solely for managing the Restic binary executable.
 * - Resolves the bundled binary path
 * - Checks if installed and executable
 */
class ResticBinaryManager(
    private val context: Context,
    private val nativeLibDirProvider: () -> File = { File(context.applicationInfo.nativeLibraryDir) },
    private val stringResolver: (Int) -> String = { id ->
        runCatching { context.getString(id) }.getOrElse { "res_$id" }
    },
    private val versionCommandRunner: suspend (File) -> Pair<Boolean, List<String>> = { binary ->
        runCatching {
            val processBuilder = ProcessBuilder(binary.absolutePath, "version")
            val devNull = File("/dev/null")
            if (devNull.exists()) {
                processBuilder.redirectError(devNull)
            }
            val process = processBuilder.start()
            val output = process.inputStream.bufferedReader().use { it.readLines() }
            val exitCode = process.waitFor()
            Pair(exitCode == 0, output)
        }.getOrElse {
            Pair(false, emptyList())
        }
    }
) {

    private val statusMutex = Mutex()
    private val _resticState = MutableStateFlow<ResticState>(ResticState.Idle)
    val resticState = _resticState.asStateFlow()

    private val _rcloneState = MutableStateFlow<ResticState>(ResticState.Idle)
    val rcloneState = _rcloneState.asStateFlow()

    private val resticFile: File
        get() = resolveBundledBinary("librestic.so")

    private val rcloneFile: File
        get() = resolveBundledBinary("librclone.so")

    private val sshBridgeFile: File
        get() = resolveBundledBinary("librestoid_ssh.so")

    val isInstalled: Boolean
        get() = getBinaryPath() != null

    val isRcloneInstalled: Boolean
        get() = getRcloneBinaryPath() != null

    init {
        val path = resticFile.takeIf { it.exists() && it.canExecute() }?.absolutePath
        if (path != null) {
            _resticState.value = ResticState.Installed(path, "", "")
        } else {
            _resticState.value = ResticState.Error(stringResolver(R.string.restic_error_bundled_not_found))
        }

        val rclonePath = rcloneFile.takeIf { it.exists() && it.canExecute() }?.absolutePath
        if (rclonePath != null) {
            _rcloneState.value = ResticState.Installed(rclonePath, "", "")
        } else {
            _rcloneState.value = ResticState.Error(stringResolver(R.string.repo_error_rclone_binary_not_ready))
        }
    }

    fun getBinaryPath(): String? {
        if (_resticState.value is ResticState.Error) return null
        return resticFile.takeIf { it.exists() && it.canExecute() }?.absolutePath
    }

    fun getRcloneBinaryPath(): String? =
        rcloneFile.takeIf { it.exists() && it.canExecute() }?.absolutePath

    fun getSshBridgePath(): String? =
        sshBridgeFile.takeIf { it.exists() && it.canExecute() }?.absolutePath

    // Check the status of the restic binary by executing it
    suspend fun checkResticStatus() {
        val current = _resticState.value
        if (current is ResticState.Installed && current.fullVersionOutput.isNotBlank()) {
            return
        }
        statusMutex.withLock {
            val lockedCurrent = _resticState.value
            if (lockedCurrent is ResticState.Installed && lockedCurrent.fullVersionOutput.isNotBlank()) {
                return
            }
            withContext(Dispatchers.IO) {
                val resticDeferred = async {
                    probeBinaryVersion(
                        binary = resticFile,
                        missingMessageRes = R.string.restic_error_bundled_not_found
                    )
                }
                val rcloneDeferred = async {
                    probeBinaryVersion(
                        binary = rcloneFile,
                        missingMessageRes = R.string.repo_error_rclone_binary_not_ready
                    )
                }
                _resticState.value = resticDeferred.await()
                _rcloneState.value = rcloneDeferred.await()
            }
        }
    }

    private suspend fun probeBinaryVersion(
        binary: File,
        missingMessageRes: Int
    ): ResticState {
        if (!binary.exists() || !binary.canExecute()) {
            return ResticState.Error(stringResolver(missingMessageRes))
        }
        val (isSuccess, out) = versionCommandRunner(binary)
        return if (isSuccess) {
            val versionOutput = out.firstOrNull()?.trim() ?: stringResolver(R.string.restic_unknown_version)
            val version = versionOutput.split(" ").getOrNull(1) ?: stringResolver(R.string.restic_unknown)
            ResticState.Installed(binary.absolutePath, version, versionOutput)
        } else {
            ResticState.Error(stringResolver(R.string.restic_error_binary_corrupted))
        }
    }

    private fun resolveBundledBinary(libraryName: String = "librestic.so"): File {
        val nativeLibDir = nativeLibDirProvider()
        val directBinary = File(nativeLibDir, libraryName)
        if (directBinary.exists()) {
            return directBinary
        }

        val abi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty()
        if (abi.isNotEmpty()) {
            val fallbackBinary = File(nativeLibDir, "../$abi/$libraryName")
            if (fallbackBinary.exists()) {
                return fallbackBinary
            }
        }

        try {
            Log.w("ResticBinMgr", "Bundled binary $libraryName missing in ${nativeLibDir.absolutePath}")
        } catch (_: Exception) {
        }
        return directBinary
    }
}
