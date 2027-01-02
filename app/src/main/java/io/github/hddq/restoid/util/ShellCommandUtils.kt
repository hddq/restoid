package io.github.hddq.restoid.util

import com.topjohnwu.superuser.Shell
import java.io.File

private val ENV_NAME_REGEX = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
private val RESTIC_OPTION_NAME_REGEX = Regex("^[A-Za-z0-9_.-]+$")
private val RESTIC_REPOSITORY_ID_REGEX = Regex("^[0-9a-f]{64}$")
private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

fun isValidEnvironmentVariableName(name: String): Boolean {
    return ENV_NAME_REGEX.matches(name)
}

fun isValidResticOptionName(name: String): Boolean {
    return RESTIC_OPTION_NAME_REGEX.matches(name)
}

/** restic writes the config id as the lowercase hex of 32 random bytes (`restic.NewRandomID().String()`). */
fun isValidResticRepositoryId(id: String): Boolean {
    return RESTIC_REPOSITORY_ID_REGEX.matches(id)
}

/** Android's manifest package name rules; `android` is the only package allowed without a dot. */
fun isValidPackageName(name: String): Boolean {
    return name == "android" || PACKAGE_NAME_REGEX.matches(name)
}

fun shellQuote(value: String): String {
    return "'" + value.replace("'", "'\"'\"'") + "'"
}

/** Escapes a filesystem path so restic's filepath.Match-based filters treat it literally. */
fun escapeResticPattern(path: String): String {
    return path.replace(Regex("([\\\\*?\\[\\]])"), "\\\\$1")
}

enum class ExcludePatternError {
    EMPTY,
    NEGATION_UNSUPPORTED,
    INVALID_SYNTAX
}

/**
 * Validates a restic exclude pattern using Go `filepath.Match` segment syntax rules.
 * Negation (`!`) and path traversal (`.` / `..`) are rejected so scoped custom-folder patterns
 * cannot escape their included directory roots.
 */
fun validateResticExcludePattern(rawPattern: String): ExcludePatternError? {
    val trimmed = rawPattern.trim()
    if (trimmed.isEmpty()) return ExcludePatternError.EMPTY
    if (trimmed.startsWith("!")) return ExcludePatternError.NEGATION_UNSUPPORTED
    if (trimmed.any { it == '\u0000' || it == '\n' || it == '\r' }) {
        return ExcludePatternError.INVALID_SYNTAX
    }
    val segments = trimmed.split('/').filter { it.isNotEmpty() }
    if (segments.isEmpty()) return ExcludePatternError.INVALID_SYNTAX
    for (segment in segments) {
        if (segment == "." || segment == ".." || !isValidGoGlobSegment(segment)) {
            return ExcludePatternError.INVALID_SYNTAX
        }
    }
    return null
}

private fun isValidGoGlobSegment(segment: String): Boolean {
    var i = 0
    while (i < segment.length) {
        when (segment[i]) {
            '\\' -> {
                if (i + 1 >= segment.length) return false
                i += 2
            }
            '[' -> {
                i++
                if (i < segment.length && segment[i] == '^') i++
                var count = 0
                while (true) {
                    if (i >= segment.length) return false
                    if (segment[i] == ']' && count > 0) {
                        i++
                        break
                    }
                    i = consumeGoGlobClassChar(segment, i) ?: return false
                    count++
                    if (i < segment.length && segment[i] == '-') {
                        i = consumeGoGlobClassChar(segment, i + 1) ?: return false
                    }
                }
            }
            else -> i++
        }
    }
    return true
}

private fun consumeGoGlobClassChar(segment: String, index: Int): Int? {
    if (index >= segment.length) return null
    val ch = segment[index]
    if (ch == ']' || ch == '-') return null
    if (ch == '\\') {
        return if (index + 1 < segment.length) index + 2 else null
    }
    return index + 1
}

