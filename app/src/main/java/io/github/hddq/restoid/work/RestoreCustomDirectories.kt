package io.github.hddq.restoid.work

import io.github.hddq.restoid.util.LenientJson
import io.github.hddq.restoid.util.escapeResticPattern
import io.github.hddq.restoid.util.isExternalStoragePath
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

private fun normalizeRelativePath(path: String): String {
    val parts = ArrayDeque<String>()
    for (segment in path.split('/')) {
        when (segment) {
            "", "." -> Unit
            ".." -> if (parts.isNotEmpty()) parts.removeLast()
            else -> parts.addLast(segment)
        }
    }
    return parts.joinToString("/")
}

internal fun resolveCustomDirectoryRestoreTarget(
    sourcePath: String,
    destinationParent: String?,
    preserveFullPath: Boolean = false
): String {
    val cleanParent = destinationParent?.takeIf { it.isNotBlank() }
        ?.trimEnd('/')?.ifEmpty { "/" }
        ?: return sourcePath
    val normalizedRelative = normalizeRelativePath(sourcePath)
    val suffix = if (preserveFullPath) {
        normalizedRelative
    } else {
        normalizedRelative.substringAfterLast('/')
    }
    if (suffix.isEmpty()) return cleanParent
    return if (cleanParent == "/") "/$suffix" else "$cleanParent/$suffix"
}

internal fun findConflictingCustomDirectoryRestoreTarget(
    selectedPaths: List<String>,
    destinations: Map<String, String>,
    preserveFullPath: Boolean = false
): String? {
    val seenTargets = HashSet<String>(selectedPaths.size)
    for (sourcePath in selectedPaths) {
        val target = resolveCustomDirectoryRestoreTarget(
            sourcePath = sourcePath,
            destinationParent = destinations[sourcePath],
            preserveFullPath = preserveFullPath
        ).trimEnd('/').ifEmpty { "/" }
        if (!seenTargets.add(target)) {
            return target
        }
    }
    return null
}

internal data class CustomRestoreItem(
    val sourcePath: String,
    val targetPath: String,
    val includePattern: String?,
    val itemName: String?
)

internal data class CustomRestoreGroup(
    val sourceSubfolder: String,
    val targetDir: String,
    val preserveSelinuxXattr: Boolean,
    val items: List<CustomRestoreItem>
)

internal data class ResticRestoreError(
    val item: String?,
    val message: String
)

internal data class ResticRestoreExecutionResult(
    val isSuccess: Boolean,
    val errors: List<ResticRestoreError>,
    val totalFiles: Long,
    val filesRestored: Long,
    val filesSkipped: Long
)

internal fun planDirectCustomRestores(
    selectedPaths: List<String>,
    targetPaths: Map<String, String>,
    isRoot: Boolean
): List<CustomRestoreGroup> {
    data class GroupKey(
        val sourceSubfolder: String,
        val targetDir: String,
        val preserveSelinuxXattr: Boolean
    )

    val groups = mutableListOf<CustomRestoreGroup>()
    val groupedByKey = LinkedHashMap<GroupKey, MutableList<CustomRestoreItem>>()

    for (sourcePath in selectedPaths) {
        val cleanSource = sourcePath.trimEnd('/').ifEmpty { "/" }
        val cleanTarget = targetPaths.getValue(sourcePath).trimEnd('/').ifEmpty { "/" }
        val preserveSelinux = isRoot && !isExternalStoragePath(cleanTarget)

        if (cleanSource == "/") {
            groups.add(
                CustomRestoreGroup(
                    sourceSubfolder = "/",
                    targetDir = cleanTarget,
                    preserveSelinuxXattr = preserveSelinux,
                    items = listOf(
                        CustomRestoreItem(
                            sourcePath = sourcePath,
                            targetPath = cleanTarget,
                            includePattern = null,
                            itemName = null
                        )
                    )
                )
            )
            continue
        }

        val srcSlash = cleanSource.lastIndexOf('/')
        val srcParent = if (srcSlash <= 0) "/" else cleanSource.substring(0, srcSlash)
        val srcName = cleanSource.substring(srcSlash + 1)
        val dstSlash = cleanTarget.lastIndexOf('/')
        val dstParent = if (dstSlash <= 0) "/" else cleanTarget.substring(0, dstSlash)
        val dstName = cleanTarget.substring(dstSlash + 1)

        if (dstName != srcName) {
            groups.add(
                CustomRestoreGroup(
                    sourceSubfolder = cleanSource,
                    targetDir = cleanTarget,
                    preserveSelinuxXattr = preserveSelinux,
                    items = listOf(
                        CustomRestoreItem(
                            sourcePath = sourcePath,
                            targetPath = cleanTarget,
                            includePattern = null,
                            itemName = null
                        )
                    )
                )
            )
        } else {
            val key = GroupKey(
                sourceSubfolder = srcParent,
                targetDir = dstParent,
                preserveSelinuxXattr = preserveSelinux
            )
            val list = groupedByKey.getOrPut(key) { mutableListOf() }
            list.add(
                CustomRestoreItem(
                    sourcePath = sourcePath,
                    targetPath = cleanTarget,
                    includePattern = "/${escapeResticPattern(srcName)}",
                    itemName = srcName
                )
            )
        }
    }

    val result = mutableListOf<CustomRestoreGroup>()
    for ((key, items) in groupedByKey) {
        result.add(
            CustomRestoreGroup(
                sourceSubfolder = key.sourceSubfolder,
                targetDir = key.targetDir,
                preserveSelinuxXattr = key.preserveSelinuxXattr,
                items = items
            )
        )
    }
    result.addAll(groups)
    return result
}

