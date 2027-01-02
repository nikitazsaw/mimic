package app.mimic.vpn.core.qwdtt

import org.json.JSONArray
import org.json.JSONObject

/**
 * Конфигурация профиля qWDTT. Повторяет parseFromJson референса (Qwdtt.kt):
 * режим туннеля WG/RAW, порты RAW/WG/локальный, пароль, хеши VK (до 6),
 * воркеры кратно 9, транспорт TURN (UDP/TCP), обфускация, капча.
 */
data class QwdttConfig(
    val name: String = "",
    val server: String = "",
    val serverPort: Int = DEFAULT_SERVER_PORT,
    val password: String = "",
    val hashes: List<String> = emptyList(),
    val mode: String = MODE_WG,
    val rawPort: Int = DEFAULT_RAW_PORT,
    val wgPort: Int = DEFAULT_WG_PORT,
    val localPort: Int = DEFAULT_LOCAL_PORT,
    val workers: Int = DEFAULT_WORKERS,
    val turnTcp: Boolean = DEFAULT_TURN_TCP,
    val obfuscation: String = DEFAULT_OBFS,
    val captchaMode: String = "auto",
    val deviceId: String = "",
    val directPort: Int = DEFAULT_DIRECT_PORT,
    val hashSource: String = HASH_SOURCE_MANUAL,
    /** TURN из VK Teams без аккаунта: ядро получает `vk_auth=teams`, хеши не нужны. */
    val teams: Boolean = false,
    /** DNS-резолверы Go-части ядра (Rawline: go_dns, по умолчанию yandex). */
    val goDns: String = DEFAULT_GO_DNS,
    /** Путь анонимной авторизации VK (Rawline: vk_anon_path, vkcalls или legacy). */
    val vkAnonPath: String = DEFAULT_VK_ANON_PATH,
    /** Ключ диагностики ядра: пусто или base64url 32 байта (Rawline: diag_key/dk). */
    val diagKey: String = "",
    /** Дополнительные IP TURN через запятую (Rawline: custom_turn_ips). */
    val customTurnIps: String = "",
    /** Профиль импортирован из простой ссылки wdtt://host:dtls:wg:local:pass (Rawline: wdttLink). */
    val legacy: Boolean = false,
) {
    val isLegacy: Boolean get() = mode == MODE_LEGACY || legacy

    /** Правила валидности из parseFromJson референса. */
    fun validationError(): String? {
        if (server.isBlank() || serverPort !in 1..65535) return QwdttErrorMessages.SERVER_REQUIRED
        if (password.isBlank() || password.toByteArray(Charsets.UTF_8).size > MAX_PASSWORD_BYTES ||
            password.any { it == '|' || it == '\n' || it == '\r' }
        ) return QwdttErrorMessages.PASSWORD_INVALID
        if (mode !in listOf(MODE_WG, MODE_RAW, MODE_LEGACY)) return QwdttErrorMessages.PROFILE_CORRUPT
        if (rawPort !in 1..65535 || wgPort !in 1..65535 || localPort !in 1..65535 ||
            directPort !in 1..65535
        ) {
            return QwdttErrorMessages.PROFILE_CORRUPT
        }
        if (hashSource !in listOf(HASH_SOURCE_MANUAL, HASH_SOURCE_AUTO)) return QwdttErrorMessages.PROFILE_CORRUPT
        if (hashes.size > MAX_HASHES) return QwdttErrorMessages.PROFILE_CORRUPT
        if (hashes.any { it.toByteArray(Charsets.UTF_8).size < MIN_HASH_BYTES }) {
            return QwdttErrorMessages.HASH_TOO_SHORT
        }
        if (workers !in 1..MAX_WORKERS || workers % 9 != 0) return QwdttErrorMessages.PROFILE_CORRUPT
        if (obfuscation !in OBFUSCATIONS) return QwdttErrorMessages.PROFILE_CORRUPT
        if (captchaMode !in CAPTCHA_MODES) return QwdttErrorMessages.PROFILE_CORRUPT
        if (vkAnonPath !in VK_ANON_PATHS) return QwdttErrorMessages.PROFILE_CORRUPT
        if (diagKey.isNotEmpty() && !isValidDiagKey(diagKey)) return QwdttErrorMessages.PROFILE_CORRUPT
        return null
    }

    /** Порт, который ядро использует как основной peer-порт (RAW или DTLS/WG). */
    val peerPort: Int get() = if (mode == MODE_RAW) rawPort else serverPort

    companion object {
        const val MODE_WG = "wg"
        const val MODE_RAW = "raw"
        const val MODE_LEGACY = "legacy"
        const val DEFAULT_SERVER_PORT = 56000
        const val DEFAULT_RAW_PORT = 56003
        const val DEFAULT_WG_PORT = 56001
        const val DEFAULT_LOCAL_PORT = 9000
        const val DEFAULT_DIRECT_PORT = 56002
        const val HASH_SOURCE_MANUAL = "manual"
        const val HASH_SOURCE_AUTO = "auto"
        const val DEFAULT_WORKERS = 9
        const val DEFAULT_TURN_TCP = true
        const val DEFAULT_OBFS = "audio"
        const val DEFAULT_GO_DNS = "yandex"
        const val DEFAULT_VK_ANON_PATH = "vkcalls"
        const val MAX_HASHES = 6
        const val MAX_WORKERS = MAX_HASHES * 27 // 162, как в референсе и в ядре (1..162)
        const val MIN_HASH_BYTES = 16
        const val MAX_PASSWORD_BYTES = 256
        val OBFUSCATIONS = listOf("audio", "video", "unified")
        val CAPTCHA_MODES = listOf("auto", "wv", "rjs")
        val VK_ANON_PATHS = listOf("vkcalls", "legacy")
        private val VK_CALL_PREFIXES = listOf(
            "https://vk.com/call/join/", "http://vk.com/call/join/",
            "https://m.vk.com/call/join/", "http://m.vk.com/call/join/",
            "https://vk.ru/call/join/", "http://vk.ru/call/join/",
            "https://m.vk.ru/call/join/", "http://m.vk.ru/call/join/",
            "m.vk.com/call/join/", "vk.com/call/join/", "m.vk.ru/call/join/", "vk.ru/call/join/",
        )

        /** VkCallHash.strip референса: ссылка на звонок или сам хеш → чистый хеш. */
        fun stripVkHash(input: String): String {
            var hash = input.trim()
            VK_CALL_PREFIXES.firstOrNull { hash.startsWith(it, ignoreCase = true) }
                ?.let { hash = hash.substring(it.length) }
            hash = hash.substringBefore('?').substringBefore('#')
            return hash.trimEnd('/')
        }

        /** Rawline: непустой diag_key — base64url без набивки ровно на 32 байта. */
        fun isValidDiagKey(value: String): Boolean {
            val clean = value.trimEnd('=')
            if (clean.isEmpty()) return false
            val padded = when (clean.length % 4) {
                0 -> clean
                2 -> "$clean=="
                3 -> "$clean="
                else -> return false
            }
            val decoded = runCatching { java.util.Base64.getUrlDecoder().decode(padded) }.getOrNull() ?: return false
            return decoded.size == 32
        }

        /** Как parseFromJson референса: rawtun → raw, vpn/socks/пусто → wg. */
        fun normalizeMode(value: String): String = when (value.trim().lowercase()) {
            "raw", "rawtun" -> MODE_RAW
            "", "wg", "vpn", "socks" -> MODE_WG
            else -> value.trim().lowercase()
        }

        fun fromJson(obj: JSONObject): QwdttConfig? {
            if (obj.optString("type") !in listOf("qwdtt", "wdtt")) return null
            val rawHashes: Any? = if (obj.has("hashes")) obj.opt("hashes") else obj.opt("vkHashes")
            val items = (rawHashes as? JSONArray)?.let { array ->
                (0 until array.length()).map { array.optString(it) }
            } ?: listOf(rawHashes?.toString().orEmpty())
            val hashes = items.flatMap { it.split(Regex("[,\\s]+")) }
                .map(::stripVkHash).filter { it.isNotBlank() }.distinct().take(MAX_HASHES)
            val hashSource = if (obj.optString("hash_source") == HASH_SOURCE_AUTO) HASH_SOURCE_AUTO else HASH_SOURCE_MANUAL
            val workersKey = when {
                obj.has("workers") -> "workers"
                obj.has("workersPerHash") -> "workersPerHash"
                else -> null
            }
            val requestedWorkers = workersKey?.let { obj.optInt(it, DEFAULT_WORKERS) } ?: DEFAULT_WORKERS
            val slots = if (hashSource == HASH_SOURCE_AUTO) MAX_HASHES else hashes.size.coerceIn(1, MAX_HASHES)
            val workers = requestedWorkers.coerceIn(9, slots * 27) / 9 * 9
            val turnTcp = when {
                obj.has("turn_transport") -> when (obj.optString("turn_transport").trim().lowercase()) {
                    "tcp", "tls" -> true
                    "udp" -> false
                    else -> return null
                }
                else -> obj.optBoolean("turn_tcp", DEFAULT_TURN_TCP)
            }
            val rawPort = listOf("raw_port", "rawPort", "raw").firstOrNull(obj::has)
                ?.let { obj.optInt(it, DEFAULT_RAW_PORT) } ?: DEFAULT_RAW_PORT
            return QwdttConfig(
                name = obj.optString("tag").ifEmpty { obj.optString("name") },
                server = obj.optString("server").trim(),
                serverPort = obj.optInt("server_port", DEFAULT_SERVER_PORT),
                password = obj.optString("password").ifEmpty { obj.optString("pass") },
                hashes = hashes,
                mode = normalizeMode(obj.optString("mode")),
                rawPort = rawPort,
                wgPort = obj.optInt("wg_port", DEFAULT_WG_PORT),
                localPort = obj.optInt("local_port", DEFAULT_LOCAL_PORT),
                workers = workers,
                turnTcp = turnTcp,
                obfuscation = obj.optString("obfs").ifEmpty { DEFAULT_OBFS },
                captchaMode = obj.optString("captcha_mode").ifEmpty { "auto" },
                deviceId = obj.optString("device_id"),
                directPort = listOf("direct_port", "directPort", "direct").firstOrNull(obj::has)
                    ?.let { obj.optInt(it, DEFAULT_DIRECT_PORT) } ?: DEFAULT_DIRECT_PORT,
                hashSource = hashSource,
                // В Mimic нет аккаунт-лаборатории и решателя капчи VK, поэтому источник по
                // умолчанию — VK Teams без аккаунта (vk_auth=teams); явные teams=false или
                // turn_source=vk/max возвращают ручные хеши.
                teams = when {
                    obj.has("teams") -> obj.optBoolean("teams")
                    obj.optString("turn_source").isNotEmpty() -> obj.optString("turn_source") == "teams"
                    obj.optString("vk_auth") == "teams" -> true
                    else -> true
                },
                goDns = obj.optString("go_dns").ifEmpty { DEFAULT_GO_DNS },
                vkAnonPath = obj.optString("vk_anon_path").ifEmpty { DEFAULT_VK_ANON_PATH },
                diagKey = obj.optString("diag_key")
                    .ifEmpty { obj.optString("diagKey").ifEmpty { obj.optString("dk") } }.trim(),
                customTurnIps = obj.optString("custom_turn_ips").trim(),
                legacy = obj.optBoolean("legacy"),
            )
        }
    }
}
