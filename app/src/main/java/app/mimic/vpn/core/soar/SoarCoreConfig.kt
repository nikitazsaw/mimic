package app.mimic.vpn.core.soar

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/**
 * Приватный конфиг ядра Soar (`libsoar.so --rawline-config <путь>`).
 * Ключи повторяют privateConfig референса (DnsTunnel.kt для type="soar"):
 * server_public_key — нормализованный base64 с набивкой, resolvers профиля,
 * system_resolvers текущей сети, socks/socks_user/socks_pass моста и
 * расширенные настройки soar.
 */
object SoarCoreConfig {

    fun build(
        config: SoarConfig,
        socksPort: Int,
        socksUser: String,
        socksPassword: String,
        systemResolvers: List<String> = emptyList(),
    ): JSONObject {
        config.validationError()?.let { throw IllegalStateException(it) }
        if (socksPort !in 1..65535) throw IllegalStateException(SoarErrorMessages.CORE_START_FAILED)
        if (socksUser.toByteArray(Charsets.UTF_8).size !in 1..255 ||
            socksPassword.toByteArray(Charsets.UTF_8).size !in 1..255
        ) {
            throw IllegalStateException(SoarErrorMessages.CORE_START_FAILED)
        }
        val json = JSONObject()
            .put("type", "soar")
            .put("domain", config.normalizedDomain())
            .put("pubkey", config.publicKey.trim())
            .put(
                "server_public_key",
                Base64.getEncoder().encodeToString(
                    Base64.getDecoder().decode(padBase64(config.publicKey.trim())),
                ),
            )
            .put("resolvers", JSONArray().apply { config.resolvers.forEach { put(it) } })
            .put("system_resolvers", JSONArray().apply { systemResolvers.distinct().forEach { put(it) } })
            .put("socks", "127.0.0.1:$socksPort")
            .put("socks_user", socksUser)
            .put("socks_pass", socksPassword)
        config.soarSettings()?.let { json.put("soar", JSONObject(it.toString())) }
        return json
    }

    private fun padBase64(value: String): String {
        val remainder = value.length % 4
        return if (remainder == 0) value else value + "=".repeat(4 - remainder)
    }
}
