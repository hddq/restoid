package io.github.hddq.restoid.util

import java.util.Locale

/**
 * Builds a restic SFTP repository specification from individual connection fields
 * (host, port, username, path), so users never have to know restic's URL syntax.
 *
 * Input is normalized leniently: a pasted `sftp://` / `sftp:` prefix is stripped,
 * `user@host` and `host:port` typed into the host field are split out, bare IPv6
 * addresses are bracketed, and a leading `~/` in the path is treated as relative
 * to the remote user's home directory.
 *
 * Output format:
 * - Default port (blank or 22) with a regular host: `sftp:user@host:/abs/path` or `sftp:user@host:rel/path`
 * - Custom port or IPv6 host: `sftp://user@host:port//abs/path` or `sftp://user@host:port/rel/path`
 */
object SftpRepositorySpec {

    enum class Error { MISSING_HOST, MISSING_USER, MISSING_PATH, INVALID_PORT }

    data class Parsed(
        val host: String,
        val port: String,
        val user: String,
        val path: String = ""
    )

    sealed interface Result {
        data class Success(val spec: String) : Result
        data class Failure(val error: Error) : Result
    }

    private const val DEFAULT_PORT = 22

    /**
     * Parses a normalized restic SFTP repository specification (`sftp://user@host[:port]/path` or
     * `sftp:user@host:path`) into its SSH connection components, mirroring restic's `sftp.ParseConfig`.
     */
    fun parse(spec: String): Parsed? {
        val trimmed = spec.trim()
        return when {
            trimmed.startsWith("sftp://") -> {
                val withoutScheme = trimmed.removePrefix("sftp://")
                val slashIndex = withoutScheme.indexOf('/')
                if (slashIndex <= 0) return null
                val authority = withoutScheme.substring(0, slashIndex)
                val atIndex = authority.lastIndexOf('@')
                val (user, hostPort) = if (atIndex >= 0) {
                    // Split any literal ":password" separator before percent-decoding so encoded
                    // colons (%3A) in the username are preserved.
                    val rawUser = authority.substring(0, atIndex).substringBefore(':')
                    val decodedUser = percentDecode(rawUser) ?: return null
                    decodedUser to authority.substring(atIndex + 1)
                } else {
                    "" to authority
                }

                val (host, rawPort) = splitHostAndPort(hostPort) ?: return null

                if (host.isBlank()) return null
                val port = if (rawPort.isEmpty()) {
                    DEFAULT_PORT.toString()
                } else {
                    (parsePortNumber(rawPort) ?: return null).toString()
                }
                val decodedPath = percentDecode(withoutScheme.substring(slashIndex + 1)) ?: return null
                Parsed(host = host, port = port, user = user, path = decodedPath)
            }
            trimmed.startsWith("sftp:") -> {
                val withoutScheme = trimmed.removePrefix("sftp:")
                val colonIndex = withoutScheme.indexOf(':')
                if (colonIndex <= 0) return null
                val authority = withoutScheme.substring(0, colonIndex)
                val parts = authority.split("@")
                val (user, host) = when (parts.size) {
                    1 -> "" to parts[0]
                    2 -> parts[0] to parts[1]
                    else -> "${parts[0]}@${parts[1]}" to parts.drop(2).joinToString("@")
                }
                if (host.isBlank()) return null
                val path = withoutScheme.substring(colonIndex + 1)
                Parsed(host = host, port = DEFAULT_PORT.toString(), user = user, path = path)
            }
            else -> null
        }
    }

