package io.github.hddq.restoid.data

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.StringReader
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pure-Kotlin codec for Android Binary XML (ABX, Android 12+), matching AOSP's
 * `BinaryXmlPullParser` / `BinaryXmlSerializer` wire format without spawning `app_process`.
 */
object AbxXmlCodec {
    private val MAGIC = byteArrayOf(0x41, 0x42, 0x58, 0x00) // "ABX\0"
    private val XML_DECLARATION_REGEX = Regex("^\\uFEFF?\\s*(<\\?xml[^>]*\\?>\\s*)?")

    private const val TOKEN_START_DOCUMENT = 0
    private const val TOKEN_END_DOCUMENT = 1
    private const val TOKEN_START_TAG = 2
    private const val TOKEN_END_TAG = 3
    private const val TOKEN_TEXT = 4
    private const val TOKEN_CDSECT = 5
    private const val TOKEN_ENTITY_REF = 6
    private const val TOKEN_IGNORABLE_WHITESPACE = 7
    private const val TOKEN_PROCESSING_INSTRUCTION = 8
    private const val TOKEN_COMMENT = 9
    private const val TOKEN_DOCDECL = 10
    private const val TOKEN_ATTRIBUTE = 15

    private const val TYPE_NULL = 1 shl 4
    private const val TYPE_STRING = 2 shl 4
    private const val TYPE_STRING_INTERNED = 3 shl 4
    private const val TYPE_BYTES_HEX = 4 shl 4
    private const val TYPE_BYTES_BASE64 = 5 shl 4
    private const val TYPE_INT = 6 shl 4
    private const val TYPE_INT_HEX = 7 shl 4
    private const val TYPE_LONG = 8 shl 4
    private const val TYPE_LONG_HEX = 9 shl 4
    private const val TYPE_FLOAT = 10 shl 4
    private const val TYPE_DOUBLE = 11 shl 4
    private const val TYPE_BOOLEAN_TRUE = 12 shl 4
    private const val TYPE_BOOLEAN_FALSE = 13 shl 4

    private const val MAX_INTERNED_STRINGS = 65535

    fun isAbx(bytes: ByteArray): Boolean {
        if (bytes.size < MAGIC.size) return false
        for (i in MAGIC.indices) {
            if (bytes[i] != MAGIC[i]) return false
        }
        return true
    }

    fun abxToXml(bytes: ByteArray): String {
        require(isAbx(bytes)) { "Invalid ABX header" }

        val input = DataInputStream(ByteArrayInputStream(bytes, MAGIC.size, bytes.size - MAGIC.size))
        val internedStrings = mutableListOf<String>()
        val out = StringBuilder()
        var openTagPending = false

        fun closeOpenTagIfNeeded() {
            if (openTagPending) {
                out.append('>')
                openTagPending = false
            }
        }

        while (true) {
            val header = try {
                input.readUnsignedByte()
            } catch (_: EOFException) {
                break
            }
            val token = header and 0x0f
            val dataType = header and 0xf0

            when (token) {
                TOKEN_START_DOCUMENT -> {
                    out.append("<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>\n")
                }
                TOKEN_END_DOCUMENT -> {
                    closeOpenTagIfNeeded()
                    break
                }
                TOKEN_START_TAG -> {
                    closeOpenTagIfNeeded()
                    val tagName = readInternedString(input, internedStrings)
                    out.append('<').append(tagName)
                    openTagPending = true
                }
                TOKEN_ATTRIBUTE -> {
                    require(openTagPending) { "ABX ATTRIBUTE outside START_TAG" }
                    val attrName = readInternedString(input, internedStrings)
                    val attrValue = readTypedValue(input, dataType, internedStrings)
                    if (attrValue != null) {
                        out.append(' ').append(attrName).append("=\"")
                            .append(escapeXml(attrValue)).append('"')
                    }
                }
                TOKEN_END_TAG -> {
                    val tagName = readInternedString(input, internedStrings)
                    if (openTagPending) {
                        out.append(" />\n")
                        openTagPending = false
                    } else {
                        out.append("</").append(tagName).append(">\n")
                    }
                }
                TOKEN_TEXT -> {
                    closeOpenTagIfNeeded()
                    out.append(escapeXml(readUtfString(input)))
                }
                TOKEN_CDSECT -> {
                    closeOpenTagIfNeeded()
                    out.append("<![CDATA[").append(readUtfString(input)).append("]]>")
                }
                TOKEN_ENTITY_REF -> {
                    closeOpenTagIfNeeded()
                    out.append('&').append(readUtfString(input)).append(';')
                }
                TOKEN_IGNORABLE_WHITESPACE -> {
                    closeOpenTagIfNeeded()
                    out.append(readUtfString(input))
                }
                TOKEN_PROCESSING_INSTRUCTION -> {
                    closeOpenTagIfNeeded()
                    out.append("<?").append(readUtfString(input)).append("?>")
                }
                TOKEN_COMMENT -> {
                    closeOpenTagIfNeeded()
                    out.append("<!--").append(readUtfString(input)).append("-->")
                }
                TOKEN_DOCDECL -> {
                    closeOpenTagIfNeeded()
                    out.append("<!DOCTYPE ").append(readUtfString(input)).append('>')
                }
                else -> throw IllegalArgumentException("Unsupported ABX token: $token")
            }
        }

        return out.toString()
    }

