package io.github.hddq.restoid.data

import android.content.Context
import android.os.Process
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.util.shellQuote
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

data class SsaidPatchTarget(
    val uid: Int,
    val ssaid: String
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
    private val SSAID_HEX_REGEX = Regex("^[0-9a-fA-F]{16}$|^[0-9a-fA-F]{64}$")
    private val ABX_MAGIC = byteArrayOf(0x41, 0x42, 0x58, 0x00) // "ABX\0"
    private const val USERKEY_NAME = "userkey"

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
     * Extracts `packageName -> ssaid` from plain-text `settings_ssaid.xml`.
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
     * Returns an updated `settings_ssaid.xml` string with [targets] applied while preserving
     * `userkey`, all untouched entries, attribute order, and `<settings>` attributes.
     */
    fun patchSsaidXml(xml: String, targets: Map<String, SsaidPatchTarget>): String {
        if (targets.isEmpty()) return xml

        val document = parseDocument(xml)
        val entries = document.settings.map { LinkedHashMap(it) }.toMutableList()

        var nextId = entries.mapNotNull { it["id"]?.toIntOrNull() }.maxOrNull()?.plus(1) ?: 0

        for ((packageName, target) in targets) {
            val normalizedSsaid = target.ssaid.trim()
            require(isValidSsaid(normalizedSsaid)) { "Invalid SSAID for $packageName" }
            val uidStr = target.uid.toString()

            val byUidIndex = entries.indexOfFirst {
                it["name"] == uidStr && it["name"] != USERKEY_NAME
            }
            val byPkgIndex = entries.indexOfFirst {
                it["package"] == packageName && it["name"] != USERKEY_NAME
            }

            when {
                byUidIndex != -1 -> {
                    val entry = entries[byUidIndex]
                    entry["value"] = normalizedSsaid
                    entry["defaultValue"] = normalizedSsaid
                    entry["defaultSysSet"] = "true"
                    if (entry["package"].isNullOrBlank()) {
                        entry["package"] = packageName
                    }
                    // Drop any stale entry for the same package that still references an old UID.
                    entries.removeAll {
                        it !== entry && it["package"] == packageName && it["name"] != USERKEY_NAME
                    }
                }
                byPkgIndex != -1 -> {
                    val entry = entries[byPkgIndex]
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
                    entries.add(newEntry)
                }
            }
        }

        return serializeDocument(ParsedSsaidDocument(document.rootAttributes, entries))
    }

    private data class ParsedSsaidDocument(
        val rootAttributes: LinkedHashMap<String, String>,
        val settings: List<LinkedHashMap<String, String>>
    )

    private fun parseDocument(xml: String): ParsedSsaidDocument {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            try {
                isExpandEntityReferences = false
            } catch (_: Exception) {
            }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val root = doc.documentElement
            ?: throw IllegalArgumentException("Missing root element in settings_ssaid.xml")
        if (root.tagName != "settings") {
            throw IllegalArgumentException("Unexpected root element <${root.tagName}> in settings_ssaid.xml")
        }

        val rootAttrs = readAttributes(root)
        val settings = mutableListOf<LinkedHashMap<String, String>>()
        val children = root.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node is Element && node.tagName == "setting") {
                settings.add(readAttributes(node))
            }
        }
        return ParsedSsaidDocument(rootAttrs, settings)
    }

    private fun readAttributes(element: Element): LinkedHashMap<String, String> {
        val map = linkedMapOf<String, String>()
        val attrs = element.attributes
        for (i in 0 until attrs.length) {
            val attr = attrs.item(i)
            map[attr.nodeName] = attr.nodeValue
        }
        return map
    }

    private fun serializeDocument(document: ParsedSsaidDocument): String {
        return buildString {
            append("<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>\n")
            append("<settings")
            for ((k, v) in document.rootAttributes) {
                append(' ').append(k).append("=\"").append(escapeXmlAttr(v)).append('"')
            }
            append(">\n")
            for (entry in document.settings) {
                append("  <setting")
                for ((k, v) in entry) {
                    append(' ').append(k).append("=\"").append(escapeXmlAttr(v)).append('"')
                }
                append(" />\n")
            }
            append("</settings>\n")
        }
    }

    private fun escapeXmlAttr(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}

/**
 * Root-backed reader and atomic batch writer for `/data/system/users/<userId>/settings_ssaid.xml`.
 * Supports both plain XML (Android 10-11) and Android Binary XML (ABX, Android 12+) via `abx2xml`/`xml2abx`.
 */
class SsaidManager(private val context: Context) {

    private data class ReadSsaidFileResult(
        val xml: String,
        val isAbx: Boolean,
        val owner: String,
        val mode: String,
        val selinuxContext: String?
    )

