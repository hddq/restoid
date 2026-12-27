package io.github.hddq.restoid.data

import android.content.Context
import android.os.Process
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.util.shellQuote
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory

data class SsaidPatchTarget(
    val uid: Int,
    val ssaid: String
)

data class ResolvedSsaidTargets(
    val patchTargets: Map<String, SsaidPatchTarget> = emptyMap(),
    val coveredPackages: Set<String> = emptySet(),
    val conflictsByPackage: Map<String, String> = emptyMap()
)

data class SsaidRestoreResult(
    val restoredPackages: Set<String> = emptySet(),
    val failuresByPackage: Map<String, String> = emptyMap(),
    val globalError: String? = null
)

/**
 * Pure XML parsing and patching helpers for Android's per-user `settings_ssaid.xml`.
 */
object SsaidXmlCodec {
    // Android 8+ generates 16-char (normal) or 64-char (platform) hex SSAIDs, while upgraded legacy
    // IDs generated via Long.toHexString can be 1-16 hex chars without leading zeros.
    private val SSAID_HEX_REGEX = Regex("^[0-9a-fA-F]{1,16}$|^[0-9a-fA-F]{64}$")
    private val XML_DECLARATION_REGEX = Regex("^\\uFEFF?\\s*(<\\?xml[^>]*\\?>\\s*)?")
    private val ABX_MAGIC = byteArrayOf(0x41, 0x42, 0x58, 0x00) // "ABX\0"
    private const val USERKEY_NAME = "userkey"

