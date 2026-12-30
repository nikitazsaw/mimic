package app.mimic.vpn.core.csqtt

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
) {
    fun validationError(): String? {
        if (server.isBlank() || serverPort !in 1..65535) return "Проверьте адрес и порт сервера CSQTT"
        if (password.isBlank() || password.any { it == '|' || it == '\n' || it == '\r' }) {
            return "Проверьте пароль профиля CSQTT"
        }
        if (hashes.size > MAX_HASHES) return "Не больше 6 хешей VK"
        if (hashes.any { it.length < 16 || it.any { c -> c == ',' || c == '|' || c.isWhitespace() } }) {
            return "Хеш VK: минимум 16 символов без , | и пробелов"
        }
        if (version !in VERSIONS) return "Неизвестная версия CSQTT"
        if (turnTransport !in listOf("udp", "tcp", "tcp_tls")) return "Недопустимый транспорт TURN"
        if (srtpMode !in listOf("auto", "wrap", "dtls")) return "Недопустимый режим SRTP"
        if (dpiSplit !in DPI_SPLITS) return "Недопустимое дробление TCP/TLS"
        if (vkAccessToken.length > 4096) return "VK-токен слишком длинный"
        return null
    }

    companion object {
        const val DEFAULT_SERVER_PORT = 46000
        val DEFAULT_WORKERS = 10
        const val MAX_HASHES = 6
        const val MAX_WORKERS = 100
        val DPI_SPLITS = listOf("off", "light", "medium", "heavy")
        val VERSIONS = listOf("2.5.0", "2.5.3", "2.6.0", "2.1.9")

        fun fromJson(obj: JSONObject): CsqttConfig? {
            if (obj.optString("type") != "csqtt") return null
            val hashes = mutableListOf<String>()
            val array = obj.optJSONArray("hashes")
            if (array != null) {
                for (i in 0 until array.length()) {
                    array.optString(i).takeIf { it.isNotBlank() }?.let(hashes::add)
                }
            }
            return CsqttConfig(
                name = obj.optString("tag").ifEmpty { obj.optString("name") },
                server = obj.optString("server").trim(),
                serverPort = obj.optInt("server_port", DEFAULT_SERVER_PORT),
                password = obj.optString("password"),
                hashes = hashes.take(MAX_HASHES),
                vkAccessToken = obj.optString("vk_access_token"),
                turnTransport = obj.optString("turn_transport", "udp"),
                srtpMode = obj.optString("srtp_mode", "auto"),
                fingerprint = obj.optString("fingerprint", "firefox"),
                clientIds = obj.optString("client_ids", "8202606,6287487"),
                version = obj.optString("csqtt_version", "2.5.0"),
                dpiSplit = obj.optString("dpi_split", "off"),
                obfuscation = obj.optString("obfs", "unified"),
                workers = (if (obj.has("workers")) obj.optInt("workers") else DEFAULT_WORKERS)
                    .coerceIn(5, MAX_WORKERS),
            )
        }
    }
}
