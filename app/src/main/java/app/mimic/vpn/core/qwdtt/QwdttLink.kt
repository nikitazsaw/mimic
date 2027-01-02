package app.mimic.vpn.core.qwdtt

import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

/**
 * Ссылки семейства qWDTT: `wdtt://`/`wdtt://` legacy-формат
 * `host:port:wg:local:pass[:hashes]#name` и `qwdtt://config?...` (открытые
 * параметры). Секреты (пароль, хеши) передаются в URL-encoded виде; хеши —
 * через запятую. Форматы повторяют parseFromLink референса (Qwdtt.kt).
 */
object QwdttLink {
    const val LEGACY_SCHEME = "wdtt://"
    const val SCHEME = "qwdtt://"

    /** Разбор ссылки в JSON профиля (`type: "qwdtt"`); null, если это не ссылка qWDTT. */
    fun importLink(raw: String): JSONObject? {
        val text = raw.trim()
        return when {
            text.startsWith(LEGACY_SCHEME, ignoreCase = true) -> importLegacy(text)
            text.startsWith("qwdtt:config", ignoreCase = true) ->
                importOpen(text.replaceFirst("qwdtt:config", "$SCHEME/config", ignoreCase = true))
            text.startsWith(SCHEME, ignoreCase = true) -> importOpen(text)
            else -> null
        }
    }

    fun isLink(raw: String): Boolean = importLink(raw) != null

    /** `wdtt://host:port:wg:local:pass[:hashes]#name` — только хост/порт/пароль/хеши. */
    private fun importLegacy(text: String): JSONObject? {
        val payload = text.substring(LEGACY_SCHEME.length)
        val value = payload.substringBefore('#')
        val name = if (payload.contains('#')) urlDecode(payload.substringAfter('#')) else ""
        val parts = value.split(':')
        if (parts.size !in 5..6) return null
        val host = parts[0].trim()
        val port = parts[1].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val wgPort = parts[2].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val localPort = parts[3].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val password = urlDecode(parts[4])
        if (!isUsableHost(host) || password.isBlank()) return null
        if (password.toByteArray(Charsets.UTF_8).size > MAX_PASSWORD_BYTES) return null
        val hashes = if (parts.size == 6) urlDecode(parts[5]) else ""
        val json = JSONObject()
            .put("type", "qwdtt")
            .put("legacy", true)
            .put("wg_port", wgPort)
            .put("local_port", localPort)
            .put("server", host)
            .put("server_port", port)
            .put("password", password)
            .put("hashes", org.json.JSONArray(hashes.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()))
        if (name.isNotEmpty()) json.put("tag", name)
        return json
    }

    /** `qwdtt://config?peer=host:port&pass=...&hashes=...&mode=...&workers=...` */
    private fun importOpen(text: String): JSONObject? {
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.host?.equals("config", ignoreCase = true) != true) return null
        val query = uri.rawQuery ?: return null
        val params = linkedMapOf<String, String>()
        for (part in query.split('&')) {
            val at = part.indexOf('=')
            if (at <= 0) continue
            params[urlDecode(part.substring(0, at))] = urlDecode(part.substring(at + 1))
        }
        val peer = params["peer"] ?: params["host"] ?: return null
        val peerParts = parsePeer(peer) ?: return null
        val password = params["pass"] ?: params["password"] ?: ""
        if (password.isBlank()) return null
        if (password.toByteArray(Charsets.UTF_8).size > MAX_PASSWORD_BYTES) return null
        val json = JSONObject()
            .put("type", "qwdtt")
            .put("server", peerParts.first)
            .put("server_port", peerParts.second)
            .put("password", password)
        params["name"]?.let { json.put("tag", it.trim().take(MAX_NAME_LENGTH)) }
        val hashes = params["hashes"].orEmpty()
        if (hashes.isNotEmpty()) {
            val array = org.json.JSONArray()
            hashes.split(',', ' ', '\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .forEach { array.put(it) }
            if (array.length() > 0) json.put("hashes", array)
        }
        params["mode"]?.let { json.put("mode", it) }
        (params["raw_port"] ?: params["raw"])?.let { json.put("raw_port", it.toIntOrNull() ?: return null) }
        params["wg_port"]?.let { json.put("wg_port", it.toIntOrNull() ?: return null) }
        params["local_port"]?.let { json.put("local_port", it.toIntOrNull() ?: return null) }
        (params["direct_port"] ?: params["direct"])?.let { json.put("direct_port", it.toIntOrNull() ?: return null) }
        params["workers"]?.let { json.put("workers", it.toIntOrNull() ?: return null) }
        params["obfs"]?.let { json.put("obfs", it) }
        (params["captcha_mode"] ?: params["captcha"])?.let { json.put("captcha_mode", it) }
        params["device_id"]?.let { json.put("device_id", it) }
        params["device"]?.let { json.put("device_id", it) }
        params["hash_source"]?.let { json.put("hash_source", it) }
        params["go_dns"]?.let { json.put("go_dns", it) }
        params["vk_anon_path"]?.let { json.put("vk_anon_path", it) }
        (params["diag_key"] ?: params["dk"])?.let { json.put("diag_key", it) }
        params["custom_turn_ips"]?.let { json.put("custom_turn_ips", it) }
        params["turn_transport"]?.let { json.put("turn_transport", it) }
        params["turn_tcp"]?.let { json.put("turn_tcp", it.lowercase() in listOf("1", "true")) }
        return json
    }

    /** `host` или `[ipv6]:port` или `host:port` → пара (host, port). */
    private fun parsePeer(peer: String): Pair<String, Int>? {
        val trimmed = peer.trim()
        if (trimmed.startsWith("[")) {
            val end = trimmed.indexOf(']')
            if (end <= 0) return null
            val host = trimmed.substring(1, end)
            val rest = trimmed.substring(end + 1)
            val port = if (rest.startsWith(":")) rest.substring(1).toIntOrNull() ?: return null else return null
            if (port !in 1..65535 || !isUsableHost(host)) return null
            return host to port
        }
        val at = trimmed.lastIndexOf(':')
        if (at <= 0) return null
        val host = trimmed.substring(0, at)
        val port = trimmed.substring(at + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        if (!isUsableHost(host)) return null
        return host to port
    }

    private fun isUsableHost(host: String): Boolean {
        if (host.isEmpty() || host.any(Char::isWhitespace)) return false
        val normalized = host.removePrefix("[").removeSuffix("]").lowercase()
        return normalized != "0.0.0.0" && normalized != "::" && normalized != "::1" &&
            normalized != "localhost" && !normalized.startsWith("127.")
    }

    private fun urlDecode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    const val MAX_NAME_LENGTH = 100
    const val MAX_PASSWORD_BYTES = 256
}
