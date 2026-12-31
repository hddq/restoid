package io.github.hddq.restoid.work

import io.github.hddq.restoid.data.CommandResult
import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.data.rootCommandRunner
import io.github.hddq.restoid.util.ApkSnapshotPaths
import io.github.hddq.restoid.util.shellQuote
import java.io.File

internal data class SnapshotPathIndex(
    val stagedApkPackages: Set<String>,
    val legacyApkPathByPackage: Map<String, String>,
    val ceDataPathsByPackage: Map<String, List<String>>,
    val deDataPathsByPackage: Map<String, List<String>>,
    val externalDataPathsByPackage: Map<String, List<String>>,
    val obbPathsByPackage: Map<String, List<String>>,
    val mediaPathsByPackage: Map<String, List<String>>
) {
    fun resolveApkIncludePath(packageName: String): String? {
        if (packageName in stagedApkPackages) {
            return ApkSnapshotPaths.snapshotTreeDirForPackage(packageName)
        }
        return legacyApkPathByPackage[packageName]
    }
}

internal fun indexSnapshotPaths(snapshotPaths: List<String>): SnapshotPathIndex {
    val stagedApkPackages = HashSet<String>()
    val legacyApkPathByPackage = HashMap<String, String>()
    val ceDataPathsByPackage = HashMap<String, MutableList<String>>()
    val deDataPathsByPackage = HashMap<String, MutableList<String>>()
    val externalDataPathsByPackage = HashMap<String, MutableList<String>>()
    val obbPathsByPackage = HashMap<String, MutableList<String>>()
    val mediaPathsByPackage = HashMap<String, MutableList<String>>()

    fun String.isAllDigits(): Boolean = isNotEmpty() && all(Char::isDigit)

    val stagedPrefix = "/${ApkSnapshotPaths.APKS_DIR_NAME}/"
    val stagedMarker = "/${ApkSnapshotPaths.STAGING_DIR_NAME}$stagedPrefix"

    for (path in snapshotPaths) {
        val markerIdx = path.indexOf(stagedMarker)
        if (markerIdx >= 0) {
            val pkgStart = markerIdx + stagedMarker.length
            val pkgEnd = path.indexOf('/', pkgStart)
            if (pkgEnd > pkgStart) {
                stagedApkPackages.add(path.substring(pkgStart, pkgEnd))
            }
            continue
        }
        when {
            path.startsWith(stagedPrefix) -> {
                val pkgEnd = path.indexOf('/', stagedPrefix.length).let { if (it == -1) path.length else it }
                if (pkgEnd > stagedPrefix.length) {
                    stagedApkPackages.add(path.substring(stagedPrefix.length, pkgEnd))
                }
            }
            path.startsWith("/data/app/") -> {
                var pos = 10
                while (pos < path.length) {
                    val slashIdx = path.indexOf('/', pos).let { if (it == -1) path.length else it }
                    val dashIdx = path.indexOf('-', pos)
                    if (dashIdx in (pos + 1) until slashIdx) {
                        val pkg = path.substring(pos, dashIdx)
                        if (!pkg.startsWith("~~")) {
                            legacyApkPathByPackage.putIfAbsent(pkg, path)
                        }
                    }
                    pos = slashIdx + 1
                }
            }
            path.startsWith("/data/data/") -> {
                val pkg = path.substring(11)
                if (pkg.isNotEmpty() && '/' !in pkg) {
                    ceDataPathsByPackage.getOrPut(pkg) { mutableListOf() }.add(path)
                }
            }
            path.startsWith("/data/user/") -> {
                val userEnd = path.indexOf('/', 11)
                if (userEnd > 11 && path.substring(11, userEnd).isAllDigits()) {
                    val pkg = path.substring(userEnd + 1)
                    if (pkg.isNotEmpty() && '/' !in pkg) {
                        ceDataPathsByPackage.getOrPut(pkg) { mutableListOf() }.add(path)
                    }
                }
            }
            path.startsWith("/data/user_de/") -> {
                val userEnd = path.indexOf('/', 14)
                if (userEnd > 14 && path.substring(14, userEnd).isAllDigits()) {
                    val pkg = path.substring(userEnd + 1)
                    if (pkg.isNotEmpty() && '/' !in pkg) {
                        deDataPathsByPackage.getOrPut(pkg) { mutableListOf() }.add(path)
                    }
                }
            }
            path.startsWith("/storage/emulated/") -> {
                val userEnd = path.indexOf('/', 18)
                if (userEnd > 18 && path.substring(18, userEnd).isAllDigits()) {
                    when {
                        path.startsWith("/Android/data/", userEnd) -> {
                            val pkg = path.substring(userEnd + 14)
                            if (pkg.isNotEmpty() && '/' !in pkg) {
                                externalDataPathsByPackage.getOrPut(pkg) { mutableListOf() }.add(path)
                            }
                        }
                        path.startsWith("/Android/obb/", userEnd) -> {
                            val pkg = path.substring(userEnd + 13)
                            if (pkg.isNotEmpty() && '/' !in pkg) {
                                obbPathsByPackage.getOrPut(pkg) { mutableListOf() }.add(path)
                            }
                        }
                        path.startsWith("/Android/media/", userEnd) -> {
                            val pkg = path.substring(userEnd + 15)
                            if (pkg.isNotEmpty() && '/' !in pkg) {
                                mediaPathsByPackage.getOrPut(pkg) { mutableListOf() }.add(path)
                            }
                        }
                    }
                }
            }
        }
    }

    return SnapshotPathIndex(
        stagedApkPackages = stagedApkPackages,
        legacyApkPathByPackage = legacyApkPathByPackage,
        ceDataPathsByPackage = ceDataPathsByPackage,
        deDataPathsByPackage = deDataPathsByPackage,
        externalDataPathsByPackage = externalDataPathsByPackage,
        obbPathsByPackage = obbPathsByPackage,
        mediaPathsByPackage = mediaPathsByPackage
    )
}

