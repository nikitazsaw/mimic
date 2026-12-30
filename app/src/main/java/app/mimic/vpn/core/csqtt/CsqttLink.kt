package app.mimic.vpn.core.csqtt

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.security.MessageDigest

/**
 * Ссылки `csqtt://`: открытое приглашение `csqtt://connect?v=2&host=…&peer=…&password=…`
 * и шифрованный base64url-контейнер (AES-GCM) с таким же приглашением внутри. Ключ
 * AES-GCM — SHA-256 от строки `csqtt-chiper-key` (формат официального приложения CSQTT).
 * ID звонков в `hashes` разделяются литеральным `+` (внутри ID — `%2B`); `token=` —
 * токен аккаунта VK для режима Auto JS.
 */
object CsqttLink {

    private const val SCHEME = "csqtt://"
    private const val KEY_SEED = "csqtt-chiper-key"
    private val CIPHER_KEY: SecretKeySpec by lazy {
        val digest = MessageDigest.getInstance("SHA-256")
        SecretKeySpec(digest.digest(KEY_SEED.toByteArray(Charsets.UTF_8)), "AES")
    }

    data class Fields(
        val name: String = "",
        val server: String = "",
        val serverPort: Int = 0,
        val password: String = "",
        val hashes: List<String> = emptyList(),
        val vkAccessToken: String = "",
        val version: String = "",
        val raw: JSONObject = JSONObject(),
    ) {
        fun toJsonObject(): JSONObject = raw
    }

    fun isLink(value: String): Boolean =
        value.trim().startsWith(SCHEME, ignoreCase = true)

    /**
     * Разбирает ссылку и возвращает поля профиля; null — не ссылка CSQTT или битый контейнер.
     * Поддерживаются оба вида: открытая ссылка `csqtt://connect?v=2&host=…` и шифрованный
     * base64url-контейнер (AES-GCM) с приглашением внутри.
     */
    fun importLink(link: String): Fields? {
        val trimmed = link.trim()
        if (trimmed.length > 65_536 || !isLink(trimmed)) return null
        val payload = trimmed.substring(SCHEME.length).trim()
        val candidate = if (payload.startsWith("connect?", ignoreCase = true)) {
            "csqtt://$payload"
        } else {
            val decoded = decrypt(payload)?.trim() ?: return null
            if (!decoded.contains("host=") && !decoded.contains("connect?")) return null
            when {
                decoded.startsWith("csqtt://connect?", ignoreCase = true) -> decoded
                decoded.startsWith("connect?", ignoreCase = true) -> "csqtt://$decoded"
                decoded.startsWith("csqtt://", ignoreCase = true) -> "csqtt://connect?" + decoded.substring(SCHEME.length)
                else -> "csqtt://connect?$decoded"
            }
        }
        val rawQuery = connectQuery(candidate) ?: return null
        val params = QueryParams(rawQuery)
        if (params["v"] != "2") return null
        val host = params["host"]?.trim().orEmpty()
        if (host.isEmpty() || isLoopbackHost(host)) return null
        val port = params["peer"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val password = params["password"].orEmpty().trim()
        if (password.isEmpty()) return null
        if (host.any(Char::isWhitespace) || password.any(Char::isWhitespace)) return null

        val hashes = parseHashes(params.raw("hashes"))
        val vkToken = params["vk_access_token"]?.trim().orEmpty().ifEmpty { params["token"]?.trim().orEmpty() }
        val version = linkVersion(params["csqtt_version"], params.containsKey("mcrf_generation"), params.keys.any { it in LINK_26_KEYS })
        val obj = JSONObject()
            .put("type", "csqtt")
            .put("tag", params["name"].orEmpty())
            .put("server", host)
            .put("server_port", port)
            .put("password", password)
            .put("hashes", JSONArray().apply { hashes.forEach { put(it) } })
            .put("vk_access_token", vkToken)
            .put("hash_source", if (vkToken.isNotEmpty()) "auto_js" else "manual")
            .put("vk_anon_path", if (vkToken.isNotEmpty()) "auto_js" else "vkcalls")
            .put("csqtt_version", version)
        params["workers"]?.toIntOrNull()?.let {
            obj.put("workers", it.coerceIn(5, CsqttConfig.MAX_WORKERS))
        }
        return Fields(
            name = params["name"].orEmpty(),
            server = host,
            serverPort = port,
            password = password,
            hashes = hashes,
            vkAccessToken = vkToken,
            version = version,
            raw = obj,
        )
    }

    /** Формирует ссылку (для «Поделиться»): шифрует приглашение AES-GCM. */
    fun formatLink(
        server: String,
        serverPort: Int,
        password: String,
        hashes: List<String>,
        vkAccessToken: String,
        name: String,
        version: String,
    ): String? {
        val host = server.trim()
        if (host.isEmpty() || host.any(Char::isWhitespace) || isLoopbackHost(host)) return null
        if (serverPort !in 1..65535 || password.isBlank() || password.any(Char::isWhitespace)) return null
        val query = StringBuilder("v=2")
        query.append("&host=").append(encode(host))
        query.append("&peer=").append(serverPort)
        query.append("&password=").append(encode(password))
        if (hashes.isNotEmpty()) query.append("&hashes=").append(hashes.joinToString("+") { encode(it) })
        if (vkAccessToken.isNotEmpty()) query.append("&token=").append(encode(vkAccessToken))
        if (name.isNotEmpty()) query.append("&name=").append(encode(name))
        if (version.isNotEmpty()) query.append("&csqtt_version=").append(encode(version))
        val plain = "csqtt://connect?$query"
        return SCHEME + encrypt(plain)
    }

    /** Путь запроса приглашения: только `connect?...`, без userinfo и порта. */
    private fun connectQuery(candidate: String): String? {
        if (!candidate.startsWith(SCHEME, ignoreCase = true)) return null
        val rest = candidate.substring(SCHEME.length)
        val queryIndex = rest.indexOf('?')
        if (queryIndex < 0) return null
        val path = rest.substring(0, queryIndex)
        if (!path.equals("connect", ignoreCase = true) && !path.equals("connect/", ignoreCase = true)) return null
        return rest.substring(queryIndex + 1).substringBefore('#').takeIf { it.isNotBlank() }
    }

    private fun parseHashes(raw: String?): List<String> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.split('+', ',').mapNotNull { part ->
            val decoded = runCatching { URLDecoder.decode(part, "UTF-8") }.getOrDefault(part).trim()
            normalizeHash(decoded).takeIf { it.isNotEmpty() }
        }
    }

