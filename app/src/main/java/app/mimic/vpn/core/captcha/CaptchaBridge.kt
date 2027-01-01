package app.mimic.vpn.core.captcha

import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

data class CaptchaPrompt(
    val id: String,
    val request: CaptchaRequest,
    val client: CaptchaClient,
)

/** Приёмник запросов подтверждения VK для UI. */
interface CaptchaPresenter {
    /**
     * Показывает запрос пользователю. Результат (токен, значение TURN_CREDS или
     * `error:...`) передаётся в [done] ровно один раз. false — окно открыть нельзя.
     */
    fun present(prompt: CaptchaPrompt, done: (String) -> Unit): Boolean

    /** Убирает окно запроса [promptId], не вызывая [done]. */
    fun dismiss(promptId: String)
}

object UnavailableCaptchaPresenter : CaptchaPresenter {
    override fun present(prompt: CaptchaPrompt, done: (String) -> Unit): Boolean = false
    override fun dismiss(promptId: String) = Unit
}

/**
 * Мост капчи для одного запущенного ядра: разбирает строки
 * `CAPTCHA_SOLVE|...` и `VK_AUTH_REQUIRED|...` из stdout, показывает запрос
 * через [presenter] и пишет ответ в stdin через [writeLine]. Потокобезопасен;
 * при [close] ожидание и таймер отменяются, окно закрывается.
 */
class CaptchaBridge(
    private val client: CaptchaClient,
    private val writeLine: (String) -> Unit,
    private val presenter: CaptchaPresenter = UnavailableCaptchaPresenter,
    private val log: (String, Boolean) -> Unit = { _, _ -> },
    private val timeoutMs: Long = client.visibleTimeoutMs,
) : AutoCloseable {

    private val lock = Any()
    private var closed = false
    private var cancelledByUser = false
    private var activeId: String? = null
    private var activeRequest: CaptchaRequest? = null
    private var activeTimer: ScheduledFuture<*>? = null

    val waiting: Boolean
        get() = synchronized(lock) { !closed && activeId != null }

    /**
     * Принимает строку stdout ядра. Возвращает true для строк протокола капчи
     * (их не нужно писать в лог как обычные сообщения ядра).
     */
    fun accept(line: String): Boolean {
        val text = line.trim()
        if (!CaptchaProtocol.isRequestLine(text)) return false
        val request = CaptchaProtocol.parse(text, client) ?: return true

        val id = UUID.randomUUID().toString()
        var previousId: String? = null
        var rejectedByUser = false
        synchronized(lock) {
            if (closed) return true
            previousId = activeId
            activeId = null
            activeRequest = null
            activeTimer?.cancel(false)
            activeTimer = null
            rejectedByUser = cancelledByUser
        }
        previousId?.let { presenter.dismiss(it) }

        if (rejectedByUser) {
            CaptchaProtocol.answer(request, "error:cancelled")?.let(::send)
            return true
        }
        if (request is CaptchaRequest.Captcha && !CaptchaAddressPolicy.allowed(request.uri)) {
            log("Некорректный адрес страницы капчи VK", true)
            CaptchaProtocol.answer(request, "error:invalid captcha address")?.let(::send)
            return true
        }

        synchronized(lock) {
            if (closed) return true
            activeId = id
            activeRequest = request
            activeTimer = scheduler.schedule(
                { timeout(id) },
                timeoutMs.coerceAtLeast(1L),
                TimeUnit.MILLISECONDS,
            )
        }
        log(
            when (request) {
                is CaptchaRequest.TurnCreds ->
                    "Требуется подтверждение VK для получения TURN-кредов — откройте Mimic"

                is CaptchaRequest.Captcha ->
                    "Требуется подтверждение VK (капча) — откройте Mimic и пройдите проверку"
            },
            false,
        )

        val shown = runCatching {
            presenter.present(CaptchaPrompt(id, request, client)) { value -> respond(id, value) }
        }.getOrDefault(false)
        if (!shown) {
            log("Не удалось открыть окно подтверждения VK", true)
            respond(id, "error:VK confirmation unavailable")
        } else {
            val stillActive = synchronized(lock) { !closed && activeId == id }
            if (!stillActive) presenter.dismiss(id)
        }
        return true
    }

    private fun timeout(id: String) {
        val active = synchronized(lock) { !closed && activeId == id }
        if (!active) return
        log("Подтверждение VK не пройдено: истекло время ожидания", true)
        respond(id, "error:timeout")
    }

    private fun respond(id: String, rawValue: String) {
        var output: String? = null
        var value: String? = null
        synchronized(lock) {
            if (closed || activeId != id) return
            val request = activeRequest
            activeId = null
            activeRequest = null
            activeTimer?.cancel(false)
            activeTimer = null
            val safe = CaptchaProtocol.sanitizeValue(rawValue)
                ?: CaptchaProtocol.errorValue("invalid result")
            value = safe
            output = if (request != null) CaptchaProtocol.answer(request, safe) else null
            if (rawValue == "error:cancelled") cancelledByUser = true
        }
        val line = output ?: return
        send(line)
        presenter.dismiss(id)
        val result = value.orEmpty()
        when {
            result == "error:cancelled" -> log("Подтверждение VK отменено", false)
            result.startsWith("error:") -> log("Подтверждение VK не получено: ${describeError(result)}", true)
            else -> log("Подтверждение VK получено", false)
        }
    }

    private fun send(line: String) {
        runCatching { writeLine(line) }
    }

    override fun close() {
        var id: String? = null
        synchronized(lock) {
            if (closed) return
            closed = true
            id = activeId
            activeId = null
            activeRequest = null
            activeTimer?.cancel(false)
            activeTimer = null
        }
        id?.let { presenter.dismiss(it) }
    }

    private companion object {
        val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "mimic-captcha-timer").apply { isDaemon = true }
        }

        fun describeError(value: String): String = when (value) {
            "error:timeout" -> "истекло время ожидания"
            "error:cancelled" -> "отменено пользователем"
            "error:VK confirmation unavailable" -> "окно подтверждения недоступно"
            "error:invalid captcha address" -> "некорректный адрес капчи"
            "error:invalid result" -> "некорректный результат"
            else -> "ошибка проверки VK"
        }
    }
}
