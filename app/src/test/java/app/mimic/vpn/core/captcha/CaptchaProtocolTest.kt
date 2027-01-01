package app.mimic.vpn.core.captcha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptchaProtocolTest {

    private val hash = "abcdefghijklmnop"

    @Test
    fun parsesUnnumberedCaptchaAndAnswersWithoutId() {
        val request = CaptchaProtocol.parse(
            "CAPTCHA_SOLVE|wv|https://vk.ru/captcha?session=1|session-token",
            CaptchaClient.QWDTT,
        )
        assertNotNull(request)
        val captcha = request as CaptchaRequest.Captcha
        assertNull(captcha.nativeId)
        assertEquals("wv", captcha.mode)
        assertEquals("https://vk.ru/captcha?session=1", captcha.uri)
        assertEquals("session-token", captcha.token)
        assertFalse(captcha.automatic)
        assertEquals("CAPTCHA_RESULT|success-token", CaptchaProtocol.answer(captcha, "success-token"))
        assertEquals("CAPTCHA_RESULT|error:timeout", CaptchaProtocol.answer(captcha, "error:timeout"))
    }

    @Test
    fun parsesNumberedWdtPlusCaptchaAndKeepsIdInAnswer() {
        val request = CaptchaProtocol.parse(
            "CAPTCHA_SOLVE|req-1.v2|auto|https://vk.com/captcha|session-token",
            CaptchaClient.WDTTPLUS,
        )
        assertNotNull(request)
        val captcha = request as CaptchaRequest.Captcha
        assertEquals("req-1.v2", captcha.nativeId)
        assertEquals("auto", captcha.mode)
        assertTrue(captcha.automatic)
        assertEquals(
            "CAPTCHA_RESULT|req-1.v2|success-token",
            CaptchaProtocol.answer(captcha, "success-token"),
        )
        assertEquals(
            "CAPTCHA_RESULT|req-1.v2|error:cancelled",
            CaptchaProtocol.answer(captcha, "error:cancelled"),
        )
    }

    @Test
    fun numberedClientRejectsUnnumberedFormat() {
        assertNull(CaptchaProtocol.parse("CAPTCHA_SOLVE|wv|https://vk.com/c|tok", CaptchaClient.WDTTPLUS))
        assertNull(CaptchaProtocol.parse("CAPTCHA_SOLVE|id with space|wv|https://vk.com/c|tok", CaptchaClient.WDTTPLUS))
        assertNull(CaptchaProtocol.parse("CAPTCHA_SOLVE|id|wv|https://vk.com/c", CaptchaClient.WDTTPLUS))
    }

    @Test
    fun parsesVkAuthRequiredAndAnswersTurnCreds() {
        val request = CaptchaProtocol.parse("VK_AUTH_REQUIRED|$hash", CaptchaClient.QWDTT)
        assertEquals(CaptchaRequest.TurnCreds(hash), request)
        assertEquals(
            "TURN_CREDS|$hash|payload",
            CaptchaProtocol.answer(request!!, "$hash|payload"),
        )
        assertEquals(
            "TURN_CREDS|error:cancelled",
            CaptchaProtocol.answer(request, "error:cancelled"),
        )
    }

    @Test
    fun rejectsGarbageAndWrongShapes() {
        val garbage = listOf(
            "",
            "hello world",
            "CAPTCHA_SOLVE",
            "CAPTCHA_SOLVE|",
            "CAPTCHA_SOLVE|wv",
            "CAPTCHA_SOLVE|wv|https://vk.ru/captcha",
            "CAPTCHA_RESULT|success",
            "TURN_CREDS|$hash|payload",
            "VK_AUTH_REQUIRED",
            "VK_AUTH_REQUIRED|",
            "VK_AUTH_REQUIRED|short",
            "VK_AUTH_REQUIRED|${"a".repeat(513)}",
            "VK_AUTH_REQUIRED|bad hash with spaces 1234",
            "VK_AUTH_REQUIRED|$hash|extra",
        )
        for (line in garbage) {
            assertNull(line, CaptchaProtocol.parse(line, CaptchaClient.QWDTT))
            assertNull(line, CaptchaProtocol.parse(line, CaptchaClient.WDTTPLUS))
        }
    }

    @Test
    fun enforcesLengthLimits() {
        val uri = "https://vk.ru/captcha?x="
        val maxUri = uri + "a".repeat(CaptchaProtocol.MAX_URI_LENGTH - uri.length)
        assertEquals(CaptchaProtocol.MAX_URI_LENGTH, maxUri.length)
        assertNotNull(CaptchaProtocol.parse("CAPTCHA_SOLVE|wv|$maxUri|tok", CaptchaClient.QWDTT))
        assertNull(CaptchaProtocol.parse("CAPTCHA_SOLVE|wv|${maxUri}a|tok", CaptchaClient.QWDTT))

        val maxId = "a".repeat(128)
        assertNotNull(CaptchaProtocol.parse("CAPTCHA_SOLVE|$maxId|wv|$maxUri|tok", CaptchaClient.WDTTPLUS))
        assertNull(CaptchaProtocol.parse("CAPTCHA_SOLVE|${maxId}a|wv|$maxUri|tok", CaptchaClient.WDTTPLUS))

        val minHash = "a".repeat(16)
        val maxHash = "a".repeat(512)
        assertNotNull(CaptchaProtocol.parse("VK_AUTH_REQUIRED|$minHash", CaptchaClient.QWDTT))
        assertNotNull(CaptchaProtocol.parse("VK_AUTH_REQUIRED|$maxHash", CaptchaClient.QWDTT))
        assertNull(CaptchaProtocol.parse("VK_AUTH_REQUIRED|${"a".repeat(15)}", CaptchaClient.QWDTT))
        assertNull(CaptchaProtocol.parse("VK_AUTH_REQUIRED|${"a".repeat(513)}", CaptchaClient.QWDTT))

        val maxResult = "t".repeat(CaptchaProtocol.MAX_RESULT_LENGTH)
        assertEquals(CaptchaProtocol.MAX_RESULT_LENGTH, CaptchaProtocol.sanitizeValue(maxResult)?.length)
        assertNull(CaptchaProtocol.sanitizeValue(maxResult + "t"))
        assertNull(CaptchaProtocol.sanitizeValue(""))
        assertNull(CaptchaProtocol.sanitizeValue("line1\nline2"))
        assertNull(CaptchaProtocol.sanitizeValue("line1\rline2"))
    }

    @Test
    fun errorValuesAlwaysCarryErrorPrefix() {
        assertEquals("error:timeout", CaptchaProtocol.errorValue("timeout"))
        assertEquals("error:cancelled", CaptchaProtocol.errorValue("error:cancelled"))
        assertEquals("error:bad line", CaptchaProtocol.errorValue("bad\nline"))
        assertFalse(CaptchaProtocol.errorValue("x".repeat(500)).length > 300)
    }

    @Test
    fun identifiesRequestAndProtocolLines() {
        assertTrue(CaptchaProtocol.isRequestLine("CAPTCHA_SOLVE|wv|https://vk.ru/c|tok"))
        assertTrue(CaptchaProtocol.isRequestLine("VK_AUTH_REQUIRED|$hash"))
        assertFalse(CaptchaProtocol.isRequestLine("CAPTCHA_RESULT|tok"))
        assertFalse(CaptchaProtocol.isRequestLine("TURN_CREDS|$hash|p"))
        assertTrue(CaptchaProtocol.isProtocolLine("TURN_CREDS|$hash|p"))
    }

    @Test
    fun failureMatcherCatchesOnlyFailedChecks() {
        assertTrue(CaptchaFailure.matches("капча не решена"))
        assertTrue(CaptchaFailure.matches("webview captcha failed: error:timeout"))
        assertTrue(CaptchaFailure.matches("Captcha chain failed"))
        assertFalse(CaptchaFailure.matches("VK просит капчу"))
        assertFalse(CaptchaFailure.matches("[КЛИЕНТ] Captcha: auto"))
        assertFalse(CaptchaFailure.matches("Smart Captcha решена"))
    }
}
