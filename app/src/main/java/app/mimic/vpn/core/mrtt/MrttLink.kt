package app.mimic.vpn.core.mrtt

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Ссылки `mrtt://` (MRTT 1.3): AES-256-GCM с ключом `mrtt-chiper-key`,
 * nonce = первые 12 байт HMAC-SHA256 от открытого текста, payload в
 * url-safe base64 без набивки. Повторяет LegacyMrttLink импорта
 * приложения-референса; старые хеши/токены/комнаты не читаются.
 */
object MrttLink {
    const val SCHEME = "mrtt://"
    const val MAX_PAYLOAD_LENGTH = 1 shl 16
    private const val MAX_NAME_LENGTH = 100
    private const val MAX_BINDING_LENGTH = 8192
    private const val MIN_CIPHERTEXT_BYTES = 28
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private val KEYS = listOf(
        "v", "name", "host", "peer", "password", "client", "workers", "dk", "sa",
        "binding", "hashes", "transport",
    )
    private val DNS_DOMAIN = Regex("^([a-z0-9]([a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,63}$")
    private val GRANT = Regex("^[A-Za-z0-9_-]{43}$")
    private val DNS_KEY = Regex("^[A-Za-z0-9+/=_-]{16,128}$")

    /** Импорт ссылки в JSON профиля (`type: "mrtt"`); null, если это не ссылка MRTT. */
    fun importLink(raw: String): MrttProfileFields? {
        val text = raw.trim()
        if (!text.startsWith(SCHEME, ignoreCase = true) || text.length > MAX_PAYLOAD_LENGTH) return null
        val plain = decrypt(text.substring(SCHEME.length)) ?: return null
        if (plain.contains("://") || (!plain.contains("host=") && !plain.contains("connect?"))) return null
        val values = query(if (plain.startsWith("connect?", ignoreCase = true)) plain.substring(8) else plain) ?: return null

        fun value(name: String): String = values[name]?.let(::urlDecode).orEmpty()
        val version = value("v")
        if (version != "2" && version != "3") return null
        val host = value("host").removeSurrounding("[", "]")
        val port = value("peer").toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        if (host.isEmpty() || host in listOf("0.0.0.0", "::", "::1") || host.startsWith("127.") ||
            host.equals("localhost", true) || host.any { it.isWhitespace() || it in "/@?#" }
        ) return null
        val secret = value("password")
        if (secret.isBlank() ||
            secret.toByteArray(Charsets.UTF_8).size > MAX_PASSWORD_BYTES ||
            secret.any { it == '|' || it.isISOControl() }
        ) return null

        val access = value("sa").take(MAX_SERVER_ACCESS_LENGTH)
        val accessJson = parseObject(access)
        // «prov":"teams"» — расширение референса: профиль работает через VK Teams;
        // в серверном доступе имя провайдера не сохраняется.
        val teams = accessJson?.optString("prov") == "teams"
        if (teams && accessJson != null) accessJson.remove("prov")
        val fields = MrttProfileFields(
            name = value("name").trim().take(MAX_NAME_LENGTH).ifEmpty { "MRTT $host" },
            server = host,
            serverPort = port,
            password = value("password"),
            serverAccess = if (accessJson != null && accessJson.length() > 0) accessJson.toString() else "",
        )
        if (version == "3") {
            val bindingText = value("binding").take(MAX_BINDING_LENGTH)
            val parsed = parseObject(bindingText) ?: return null
            val selected = if (parsed.has("bindings")) parsed.optString("selected") else parsed.optString("provider")
            val active = bindingGrants(parsed)
                .lastOrNull { it.optString("provider") == selected }
                ?.let { validGrant(it, displayAddress(host, port)) } ?: false
            if (secret.isBlank() || !active) return null
            fields.binding = bindingText
            if (parsed.has("server_selected")) fields.useServer = parsed.optBoolean("server_selected")
            fields.provider = selected
        } else {
            if (accessJson?.has("server_selected") == true) fields.useServer = accessJson.optBoolean("server_selected")
            fields.provider = when (val provider = accessJson?.optString("prov").orEmpty()) {
                "vk", "max" -> provider
                else -> if ("max" in values || value("transport") == "max") "max" else "vk"
            }
        }
        if (teams) fields.provider = "teams"
        if ("workers" in values) {
            fields.workers = (value("workers").toIntOrNull() ?: MrttConfig.DEFAULT_WORKERS)
                .coerceIn(1, MrttConfig.MAX_WORKERS)
        }
        value("client").toIntOrNull()?.takeIf { it in 1..65535 }?.let { fields.clientPort = it }
        fields.diagKey = value("dk").take(MAX_DIAG_KEY_LENGTH)
        return fields
    }

    fun isLink(raw: String): Boolean = importLink(raw) != null

    private val key by lazy {
        SecretKeySpec(MessageDigest.getInstance("SHA-256").digest("mrtt-chiper-key".toByteArray()), "AES")
    }

