package app.mimic.vpn.core.model

enum class RovsProvider(val wire: String) {
    VK_CALLS("vk_calls"),
    VK_WORKSPACE("vk_workspace");

    companion object {
        fun fromWire(value: String?): RovsProvider? = entries.firstOrNull { it.wire == value }
    }
}

enum class RovsObfs(val wire: String) {
    AUDIO("audio"),
    VIDEO("video"),
    UNIFIED("unified");

    companion object {
        fun fromWire(value: String?): RovsObfs? = entries.firstOrNull { it.wire == value }
    }
}

enum class RovsTurnTransport(val wire: String) {
    UDP("udp"),
    TCP_TLS("tcp_tls");

    companion object {
        fun fromWire(value: String?): RovsTurnTransport? = entries.firstOrNull { it.wire == value }
    }
}

enum class RovsSrtpMode(val wire: String) {
    AUTO("auto"),
    WRAP_SRTP("wrap-srtp"),
    DTLS_SRTP("dtls-srtp");

    companion object {
        fun fromWire(value: String?): RovsSrtpMode? = entries.firstOrNull { it.wire == value }
    }
}

enum class RovsFingerprint(val wire: String) {
    CHROME("chrome"),
    FIREFOX("firefox"),
    SAFARI("safari"),
    EDGE("edge"),
    OPERA("opera");

    companion object {
        fun fromWire(value: String?): RovsFingerprint? = entries.firstOrNull { it.wire == value }
    }
}

enum class RovsCaptchaMode(val wire: String) {
    AUTO("auto"),
    WV("wv"),
    RJS("rjs");

    companion object {
        fun fromWire(value: String?): RovsCaptchaMode? = entries.firstOrNull { it.wire == value }
    }
}

enum class RovsVkHashMode(val wire: String) {
    MANUAL("manual"),
    AUTO_JS("auto_js");

    companion object {
        fun fromWire(value: String?): RovsVkHashMode? = entries.firstOrNull { it.wire == value }
    }
}

enum class RovsVkAuthMode(val wire: String) {
    VKCALLS("vkcalls"),
    LEGACY("legacy"),
    AUTO_JS("auto_js");

    companion object {
        fun fromWire(value: String?): RovsVkAuthMode? = entries.firstOrNull { it.wire == value }
    }
}

data class DomainRouting(
    val enabled: Boolean = false,
    val whitelist: Boolean = false,
    val excludeRuZones: Boolean = false,
    val templateDomains: Boolean = false,
    val directDomains: String = "",
    val domainFiles: List<String> = emptyList(),
) {
    val active: Boolean
        get() = enabled || excludeRuZones || templateDomains ||
            directDomains.isNotBlank() || domainFiles.any { it.isNotBlank() }
}

data class IpRouting(
    val enabled: Boolean = false,
    val whitelist: Boolean = false,
    val directIps: String = "",
) {
    val active: Boolean
        get() = enabled || directIps.isNotBlank()
}

/**
 * Конфигурация профиля RoVS. Секретные поля ([password], [hashes], [vkAccessToken])
 * не попадают в argv процесса и шифруются при хранении (см. RovsProfileStore).
 */
