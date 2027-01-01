package app.mimic.vpn.core.soar

import org.json.JSONObject
import java.util.Base64

/**
 * Профиль Soar (DNS-туннель): домен, публичный ключ (base64, 32 байта),
 * резолверы и расширенные настройки `soar` (discovery/country/transport...).
 * Валидация повторяет DnsTunnel.valid() референса для "soar".
 */
data class SoarConfig(
    val name: String = "",
    val domain: String = "",
    val publicKey: String = "",
    val resolvers: List<String> = emptyList(),
    /** Расширенные настройки WhiteDNS (`soarSettings` ссылки, ключ `soar` профиля). */
    val soar: JSONObject? = null,
) {
    /** Домен как его ждёт ядро: без пробелов и завершающей точки (parseFromJson референса). */
    fun normalizedDomain(): String = domain.trim().trimEnd('.')

    /** Непустой объект настроек `soar` или null, если настроек нет. */
    fun soarSettings(): JSONObject? = soar?.takeIf { it.length() > 0 }

    fun validationError(): String? {
        val domain = normalizedDomain()
        if (domain.isEmpty() || domain.length > MAX_DOMAIN_LENGTH) return SoarErrorMessages.SERVER_REQUIRED
        if (!domain.contains('.')) return SoarErrorMessages.SERVER_REQUIRED
        if (domain.any { it.isWhitespace() || it == '/' }) return SoarErrorMessages.SERVER_REQUIRED
        if (isLoopbackDomain(domain)) return SoarErrorMessages.SERVER_REQUIRED
        if (domain.lowercase().split('.').any { it.length > 63 || !it.matches(LABEL) }) {
            return SoarErrorMessages.SERVER_REQUIRED
        }
        val key = publicKey.trim()
        val decoded = runCatching { Base64.getDecoder().decode(padBase64(key)) }.getOrNull()
        if (decoded == null || decoded.size != KEY_BYTES) return SoarErrorMessages.KEY_INVALID
        if (resolvers.any { it.contains('\n') || it.contains('\r') }) return SoarErrorMessages.PROFILE_CORRUPT
        return null
    }

    companion object {
        const val MAX_DOMAIN_LENGTH = 45
        const val KEY_BYTES = 32
        private val LABEL = Regex("[a-z0-9]([a-z0-9-]*[a-z0-9])?")

        fun isLoopbackDomain(domain: String): Boolean {
            val normalized = domain.trim().removePrefix("[").removeSuffix("]").lowercase()
            return normalized == "localhost" || normalized == "0.0.0.0" || normalized == "::" ||
                normalized == "::1" || normalized.startsWith("127.")
        }

        fun fromJson(obj: JSONObject): SoarConfig? {
            if (obj.optString("type") != "soar") return null
            val resolvers = mutableListOf<String>()
            val array = obj.optJSONArray("resolvers")
            if (array != null) {
                for (i in 0 until array.length()) {
                    array.optString(i).takeIf { it.isNotBlank() }?.let(resolvers::add)
                }
            }
            val soar = obj.optJSONObject("soar")?.takeIf { it.length() > 0 }?.let { JSONObject(it.toString()) }
            return SoarConfig(
                name = obj.optString("name").ifEmpty { obj.optString("tag") },
                domain = obj.optString("domain").trim().trimEnd('.'),
                publicKey = obj.optString("pubkey").trim(),
                resolvers = resolvers,
                soar = soar,
            )
        }

        private fun padBase64(value: String): String {
            val clean = value.trim()
            val remainder = clean.length % 4
            return if (remainder == 0) clean else clean + "=".repeat(4 - remainder)
        }
    }
}
