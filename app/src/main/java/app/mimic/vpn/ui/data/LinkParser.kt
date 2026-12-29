package app.mimic.vpn.ui.data

import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.rovs.RovsLink
import app.mimic.vpn.core.rovs.RovsLinkParser
import app.mimic.vpn.core.tots.TotsLinkException
import app.mimic.vpn.core.tots.TotsLinkParser
import java.net.URLDecoder

data class ParsedLink(
    val protocol: Protocol,
    val name: String?,
    val host: String,
    val port: String,
    val rovs: RovsLink? = null,
)

sealed interface LinkParseResult {
    data class Valid(val parsed: ParsedLink) : LinkParseResult
    data class Invalid(val message: String?) : LinkParseResult
}

/**
 * Разбор ссылок профиля для UI-потока «Ссылка». Ссылки `rovs://` проходят
 * строгий разбор ядра [RovsLinkParser] (включая расшифровку payload и
 * русские сообщения об ошибках), остальные схемы разбираются упрощённо.
 */
object LinkParser {

    private val schemeRegex = Regex("^([a-z][a-z0-9+.-]*)://(.+)$", RegexOption.IGNORE_CASE)

    private val linkSchemes: Map<String, Protocol> = mapOf(
        "wdtt" to Protocol.WDTT,
        "qwdtt" to Protocol.QWDTT,
        "csqtt" to Protocol.CSQTT,
        "rovs" to Protocol.ROVS,
        "soar" to Protocol.SOAR,
        "jorey" to Protocol.JOREY,
        "mrtt" to Protocol.MRTT,
        "tots" to Protocol.TOTS_VB_CHAT,
        "max" to Protocol.TOTS_VK_WORKSPACE_MAX,
        "mimic" to Protocol.WDTT,
    )

    fun parse(raw: String?): ParsedLink? = when (val result = parseDetailed(raw)) {
        is LinkParseResult.Valid -> result.parsed
        is LinkParseResult.Invalid -> null
    }

    fun parseDetailed(raw: String?): LinkParseResult {
        val text = raw?.trim().orEmpty()
        if (text.length < MIN_LENGTH) return LinkParseResult.Invalid(null)
        val match = schemeRegex.matchEntire(text) ?: return LinkParseResult.Invalid(null)
        val scheme = match.groupValues[1].lowercase()
        var protocol = linkSchemes[scheme] ?: return LinkParseResult.Invalid(null)
        if (protocol == Protocol.ROVS) return parseRovs(text)
        val rest = match.groupValues[2]

        if (scheme == "tots") {
            val link = try {
                TotsLinkParser.parse(text)
            } catch (e: TotsLinkException) {
                return LinkParseResult.Invalid(e.message)
            }
            protocol = if ("wb-chat" in link.providers) {
                Protocol.TOTS_VB_CHAT
            } else if ("vk-workspace" in link.providers || "max" in link.providers) {
                Protocol.TOTS_VK_WORKSPACE_MAX
            } else {
                protocol
            }
            val params = queryParams(text)
            val totsName = params?.get("name") ?: params?.get("title")
            return LinkParseResult.Valid(
                ParsedLink(
                    protocol = protocol,
                    name = totsName?.trim()?.takeIf { it.isNotEmpty() },
                    host = link.peer,
                    port = link.turnPort.toString(),
                ),
            )
        }

        var name: String? = null
        var host = ""
        var port = ""

        val queryIndex = rest.indexOf('?')
        if (queryIndex >= 0) {
            val params = queryParams(text)
            name = params?.get("name") ?: params?.get("title")
            val hostParam = params?.get("host")
            val serverParam = params?.get("server")
            val peerParam = params?.get("peer")
            val portParam = params?.get("port")
            listOfNotNull(hostParam, serverParam, peerParam).forEach { candidate ->
                val value = candidate.trim()
                if (value.isEmpty()) return@forEach
                if (value.all { it.isDigit() } && value.length <= 5) {
                    if (port.isEmpty()) port = value
                    return@forEach
                }
                val (candidateHost, candidatePort) = splitHostPort(value)
                if (host.isEmpty()) host = candidateHost
                if (port.isEmpty()) port = candidatePort
            }
            if (port.isEmpty()) port = portParam?.trim().orEmpty()
        } else {
            val payload = rest.substringBefore('/')
            val opaque = payload.length > 64 &&
                !payload.contains('.') &&
                !payload.contains(':') &&
                !payload.contains('@')
            if (!opaque) {
                val (candidateHost, candidatePort) = splitHostPort(payload)
                host = candidateHost
                port = candidatePort
            }
        }

        if (port.isNotEmpty()) {
            val number = port.toIntOrNull()
            port = if (number != null && number in 1..65535) number.toString() else ""
        }

        return LinkParseResult.Valid(
            ParsedLink(
                protocol = protocol,
                name = name?.trim()?.takeIf { it.isNotEmpty() },
                host = host.trim(),
                port = port,
            ),
        )
    }

    private fun parseRovs(text: String): LinkParseResult {
        val link = RovsLinkParser.parse(text).getOrElse { error ->
            return LinkParseResult.Invalid(error.message?.takeIf { it.isNotBlank() })
        }
        val params = queryParams(text)
        val name = params?.get("name") ?: params?.get("title")
        return LinkParseResult.Valid(
            ParsedLink(
                protocol = Protocol.ROVS,
                name = name?.trim()?.takeIf { it.isNotEmpty() },
                host = link.host,
                port = link.peerPort.toString(),
                rovs = link,
            ),
        )
    }

    private fun queryParams(text: String): Map<String, String>? {
        val queryStart = text.indexOf('?')
        if (queryStart < 0) return null
        val raw = text.substring(queryStart + 1)
            .substringBefore('#')
            .replace("&amp;", "&")
        if (raw.isEmpty()) return null
        val result = linkedMapOf<String, String>()
        for (part in raw.split('&', ';')) {
            if (part.isEmpty()) continue
            val separator = part.indexOf('=')
            if (separator <= 0) continue
            val key = decodeComponent(part.substring(0, separator)) ?: continue
            val value = decodeComponent(part.substring(separator + 1)) ?: continue
            if (key.isNotBlank() && !result.containsKey(key)) result[key] = value
        }
        return result.ifEmpty { null }
    }

    private fun decodeComponent(value: String): String? = runCatching {
        URLDecoder.decode(value, Charsets.UTF_8.name())
    }.getOrNull()

    private fun splitHostPort(value: String): Pair<String, String> {
        var v = value.trim()
        val at = v.lastIndexOf('@')
        if (at >= 0) v = v.substring(at + 1)
        if (v.startsWith("[")) {
            val end = v.indexOf(']')
            if (end > 0) {
                val host = v.substring(1, end)
                val after = v.substring(end + 1)
                val port = if (after.startsWith(":")) after.substring(1) else ""
                return host to port
            }
        }
        val colon = v.lastIndexOf(':')
        if (colon > 0 && v.indexOf(':') == colon) {
            return v.substring(0, colon) to v.substring(colon + 1)
        }
        return v to ""
    }

    private const val MIN_LENGTH = 14
}
