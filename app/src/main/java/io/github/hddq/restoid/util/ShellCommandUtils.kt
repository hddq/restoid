package io.github.hddq.restoid.util

import com.topjohnwu.superuser.Shell
import java.io.File

private val ENV_NAME_REGEX = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
private val RESTIC_OPTION_NAME_REGEX = Regex("^[A-Za-z0-9_.-]+$")

fun isValidEnvironmentVariableName(name: String): Boolean {
    return ENV_NAME_REGEX.matches(name)
}

fun isValidResticOptionName(name: String): Boolean {
    return RESTIC_OPTION_NAME_REGEX.matches(name)
}

fun shellQuote(value: String): String {
    return "'" + value.replace("'", "'\"'\"'") + "'"
}

/** Escapes a filesystem path so restic's filepath.Match-based filters treat it literally. */
fun escapeResticPattern(path: String): String {
    return path.replace(Regex("([\\\\*?\\[\\]])"), "\\\\$1")
}

fun buildShellEnvironmentPrefix(environmentVariables: Map<String, String>): String {
    if (environmentVariables.isEmpty()) return ""

    return environmentVariables.entries
        .sortedBy { it.key }
        .joinToString(" ") { (name, value) ->
            "$name=${shellQuote(value)}"
        }
}

fun buildResticOptionFlags(options: Map<String, String>): String {
    if (options.isEmpty()) return ""

    return options.entries
        .sortedBy { it.key }
        .joinToString(" ") { (name, value) ->
            "-o ${shellQuote("$name=$value")}"
        }
}

/** Root and non-root shells use separate restic caches so cache file ownership never conflicts. */
fun resticCacheDir(appCacheDir: File): String {
    return File(appCacheDir, if (Shell.getShell().isRoot) "restic" else "restic-user").absolutePath
}

/**
 * Reassigns root-created restic cache files back to the app UID so Android's UID and
 * cache project quotas stay consistent (preventing negative "User data" and a disabled
 * "Clear storage" button in Android App Info).
 */
fun chownResticCacheToApp(appCacheDir: File) {
    chownDirToApp(File(appCacheDir, "restic"))
}

/**
 * Reassigns files under `filesDir/rclone` (such as `rclone.conf`) back to the app UID.
 * Root-executed restic spawns rclone as root, which atomically rewrites `rclone.conf` as
 * `root:root` (mode 0600) when refreshing OAuth tokens, locking the app process out.
 */
fun chownRcloneConfigToApp(appFilesDir: File) {
    chownDirToApp(File(appFilesDir, "rclone"))
}

private fun chownDirToApp(dir: File) {
    try {
        if (!Shell.getShell().isRoot) return
        val uid = android.os.Process.myUid()
        val path = shellQuote(dir.absolutePath)
        Shell.cmd("if [ -d $path ]; then chown -hR $uid:$uid $path 2>/dev/null; fi").exec()
    } catch (_: Exception) {
    }
}

/**
 * Default CA certificate search path for Go binaries (`restic`, `rclone`) on Android.
 * Go's `crypto/x509` checks `/system/etc/security/cacerts` and the obsolete
 * `/data/misc/keychain/certs-added`, missing Android 14+ APEX system roots and
 * user-installed CAs under `/data/misc/user/<userId>/cacerts-added`.
 */
fun androidSslCertDir(userId: Int = currentAndroidUserId()): String =
    "/apex/com.android.conscrypt/cacerts:/system/etc/security/cacerts:/data/misc/user/$userId/cacerts-added"

private fun currentAndroidUserId(): Int =
    runCatching { android.os.Process.myUid() / 100_000 }.getOrDefault(0)

fun withDefaultAndroidSslCertDir(
    environmentVariables: Map<String, String>,
    sslCertDir: String = androidSslCertDir()
): Map<String, String> {
    if (!environmentVariables["SSL_CERT_DIR"].isNullOrBlank() ||
        !environmentVariables["SSL_CERT_FILE"].isNullOrBlank()
    ) {
        return environmentVariables
    }
    return environmentVariables + ("SSL_CERT_DIR" to sslCertDir)
}

/**
 * Default temp directory for Go binaries (`restic`, `rclone`) on Android.
 * Go's `os.TempDir()` falls back to `/data/local/tmp` when `TMPDIR` is unset,
 * which is `shell:shell` (0771) and not writable in non-root app shells.
 */
