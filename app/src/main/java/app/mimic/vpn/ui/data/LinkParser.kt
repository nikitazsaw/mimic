package app.mimic.vpn.ui.data

import androidx.core.net.toUri
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.tots.TotsLinkParser

data class ParsedLink(
    val protocol: Protocol,
    val name: String?,
    val host: String,
    val port: String,
)

/**
 * Простой разбор ссылок профиля для UI-потока «Ссылка».
 * Позже его можно заменить на общий роутер парсеров протоколов из core/data.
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

    fun parse(raw: String?): ParsedLink? {
        val text = raw?.trim().orEmpty()
        if (text.length < MIN_LENGTH) return null
        val match = schemeRegex.matchEntire(text) ?: return null
        val scheme = match.groupValues[1].lowercase()
        var protocol = linkSchemes[scheme] ?: return null
        val rest = match.groupValues[2]

        if (scheme == "tots") {
            val link = TotsLinkParser.parseOrNull(text)
            if (link != null) {
                protocol = if ("wb-chat" in link.providers) {
                    Protocol.TOTS_VB_CHAT
                } else if ("vk-workspace" in link.providers || "max" in link.providers) {
                    Protocol.TOTS_VK_WORKSPACE_MAX
                } else {
                    protocol
                }
                val uri = runCatching { text.toUri() }.getOrNull()
                val totsName = uri?.getQueryParameter("name") ?: uri?.getQueryParameter("title")
                return ParsedLink(
                    protocol = protocol,
                    name = totsName?.trim()?.takeIf { it.isNotEmpty() },
                    host = link.peer,
                    port = link.turnPort.toString(),
                )
            }
        }

        var name: String? = null
        var host = ""
        var port = ""

        val queryIndex = rest.indexOf('?')
        if (queryIndex >= 0) {
            val uri = runCatching { text.toUri() }.getOrNull()
            name = uri?.getQueryParameter("name") ?: uri?.getQueryParameter("title")
            val hostParam = uri?.getQueryParameter("host")
            val serverParam = uri?.getQueryParameter("server")
            val peerParam = uri?.getQueryParameter("peer")
            val portParam = uri?.getQueryParameter("port")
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

        return ParsedLink(
            protocol = protocol,
            name = name?.trim()?.takeIf { it.isNotEmpty() },
            host = host.trim(),
            port = port,
        )
    }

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