internal data class StagedAppDirsIndex(
    val legacyDataByPackage: Map<String, File> = emptyMap(),
    val userDataByPackage: Map<String, File> = emptyMap(),
    val userDeDataByPackage: Map<String, File> = emptyMap(),
    val externalDataByPackage: Map<String, File> = emptyMap(),
    val obbByPackage: Map<String, File> = emptyMap(),
    val mediaByPackage: Map<String, File> = emptyMap()
)

internal fun buildIndexStagedAppDirsCommand(tempRestoreDir: File): String {
    val base = shellQuote(tempRestoreDir.absolutePath.trimEnd('/'))
    return buildString {
        append("base=").append(base).append("; _rc=0\n")
        append("if [ -d \"\$base/data/data\" ]; then find \"\$base/data/data\" -mindepth 1 -maxdepth 1 || _rc=1; fi\n")
        append("if [ -d \"\$base/data/user\" ]; then find \"\$base/data/user\" -mindepth 2 -maxdepth 2 -type d || _rc=1; fi\n")
        append("if [ -d \"\$base/data/user_de\" ]; then find \"\$base/data/user_de\" -mindepth 2 -maxdepth 2 -type d || _rc=1; fi\n")
        append("if [ -d \"\$base/storage/emulated\" ]; then find \"\$base/storage/emulated\" -mindepth 4 -maxdepth 4 -type d \\( -path '*/Android/data/*' -o -path '*/Android/obb/*' -o -path '*/Android/media/*' \\) || _rc=1; fi\n")
        append("[ \"\$_rc\" -eq 0 ]")
    }
}

