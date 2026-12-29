package app.mimic.vpn.core.vpn

import android.os.SystemClock
import app.mimic.vpn.core.model.ConnectionState
import app.mimic.vpn.core.model.Protocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class VpnTraffic(
    val active: Int = 0,
    val bytesUp: Long = 0L,
    val bytesDown: Long = 0L,
)

data class VpnStatus(
    val state: ConnectionState = ConnectionState.Disconnected,
    val protocol: Protocol? = null,
    val connectedAt: Long? = null,
    val error: String? = null,
    val traffic: VpnTraffic? = null,
)

/**
 * Состояние VPN в пределах процесса: сервис пишет, ViewModel и уведомление читают.
 * При смерти процесса сервис и TUN закрываются системой, поэтому состояние
 * сбрасывается в Disconnected.
 */
object VpnStatusStore {

    private const val TRAFFIC_THROTTLE_MS = 1_000L
    private var lastTrafficUpdateAt = 0L

    private val _status = MutableStateFlow(VpnStatus())
    val status: StateFlow<VpnStatus> = _status.asStateFlow()

    @Synchronized
    fun setConnecting(protocol: Protocol) {
        lastTrafficUpdateAt = 0L
        _status.value = VpnStatus(state = ConnectionState.Connecting, protocol = protocol)
    }

    @Synchronized
    fun setConnected(protocol: Protocol, connectedAt: Long) {
        lastTrafficUpdateAt = 0L
        _status.value = VpnStatus(
            state = ConnectionState.Connected,
            protocol = protocol,
            connectedAt = connectedAt,
        )
    }

    /**
     * Обновляет счётчики трафика RoVS (событие STATS), не чаще раза в секунду.
     * Принимается только для активного подключённого протокола.
     */
    @Synchronized
    fun updateTraffic(protocol: Protocol, active: Int, bytesUp: Long, bytesDown: Long) {
        val current = _status.value
        if (current.state != ConnectionState.Connected || current.protocol != protocol) return
        val now = SystemClock.elapsedRealtime()
        if (current.traffic != null && now - lastTrafficUpdateAt < TRAFFIC_THROTTLE_MS) return
        lastTrafficUpdateAt = now
        _status.value = current.copy(
            traffic = VpnTraffic(
                active = active.coerceAtLeast(0),
                bytesUp = bytesUp.coerceAtLeast(0L),
                bytesDown = bytesDown.coerceAtLeast(0L),
            ),
        )
    }

    @Synchronized
    fun setError(message: String, protocol: Protocol?) {
        lastTrafficUpdateAt = 0L
        _status.value = VpnStatus(
            state = ConnectionState.Error,
            protocol = protocol,
            error = message,
        )
    }

    @Synchronized
    fun setDisconnected() {
        lastTrafficUpdateAt = 0L
        _status.value = VpnStatus()
    }
}