    fun xmlToAbx(xml: String): ByteArray {
        val body = XML_DECLARATION_REGEX.replaceFirst(xml, "")
        val wrappedXml = "<restoid-abx-root>$body</restoid-abx-root>"

        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            try {
                isExpandEntityReferences = false
            } catch (_: Exception) {
            }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(wrappedXml)))
        val syntheticRoot = doc.documentElement
            ?: throw IllegalArgumentException("Empty XML document")

        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        val internTable = HashMap<String, Int>()

        out.write(MAGIC)
        out.writeByte(TOKEN_START_DOCUMENT or TYPE_NULL)

        val topLevel = syntheticRoot.childNodes
        for (i in 0 until topLevel.length) {
            val node = topLevel.item(i)
            if (node is Element) {
                writeElement(out, node, internTable)
            }
        }

        out.writeByte(TOKEN_END_DOCUMENT or TYPE_NULL)
        out.flush()
        return baos.toByteArray()
    }

    private fun writeElement(
        out: DataOutputStream,
        element: Element,
        internTable: MutableMap<String, Int>
    ) {
        out.writeByte(TOKEN_START_TAG or TYPE_STRING_INTERNED)
        writeInternedString(out, element.tagName, internTable)

        val attrs = element.attributes
        for (i in 0 until attrs.length) {
            val attr = attrs.item(i)
            out.writeByte(TOKEN_ATTRIBUTE or TYPE_STRING)
            writeInternedString(out, attr.nodeName, internTable)
            writeUtfString(out, attr.nodeValue ?: "")
        }

        val children = element.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            when {
                child is Element -> writeElement(out, child, internTable)
                child.nodeType == Node.TEXT_NODE -> {
                    val text = child.nodeValue
                    if (!text.isNullOrBlank()) {
                        out.writeByte(TOKEN_TEXT or TYPE_STRING)
                        writeUtfString(out, text)
                    }
                }
            }
        }

        out.writeByte(TOKEN_END_TAG or TYPE_STRING_INTERNED)
        writeInternedString(out, element.tagName, internTable)
    }

    private fun readInternedString(
        input: DataInputStream,
        internedStrings: MutableList<String>
    ): String {
        val index = input.readUnsignedShort()
        return if (index == 0xFFFF) {
            val value = readUtfString(input)
            internedStrings.add(value)
            value
        } else {
            internedStrings.getOrElse(index) {
                throw IllegalArgumentException("Invalid ABX interned string index: $index")
            }
        }
    }

    private fun writeInternedString(
        out: DataOutputStream,
        value: String,
        internTable: MutableMap<String, Int>
    ) {
        val existing = internTable[value]
        if (existing != null) {
            out.writeShort(existing)
        } else {
            out.writeShort(-1)
            writeUtfString(out, value)
            if (internTable.size < MAX_INTERNED_STRINGS) {
                internTable[value] = internTable.size
            }
        }
    }

    private fun readUtfString(input: DataInputStream): String {
        val length = input.readUnsignedShort()
        val buf = ByteArray(length)
        input.readFully(buf)
        return String(buf, Charsets.UTF_8)
    }

    private fun writeUtfString(out: DataOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= 0xFFFF) { "ABX string exceeds 65535 UTF-8 bytes" }
        out.writeShort(bytes.size)
        out.write(bytes)
    }

    private fun readTypedValue(
        input: DataInputStream,
        dataType: Int,
        internedStrings: MutableList<String>
    ): String? = when (dataType) {
        TYPE_NULL -> null
        TYPE_STRING -> readUtfString(input)
        TYPE_STRING_INTERNED -> readInternedString(input, internedStrings)
        TYPE_BYTES_HEX -> {
            val len = input.readUnsignedShort()
            val raw = ByteArray(len)
            input.readFully(raw)
            bytesToHex(raw)
        }
        TYPE_BYTES_BASE64 -> {
            val len = input.readUnsignedShort()
            val raw = ByteArray(len)
            input.readFully(raw)
            Base64.getEncoder().encodeToString(raw)
        }
        TYPE_INT -> input.readInt().toString()
        TYPE_INT_HEX -> Integer.toString(input.readInt(), 16)
        TYPE_LONG -> input.readLong().toString()
        TYPE_LONG_HEX -> java.lang.Long.toString(input.readLong(), 16)
        TYPE_FLOAT -> input.readFloat().toString()
        TYPE_DOUBLE -> input.readDouble().toString()
        TYPE_BOOLEAN_TRUE -> "true"
        TYPE_BOOLEAN_FALSE -> "false"
        else -> throw IllegalArgumentException("Unsupported ABX data type: 0x${dataType.toString(16)}")
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val hexChars = "0123456789ABCDEF"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(hexChars[v ushr 4]).append(hexChars[v and 0x0F])
        }
        return sb.toString()
    }

    private fun escapeXml(value: String): String {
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