internal fun parseIndexStagedAppDirsOutput(tempRestoreDir: File, lines: List<String>): StagedAppDirsIndex {
    val basePrefix = tempRestoreDir.absolutePath.trimEnd('/') + "/"
    val legacyData = HashMap<String, File>()
    val userData = HashMap<String, File>()
    val userDeData = HashMap<String, File>()
    val externalData = HashMap<String, File>()
    val obb = HashMap<String, File>()
    val media = HashMap<String, File>()

    for (rawLine in lines) {
        val line = rawLine.trim()
        if (!line.startsWith(basePrefix)) continue
        val rel = line.substring(basePrefix.length).trimEnd('/')
        val file = File(line)
        when {
            rel.startsWith("data/data/") -> {
                val pkg = rel.substring("data/data/".length)
                if (pkg.isNotEmpty() && '/' !in pkg) legacyData.putIfAbsent(pkg, file)
            }
            rel.startsWith("data/user/") -> {
                val rest = rel.substring("data/user/".length)
                val slash = rest.indexOf('/')
                if (slash > 0) {
                    val pkg = rest.substring(slash + 1)
                    if (pkg.isNotEmpty() && '/' !in pkg) userData.putIfAbsent(pkg, file)
                }
            }
            rel.startsWith("data/user_de/") -> {
                val rest = rel.substring("data/user_de/".length)
                val slash = rest.indexOf('/')
                if (slash > 0) {
                    val pkg = rest.substring(slash + 1)
                    if (pkg.isNotEmpty() && '/' !in pkg) userDeData.putIfAbsent(pkg, file)
                }
            }
            rel.startsWith("storage/emulated/") -> {
                val rest = rel.substring("storage/emulated/".length)
                val userEnd = rest.indexOf('/')
                if (userEnd > 0) {
                    when {
                        rest.startsWith("/Android/data/", userEnd) -> {
                            val pkg = rest.substring(userEnd + "/Android/data/".length)
                            if (pkg.isNotEmpty() && '/' !in pkg) externalData.putIfAbsent(pkg, file)
                        }
                        rest.startsWith("/Android/obb/", userEnd) -> {
                            val pkg = rest.substring(userEnd + "/Android/obb/".length)
                            if (pkg.isNotEmpty() && '/' !in pkg) obb.putIfAbsent(pkg, file)
                        }
                        rest.startsWith("/Android/media/", userEnd) -> {
                            val pkg = rest.substring(userEnd + "/Android/media/".length)
                            if (pkg.isNotEmpty() && '/' !in pkg) media.putIfAbsent(pkg, file)
                        }
                    }
                }
            }
        }
    }

    return StagedAppDirsIndex(
        legacyDataByPackage = legacyData,
        userDataByPackage = userData,
        userDeDataByPackage = userDeData,
        externalDataByPackage = externalData,
        obbByPackage = obb,
        mediaByPackage = media
    )
}

internal fun indexStagedAppDirs(
    tempRestoreDir: File,
    runShell: (String) -> CommandResult = rootCommandRunner::run
): StagedAppDirsIndex? {
    val result = runShell(buildIndexStagedAppDirsCommand(tempRestoreDir))
    if (!result.isSuccess) return null
    return parseIndexStagedAppDirsOutput(tempRestoreDir, result.out)
}

internal fun resolveDeviceDataCandidateDirs(
    stagingDir: File,
    backupPath: String?,
    snapshotPaths: List<String>,
    cachedTreePaths: List<String>?,
    type: DeviceDataType
): List<File> {
    val candidates = LinkedHashSet<File>()
    backupPath?.trimEnd('/')?.takeIf { it.isNotEmpty() }?.let {
        candidates.add(File(stagingDir, it.trimStart('/')))
    }
    if (type.searchSnapshotForFile) {
        val fileSuffix = "/${type.fileName}"
        val dirSuffix = "/${type.relativeStagingPath}"
        val allInMemoryPaths = if (cachedTreePaths != null) snapshotPaths + cachedTreePaths else snapshotPaths
        for (rawPath in allInMemoryPaths) {
            val clean = rawPath.trimEnd('/')
            when {
                clean.endsWith(fileSuffix) -> {
                    val parent = clean.removeSuffix(fileSuffix).trimStart('/')
                    if (parent.isNotEmpty()) candidates.add(File(stagingDir, parent))
                }
                clean.endsWith(dirSuffix) -> {
                    val rel = clean.trimStart('/')
                    if (rel.isNotEmpty()) candidates.add(File(stagingDir, rel))
                }
            }
        }
    }
    return candidates.toList()
}

