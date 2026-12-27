package io.github.hddq.restoid.util

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import com.topjohnwu.superuser.Shell
import java.io.File
import java.net.URI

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

object StorageUtils {

    /**
     * Converts a SAF Tree URI (e.g., from a directory picker) into a standard file system path.
     * Handles both Primary storage and External SD cards/USB drives.
     */
    fun getPathFromTreeUri(treeUri: Uri): String? {
        val authority = treeUri.authority ?: return null
        val host = authority.substringAfter('@')
        if (host != "com.android.externalstorage.documents") {
            return null
        }
        val userIdFromAuthority = authority.substringBefore('@', "").takeIf { it.isNotEmpty() && it.all(Char::isDigit) }

        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val split = docId.split(":", limit = 2)
        if (split.size > 1) {
            val type = split[0]
            val path = split[1].trimStart('/')
            val basePath = if (type == "primary") {
                if (userIdFromAuthority != null) {
                    "/storage/emulated/$userIdFromAuthority"
                } else {
                    runCatching { Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') }
                        .getOrDefault("/storage/emulated/0")
                }
            } else {
                // Handle SD cards and USB drives where type is the UUID
                "/storage/$type"
            }
            return if (path.isEmpty()) basePath else "$basePath/$path"
        }
        return null
    }

    /**
     * Normalizes a user-typed or browsed path (or `file://` URI) into a clean absolute filesystem path.
     * Returns null if the input is blank, relative, or a `content://` URI.
     */
    fun normalizeDirectoryPath(raw: String, trimWhitespace: Boolean = true): String? {
        val candidate = if (trimWhitespace) raw.trim() else raw
        if (candidate.isBlank() || candidate.startsWith("content://")) return null

        val extractedPath = if (candidate.startsWith("file://")) {
            runCatching { URI(candidate).path }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: runCatching { Uri.parse(candidate).path }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                ?: candidate.removePrefix("file://")
        } else {
            candidate
        }

        if (!extractedPath.startsWith("/")) return null
        val segments = ArrayDeque<String>()
        for (part in extractedPath.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) segments.removeLast()
                else -> segments.addLast(part)
            }
        }
        return if (segments.isEmpty()) "/" else "/${segments.joinToString("/")}"
    }

    private fun primaryExternalStoragePath(userId: Int): String =
        runCatching { Environment.getExternalStorageDirectory()?.absolutePath?.trimEnd('/') }
            .getOrNull()
            .takeUnless { it.isNullOrEmpty() }
            ?: "/storage/emulated/$userId"

    /**
     * Canonicalizes common Android storage symlinks so paths match the canonical paths used by
     * restic backups (`/data/data` always targets user 0; `/sdcard` targets the current user's
     * shared storage).
     */
    fun canonicalizeAndroidPath(
        path: String,
        userId: Int = runCatching { DeviceUtils.currentUserId() }.getOrDefault(0),
        primaryStoragePath: String = primaryExternalStoragePath(userId)
    ): String = when {
        path == "/data/data" -> "/data/user/0"
        path.startsWith("/data/data/") -> "/data/user/0/${path.removePrefix("/data/data/")}"
        path == "/sdcard" -> primaryStoragePath
        path.startsWith("/sdcard/") -> "$primaryStoragePath/${path.removePrefix("/sdcard/")}"
        else -> path
    }

    /**
     * Resolves any stored custom directory entry (direct path, `file://` URI, or legacy `content://` SAF Tree URI)
     * into a normalized filesystem path without stripping significant trailing spaces from directory names.
     */
    fun resolveCustomDirectoryPath(entry: String): String? {
        if (entry.isBlank()) return null
        val resolved = if (entry.startsWith("content://")) {
            runCatching { getPathFromTreeUri(Uri.parse(entry)) }.getOrNull()
        } else {
            normalizeDirectoryPath(entry, trimWhitespace = false)
        }
        return resolved?.let(::canonicalizeAndroidPath)
    }

    /**
     * Returns a canonical comparison key for a directory entry so equivalent paths
     * (whether added via SAF URI, `file://`, or direct path) are deduplicated accurately.
     */
    fun resolveCustomDirectoryKey(entry: String): String {
        val resolvedPath = resolveCustomDirectoryPath(entry) ?: return entry
        return runCatching { File(resolvedPath).canonicalPath }.getOrDefault(resolvedPath)
    }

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
     * Uses standard File checks first, then root shell if needed.
     */
    fun isDirectoryPath(pathOrUri: String): Boolean {
        isDirectoryFast(pathOrUri)?.let { return it }
        val path = resolveCustomDirectoryPath(pathOrUri) ?: pathOrUri
        val isRoot = runCatching { Shell.getShell().isRoot }.getOrDefault(false)
        if (isRoot) {
            val checkDir = runCatching { Shell.cmd("[ -d ${shellQuote(path)} ]").exec().isSuccess }.getOrDefault(false)
            if (checkDir) return true
            val exists = runCatching { Shell.cmd("[ -e ${shellQuote(path)} ]").exec().isSuccess }.getOrDefault(false)
            if (!exists) return false
            val checkFile = runCatching { Shell.cmd("[ -f ${shellQuote(path)} ]").exec().isSuccess }.getOrDefault(false)
            if (checkFile) return false
        }
        return !File(path).name.contains(".")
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
        val primaryPath = runCatching {
            Environment.getExternalStorageDirectory()?.absolutePath?.trimEnd('/')
        }.getOrNull().takeUnless { it.isNullOrEmpty() } ?: "/storage/emulated/0"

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

        val externalUuidRegex = Regex("^/(?:storage|mnt/media_rw)/([A-Fa-f0-9-]+)(?:/.*)?$")
        val discoveredUuids = linkedSetOf<String>()

        for (line in mountLines) {
            val parts = line.split(Regex("\\s+"))
            if (parts.size < 2) continue
            val mountPoint = parts[1].replace("\\040", " ")
            if (mountPoint.startsWith("/storage/emulated") || mountPoint == "/storage/self") continue
            val match = externalUuidRegex.matchEntire(mountPoint) ?: continue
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
                runCatching {
                    Shell.cmd("[ -d ${shellQuote(mediaRwCandidate)} ]").exec().isSuccess
                }.getOrDefault(false) -> mediaRwCandidate
                runCatching {
                    Shell.cmd("[ -d ${shellQuote(storageCandidate)} ]").exec().isSuccess
                }.getOrDefault(false) -> storageCandidate
                else -> null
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
        val primaryUserId = Regex("^/storage/emulated/([0-9]+)$")
            .matchEntire(primaryPath.trimEnd('/'))
            ?.groupValues?.get(1)?.toIntOrNull()
            ?: currentUserId
        val userEmulatedRegex = Regex("^/mnt/user/([0-9]+)/emulated$")

        return mountLines
            .asSequence()
            .mapNotNull { line ->
                val parts = line.split(Regex("\\s+"))
                if (parts.size < 2) return@mapNotNull null
                val mountPoint = parts[1].replace("\\040", " ")
                val userId = userEmulatedRegex.matchEntire(mountPoint)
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

    /**
     * Caches `/proc/mounts` and mount-root accessibility probes across multiple
     * [resolvePathForShell] calls within a single operation (e.g. backup preparation).
     */
    class ShellPathResolver(
        private val isRootProvider: () -> Boolean = { runCatching { Shell.getShell().isRoot }.getOrDefault(false) },
        private val currentUserIdProvider: () -> Int = { runCatching { DeviceUtils.currentUserId() }.getOrDefault(0) },
        private val readMounts: () -> List<String> = { Shell.cmd("cat /proc/mounts").exec().out },
        private val checkDirExists: (String) -> Boolean = { path -> Shell.cmd("[ -d ${shellQuote(path)} ]").exec().isSuccess },
        private val checkPathExists: (String) -> Boolean = { path -> Shell.cmd("[ -e ${shellQuote(path)} ]").exec().isSuccess }
    ) {
        private var cachedMounts: List<String>? = null
        private val dirExistsCache = mutableMapOf<String, Boolean>()

        fun resolve(inputPath: String): String = resolvePathForShellInternal(
            inputPath = inputPath,
            isRoot = isRootProvider(),
            currentUserId = currentUserIdProvider(),
            readMounts = { cachedMounts ?: readMounts().also { cachedMounts = it } },
            checkDirExists = { dir -> dirExistsCache.getOrPut(dir) { checkDirExists(dir) } },
            checkPathExists = checkPathExists
        )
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
        checkPathExists: (String) -> Boolean
    ): String {
        val emulatedUserMatch = Regex("^/storage/emulated/([0-9]+)(/.*)?$", RegexOption.DOT_MATCHES_ALL).matchEntire(inputPath)
        if (emulatedUserMatch != null && isRoot) {
            val targetUserId = emulatedUserMatch.groupValues[1].toIntOrNull()
            if (targetUserId != null && targetUserId != currentUserId) {
                val userMountBase = "/mnt/user/$targetUserId/emulated/$targetUserId"
                if (checkDirExists(userMountBase)) {
                    return "$userMountBase${emulatedUserMatch.groupValues[2]}"
                }
            }
        }

        val externalUuidPattern = Regex("^/(?:storage|mnt/media_rw)/([A-Fa-f0-9-]+)(/.*)?$")
        val match = externalUuidPattern.find(inputPath)

        if (match != null) {
            val uuid = match.groupValues[1]
            val relativePath = match.groupValues[2]

            // 1. In rootless mode, prefer /storage/<UUID> if mounted (e.g. SD cards via FUSE),
            //    since /storage has full getattr permissions for untrusted_app.
            if (!isRoot) {
                val storageBase = "/storage/$uuid"
                val storageCandidate = "$storageBase$relativePath"
                if (checkDirExists(storageBase) || checkPathExists(storageCandidate)) {
                    return storageCandidate
                }
            }

            // 2. Check /proc/mounts to find an accessible mount point for this UUID
            //    (e.g. /mnt/media_rw/<UUID> for root shells or USB OTG drives in rootless mode).
            val mounts = readMounts()
            val mountPoints = mounts
                .map { it.split("\\s+".toRegex()) }
                .filter { it.size >= 2 }
                .map { it[1] } // Mount point is the second field
                .filter { it.endsWith("/$uuid") }
                .distinct()

            val accessibleMount = mountPoints.firstOrNull { mountPoint ->
                checkDirExists(mountPoint) || checkPathExists("$mountPoint$relativePath")
            } ?: mountPoints.firstOrNull()

            if (accessibleMount != null) {
                return "$accessibleMount$relativePath"
            }

            // 3. Fallback: Check /mnt/media_rw/<UUID> and /storage/<UUID>
            val mediaRwPath = "/mnt/media_rw/$uuid"
            if (checkDirExists(mediaRwPath)) {
                return "$mediaRwPath$relativePath"
            }
            val storagePath = "/storage/$uuid"
            if (checkDirExists(storagePath)) {
                return "$storagePath$relativePath"
            }
        }

        // Return original if it's primary storage or resolution failed
        return inputPath
    }
}
