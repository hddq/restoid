package io.github.hddq.restoid.ui.shared

import android.content.Context
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.AppMetadata
import io.github.hddq.restoid.util.ApkSnapshotPaths

internal enum class SnapshotPathItemType {
    APK,
    DATA,
    DEVICE_PROTECTED_DATA,
    EXTERNAL_DATA,
    OBB,
    MEDIA
}

internal fun indexSnapshotPathsByPackage(paths: List<String>): Map<String, Set<SnapshotPathItemType>> {
    val result = HashMap<String, LinkedHashSet<SnapshotPathItemType>>()
    for (path in paths) {
        val match = classifySnapshotRootPath(path) ?: continue
        result.getOrPut(match.first) { LinkedHashSet() }.add(match.second)
    }
    return result
}

private fun classifySnapshotRootPath(path: String): Pair<String, SnapshotPathItemType>? {
    ApkSnapshotPaths.extractPackageFromStagedSnapshotPath(path)?.let {
        return it to SnapshotPathItemType.APK
    }
    return when {
        path.startsWith("/data/app/") -> {
            extractApkPackageName(path)?.let { it to SnapshotPathItemType.APK }
        }
        path.startsWith("/data/data/") -> {
            extractSingleSegment(path, 11)?.let { it to SnapshotPathItemType.DATA }
        }
        path.startsWith("/data/user/") -> {
            extractUserScopedPackage(path, 11)?.let { it to SnapshotPathItemType.DATA }
        }
        path.startsWith("/data/user_de/") -> {
            extractUserScopedPackage(path, 14)?.let { it to SnapshotPathItemType.DEVICE_PROTECTED_DATA }
        }
        path.startsWith("/storage/emulated/") -> {
            val userEnd = path.indexOf('/', 18)
            if (userEnd > 18 && isAllAsciiDigits(path, 18, userEnd)) {
                when {
                    path.startsWith("/Android/data/", userEnd) ->
                        extractSingleSegment(path, userEnd + 14)?.let { it to SnapshotPathItemType.EXTERNAL_DATA }
                    path.startsWith("/Android/obb/", userEnd) ->
                        extractSingleSegment(path, userEnd + 13)?.let { it to SnapshotPathItemType.OBB }
                    path.startsWith("/Android/media/", userEnd) ->
                        extractSingleSegment(path, userEnd + 15)?.let { it to SnapshotPathItemType.MEDIA }
                    else -> null
                }
            } else {
                null
            }
        }
        else -> null
    }
}

private fun extractApkPackageName(path: String): String? {
    val firstStart = 10 // "/data/app/".length
    if (firstStart >= path.length) return null
    val firstEnd = path.indexOf('/', firstStart).let { if (it == -1) path.length else it }
    val segStart: Int
    val segEnd: Int
    if (path.startsWith("~~", firstStart)) {
        val secondStart = firstEnd + 1
        if (secondStart >= path.length) return null
        segStart = secondStart
        segEnd = path.indexOf('/', secondStart).let { if (it == -1) path.length else it }
    } else {
        segStart = firstStart
        segEnd = firstEnd
    }
    val dashIdx = path.indexOf('-', segStart)
    if (dashIdx <= segStart || dashIdx >= segEnd) return null
    return path.substring(segStart, dashIdx)
}

private fun extractUserScopedPackage(path: String, userStart: Int): String? {
    val userEnd = path.indexOf('/', userStart)
    if (userEnd <= userStart || !isAllAsciiDigits(path, userStart, userEnd)) return null
    return extractSingleSegment(path, userEnd + 1)
}

private fun extractSingleSegment(path: String, start: Int): String? {
    if (start >= path.length || path.indexOf('/', start) != -1) return null
    return path.substring(start)
}

private fun isAllAsciiDigits(s: String, start: Int, end: Int): Boolean {
    if (start >= end) return false
    for (i in start until end) {
        val c = s[i]
        if (c < '0' || c > '9') return false
    }
    return true
}

internal class SnapshotBackedUpItemsResolver(
    paths: List<String>,
    private val apkLabel: String,
    private val dataLabel: String,
    private val deviceProtectedDataLabel: String,
    private val externalDataLabel: String,
    private val obbLabel: String,
    private val mediaLabel: String,
    private val permissionsLabel: String,
    private val specialAccessLabel: String,
    private val accessibilityLabel: String,
    private val networkPolicyLabel: String,
    private val ssaidLabel: String,
    private val softwareKeysLabel: String,
    private val unknownLabel: String
) {
    private val pathItemsByPackage: Map<String, Set<SnapshotPathItemType>> =
        indexSnapshotPathsByPackage(paths)

    constructor(context: Context, paths: List<String>) : this(
        paths = paths,
        apkLabel = context.getString(R.string.backup_type_apk),
        dataLabel = context.getString(R.string.backup_type_data),
        deviceProtectedDataLabel = context.getString(R.string.backup_type_device_protected_data),
        externalDataLabel = context.getString(R.string.backup_type_external_data),
        obbLabel = context.getString(R.string.backup_item_obb),
        mediaLabel = context.getString(R.string.backup_item_media),
        permissionsLabel = context.getString(R.string.backup_item_permissions),
        specialAccessLabel = context.getString(R.string.backup_item_special_access),
        accessibilityLabel = context.getString(R.string.backup_item_accessibility),
        networkPolicyLabel = context.getString(R.string.backup_item_network_policy),
        ssaidLabel = context.getString(R.string.backup_item_ssaid),
        softwareKeysLabel = context.getString(R.string.backup_item_software_keys),
        unknownLabel = context.getString(R.string.backup_item_unknown)
    )

    fun hasApk(packageName: String): Boolean =
        SnapshotPathItemType.APK in pathItemsByPackage[packageName].orEmpty()

    fun resolve(packageName: String, appMeta: AppMetadata): List<String> {
        val items = ArrayList<String>()
        pathItemsByPackage[packageName]?.forEach { type ->
            items.add(
                when (type) {
                    SnapshotPathItemType.APK -> apkLabel
                    SnapshotPathItemType.DATA -> dataLabel
                    SnapshotPathItemType.DEVICE_PROTECTED_DATA -> deviceProtectedDataLabel
                    SnapshotPathItemType.EXTERNAL_DATA -> externalDataLabel
                    SnapshotPathItemType.OBB -> obbLabel
                    SnapshotPathItemType.MEDIA -> mediaLabel
                }
            )
        }
        if (appMeta.grantedRuntimePermissions.isNotEmpty()) items.add(permissionsLabel)
        if (appMeta.hasSpecialAccessBackup()) items.add(specialAccessLabel)
        if (appMeta.hasAccessibilityBackup()) items.add(accessibilityLabel)
        if (appMeta.hasNetworkPolicyBackup()) items.add(networkPolicyLabel)
        if (appMeta.hasSsaidBackup()) items.add(ssaidLabel)
        if (appMeta.hasSoftwareKeysBackup()) items.add(softwareKeysLabel)
        return if (items.isNotEmpty()) items else listOf(unknownLabel)
    }
}
