package app.mimic.vpn.core.wdtt

import org.json.JSONArray
import org.json.JSONObject

/**
 * Приватный конфиг ядра WDTT Plus (`libwdttplus.so`): флаги в argv,
 * секреты (пароль, хеши, SOCKS-креды) — на stdin как START_CONFIG.
 * Повторяет privateConfig референса (WdttPlus.kt).
 */
data class WdttLaunchConfig(
    val args: List<String>,
    val hashes: List<String>,
    val start: JSONObject,
    val masqueServerBootstrap: Boolean,
    val socksPort: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("args", JSONArray().apply { args.forEach { put(it) } })
        .put("hashes", JSONArray().apply { hashes.forEach { put(it) } })
        .put("masque_server_bootstrap", masqueServerBootstrap)
        .put("start", start)

    companion object {
        fun build(config: WdttConfig, deviceId: String, deviceInfo: String): WdttLaunchConfig {
            config.validationError()?.let { throw IllegalStateException(it) }
            val effectiveDeviceId = deviceId.trim().ifEmpty { config.deviceId.trim() }
            if (effectiveDeviceId.isEmpty() || effectiveDeviceId.any { it == '\n' || it == '\r' || it == '|' }) {
                throw IllegalStateException(WdttErrorMessages.PROFILE_CORRUPT)
            }
            // VK Teams даёт TURN без хешей; ручной источник несёт хеши профиля (референс privateConfig).
            val calls = if (config.teams) emptyList() else config.hashes
            val args = mutableListOf(
                "-peer", config.peerAddress,
                "-startup-config-stdin=true",
                "-n", config.normalizedWorkers.toString(),
                "-listen", "127.0.0.1:${config.udpPort}",
                "-transport-experiment", "auto",
                "-mode", "socks5",
                "-socks-listen", "127.0.0.1:${config.socksPort}",
                "-socks-udp=true",
                "-socks-auth=true",
                "-fingerprint", config.fingerprint,
                "-client-ids", config.clientIds,
                "-vkcalls-preflight=${config.vkCallsPreflight}",
                "-turn-stream-first=${config.tcpOnly}",
                "-connection-udp-backoff=0",
                "-rt-masque=${config.rtMasque}",
                "-device-id", effectiveDeviceId,
                "-device-info", deviceInfo,
                "-config-first-start=true",
            )
            if (config.teams) args += "-vk-teams=true"
            if (config.turnSni.isNotBlank()) args += listOf("-turn-sni", config.turnSni)
            if (calls.size > 1) args += "-hash-fallback=true"
            args += listOf("-captcha-mode", config.captchaMode)
            val start = JSONObject()
                .put("vk_hashes", calls.joinToString(","))
                .put("connection_password", config.password)
                .put("custom_vk_client_id", "")
                .put("custom_vk_client_secret", "")
                .put("socks_username", config.socksUser)
                .put("socks_password", config.socksPassword)
            return WdttLaunchConfig(
                args = args,
                hashes = calls,
                start = start,
                masqueServerBootstrap = config.rtMasqueServerBootstrap,
                socksPort = config.socksPort,
            )
        }
    }
}
