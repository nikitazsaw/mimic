package app.mimic.vpn.core.captcha

import java.net.URI
import java.util.Locale

/** Допустимые адреса страниц проверки VK и звонков VK для WebView. */
object CaptchaAddressPolicy {
    private val VK_DOMAINS = listOf("vk.com", "vk.ru", "ok.ru", "okcdn.ru")

    fun allowed(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.rawUserInfo != null) return false
        if (uri.port != -1 && uri.port != 443) return false
        return VK_DOMAINS.any { domain -> host == domain || host.endsWith(".$domain") }
    }

    fun turnJoinCandidates(hash: String): List<String> = listOf(
        "https://m.vk.ru/call/join/$hash",
        "https://vk.ru/call/join/$hash",
        "https://m.vk.com/call/join/$hash",
        "https://vk.com/call/join/$hash",
    )
}