    fun readSsaidMap(userId: Int): Map<String, String> {
        val targetPath = ssaidFilePath(userId)
        if (!Shell.cmd("[ -f ${shellQuote(targetPath)} ]").exec().isSuccess) {
            return emptyMap()
        }
        val readResult = readSsaidFile(targetPath)
        return SsaidXmlCodec.parseSsaidMap(readResult.xml)
    }

    fun restoreSsaids(userId: Int, packageSsaids: Map<String, String>): SsaidRestoreResult {
        if (packageSsaids.isEmpty()) return SsaidRestoreResult()

        val targetPath = ssaidFilePath(userId)
        if (!Shell.cmd("[ -f ${shellQuote(targetPath)} ]").exec().isSuccess) {
            return SsaidRestoreResult(
                globalError = "settings_ssaid.xml not found for user $userId"
            )
        }

        val uidsByPackage = queryInstalledPackageUids(userId)
        val failures = linkedMapOf<String, String>()
        val targets = linkedMapOf<String, SsaidPatchTarget>()

        for ((pkg, ssaid) in packageSsaids) {
            if (!SsaidXmlCodec.isValidSsaid(ssaid)) {
                failures[pkg] = "invalid SSAID value"
                continue
            }
            val uid = uidsByPackage[pkg] ?: queryPackageUidFromDataDir(userId, pkg)
            if (uid == null) {
                failures[pkg] = "package UID not found"
                continue
            }
            targets[pkg] = SsaidPatchTarget(uid = uid, ssaid = ssaid.trim())
        }

        if (targets.isEmpty()) {
            return SsaidRestoreResult(failuresByPackage = failures)
        }

        val tempDir = File(context.cacheDir, "ssaid-restore-${System.currentTimeMillis()}").apply { mkdirs() }
        val targetTmpPath = "$targetPath.restoid.tmp"
        try {
            val readResult = readSsaidFile(targetPath)
            val patchedXml = SsaidXmlCodec.patchSsaidXml(readResult.xml, targets)

            val patchedPlainFile = File(tempDir, "settings_ssaid_patched.xml")
            patchedPlainFile.writeText(patchedXml, Charsets.UTF_8)

            val stagedLocalFile = if (readResult.isAbx) {
                val abxFile = File(tempDir, "settings_ssaid_patched.abx")
                val convertResult = Shell.cmd(
                    "xml2abx ${shellQuote(patchedPlainFile.absolutePath)} ${shellQuote(abxFile.absolutePath)}"
                ).exec()
                if (!convertResult.isSuccess) {
                    return SsaidRestoreResult(
                        failuresByPackage = failures,
                        globalError = formatShellFailure("xml2abx failed", convertResult)
                    )
                }
                val chownLocal = Shell.cmd(
                    "chown ${Process.myUid()}:${Process.myUid()} ${shellQuote(abxFile.absolutePath)} && chmod 600 ${shellQuote(abxFile.absolutePath)}"
                ).exec()
                if (!chownLocal.isSuccess || !abxFile.exists() || abxFile.length() < 4L) {
                    return SsaidRestoreResult(
                        failuresByPackage = failures,
                        globalError = "xml2abx produced an empty or unreadable file"
                    )
                }
                val header = abxFile.inputStream().use { stream ->
                    ByteArray(4).also { stream.read(it) }
                }
                if (!SsaidXmlCodec.isAbxBinaryXml(header)) {
                    return SsaidRestoreResult(
                        failuresByPackage = failures,
                        globalError = "xml2abx output did not have valid ABX header"
                    )
                }
                abxFile
            } else {
                patchedPlainFile
            }

            val copyCmd = "cp ${shellQuote(stagedLocalFile.absolutePath)} ${shellQuote(targetTmpPath)}"
            val chownCmd = "chown ${shellQuote(readResult.owner)} ${shellQuote(targetTmpPath)}"
            val chmodCmd = "chmod ${shellQuote(readResult.mode)} ${shellQuote(targetTmpPath)}"
            val labelCmd = if (!readResult.selinuxContext.isNullOrBlank()) {
                "chcon ${shellQuote(readResult.selinuxContext)} ${shellQuote(targetTmpPath)}"
            } else {
                "restorecon -F ${shellQuote(targetTmpPath)}"
            }
            val moveCmd = "mv -f ${shellQuote(targetTmpPath)} ${shellQuote(targetPath)}"

            val applyResult = Shell.cmd("$copyCmd && $chownCmd && $chmodCmd && $labelCmd && $moveCmd").exec()
            if (!applyResult.isSuccess) {
                Shell.cmd("rm -f ${shellQuote(targetTmpPath)}").exec()
                return SsaidRestoreResult(
                    failuresByPackage = failures,
                    globalError = formatShellFailure("Failed to write settings_ssaid.xml", applyResult)
                )
            }

            return SsaidRestoreResult(
                restoredPackages = targets.keys,
                failuresByPackage = failures
            )
        } catch (e: Exception) {
            Shell.cmd("rm -f ${shellQuote(targetTmpPath)}").exec()
            return SsaidRestoreResult(
                failuresByPackage = failures,
                globalError = e.message ?: "Failed to patch settings_ssaid.xml"
            )
        } finally {
            Shell.cmd("rm -rf ${shellQuote(tempDir.absolutePath)}").exec()
        }
    }