    /** Полная ссылка `https://vk.com/call/join/<id>` (и vk.ru) превращается в ID звонка. */
    private fun normalizeHash(value: String): String {
        val marker = "/call/join/"
        val idx = value.indexOf(marker, ignoreCase = true)
        if (idx < 0) return value
        val prefix = value.substring(0, idx).lowercase()
        if (prefix !in VK_CALL_PREFIXES) return value
        return value.substring(idx + marker.length).substringBefore('/').substringBefore('?').substringBefore('#')
    }

    private val VK_CALL_PREFIXES = setOf(
        "https://vk.com",
        "https://vk.ru",
        "http://vk.com",
        "http://vk.ru",
        "vk.com",
        "vk.ru",
    )

    private class QueryParams(raw: String) {
        private val decoded = mutableMapOf<String, String>()
        private val rawValues = mutableMapOf<String, String>()
        val keys: Set<String> get() = decoded.keys

        init {
            for (pair in raw.split('&')) {
                if (pair.isEmpty()) continue
                val idx = pair.indexOf('=')
                if (idx < 0) continue
                val key = decode(pair.substring(0, idx))
                rawValues[key] = pair.substring(idx + 1)
                decoded[key] = decode(pair.substring(idx + 1))
            }
        }

        operator fun get(key: String): String? = decoded[key]

        fun raw(key: String): String? = rawValues[key]

        fun containsKey(key: String): Boolean = decoded.containsKey(key)

        private fun decode(value: String): String =
            runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
    }

    private fun linkVersion(named: String?, isMcrf: Boolean, has26Keys: Boolean): String = when {
        !named.isNullOrEmpty() -> named
        isMcrf -> "2.1.9"
        has26Keys -> "2.6.0"
        else -> ""
    }

    private val LINK_26_KEYS = setOf("calls", "teams", "dion", "prov")

    private fun encrypt(plaintext: String): String {
        val iv = ByteArray(12).apply { java.security.SecureRandom().nextBytes(this) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, CIPHER_KEY, GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(12 + ciphertext.size)
        iv.copyInto(combined, 0)
        ciphertext.copyInto(combined, 12)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(combined)
    }

    private fun decrypt(payload: String): String? {
        val clean = payload.replace("\n", "").replace("\r", "").replace(" ", "").trim()
        val bytes = decodeStrict(pad(clean)) ?: return null
        if (bytes.size < 28) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, CIPHER_KEY, GCMParameterSpec(128, bytes, 0, 12))
            String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun decodeStrict(value: String): ByteArray? = runCatching {
        Base64.getUrlDecoder().decode(value)
    }.recoverCatching {
        Base64.getDecoder().decode(value)
    }.getOrNull()

    private fun pad(value: String): String {
        val remainder = value.length % 4
        return if (remainder == 0) value else value + "=".repeat(4 - remainder)
    }

    private fun isLoopbackHost(host: String): Boolean {
        val normalized = host.trim().removePrefix("[").removeSuffix("]").lowercase()
        return normalized == "0.0.0.0" || normalized == "::" || normalized == "::1" ||
            normalized == "localhost" || normalized.startsWith("127.")
    }

    private fun encode(value: String): String {
        val out = StringBuilder()
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val code = byte.toInt() and 0xFF
            val c = code.toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '_' || c == '.' || c == '~') {
                out.append(c)
            } else {
                out.append('%').append("%02X".format(code))
            }
        }
        return out.toString()
    }
}