    /** Nonce (HMAC текста) || AES-256-GCM шифртекст || тег, url-safe base64 без набивки. */
    fun encrypt(plain: String): String {
        val bytes = plain.toByteArray(Charsets.UTF_8)
        val nonce = Mac.getInstance("HmacSHA256").apply { init(key) }.doFinal(bytes).copyOf(NONCE_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce)) }
        val sealed = nonce + cipher.doFinal(bytes)
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(sealed)
    }

    fun decrypt(payload: String): String? {
        val clean = payload.replace("\n", "").replace("\r", "").replace(" ", "").trim()
        val bytes = decodeBase64(clean.trimEnd('='), urlSafe = true)
            ?: decodeBase64(clean, urlSafe = false)
            ?: return null
        if (bytes.size < MIN_CIPHERTEXT_BYTES) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, NONCE_BYTES))
            String(cipher.doFinal(bytes, NONCE_BYTES, bytes.size - NONCE_BYTES), Charsets.UTF_8)
        }.getOrNull()
    }

    /** Разбор query по правилам parseRawQuery референса: повтор ключа запрещён. */
    internal fun query(raw: String): Map<String, String>? {
        val text = raw.replace("&amp;", "&")
        val result = linkedMapOf<String, String>()
        for (part in text.split(Regex("[&;]"))) {
            val at = part.indexOf('=')
            if (at <= 0) continue
            val name = urlDecode(part.substring(0, at))
            if (name == null) continue
            if (name in result) return null
            result[name] = part.substring(at + 1)
        }
        if (listOf("v", "host", "peer").all { it in result }) return result
        // Склеенные параметры старых панелей: ключи ищутся по списку KEYS.
        val found = linkedMapOf<String, String>()
        val matches = Regex("(${KEYS.joinToString("|")})=", RegexOption.IGNORE_CASE).findAll(text).toList()
        for ((index, match) in matches.withIndex()) {
            val name = match.groupValues[1].lowercase()
            if (name in found) return null
            val end = matches.getOrNull(index + 1)?.range?.first ?: text.length
            found[name] = text.substring(match.range.last + 1, end)
        }
        return if (listOf("v", "host", "peer").all { it in found }) found else null
    }

    /** TurnBindingConfig.parse референса: grant валиден только со всеми полями. */
    internal fun validGrant(binding: JSONObject, peer: String): Boolean {
        val url = runCatching { URI(binding.optString("url")) }.getOrNull() ?: return false
        val pin = binding.optString("pin")
        val dns = binding.optString("dns")
        val workers = if (binding.has("workers")) binding.optInt("workers") else 20
        return binding.optString("provider") in listOf("vk", "max") &&
            binding.optString("peer") == peer &&
            url.scheme == "https" && !url.host.isNullOrEmpty() &&
            url.rawUserInfo == null && url.path == "/api/turn-binding" &&
            url.rawQuery == null && url.rawFragment == null &&
            GRANT.matches(binding.optString("grant")) &&
            (pin.isEmpty() || (pin.startsWith("sha256/") && decodeBase64(pin.substring(7), urlSafe = false)?.size == 32)) &&
            (dns.isEmpty() || (dns.length <= 120 && DNS_DOMAIN.matches(dns) && DNS_KEY.matches(binding.optString("dk")))) &&
            workers in 1..MrttConfig.MAX_WORKERS
    }

    internal fun bindingGrants(binding: JSONObject): List<JSONObject> {
        val array = binding.optJSONArray("bindings") ?: return listOf(binding)
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    fun displayAddress(host: String, port: Int): String =
        if (host.contains(':')) "[$host]:$port" else "$host:$port"

    private fun decodeBase64(text: String, urlSafe: Boolean): ByteArray? = runCatching {
        val decoder = if (urlSafe) java.util.Base64.getUrlDecoder() else java.util.Base64.getDecoder()
        decoder.decode(text)
    }.getOrNull()

    private fun urlDecode(value: String): String? =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull()

    internal fun parseObject(text: String): JSONObject? {
        if (text.isEmpty() || text.length > MAX_BINDING_LENGTH) return null
        return runCatching { JSONObject(text) }.getOrNull()
    }

    internal const val MAX_PASSWORD_BYTES = 256
    internal const val MAX_SERVER_ACCESS_LENGTH = 2048
    internal const val MAX_DIAG_KEY_LENGTH = 512

    /** Разобранная ссылка `mrtt://` перед превращением в [MrttConfig]. */
    class MrttProfileFields(
        val name: String,
        val server: String,
        val serverPort: Int,
        val password: String,
        val serverAccess: String,
    ) {
        var binding: String = ""
        var useServer: Boolean = true
        var provider: String = "vk"
        var workers: Int = MrttConfig.DEFAULT_WORKERS
        var clientPort: Int = DEFAULT_CLIENT_PORT
        var diagKey: String = ""
    }

    internal const val DEFAULT_CLIENT_PORT = 9000
}