internal fun buildScopedDeviceDataChmodCommand(
    stagingRoot: File,
    deviceDataDirs: List<File>
): String? {
    val rootPath = runCatching { stagingRoot.canonicalPath.trimEnd('/') }.getOrNull() ?: return null
    val distinctDirs = deviceDataDirs
        .mapNotNull { runCatching { it.canonicalPath.trimEnd('/') }.getOrNull() }
        .filter { it == rootPath || it.startsWith("$rootPath/") }
        .distinct()
    if (distinctDirs.isEmpty()) return null

    val ancestorDirs = LinkedHashSet<String>()
    for (dir in distinctDirs) {
        var parent = File(dir).parentFile?.path?.trimEnd('/')
        val chain = mutableListOf<String>()
        while (parent != null && parent.length > rootPath.length && parent.startsWith("$rootPath/")) {
            chain.add(parent)
            parent = File(parent).parentFile?.path?.trimEnd('/')
        }
        chain.asReversed().forEach { ancestorDirs.add(it) }
    }

    return buildString {
        for (ancestor in ancestorDirs) {
            val quoted = shellQuote(ancestor)
            append("if [ -d ").append(quoted).append(" ]; then chmod a+X ").append(quoted).append("; fi\n")
        }
        for (dir in distinctDirs) {
            val quoted = shellQuote(dir)
            append("if [ -d ").append(quoted).append(" ]; then chmod -R a+rX ").append(quoted).append("; fi\n")
        }
    }.trimEnd()
}

internal fun generatePathsToRestore(
    selectedPackageNames: List<String>,
    snapshot: SnapshotInfo,
    defaultTypes: RestoreTypeSelection,
    appRestoreTypes: Map<String, RestoreTypeSelection>
): List<String> {
    val index = indexSnapshotPaths(snapshot.paths)
    val paths = LinkedHashSet<String>(selectedPackageNames.size * 2)

    selectedPackageNames.forEach { pkg ->
        val types = appRestoreTypes[pkg] ?: defaultTypes

        if (types.apk) {
            index.resolveApkIncludePath(pkg)?.let { paths.add(it) }
        }
        if (types.data) {
            index.ceDataPathsByPackage[pkg]?.let { paths.addAll(it) }
        }
        if (types.deviceProtectedData) {
            index.deDataPathsByPackage[pkg]?.let { paths.addAll(it) }
        }
        if (types.externalData) {
            index.externalDataPathsByPackage[pkg]?.let { paths.addAll(it) }
        }
        if (types.obb) {
            index.obbPathsByPackage[pkg]?.let { paths.addAll(it) }
        }
        if (types.media) {
            index.mediaPathsByPackage[pkg]?.let { paths.addAll(it) }
        }
    }

    return paths.toList()
}

internal fun resolveDeviceDataPathFromSnapshot(
    snapshotPaths: List<String>?,
    relativeStagingPath: String,
    fileName: String
): String? {
    val paths = snapshotPaths ?: return null
    val jsonSuffix = "/$relativeStagingPath/$fileName"
    val dirSuffix = "/$relativeStagingPath"
    for (rawPath in paths) {
        val clean = rawPath.trimEnd('/')
        if (clean.endsWith(jsonSuffix)) {
            return clean.removeSuffix("/$fileName")
        }
        if (clean.endsWith(dirSuffix)) {
            return clean
        }
    }
    return null
}