fun withDefaultTmpDir(
    environmentVariables: Map<String, String>,
    tmpDir: String?
): Map<String, String> {
    if (tmpDir.isNullOrBlank() || !environmentVariables["TMPDIR"].isNullOrBlank()) {
        return environmentVariables
    }
    return environmentVariables + ("TMPDIR" to tmpDir)
}

/**
 * Builds a full restic invocation. [subcommand] is appended verbatim, so callers must
 * shell-quote any values inside it.
 */
fun buildResticCommand(
    resticPath: String,
    repoPath: String,
    password: String,
    cacheDir: String,
    subcommand: String,
    environmentVariables: Map<String, String> = emptyMap(),
    resticOptions: Map<String, String> = emptyMap(),
    retryLock: Boolean = true,
    timeoutSeconds: Int? = null
): String = buildString {
    // resticCacheDir(context.cacheDir) places the restic cache directly inside context.cacheDir,
    // which Android guarantees exists and is writable by both the app UID and root.
    val envWithDefaults = withDefaultTmpDir(
        withDefaultAndroidSslCertDir(environmentVariables),
        tmpDir = File(cacheDir).parent
    )
    val envPrefix = buildShellEnvironmentPrefix(envWithDefaults)
    if (envPrefix.isNotEmpty()) append(envPrefix).append(' ')
    // Clear user-set password sources; restic prefers them over RESTIC_PASSWORD.
    // Trim like restic did when it read the password from a file.
    append("RESTIC_PASSWORD_FILE= RESTIC_PASSWORD_COMMAND= ")
    append("RESTIC_PASSWORD=").append(shellQuote(password.trim())).append(' ')
    append("RESTIC_CACHE_DIR=").append(shellQuote(cacheDir)).append(' ')
    if (timeoutSeconds != null) append("timeout ").append(timeoutSeconds).append("s ")
    append(shellQuote(resticPath)).append(' ')
    if (retryLock) append("--retry-lock 5s ")
    val optionFlags = buildResticOptionFlags(resticOptions)
    if (optionFlags.isNotEmpty()) append(optionFlags).append(' ')
    append("-r ").append(shellQuote(repoPath)).append(' ')
    append(subcommand)
}

fun buildResticExcludeFlags(excludePatterns: List<String>): String {
    if (excludePatterns.isEmpty()) return ""

    return excludePatterns
        .distinct()
        .joinToString(" ") { pattern ->
            "--exclude ${shellQuote(pattern)}"
        }
}

fun buildCustomFileRestoreCommand(sourcePath: String, targetPath: String): String {
    val cleanTargetPath = targetPath.trimEnd('/').ifEmpty { "/" }
    val quotedSource = shellQuote(sourcePath)
    val quotedTarget = shellQuote(cleanTargetPath)
    return "rm -rf $quotedTarget && cp -a $quotedSource $quotedTarget"
}

fun buildCustomDirectoryRestoreCommand(sourcePath: String, targetPath: String): String {
    val cleanTargetPath = targetPath.trimEnd('/').ifEmpty { "/" }
    val quotedSource = shellQuote(sourcePath)
    val quotedTarget = shellQuote(cleanTargetPath)
    val quotedSourceContents = shellQuote("${sourcePath.trimEnd('/').ifEmpty { "" }}/.")
    val quotedTargetDir = shellQuote(if (cleanTargetPath == "/") "/" else "$cleanTargetPath/")

    val cleanupScript = buildString {
        append("dst_base=\"\$1\"; shift; ")
        append("for rel do ")
        append("target=\"\$dst_base/\$rel\"; ")
        append("if [ -L \"\$target\" ]; then ")
        append("rm -rf \"\$target\"; ")
        append("elif [ -d \"\$rel\" ] && [ ! -L \"\$rel\" ]; then ")
        append("if [ -e \"\$target\" ] && [ ! -d \"\$target\" ]; then ")
        append("rm -rf \"\$target\"; ")
        append("fi; ")
        append("elif [ -e \"\$target\" ] && { [ -L \"\$rel\" ] || [ ! -f \"\$rel\" ] || [ ! -f \"\$target\" ]; }; then ")
        append("rm -rf \"\$target\"; ")
        append("fi; ")
        append("done")
    }

    val useInPlaceCopy = isExternalStoragePath(cleanTargetPath) &&
        cleanTargetPath != "/mnt/media_rw" &&
        !cleanTargetPath.startsWith("/mnt/media_rw/")
    val copyFlags = if (useInPlaceCopy) "-af" else "-a --remove-destination"

    return "if [ -L $quotedTarget ] || [ ! -d $quotedTarget ]; then " +
        "rm -rf $quotedTarget && mkdir -p $quotedTarget; " +
        "else " +
        "(if (set -o pipefail) 2>/dev/null; then set -o pipefail; fi; cd $quotedSource && find . -mindepth 1 -print0 | xargs -0 -r -n 200 sh -c '$cleanupScript' sh $quotedTarget); " +
        "fi && " +
        "cp $copyFlags $quotedSourceContents $quotedTargetDir"
}

