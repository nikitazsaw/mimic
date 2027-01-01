package app.mimic.vpn.core.captcha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class CaptchaBridgeTest {

    private val hash = "abcdefghijklmnop"

    private class RecordingPresenter(private val available: Boolean = true) : CaptchaPresenter {
        val prompts = CopyOnWriteArrayList<CaptchaPrompt>()
        val dismissed = CopyOnWriteArrayList<String>()
        var done: ((String) -> Unit)? = null

        override fun present(prompt: CaptchaPrompt, done: (String) -> Unit): Boolean {
            prompts += prompt
            this.done = done
            return available
        }

        override fun dismiss(promptId: String) {
            dismissed += promptId
        }
    }

    private class Output {
        val lines = CopyOnWriteArrayList<String>()

        fun awaitLine(expected: String, timeoutMs: Long = 2_000L): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                if (lines.contains(expected)) return true
                Thread.sleep(10)
            }
            return lines.contains(expected)
        }

        fun awaitCount(count: Int, timeoutMs: Long = 2_000L): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                if (lines.size >= count) return true
                Thread.sleep(10)
            }
            return lines.size >= count
        }
    }

    @Test
    fun unnumberedCaptchaWritesResultToStdin() {
        val output = Output()
        val presenter = RecordingPresenter()
        val logs = CopyOnWriteArrayList<String>()
        val bridge = CaptchaBridge(
            client = CaptchaClient.QWDTT,
            writeLine = { output.lines += it },
            presenter = presenter,
            log = { message, _ -> logs += message },
        )
        assertTrue(bridge.accept("CAPTCHA_SOLVE|wv|https://vk.ru/captcha|session"))
        assertTrue(bridge.waiting)
        assertEquals(1, presenter.prompts.size)
        assertEquals(CaptchaClient.QWDTT, presenter.prompts[0].client)
        presenter.done!!.invoke("success-token")
        assertEquals(listOf("CAPTCHA_RESULT|success-token"), output.lines)
        assertFalse(bridge.waiting)
        assertEquals(1, presenter.dismissed.size)
        assertTrue(logs.none { it.contains("success-token") || it.contains("vk.ru") })
        bridge.close()
    }

    @Test
    fun numberedWdtPlusCaptchaKeepsRequestId() {
        val output = Output()
        val presenter = RecordingPresenter()
        val bridge = CaptchaBridge(
            client = CaptchaClient.WDTTPLUS,
            writeLine = { output.lines += it },
            presenter = presenter,
        )
        assertTrue(bridge.accept("CAPTCHA_SOLVE|req-7|auto|https://vk.com/captcha|session"))
        presenter.done!!.invoke("success-token")
        assertEquals(listOf("CAPTCHA_RESULT|req-7|success-token"), output.lines)
        bridge.close()
    }

    @Test
    fun vkAuthRequiredAnswersTurnCredsAndErrors() {
        val output = Output()
        val presenter = RecordingPresenter()
        val bridge = CaptchaBridge(
            client = CaptchaClient.CSQTT,
            writeLine = { output.lines += it },
            presenter = presenter,
        )
        assertTrue(bridge.accept("VK_AUTH_REQUIRED|$hash"))
        val prompt = presenter.prompts.single()
        assertEquals(CaptchaRequest.TurnCreds(hash), prompt.request)
        presenter.done!!.invoke("$hash|payload")
        assertEquals(listOf("TURN_CREDS|$hash|payload"), output.lines)

        assertTrue(bridge.accept("VK_AUTH_REQUIRED|$hash"))
        presenter.done!!.invoke("error:VK confirmation unavailable")
        assertEquals(
            listOf("TURN_CREDS|$hash|payload", "TURN_CREDS|error:VK confirmation unavailable"),
            output.lines,
        )
        bridge.close()
    }

    @Test
    fun garbageIsIgnoredAndMalformedProtocolLineIsConsumed() {
        val output = Output()
        val presenter = RecordingPresenter()
        val bridge = CaptchaBridge(
            client = CaptchaClient.QWDTT,
            writeLine = { output.lines += it },
            presenter = presenter,
        )
        assertFalse(bridge.accept("обычная строка лога"))
        assertFalse(bridge.accept("CAPTCHA_RESULT|token"))
        assertTrue(bridge.accept("CAPTCHA_SOLVE|wv|https://vk.ru/c"))
        assertTrue(bridge.accept("VK_AUTH_REQUIRED|short"))
        assertTrue(output.lines.isEmpty())
        assertTrue(presenter.prompts.isEmpty())
        assertFalse(bridge.waiting)
        bridge.close()
    }

    @Test
    fun invalidCaptchaAddressAnswersErrorWithoutUi() {
        val output = Output()
        val presenter = RecordingPresenter()
        val bridge = CaptchaBridge(
            client = CaptchaClient.QWDTT,
            writeLine = { output.lines += it },
            presenter = presenter,
        )
        assertTrue(bridge.accept("CAPTCHA_SOLVE|wv|http://evil.example/captcha|session"))
        assertEquals(listOf("CAPTCHA_RESULT|error:invalid captcha address"), output.lines)
        assertTrue(presenter.prompts.isEmpty())
        assertFalse(bridge.waiting)
        bridge.close()
    }

    @Test
    fun unavailablePresenterAnswersErrorInsteadOfHanging() {
        val output = Output()
        val presenter = RecordingPresenter(available = false)
        val bridge = CaptchaBridge(
            client = CaptchaClient.MRTT,
            writeLine = { output.lines += it },
            presenter = presenter,
        )
        assertTrue(bridge.accept("CAPTCHA_SOLVE|wv|https://vk.ru/captcha|session"))
        assertEquals(listOf("CAPTCHA_RESULT|error:VK confirmation unavailable"), output.lines)
        assertFalse(bridge.waiting)
        bridge.close()
    }

    @Test
    fun timeoutAnswersErrorAndDismissesUi() {
        val output = Output()
        val presenter = RecordingPresenter()
        val bridge = CaptchaBridge(
            client = CaptchaClient.QWDTT,
            writeLine = { output.lines += it },
            presenter = presenter,
            timeoutMs = 60L,
        )
        assertTrue(bridge.accept("CAPTCHA_SOLVE|wv|https://vk.ru/captcha|session"))
        assertTrue(bridge.waiting)
        assertTrue(output.awaitLine("CAPTCHA_RESULT|error:timeout"))
        assertFalse(bridge.waiting)
        assertEquals(1, presenter.dismissed.size)
        presenter.done!!.invoke("late-token")
        assertEquals(listOf("CAPTCHA_RESULT|error:timeout"), output.lines)
        bridge.close()
    }

    @Test
    fun closeDismissesPendingRequestAndIgnoresLaterLines() {
        val output = Output()
        val presenter = RecordingPresenter()
        val bridge = CaptchaBridge(
            client = CaptchaClient.QWDTT,
            writeLine = { output.lines += it },
            presenter = presenter,
            timeoutMs = 5_000L,
        )
        assertTrue(bridge.accept("CAPTCHA_SOLVE|wv|https://vk.ru/captcha|session"))
        val done = presenter.done!!
        bridge.close()
        assertFalse(bridge.waiting)
        assertEquals(1, presenter.dismissed.size)
        done("late-token")
        assertTrue(output.lines.isEmpty())
        assertTrue(bridge.accept("CAPTCHA_SOLVE|wv|https://vk.ru/captcha|session"))
        assertTrue(bridge.accept("VK_AUTH_REQUIRED|$hash"))
        assertEquals(1, presenter.prompts.size)
        assertTrue(output.lines.isEmpty())
    }

    @Test
    fun newRequestSupersedesPreviousWithoutAnsweringIt() {
        val output = Output()
        val presenter = RecordingPresenter()
        val bridge = CaptchaBridge(
            client = CaptchaClient.QWDTT,
            writeLine = { output.lines += it },
            presenter = presenter,
        )
        assertTrue(bridge.accept("CAPTCHA_SOLVE|wv|https://vk.ru/captcha|first"))
        val firstDone = presenter.done!!
        assertTrue(bridge.accept("VK_AUTH_REQUIRED|$hash"))
        assertEquals(1, presenter.dismissed.size)
        firstDone("late-token")
        assertTrue(output.lines.isEmpty())
        val secondDone = presenter.done!!
        secondDone("$hash|payload")
        assertEquals(listOf("TURN_CREDS|$hash|payload"), output.lines)
        bridge.close()
    }

    @Test
    fun userCancelIsRememberedForFollowingRequests() {
        val output = Output()
        val presenter = RecordingPresenter()
        val bridge = CaptchaBridge(
            client = CaptchaClient.QWDTT,
            writeLine = { output.lines += it },
            presenter = presenter,
        )
        assertTrue(bridge.accept("CAPTCHA_SOLVE|wv|https://vk.ru/captcha|first"))
        presenter.done!!.invoke("error:cancelled")
        assertEquals(listOf("CAPTCHA_RESULT|error:cancelled"), output.lines)
        assertTrue(bridge.accept("CAPTCHA_SOLVE|wv|https://vk.ru/captcha|second"))
        assertEquals(1, presenter.prompts.size)
        assertTrue(output.awaitLine("CAPTCHA_RESULT|error:cancelled"))
        assertEquals(2, output.lines.size)
        bridge.close()
    }

    @Test
    fun invalidResultValueBecomesProtocolError() {
        val output = Output()
        val presenter = RecordingPresenter()
        val bridge = CaptchaBridge(
            client = CaptchaClient.WDTTPLUS,
            writeLine = { output.lines += it },
            presenter = presenter,
        )
        assertTrue(bridge.accept("CAPTCHA_SOLVE|req-1|wv|https://vk.ru/captcha|session"))
        presenter.done!!.invoke("line1\nline2")
        assertEquals(listOf("CAPTCHA_RESULT|req-1|error:invalid result"), output.lines)

        assertTrue(bridge.accept("CAPTCHA_SOLVE|req-2|wv|https://vk.ru/captcha|session"))
        presenter.done!!.invoke("t".repeat(CaptchaProtocol.MAX_RESULT_LENGTH + 1))
        assertEquals(
            listOf(
                "CAPTCHA_RESULT|req-1|error:invalid result",
                "CAPTCHA_RESULT|req-2|error:invalid result",
            ),
            output.lines,
        )
        bridge.close()
    }
}
