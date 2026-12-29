package app.mimic.vpn.core.vpn

import app.mimic.vpn.core.model.ConnectionState
import app.mimic.vpn.core.model.Protocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class VpnStatus(
    val state: ConnectionState = ConnectionState.Disconnected,
    val protocol: Protocol? = null,
    val connectedAt: Long? = null,
    val error: String? = null,
)

/**
 * Состояние VPN в пределах процесса: сервис пишет, ViewModel и уведомление читают.
 * При смерти процесса сервис и TUN закрываются системой, поэтому состояние
 * сбрасывается в Disconnected.
 */
object VpnStatusStore {

    private val _status = MutableStateFlow(VpnStatus())
    val status: StateFlow<VpnStatus> = _status.asStateFlow()

    fun setConnecting(protocol: Protocol) {
        _status.value = VpnStatus(state = ConnectionState.Connecting, protocol = protocol)
    }

    fun setConnected(protocol: Protocol, connectedAt: Long) {
        _status.value = VpnStatus(
            state = ConnectionState.Connected,
            protocol = protocol,
            connectedAt = connectedAt,
        )
    }

    fun setError(message: String, protocol: Protocol?) {
        _status.value = VpnStatus(
            state = ConnectionState.Error,
            protocol = protocol,
            error = message,
        )
    }

    fun setDisconnected() {
        _status.value = VpnStatus()
    }
}
