package app.mimic.vpn.core.soar

import org.json.JSONObject
import java.util.Base64

/**
 * Профиль Soar (DNS-туннель): домен, публичный ключ (base64, 32 байта),
 * резолверы. Валидация повторяет DnsTunnel.valid() референса для "soar".
 */
data class SoarConfig(
    val name: String = "",
    val domain: String = "",
    val publicKey: String = "",
    val resolvers: List<String> = emptyList(),
) {
    fun validationError(): String? {
        val domain = domain.trim()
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
            return SoarConfig(
                name = obj.optString("name"),
                domain = obj.optString("domain").trim(),
                publicKey = obj.optString("pubkey").trim(),
                resolvers = resolvers,
            )
        }

        private fun padBase64(value: String): String {
            val clean = value.trim()
            val remainder = clean.length % 4
            return if (remainder == 0) clean else clean + "=".repeat(4 - remainder)
        }
    }
}
