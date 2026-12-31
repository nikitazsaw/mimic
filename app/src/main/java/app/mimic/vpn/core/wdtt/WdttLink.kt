package app.mimic.vpn.core.wdtt

import org.json.JSONObject
import java.net.URLDecoder
import java.util.Base64

/**
 * Ссылки `wdtt://` трёх видов (повторяет readTarvisLink референса):
 *
 * 1. `wdtt://connect?v=1&host=…&dtls=…&wg=…&local=…&password=…&hashes=…[&name=…]`
 * 2. `wdtt://<server>:<dtls>:<wg>:<local>:<password>[:<hashes>][#name]`
 * 3. `wdtt://<base64 JSON панели WDTT>` (ip|add, dtls, pass|id, hash, name|ps|vpn, did)
 */
object WdttLink {

    private const val SCHEME = "wdtt://"

    fun isLink(value: String): Boolean = value.trim().startsWith(SCHEME, ignoreCase = true)

    /** Разбирает ссылку в JSON-объект профиля `wdttplus`; null — не ссылка или битая. */
    fun importLink(link: String): JSONObject? {
        val trimmed = link.trim()
        if (!isLink(trimmed)) return null
        val rest = trimmed.substring(SCHEME.length)
        return if (rest.startsWith("connect?", ignoreCase = true)) parseConnect(rest.substring("connect?".length)) else parseCompact(rest)
    }

    private fun parseConnect(query: String): JSONObject? {
        val params = parseQuery(query.substringBefore('#'))
        if (params["v"] != "1") return null
        val host = params["host"].orEmpty().trim()
        val dtls = params["dtls"]?.toIntOrNull() ?: return null
        val wg = params["wg"]?.toIntOrNull() ?: return null
        val local = params["local"]?.toIntOrNull() ?: return null
        val password = params["password"].orEmpty()
        if (!isUsableHost(host) || dtls !in 1..65535 || password.isBlank()) return null
        val obj = JSONObject()
            .put("type", "wdttplus")
            .put("server", host)
            .put("server_port", dtls)
            .put("wg_port", if (wg == 0) dtls + 1 else wg)
            .put("local_port", if (local == 0) 9000 else local)
            .put("password", password)
            .put("hashes", params["hashes"].orEmpty())
            .put("tag", params["name"].orEmpty().ifEmpty { params["#"].orEmpty() })
        if (params.containsKey("max_workers")) {
            val limit = params["max_workers"]?.toIntOrNull() ?: return null
            if (limit !in 9..108 || limit % 9 != 0) return null
            obj.put("max_workers", limit)
            obj.put("workers", limit)
        }
        if (params.containsKey("workers")) {
            obj.put("workers", params["workers"]?.toIntOrNull() ?: return null)
        }
        params["turn_sni"]?.let { obj.put("turn_sni", it) }
        params["fingerprint"]?.takeIf { it.isNotEmpty() }?.let { obj.put("fingerprint", it) }
        params["client_ids"]?.takeIf { it.isNotEmpty() }?.let { obj.put("client_ids", it) }
        for (key in listOf("tcp_only", "rt_masque", "rt_masque_server_bootstrap", "vkcalls_preflight")) {
            params[key]?.let { value ->
                obj.put(key, value.lowercase() in listOf("1", "true"))
            }
        }
        return obj
    }

    private fun parseCompact(value: String): JSONObject? {
        if (':' !in value.substringBefore('#')) {
            // wdtt://<base64 JSON панели WDTT>
            val payload = value.substringBefore('#').trim()
            val json = runCatching {
                JSONObject(String(decodeBase64(payload), Charsets.UTF_8))
            }.getOrNull() ?: return null
            fun text(vararg keys: String): String =
                keys.map { json.optString(it).trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            val host = text("ip", "add")
            val dtls = if (json.has("dtls")) json.optInt("dtls") else 56000
            val password = text("pass", "id")
            if (!isUsableHost(host) || dtls !in 1..65535 || password.isBlank()) return null
            val obj = JSONObject()
                .put("type", "wdttplus")
                .put("server", host)
                .put("server_port", dtls)
                .put("wg_port", dtls + 1)
                .put("local_port", 9000)
                .put("password", password)
                .put("hashes", text("hash"))
                .put("tag", text("name", "ps", "vpn"))
            if (text("did").isNotEmpty()) obj.put("device_id", text("did"))
            return obj
        }
        val parts = value.substringBefore('#').split(':')
        if (parts.size !in 5..6) return null
        val dtls = parts[1].toIntOrNull() ?: return null
        val wg = parts[2].toIntOrNull() ?: return null
        val local = parts[3].toIntOrNull() ?: return null
        val password = decode(parts[4])
        if (!isUsableHost(parts[0]) || dtls !in 1..65535 || password.isBlank()) return null
        return JSONObject()
            .put("type", "wdttplus")
            .put("server", parts[0])
            .put("server_port", dtls)
            .put("wg_port", if (wg == 0) dtls + 1 else wg)
            .put("local_port", if (local == 0) 9000 else local)
            .put("password", password)
            .put("hashes", if (parts.size == 6) decode(parts[5]) else "")
            .put("tag", if (value.contains('#')) decode(value.substringAfter('#')) else "")
    }

    private fun isUsableHost(host: String): Boolean {
        if (host.isEmpty() || host.any(Char::isWhitespace)) return false
        val normalized = host.removePrefix("[").removeSuffix("]").lowercase()
        return normalized != "0.0.0.0" && normalized != "::" && normalized != "::1" &&
            normalized != "localhost" && !normalized.startsWith("127.")
    }

    private fun parseQuery(raw: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (pair in raw.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val key = if (idx < 0) pair else pair.substring(0, idx)
            val value = if (idx < 0) "" else decode(pair.substring(idx + 1))
            map[key] = value
        }
        if (raw.contains('#')) map["#"] = raw.substringAfter('#')
        return map
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun decodeBase64(value: String): ByteArray {
        val clean = value.replace("\n", "").replace("\r", "").replace(" ", "").trim().trimEnd('=')
        return runCatching { Base64.getUrlDecoder().decode(pad(clean)) }
            .recoverCatching { Base64.getDecoder().decode(pad(clean)) }
            .getOrThrow()
    }

    private fun pad(value: String): String {
        val remainder = value.length % 4
        return if (remainder == 0) value else value + "=".repeat(4 - remainder)
    }
}
