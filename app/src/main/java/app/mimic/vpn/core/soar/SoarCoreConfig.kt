package app.mimic.vpn.core.soar

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/**
 * Приватный конфиг ядра Soar (`libsoar.so --rawline-config <путь>`).
 * Ключи повторяют privateConfig референса (Soar = keyed DNS tunnel):
 * server_public_key — нормализованный base64 с набивкой.
 */
object SoarCoreConfig {

    fun build(config: SoarConfig, socksPort: Int, socksUser: String, socksPassword: String): JSONObject {
        config.validationError()?.let { throw IllegalStateException(it) }
        val json = JSONObject()
            .put("type", "soar")
            .put("domain", config.domain.trim())
            .put(
                "server_public_key",
                Base64.getEncoder().encodeToString(
                    Base64.getDecoder().decode(padBase64(config.publicKey.trim())),
                ),
            )
            .put("resolvers", JSONArray().apply { config.resolvers.forEach { put(it) } })
            .put("system_resolvers", JSONArray())
            .put("socks", "127.0.0.1:$socksPort")
            .put("socks_user", socksUser)
            .put("socks_pass", socksPassword)
        return json
    }

    private fun padBase64(value: String): String {
        val remainder = value.length % 4
        return if (remainder == 0) value else value + "=".repeat(4 - remainder)
    }
}