    private val documentBuilderThreadLocal = ThreadLocal.withInitial {
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            try {
                isExpandEntityReferences = false
            } catch (_: Exception) {
            }
        }.newDocumentBuilder()
    }

    fun isAbxBinaryXml(headerBytes: ByteArray): Boolean {
        if (headerBytes.size < ABX_MAGIC.size) return false
        for (i in ABX_MAGIC.indices) {
            if (headerBytes[i] != ABX_MAGIC[i]) return false
        }
        return true
    }

    fun isValidSsaid(value: String?): Boolean {
        return !value.isNullOrBlank() && SSAID_HEX_REGEX.matches(value.trim())
    }

    /**
     * Parses `pm list packages -U --user <userId>` output into `packageName -> uid`.
     */
    fun parsePackageUids(lines: List<String>, userId: Int): Map<String, Int> {
        val result = linkedMapOf<String, Int>()
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (!line.startsWith("package:")) continue
            val uidMarkerIndex = line.indexOf(" uid:")
            if (uidMarkerIndex <= "package:".length) continue
            val packageName = line.substring("package:".length, uidMarkerIndex).trim()
            val uidToken = line.substring(uidMarkerIndex + " uid:".length).trim()
            if (packageName.isEmpty() || uidToken.isEmpty()) continue

            val candidateUids = uidToken.split(',')
                .mapNotNull { it.trim().toIntOrNull() }
            val resolvedUid = candidateUids.firstOrNull { it / 100000 == userId }
                ?: candidateUids.firstOrNull()
                ?: continue
            result[packageName] = resolvedUid
        }
        return result
    }

    /**
     * Extracts `packageName -> ssaid` from the `package` attribute of `<setting>` entries.
     */
    fun parseSsaidMap(xml: String): Map<String, String> {
        val document = parseDocument(xml)
        val result = linkedMapOf<String, String>()
        for (entry in document.settings) {
            val name = entry["name"]
            val pkg = entry["package"]
            val value = entry["value"]?.trim()
            if (name == USERKEY_NAME || pkg.isNullOrBlank() || !isValidSsaid(value)) continue
            result[pkg] = value!!
        }
        return result
    }

    /**
     * Extracts `uid -> ssaid` from the numeric `name` attribute of `<setting>` entries.
     */
    fun parseSsaidByUid(xml: String): Map<Int, String> {
        val document = parseDocument(xml)
        val result = linkedMapOf<Int, String>()
        for (entry in document.settings) {
            val name = entry["name"]
            val value = entry["value"]?.trim()
            if (name == USERKEY_NAME || !isValidSsaid(value)) continue
            val uid = name?.toIntOrNull() ?: continue
            result[uid] = value!!
        }
        return result
    }

    /**
     * Resolves `packageName -> ssaid` by matching installed package UIDs against UID-keyed entries
     * (so shared-UID packages all receive their UID's SSAID), falling back to the `package` attribute.
     * Parses the XML DOM only once.
     */
    fun resolvePackageSsaids(
        xml: String,
        installedPackageUids: Map<String, Int>
    ): Map<String, String> {
        val document = parseDocument(xml)
        val result = linkedMapOf<String, String>()
        val ssaidByUid = if (installedPackageUids.isEmpty()) null else HashMap<Int, String>(document.settings.size)
        for (entry in document.settings) {
            val name = entry["name"]
            if (name == USERKEY_NAME) continue
            val value = entry["value"]?.trim()
            if (!isValidSsaid(value)) continue
            val pkg = entry["package"]
            if (!pkg.isNullOrBlank()) {
                result[pkg] = value!!
            }
            if (ssaidByUid != null) {
                val uid = name?.toIntOrNull()
                if (uid != null) {
                    ssaidByUid[uid] = value!!
                }
            }
        }
        if (ssaidByUid != null) {
            for ((pkg, uid) in installedPackageUids) {
                ssaidByUid[uid]?.let { result[pkg] = it }
            }
        }
        return result
    }

    /**
     * Groups validated restore targets by final target UID, rejecting any shared UID where
     * multiple packages request different SSAID values.
     */
    fun resolvePatchTargets(validatedByPackage: Map<String, SsaidPatchTarget>): ResolvedSsaidTargets {
        val patchTargets = linkedMapOf<String, SsaidPatchTarget>()
        val coveredPackages = linkedSetOf<String>()
        val conflicts = linkedMapOf<String, String>()

        val groupedByUid = validatedByPackage.entries.groupBy { it.value.uid }
        for ((uid, group) in groupedByUid) {
            val distinctValues = group.map { it.value.ssaid }.distinct()
            if (distinctValues.size > 1) {
                for ((pkg, _) in group) {
                    conflicts[pkg] = "conflicting SSAIDs for shared UID $uid"
                }
            } else {
                val representative = group.first()
                patchTargets[representative.key] = representative.value
                for ((pkg, _) in group) {
                    coveredPackages.add(pkg)
                }
            }
        }
        return ResolvedSsaidTargets(
            patchTargets = patchTargets,
            coveredPackages = coveredPackages,
            conflictsByPackage = conflicts
        )
    }

    /**
     * Returns an updated `settings_ssaid.xml` string with [targets] applied while preserving
     * `userkey`, all untouched entries, `<settings>` attributes, and sibling top-level elements
     * such as Android 11/12 `<namespaceHashes>`.
     * Uses O(N) UID/package index maps with O(1) tombstoning instead of O(M×N) linear scans.
     */
    fun patchSsaidXml(xml: String, targets: Map<String, SsaidPatchTarget>): String {
        if (targets.isEmpty()) return xml

        val document = parseDocument(xml)
        val entries = ArrayList<LinkedHashMap<String, String>?>(document.settings.size + targets.size)
        val indicesByUid = HashMap<String, MutableList<Int>>(document.settings.size + targets.size)
        val indicesByPackage = HashMap<String, MutableList<Int>>(document.settings.size + targets.size)

        var maxId = -1
        for (raw in document.settings) {
            val copy = LinkedHashMap(raw)
            val idx = entries.size
            entries.add(copy)
            copy["id"]?.toIntOrNull()?.let { if (it > maxId) maxId = it }
            val name = copy["name"]
            if (name != USERKEY_NAME) {
                if (name != null) {
                    indicesByUid.getOrPut(name) { mutableListOf() }.add(idx)
                }
                val pkg = copy["package"]
                if (pkg != null) {
                    indicesByPackage.getOrPut(pkg) { mutableListOf() }.add(idx)
                }
            }
        }
        var nextId = maxId + 1

        fun firstLiveIndex(list: MutableList<Int>?): Int? {
            if (list == null) return null
            val iter = list.iterator()
            while (iter.hasNext()) {
                val idx = iter.next()
                if (entries[idx] != null) return idx
                iter.remove()
            }
            return null
        }

        for ((packageName, target) in targets) {
            val normalizedSsaid = target.ssaid.trim()
            require(isValidSsaid(normalizedSsaid)) { "Invalid SSAID for $packageName" }
            val uidStr = target.uid.toString()

            val byUidIndex = firstLiveIndex(indicesByUid[uidStr])
            val byPkgIndex = firstLiveIndex(indicesByPackage[packageName])

            when {
                byUidIndex != null -> {
                    val entry = entries[byUidIndex]!!
                    entry["value"] = normalizedSsaid
                    entry["defaultValue"] = normalizedSsaid
                    entry["defaultSysSet"] = "true"
                    if (entry["package"].isNullOrBlank()) {
                        entry["package"] = packageName
                        indicesByPackage.getOrPut(packageName) { mutableListOf() }.add(byUidIndex)
                    }
                    // Drop any stale entry for the same package that still references an old UID.
                    val pkgList = indicesByPackage[packageName]
                    if (pkgList != null) {
                        val iter = pkgList.iterator()
                        while (iter.hasNext()) {
                            val idx = iter.next()
                            if (idx != byUidIndex) {
                                entries[idx] = null
                                iter.remove()
                            }
                        }
                    }
                }
                byPkgIndex != null -> {
                    val entry = entries[byPkgIndex]!!
                    val oldUid = entry["name"]
                    if (oldUid != uidStr) {
                        if (oldUid != null) indicesByUid[oldUid]?.remove(byPkgIndex)
                        indicesByUid.getOrPut(uidStr) { mutableListOf() }.add(byPkgIndex)
                    }
                    entry["name"] = uidStr
                    entry["value"] = normalizedSsaid
                    entry["defaultValue"] = normalizedSsaid
                    entry["defaultSysSet"] = "true"
                }
                else -> {
                    val newEntry = linkedMapOf(
                        "id" to (nextId++).toString(),
                        "name" to uidStr,
                        "value" to normalizedSsaid,
                        "package" to packageName,
                        "defaultValue" to normalizedSsaid,
                        "defaultSysSet" to "true"
                    )
                    val newIdx = entries.size
                    entries.add(newEntry)
                    indicesByUid.getOrPut(uidStr) { mutableListOf() }.add(newIdx)
                    indicesByPackage.getOrPut(packageName) { mutableListOf() }.add(newIdx)
                }
            }
        }

        return serializeDocument(
            ParsedSsaidDocument(
                rootAttributes = document.rootAttributes,
                settings = entries.filterNotNull(),
                siblingElements = document.siblingElements
            )
        )
    }

    private data class ParsedSsaidDocument(
        val rootAttributes: LinkedHashMap<String, String>,
        val settings: List<LinkedHashMap<String, String>>,
        val siblingElements: List<Element>
    )

    private fun parseDocument(xml: String): ParsedSsaidDocument {
        val body = XML_DECLARATION_REGEX.replaceFirst(xml, "")
        // Android 11/12 SettingsState writes a second top-level <namespaceHashes> sibling after
        // <settings>. Wrap in a synthetic root so standard DOM parsing accepts both elements.
        val wrappedXml = "<restoid-ssaid-root>$body</restoid-ssaid-root>"

        val builder: DocumentBuilder = documentBuilderThreadLocal.get()!!.apply { reset() }
        val doc = builder.parse(InputSource(StringReader(wrappedXml)))
        val syntheticRoot = doc.documentElement
            ?: throw IllegalArgumentException("Missing content in settings_ssaid.xml")

        var settingsElement: Element? = null
        val siblingElements = mutableListOf<Element>()
        val topLevelNodes = syntheticRoot.childNodes
        for (i in 0 until topLevelNodes.length) {
            val node = topLevelNodes.item(i)
            if (node is Element) {
                if (node.tagName == "settings" && settingsElement == null) {
                    settingsElement = node
                } else {
                    siblingElements.add(node)
                }
            }
        }
        val root = settingsElement
            ?: throw IllegalArgumentException("Missing <settings> element in settings_ssaid.xml")

        val rootAttrs = readAttributes(root)
        val settings = ArrayList<LinkedHashMap<String, String>>(root.childNodes.length / 2)
        val children = root.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node is Element && node.tagName == "setting") {
                settings.add(readAttributes(node))
            }
        }
        return ParsedSsaidDocument(rootAttrs, settings, siblingElements)
    }

    private fun readAttributes(element: Element): LinkedHashMap<String, String> {
        val attrs = element.attributes
        val map = LinkedHashMap<String, String>(attrs.length * 2)
        for (i in 0 until attrs.length) {
            val attr = attrs.item(i)
            map[attr.nodeName] = attr.nodeValue
        }
        return map
    }

    private fun serializeDocument(document: ParsedSsaidDocument): String {
        return buildString(document.settings.size * 140 + 256) {
            append("<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>\n")
            append("<settings")
            for ((k, v) in document.rootAttributes) {
                append(' ').append(k).append("=\"")
                appendEscapedXmlAttr(this, v)
                append('"')
            }
            append(">\n")
            for (entry in document.settings) {
                append("  <setting")
                for ((k, v) in entry) {
                    append(' ').append(k).append("=\"")
                    appendEscapedXmlAttr(this, v)
                    append('"')
                }
                append(" />\n")
            }
            append("</settings>\n")
            for (sibling in document.siblingElements) {
                serializeElement(this, sibling, indent = "")
            }
        }
    }

    private fun serializeElement(sb: StringBuilder, element: Element, indent: String) {
        sb.append(indent).append('<').append(element.tagName)
        for ((k, v) in readAttributes(element)) {
            sb.append(' ').append(k).append("=\"")
            appendEscapedXmlAttr(sb, v)
            sb.append('"')
        }
        val childElements = mutableListOf<Element>()
        val childNodes = element.childNodes
        for (i in 0 until childNodes.length) {
            val child = childNodes.item(i)
            if (child.nodeType == Node.ELEMENT_NODE && child is Element) {
                childElements.add(child)
            }
        }
        if (childElements.isEmpty()) {
            sb.append(" />\n")
        } else {
            sb.append(">\n")
            for (child in childElements) {
                serializeElement(sb, child, "$indent  ")
            }
            sb.append(indent).append("</").append(element.tagName).append(">\n")
        }
    }

    private fun appendEscapedXmlAttr(sb: StringBuilder, value: String) {
        var lastSafe = 0
        for (i in value.indices) {
            val replacement = when (value[i]) {
                '&' -> "&amp;"
                '<' -> "&lt;"
                '>' -> "&gt;"
                '"' -> "&quot;"
                '\'' -> "&apos;"
                else -> null
            }
            if (replacement != null) {
                if (i > lastSafe) sb.append(value, lastSafe, i)
                sb.append(replacement)
                lastSafe = i + 1
            }
        }
        if (lastSafe == 0) {
            sb.append(value)
        } else if (lastSafe < value.length) {
            sb.append(value, lastSafe, value.length)
        }
    }
}