data class RovsConfig(
    val host: String,
    val peerPort: Int,
    val password: String,
    val provider: RovsProvider = RovsProvider.VK_CALLS,
    val hashes: List<String> = emptyList(),
    val vkAccessToken: String? = null,
    val workers: Int = 10,
    val obfs: RovsObfs = RovsObfs.UNIFIED,
    val turnTransport: RovsTurnTransport = RovsTurnTransport.UDP,
    val srtpMode: RovsSrtpMode = RovsSrtpMode.AUTO,
    val fingerprint: RovsFingerprint = RovsFingerprint.FIREFOX,
    val clientIds: String = "8202606,6287487",
    val captchaMode: RovsCaptchaMode = RovsCaptchaMode.AUTO,
    val turnHost: String? = null,
    val turnPort: Int? = null,
    val customTurnIps: String? = null,
    val domainRouting: DomainRouting = DomainRouting(),
    val ipRouting: IpRouting = IpRouting(),
    val vkHashMode: RovsVkHashMode = RovsVkHashMode.MANUAL,
    val vkAuthMode: RovsVkAuthMode = RovsVkAuthMode.VKCALLS,
    val generationId: Long? = null,
    val sessionSalt: String? = null,
) {
    /** Адрес для `--peer`: IPv6-хост заключается в квадратные скобки. */
    fun peerAddress(): String {
        val formattedHost = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return "$formattedHost:$peerPort"
    }

    /** Workers нормализуются к диапазону 10..100 с шагом 10 (как в ядре RoVS). */
    fun normalizedWorkers(): Int {
        val clamped = workers.coerceIn(10, 100)
        return (clamped / 10) * 10
    }

    /** Провайдеры vk_calls требуют хотя бы один хеш (кроме auto_js, фаза 2). */
    fun effectiveHashes(): List<String> {
        if (provider != RovsProvider.VK_CALLS) return emptyList()
        return hashes.map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_VK_HASHES)
    }

    /** Для vk_workspace ядро всегда получает vk-hash-mode=manual. */
    fun effectiveVkHashMode(): RovsVkHashMode =
        if (provider == RovsProvider.VK_WORKSPACE) RovsVkHashMode.MANUAL else vkHashMode

    /** Для vk_workspace ядро ожидает vk-auth-mode=vkcalls и не получает --vk. */
    fun effectiveVkAuthMode(): RovsVkAuthMode {
        if (provider == RovsProvider.VK_WORKSPACE) return RovsVkAuthMode.VKCALLS
        val configured = vkAuthMode
        return if (configured == RovsVkAuthMode.AUTO_JS && vkHashMode != RovsVkHashMode.AUTO_JS) {
            RovsVkAuthMode.VKCALLS
        } else {
            configured
        }
    }

    /** Возвращает русское сообщение об ошибке или null, если конфигурация пригодна для запуска. */
    fun validationError(): String? {
        if (!isUsableHost(host)) return "Недопустимый адрес сервера RoVS"
        if (peerPort !in 1..65535) return "Недопустимый порт сервера RoVS"
        if (password.isBlank()) return "Не указан пароль подключения"
        if (password.any(Char::isWhitespace) || password.any { it == '|' || it.isISOControl() }) {
            return "Пароль подключения содержит недопустимые символы"
        }
        if (password.toByteArray(Charsets.UTF_8).size > MAX_PASSWORD_BYTES) {
            return "Пароль подключения длиннее $MAX_PASSWORD_BYTES байт"
        }
        if (provider == RovsProvider.VK_CALLS &&
            vkHashMode != RovsVkHashMode.AUTO_JS &&
            effectiveHashes().isEmpty()
        ) {
            return "Не указаны хеши VK для VK Звонков"
        }
        if (provider == RovsProvider.VK_CALLS && vkHashMode == RovsVkHashMode.AUTO_JS && vkAccessToken.isNullOrBlank()) {
            return "Не указан VK access token"
        }
        if (turnPort != null && turnPort !in 1..65535) return "Недопустимый порт TURN"
        return null
    }

    companion object {
        const val MAX_VK_HASHES = 6
        const val MAX_PASSWORD_BYTES = 128
        const val DEFAULT_CLIENT_IDS = "8202606,6287487"

        fun isUsableHost(host: String): Boolean {
            if (host.isBlank() || host.any(Char::isWhitespace)) return false
            val normalized = host.removePrefix("[").removeSuffix("]")
            return normalized != "0.0.0.0" &&
                normalized != "127.0.0.1" &&
                normalized != "::1" &&
                !normalized.equals("localhost", ignoreCase = true)
        }
    }
}
