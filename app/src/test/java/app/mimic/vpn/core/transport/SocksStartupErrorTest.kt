package app.mimic.vpn.core.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SocksStartupErrorTest {

    private fun message(
        failure: String? = null,
        lastLine: String? = null,
        processExit: Int? = null,
    ) = socksStartupError(
        failure = failure,
        lastCoreErrorLine = lastLine,
        processExit = processExit,
        processExitedMessage = { "Ядро завершилось (код $it)" },
        timeoutMessage = SOCKS_START_TIMEOUT_MESSAGE,
    )

    @Test
    fun fatalFailureBeatsCoreLineAndTimeout() {
        assertEquals(
            "Неверный пароль подключения",
            message(failure = "Неверный пароль подключения", lastLine = "WRAP_AUTH_TIMEOUT", processExit = 1),
        )
    }

    @Test
    fun meaningfulCoreLineIsShownInsteadOfTimeout() {
        assertEquals("WRAP_AUTH_TIMEOUT", message(lastLine = "WRAP_AUTH_TIMEOUT"))
        assertEquals(
            "WRAP_AUTH_TIMEOUT",
            message(lastLine = "WRAP_AUTH_TIMEOUT", processExit = -1),
        )
    }

    @Test
    fun processExitIsReportedWhenNoCoreLine() {
        assertEquals("Ядро завершилось (код 1)", message(processExit = 1))
    }

    @Test
    fun timeoutFallbackIsRussianAndNeverASocketException() {
        val text = message()
        assertEquals(SOCKS_START_TIMEOUT_MESSAGE, text)
        assertTrue(text.contains("Ядро не подняло туннель"))
        assertFalse(text.contains("ECONNREFUSED"))
        assertFalse(text.contains("isConnected failed"))
    }

    @Test
    fun blankLinesAreIgnored() {
        assertEquals("Ядро завершилось (код 7)", message(failure = " ", lastLine = "", processExit = 7))
        assertEquals(SOCKS_START_TIMEOUT_MESSAGE, message(failure = null, lastLine = "   "))
    }

    @Test
    fun problemLinePredicateMatchesCoreFailures() {
        assertTrue(isCoreProblemLine("WRAP_AUTH_TIMEOUT"))
        assertTrue(isCoreProblemLine("thread 'main' panicked: wrong password"))
        assertTrue(isCoreProblemLine("ERROR: dial tcp: connection refused"))
        assertTrue(isCoreProblemLine("Ошибка проверки VK"))
        assertFalse(isCoreProblemLine("worker 1 started"))
        assertFalse(isCoreProblemLine("DTLS handshake ok"))
    }
}
