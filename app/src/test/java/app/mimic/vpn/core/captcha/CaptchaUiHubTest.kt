package app.mimic.vpn.core.captcha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class CaptchaUiHubTest {

    private val prompt = CaptchaPrompt(
        id = "prompt-1",
        request = CaptchaRequest.Captcha(
            nativeId = null,
            mode = "wv",
            uri = "https://vk.ru/captcha",
            token = "session",
        ),
        client = CaptchaClient.QWDTT,
    )

    @Test
    fun bridgeDeliversAnswerThroughHubAndClearsPrompt() {
        val lines = CopyOnWriteArrayList<String>()
        val hub = CaptchaUiHub()
        val notifications = CopyOnWriteArrayList<CaptchaPrompt?>()
        hub.onPromptChanged = { notifications += it }
        val bridge = CaptchaBridge(
            client = CaptchaClient.QWDTT,
            writeLine = { lines += it },
            presenter = hub,
        )
        assertTrue(bridge.accept("CAPTCHA_SOLVE|wv|https://vk.ru/captcha|session"))
        val active = hub.prompt.value!!
        assertTrue(active.id.isNotEmpty())
        assertTrue(bridge.waiting)
        hub.submit(active.id, "success-token")
        assertEquals(listOf("CAPTCHA_RESULT|success-token"), lines)
        assertNull(hub.prompt.value)
        assertTrue(!bridge.waiting)
        assertTrue(notifications.any { it != null })
        assertTrue(notifications.last() == null)
        bridge.close()
    }

    @Test
    fun cancelSendsCancelledAndClearDropsWithoutAnswer() {
        val lines = CopyOnWriteArrayList<String>()
        val hub = CaptchaUiHub()
        val bridge = CaptchaBridge(
            client = CaptchaClient.QWDTT,
            writeLine = { lines += it },
            presenter = hub,
        )
        assertTrue(bridge.accept("CAPTCHA_SOLVE|wv|https://vk.ru/captcha|first"))
        val first = hub.prompt.value!!
        hub.cancel(first.id)
        assertEquals(listOf("CAPTCHA_RESULT|error:cancelled"), lines)
        assertNull(hub.prompt.value)

        hub.clear()
        assertNull(hub.prompt.value)
        bridge.close()
    }

    @Test
    fun dismissOnlyRemovesMatchingPrompt() {
        val hub = CaptchaUiHub()
        var received: String? = null
        hub.present(prompt) { received = it }
        hub.dismiss("other")
        assertEquals(prompt, hub.prompt.value)
        hub.dismiss(prompt.id)
        assertNull(hub.prompt.value)
        hub.submit(prompt.id, "late")
        assertNull(received)
    }
}
