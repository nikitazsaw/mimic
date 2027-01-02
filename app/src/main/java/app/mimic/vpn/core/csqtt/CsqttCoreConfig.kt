package app.mimic.vpn.core.csqtt

import app.mimic.vpn.core.transport.Hosts
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong
import java.util.UUID

/**
 * Приватный конфиг ядра CSQTT (`libqwdtt.so -csqtt-config <путь>`). Ключи
 * повторяют privateConfig референса (Csqtt.kt): сессия генерации+соль на
 * каждый запуск, вариант протокола по версии, peer/listen/socks.
 */
object CsqttCoreConfig {

    private val generation = AtomicLong(0)
    const val TEAMS_HASH = "rawlinevkteamsguest"

    /** Вариант ядра по версии: 2.1.9 → compat, 2.5.3 → csqttr, 2.6.0 → csqtt26. */
    fun variantFor(version: String): String = when (version) {
        "2.1.9" -> "compat"
        "2.5.3" -> "csqttr"
        "2.6.0" -> "csqtt26"
        else -> "legacy"
    }

    /**
     * Собирает JSON конфига ядра из профиля. Порты [socksPort]/[udpPort]
     * выдаются запуском (референс CarrierPlan.qwdtt).
     */
    fun build(
        config: CsqttConfig,
        socksPort: Int,
        udpPort: Int,
        socksUser: String,
        socksPassword: String,
        deviceId: String = "",
    ): JSONObject {
        config.validationError()?.let { throw IllegalStateException(it) }
        val teams = config.teams
        val hashes = if (teams) listOf(TEAMS_HASH) else config.hashes
        val json = JSONObject()
            .put("type", "csqtt")
            .put("tag", config.name)
            .put("server", config.server)
            .put("server_port", config.serverPort)
            .put("hash_source", if (teams) CsqttConfig.HASH_SOURCE_MANUAL else config.hashSource)
            .put("password", config.password)
            .put("hashes", JSONArray().apply { hashes.forEach { put(it) } })
            .put("turn_tcp", config.turnTcp)
            .put("turn_transport", config.turnTransport)
            .put("srtp_mode", config.srtpMode)
            .put("fingerprint", config.fingerprint)
            .put("client_ids", config.clientIds)
            .put("direct_port", config.directPort)
            .put("diag_key", config.diagKey)
            .put("custom_turn_ips", config.customTurnIps)
            .put("device_id", config.deviceId.ifBlank { deviceId }.ifBlank { "unknown" })
            .put("captcha_mode", config.captchaMode)
            .put("vk_anon_path", if (teams) "vkcalls" else config.vkAnonPath)
            .put("csqtt_version", config.version)
            .put("dpi_split", config.dpiSplit)
            .put("obfs", config.obfuscation)
            .put("workers", config.workers)
            // Как в TunnelService 2.5.0: каждый запуск — новая сессия сервера.
            .put("generation", generation.updateAndGet { prev -> maxOf(prev + 1, System.currentTimeMillis() / 1000) })
            .put("salt", UUID.randomUUID().toString().replace("-", ""))
            .put("protocol_variant", variantFor(config.version))
            .put("backend", "csqtt")
            .put("peer", Hosts.displayAddress(config.server, config.serverPort))
            .put("listen", "127.0.0.1:$udpPort")
            .put("socks", "127.0.0.1:$socksPort")
            .put("socks_user", socksUser)
            .put("socks_pass", socksPassword)
        if (teams) {
            // Как на десктопе: TURN отдаёт мост (turn_account), единственный «хеш» лишь называет набор звонков.
            json.put("turn_account", JSONObject().put("provider", "teams"))
        } else {
            json.put("vk_access_token", config.vkAccessToken)
        }
        return json
    }
}
