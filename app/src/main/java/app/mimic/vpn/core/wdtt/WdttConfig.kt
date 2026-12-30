package app.mimic.vpn.core.wdtt

import org.json.JSONObject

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
    val tcpOnly: Boolean = false,
    val turnSni: String = DEFAULT_TURN_SNI,
    val rtMasque: Boolean = false,
    val rtMasqueServerBootstrap: Boolean = false,
    val fingerprint: String = "firefox",
    val clientIds: String = "6287487,8202606",
    val vkCallsPreflight: Boolean = true,
    val teams: Boolean = false,
    // Bridge ports (runtime, not stored in the profile).
    val socksPort: Int = 0,
    val udpPort: Int = 0,
    val socksUser: String = "",
    val socksPassword: String = "",
) {
    val peerAddress: String get() = "$server:$serverPort"

    /** Воркеры группами по 9, до 108 или собственного предела профиля (референс normalizeTunnelWorkerCount). */
    val normalizedWorkers: Int
        get() {
            val rounded = (workers.coerceIn(9, 108) + 4) / 9 * 9
            return rounded.coerceIn(9, 108)
        }

    fun validationError(): String? {
        if (server.isBlank() || serverPort !in 1..65535) return WdttErrorMessages.SERVER_REQUIRED
        if (password.isBlank() || password.any { it == '\n' || it == '\r' }) {
            return WdttErrorMessages.PASSWORD_INVALID
        }
        if (hashes.size > MAX_HASHES) return WdttErrorMessages.PROFILE_CORRUPT
        if (workers !in 9..108) return WdttErrorMessages.PROFILE_CORRUPT
        if (turnSni.length > 253) return WdttErrorMessages.PROFILE_CORRUPT
        if (fingerprint.isBlank()) return WdttErrorMessages.PROFILE_CORRUPT
        return null
    }

    companion object {
        const val DEFAULT_SERVER_PORT = 56000
        const val DEFAULT_WG_PORT = 56001
        const val DEFAULT_LOCAL_PORT = 9000
        const val DEFAULT_WORKERS = 18
        const val DEFAULT_TURN_SNI = "ya.ru"
        const val MAX_HASHES = 4

        fun fromJson(obj: JSONObject): WdttConfig? {
            if (obj.optString("type") !in listOf("wdttplus", "wdtt")) return null
            val hashes = mutableListOf<String>()
            val array = obj.optJSONArray("hashes")
            if (array != null) {
                for (i in 0 until array.length()) {
                    array.optString(i).takeIf { it.isNotBlank() }?.let(hashes::add)
                }
            } else {
                // Ссылки wdtt:// несут хеши строкой через запятую.
                obj.optString("hashes").split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach(hashes::add)
            }
            return WdttConfig(
                name = obj.optString("tag").ifEmpty { obj.optString("name") },
                server = obj.optString("server").trim(),
                serverPort = obj.optInt("server_port", DEFAULT_SERVER_PORT),
                password = obj.optString("password").ifEmpty { obj.optString("pass") },
                hashes = hashes.take(MAX_HASHES),
                wgPort = obj.optInt("wg_port", DEFAULT_WG_PORT),
                localPort = obj.optInt("local_port", DEFAULT_LOCAL_PORT),
                workers = obj.optInt("workers", DEFAULT_WORKERS),
                tcpOnly = obj.optBoolean("tcp_only", obj.optBoolean("tcpOnly", false)),
                turnSni = obj.optString("turn_sni", DEFAULT_TURN_SNI),
                rtMasque = obj.optBoolean("rt_masque"),
                rtMasqueServerBootstrap = obj.optBoolean("rt_masque_server_bootstrap"),
                fingerprint = obj.optString("fingerprint", "firefox"),
                clientIds = obj.optString("client_ids", "6287487,8202606"),
                vkCallsPreflight = obj.optBoolean("vkcalls_preflight", true),
                teams = obj.optBoolean("teams") || obj.optString("turn_source") == "teams",
            )
        }
    }
}
