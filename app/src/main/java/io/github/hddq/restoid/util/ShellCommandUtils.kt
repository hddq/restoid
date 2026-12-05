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
    val envPrefix = buildShellEnvironmentPrefix(environmentVariables)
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
        append("else ")
        append("rm -rf \"\$target\"; ")
        append("fi; ")
        append("done")
    }

    return "if [ -L $quotedTarget ] || [ ! -d $quotedTarget ]; then " +
        "rm -rf $quotedTarget && mkdir -p $quotedTarget; " +
        "fi && " +
        "(cd $quotedSource && find . -mindepth 1 -exec sh -c '$cleanupScript' sh $quotedTarget {} +) && " +
        "cp -a $quotedSourceContents $quotedTargetDir"
}

