package app.mimic.vpn.core.log

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogRedactorTest {

    private val password = "s3cret+pw"
    private val hash1 = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
    private val hash2 = "11223344556677889900aabbccddeeff"
    private val token = "vk1.a.token-value"
    private val redactor = LogRedactor(listOf(password, hash1, hash2, token))

    @Test
    fun redactsSecretsAndMarkers() {
        val line = "[КЛИЕНТ] password=$password token=$token хеш=$hash1 " +
            "VK_JS_BOOTSTRAP:eyJzZWNyZXQiOjF9 CAPTCHA_RESULT|abc123 " +
            "ссылка rovs://connect?v=2&host=1.2.3.4&hashes=$hash2"
        val redacted = redactor.redact(line)
        assertFalse(redacted.contains(password))
        assertFalse(redacted.contains(hash1))
        assertFalse(redacted.contains(token))
        assertFalse(redacted.contains("eyJzZWNyZXQiOjF9"))
        assertFalse(redacted.contains("abc123"))
        assertTrue(redacted.contains("VK_JS_BOOTSTRAP:<скрыто>"))
        assertTrue(redacted.contains("CAPTCHA_RESULT|<скрыто>"))
        assertTrue(redacted.contains("rovs://***"))
        assertTrue(redacted.contains("password=***"))
        assertTrue(redacted.contains("token=***"))
    }

    @Test
    fun redactsLiteralSecretsAndShortSecrets() {
        val shortRedactor = LogRedactor(listOf("x", hash2))
        val redacted = shortRedactor.redact("максимум x $hash2 max")
        assertFalse(redacted.contains(hash2))
        assertTrue(redacted.contains("максимум *** *** max"))
    }

    @Test
    fun redactsCaptchaProtocolLines() {
        val lines = listOf(
            "CAPTCHA_SOLVE|wv|https://vk.ru/captcha?session=$hash1|$token",
            "CAPTCHA_SOLVE|req-1|auto|https://vk.com/captcha|$token",
            "CAPTCHA_RESULT|req-1|$token",
            "VK_AUTH_REQUIRED|$hash1",
            "TURN_CREDS|$hash1|base64-$token",
        )
        val expectedMarkers = listOf(
            "CAPTCHA_SOLVE|<скрыто>",
            "CAPTCHA_RESULT|<скрыто>",
            "VK_AUTH_REQUIRED|<скрыто>",
            "TURN_CREDS|<скрыто>",
        )
        for (line in lines) {
            val redacted = redactor.redact(line)
            assertFalse(redacted.contains(hash1))
            assertFalse(redacted.contains(token))
            assertFalse(redacted.contains("https://"))
            assertTrue(redacted, expectedMarkers.any { redacted.contains(it) })
        }
    }

    @Test
    fun keepsOrdinaryLinesUntouched() {
        val line = "[КЛИЕНТ] Воркер 3 готов, DTLS handshake ok"
        assertTrue(redactor.redact(line) == line)
    }
}
