package io.github.hddq.restoid.util

import android.net.Uri
import com.topjohnwu.superuser.Shell
import java.io.File

data class StorageVolumeItem(
    val path: String,
    val name: String,
    val isPrimary: Boolean,
    val userId: Int? = null
)

data class StorageEntryItem(
    val name: String,
    val isDirectory: Boolean
)

internal data class MountProbeHit(
    val index: Int,
    val isDirectory: Boolean
)

object StorageUtils {

    private val WHITESPACE_REGEX = Regex("\\s+")
    private val EXTERNAL_UUID_MOUNT_REGEX = Regex("^/(?:storage|mnt/media_rw)/([A-Fa-f0-9-]+)(?:/.*)?$")
    private val PRIMARY_EMULATED_USER_REGEX = Regex("^/storage/emulated/([0-9]+)$")
    private val USER_EMULATED_MOUNT_REGEX = Regex("^/mnt/user/([0-9]+)/emulated$")
    private val EMULATED_USER_PATH_REGEX = Regex("^/storage/emulated/([0-9]+)(/.*)?$", RegexOption.DOT_MATCHES_ALL)
    private val EXTERNAL_UUID_PATH_REGEX = Regex("^/(?:storage|mnt/media_rw)/([A-Fa-f0-9-]+)(/.*)?$")

    private val DEFAULT_CHECK_DIR_EXISTS: (String) -> Boolean = { path ->
        Shell.cmd("[ -d ${shellQuote(path)} ]").exec().isSuccess
    }
    private val DEFAULT_CHECK_PATH_EXISTS: (String) -> Boolean = { path ->
        Shell.cmd("[ -e ${shellQuote(path)} ]").exec().isSuccess
    }

    /**
     * Converts a SAF Tree URI (e.g., from a directory picker) into a standard file system path.
     * Handles both Primary storage and External SD cards/USB drives.
     */
    fun getPathFromTreeUri(treeUri: Uri): String? =
        StoragePathUtils.getPathFromTreeUri(treeUri)

    /**
     * Normalizes a user-typed or browsed path (or `file://` URI) into a clean absolute filesystem path.
     * Returns null if the input is blank, relative, or a `content://` URI.
     */
    fun normalizeDirectoryPath(raw: String, trimWhitespace: Boolean = true): String? =
        StoragePathUtils.normalizeDirectoryPath(raw, trimWhitespace)

    /**
     * Canonicalizes common Android storage symlinks so paths match the canonical paths used by
     * restic backups (`/data/data` always targets user 0; `/sdcard` targets the current user's
     * shared storage).
     */
    fun canonicalizeAndroidPath(
        path: String,
        userId: Int = runCatching { DeviceUtils.currentUserId() }.getOrDefault(0),
        primaryStoragePath: String = StoragePathUtils.primaryExternalStoragePath(userId)
    ): String = StoragePathUtils.canonicalizeAndroidPath(path, userId, primaryStoragePath)

    /**
     * Resolves any stored custom directory entry (direct path, `file://` URI, or legacy `content://` SAF Tree URI)
     * into a normalized filesystem path without stripping significant trailing spaces from directory names.
     */
    fun resolveCustomDirectoryPath(entry: String): String? =
        StoragePathUtils.resolveCustomDirectoryPath(entry)

    /**
     * Returns a canonical comparison key for a directory entry so equivalent paths
     * (whether added via SAF URI, `file://`, or direct path) are deduplicated accurately.
     */
    fun resolveCustomDirectoryKey(entry: String): String =
        StoragePathUtils.resolveCustomDirectoryKey(entry)

    /**
     * Fast non-blocking check whether [pathOrUri] is a directory or file.
     * Returns true if definitely a directory, false if definitely a file,
     * or null if the path cannot be determined by standard File APIs (e.g. root-only path).
     */
    fun isDirectoryFast(pathOrUri: String): Boolean? {
        val path = resolveCustomDirectoryPath(pathOrUri) ?: pathOrUri
        val file = File(path)
        if (file.isDirectory) return true
        if (file.isFile) return false
        return null
    }