    private fun readSsaidFile(targetPath: String): ReadSsaidFileResult {
        val tempDir = File(context.cacheDir, "ssaid-read-${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val statOwner = Shell.cmd("stat -c '%u:%g' ${shellQuote(targetPath)}").exec()
            val owner = statOwner.out.firstOrNull()?.trim()?.takeIf { statOwner.isSuccess && it.isNotEmpty() }
                ?: "1000:1000"

            val statMode = Shell.cmd("stat -c '%a' ${shellQuote(targetPath)}").exec()
            val mode = statMode.out.firstOrNull()?.trim()?.takeIf { statMode.isSuccess && it.isNotEmpty() }
                ?: "600"

            val statContext = Shell.cmd("stat -c '%C' ${shellQuote(targetPath)}").exec()
            val selinuxContext = statContext.out.firstOrNull()?.trim()?.takeIf {
                statContext.isSuccess && it.isNotEmpty() && it != "?"
            }

            val rawCopy = File(tempDir, "settings_ssaid.raw")
            val myUid = Process.myUid()
            val copyResult = Shell.cmd(
                "cp ${shellQuote(targetPath)} ${shellQuote(rawCopy.absolutePath)} && " +
                    "chown $myUid:$myUid ${shellQuote(rawCopy.absolutePath)} && " +
                    "chmod 600 ${shellQuote(rawCopy.absolutePath)}"
            ).exec()
            if (!copyResult.isSuccess || !rawCopy.exists()) {
                throw IllegalStateException(formatShellFailure("Failed to read $targetPath", copyResult))
            }

            val header = ByteArray(4)
            val bytesRead = rawCopy.inputStream().use { it.read(header) }
            val isAbx = bytesRead == 4 && SsaidXmlCodec.isAbxBinaryXml(header)

            val xmlText = if (isAbx) {
                val plainCopy = File(tempDir, "settings_ssaid.xml")
                val decodeResult = Shell.cmd(
                    "abx2xml ${shellQuote(rawCopy.absolutePath)} ${shellQuote(plainCopy.absolutePath)} && " +
                        "chown $myUid:$myUid ${shellQuote(plainCopy.absolutePath)} && " +
                        "chmod 600 ${shellQuote(plainCopy.absolutePath)}"
                ).exec()
                if (!decodeResult.isSuccess || !plainCopy.exists()) {
                    throw IllegalStateException(formatShellFailure("abx2xml failed for $targetPath", decodeResult))
                }
                plainCopy.readText(Charsets.UTF_8)
            } else {
                rawCopy.readText(Charsets.UTF_8)
            }

            return ReadSsaidFileResult(
                xml = xmlText,
                isAbx = isAbx,
                owner = owner,
                mode = mode,
                selinuxContext = selinuxContext
            )
        } finally {
            Shell.cmd("rm -rf ${shellQuote(tempDir.absolutePath)}").exec()
        }
    }

    private fun queryInstalledPackageUids(userId: Int): Map<String, Int> {
        val result = Shell.cmd("pm list packages -U --user $userId").exec()
        if (!result.isSuccess) return emptyMap()
        return SsaidXmlCodec.parsePackageUids(result.out, userId)
    }

    private fun queryPackageUidFromDataDir(userId: Int, packageName: String): Int? {
        val path = "/data/user/$userId/$packageName"
        val result = Shell.cmd("stat -c '%u' ${shellQuote(path)}").exec()
        if (!result.isSuccess) return null
        return result.out.firstOrNull()?.trim()?.toIntOrNull()
    }

    private fun formatShellFailure(prefix: String, result: Shell.Result): String {
        val details = (result.err + result.out).joinToString(" ").trim()
        return if (details.isBlank()) "$prefix (exit ${result.code})" else "$prefix: $details"
    }

    companion object {
        fun ssaidFilePath(userId: Int): String = "/data/system/users/$userId/settings_ssaid.xml"
    }
}