    fun build(host: String, port: String, user: String, path: String): Result {
        var normalizedUser = user.trim().removeSuffix("@")
        var normalizedPort = port.trim()
        var normalizedHost = host.trim()
        var normalizedPath = path.trim()

        // Strip any pasted scheme prefix.
        normalizedHost = normalizedHost
            .removePrefixIgnoreCase("sftp://")
            .removePrefixIgnoreCase("ssh://")
            .removePrefixIgnoreCase("sftp:")

        // A pasted path after the host: "host:/srv/repo" (scp-style, path is verbatim),
        // or "host:2222//srv/repo" / "host/repo" (URL-style, first slash is a separator).
        val (hostWithoutPath, trailingPath) = splitHostAndTrailingPath(normalizedHost)
        normalizedHost = hostWithoutPath
        if (normalizedPath.isEmpty()) normalizedPath = trailingPath

        // "user@host" typed into the host field.
        val atIndex = normalizedHost.lastIndexOf('@')
        if (atIndex >= 0) {
            val embeddedUser = normalizedHost.substring(0, atIndex)
            normalizedHost = normalizedHost.substring(atIndex + 1)
            if (normalizedUser.isEmpty()) normalizedUser = embeddedUser
        }

        // "host:port" / "[v6]:port" typed into the host field, or a bare IPv6 address.
        if (normalizedHost.startsWith("[")) {
            val closing = normalizedHost.indexOf(']')
            if (closing == 1) return Result.Failure(Error.MISSING_HOST)
            val split = splitHostAndPort(normalizedHost)
            if (split != null) {
                val (innerHost, embeddedPort) = split
                normalizedHost = "[$innerHost]"
                if (embeddedPort.isNotEmpty() && normalizedPort.isEmpty()) normalizedPort = embeddedPort
            } else if (closing > 1) {
                return Result.Failure(Error.INVALID_PORT)
            }
        } else {
            val colonCount = normalizedHost.count { it == ':' }
            if (colonCount == 1) {
                val (hostPart, afterColon) = splitHostAndPort(normalizedHost)!!
                normalizedHost = hostPart
                if (afterColon.isNotEmpty()) {
                    // scp-style "host:relative/repo" vs "host:2222"
                    if (afterColon.all(Char::isDigit)) {
                        if (normalizedPort.isEmpty()) normalizedPort = afterColon
                    } else if (normalizedPath.isEmpty()) {
                        normalizedPath = afterColon
                    }
                }
            } else if (colonCount > 1) {
                normalizedHost = "[$normalizedHost]"
            }
        }

        if (normalizedHost.isEmpty() || normalizedHost == "[]") return Result.Failure(Error.MISSING_HOST)
        if (normalizedUser.isEmpty()) return Result.Failure(Error.MISSING_USER)

        val portNumber = if (normalizedPort.isEmpty()) {
            null
        } else {
            parsePortNumber(normalizedPort) ?: return Result.Failure(Error.INVALID_PORT)
        }

        // "~/repo" and "~" mean relative to the remote home directory.
        normalizedPath = when {
            normalizedPath == "~" -> ""
            normalizedPath.startsWith("~/") -> normalizedPath.removePrefix("~/").trimStart('/')
            else -> normalizedPath
        }
        if (normalizedPath.isEmpty()) return Result.Failure(Error.MISSING_PATH)

        val isIpv6 = normalizedHost.startsWith("[")
        val useUrlForm = isIpv6 || (portNumber != null && portNumber != DEFAULT_PORT)

        val spec = if (useUrlForm) {
            val portPart = portNumber?.let { ":$it" }.orEmpty()
            // Absolute paths need a double slash after the authority: sftp://host:port//srv/repo
            "sftp://${percentEncode(normalizedUser, USER_SAFE_CHARS)}@$normalizedHost$portPart/" +
                percentEncode(normalizedPath, PATH_SAFE_CHARS)
        } else {
            "sftp:$normalizedUser@$normalizedHost:$normalizedPath"
        }
        return Result.Success(spec)
    }

    private fun splitHostAndTrailingPath(rawHost: String): Pair<String, String> {
        val slashIndex = rawHost.indexOf('/')
        if (slashIndex < 0) return rawHost to ""
        val trailing = rawHost.substring(slashIndex)
        val authority = rawHost.substring(0, slashIndex)
        return if (authority.endsWith(":") && !authority.endsWith("]:")) {
            authority.removeSuffix(":") to trailing
        } else {
            authority to trailing.removePrefix("/")
        }
    }

    private fun splitHostAndPort(hostPort: String): Pair<String, String>? {
        return if (hostPort.startsWith("[")) {
            val closing = hostPort.indexOf(']')
            if (closing <= 1) return null
            val host = hostPort.substring(1, closing)
            val rest = hostPort.substring(closing + 1)
            val port = when {
                rest.isEmpty() -> ""
                rest.startsWith(":") -> rest.substring(1)
                else -> return null
            }
            host to port
        } else {
            val colonIndex = hostPort.lastIndexOf(':')
            if (colonIndex >= 0) {
                hostPort.substring(0, colonIndex) to hostPort.substring(colonIndex + 1)
            } else {
                hostPort to ""
            }
        }
    }

    private fun parsePortNumber(rawPort: String): Int? =
        rawPort.toIntOrNull()?.takeIf { rawPort.all(Char::isDigit) && it in 1..65535 }

    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    private const val USER_SAFE_CHARS = "$UNRESERVED!$&'()*+,;="
    private const val PATH_SAFE_CHARS = "$UNRESERVED!$&'()*+,;=:@/"

    private fun percentEncode(value: String, safeChars: String): String = buildString {
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val char = (byte.toInt() and 0xFF).toChar()
            if (byte >= 0 && safeChars.indexOf(char) >= 0) {
                append(char)
            } else {
                append('%')
                append("%02X".format(Locale.US, byte.toInt() and 0xFF))
            }
        }
    }

    private fun percentDecode(value: String): String? {
        if (!value.contains('%')) return value
        val out = java.io.ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '%') {
                if (i + 2 >= value.length) return null
                val hi = Character.digit(value[i + 1], 16)
                val lo = Character.digit(value[i + 2], 16)
                if (hi < 0 || lo < 0) return null
                out.write((hi shl 4) or lo)
                i += 3
            } else {
                val codePoint = value.codePointAt(i)
                val charCount = Character.charCount(codePoint)
                for (b in value.substring(i, i + charCount).toByteArray(Charsets.UTF_8)) {
                    out.write(b.toInt() and 0xFF)
                }
                i += charCount
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun String.removePrefixIgnoreCase(prefix: String): String =
        if (startsWith(prefix, ignoreCase = true)) substring(prefix.length) else this
}