/**
 * Expands user-entered custom-folder exclude patterns into rooted restic `--exclude` patterns
 * scoped strictly under [includedDirectoryRoots]. Relative patterns match at any depth inside each
 * root (`<root>/**/<pattern>`); patterns starting with `/` anchor directly under each root
 * (`<root>/<pattern>`).
 *
 * Any path in [protectedPaths] (such as app data roots or staged device-data directories) that
 * overlaps an included custom directory root is appended as a restic negation (`!<escapedPath>`)
 * so custom-folder patterns never filter files belonging to app or device-data backups. Callers
 * must place the returned list before default app excludes and explicit path exclusions.
 */
fun expandScopedExcludePatterns(
    patterns: List<String>,
    includedDirectoryRoots: List<String>,
    protectedPaths: List<String> = emptyList()
): List<String> {
    if (patterns.isEmpty() || includedDirectoryRoots.isEmpty()) return emptyList()
    val normalizedRoots = includedDirectoryRoots
        .map { it.trimEnd('/') }
        .distinct()
    val escapedRoots = normalizedRoots.map(::escapeResticPattern)
    val scopedPatterns = buildList {
        for (raw in patterns) {
            val trimmed = raw.trim()
            if (validateResticExcludePattern(trimmed) != null) continue
            val anchored = trimmed.startsWith("/")
            val body = trimmed.split('/').filter { it.isNotEmpty() }.joinToString("/")
            if (body.isEmpty()) continue
            val relativeBody = if (anchored) {
                body
            } else {
                var rel = body
                while (rel.startsWith("**/")) {
                    rel = rel.removePrefix("**/")
                }
                rel
            }
            for (escapedRoot in escapedRoots) {
                val expanded = when {
                    anchored -> "$escapedRoot/$relativeBody"
                    relativeBody == "**" -> "$escapedRoot/**"
                    else -> "$escapedRoot/**/$relativeBody"
                }
                add(expanded)
            }
        }
    }.distinct()
    if (scopedPatterns.isEmpty() || protectedPaths.isEmpty()) return scopedPatterns

    val protectionNegations = protectedPaths
        .map { it.trimEnd('/') }
        .filter { it.isNotEmpty() }
        .distinct()
        .filter { protectedPath ->
            normalizedRoots.any { root ->
                root.isEmpty() ||
                    protectedPath == root ||
                    protectedPath.startsWith("$root/") ||
                    root.startsWith("$protectedPath/")
            }
        }
        .map { "!${escapeResticPattern(it)}" }

    return scopedPatterns + protectionNegations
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
    chownDirsToApp(listOf(File(appCacheDir, "restic")))
}

/**
 * Reassigns files under `filesDir/rclone` (such as `rclone.conf`) back to the app UID.
 * Root-executed restic spawns rclone as root, which atomically rewrites `rclone.conf` as
 * `root:root` (mode 0600) when refreshing OAuth tokens, locking the app process out.
 */
fun chownRcloneConfigToApp(appFilesDir: File) {
    chownDirsToApp(listOf(File(appFilesDir, "rclone")))
}

/**
 * Reassigns root-owned files under the restic cache (and optionally `filesDir/rclone`
 * when rclone was used) back to the app UID in a single shell invocation.
 */
fun chownResticDirsToApp(
    appCacheDir: File,
    appFilesDir: File,
    includeRcloneConfig: Boolean
) {
    val dirs = buildList(2) {
        add(File(appCacheDir, "restic"))
        if (includeRcloneConfig) {
            add(File(appFilesDir, "rclone"))
        }
    }
    chownDirsToApp(dirs)
}

internal fun buildChownDirsToAppCommand(dirs: List<File>, uid: Int): String? {
    if (dirs.isEmpty()) return null
    return dirs.joinToString("; ") { dir ->
        val path = shellQuote(dir.absolutePath)
        "if [ -d $path ]; then find $path ! -user $uid -exec chown -h $uid:$uid {} + 2>/dev/null; fi"
    }
}

fun chownDirsToApp(dirs: List<File>) {
    try {
        if (!Shell.getShell().isRoot) return
        val command = buildChownDirsToAppCommand(dirs, android.os.Process.myUid()) ?: return
        Shell.cmd(command).exec()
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
    val trimmedPassword = password.trim()
    val insecureNoPassword = trimmedPassword.isEmpty()
    append("RESTIC_PASSWORD_FILE= RESTIC_PASSWORD_COMMAND= ")
    if (insecureNoPassword) {
        append("RESTIC_PASSWORD= ")
    } else {
        append("RESTIC_PASSWORD=").append(shellQuote(trimmedPassword)).append(' ')
    }
    append("RESTIC_CACHE_DIR=").append(shellQuote(cacheDir)).append(' ')
    if (timeoutSeconds != null) append("timeout ").append(timeoutSeconds).append("s ")
    append(shellQuote(resticPath)).append(' ')
    if (insecureNoPassword) append("--insecure-no-password ")
    if (retryLock) append("--retry-lock 5s ")
    val optionFlags = buildResticOptionFlags(resticOptions)
    if (optionFlags.isNotEmpty()) append(optionFlags).append(' ')
    append("-r ").append(shellQuote(repoPath)).append(' ')
    append(subcommand)
}

fun buildResticExcludeFlags(excludePatterns: List<String>): String {
    if (excludePatterns.isEmpty()) return ""

    val effective = if (excludePatterns.any { it.startsWith("!") }) {
        // Order across `!` negations is semantic in restic, so only deduplicate within
        // contiguous segments between polarity changes.
        buildList(excludePatterns.size) {
            val seenExcludes = HashSet<String>()
            val seenNegations = HashSet<String>()
            for (pattern in excludePatterns) {
                if (pattern.startsWith("!")) {
                    if (seenNegations.add(pattern)) {
                        add(pattern)
                        seenExcludes.clear()
                    }
                } else if (seenExcludes.add(pattern)) {
                    add(pattern)
                    seenNegations.clear()
                }
            }
        }
    } else {
        excludePatterns.distinct()
    }

    return effective.joinToString(" ") { pattern ->
        "--exclude ${shellQuote(pattern)}"
    }
}

private val USER_EMULATED_STORAGE_REGEX = Regex("^/mnt/user/[0-9]+/emulated(?:/.*)?$", RegexOption.DOT_MATCHES_ALL)

fun isExternalStoragePath(path: String): Boolean {
    val normalized = path.trimEnd('/')
    return normalized == "/sdcard" || normalized.startsWith("/sdcard/") ||
        normalized == "/storage" || normalized.startsWith("/storage/") ||
        normalized == "/mnt/media_rw" || normalized.startsWith("/mnt/media_rw/") ||
        USER_EMULATED_STORAGE_REGEX.matches(normalized)
}

private val SELINUX_XATTR_ERROR_TOKENS = listOf(
    "security.selinux",
    "lsetxattr",
    "setxattr",
    "lremovexattr",
    "removexattr",
    "xattr.lset",
    "xattr.lremove"
)

fun isSelinuxXattrError(messages: List<String>): Boolean {
    return messages.any { message ->
        SELINUX_XATTR_ERROR_TOKENS.any { token ->
            message.contains(token, ignoreCase = true)
        }
    }
}

