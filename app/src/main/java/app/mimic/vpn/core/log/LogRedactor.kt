package app.mimic.vpn.core.log

/**
 * Редактирует секреты в строках лога ядра: пароль, хеши, VK-токен,
 * `VK_JS_BOOTSTRAP`, `CAPTCHA_RESULT` и ссылки `rovs://` / `jorey://`.
 */
class LogRedactor(secrets: Collection<String>) {

    private val literals: List<String> = secrets
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .sortedByDescending { it.length }

    fun redact(line: String): String {
        var result = line
        result = BOOTSTRAP_REGEX.replace(result, "VK_JS_BOOTSTRAP:<скрыто>")
        result = CAPTCHA_REGEX.replace(result, "CAPTCHA_RESULT|<скрыто>")
        result = ROVS_LINK_REGEX.replace(result, "rovs://***")
        result = JOREY_LINK_REGEX.replace(result, "jorey://***")
        result = TOTS_LINK_REGEX.replace(result, "tots://***")
        result = QUERY_SECRET_REGEX.replace(result) { match ->
            "${match.groupValues[1]}=***"
        }
        for (secret in literals) {
            result = if (secret.length >= 3) {
                result.replace(secret, MASK)
            } else {
                Regex("(?<![A-Za-z0-9_])${Regex.escape(secret)}(?![A-Za-z0-9_])").replace(result, MASK)
            }
        }
        return result
    }

    private companion object {
        const val MASK = "***"
        val BOOTSTRAP_REGEX = Regex("VK_JS_BOOTSTRAP:\\S*")
        val CAPTCHA_REGEX = Regex("CAPTCHA_RESULT\\|\\S*")
        val ROVS_LINK_REGEX = Regex("rovs://\\S+", RegexOption.IGNORE_CASE)
        val JOREY_LINK_REGEX = Regex("jorey://\\S+", RegexOption.IGNORE_CASE)
        val TOTS_LINK_REGEX = Regex("tots://\\S+", RegexOption.IGNORE_CASE)
        val QUERY_SECRET_REGEX = Regex("(?i)\\b(token|password|hashes)=([^&\\s]+)")
    }
}
