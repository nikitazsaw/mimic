package app.mimic.vpn.core.vpn

/**
 * Чистая логика автопереподключения VPN (без Android API, тестируется на JVM).
 *
 * Сценарий: VPN был в состоянии Connected, затем пропала опорная сеть или
 * сменилась сеть (Wi-Fi ↔ мобильный интернет). Если настройка autoReconnect
 * включена и пользователь не нажимал «Отключить», сервис переподключается с
 * тем же профилем: экспоненциальный backoff, не более [maxAttempts] попыток
 * подряд. Ручное отключение сбрасывает состояние и отменяет запланированную
 * попытку — после него автопереподключения не будет.
 */
data class AutoReconnectState(
    /** Соединение было установлено (Connected) и ещё не сброшено вручную. */
    val connected: Boolean = false,
    /** Пользователь (или система) отключил VPN вручную. */
    val userDisconnected: Boolean = false,
    /** Сколько попыток переподключения уже запрошено в этой серии. */
    val attempts: Int = 0,
    /** Следующая попытка запланирована по таймеру. */
    val pending: Boolean = false,
)

sealed interface AutoReconnectAction {
    /** Запланировать попытку [attempt] через [delayMs]. */
    data class Schedule(val attempt: Int, val delayMs: Long) : AutoReconnectAction

    /** Сеть вернулась, пока попытка ждала таймер — подключиться сразу. */
    data object ReconnectNow : AutoReconnectAction

    /** Отменить запланированную попытку. */
    data object Cancel : AutoReconnectAction

    /** Попытки исчерпаны или автопереподключение выключено. */
    data object GiveUp : AutoReconnectAction

    data object None : AutoReconnectAction
}

data class AutoReconnectStep(
    val state: AutoReconnectState,
    val action: AutoReconnectAction,
)

class AutoReconnectPolicy(
    val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    private val baseDelayMs: Long = DEFAULT_BASE_DELAY_MS,
    private val maxDelayMs: Long = DEFAULT_MAX_DELAY_MS,
) {

    /** Экспоненциальный backoff: base, 2·base, 4·base… с потолком [maxDelayMs]. */
    fun backoffMs(attempt: Int): Long {
        val safeAttempt = attempt.coerceAtLeast(1)
        var delay = baseDelayMs
        repeat(safeAttempt - 1) {
            if (delay >= maxDelayMs) return maxDelayMs
            delay *= 2
        }
        return delay.coerceAtMost(maxDelayMs)
    }

    /** Подключение установлено: серия попыток сбрасывается. */
    fun onConnected(state: AutoReconnectState): AutoReconnectStep =
        AutoReconnectStep(
            state.copy(connected = true, userDisconnected = false, attempts = 0, pending = false),
            AutoReconnectAction.None,
        )

    /** Ручное «Отключить» / отзыв VPN: никаких автопереподключений. */
    fun onUserDisconnected(state: AutoReconnectState): AutoReconnectStep =
        AutoReconnectStep(AutoReconnectState(userDisconnected = true), AutoReconnectAction.Cancel)

    /** Сеть пропала или сменилась, пока VPN был подключён. */
    fun onNetworkLost(state: AutoReconnectState, enabled: Boolean): AutoReconnectStep {
        if (!enabled || !state.connected || state.userDisconnected || state.pending) {
            return AutoReconnectStep(state, AutoReconnectAction.None)
        }
        return schedule(state, attempt = 1)
    }

    /** Появилась опорная сеть: если попытка уже ждёт таймер — не ждём. */
    fun onNetworkAvailable(state: AutoReconnectState, enabled: Boolean): AutoReconnectStep {
        if (!state.connected || state.userDisconnected) {
            return AutoReconnectStep(state, AutoReconnectAction.None)
        }
        if (!state.pending) return AutoReconnectStep(state, AutoReconnectAction.None)
        if (!enabled) {
            return AutoReconnectStep(AutoReconnectState(), AutoReconnectAction.Cancel)
        }
        return AutoReconnectStep(state, AutoReconnectAction.ReconnectNow)
    }

    /** Попытка переподключения не удалась. */
    fun onAttemptFailed(state: AutoReconnectState, enabled: Boolean): AutoReconnectStep {
        if (!enabled || !state.connected || state.userDisconnected) {
            return AutoReconnectStep(AutoReconnectState(), AutoReconnectAction.GiveUp)
        }
        val next = state.attempts + 1
        if (next > maxAttempts) {
            return AutoReconnectStep(AutoReconnectState(), AutoReconnectAction.GiveUp)
        }
        return schedule(state, next)
    }

    private fun schedule(state: AutoReconnectState, attempt: Int): AutoReconnectStep =
        AutoReconnectStep(
            state.copy(attempts = attempt, pending = true),
            AutoReconnectAction.Schedule(attempt, backoffMs(attempt)),
        )

    companion object {
        const val DEFAULT_MAX_ATTEMPTS = 3
        const val DEFAULT_BASE_DELAY_MS = 1_500L
        const val DEFAULT_MAX_DELAY_MS = 15_000L
    }
}
