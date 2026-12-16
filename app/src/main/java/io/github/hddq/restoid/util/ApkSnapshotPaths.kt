package io.github.hddq.restoid.util

import java.io.File

internal object ApkSnapshotPaths {
    const val STAGING_DIR_NAME = "restic-staging"
    const val APKS_DIR_NAME = "apks"

    fun snapshotTreeDirForPackage(packageName: String): String = "/$APKS_DIR_NAME/$packageName"

    fun relativeApkPath(packageName: String, fileName: String, dirIndex: Int? = null): String {
        return if (dirIndex == null) {
            "$APKS_DIR_NAME/$packageName/$fileName"
        } else {
            "$APKS_DIR_NAME/$packageName/d$dirIndex/$fileName"
        }
    }

    fun isStagedApkSnapshotPath(path: String, packageName: String): Boolean {
        val canonicalDir = snapshotTreeDirForPackage(packageName)
        return path == canonicalDir ||
            path.startsWith("$canonicalDir/") ||
            path.contains("/$STAGING_DIR_NAME$canonicalDir/")
    }

    fun isLegacyApkSnapshotPath(path: String, packageName: String): Boolean {
        return path.startsWith("/data/app/") && path.contains("/$packageName-")
    }

    fun isApkSnapshotPath(path: String, packageName: String): Boolean {
        return isStagedApkSnapshotPath(path, packageName) || isLegacyApkSnapshotPath(path, packageName)
    }

    fun extractPackageFromSnapshotTreePath(path: String): String? {
        val prefix = "/$APKS_DIR_NAME/"
        if (!path.startsWith(prefix)) return null
        val pkgEnd = path.indexOf('/', prefix.length)
        return if (pkgEnd > prefix.length) path.substring(prefix.length, pkgEnd) else null
    }

    /**
     * Android/data staged by Shizuku is stored in the tree as `/storage/...` (restic keeps relative targets as given),
     * but the snapshot's root path records the staging location, so map it back to the real path.
     */
    fun canonicalStagedPath(path: String): String {
        val markerIdx = path.indexOf("/$STAGING_DIR_NAME/storage/")
        return if (markerIdx >= 0) path.substring(markerIdx + STAGING_DIR_NAME.length + 1) else path
    }

    fun extractPackageFromStagedSnapshotPath(path: String): String? {
        val treePrefix = "/$APKS_DIR_NAME/"
        if (path.startsWith(treePrefix)) {
            val pkgEnd = path.indexOf('/', treePrefix.length).let { if (it == -1) path.length else it }
            return if (pkgEnd > treePrefix.length) path.substring(treePrefix.length, pkgEnd) else null
        }
        val stagedMarker = "/$STAGING_DIR_NAME$treePrefix"
        val markerIdx = path.indexOf(stagedMarker)
        if (markerIdx >= 0) {
            val pkgStart = markerIdx + stagedMarker.length
            val pkgEnd = path.indexOf('/', pkgStart).let { if (it == -1) path.length else it }
            return if (pkgEnd > pkgStart) path.substring(pkgStart, pkgEnd) else null
        }
        return null
    }

    fun resolveRestoreIncludePath(snapshotPaths: List<String>, packageName: String): String? {
        if (snapshotPaths.any { isStagedApkSnapshotPath(it, packageName) }) {
            return snapshotTreeDirForPackage(packageName)
        }
        return snapshotPaths.find { isLegacyApkSnapshotPath(it, packageName) }
    }

    fun buildStagedApkRelativePaths(
        apkPathsByPackage: Map<String, List<String>>
    ): Pair<Map<String, String>, Map<String, String>> {
        val dirSymlinks = linkedMapOf<String, String>()
        val sourceToRelativePath = linkedMapOf<String, String>()

        for ((packageName, apkPaths) in apkPathsByPackage) {
            val validFiles = apkPaths.distinct().mapNotNull { apkPath ->
                val file = File(apkPath)
                val parent = file.parentFile?.absolutePath ?: return@mapNotNull null
                Triple(apkPath, parent, file.name)
            }
            if (validFiles.isEmpty()) continue

            val uniqueParents = validFiles.map { it.second }.distinct()
            if (uniqueParents.size == 1) {
                val parentDir = uniqueParents.first()
                dirSymlinks["$APKS_DIR_NAME/$packageName"] = parentDir
                for ((apkPath, _, fileName) in validFiles) {
                    sourceToRelativePath[apkPath] = relativeApkPath(packageName, fileName)
                }
            } else {
                val parentToIndex = uniqueParents.withIndex().associate { (idx, dir) -> dir to idx }
                for ((parentDir, idx) in parentToIndex) {
                    dirSymlinks["$APKS_DIR_NAME/$packageName/d$idx"] = parentDir
                }
                for ((apkPath, parentDir, fileName) in validFiles) {
                    val idx = parentToIndex.getValue(parentDir)
                    sourceToRelativePath[apkPath] = relativeApkPath(packageName, fileName, idx)
                }
            }
        }

        return dirSymlinks to sourceToRelativePath
    }
}
