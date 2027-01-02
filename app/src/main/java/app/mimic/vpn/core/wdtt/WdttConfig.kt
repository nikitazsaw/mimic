package app.mimic.vpn.core.wdtt

import app.mimic.vpn.core.transport.Hosts
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Конфигурация профиля WDTT Plus (TARVIS). Поля повторяют WdttPlus.kt
 * референса: режим WG/RAW, порты WG/локальный, транспорт TURN (UDP/TCP),
 * внешний SNI, отпечаток TLS, клиентские id, резерв MASQUE, воркеры 9–108.
 */
data class WdttConfig(
    val name: String = "",
    val server: String = "",
    val serverPort: Int = DEFAULT_SERVER_PORT,
    val password: String = "",
    val hashes: List<String> = emptyList(),
    val captchaMode: String = "auto",
    val wgPort: Int = DEFAULT_WG_PORT,
    val localPort: Int = DEFAULT_LOCAL_PORT,
    val workers: Int = DEFAULT_WORKERS,
    val maxWorkers: Int = 0,
    val tcpOnly: Boolean = false,
    val turnSni: String = DEFAULT_TURN_SNI,
    val rtMasque: Boolean = false,
    val rtMasqueServerBootstrap: Boolean = false,
    val fingerprint: String = "firefox",
    val clientIds: String = "6287487,8202606",
    val vkCallsPreflight: Boolean = true,
    val teams: Boolean = false,
    val deviceId: String = "",
    // Bridge ports (runtime, not stored in the profile).
    val socksPort: Int = 0,
    val udpPort: Int = 0,
    val socksUser: String = "",
    val socksPassword: String = "",
    /** Rawline: hash_source (manual/auto); auto допускает пустые hashes. */
    val hashSource: String = HASH_SOURCE_MANUAL,
) {
    val peerAddress: String get() = Hosts.displayAddress(server, serverPort)

    /** Воркеры группами по 9, до 108 или собственного предела профиля (референс normalizeTunnelWorkerCount). */
    val normalizedWorkers: Int
        get() = normalizeWorkers(workers, maxWorkers)

    fun validationError(): String? {
        if (server.isBlank() || serverPort !in 1..65535) return WdttErrorMessages.SERVER_REQUIRED
        if (password.isBlank() || password.any { it == '\n' || it == '\r' }) {
            return WdttErrorMessages.PASSWORD_INVALID
        }
        if (!teams && hashes.isEmpty() && hashSource != HASH_SOURCE_AUTO) return WdttErrorMessages.HASHES_REQUIRED
        if (hashSource !in HASH_SOURCES) return WdttErrorMessages.PROFILE_CORRUPT
        if (hashes.size > MAX_HASHES) return WdttErrorMessages.PROFILE_CORRUPT
        if (deviceId.any { it == '\n' || it == '\r' || it == '|' }) return WdttErrorMessages.PROFILE_CORRUPT
        if (workers !in 9..108) return WdttErrorMessages.PROFILE_CORRUPT
        if (captchaMode !in CAPTCHA_MODES) return WdttErrorMessages.PROFILE_CORRUPT
        if (turnSni.isNotEmpty() && normalizeTurnSni(turnSni) == null) return WdttErrorMessages.PROFILE_CORRUPT
        if (fingerprint !in FINGERPRINTS) return WdttErrorMessages.PROFILE_CORRUPT
        if (!clientIds.matches(CLIENT_IDS)) return WdttErrorMessages.PROFILE_CORRUPT
        return null
    }

    companion object {
        const val DEFAULT_SERVER_PORT = 56000
        const val DEFAULT_WG_PORT = 56001
        const val DEFAULT_LOCAL_PORT = 9000
        const val DEFAULT_WORKERS = 18
        const val DEFAULT_TURN_SNI = "ya.ru"
        const val MAX_HASHES = 4
        const val HASH_SOURCE_MANUAL = "manual"
        const val HASH_SOURCE_AUTO = "auto"
        val HASH_SOURCES = listOf(HASH_SOURCE_MANUAL, HASH_SOURCE_AUTO)
        private val CAPTCHA_MODES = listOf("auto", "wv", "rjs")
        private val FINGERPRINTS = listOf("firefox", "chrome", "safari", "ios", "android", "random")
        private val CLIENT_IDS = Regex("[0-9]+(?:,[0-9]+){0,15}")
        private val HASH_PREFIXES = listOf(
            "https://vk.com/call/join/", "http://vk.com/call/join/",
            "https://m.vk.com/call/join/", "http://m.vk.com/call/join/",
            "https://vk.ru/call/join/", "http://vk.ru/call/join/",
            "https://m.vk.ru/call/join/", "http://m.vk.ru/call/join/",
            "m.vk.com/call/join/", "vk.com/call/join/", "m.vk.ru/call/join/", "vk.ru/call/join/",
        )

        /** VkCallHash.strip референса: ссылка на звонок или сам хеш → чистый хеш. */
        fun stripHash(input: String): String {
            var hash = input.trim()
            HASH_PREFIXES.firstOrNull { hash.startsWith(it, ignoreCase = true) }?.let { hash = hash.substring(it.length) }
            hash = hash.substringBefore('?').substringBefore('#')
            return hash.trimEnd('/')
        }

        /** normalizeTurnSni референса: пусто выключает SNI, иначе строгий hostname. */
        fun normalizeTurnSni(value: String): String? {
            val host = value.trim().lowercase()
            if (host.isEmpty()) return ""
            if (host.length > 253 || host.startsWith('.') || host.endsWith('.') || host.contains("..")) return null
            val labels = host.split('.')
            if (labels.size < 2 || labels.all { it.toIntOrNull() != null }) return null
            return host.takeIf {
                labels.all { label ->
                    label.length in 1..63 && !label.startsWith('-') && !label.endsWith('-') &&
                        label.all { c -> c in 'a'..'z' || c in '0'..'9' || c == '-' }
                }
            }
        }

        /** normalizeTunnelWorkerCount of WDTT Plus: groups of 9, up to 108 or the profile's own limit. */
        fun normalizeWorkers(requested: Int, profileMaxWorkers: Int): Int {
            val configured = profileMaxWorkers / 9 * 9
            val maximum = configured.takeIf { it >= 9 }?.coerceAtMost(108) ?: 108
            val rounded = (requested.coerceIn(9, 108) + 4) / 9 * 9
            return rounded.coerceIn(9, maximum)
        }

        fun fromJson(obj: JSONObject): WdttConfig? {
            if (obj.optString("type") !in listOf("wdttplus", "wdtt")) return null
            val rawHashes: Any? = if (obj.has("hashes")) obj.opt("hashes") else obj.opt("vkHashes")
            val items = (rawHashes as? JSONArray)?.let { array ->
                (0 until array.length()).map { array.optString(it) }
            } ?: listOf(rawHashes?.toString().orEmpty())
            val hashes = items.flatMap { it.split(Regex("[,\\s]+")) }
                .map(::stripHash).filter { it.isNotBlank() }.distinct().take(MAX_HASHES)
            val maxWorkers = if (obj.has("max_workers")) obj.optInt("max_workers", 0) else 0
            val requestedWorkers = obj.optInt("workers", DEFAULT_WORKERS)
            return WdttConfig(
                name = obj.optString("tag").ifEmpty { obj.optString("name") },
                server = obj.optString("server").trim(),
                serverPort = obj.optInt("server_port", DEFAULT_SERVER_PORT),
                password = obj.optString("password").ifEmpty { obj.optString("pass") },
                hashes = hashes,
                captchaMode = obj.optString("captcha_mode").ifEmpty { "auto" },
                wgPort = obj.optInt("wg_port", DEFAULT_WG_PORT),
                localPort = obj.optInt("local_port", DEFAULT_LOCAL_PORT),
                workers = normalizeWorkers(requestedWorkers, maxWorkers),
                maxWorkers = maxWorkers,
                tcpOnly = obj.optBoolean("tcp_only", obj.optBoolean("tcpOnly", false)),
                turnSni = normalizeTurnSni(obj.optString("turn_sni", DEFAULT_TURN_SNI)) ?: return null,
                rtMasque = obj.optBoolean("rt_masque"),
                rtMasqueServerBootstrap = obj.optBoolean("rt_masque_server_bootstrap"),
                fingerprint = obj.optString("fingerprint").ifBlank { "firefox" },
                clientIds = obj.optString("client_ids").ifBlank { "6287487,8202606" },
                vkCallsPreflight = obj.optBoolean("vkcalls_preflight", true),
                // В Mimic нет аккаунт-лаборатории и решателя капчи VK, поэтому источник по
                // умолчанию — VK Teams без аккаунта (vk_auth=teams); явные teams=false или
                // turn_source=vk/max возвращают ручные хеши.
                teams = when {
                    obj.has("teams") -> obj.optBoolean("teams")
                    obj.optString("turn_source").isNotEmpty() -> obj.optString("turn_source") == "teams"
                    obj.optString("vk_auth") == "teams" -> true
                    else -> true
                },
                deviceId = obj.optString("device_id").trim().ifEmpty { UUID.randomUUID().toString() },
                hashSource = if (obj.optString("hash_source") == HASH_SOURCE_AUTO) HASH_SOURCE_AUTO else HASH_SOURCE_MANUAL,
            )
        }
    }
}
