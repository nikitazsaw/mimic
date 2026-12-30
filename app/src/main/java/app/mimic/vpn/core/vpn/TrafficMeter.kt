package app.mimic.vpn.core.vpn

/** Суммарные счётчики и скорости, посчитанные по двум соседним замерам. */
data class TrafficRate(
    val rx: Long = 0L,
    val tx: Long = 0L,
    val rxSpeed: Long = 0L,
    val txSpeed: Long = 0L,
)

/**
 * Переводит последовательные абсолютные счётчики (байты) в скорости (байт/с).
 * Первый замер, уменьшение счётчиков (сброс/смена источника) и нулевой интервал
 * дают скорость 0, чтобы на экране не появлялись отрицательные или скачущие значения.
 */
class TrafficMeter {

    private var lastRx = -1L
    private var lastTx = -1L
    private var lastAt = -1L

    /** Забывает предыдущий замер: следующий sample() вернёт скорость 0. */
    fun reset() {
        lastRx = -1L
        lastTx = -1L
        lastAt = -1L
    }

    fun sample(rx: Long, tx: Long, nowMs: Long): TrafficRate {
        val safeRx = rx.coerceAtLeast(0L)
        val safeTx = tx.coerceAtLeast(0L)
        val first = lastRx < 0L || lastTx < 0L || lastAt < 0L || nowMs <= lastAt ||
            safeRx < lastRx || safeTx < lastTx
        if (first) {
            lastRx = safeRx
            lastTx = safeTx
            lastAt = nowMs
            return TrafficRate(rx = safeRx, tx = safeTx)
        }
        val elapsed = nowMs - lastAt
        val rxSpeed = (safeRx - lastRx) * 1000L / elapsed
        val txSpeed = (safeTx - lastTx) * 1000L / elapsed
        lastRx = safeRx
        lastTx = safeTx
        lastAt = nowMs
        return TrafficRate(rx = safeRx, tx = safeTx, rxSpeed = rxSpeed, txSpeed = txSpeed)
    }
}