internal data class SsaidFileMetadata(
    val owner: String,
    val mode: String,
    val selinuxContext: String?
)

internal sealed interface SsaidReadShellOutcome {
    data object Missing : SsaidReadShellOutcome
    data class Present(val metadata: SsaidFileMetadata?) : SsaidReadShellOutcome
    data class InvalidMetadata(val reason: String) : SsaidReadShellOutcome
}

internal const val SSAID_MISSING_SENTINEL = "__RESTOID_SSAID_MISSING__"
internal const val SSAID_META_PREFIX = "__RESTOID_SSAID_META__|"

internal fun parseSsaidReadShellOutput(
    lines: List<String>,
    requireFileMetadata: Boolean
): SsaidReadShellOutcome {
    if (lines.any { it.trim() == SSAID_MISSING_SENTINEL }) {
        return SsaidReadShellOutcome.Missing
    }
    if (!requireFileMetadata) {
        return SsaidReadShellOutcome.Present(metadata = null)
    }
    val metaLine = lines.lastOrNull { it.startsWith(SSAID_META_PREFIX) }
        ?: return SsaidReadShellOutcome.InvalidMetadata("Missing metadata line")
    val parts = metaLine.removePrefix(SSAID_META_PREFIX).split('|', limit = 3)
    val owner = parts.getOrNull(0)?.trim()?.takeIf { it.isNotEmpty() }
        ?: return SsaidReadShellOutcome.InvalidMetadata("Failed to read owner metadata")
    val mode = parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        ?: return SsaidReadShellOutcome.InvalidMetadata("Failed to read mode metadata")
    val selinuxContext = parts.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() && it != "?" }
    return SsaidReadShellOutcome.Present(SsaidFileMetadata(owner, mode, selinuxContext))
}

