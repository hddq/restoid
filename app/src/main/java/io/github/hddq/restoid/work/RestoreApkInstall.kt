package io.github.hddq.restoid.work

import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.data.runPrivilegedBridgeCallWithCancellation
import io.github.hddq.restoid.model.AppArchiveMetadata
import io.github.hddq.restoid.model.InstallArchivedPackagePayload
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import io.github.hddq.restoid.util.LenientJson
import io.github.hddq.restoid.util.shellQuote
import java.io.File
import org.json.JSONObject

internal data class RestoredApkFile(
    val file: File,
    val sizeBytes: Long
)

internal fun parseRestoredApkStatOutput(lines: List<String>): List<RestoredApkFile> {
    return lines.mapNotNull { rawLine ->
        val line = rawLine.trimEnd('\r', '\n')
        val spaceIndex = line.indexOf(' ')
        if (spaceIndex <= 0 || spaceIndex == line.lastIndex) return@mapNotNull null
        val size = line.substring(0, spaceIndex).toLongOrNull() ?: return@mapNotNull null
        val path = line.substring(spaceIndex + 1)
        if (size < 0L || path.isBlank()) return@mapNotNull null
        RestoredApkFile(file = File(path), sizeBytes = size)
    }.sortedBy { it.file.absolutePath }
}

internal fun buildInstallArchivedPayloadJson(
    userId: Int,
    packageName: String,
    installerPackageName: String,
    packageSource: Int?,
    versionCode: Long,
    archiveInfo: AppArchiveMetadata
): String {
    return LenientJson.encodeToString(
        InstallArchivedPackagePayload.serializer(),
        InstallArchivedPackagePayload(
            userId = userId,
            packageName = packageName,
            installerPackageName = installerPackageName,
            packageSource = packageSource?.takeIf { it > 0 },
            versionCode = versionCode,
            archiveInfo = archiveInfo
        )
    )
}

internal fun buildInstallCreateCommands(
    targetUserId: Int,
    allowDowngrade: Boolean,
    restoreInstallSource: Boolean,
    installerPackageName: String?,
    packageSource: Int?,
    sdkInt: Int = Build.VERSION.SDK_INT
): List<String> {
    val baseCommand = buildString {
        append("pm install-create --user ")
        append(targetUserId)
        append(if (allowDowngrade) " -r -d" else " -r")
    }
    val bases = if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        listOf("$baseCommand --bypass-low-target-sdk-block", baseCommand)
    } else {
        listOf(baseCommand)
    }
    if (!restoreInstallSource) {
        return bases
    }

    val installer = installerPackageName?.trim()?.takeIf { it.isNotEmpty() }
    val validPackageSource = packageSource?.takeIf { sdkInt >= Build.VERSION_CODES.TIRAMISU && it > 0 }

    return bases.flatMap { base ->
        buildList {
            if (installer != null && validPackageSource != null) {
                add("$base -i ${shellQuote(installer)} --package-source $validPackageSource")
                add("$base -i ${shellQuote(installer)}")
            } else if (installer != null) {
                add("$base -i ${shellQuote(installer)}")
            } else if (validPackageSource != null) {
                add("$base --package-source $validPackageSource")
            }
            add(base)
        }
    }
}

internal fun createInstallSession(
    commands: List<String>,
    packageName: String,
    runCommand: (String) -> Pair<Boolean, List<String>> = { cmd ->
        Shell.cmd(cmd).exec().let { it.isSuccess to it.out }
    }
): String? {
    for ((attemptIndex, createCmd) in commands.withIndex()) {
        val (isSuccess, output) = runCommand(createCmd)
        val parsedSessionId = output.firstOrNull()
            ?.substringAfterLast('[')
            ?.substringBefore(']')
            ?.takeIf { it.isNotBlank() }
        if (isSuccess && parsedSessionId != null) {
            return parsedSessionId
        }
        if (attemptIndex < commands.lastIndex) {
            Log.w(
                "RestoreOperationRunner",
                "Failed to create install session for $packageName with '$createCmd'; retrying with fallback"
            )
        }
    }
    return null
}

/** Shizuku runs as shell, which cannot read our cache dir, so the APKs are handed over as file descriptors. */
internal suspend fun installApksWithBridge(
    bridge: IPrivilegedBridge,
    createCommands: List<String>,
    apkFiles: List<File>,
    shouldStop: () -> Boolean
): String? {
    val descriptors = mutableListOf<ParcelFileDescriptor>()
    return try {
        apkFiles.forEach { descriptors += ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        val result = JSONObject(
            runPrivilegedBridgeCallWithCancellation(bridge, shouldStop) {
                bridge.installPackage(createCommands.toTypedArray(), descriptors.toTypedArray())
            }
        )
        if (result.optBoolean("ok")) null else result.optString("error")
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: e.javaClass.simpleName
    } finally {
        descriptors.forEach { runCatching { it.close() } }
    }
}

internal fun findRestoredApkFiles(restoredContentDir: File): List<RestoredApkFile> {
    val dirPath = shellQuote(restoredContentDir.absolutePath)
    val findResult = Shell.cmd(
        "if [ -e $dirPath ]; then find $dirPath -type f -name '*.apk' -exec stat -c '%s %n' '{}' '+'; fi"
    ).exec()
    if (!findResult.isSuccess) {
        Log.w(
            "RestoreOperationRunner",
            "Failed to scan restored APKs in ${restoredContentDir.absolutePath}: ${findResult.err.joinToString(" ")}"
        )
        return emptyList()
    }
    return parseRestoredApkStatOutput(findResult.out)
}