    /**
     * Determines whether [pathOrUri] points to a directory (as opposed to a file).
     * Uses standard File checks first, then a single root shell probe if needed.
     */
    fun isDirectoryPath(pathOrUri: String): Boolean {
        val path = resolveCustomDirectoryPath(pathOrUri) ?: pathOrUri
        val file = File(path)
        if (file.isDirectory) return true
        if (file.isFile) return false
        val isRoot = runCatching { Shell.getShell().isRoot }.getOrDefault(false)
        if (isRoot) {
            val quoted = shellQuote(path)
            val probe = runCatching {
                Shell.cmd(
                    "if [ -d $quoted ]; then echo D; elif [ -f $quoted ]; then echo F; elif [ -e $quoted ]; then echo O; else echo M; fi"
                ).exec()
            }.getOrNull()
            return resolveRootDirectoryProbe(
                isSuccess = probe?.isSuccess == true,
                output = probe?.out.orEmpty(),
                fileName = file.name
            )
        }
        return !file.name.contains(".")
    }

    internal fun resolveRootDirectoryProbe(
        isSuccess: Boolean,
        output: List<String>,
        fileName: String
    ): Boolean {
        if (!isSuccess) return false
        return when (output.firstOrNull()?.trim()) {
            "D" -> true
            "O" -> !fileName.contains(".")
            else -> false
        }
    }

    /**
     * Lists child directory names inside [path], sorted case-insensitively.
     * Returns null when the directory does not exist or cannot be listed.
     */
    fun listChildDirectories(path: String, showHidden: Boolean): List<String>? =
        listChildEntries(path, showHidden, includeFiles = false)?.map { it.name }