private val USER_EMULATED_STORAGE_REGEX = Regex("^/mnt/user/[0-9]+/emulated(?:/.*)?$", RegexOption.DOT_MATCHES_ALL)

fun isExternalStoragePath(path: String): Boolean {
    val normalized = path.trimEnd('/')
    return normalized == "/sdcard" || normalized.startsWith("/sdcard/") ||
        normalized == "/storage" || normalized.startsWith("/storage/") ||
        normalized == "/mnt/media_rw" || normalized.startsWith("/mnt/media_rw/") ||
        USER_EMULATED_STORAGE_REGEX.matches(normalized)
}

fun isSelinuxXattrError(messages: List<String>): Boolean {
    return messages.any { message ->
        message.contains("security.selinux", ignoreCase = true) ||
            message.contains("xattr", ignoreCase = true)
    }
}

fun buildCustomSelinuxRestoreCommand(
    sourcePath: String,
    targetPath: String,
    isDirectory: Boolean,
    stagingDefaultContext: String?,
    useSnapshotContexts: Boolean
): String {
    val cleanSourcePath = sourcePath.trimEnd('/').ifEmpty { "/" }
    val cleanTargetPath = targetPath.trimEnd('/').ifEmpty { "/" }
    val quotedSource = shellQuote(cleanSourcePath)
    val quotedTarget = shellQuote(cleanTargetPath)

    if (!useSnapshotContexts) {
        return if (isDirectory) {
            "restorecon -RF $quotedTarget"
        } else {
            "restorecon -F $quotedTarget"
        }
    }

    val quotedDefaultContext = shellQuote(stagingDefaultContext.orEmpty())
    if (!isDirectory) {
        return "ctx=\$(stat -c \"%C\" $quotedSource 2>/dev/null); " +
            "if [ -n \"\$ctx\" ] && [ \"\$ctx\" != \"?\" ] && [ \"\$ctx\" != $quotedDefaultContext ]; then " +
            "chcon -h \"\$ctx\" $quotedTarget || restorecon -F $quotedTarget; " +
            "else " +
            "restorecon -F $quotedTarget; " +
            "fi"
    }

    val relabelScript = buildString {
        append("src_base=\"\$1\"; dst_base=\"\$2\"; default_ctx=\"\$3\"; shift 3; ")
        append("rc=0; ")
        append("for rel do ")
        append("if [ \"\$rel\" = \".\" ]; then ")
        append("src=\"\$src_base\"; dst=\"\$dst_base\"; ")
        append("else ")
        append("clean_rel=\"\${rel#./}\"; ")
        append("src=\"\$src_base/\$clean_rel\"; ")
        append("if [ \"\$dst_base\" = \"/\" ]; then dst=\"/\$clean_rel\"; else dst=\"\$dst_base/\$clean_rel\"; fi; ")
        append("fi; ")
        append("ctx=\$(stat -c \"%C\" \"\$src\" 2>/dev/null); ")
        append("if [ -n \"\$ctx\" ] && [ \"\$ctx\" != \"?\" ] && [ \"\$ctx\" != \"\$default_ctx\" ]; then ")
        append("chcon -h \"\$ctx\" \"\$dst\" 2>/dev/null || restorecon -F \"\$dst\" 2>/dev/null || rc=1; ")
        append("else ")
        append("restorecon -F \"\$dst\" 2>/dev/null || rc=1; ")
        append("fi; ")
        append("done; ")
        append("exit \$rc")
    }

    return "(if (set -o pipefail) 2>/dev/null; then set -o pipefail; fi; cd $quotedSource && find . -print0 | xargs -0 -r -n 200 sh -c '$relabelScript' sh $quotedSource $quotedTarget $quotedDefaultContext)"
}

