package app.mimic.vpn.ui.data

import app.mimic.vpn.core.csqtt.CsqttLink
import app.mimic.vpn.core.jorey.JoreyLinkParser
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.mrtt.MrttLink
import app.mimic.vpn.core.qwdtt.QwdttLink
import app.mimic.vpn.core.rovs.RovsLink
import app.mimic.vpn.core.rovs.RovsLinkParser
import app.mimic.vpn.core.soar.SoarLink
import app.mimic.vpn.core.tots.TotsErrorMessages
import app.mimic.vpn.core.tots.TotsLinkException
import app.mimic.vpn.core.tots.TotsLinkParser
import app.mimic.vpn.core.wdtt.WdttLink
import org.json.JSONObject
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
            protocol = when {
                "wb-chat" in link.providers -> Protocol.TOTS_VB_CHAT
                "vk-workspace" in link.providers || "max" in link.providers ->
                    Protocol.TOTS_VK_WORKSPACE_MAX
                else -> return LinkParseResult.Invalid(TotsErrorMessages.LINK_UNSUPPORTED_PROVIDER)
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

        coreParsed(protocol, text)?.let { return LinkParseResult.Valid(it) }
        if (isCoreOnlyLink(scheme, text)) return LinkParseResult.Invalid(null)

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

        val trimmedHost = host.trim()
        if (isLoopbackHost(trimmedHost)) return LinkParseResult.Invalid(null)
        return LinkParseResult.Valid(
            ParsedLink(
                protocol = protocol,
                name = name?.trim()?.takeIf { it.isNotEmpty() },
                host = trimmedHost,
                port = port,
            ),
        )
    }

    /** Схемы, у которых ссылка целиком принадлежит парсеру ядра (без упрощённого разбора). */
    private fun isCoreOnlyLink(scheme: String, text: String): Boolean = when (scheme) {
        "qwdtt", "csqtt", "soar", "mrtt", "jorey" -> true
        "wdtt" -> {
            val rest = text.substringAfter("://", "")
            rest.startsWith("connect?", ignoreCase = true) ||
                rest.substringBefore('?').contains(':')
        }
        else -> false
    }

    private fun isLoopbackHost(host: String): Boolean {
        val normalized = host.trim().removePrefix("[").removeSuffix("]").lowercase()
        if (normalized.isEmpty()) return false
        return normalized == "0.0.0.0" || normalized == "::" || normalized == "::1" ||
            normalized == "localhost" || normalized.startsWith("127.")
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

    private fun coreParsed(protocol: Protocol, text: String): ParsedLink? = when (protocol) {
        Protocol.QWDTT -> QwdttLink.importLink(text)?.let { parsedVpnJson(Protocol.QWDTT, text, it) }
        Protocol.WDTT -> WdttLink.importLink(text)?.let { parsedVpnJson(Protocol.WDTT, text, it) }
        Protocol.CSQTT -> CsqttLink.importLink(text)?.let { fields ->
            val name = fields.name.trim().ifEmpty { queryName(text).orEmpty() }
            ParsedLink(
                protocol = Protocol.CSQTT,
                name = name.trim().takeIf { it.isNotEmpty() },
                host = fields.server,
                port = fields.serverPort.toString(),
            )
        }
        Protocol.MRTT -> MrttLink.importLink(text)?.let { fields ->
            ParsedLink(
                protocol = Protocol.MRTT,
                name = fields.name.trim().takeIf { it.isNotEmpty() },
                host = fields.server,
                port = fields.serverPort.toString(),
            )
        }
        Protocol.SOAR -> SoarLink.importLink(text)?.let { config ->
            ParsedLink(
                protocol = Protocol.SOAR,
                name = config.name.trim().takeIf { it.isNotEmpty() },
                host = config.domain,
                port = "",
            )
        }
        Protocol.JOREY -> JoreyLinkParser.parse(text).getOrNull()?.let { config ->
            val (host, port) = splitHostPort(config.wss)
            ParsedLink(protocol = Protocol.JOREY, name = null, host = host, port = port)
        }
        else -> null
    }

    private fun parsedVpnJson(protocol: Protocol, text: String, json: JSONObject): ParsedLink {
        val jsonName = json.optString("tag").trim().ifEmpty { json.optString("name").trim() }
        val name = jsonName.ifEmpty { queryName(text).orEmpty() }.trim()
        val rawPort = json.optString("server_port").trim().toIntOrNull()
        val port = json.optInt("server_port", 0).takeIf { it in 1..65535 }?.toString()
            ?: rawPort?.takeIf { it in 1..65535 }?.toString().orEmpty()
        return ParsedLink(
            protocol = protocol,
            name = name.takeIf { it.isNotEmpty() },
            host = json.optString("server").trim(),
            port = port,
        )
    }

    private fun queryName(text: String): String? {
        val params = queryParams(text) ?: return null
        return (params["name"] ?: params["title"])?.trim()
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
