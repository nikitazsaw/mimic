package app.mimic.vpn.core.qwdtt

import org.json.JSONObject
import java.security.MessageDigest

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
) {
    val isLegacy: Boolean get() = mode == MODE_LEGACY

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
        const val MAX_HASHES = 6
        const val MAX_WORKERS = MAX_HASHES * 27 // 162, как в референсе и в ядре (1..162)
        const val MIN_HASH_BYTES = 16
        const val MAX_PASSWORD_BYTES = 256
        val OBFUSCATIONS = listOf("audio", "video", "unified")
        val CAPTCHA_MODES = listOf("auto", "wv", "rjs")

        /** Как parseFromJson референса: rawtun → raw, vpn/socks/пусто → wg. */
        fun normalizeMode(value: String): String = when (value.trim().lowercase()) {
            "raw", "rawtun" -> MODE_RAW
            "", "wg", "vpn", "socks" -> MODE_WG
            else -> value.trim().lowercase()
        }

        fun fromJson(obj: JSONObject): QwdttConfig? {
            if (obj.optString("type") !in listOf("qwdtt", "wdtt")) return null
            val hashes = mutableListOf<String>()
            val hashesArray = obj.optJSONArray("hashes")
            if (hashesArray != null) {
                for (i in 0 until hashesArray.length()) {
                    hashesArray.optString(i).takeIf { it.isNotBlank() }?.let(hashes::add)
                }
            } else {
                obj.optString("hashes").takeIf { it.isNotBlank() }?.let { hashes.add(it) }
            }
            return QwdttConfig(
                name = obj.optString("tag").ifEmpty { obj.optString("name") },
                server = obj.optString("server").trim(),
                serverPort = obj.optInt("server_port", DEFAULT_SERVER_PORT),
                password = obj.optString("password").ifEmpty { obj.optString("pass") },
                hashes = hashes,
                mode = normalizeMode(obj.optString("mode")),
                rawPort = obj.optInt("raw_port", DEFAULT_RAW_PORT),
                wgPort = obj.optInt("wg_port", DEFAULT_WG_PORT),
                localPort = obj.optInt("local_port", DEFAULT_LOCAL_PORT),
                workers = obj.optInt("workers", DEFAULT_WORKERS),
                turnTcp = obj.optBoolean("turn_tcp", DEFAULT_TURN_TCP),
                obfuscation = obj.optString("obfs", DEFAULT_OBFS),
                captchaMode = obj.optString("captcha_mode", "auto"),
                deviceId = obj.optString("device_id"),
                directPort = listOf("direct_port", "directPort", "direct").firstOrNull(obj::has)
                    ?.let { obj.optInt(it, DEFAULT_DIRECT_PORT) } ?: DEFAULT_DIRECT_PORT,
                hashSource = if (obj.optString("hash_source") == HASH_SOURCE_AUTO) HASH_SOURCE_AUTO else HASH_SOURCE_MANUAL,
                // В Mimic нет аккаунт-лаборатории и решателя капчи VK, поэтому источник по
                // умолчанию — VK Teams без аккаунта (vk_auth=teams); явные teams=false или
                // turn_source=vk/max возвращают ручные хеши.
                teams = when {
                    obj.has("teams") -> obj.optBoolean("teams")
                    obj.optString("turn_source").isNotEmpty() -> obj.optString("turn_source") == "teams"
                    obj.optString("vk_auth") == "teams" -> true
                    else -> true
                },
            )
        }
    }
}
