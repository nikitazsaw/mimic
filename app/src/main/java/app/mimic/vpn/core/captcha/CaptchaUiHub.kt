package app.mimic.vpn.core.captcha

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Связывает фоновые адаптеры (через [CaptchaBridge]) с UI приложения.
 * Одновременно показывается один запрос: новый заменяет предыдущий.
 */
class CaptchaUiHub : CaptchaPresenter {
    private val lock = Any()
    private val _prompt = MutableStateFlow<CaptchaPrompt?>(null)
    val prompt: StateFlow<CaptchaPrompt?> = _prompt.asStateFlow()
    private var activeId: String? = null
    private var activeDone: ((String) -> Unit)? = null

    /** Уведомление о смене запроса (показ/скрытие уведомления). */
    @Volatile
    var onPromptChanged: ((CaptchaPrompt?) -> Unit)? = null

    override fun present(prompt: CaptchaPrompt, done: (String) -> Unit): Boolean {
        synchronized(lock) {
            activeId = prompt.id
            activeDone = done
            _prompt.value = prompt
        }
        notifyChanged()
        return true
    }

    override fun dismiss(promptId: String) {
        var cleared = false
        synchronized(lock) {
            if (activeId == promptId) {
                activeId = null
                activeDone = null
            }
            if (_prompt.value?.id == promptId) {
                _prompt.value = null
                cleared = true
            }
        }
        if (cleared) notifyChanged()
    }

    /** Ответ пользователя (токен или `error:...`); передаётся в мост. */
    fun submit(promptId: String, value: String) {
        val done: ((String) -> Unit)?
        var cleared = false
        synchronized(lock) {
            if (activeId != promptId) return
            done = activeDone
            activeId = null
            activeDone = null
            if (_prompt.value?.id == promptId) {
                _prompt.value = null
                cleared = true
            }
        }
        if (cleared) notifyChanged()
        done?.invoke(value)
    }

    fun cancel(promptId: String) = submit(promptId, "error:cancelled")

    /** Сброс при остановке VPN: окно закрывается без ответа ядру. */
    fun clear() {
        var cleared = false
        synchronized(lock) {
            activeId = null
            activeDone = null
            if (_prompt.value != null) {
                _prompt.value = null
                cleared = true
            }
        }
        if (cleared) notifyChanged()
    }

    private fun notifyChanged() {
        val listener = onPromptChanged ?: return
        val current = _prompt.value
        runCatching { listener(current) }
    }
}