    /**
     * Lists child directories and, when requested, regular files inside [path].
     * Root shell fallback supports paths hidden from the app process.
     */
    fun listChildEntries(path: String, showHidden: Boolean, includeFiles: Boolean): List<StorageEntryItem>? {
        val entries = runCatching { File(path).listFiles() }.getOrNull()
            ?.mapNotNull { file ->
                when {
                    file.isDirectory -> StorageEntryItem(file.name, true)
                    file.isFile -> StorageEntryItem(file.name, false)
                    else -> null
                }
            }
            ?: listChildEntriesAsRoot(path)
            ?: return null
        return entries
            .filter { (it.isDirectory || includeFiles) && (showHidden || !it.name.startsWith(".")) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    /**
     * Lists directories and regular files (following symlinks) in [path] with one root shell
     * command. Each entry is written as a `d`/`f` type tag plus its name and a `/` terminator,
     * which cannot occur in names, then hex-encoded so any byte survives the line-based output.
     */
    private fun listChildEntriesAsRoot(path: String): List<StorageEntryItem>? {
        if (!runCatching { Shell.getShell().isRoot }.getOrDefault(false)) return null
        val script = """(cd -- ${shellQuote(path)} 2>/dev/null && for f in * .*; do
            |if [ -d "${'$'}f" ]; then printf 'd%s/' "${'$'}f"; elif [ -f "${'$'}f" ]; then printf 'f%s/' "${'$'}f"; fi
            |done | od -v -An -tx1 | tr -d ' \n')""".trimMargin()
        val result = Shell.cmd(script).exec()
        if (!result.isSuccess) return null
        val bytes = decodeHex(result.out.joinToString("")) ?: return null
        return bytes.toString(Charsets.UTF_8)
            .split('/')
            .filter { it.length > 1 }
            .map { StorageEntryItem(it.substring(1), it[0] == 'd') }
            .filter { it.name != "." && it.name != ".." }
    }

    private fun decodeHex(value: String): ByteArray? {
        if (value.length % 2 != 0) return null
        return runCatching {
            ByteArray(value.length / 2) { index ->
                val high = Character.digit(value[index * 2], 16)
                val low = Character.digit(value[index * 2 + 1], 16)
                require(high >= 0 && low >= 0)
                ((high shl 4) or low).toByte()
            }
        }.getOrNull()
    }

    /**
     * Discovers accessible storage roots: primary shared storage plus mounted external
     * SD cards (`/storage/<UUID>`) and USB OTG drives (`/mnt/media_rw/<UUID>`).
     */
    fun listStorageVolumes(): List<StorageVolumeItem> {
        val volumes = mutableListOf<StorageVolumeItem>()
        val primaryPath = StoragePathUtils.primaryExternalStoragePath()

        if (File(primaryPath).isDirectory) {
            volumes.add(
                StorageVolumeItem(
                    path = primaryPath,
                    name = primaryPath,
                    isPrimary = true
                )
            )
        }

        val isRoot = runCatching { Shell.getShell().isRoot }.getOrDefault(false)
        val mountLines = if (isRoot) {
            runCatching { Shell.cmd("cat /proc/mounts").exec().out }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: runCatching { File("/proc/mounts").readLines() }.getOrDefault(emptyList())
        } else {
            runCatching { File("/proc/mounts").readLines() }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: runCatching { Shell.cmd("cat /proc/mounts").exec().out }.getOrDefault(emptyList())
        }

        if (isRoot) {
            val currentUserId = runCatching { DeviceUtils.currentUserId() }.getOrDefault(0)
            volumes.addAll(discoverOtherUserStorageVolumes(primaryPath, currentUserId, mountLines))
        }

        val discoveredUuids = linkedSetOf<String>()

        for (line in mountLines) {
            val parts = line.split(WHITESPACE_REGEX)
            if (parts.size < 2) continue
            val mountPoint = parts[1].replace("\\040", " ")
            if (mountPoint.startsWith("/storage/emulated") || mountPoint == "/storage/self") continue
            val match = EXTERNAL_UUID_MOUNT_REGEX.matchEntire(mountPoint) ?: continue
            discoveredUuids.add(match.groupValues[1])
        }

        for (uuid in discoveredUuids) {
            val storageCandidate = "/storage/$uuid"
            val mediaRwCandidate = "/mnt/media_rw/$uuid"
            val bestPath = when {
                File(storageCandidate).let { it.isDirectory && it.canRead() } -> storageCandidate
                File(mediaRwCandidate).let { it.isDirectory && it.canRead() } -> mediaRwCandidate
                File(storageCandidate).isDirectory -> storageCandidate
                File(mediaRwCandidate).isDirectory -> mediaRwCandidate
                else -> probeFirstExistingDirectory(mediaRwCandidate, storageCandidate)
            }
            if (bestPath != null && volumes.none { it.path == bestPath }) {
                volumes.add(
                    StorageVolumeItem(
                        path = bestPath,
                        name = uuid,
                        isPrimary = false
                    )
                )
            }
        }

        return volumes
    }

    internal fun discoverOtherUserStorageVolumes(
        primaryPath: String,
        currentUserId: Int,
        mountLines: List<String>
    ): List<StorageVolumeItem> {
        val primaryUserId = PRIMARY_EMULATED_USER_REGEX
            .matchEntire(primaryPath.trimEnd('/'))
            ?.groupValues?.get(1)?.toIntOrNull()
            ?: currentUserId

        return mountLines
            .asSequence()
            .mapNotNull { line ->
                val parts = line.split(WHITESPACE_REGEX)
                if (parts.size < 2) return@mapNotNull null
                val mountPoint = parts[1].replace("\\040", " ")
                val userId = USER_EMULATED_MOUNT_REGEX.matchEntire(mountPoint)
                    ?.groupValues?.get(1)?.toIntOrNull()
                    ?: return@mapNotNull null
                if (userId == primaryUserId) return@mapNotNull null
                StorageVolumeItem(
                    path = "/mnt/user/$userId/emulated/$userId",
                    name = userId.toString(),
                    isPrimary = false,
                    userId = userId
                )
            }
            .distinctBy { it.path }
            .sortedBy { it.userId }
            .toList()
    }

    private fun probeFirstExistingDirectory(vararg paths: String): String? {
        if (paths.isEmpty()) return null
        val script = buildMountProbeScript(
            candidates = paths.toList(),
            relativePath = "",
            includePathFallback = false
        )
        val hit = runCatching {
            parseMountProbeOutput(Shell.cmd(script).exec().out)
        }.getOrNull() ?: return null
        return paths.getOrNull(hit.index)
    }

    internal fun buildMountProbeScript(
        candidates: List<String>,
        relativePath: String,
        includePathFallback: Boolean,
        skipDirCheck: Set<String> = emptySet()
    ): String = buildString {
        val checkChild = includePathFallback && relativePath.isNotEmpty()
        var hasBranch = false
        candidates.forEachIndexed { index, mount ->
            if (mount !in skipDirCheck) {
                append(if (hasBranch) "elif " else "if ")
                append("[ -d ").append(shellQuote(mount)).append(" ]; then echo D:").append(index).append('\n')
                hasBranch = true
            }
            if (checkChild) {
                append(if (hasBranch) "elif " else "if ")
                append("[ -e ").append(shellQuote("$mount$relativePath")).append(" ]; then echo E:").append(index).append('\n')
                hasBranch = true
            }
        }
        if (hasBranch) {
            append("fi")
        }
    }

    internal fun parseMountProbeOutput(outputLines: List<String>): MountProbeHit? {
        val line = outputLines.firstOrNull()?.trim() ?: return null
        return when {
            line.startsWith("D:") -> line.substring(2).toIntOrNull()?.let { MountProbeHit(it, isDirectory = true) }
            line.startsWith("E:") -> line.substring(2).toIntOrNull()?.let { MountProbeHit(it, isDirectory = false) }
            else -> null
        }
    }

    /**
     * Caches `/proc/mounts` and mount-root accessibility probes across multiple
     * [resolvePathForShell] calls within a single operation (e.g. backup preparation).
     */
    class ShellPathResolver(
        private val isRootProvider: () -> Boolean = { runCatching { Shell.getShell().isRoot }.getOrDefault(false) },
        private val currentUserIdProvider: () -> Int = { runCatching { DeviceUtils.currentUserId() }.getOrDefault(0) },
        private val readMounts: () -> List<String> = { Shell.cmd("cat /proc/mounts").exec().out },
        private val checkDirExists: (String) -> Boolean = DEFAULT_CHECK_DIR_EXISTS,
        private val checkPathExists: (String) -> Boolean = DEFAULT_CHECK_PATH_EXISTS
    ) {
        private var cachedIsRoot: Boolean? = null
        private var cachedCurrentUserId: Int? = null
        private var cachedMounts: List<String>? = null
        private val dirExistsCache = mutableMapOf<String, Boolean>()
        private val useBatchedShellProbes: Boolean =
            checkDirExists === DEFAULT_CHECK_DIR_EXISTS && checkPathExists === DEFAULT_CHECK_PATH_EXISTS

        fun resolve(inputPath: String): String = resolvePathForShellInternal(
            inputPath = inputPath,
            isRoot = cachedIsRoot ?: isRootProvider().also { cachedIsRoot = it },
            currentUserId = cachedCurrentUserId ?: currentUserIdProvider().also { cachedCurrentUserId = it },
            readMounts = { cachedMounts ?: readMounts().also { cachedMounts = it } },
            checkDirExists = { dir -> dirExistsCache.getOrPut(dir) { checkDirExists(dir) } },
            findFirstAccessibleMount = ::findFirstAccessibleMount
        )

        private fun findFirstAccessibleMount(
            candidates: List<String>,
            relativePath: String,
            includePathFallback: Boolean
        ): String? {
            if (candidates.isEmpty()) return null
            if (!useBatchedShellProbes) {
                return candidates.firstOrNull { mount ->
                    dirExistsCache.getOrPut(mount) { checkDirExists(mount) } ||
                        (includePathFallback && checkPathExists("$mount$relativePath"))
                }
            }

            val firstKnownDirIndex = candidates.indexOfFirst { dirExistsCache[it] == true }
            if (firstKnownDirIndex == 0) return candidates[0]

            val candidatesToProbe = if (firstKnownDirIndex > 0) {
                candidates.subList(0, firstKnownDirIndex)
            } else {
                candidates
            }
            val skipDirCheck = candidatesToProbe.filterTo(mutableSetOf()) { dirExistsCache[it] == false }
            val script = buildMountProbeScript(
                candidates = candidatesToProbe,
                relativePath = relativePath,
                includePathFallback = includePathFallback,
                skipDirCheck = skipDirCheck
            )
            if (script.isNotEmpty()) {
                val result = runCatching { Shell.cmd(script).exec() }.getOrNull()
                val hit = result?.out?.let(::parseMountProbeOutput)
                if (hit != null && hit.index in candidatesToProbe.indices) {
                    for (i in 0 until hit.index) {
                        dirExistsCache[candidatesToProbe[i]] = false
                    }
                    dirExistsCache[candidatesToProbe[hit.index]] = hit.isDirectory
                    return candidatesToProbe[hit.index]
                }
                if (result?.isSuccess == true) {
                    for (candidate in candidatesToProbe) {
                        dirExistsCache[candidate] = false
                    }
                }
            }
            return if (firstKnownDirIndex > 0) candidates[firstKnownDirIndex] else null
        }
    }

    /**
     * Dynamically resolves a user-space path (e.g., /storage/UUID/...) to a root-space mount path
     * (e.g., /mnt/media_rw/UUID/...) when running in a root shell.
     *
     * This is necessary for root shells because Shell.FLAG_MOUNT_MASTER places the root shell in the
     * global namespace, where user-specific FUSE/SDCardFS mounts under /storage/UUID may be inaccessible.
     * In rootless mode, the shell runs in the app's user namespace where /storage/UUID is accessible
     * directly via FUSE and /mnt/media_rw is blocked by permissions.
     */
    fun resolvePathForShell(inputPath: String): String = ShellPathResolver().resolve(inputPath)

    private fun resolvePathForShellInternal(
        inputPath: String,
        isRoot: Boolean,
        currentUserId: Int,
        readMounts: () -> List<String>,
        checkDirExists: (String) -> Boolean,
        findFirstAccessibleMount: (candidates: List<String>, relativePath: String, includePathFallback: Boolean) -> String?
    ): String {
        val emulatedUserMatch = EMULATED_USER_PATH_REGEX.matchEntire(inputPath)
        if (emulatedUserMatch != null && isRoot) {
            val targetUserId = emulatedUserMatch.groupValues[1].toIntOrNull()
            if (targetUserId != null && targetUserId != currentUserId) {
                val userMountBase = "/mnt/user/$targetUserId/emulated/$targetUserId"
                if (checkDirExists(userMountBase)) {
                    return "$userMountBase${emulatedUserMatch.groupValues[2]}"
                }
            }
        }

        val match = EXTERNAL_UUID_PATH_REGEX.find(inputPath)
        if (match != null) {
            val uuid = match.groupValues[1]
            val relativePath = match.groupValues[2]

            // 1. In rootless mode, prefer /storage/<UUID> if mounted (e.g. SD cards via FUSE),
            //    since /storage has full getattr permissions for untrusted_app.
            if (!isRoot) {
                val storageBase = "/storage/$uuid"
                if (findFirstAccessibleMount(listOf(storageBase), relativePath, true) != null) {
                    return "$storageBase$relativePath"
                }
            }

            // 2. Check /proc/mounts to find an accessible mount point for this UUID
            //    (e.g. /mnt/media_rw/<UUID> for root shells or USB OTG drives in rootless mode).
            val mountPoints = readMounts()
                .asSequence()
                .map { it.split(WHITESPACE_REGEX) }
                .filter { it.size >= 2 }
                .map { it[1] } // Mount point is the second field
                .filter { it.endsWith("/$uuid") }
                .distinct()
                .toList()

            val accessibleMount = findFirstAccessibleMount(mountPoints, relativePath, true)
                ?: mountPoints.firstOrNull()
            if (accessibleMount != null) {
                return "$accessibleMount$relativePath"
            }

            // 3. Fallback: Check /mnt/media_rw/<UUID> and /storage/<UUID>
            val fallbackMount = findFirstAccessibleMount(
                listOf("/mnt/media_rw/$uuid", "/storage/$uuid"),
                "",
                false
            )
            if (fallbackMount != null) {
                return "$fallbackMount$relativePath"
            }
        }

        // Return original if it's primary storage or resolution failed
        return inputPath
    }
}
