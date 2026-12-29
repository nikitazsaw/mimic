package app.mimic.vpn.core.mrtt

import org.json.JSONObject

/**
 * Приватный конфиг ядра `libmrtt.so` (`-config <путь>`, режим `-mode rawtun`).
 * Повторяет privateConfig референса: одни и те же ключи JSON, пароль и
 * привязка никогда не попадают в argv и в логи.
 */
object MrttCoreConfig {

    /** Собирает JSON конфига ядра из профиля. [turnAccount] — учётка клиента из лаборатории аккаунтов. */
    fun build(
        config: MrttConfig,
        deviceId: String,
        turnAccount: JSONObject?,
    ): JSONObject {
        config.validationError()?.let { error(it) }
        val result = JSONObject()
            .put("peer", MrttLink.displayAddress(config.server, config.serverPort))
            .put("password", config.password)
            .put("device_id", deviceId)
            .put("turn_transport", config.turnTransport)
            .put("native_srtp", config.srtpMode)
        if (config.customTurnIps.isNotEmpty()) result.put("custom_turn_ips", config.customTurnIps)
        if (config.diagKey.isNotEmpty()) result.put("diag_key", config.diagKey)
        var limit = MrttConfig.MAX_WORKERS
        when {
            config.provider == "teams" -> result.put("teams", true)
            config.useServer && config.hasServerBinding() -> {
                val grant = try {
                    config.serverBinding(config.provider)
                } catch (e: IllegalStateException) {
                    throw IllegalStateException(e.message ?: MrttErrorMessages.ACCOUNT_REQUIRED)
                } catch (e: IllegalArgumentException) {
                    throw IllegalStateException(e.message ?: MrttErrorMessages.ACCOUNT_REQUIRED)
                }
                if (grant.has("workers")) limit = grant.optInt("workers")
                result
                    .put("binding", JSONObject()
                        .put("provider", grant.optString("provider"))
                        .put("url", grant.optString("url"))
                        .put("grant", grant.optString("grant"))
                        .put("pin", grant.optString("pin"))
                        .put("dns", grant.optString("dns"))
                        .put("dk", grant.optString("dk")),
                    )
            }
            turnAccount != null -> result.put("turn_account", turnAccount)
            else -> throw IllegalStateException(MrttErrorMessages.ACCOUNT_REQUIRED)
        }
        val workers = config.workers.coerceIn(1, limit.coerceIn(1, MrttConfig.MAX_WORKERS))
        return result.put("workers", workers)
    }
}
