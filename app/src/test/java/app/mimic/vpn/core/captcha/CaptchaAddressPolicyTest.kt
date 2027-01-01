package app.mimic.vpn.core.captcha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptchaAddressPolicyTest {

    @Test
    fun acceptsVkHttpsAddresses() {
        val allowed = listOf(
            "https://vk.com/captcha?session=fixture",
            "https://vk.ru/captcha",
            "https://id.vk.ru/captcha",
            "https://m.vk.ru/call/join/abcdefghijklmnop",
            "https://ok.ru/captcha",
            "https://captcha.okcdn.ru:443/check",
        )
        for (address in allowed) assertTrue(address, CaptchaAddressPolicy.allowed(address))
    }

    @Test
    fun rejectsOtherOriginsAndLocalResources() {
        val denied = listOf(
            "about:blank",
            "file:///data/private",
            "http://vk.com/captcha",
            "https://vk.com.evil.test/",
            "https://evilvk.com/",
            "https://vk.com@evil.test/",
            "https://user@vk.com/",
            "https://vk.com:8080/",
            "https://127.0.0.1/",
            "javascript:alert(1)",
            "https://vk%2ecom/",
            "not a URL",
            "",
        )
        for (address in denied) assertFalse(address, CaptchaAddressPolicy.allowed(address))
    }

    @Test
    fun turnJoinCandidatesUseVkCallHosts() {
        val hash = "abcdefghijklmnop"
        val candidates = CaptchaAddressPolicy.turnJoinCandidates(hash)
        assertEquals(4, candidates.size)
        assertTrue(candidates.all { CaptchaAddressPolicy.allowed(it) })
        assertEquals("https://m.vk.ru/call/join/$hash", candidates.first())
        assertEquals("https://vk.com/call/join/$hash", candidates.last())
    }
}