internal fun parseResticRestoreErrors(lines: List<String>): List<ResticRestoreError> {
    val jsonErrors = mutableListOf<ResticRestoreError>()
    val plainErrors = mutableListOf<ResticRestoreError>()
    val exitErrors = mutableListOf<ResticRestoreError>()

    for (rawLine in lines) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        if (line.startsWith("{")) {
            val parsed = runCatching { LenientJson.parseToJsonElement(line) as? JsonObject }.getOrNull()
            if (parsed != null) {
                when (parsed["message_type"]?.jsonPrimitive?.contentOrNull) {
                    "error" -> {
                        val item = parsed["item"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }
                        val message = (parsed["error"] as? JsonObject)
                            ?.get("message")?.jsonPrimitive?.contentOrNull
                            .orEmpty()
                            .ifBlank { line }
                        jsonErrors.add(ResticRestoreError(item = item, message = message))
                        continue
                    }
                    "exit_error" -> {
                        val message = parsed["message"]?.jsonPrimitive?.contentOrNull
                            .orEmpty()
                            .ifBlank { line }
                        exitErrors.add(ResticRestoreError(item = null, message = message))
                        continue
                    }
                }
            }
        }
        plainErrors.add(ResticRestoreError(item = null, message = line))
    }

    return when {
        jsonErrors.isNotEmpty() -> jsonErrors
        plainErrors.isNotEmpty() -> plainErrors
        else -> exitErrors
    }
}

internal fun extractCanonicalTargetDir(
    isSuccess: Boolean,
    outputLines: List<String>
): String? {
    if (!isSuccess) return null
    return outputLines.singleOrNull()?.takeIf { it.startsWith("/") }
}

private val FAT_METADATA_EPERM_REGEX =
    Regex(
        "^(?:lchown|chmod)\\s.+:\\s*operation not permitted$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

internal fun isFatExternalMetadataOnlyErrors(
    targetDir: String,
    errors: List<ResticRestoreError>
): Boolean {
    val cleanTarget = targetDir.trimEnd('/')
    if (cleanTarget != "/mnt/media_rw" && !cleanTarget.startsWith("/mnt/media_rw/")) return false
    if (errors.isEmpty()) return false
    return errors.all { error -> FAT_METADATA_EPERM_REGEX.matches(error.message.trim()) }
}

private val ANDROID_APP_EXTERNAL_CHILD_REGEX =
    Regex("^/(?:sdcard|storage/emulated/[0-9]+|mnt/user/[0-9]+/emulated/[0-9]+)/Android/(?:data|obb)/[^/]+(?:/.*)?$")

internal fun isAndroidAppExternalRootChild(path: String): Boolean {
    val normalized = path.trimEnd('/')
    return ANDROID_APP_EXTERNAL_CHILD_REGEX.matches(normalized)
}

internal fun formatResticRestoreErrors(errors: List<ResticRestoreError>): String {
    return errors.joinToString("\n") { error ->
        if (!error.item.isNullOrEmpty()) "${error.item}: ${error.message}" else error.message
    }
}

internal fun extractConflictingDirectoryTargets(
    errors: List<ResticRestoreError>,
    targetDir: String,
    allowedTargets: List<String>
): List<String> {
    val cleanBase = targetDir.trimEnd('/').ifEmpty { "/" }
    val cleanAllowed = allowedTargets.map { it.trimEnd('/').ifEmpty { "/" } }
    val results = LinkedHashSet<String>()

    for (error in errors) {
        if (!error.message.contains("directory not empty", ignoreCase = true)) continue
        val rawItem = error.item?.takeIf { it.startsWith("/") } ?: continue
        val segments = rawItem.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty() || segments.any { it == "." || it == ".." }) continue
        val relPath = segments.joinToString("/")
        val candidate = if (cleanBase == "/") "/$relPath" else "$cleanBase/$relPath"
        val isWithinAllowed = cleanAllowed.any { allowed ->
            allowed == "/" || candidate == allowed || candidate.startsWith("$allowed/")
        }
        if (isWithinAllowed) {
            results.add(candidate)
        }
    }

    return results.toList()
}

internal fun attributeGroupFailureItems(
    group: CustomRestoreGroup,
    errors: List<ResticRestoreError>
): Set<String> {
    if (group.items.size <= 1 || errors.isEmpty()) {
        return group.items.map { it.sourcePath }.toSet()
    }

    val itemScopedErrors = errors.filter { !it.item.isNullOrEmpty() }
    if (itemScopedErrors.isEmpty()) {
        return group.items.map { it.sourcePath }.toSet()
    }

    val attributed = LinkedHashSet<String>()
    for (error in itemScopedErrors) {
        val rawItem = error.item!!
        if (!rawItem.startsWith("/")) {
            return group.items.map { it.sourcePath }.toSet()
        }
        val firstSegment = rawItem.removePrefix("/").substringBefore('/')
        val matching = group.items.filter { it.itemName == firstSegment }
        if (matching.isEmpty()) {
            return group.items.map { it.sourcePath }.toSet()
        }
        matching.forEach { attributed.add(it.sourcePath) }
    }

    return attributed.ifEmpty { group.items.map { it.sourcePath }.toSet() }
}