internal fun parseDataDirUidOutput(lines: List<String>): Map<String, Int> {
    val result = linkedMapOf<String, Int>()
    for (rawLine in lines) {
        val eq = rawLine.indexOf('=')
        if (eq <= 0) continue
        val pkg = rawLine.substring(0, eq).trim()
        val uid = rawLine.substring(eq + 1).trim().toIntOrNull() ?: continue
        if (pkg.isNotEmpty()) {
            result[pkg] = uid
        }
    }
    return result
}

/**
 * Root-backed reader and atomic batch writer for `/data/system/users/<userId>/settings_ssaid.xml`.
 * Supports both plain XML (Android 10-11) and Android Binary XML (ABX, Android 12+) via [AbxXmlCodec].
 */
class SsaidManager(private val context: Context) {

    private data class ReadSsaidFileResult(
        val xml: String,
        val isAbx: Boolean,
        val owner: String?,
        val mode: String?,
        val selinuxContext: String?
    )

    fun readSsaidMap(userId: Int): Map<String, String> {
        val targetPath = ssaidFilePath(userId)
        val readResult = readSsaidFile(targetPath, requireFileMetadata = false) ?: return emptyMap()
        val installedPackageUids = queryInstalledPackageUids(userId)
        return SsaidXmlCodec.resolvePackageSsaids(readResult.xml, installedPackageUids)
    }

