package io.github.hddq.restoid.data

import android.content.Context
import android.util.Log
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.ResticConfig
import io.github.hddq.restoid.model.trimForgetHosts
import io.github.hddq.restoid.util.ApkSnapshotPaths
import io.github.hddq.restoid.util.buildResticCommand
import io.github.hddq.restoid.util.chownDirsToApp
import io.github.hddq.restoid.util.isValidEnvironmentVariableName
import io.github.hddq.restoid.util.isValidResticOptionName
import io.github.hddq.restoid.util.isValidResticRepositoryId
import io.github.hddq.restoid.util.resticCacheDir
import io.github.hddq.restoid.util.shellQuote
import io.github.hddq.restoid.util.LenientJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * High-level repository logic.
 * Uses [ResticExecutor] to run commands and maps output to data models.
 * Uses [ResticBinaryManager] mostly to check state availability.
 */
class ResticRepository(
    private val context: Context,
    private val executor: ResticExecutor,
    private val stringResolver: (Int) -> String = { context.getString(it) }
) {

    private val _snapshotsByRepoPath = MutableStateFlow<Map<String, List<SnapshotInfo>>>(emptyMap())
    val snapshotsByRepoPath = _snapshotsByRepoPath.asStateFlow()

    fun clearSnapshots(repoPath: String? = null) {
        if (repoPath == null) {
            _snapshotsByRepoPath.value = emptyMap()
        } else {
            _snapshotsByRepoPath.update { it - repoPath }
        }
    }

    fun getSnapshotsForRepo(repoPath: String?): List<SnapshotInfo>? {
        if (repoPath == null) return null
        return _snapshotsByRepoPath.value[repoPath]
    }

    private fun updateSharedSnapshots(repoPath: String, snapshots: List<SnapshotInfo>) {
        _snapshotsByRepoPath.update { it + (repoPath to snapshots) }
    }

    private suspend fun fetchSnapshotsRaw(
        repoPath: String,
        password: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<String> = withContext(Dispatchers.IO) {
        executor.execute(
            repoPath = repoPath,
            password = password,
            command = "snapshots --json --no-lock",
            failureMessage = context.getString(R.string.restic_failure_load_snapshots),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions
        )
    }

    suspend fun getSnapshots(
        repoPath: String,
        password: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<List<SnapshotInfo>> = withContext(Dispatchers.IO) {
        fetchSnapshotsRaw(repoPath, password, environmentVariables, resticOptions).map { output ->
            val snapshots = parseSnapshotsJson(output)
            updateSharedSnapshots(repoPath, snapshots)
            snapshots
        }
    }

    suspend fun refreshSnapshots(
        repoPath: String,
        password: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<List<SnapshotInfo>> {
        return getSnapshots(repoPath, password, environmentVariables, resticOptions)
    }

    suspend fun refreshSnapshotsStrict(
        repoPath: String,
        password: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<List<SnapshotInfo>> = withContext(Dispatchers.IO) {
        val rawResult = fetchSnapshotsRaw(repoPath, password, environmentVariables, resticOptions)
        rawResult.fold(
            onSuccess = { output ->
                val strictResult = parseSnapshotsJsonStrict(output)
                strictResult.onSuccess { snapshots ->
                    updateSharedSnapshots(repoPath, snapshots)
                }.onFailure {
                    // Keep the current list rather than wiping it when the output is malformed.
                    parseSnapshotsJson(output).takeIf { it.isNotEmpty() }?.let { updateSharedSnapshots(repoPath, it) }
                }
                strictResult
            },
            onFailure = { Result.failure(it) }
        )
    }

    suspend fun check(
        repoPath: String,
        password: String,
        readAllData: Boolean,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap(),
        onOutputLine: ((String) -> Unit)? = null
    ): Result<String> {
        val args = if (readAllData) "check --read-data" else "check"
        val stdoutCallback = onOutputLine?.let { cb ->
            object : CallbackList<String>(Runnable::run, ArrayList()) {
                override fun onAddElement(line: String) {
                    cb(line)
                }
            }
        }
        return executor.execute(
            repoPath,
            password,
            args,
            context.getString(R.string.restic_failure_check_repository),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions,
            stdoutCallback = stdoutCallback
        )
    }

    suspend fun prune(
        repoPath: String,
        password: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap(),
        onOutputLine: ((String) -> Unit)? = null
    ): Result<String> {
        val stdoutCallback = onOutputLine?.let { cb ->
            object : CallbackList<String>(Runnable::run, ArrayList()) {
                override fun onAddElement(line: String) {
                    cb(line)
                }
            }
        }
        val effectiveEnvironment = mapOf("RESTIC_PROGRESS_FPS" to "1") + environmentVariables
        return executor.execute(
            repoPath,
            password,
            "prune",
            context.getString(R.string.restic_failure_prune_repository),
            environmentVariables = effectiveEnvironment,
            resticOptions = resticOptions,
            stdoutCallback = stdoutCallback
        )
    }

    suspend fun ls(
        repoPath: String,
        password: String,
        snapshotId: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap(),
        noLock: Boolean = false
    ): Result<List<String>> {
        return withContext(Dispatchers.IO) {
            val paths = mutableListOf<String>()
            val callback = object : CallbackList<String>(Runnable::run) {
                override fun onAddElement(line: String) {
                    extractJsonStringField(line, "path")?.let { paths.add(it) }
                }
            }
            val result = executor.execute(
                repoPath = repoPath,
                password = password,
                command = buildLsCommand(snapshotId, noLock),
                failureMessage = context.getString(R.string.restic_failure_load_snapshots),
                environmentVariables = environmentVariables,
                resticOptions = resticOptions,
                stdoutCallback = callback
            )

            result.map { paths }
        }
    }

    /** Lists the direct children of [dir] (absolute) in a snapshot, folders first. */
    suspend fun listDirectory(
        repoPath: String,
        password: String,
        snapshotId: String,
        dir: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<List<SnapshotNode>> = executor.execute(
        repoPath = repoPath,
        password = password,
        command = buildLsCommand(snapshotId, noLock = true, dir = dir),
        failureMessage = context.getString(R.string.restic_failure_load_snapshots),
        environmentVariables = environmentVariables,
        resticOptions = resticOptions
    ).mapCatching { output -> withContext(Dispatchers.Default) { parseLsDirectoryJson(output, dir) } }

    suspend fun populateMetadataSizes(
        repoPath: String,
        password: String,
        snapshotId: String,
        metadata: io.github.hddq.restoid.model.RestoidMetadata,
        apkDirByPackage: Map<String, String> = emptyMap(),
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<io.github.hddq.restoid.model.RestoidMetadata> {
        return withContext(Dispatchers.IO) {
            val scanResult = scanSnapshotSizes(
                repoPath = repoPath,
                password = password,
                snapshotId = snapshotId,
                apkDirByPackage = apkDirByPackage,
                customDirectories = metadata.customDirectories.keys,
                environmentVariables = environmentVariables,
                resticOptions = resticOptions
            )
            scanResult.map { scanned ->
                applySnapshotSizesToMetadata(metadata, scanned.appSizes, scanned.customDirSizes)
            }
        }
    }

    suspend fun recoverMetadataFromSnapshot(
        repoPath: String,
        password: String,
        snapshotId: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<io.github.hddq.restoid.model.RestoidMetadata> {
        return withContext(Dispatchers.IO) {
            val scanResult = scanSnapshotSizes(
                repoPath = repoPath,
                password = password,
                snapshotId = snapshotId,
                apkDirByPackage = emptyMap(),
                customDirectories = emptySet(),
                environmentVariables = environmentVariables,
                resticOptions = resticOptions
            )
            scanResult.mapCatching { scanned ->
                val metadataPath = scanned.restoidJsonPath
                    ?: throw IllegalStateException("restoid.json not found in snapshot $snapshotId")
                val content = dump(
                    repoPath = repoPath,
                    password = password,
                    snapshotId = snapshotId,
                    filePath = metadataPath,
                    environmentVariables = environmentVariables,
                    resticOptions = resticOptions
                ).getOrThrow()
                val recoveredMetadata = LenientJson.decodeFromString<io.github.hddq.restoid.model.RestoidMetadata>(content)
                // If custom directories exist in recovered metadata, compute their sizes from the paths seen
                val customDirSizes = if (recoveredMetadata.customDirectories.isNotEmpty()) {
                    val prefixes = customDirectoryPrefixes(recoveredMetadata.customDirectories.keys)
                    val sizes = mutableMapOf<String, Long>()
                    for ((filePath, fileSize) in scanned.otherFileSizes) {
                        val dirPath = matchCustomDirectory(filePath, prefixes) ?: continue
                        sizes[dirPath] = (sizes[dirPath] ?: 0L) + fileSize
                    }
                    sizes
                } else {
                    emptyMap()
                }
                applySnapshotSizesToMetadata(recoveredMetadata, scanned.appSizes, customDirSizes)
            }
        }
    }

    private data class SnapshotScanData(
        val restoidJsonPath: String?,
        val appSizes: Map<String, Map<String, Long>>,
        val customDirSizes: Map<String, Long>,
        val otherFileSizes: List<Pair<String, Long>>
    )

    private suspend fun scanSnapshotSizes(
        repoPath: String,
        password: String,
        snapshotId: String,
        apkDirByPackage: Map<String, String>,
        customDirectories: Set<String>,
        environmentVariables: Map<String, String>,
        resticOptions: Map<String, String>,
        noLock: Boolean = true
    ): Result<SnapshotScanData> {
        val apkPrefixToPkg = apkDirByPackage.entries.associate { (pkg, dir) ->
            "${dir.trimEnd('/')}/" to pkg
        }
        val customDirPrefixes = customDirectoryPrefixes(customDirectories)

        var restoidJsonPath: String? = null
        val appSizes = mutableMapOf<String, MutableMap<String, Long>>()
        val customDirSizes = mutableMapOf<String, Long>()
        val otherFileSizes = mutableListOf<Pair<String, Long>>()

        val callback = object : CallbackList<String>(Runnable::run) {
            override fun onAddElement(line: String) {
                val entry = parseResticLsFileEntry(line) ?: return
                val path = entry.path

                if (restoidJsonPath == null && path.endsWith("/restoid.json")) {
                    restoidJsonPath = path
                    return
                }

                val size = entry.size
                if (size <= 0L) return

                val appMatch = classifyAppFilePath(path, apkPrefixToPkg)
                if (appMatch != null) {
                    val (pkg, component) = appMatch
                    val pkgSizes = appSizes.getOrPut(pkg) { mutableMapOf() }
                    pkgSizes[component] = (pkgSizes[component] ?: 0L) + size
                } else if (customDirPrefixes.isNotEmpty()) {
                    val dirPath = matchCustomDirectory(path, customDirPrefixes) ?: return
                    customDirSizes[dirPath] = (customDirSizes[dirPath] ?: 0L) + size
                } else {
                    otherFileSizes.add(path to size)
                }
            }
        }

        val result = executor.execute(
            repoPath = repoPath,
            password = password,
            command = buildLsCommand(snapshotId, noLock),
            failureMessage = context.getString(R.string.restic_failure_load_snapshots),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions,
            stdoutCallback = callback
        )

        return result.map {
            SnapshotScanData(
                restoidJsonPath = restoidJsonPath,
                appSizes = appSizes,
                customDirSizes = customDirSizes,
                otherFileSizes = otherFileSizes
            )
        }
    }

    private fun customDirectoryPrefixes(directories: Set<String>): Map<String, String> =
        directories.associateWith { "${it.trimEnd('/')}/" }

    /** Returns the first custom directory (from [customDirectoryPrefixes]) that is [path] or contains it. */
    private fun matchCustomDirectory(path: String, prefixes: Map<String, String>): String? =
        prefixes.entries.firstOrNull { (dirPath, prefixWithSlash) ->
            path == dirPath || path.startsWith(prefixWithSlash)
        }?.key

    private fun classifyAppFilePath(
        path: String,
        apkPrefixToPkg: Map<String, String>
    ): Pair<String, String>? {
        return when {
            path.startsWith("/data/user/") -> {
                val userEnd = path.indexOf('/', 11)
                if (userEnd > 11) {
                    val pkgEnd = path.indexOf('/', userEnd + 1)
                    if (pkgEnd > userEnd + 1) {
                        path.substring(userEnd + 1, pkgEnd) to "data"
                    } else null
                } else null
            }
            path.startsWith("/data/data/") -> {
                val pkgEnd = path.indexOf('/', 11)
                if (pkgEnd > 11) {
                    path.substring(11, pkgEnd) to "data"
                } else null
            }
            path.startsWith("/data/user_de/") -> {
                val userEnd = path.indexOf('/', 14)
                if (userEnd > 14) {
                    val pkgEnd = path.indexOf('/', userEnd + 1)
                    if (pkgEnd > userEnd + 1) {
                        path.substring(userEnd + 1, pkgEnd) to "user_de"
                    } else null
                } else null
            }
            path.startsWith("/storage/emulated/") -> {
                val userEnd = path.indexOf('/', 18)
                if (userEnd > 18) {
                    when {
                        path.startsWith("/Android/data/", userEnd) -> {
                            val pkgStart = userEnd + 14
                            val pkgEnd = path.indexOf('/', pkgStart)
                            if (pkgEnd > pkgStart) path.substring(pkgStart, pkgEnd) to "external_data" else null
                        }
                        path.startsWith("/Android/obb/", userEnd) -> {
                            val pkgStart = userEnd + 13
                            val pkgEnd = path.indexOf('/', pkgStart)
                            if (pkgEnd > pkgStart) path.substring(pkgStart, pkgEnd) to "obb" else null
                        }
                        path.startsWith("/Android/media/", userEnd) -> {
                            val pkgStart = userEnd + 15
                            val pkgEnd = path.indexOf('/', pkgStart)
                            if (pkgEnd > pkgStart) path.substring(pkgStart, pkgEnd) to "media" else null
                        }
                        else -> null
                    }
                } else null
            }
            path.startsWith("/${ApkSnapshotPaths.APKS_DIR_NAME}/") -> {
                ApkSnapshotPaths.extractPackageFromSnapshotTreePath(path)?.let { it to "apk" }
            }
            path.startsWith("/data/app/") -> {
                for ((prefixWithSlash, pkg) in apkPrefixToPkg) {
                    if (path.startsWith(prefixWithSlash)) {
                        return pkg to "apk"
                    }
                }
                val firstSlash = path.indexOf('/', 10)
                if (firstSlash > 10) {
                    val firstSeg = path.substring(10, firstSlash)
                    val appDirSeg = if (firstSeg.startsWith("~~")) {
                        val secondSlash = path.indexOf('/', firstSlash + 1)
                        if (secondSlash > firstSlash + 1) path.substring(firstSlash + 1, secondSlash) else null
                    } else {
                        firstSeg
                    }
                    if (appDirSeg != null) {
                        val dashIdx = appDirSeg.indexOf('-')
                        if (dashIdx > 0) {
                            appDirSeg.substring(0, dashIdx) to "apk"
                        } else null
                    } else null
                } else null
            }
            else -> null
        }
    }

    private fun applySnapshotSizesToMetadata(
        metadata: io.github.hddq.restoid.model.RestoidMetadata,
        appSizes: Map<String, Map<String, Long>>,
        customDirSizes: Map<String, Long>
    ): io.github.hddq.restoid.model.RestoidMetadata {
        val updatedApps = metadata.apps.mapValues { (packageName, appMeta) ->
            val detailedSizes = appSizes[packageName].orEmpty()
            val totalAppSize = detailedSizes.values.sum()
            appMeta.copy(
                size = if (totalAppSize > 0L) totalAppSize else appMeta.size,
                detailedSizes = if (detailedSizes.isNotEmpty()) detailedSizes else appMeta.detailedSizes
            )
        }
        val updatedCustomDirs = if (customDirSizes.isNotEmpty()) {
            metadata.customDirectories.mapValues { (dirPath, dirMeta) ->
                val calculatedSize = customDirSizes[dirPath]
                if (calculatedSize != null && calculatedSize > 0L) {
                    dirMeta.copy(size = calculatedSize)
                } else {
                    dirMeta
                }
            }
        } else {
            metadata.customDirectories
        }
        return metadata.copy(apps = updatedApps, customDirectories = updatedCustomDirs)
    }

    suspend fun dump(
        repoPath: String,
        password: String,
        snapshotId: String,
        filePath: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap(),
        noLock: Boolean = false
    ): Result<String> {
        val command = buildDumpCommand(snapshotId, filePath, noLock)
            ?: return Result.failure(
                IllegalArgumentException(context.getString(R.string.restic_failure_relative_snapshot_path, filePath))
            )
        return executor.execute(
            repoPath = repoPath,
            password = password,
            command = command,
            failureMessage = context.getString(R.string.restic_executor_failure_command),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions
        )
    }

    /** Writes one snapshot file to [target] and hands it to the app user so it can be read without root. */
    suspend fun dumpToFile(
        repoPath: String,
        password: String,
        snapshotId: String,
        filePath: String,
        target: File,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<File> {
        val command = buildDumpCommand(snapshotId, filePath, noLock = true, target = target.absolutePath)
            ?: return Result.failure(
                IllegalArgumentException(context.getString(R.string.restic_failure_relative_snapshot_path, filePath))
            )
        return executor.execute(
            repoPath = repoPath,
            password = password,
            command = command,
            environmentVariables = environmentVariables,
            resticOptions = resticOptions
        ).map {
            withContext(Dispatchers.IO) { chownDirsToApp(listOfNotNull(target.parentFile)) }
            target
        }
    }

    suspend fun unlock(
        repoPath: String,
        password: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<String> {
        return executor.execute(
            repoPath,
            password,
            "unlock",
            context.getString(R.string.restic_failure_unlock_repository),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions
        )
    }

    suspend fun forget(
        repoPath: String,
        password: String,
        keepLast: Int,
        keepDaily: Int,
        keepWeekly: Int,
        keepMonthly: Int,
        keepYearly: Int = 0,
        forgetAllHosts: Boolean = true,
        forgetHosts: List<String> = emptyList(),
        forgetTags: List<String> = emptyList(),
        forgetGroupByHost: Boolean = true,
        forgetGroupByTags: Boolean = true,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<String> {
        val forgetCommand = buildForgetCommand(
            keepLast = keepLast,
            keepDaily = keepDaily,
            keepWeekly = keepWeekly,
            keepMonthly = keepMonthly,
            keepYearly = keepYearly,
            forgetAllHosts = forgetAllHosts,
            forgetHosts = forgetHosts,
            forgetTags = forgetTags,
            forgetGroupByHost = forgetGroupByHost,
            forgetGroupByTags = forgetGroupByTags
        ).getOrElse { failure ->
            return Result.failure(failure)
        }

        return executor.execute(
            repoPath,
            password,
            forgetCommand,
            context.getString(R.string.restic_failure_forget_snapshots),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions
        )
    }

    suspend fun forgetDryRun(
        repoPath: String,
        password: String,
        keepLast: Int,
        keepDaily: Int,
        keepWeekly: Int,
        keepMonthly: Int,
        keepYearly: Int = 0,
        forgetAllHosts: Boolean = true,
        forgetHosts: List<String> = emptyList(),
        forgetTags: List<String> = emptyList(),
        forgetGroupByHost: Boolean = true,
        forgetGroupByTags: Boolean = true,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<ForgetDryRunResult> = withContext(Dispatchers.IO) {
        val forgetCommand = buildForgetCommand(
            keepLast = keepLast,
            keepDaily = keepDaily,
            keepWeekly = keepWeekly,
            keepMonthly = keepMonthly,
            keepYearly = keepYearly,
            forgetAllHosts = forgetAllHosts,
            forgetHosts = forgetHosts,
            forgetTags = forgetTags,
            forgetGroupByHost = forgetGroupByHost,
            forgetGroupByTags = forgetGroupByTags,
            dryRun = true,
            jsonOutput = true,
            noLock = true
        ).getOrElse { failure ->
            return@withContext Result.failure(failure)
        }

        executor.execute(
            repoPath = repoPath,
            password = password,
            command = forgetCommand,
            failureMessage = context.getString(R.string.restic_failure_forget_snapshots),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions
        ).fold(
            onSuccess = { output -> parseForgetDryRunJson(output) },
            onFailure = { Result.failure(it) }
        )
    }

    internal fun buildForgetCommand(
        keepLast: Int,
        keepDaily: Int,
        keepWeekly: Int,
        keepMonthly: Int,
        keepYearly: Int = 0,
        forgetAllHosts: Boolean = true,
        forgetHosts: List<String> = emptyList(),
        forgetTags: List<String> = emptyList(),
        forgetGroupByHost: Boolean = true,
        forgetGroupByTags: Boolean = true,
        dryRun: Boolean = false,
        jsonOutput: Boolean = false,
        noLock: Boolean = false
    ): Result<String> {
        val forgetOptions = buildString {
            if (keepLast > 0) append(" --keep-last $keepLast")
            if (keepDaily > 0) append(" --keep-daily $keepDaily")
            if (keepWeekly > 0) append(" --keep-weekly $keepWeekly")
            if (keepMonthly > 0) append(" --keep-monthly $keepMonthly")
            if (keepYearly > 0) append(" --keep-yearly $keepYearly")
        }

        if (forgetOptions.isBlank()) {
            return Result.failure(Exception(stringResolver(R.string.restic_failure_no_forget_policy)))
        }

        val hostOptions = if (forgetAllHosts) {
            ""
        } else {
            val normalizedHosts = trimForgetHosts(forgetHosts)
            if (normalizedHosts.isEmpty()) {
                return Result.failure(Exception(stringResolver(R.string.restic_failure_no_forget_hosts)))
            }
            normalizedHosts.joinToString("") { " --host ${shellQuote(it)}" }
        }

        val groupByFields = buildList {
            if (forgetGroupByHost) add("host")
            if (forgetGroupByTags) add("tags")
        }
        val groupByOption = if (groupByFields.isEmpty()) {
            " --group-by ''"
        } else {
            " --group-by ${groupByFields.joinToString(",")}"
        }
        val sanitizedTags = io.github.hddq.restoid.model.BackupTagRules.sanitizeBackupTags(forgetTags)
        val tagOptions = if (sanitizedTags.isEmpty()) {
            " --tag 'restoid,backup'"
        } else {
            sanitizedTags.joinToString("") { " --tag ${shellQuote("restoid,backup,$it")}" }
        }
        val extraOptions = buildString {
            if (dryRun) append(" --dry-run")
            if (jsonOutput) append(" --json")
            if (noLock) append(" --no-lock")
        }
        return Result.success("forget$forgetOptions$hostOptions$groupByOption$tagOptions$extraOptions")
    }

    internal fun parseForgetDryRunJson(output: String): Result<ForgetDryRunResult> {
        val trimmed = output.trim()
        if (trimmed.isEmpty()) {
            return Result.success(ForgetDryRunResult(groups = emptyList()))
        }
        return runCatching {
            val jsonText = if (trimmed.startsWith("[")) {
                trimmed
            } else {
                val startIdx = trimmed.indexOf('[')
                val endIdx = trimmed.lastIndexOf(']')
                if (startIdx >= 0 && endIdx > startIdx) {
                    trimmed.substring(startIdx, endIdx + 1)
                } else {
                    trimmed
                }
            }
            val root = LenientJson.parseToJsonElement(jsonText) as? JsonArray
                ?: throw IllegalStateException("Unexpected forget dry-run JSON output")

            val groups = root.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val host = obj["host"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val groupTags = (obj["tags"] as? JsonArray)
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    .orEmpty()

                val reasonsBySnapshotId = mutableMapOf<String, List<String>>()
                (obj["reasons"] as? JsonArray)?.forEach { reasonEl ->
                    val reasonObj = reasonEl as? JsonObject ?: return@forEach
                    val snapObj = reasonObj["snapshot"] as? JsonObject ?: return@forEach
                    val snapId = snapObj["id"]?.jsonPrimitive?.contentOrNull
                        ?: snapObj["short_id"]?.jsonPrimitive?.contentOrNull
                        ?: return@forEach
                    val matches = (reasonObj["matches"] as? JsonArray)
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                        .orEmpty()
                    reasonsBySnapshotId[snapId] = matches
                }

                fun parseDryRunSnapshot(snapEl: JsonObject, includeReasons: Boolean): ForgetDryRunSnapshot? {
                    val id = snapEl["id"]?.jsonPrimitive?.contentOrNull
                        ?: snapEl["short_id"]?.jsonPrimitive?.contentOrNull
                        ?: return null
                    val shortId = snapEl["short_id"]?.jsonPrimitive?.contentOrNull ?: id.take(8)
                    val time = snapEl["time"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val hostname = snapEl["hostname"]?.jsonPrimitive?.contentOrNull
                    val tags = (snapEl["tags"] as? JsonArray)
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                        .orEmpty()
                    val reasons = if (includeReasons) {
                        reasonsBySnapshotId[id] ?: reasonsBySnapshotId[shortId].orEmpty()
                    } else {
                        emptyList()
                    }
                    return ForgetDryRunSnapshot(
                        id = id,
                        shortId = shortId,
                        time = time,
                        hostname = hostname,
                        tags = tags,
                        keepReasons = reasons
                    )
                }

                val keep = (obj["keep"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonObject)?.let { s -> parseDryRunSnapshot(s, includeReasons = true) } }
                    .orEmpty()
                val remove = (obj["remove"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonObject)?.let { s -> parseDryRunSnapshot(s, includeReasons = false) } }
                    .orEmpty()

                ForgetDryRunGroup(
                    host = host,
                    tags = groupTags,
                    keep = keep,
                    remove = remove
                )
            }
            ForgetDryRunResult(groups = groups)
        }
    }

    suspend fun forgetSnapshot(
        repoPath: String,
        password: String,
        snapshotId: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<Unit> = forgetSnapshots(
        repoPath = repoPath,
        password = password,
        snapshotIds = listOf(snapshotId),
        environmentVariables = environmentVariables,
        resticOptions = resticOptions
    )

    suspend fun forgetSnapshots(
        repoPath: String,
        password: String,
        snapshotIds: Collection<String>,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<Unit> {
        val ids = normalizeForgetSnapshotIds(snapshotIds)
        if (ids.isEmpty()) return Result.success(Unit)

        return executor.execute(
            repoPath,
            password,
            buildForgetSnapshotsCommand(ids),
            context.getString(R.string.restic_failure_delete_snapshot),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions
        )
            .map {
                _snapshotsByRepoPath.update { currentMap ->
                    val existing = currentMap[repoPath] ?: return@update currentMap
                    currentMap + (repoPath to removeForgottenSnapshots(existing, ids))
                }
            }
    }

    suspend fun updateSnapshotTags(
        repoPath: String,
        password: String,
        snapshotId: String,
        addTags: List<String>,
        removeTags: List<String>,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<List<SnapshotInfo>> = updateSnapshotsTags(
        repoPath = repoPath,
        password = password,
        snapshotIds = listOf(snapshotId),
        addTags = addTags,
        removeTags = removeTags,
        environmentVariables = environmentVariables,
        resticOptions = resticOptions
    )

    suspend fun updateSnapshotsTags(
        repoPath: String,
        password: String,
        snapshotIds: Collection<String>,
        addTags: List<String>,
        removeTags: List<String>,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<List<SnapshotInfo>> {
        val command = buildTagSnapshotsCommand(snapshotIds, addTags, removeTags)
            ?: return Result.success(_snapshotsByRepoPath.value[repoPath].orEmpty())

        val tagResult = executor.execute(
            repoPath = repoPath,
            password = password,
            command = command,
            failureMessage = context.getString(R.string.restic_failure_update_tags),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions
        )
        return tagResult.fold(
            onSuccess = { refreshSnapshots(repoPath, password, environmentVariables, resticOptions) },
            onFailure = { Result.failure(it) }
        )
    }

    suspend fun removeTagsFromAllSnapshots(
        repoPath: String,
        password: String,
        tagNames: Collection<String>,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<List<SnapshotInfo>> {
        val command = buildRemoveTagsFromAllSnapshotsCommand(tagNames)
            ?: return Result.success(_snapshotsByRepoPath.value[repoPath].orEmpty())

        val tagResult = executor.execute(
            repoPath = repoPath,
            password = password,
            command = command,
            failureMessage = context.getString(R.string.restic_failure_update_tags),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions
        )
        return tagResult.fold(
            onSuccess = { refreshSnapshots(repoPath, password, environmentVariables, resticOptions) },
            onFailure = { Result.failure(it) }
        )
    }

    internal fun buildForgetMetadataSnapshotsCommand(): String =
        "forget --keep-last $METADATA_SNAPSHOT_KEEP_LAST --group-by host --tag 'restoid,metadata'"

    suspend fun forgetMetadataSnapshots(
        repoPath: String,
        password: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<String> {
        val command = buildForgetMetadataSnapshotsCommand()
        return executor.execute(
            repoPath,
            password,
            command,
            context.getString(R.string.restic_failure_forget_metadata),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions
        )
    }

    suspend fun getConfig(
        repoPath: String,
        password: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<ResticConfig> {
        return executor.execute(
            repoPath,
            password,
            "cat config --json --no-lock",
            context.getString(R.string.restic_failure_get_repo_config),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions
        )
            .mapCatching { jsonOutput ->
                LenientJson.decodeFromString<ResticConfig>(jsonOutput).also { config ->
                    // The id becomes a restic argument and a metadata directory name, so accept only real restic ids.
                    check(isValidResticRepositoryId(config.id)) { context.getString(R.string.restic_failure_get_repo_config) }
                }
            }
    }

    suspend fun changePassword(
        repoPath: String,
        oldPassword: String,
        newPassword: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<Unit> {
        val trimmedNewPassword = newPassword.trim()
        val (command, stdin) = if (trimmedNewPassword.isEmpty()) {
            "key passwd --new-insecure-no-password" to null
        } else {
            "key passwd --new-password-file /dev/stdin" to trimmedNewPassword
        }
        return executor.execute(
            repoPath,
            oldPassword,
            command,
            context.getString(R.string.restic_failure_change_password),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions,
            stdin = stdin
        ).map { }
    }

    suspend fun restore(
        repoPath: String,
        password: String,
        snapshotId: String,
        targetPath: String,
        pathsToRestore: List<String>,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap()
    ): Result<String> {
        val includes = pathsToRestore.joinToString("") { " --include ${shellQuote(it)}" }
        val command = "restore --target ${shellQuote(targetPath)}$includes -- ${shellQuote(snapshotId)}"
        return executor.execute(
            repoPath,
            password,
            command,
            context.getString(R.string.restic_failure_restore_snapshot),
            environmentVariables = environmentVariables,
            resticOptions = resticOptions
        )
    }

    suspend fun backupMetadata(
        repositoryId: String,
        repoPath: String,
        password: String,
        deviceHostname: String,
        environmentVariables: Map<String, String> = emptyMap(),
        resticOptions: Map<String, String> = emptyMap(),
        existingSnapshots: List<SnapshotInfo>? = getSnapshotsForRepo(repoPath)
    ) {
        // Backing up metadata requires specific CD commands to avoid recursive paths in the snapshot.
        // We bypass the executor here to replicate the pre-refactor logic exactly.

        if (environmentVariables.keys.any { !isValidEnvironmentVariableName(it) }) return
        if (resticOptions.keys.any { !isValidResticOptionName(it) }) return

        val resticPath = executor.binaryPath() ?: return

        try {
            val metadataDir = File(context.filesDir, "metadata")
            if (!metadataDir.exists() || !metadataDir.isDirectory) return

            val tags = listOf("restoid", "metadata")
            val tagFlags = tags.joinToString(" ") { "--tag '$it'" }

            // Use 'cd' to ensure relative paths in the backup for simpler restore.
            // This specific structure prevents absolute path recursion in the snapshot.
            val command = "cd ${shellQuote(metadataDir.absolutePath)} && " + buildResticCommand(
                resticPath = resticPath,
                repoPath = repoPath,
                password = password,
                cacheDir = resticCacheDir(context.cacheDir),
                subcommand = "backup --host ${shellQuote(deviceHostname)} --json $tagFlags -- ${shellQuote(repositoryId)}",
                environmentVariables = environmentVariables,
                resticOptions = resticOptions
            )

            withContext(Dispatchers.IO) {
                val result = Shell.cmd(command).exec()
                if (!result.isSuccess) {
                    Log.e("ResticRepo", "Metadata backup failed: ${result.err.joinToString("\n")}")
                } else if (shouldForgetMetadataSnapshots(existingSnapshots, deviceHostname)) {
                    // After a successful metadata backup, prune old metadata snapshots only when
                    // the retention limit could actually be exceeded.
                    val forgetResult = forgetMetadataSnapshots(repoPath, password, environmentVariables, resticOptions)
                    if (forgetResult.isFailure) {
                        Log.e("ResticRepo", "Forgetting old metadata snapshots failed: ${forgetResult.exceptionOrNull()?.message}")
                    } else {
                        Log.d("ResticRepo", "Successfully forgot old metadata snapshots.")
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("ResticRepo", "Exception during metadata backup", e)
        }
    }

    // --- JSON Parsing Helpers ---

    internal fun parseSnapshotsJsonStrict(jsonOutput: String): Result<List<SnapshotInfo>> {
        return runCatching {
            val trimmed = jsonOutput.trim()
            require(trimmed.isNotEmpty()) { "Empty snapshots JSON output" }
            val array = LenientJson.parseToJsonElement(trimmed).jsonArray
            array.map { element ->
                parseSnapshotElement(element.jsonObject)
                    ?: throw IllegalArgumentException("Snapshot entry missing id")
            }
        }
    }

    // `restic snapshots --json` prints one JSON array on stdout; NDJSON lines are accepted as a fallback.
    internal fun parseSnapshotsJson(jsonOutput: String): List<SnapshotInfo> {
        val trimmed = jsonOutput.trim()
        if (trimmed.startsWith("[")) {
            return runCatching {
                LenientJson.parseToJsonElement(trimmed).jsonArray.mapNotNull { parseSnapshotElement(it.jsonObject) }
            }.getOrDefault(emptyList())
        }
        return trimmed.lines().mapNotNull { line ->
            line.trim().takeIf { it.startsWith("{") }?.let(::parseSnapshotObject)
        }
    }

    internal fun parseSnapshotElement(obj: JsonObject): SnapshotInfo? {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull
            ?: obj["short_id"]?.jsonPrimitive?.contentOrNull
            ?: return null
        val time = obj["time"]?.jsonPrimitive?.contentOrNull
            ?: runCatching { context.getString(R.string.restic_unknown) }.getOrDefault("Unknown")
        val paths = obj["paths"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        val tags = obj["tags"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        val hostname = obj["hostname"]?.jsonPrimitive?.contentOrNull
        val tree = obj["tree"]?.jsonPrimitive?.contentOrNull
        return SnapshotInfo(id, time, paths, tags, hostname, tree)
    }

    internal fun parseSnapshotObject(jsonObj: String): SnapshotInfo? {
        return try {
            val element = LenientJson.parseToJsonElement(jsonObj).jsonObject
            parseSnapshotElement(element)
        } catch (e: Exception) {
            val id = extractJsonField(jsonObj, "id") ?: extractJsonField(jsonObj, "short_id") ?: return null
            val time = extractJsonField(jsonObj, "time") ?: runCatching { context.getString(R.string.restic_unknown) }.getOrDefault("Unknown")
            val paths = extractJsonArrayField(jsonObj, "paths")
            val tags = extractJsonArrayField(jsonObj, "tags")
            val hostname = extractJsonField(jsonObj, "hostname")
            val tree = extractJsonField(jsonObj, "tree")
            SnapshotInfo(id, time, paths, tags, hostname, tree)
        }
    }

    private fun extractJsonField(json: String, field: String): String? =
        extractJsonStringField(json, field)

    private fun extractJsonArrayField(json: String, field: String): List<String> {
        val match = Regex("\"$field\"\\s*:\\s*\\[([^\\]]*)\\]").find(json)?.groupValues?.get(1) ?: return emptyList()
        if (match.isBlank()) return emptyList()
        return match.split(",").map { it.trim().removeSurrounding("\"") }.filter { it.isNotEmpty() }
    }
}

internal const val METADATA_SNAPSHOT_KEEP_LAST = 5

internal fun buildLsCommand(snapshotId: String, noLock: Boolean, dir: String? = null): String {
    val noLockFlag = if (noLock) " --no-lock" else ""
    val dirArg = dir?.let { " ${shellQuote(it)}" }.orEmpty()
    return "ls --json$noLockFlag -- ${shellQuote(snapshotId)}$dirArg"
}

data class SnapshotNode(
    val name: String,
    val path: String,
    val type: String,
    val size: Long,
    val modifiedAt: String
) {
    val isDirectory: Boolean get() = type == "dir"
}

// `ls <snap> <dir>` also prints the snapshot, <dir> itself and its ancestors; keep only direct children.
internal fun parseLsDirectoryJson(output: String, dir: String): List<SnapshotNode> {
    val parent = dir.trimEnd('/').ifEmpty { "/" }
    return output.lineSequence()
        .filter { it.isNotBlank() }
        .mapNotNull { line ->
            val obj = runCatching { LenientJson.parseToJsonElement(line).jsonObject }.getOrNull() ?: return@mapNotNull null
            fun field(name: String) = obj[name]?.jsonPrimitive?.contentOrNull
            if ((field("message_type") ?: field("struct_type")) != "node") return@mapNotNull null
            val path = field("path") ?: return@mapNotNull null
            if (path == parent || path.substringBeforeLast('/').ifEmpty { "/" } != parent) return@mapNotNull null
            SnapshotNode(
                name = field("name") ?: path.substringAfterLast('/'),
                path = path,
                type = field("type").orEmpty(),
                size = field("size")?.toLongOrNull() ?: 0L,
                modifiedAt = field("mtime").orEmpty()
            )
        }
        .sortedWith(compareBy<SnapshotNode> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        .toList()
}

/** Returns null for a relative [filePath]: snapshot paths are absolute, so anything else is not from restic. */
internal fun buildDumpCommand(snapshotId: String, filePath: String, noLock: Boolean, target: String? = null): String? {
    if (!filePath.startsWith("/")) return null
    val noLockFlag = if (noLock) " --no-lock" else ""
    val targetFlag = target?.let { " --target ${shellQuote(it)}" }.orEmpty()
    return "dump$noLockFlag$targetFlag -- ${shellQuote(snapshotId)} ${shellQuote(filePath)}"
}

internal fun shouldForgetMetadataSnapshots(
    existingSnapshots: List<SnapshotInfo>?,
    deviceHostname: String,
    keepLast: Int = METADATA_SNAPSHOT_KEEP_LAST
): Boolean {
    if (existingSnapshots == null) return true
    val countsByHost = mutableMapOf<String, Int>()
    for (snapshot in existingSnapshots) {
        if ("restoid" in snapshot.tags && "metadata" in snapshot.tags) {
            val host = snapshot.hostname.orEmpty()
            countsByHost[host] = (countsByHost[host] ?: 0) + 1
        }
    }
    // Account for the newly created metadata snapshot for deviceHostname.
    countsByHost[deviceHostname] = (countsByHost[deviceHostname] ?: 0) + 1
    return countsByHost.values.any { it > keepLast }
}

internal data class ResticLsFileEntry(
    val path: String,
    val size: Long
)

private fun skipJsonWhitespace(s: String, start: Int): Int {
    var i = start
    val len = s.length
    while (i < len) {
        val c = s[i]
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n') i++ else break
    }
    return i
}

private fun parseJsonStringEnd(s: String, quotePos: Int): Int {
    var i = quotePos + 1
    val len = s.length
    while (i < len) {
        when (s[i]) {
            '\\' -> i += 2
            '"' -> return i
            else -> i++
        }
    }
    return -1
}

private fun decodeJsonString(s: String, quotePos: Int, endQuotePos: Int): String {
    val start = quotePos + 1
    var firstEscape = -1
    for (idx in start until endQuotePos) {
        if (s[idx] == '\\') {
            firstEscape = idx
            break
        }
    }
    if (firstEscape < 0) return s.substring(start, endQuotePos)

    val sb = StringBuilder(endQuotePos - start)
    sb.append(s, start, firstEscape)
    var i = firstEscape
    while (i < endQuotePos) {
        val c = s[i]
        if (c == '\\' && i + 1 < endQuotePos) {
            when (val esc = s[i + 1]) {
                '"' -> sb.append('"')
                '\\' -> sb.append('\\')
                '/' -> sb.append('/')
                'b' -> sb.append('\b')
                'f' -> sb.append('\u000C')
                'n' -> sb.append('\n')
                'r' -> sb.append('\r')
                't' -> sb.append('\t')
                'u' -> {
                    if (i + 5 < endQuotePos) {
                        val hex = s.substring(i + 2, i + 6).toIntOrNull(16)
                        if (hex != null) {
                            sb.append(hex.toChar())
                            i += 4
                        } else {
                            sb.append('u')
                        }
                    } else {
                        sb.append('u')
                    }
                }
                else -> sb.append(esc)
            }
            i += 2
        } else {
            sb.append(c)
            i++
        }
    }
    return sb.toString()
}

private fun jsonKeyEquals(s: String, quotePos: Int, endQuotePos: Int, target: String): Boolean {
    val contentLen = endQuotePos - quotePos - 1
    if (contentLen == target.length) {
        var hasEscape = false
        for (idx in (quotePos + 1) until endQuotePos) {
            if (s[idx] == '\\') {
                hasEscape = true
                break
            }
        }
        if (!hasEscape) {
            return s.regionMatches(quotePos + 1, target, 0, target.length)
        }
    }
    return decodeJsonString(s, quotePos, endQuotePos) == target
}

private fun skipJsonValue(s: String, start: Int): Int {
    val len = s.length
    if (start >= len) return -1
    return when (s[start]) {
        '"' -> {
            val end = parseJsonStringEnd(s, start)
            if (end < 0) -1 else end + 1
        }
        '{', '[' -> {
            var depth = 0
            var i = start
            while (i < len) {
                when (s[i]) {
                    '"' -> {
                        val end = parseJsonStringEnd(s, i)
                        if (end < 0) return -1
                        i = end + 1
                    }
                    '{', '[' -> {
                        depth++
                        i++
                    }
                    '}', ']' -> {
                        depth--
                        i++
                        if (depth == 0) return i
                    }
                    else -> i++
                }
            }
            -1
        }
        else -> {
            var i = start
            while (i < len) {
                val c = s[i]
                if (c == ',' || c == '}' || c == ']' || c == ' ' || c == '\t' || c == '\r' || c == '\n') break
                i++
            }
            if (i == start) -1 else i
        }
    }
}

internal fun extractJsonStringField(json: String, field: String): String? {
    val len = json.length
    var i = skipJsonWhitespace(json, 0)
    if (i >= len || json[i] != '{') return null
    i++

    while (i < len) {
        i = skipJsonWhitespace(json, i)
        if (i >= len || json[i] == '}') return null
        if (json[i] == ',') {
            i++
            continue
        }
        if (json[i] != '"') return null
        val keyStart = i
        val keyEnd = parseJsonStringEnd(json, keyStart)
        if (keyEnd < 0) return null

        i = skipJsonWhitespace(json, keyEnd + 1)
        if (i >= len || json[i] != ':') return null
        i = skipJsonWhitespace(json, i + 1)
        if (i >= len) return null

        if (jsonKeyEquals(json, keyStart, keyEnd, field)) {
            if (json[i] != '"') {
                i = skipJsonValue(json, i)
                if (i < 0) return null
                continue
            }
            val valEnd = parseJsonStringEnd(json, i)
            return if (valEnd >= 0) decodeJsonString(json, i, valEnd) else null
        }

        i = skipJsonValue(json, i)
        if (i < 0) return null
    }
    return null
}

internal fun parseResticLsFileEntry(line: String): ResticLsFileEntry? {
    val len = line.length
    var i = skipJsonWhitespace(line, 0)
    if (i >= len || line[i] != '{') return null
    i++

    var isFile = false
    var path: String? = null
    var size = 0L
    var hasSize = false

    while (i < len) {
        i = skipJsonWhitespace(line, i)
        if (i >= len || line[i] == '}') break
        if (line[i] == ',') {
            i++
            continue
        }
        if (line[i] != '"') return null
        val keyStart = i
        val keyEnd = parseJsonStringEnd(line, keyStart)
        if (keyEnd < 0) return null

        i = skipJsonWhitespace(line, keyEnd + 1)
        if (i >= len || line[i] != ':') return null
        i = skipJsonWhitespace(line, i + 1)
        if (i >= len) return null

        when {
            jsonKeyEquals(line, keyStart, keyEnd, "type") -> {
                if (line[i] != '"') return null
                val valEnd = parseJsonStringEnd(line, i)
                if (valEnd < 0) return null
                if (!jsonKeyEquals(line, i, valEnd, "file")) return null
                isFile = true
                i = valEnd + 1
            }
            jsonKeyEquals(line, keyStart, keyEnd, "path") -> {
                if (line[i] == '"') {
                    val valEnd = parseJsonStringEnd(line, i)
                    if (valEnd < 0) return null
                    path = decodeJsonString(line, i, valEnd)
                    i = valEnd + 1
                } else {
                    i = skipJsonValue(line, i)
                    if (i < 0) return null
                }
            }
            jsonKeyEquals(line, keyStart, keyEnd, "size") -> {
                if (line[i] in '0'..'9') {
                    var numEnd = i
                    var parsed = 0L
                    var overflow = false
                    while (numEnd < len) {
                        val c = line[numEnd]
                        if (c in '0'..'9') {
                            val digit = (c - '0').toLong()
                            if (!overflow && parsed <= (Long.MAX_VALUE - digit) / 10L) {
                                parsed = parsed * 10L + digit
                            } else {
                                overflow = true
                            }
                            numEnd++
                        } else {
                            break
                        }
                    }
                    if (numEnd == len || line[numEnd] == ',' || line[numEnd] == '}' ||
                        line[numEnd] == ' ' || line[numEnd] == '\t' || line[numEnd] == '\r' || line[numEnd] == '\n'
                    ) {
                        size = if (overflow) 0L else parsed
                        hasSize = true
                        i = numEnd
                    } else {
                        i = skipJsonValue(line, i)
                        if (i < 0) return null
                    }
                } else {
                    i = skipJsonValue(line, i)
                    if (i < 0) return null
                }
            }
            else -> {
                i = skipJsonValue(line, i)
                if (i < 0) return null
            }
        }

        if (isFile && path != null && hasSize) break
    }

    if (!isFile) return null
    val resolvedPath = path?.takeIf { it.isNotEmpty() } ?: return null
    return ResticLsFileEntry(path = resolvedPath, size = size)
}

data class SnapshotInfo(
    val id: String,
    val time: String,
    val paths: List<String>,
    val tags: List<String>,
    val hostname: String? = null,
    val tree: String? = null
)

data class ForgetDryRunSnapshot(
    val id: String,
    val shortId: String,
    val time: String,
    val hostname: String?,
    val tags: List<String>,
    val keepReasons: List<String> = emptyList()
)

data class ForgetDryRunGroup(
    val host: String,
    val tags: List<String>,
    val keep: List<ForgetDryRunSnapshot>,
    val remove: List<ForgetDryRunSnapshot>
)

data class ForgetDryRunResult(
    val groups: List<ForgetDryRunGroup>
) {
    val totalKeep: Int get() = groups.sumOf { it.keep.size }
    val totalRemove: Int get() = groups.sumOf { it.remove.size }
}

private const val FULL_SNAPSHOT_ID_LENGTH = 64

internal fun normalizeForgetSnapshotIds(snapshotIds: Collection<String>): List<String> =
    snapshotIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

internal fun buildForgetSnapshotsCommand(snapshotIds: List<String>): String =
    "forget -- ${snapshotIds.joinToString(" ") { shellQuote(it) }}"

internal fun removeForgottenSnapshots(
    existing: List<SnapshotInfo>,
    forgottenIds: List<String>
): List<SnapshotInfo> {
    if (forgottenIds.isEmpty()) return existing
    val exactIds = forgottenIds.toHashSet()
    val shortPrefixes = forgottenIds.filter { it.length < FULL_SNAPSHOT_ID_LENGTH }
    return existing.filterNot { snapshot ->
        snapshot.id in exactIds || shortPrefixes.any { prefix -> snapshot.id.startsWith(prefix) }
    }
}

internal fun buildTagSnapshotCommand(
    snapshotId: String,
    addTags: List<String>,
    removeTags: List<String>
): String? = buildTagSnapshotsCommand(
    snapshotIds = listOf(snapshotId),
    addTags = addTags,
    removeTags = removeTags
)

internal fun buildTagSnapshotsCommand(
    snapshotIds: Collection<String>,
    addTags: List<String>,
    removeTags: List<String>
): String? {
    val ids = normalizeForgetSnapshotIds(snapshotIds)
    val adds = addTags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val removes = removeTags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    if (ids.isEmpty() || (adds.isEmpty() && removes.isEmpty())) return null

    val parts = buildList {
        add("tag")
        adds.forEach { add("--add ${shellQuote(it)}") }
        removes.forEach { add("--remove ${shellQuote(it)}") }
        add("--")
        ids.forEach { add(shellQuote(it)) }
    }
    return parts.joinToString(" ")
}

internal fun buildRemoveTagsFromAllSnapshotsCommand(tagNames: Collection<String>): String? {
    val names = tagNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    if (names.isEmpty()) return null
    val parts = buildList {
        add("tag")
        names.forEach { add("--remove ${shellQuote(it)}") }
        names.forEach { add("--tag ${shellQuote(it)}") }
    }
    return parts.joinToString(" ")
}

private data class SnapshotFingerprint(
    val tree: String?,
    val time: String,
    val hostname: String?,
    val paths: List<String>
)

private fun SnapshotInfo.fingerprint(): SnapshotFingerprint =
    SnapshotFingerprint(tree = tree, time = time, hostname = hostname, paths = paths)

internal fun matchRetaggedSnapshotIds(
    before: List<SnapshotInfo>,
    after: List<SnapshotInfo>
): Map<String, String> {
    val afterIds = after.mapTo(HashSet()) { it.id }
    val beforeIds = before.mapTo(HashSet()) { it.id }
    val removed = before.filter { it.id !in afterIds }
    val added = after.filter { it.id !in beforeIds }
    if (removed.isEmpty() || added.isEmpty()) return emptyMap()

    val addedByFingerprint = added.groupBy { it.fingerprint() }.mapValues { it.value.toMutableList() }
    val matches = mutableMapOf<String, String>()
    for (oldSnapshot in removed) {
        val candidates = addedByFingerprint[oldSnapshot.fingerprint()]
        val matched = candidates?.removeFirstOrNull()
        if (matched != null) {
            matches[oldSnapshot.id] = matched.id
        }
    }
    return matches
}
