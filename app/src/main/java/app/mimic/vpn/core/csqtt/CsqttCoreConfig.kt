package app.mimic.vpn.core.csqtt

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
        "2.6.0" -> "csqtt26".let { "csqtt26" }
        else -> "legacy"
    }

    /**
     * Собирает JSON конфига ядра из профиля. Порты [socksPort]/[udpPort]
     * выдаются запуском (референс CarrierPlan.qwdtt).
     */
    fun build(config: CsqttConfig, socksPort: Int, udpPort: Int, socksUser: String, socksPassword: String): JSONObject {
        config.validationError()?.let { throw IllegalStateException(it) }
        val json = JSONObject()
            .put("type", "csqtt")
            .put("tag", config.name)
            .put("server", config.server)
            .put("server_port", config.serverPort)
            .put("password", config.password)
            .put("hashes", JSONArray().apply { config.hashes.forEach { put(it) } })
            .put("turn_transport", config.turnTransport)
            .put("native_srtp", config.srtpMode)
            .put("fingerprint", config.fingerprint)
            .put("custom_turn_ips", "")
            .put("vk_access_token", config.vkAccessToken)
            .put("csqtt_version", config.version)
            .put("dpi_split", config.dpiSplit)
            .put("obfs", config.obfuscation)
            .put("workers", config.workers)
            // Как в TunnelService 2.5.0: каждый запуск — новая сессия сервера.
            .put("generation", generation.updateAndGet { prev -> maxOf(prev + 1, System.currentTimeMillis() / 1000) })
            .put("salt", UUID.randomUUID().toString().replace("-", ""))
            .put("protocol_variant", variantFor(config.version))
            .put("backend", "csqtt")
            .put("peer", "${config.server}:${config.serverPort}")
            .put("listen", "127.0.0.1:$udpPort")
            .put("socks", "127.0.0.1:$socksPort")
            .put("socks_user", socksUser)
            .put("socks_pass", socksPassword)
        return json
    }
}