    fun restoreSsaids(userId: Int, packageSsaids: Map<String, String>): SsaidRestoreResult {
        if (packageSsaids.isEmpty()) return SsaidRestoreResult()

        val targetPath = ssaidFilePath(userId)
        val readResult = try {
            readSsaidFile(targetPath, requireFileMetadata = true)
        } catch (e: Exception) {
            return SsaidRestoreResult(
                globalError = e.message ?: "Failed to read settings_ssaid.xml"
            )
        } ?: return SsaidRestoreResult(
            globalError = "settings_ssaid.xml not found for user $userId"
        )

        val owner = readResult.owner
            ?: return SsaidRestoreResult(
                globalError = "Failed to read owner metadata for settings_ssaid.xml"
            )
        val mode = readResult.mode
            ?: return SsaidRestoreResult(
                globalError = "Failed to read mode metadata for settings_ssaid.xml"
            )

        val uidsByPackage = queryInstalledPackageUids(userId)
        val failures = linkedMapOf<String, String>()
        val validEntries = linkedMapOf<String, String>()
        val missingFromPm = mutableListOf<String>()

        for ((pkg, ssaid) in packageSsaids) {
            if (!SsaidXmlCodec.isValidSsaid(ssaid)) {
                failures[pkg] = "invalid SSAID value"
                continue
            }
            validEntries[pkg] = ssaid.trim()
            if (pkg !in uidsByPackage) {
                missingFromPm.add(pkg)
            }
        }

        val fallbackDataDirUids = if (missingFromPm.isNotEmpty()) {
            queryPackageUidsFromDataDirs(userId, missingFromPm)
        } else {
            emptyMap()
        }

        val validatedTargets = linkedMapOf<String, SsaidPatchTarget>()
        for ((pkg, trimmedSsaid) in validEntries) {
            val uid = uidsByPackage[pkg] ?: fallbackDataDirUids[pkg]
            if (uid == null) {
                failures[pkg] = "package UID not found"
                continue
            }
            validatedTargets[pkg] = SsaidPatchTarget(uid = uid, ssaid = trimmedSsaid)
        }

        val resolved = SsaidXmlCodec.resolvePatchTargets(validatedTargets)
        failures.putAll(resolved.conflictsByPackage)

        if (resolved.patchTargets.isEmpty()) {
            return SsaidRestoreResult(failuresByPackage = failures)
        }

        val tempDir = File(context.cacheDir, "ssaid-restore-${System.nanoTime()}").apply { mkdirs() }
        val targetTmpPath = "$targetPath.restoid.tmp"
        var applyAttempted = false
        try {
            val patchedXml = SsaidXmlCodec.patchSsaidXml(readResult.xml, resolved.patchTargets)

            val stagedLocalFile = if (readResult.isAbx) {
                val abxBytes = AbxXmlCodec.xmlToAbx(patchedXml)
                if (!SsaidXmlCodec.isAbxBinaryXml(abxBytes)) {
                    return SsaidRestoreResult(
                        failuresByPackage = failures,
                        globalError = "ABX encoding produced an invalid header"
                    )
                }
                File(tempDir, "settings_ssaid_patched.abx").apply { writeBytes(abxBytes) }
            } else {
                File(tempDir, "settings_ssaid_patched.xml").apply { writeText(patchedXml, Charsets.UTF_8) }
            }

            val qTmp = shellQuote(targetTmpPath)
            val copyCmd = "cp ${shellQuote(stagedLocalFile.absolutePath)} $qTmp"
            val chownCmd = "chown ${shellQuote(owner)} $qTmp"
            val chmodCmd = "chmod ${shellQuote(mode)} $qTmp"
            val labelCmd = if (!readResult.selinuxContext.isNullOrBlank()) {
                "chcon ${shellQuote(readResult.selinuxContext)} $qTmp"
            } else {
                "restorecon -F $qTmp"
            }
            val moveCmd = "mv -f $qTmp ${shellQuote(targetPath)}"

            applyAttempted = true
            val applyResult = Shell.cmd(
                "if $copyCmd && $chownCmd && $chmodCmd && $labelCmd && $moveCmd; then :; else rm -f $qTmp; false; fi"
            ).exec()
            if (!applyResult.isSuccess) {
                return SsaidRestoreResult(
                    failuresByPackage = failures,
                    globalError = formatShellFailure("Failed to write settings_ssaid.xml", applyResult)
                )
            }

            return SsaidRestoreResult(
                restoredPackages = resolved.coveredPackages,
                failuresByPackage = failures
            )
        } catch (e: Exception) {
            if (applyAttempted) {
                Shell.cmd("rm -f ${shellQuote(targetTmpPath)}").exec()
            }
            return SsaidRestoreResult(
                failuresByPackage = failures,
                globalError = e.message ?: "Failed to patch settings_ssaid.xml"
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    /**
     * Reads [targetPath] and (when [requireFileMetadata] is true) its owner, mode, and SELinux
     * context in a single batched root shell call. Returns `null` when [targetPath] does not exist.
     */
    private fun readSsaidFile(targetPath: String, requireFileMetadata: Boolean): ReadSsaidFileResult? {
        val tempDir = File(context.cacheDir, "ssaid-read-${System.nanoTime()}").apply { mkdirs() }
        try {
            val rawCopy = File(tempDir, "settings_ssaid.raw")
            val qTarget = shellQuote(targetPath)
            val qRaw = shellQuote(rawCopy.absolutePath)
            val myUid = Process.myUid()
            val copyStep = "cp $qTarget $qRaw && chown $myUid:$myUid $qRaw && chmod 600 $qRaw"

            val script = if (requireFileMetadata) {
                "if [ ! -f $qTarget ]; then echo '$SSAID_MISSING_SENTINEL'; else " +
                    "_owner=\$(stat -c '%u:%g' $qTarget) && " +
                    "_mode=\$(stat -c '%a' $qTarget) && " +
                    "{ _ctx=\$(stat -c '%C' $qTarget 2>/dev/null) || _ctx='?'; } && " +
                    "$copyStep && " +
                    "echo \"$SSAID_META_PREFIX\$_owner|\$_mode|\$_ctx\"; fi"
            } else {
                "if [ ! -f $qTarget ]; then echo '$SSAID_MISSING_SENTINEL'; else $copyStep; fi"
            }

            val result = Shell.cmd(script).exec()
            when (val outcome = parseSsaidReadShellOutput(result.out, requireFileMetadata)) {
                SsaidReadShellOutcome.Missing -> return null
                is SsaidReadShellOutcome.InvalidMetadata -> {
                    throw IllegalStateException(formatShellFailure("Failed to read $targetPath (${outcome.reason})", result))
                }
                is SsaidReadShellOutcome.Present -> {
                    if (!result.isSuccess || !rawCopy.exists()) {
                        throw IllegalStateException(formatShellFailure("Failed to read $targetPath", result))
                    }
                    val rawBytes = rawCopy.readBytes()
                    val isAbx = SsaidXmlCodec.isAbxBinaryXml(rawBytes)
                    val xmlText = if (isAbx) {
                        AbxXmlCodec.abxToXml(rawBytes)
                    } else {
                        rawBytes.toString(Charsets.UTF_8)
                    }
                    return ReadSsaidFileResult(
                        xml = xmlText,
                        isAbx = isAbx,
                        owner = outcome.metadata?.owner,
                        mode = outcome.metadata?.mode,
                        selinuxContext = outcome.metadata?.selinuxContext
                    )
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun queryInstalledPackageUids(userId: Int): Map<String, Int> {
        val result = Shell.cmd("pm list packages -u -U --user $userId").exec()
        if (!result.isSuccess) return emptyMap()
        return SsaidXmlCodec.parsePackageUids(result.out, userId)
    }

    private fun queryPackageUidsFromDataDirs(userId: Int, packages: List<String>): Map<String, Int> {
        if (packages.isEmpty()) return emptyMap()
        val script = buildString {
            for (pkg in packages) {
                val path = shellQuote("/data/user/$userId/$pkg")
                append("_u=\$(stat -c '%u' ").append(path)
                    .append(" 2>/dev/null) && echo ").append(shellQuote("$pkg=")).append("\"\$_u\"\n")
            }
            append(':')
        }
        val result = Shell.cmd(script).exec()
        return parseDataDirUidOutput(result.out)
    }

    private fun formatShellFailure(prefix: String, result: Shell.Result): String {
        val details = (result.err + result.out).joinToString(" ").trim()
        return if (details.isBlank()) "$prefix (exit ${result.code})" else "$prefix: $details"
    }

    companion object {
        fun ssaidFilePath(userId: Int): String = "/data/system/users/$userId/settings_ssaid.xml"
    }
}
