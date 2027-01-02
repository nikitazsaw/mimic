package app.mimic.vpn.core.csqtt

import app.mimic.vpn.core.qwdtt.QwdttConfig
import org.json.JSONObject

/** Профиль CSQTT: валидация полей по parseFromJson референса (Csqtt.kt). */
data class CsqttConfig(
    val name: String = "",
    val server: String = "",
    val serverPort: Int = DEFAULT_SERVER_PORT,
    val password: String = "",
    val hashes: List<String> = emptyList(),
    val vkAccessToken: String = "",
    val turnTransport: String = "udp",
    val srtpMode: String = "auto",
    val fingerprint: String = "firefox",
    val clientIds: String = "8202606,6287487",
    val version: String = "2.5.0",
    val dpiSplit: String = "off",
    val obfuscation: String = "unified",
    val workers: Int = DEFAULT_WORKERS,
    val hashSource: String = HASH_SOURCE_MANUAL,
    val vkAnonPath: String = "vkcalls",
    val captchaMode: String = "auto",
    /** TURN из VK Teams без аккаунта: ядро получает turn_account, хеши из ссылки не нужны. */
    val teams: Boolean = false,
    /** Rawline: turn_tcp (для CSQTT по умолчанию false; turn_transport задаёт транспорт отдельно). */
    val turnTcp: Boolean = false,
    /** Rawline: direct_port из Qwdtt.exportToJson (по умолчанию 56002, ядром не читается). */
    val directPort: Int = DEFAULT_DIRECT_PORT,
    /** Rawline: diag_key/dk — пусто или base64url 32 байта. */
    val diagKey: String = "",
    /** Rawline: custom_turn_ips профиля (без trim, как в Csqtt.parseFromJson). */
    val customTurnIps: String = "",
    /** Rawline: device_id профиля (пусто — берётся device_id установки). */
    val deviceId: String = "",
) {
    fun validationError(): String? {
        if (server.isBlank() || serverPort !in 1..65535) return "Проверьте адрес и порт сервера CSQTT"
        if (password.isBlank() || password.any { it == '|' || it == '\n' || it == '\r' }) {
            return "Проверьте пароль профиля CSQTT"
        }
        if (version !in VERSIONS) return "Неизвестная версия CSQTT"
        if (turnTransport !in TURN_TRANSPORTS) return "Недопустимый транспорт TURN"
        if (srtpMode !in SRTP_MODES) return "Недопустимый режим SRTP"
        if (dpiSplit !in DPI_SPLITS) return "Недопустимое дробление TCP/TLS"
        if (obfuscation !in OBFUSCATIONS) return "Недопустимая обфускация CSQTT"
        if (captchaMode !in CAPTCHA_MODES) return "Недопустимый режим капчи CSQTT"
        if (hashSource !in HASH_SOURCES) return "Недопустимый источник хешей CSQTT"
        if (vkAnonPath !in VK_ANON_PATHS) return "Недопустимый путь авторизации VK"
        if (directPort !in 1..65535) return "Проверьте данные профиля CSQTT"
        if (diagKey.isNotEmpty() && !QwdttConfig.isValidDiagKey(diagKey)) return "Проверьте данные профиля CSQTT"
        if (deviceId.any { it == '|' || it == '\n' || it == '\r' }) return "Проверьте данные профиля CSQTT"
        if (!teams) {
            if (vkAccessToken.length > MAX_TOKEN_LENGTH || vkAccessToken.any { it.isWhitespace() }) {
                return "Проверьте VK-токен профиля CSQTT"
            }
            if (hashes.size > MAX_HASHES) return "Не больше 6 хешей VK"
            if (hashes.any { it.length < MIN_HASH_LENGTH || it.any { c -> c == ',' || c == '|' || c.isWhitespace() } }) {
                return "Хеш VK: минимум 16 символов без , | и пробелов"
            }
            if (hashSource == HASH_SOURCE_AUTO_JS) {
                if (vkAccessToken.isBlank()) return "Проверьте VK-токен профиля CSQTT"
            } else if (hashes.isEmpty()) {
                return "Добавьте хеши VK в профиль или выберите VK Teams"
            }
        }
        return null
    }

    companion object {
        const val DEFAULT_SERVER_PORT = 46000
        const val DEFAULT_DIRECT_PORT = 56002
        val DEFAULT_WORKERS = 10
        const val MAX_HASHES = 6
        const val MIN_HASH_LENGTH = 16
        const val MAX_TOKEN_LENGTH = 4096
        const val MAX_WORKERS = 100
        const val HASH_SOURCE_MANUAL = "manual"
        const val HASH_SOURCE_AUTO = "auto"
        const val HASH_SOURCE_AUTO_JS = "auto_js"
        val HASH_SOURCES = listOf(HASH_SOURCE_MANUAL, HASH_SOURCE_AUTO, HASH_SOURCE_AUTO_JS)
        val VK_ANON_PATHS = listOf("vkcalls", "legacy", "auto_js")
        val TURN_TRANSPORTS = listOf("udp", "tcp", "tcp_tls")
        val SRTP_MODES = listOf("auto", "wrap", "dtls")
        val DPI_SPLITS = listOf("off", "light", "medium", "heavy")
        val OBFUSCATIONS = listOf("audio", "video", "unified")
        val CAPTCHA_MODES = listOf("auto", "wv", "rjs")
        val VERSIONS = listOf("2.5.0", "2.5.3", "2.6.0", "2.1.9")

        /** Политика воркеров 2.5.0: 5, затем кратно 10 до 100. */
        fun normalizeWorkers(value: Int): Int {
            if (value <= 5) return 5
            return maxOf(5, value.coerceIn(5, MAX_WORKERS) / 10 * 10)
        }

        fun fromJson(obj: JSONObject): CsqttConfig? {
            if (obj.optString("type") != "csqtt") return null
            val hashes = mutableListOf<String>()
            val array = obj.optJSONArray("hashes")
            if (array != null) {
                for (i in 0 until array.length()) {
                    QwdttConfig.stripVkHash(array.optString(i)).takeIf { it.isNotBlank() }?.let(hashes::add)
                }
            }
            val rawVkAnonPath = obj.optString("vk_anon_path").ifEmpty { "vkcalls" }
            val rawHashSource = obj.optString("hash_source").takeIf { it in HASH_SOURCES } ?: HASH_SOURCE_MANUAL
            val autoJs = rawHashSource == HASH_SOURCE_AUTO_JS ||
                (!obj.has("hash_source") && rawVkAnonPath == HASH_SOURCE_AUTO_JS)
            val hashSource = if (autoJs) HASH_SOURCE_AUTO_JS else rawHashSource
            val vkAnonPath = when {
                autoJs -> HASH_SOURCE_AUTO_JS
                rawVkAnonPath == HASH_SOURCE_AUTO_JS -> "vkcalls"
                else -> rawVkAnonPath
            }
            val rawTurnTransport = obj.optString("turn_transport").ifEmpty {
                if (obj.has("turn_tcp") && obj.optBoolean("turn_tcp")) "tcp" else "udp"
            }
            val turnTransport = when (rawTurnTransport.lowercase()) {
                "tcp", "tcp-tls", "tcp/tls" -> "tcp_tls"
                else -> rawTurnTransport.lowercase()
            }
            val srtpMode = when (val value = obj.optString("srtp_mode").lowercase()) {
                "wrap-srtp", "wrap_srtp", "legacy" -> "wrap"
                "dtls-srtp", "dtls_srtp" -> "dtls"
                "" -> "auto"
                else -> value
            }
            return CsqttConfig(
                name = obj.optString("tag").ifEmpty { obj.optString("name") },
                server = obj.optString("server").trim(),
                serverPort = obj.optInt("server_port", DEFAULT_SERVER_PORT),
                password = obj.optString("password"),
                hashes = hashes.take(MAX_HASHES),
                vkAccessToken = obj.optString("vk_access_token"),
                turnTransport = turnTransport,
                srtpMode = srtpMode,
                fingerprint = obj.optString("fingerprint").ifEmpty { "firefox" },
                clientIds = obj.optString("client_ids").ifEmpty { "8202606,6287487" },
                version = obj.optString("csqtt_version").ifEmpty { "2.5.0" },
                dpiSplit = obj.optString("dpi_split").ifEmpty { "off" },
                obfuscation = obj.optString("obfs").ifEmpty { "unified" },
                workers = normalizeWorkers(if (obj.has("workers")) obj.optInt("workers") else DEFAULT_WORKERS),
                hashSource = hashSource,
                vkAnonPath = vkAnonPath,
                captchaMode = obj.optString("captcha_mode").ifEmpty { "auto" },
                // В Mimic нет аккаунт-лаборатории и решателя капчи VK, поэтому источник по
                // умолчанию — VK Teams без аккаунта (turn_account); явные teams=false или
                // turn_source=vk/max возвращают ручные хеши.
                teams = when {
                    obj.has("teams") -> obj.optBoolean("teams")
                    obj.optString("turn_source").isNotEmpty() -> obj.optString("turn_source") == "teams"
                    obj.optString("vk_auth") == "teams" -> true
                    else -> true
                },
                turnTcp = obj.optBoolean("turn_tcp", false),
                directPort = listOf("direct_port", "directPort", "direct").firstOrNull(obj::has)
                    ?.let { obj.optInt(it, DEFAULT_DIRECT_PORT) } ?: DEFAULT_DIRECT_PORT,
                diagKey = obj.optString("diag_key")
                    .ifEmpty { obj.optString("diagKey").ifEmpty { obj.optString("dk") } }.trim(),
                customTurnIps = obj.optString("custom_turn_ips"),
                deviceId = obj.optString("device_id"),
            )
        }
    }
}
