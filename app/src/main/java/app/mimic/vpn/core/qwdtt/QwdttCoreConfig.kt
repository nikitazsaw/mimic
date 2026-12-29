package app.mimic.vpn.core.qwdtt

import org.json.JSONArray
import org.json.JSONObject

/**
 * Приватный конфиг ядра `libqwdtt.so` (`-config <путь>`; для CSQTT —
 * `-csqtt-config`). Ключи повторяют privateConfig референса (Qwdtt.kt):
 * пароль и хеши не попадают в argv и в логи.
 */
object QwdttCoreConfig {

    /** Собирает JSON конфига ядра из профиля. */
    fun build(config: QwdttConfig, deviceId: String): JSONObject {
        config.validationError()?.let { throw IllegalStateException(it) }
        val json = JSONObject()
            .put("type", "qwdtt")
            .put("tag", config.name)
            .put("server", config.server)
            .put("server_port", config.serverPort)
            .put("password", config.password)
            .put("hashes", JSONArray(config.hashes))
            .put("mode", if (config.isLegacy) QwdttConfig.MODE_WG else config.mode)
            .put("raw_port", config.rawPort)
            .put("wg_port", config.wgPort)
            .put("local_port", config.localPort)
            .put("workers", config.workers)
            .put("turn_tcp", config.turnTcp)
            .put("obfs", config.obfuscation)
            .put("captcha_mode", config.captchaMode)
            .put("device_id", deviceId)
        if (config.isLegacy) json.put("legacy", true)
        return json
    }

    private fun JSONArray(list: List<String>): JSONArray {
        val array = JSONArray()
        for (item in list) array.put(item)
        return array
    }
}
