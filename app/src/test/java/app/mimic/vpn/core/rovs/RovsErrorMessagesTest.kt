package app.mimic.vpn.core.rovs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RovsErrorMessagesTest {

    @Test
    fun mapsAuthenticationErrors() {
        assertEquals(
            RovsErrorMessages.INVALID_PASSWORD,
            RovsErrorMessages.fatalError("authentication_rejected", "FATAL_AUTH: invalid password"),
        )
        assertEquals(
            RovsErrorMessages.INVALID_PASSWORD,
            RovsErrorMessages.fatalError("", "FATAL_AUTH: неверный пароль"),
        )
        assertEquals(
            RovsErrorMessages.PASSWORD_EXPIRED,
            RovsErrorMessages.fatalError("authentication_rejected", "срок действия пароля истёк"),
        )
        assertEquals(
            RovsErrorMessages.ACCOUNT_DEACTIVATED,
            RovsErrorMessages.fatalError("authentication_rejected", "аккаунт деактивирован"),
        )
    }

    @Test
    fun mapsProtocolCaptchaAndGenericErrors() {
        assertEquals(
            RovsErrorMessages.PROTOCOL_MISMATCH,
            RovsErrorMessages.fatalError("", "FATAL_PROTOCOL: version mismatch"),
        )
        assertEquals(
            RovsErrorMessages.CAPTCHA_REQUIRED,
            RovsErrorMessages.fatalError("captcha_required", "captcha needed"),
        )
        assertEquals(
            "Сервер недоступен",
            RovsErrorMessages.fatalError("network", "Сервер недоступен"),
        )
        assertEquals(
            RovsErrorMessages.UNKNOWN_CORE_ERROR,
            RovsErrorMessages.fatalError("", "   "),
        )
    }

    @Test
    fun formatsCallUnavailableAndExit() {
        val message = RovsErrorMessages.callUnavailable("a1b2c3d4e5f60718293a4b5c6d7e8f90", 951)
        assertTrue(message.startsWith(RovsErrorMessages.CALL_UNAVAILABLE))
        assertTrue(message.contains("a1b2c3d4e5f60718293a4b5c6d7e8f90"))
        assertTrue(message.contains("951"))
        assertTrue(RovsErrorMessages.processExited(3).contains("3"))
    }
}
