package app.mimic.vpn.core.qwdtt

import app.mimic.vpn.core.transport.Hosts
import org.json.JSONArray
import org.json.JSONObject

/**
 * Приватный конфиг ядра `libqwdtt.so` (`-config <путь>`; для CSQTT —
 * `-csqtt-config`). Ключи повторяют privateConfig референса (Qwdtt.kt):
 * пароль и хеши не попадают в argv и в логи.
 *
 * В режиме моста (tunnel wg/legacy) ядро поднимает локальный SOCKS5 из полей
 * `socks`/`socks_user`/`socks_pass`; TUN прикладного слоя обслуживает
 * [app.mimic.vpn.core.transport.SocksTunBridge]. В режиме raw профиль говорит
 * сам: ядро получает TUN fd через `-mode rawtun -tun-fd-sock` ([TunHandoff]).
 */
object QwdttCoreConfig {

    private val DEFAULT_RESOLVERS = listOf("77.88.8.8:53", "77.88.8.1:53")

    /** Собирает JSON конфига ядра из профиля (ключи — как privateConfig референса). */
    fun build(
        config: QwdttConfig,
        deviceId: String,
        socksPort: Int,
        udpPort: Int,
        socksUser: String,
        socksPassword: String,
        resolvers: List<String> = emptyList(),
    ): JSONObject {
        config.validationError()?.let { throw IllegalStateException(it) }
        val hashes = if (config.teams) emptyList() else config.hashes
        val json = JSONObject()
            .put("type", "qwdtt")
            .put("tag", config.name)
            .put("server", config.server)
            .put("server_port", config.serverPort)
            .put("hash_source", config.hashSource)
            .put("password", config.password)
            .put("hashes", JSONArray(hashes))
            .put("mode", if (config.isLegacy) QwdttConfig.MODE_WG else config.mode)
            .put("raw_port", config.rawPort)
            .put("workers", config.workers)
            .put("turn_tcp", config.turnTcp)
            .put("obfs", config.obfuscation)
            .put("go_dns", "yandex")
            .put("device_id", deviceId.ifBlank { "unknown" })
            .put("direct_port", config.directPort)
            .put("diag_key", "")
            .put("custom_turn_ips", "")
            .put("vk_anon_path", "vkcalls")
            .put("captcha_mode", config.captchaMode)
            // Адресация моста: слушатель WireGuard + локальный SOCKS5 с авторизацией.
            .put("peer", Hosts.displayAddress(config.server, config.peerPort))
            .put("listen", "127.0.0.1:$udpPort")
            .put("socks", "127.0.0.1:$socksPort")
            .put("socks_user", socksUser)
            .put("socks_pass", socksPassword)
            .put("diag_ports", "dtls=${config.serverPort},raw=${config.rawPort},direct=${config.directPort}")
            .put(
                "network_dns",
                JSONArray(resolvers.ifEmpty { DEFAULT_RESOLVERS }),
            )
        if (config.teams) json.put("vk_auth", "teams")
        if (config.isLegacy) json.put("legacy", true).put("wg_port", config.wgPort).put("local_port", config.localPort)
        return json
    }

    private fun JSONArray(list: List<String>): JSONArray {
        val array = JSONArray()
        for (item in list) array.put(item)
        return array
    }
}
