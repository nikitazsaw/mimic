package app.mimic.vpn.core.csqtt

import org.json.JSONObject
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.security.MessageDigest

/**
 * Ссылки `csqtt://`: шифрованный base64url-контейнер с приглашением
 * `csqtt://connect?v=2&host=…&peer=…&password=…` внутри. Ключ AES-GCM —
 * SHA-256 от строки `csqtt-chiper-key` (формат легаси-приложения CSQTT).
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
        val candidate = if (isOpenInvitation(payload)) {
            trimmed
        } else {
            val decoded = decrypt(payload) ?: return null
            if (!decoded.contains("host=") && !decoded.contains("connect?")) return null
            when {
                decoded.startsWith("csqtt://connect?", ignoreCase = true) -> decoded
                decoded.startsWith("connect?", ignoreCase = true) -> "csqtt://$decoded"
                decoded.startsWith("csqtt://", ignoreCase = true) -> "csqtt://connect?" + decoded.substring(SCHEME.length)
                else -> "csqtt://connect?$decoded"
            }
        }
        val uri = runCatching { java.net.URI(candidate) }.getOrNull() ?: return null
        if (uri.rawUserInfo != null || uri.port != -1 || !uri.rawQuery.isNullOrBlank() == false) return null
        val params = parseQuery(uri.rawQuery ?: return null)
        if (params["v"] != "2") return null
        val host = params["host"]?.trim().orEmpty()
        if (host.isEmpty() || host == "0.0.0.0" || host == "127.0.0.1" ||
            host.equals("localhost", ignoreCase = true) || host == "::1"
        ) {
            return null
        }
        val port = params["peer"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val password = params["password"].orEmpty().trim()
        if (host.any(Char::isWhitespace) || password.any(Char::isWhitespace)) return null

        val version = linkVersion(params["csqtt_version"], params.containsKey("mcrf_generation"), params.keys.any { it in LINK_26_KEYS })
        val hashes = params["hashes"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val obj = JSONObject()
            .put("type", "csqtt")
            .put("tag", params["name"].orEmpty())
            .put("server", host)
            .put("server_port", port)
            .put("password", password)
            .put("hashes", org.json.JSONArray().apply { hashes.forEach { put(it) } })
            .put("vk_access_token", params["vk_access_token"].orEmpty())
            .put("hash_source", if (params["vk_access_token"].orEmpty().isNotEmpty()) "auto_js" else "manual")
            .put("vk_anon_path", if (params["vk_access_token"].orEmpty().isNotEmpty()) "auto_js" else "vkcalls")
            .put("csqtt_version", version)
        return Fields(
            name = params["name"].orEmpty(),
            server = host,
            serverPort = port,
            password = password,
            hashes = hashes,
            vkAccessToken = params["vk_access_token"].orEmpty(),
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
        val query = StringBuilder("v=2")
        query.append("&host=").append(encode(server))
        query.append("&peer=").append(serverPort)
        query.append("&password=").append(encode(password))
        if (hashes.isNotEmpty()) query.append("&hashes=").append(encode(hashes.joinToString(",")))
        if (vkAccessToken.isNotEmpty()) query.append("&vk_access_token=").append(encode(vkAccessToken))
        if (name.isNotEmpty()) query.append("&name=").append(encode(name))
        if (version.isNotEmpty()) query.append("&csqtt_version=").append(encode(version))
        val plain = "csqtt://connect?$query"
        return SCHEME + encrypt(plain)
    }

    /** Открытая (незашифрованная) ссылка-приглашение: `csqtt://connect?v=2&…`. */
    private fun isOpenInvitation(payload: String): Boolean =
        payload.startsWith("connect?", ignoreCase = true) &&
            payload.contains("v=2") && payload.contains("host=")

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

    private fun parseQuery(raw: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (pair in raw.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            if (idx < 0) continue
            val key = pair.substring(0, idx)
            val value = runCatching { java.net.URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrNull() ?: continue
            map[key] = value
        }
        return map
    }

    private fun encode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")
}
