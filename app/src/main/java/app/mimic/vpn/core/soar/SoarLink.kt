package app.mimic.vpn.core.soar

import org.json.JSONObject
import java.util.Base64

/**
 * Ссылка `soar://<base64 whitedns.profile JSON>`: домен, публичный ключ
 * сервера, резолверы и soarSettings. Повторяет parseWhiteDns/exportWhiteDns
 * референса для схемы soar.
 */
object SoarLink {

    private const val SCHEME = "soar://"

    fun isLink(value: String): Boolean =
        value.trim().startsWith(SCHEME, ignoreCase = true)

    /** Разбирает ссылку в [SoarConfig]; null — не ссылка Soar или битый контейнер. */
    fun importLink(link: String): SoarConfig? {
        val trimmed = link.trim()
        if (trimmed.length > 65_536 || !isLink(trimmed)) return null
        val payload = trimmed.substring(SCHEME.length).substringBefore('#').substringBefore('?')
        val json = runCatching {
            val bytes = decodeBase64(payload.trimEnd('=').trim())
            JSONObject(String(bytes, Charsets.UTF_8))
        }.getOrNull() ?: return null
        if (json.optString("schema") != "whitedns.profile") return null
        val profile = json.optJSONObject("profile") ?: return null
        val server = profile.optJSONObject("server") ?: return null
        val domains = mutableListOf<String>()
        server.optJSONArray("domains")?.let { array ->
            for (i in 0 until array.length()) {
                val value = array.optString(i).trim()
                if (value.isNotEmpty()) domains.add(value)
            }
        }
        val domain = (domains.firstOrNull() ?: server.optString("domain").trim()).trimEnd('.')
        if (domain.isEmpty() || SoarConfig.isLoopbackDomain(domain)) return null
        val resolvers = mutableListOf<String>()
        profile.optJSONArray("resolvers")?.let { array ->
            for (i in 0 until array.length()) {
                val value = array.optString(i).trim()
                if (value.isNotEmpty()) resolvers.add(value)
            }
        }
        val soar = profile.optJSONObject("soarSettings")?.takeIf { it.length() > 0 }
            ?.let { JSONObject(it.toString()) }
        return SoarConfig(
            name = profile.optString("name"),
            domain = domain,
            publicKey = server.optString("public_key").trim(),
            resolvers = resolvers,
            soar = soar,
        )
    }

    /** Формирует ссылку профиля Soar (whitedns.profile, base64url без набивки). */
    fun formatLink(config: SoarConfig): String? {
        config.validationError()?.let { return null }
        val server = JSONObject()
            .put("domain", config.normalizedDomain())
            .put("public_key", config.publicKey.trim())
        val profile = JSONObject()
            .put("name", config.name)
            .put("server", server)
        config.soarSettings()?.let { profile.put("soarSettings", JSONObject(it.toString())) }
        if (config.resolvers.isNotEmpty()) {
            profile.put("resolvers", org.json.JSONArray().apply { config.resolvers.forEach { put(it) } })
        }
        val body = JSONObject()
            .put("schema", "whitedns.profile")
            .put("version", 1)
            .put("import_type", "soar")
            .put("profile", profile)
        return SCHEME + Base64.getUrlEncoder().withoutPadding().encodeToString(
            body.toString().toByteArray(Charsets.UTF_8),
        )
    }

    private fun decodeBase64(value: String): ByteArray =
        runCatching { Base64.getUrlDecoder().decode(value) }
            .recoverCatching { Base64.getDecoder().decode(value) }
            .getOrThrow()
}
