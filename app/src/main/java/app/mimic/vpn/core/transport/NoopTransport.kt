package app.mimic.vpn.core.transport

import android.os.ParcelFileDescriptor
import app.mimic.vpn.core.model.Protocol
import java.util.concurrent.atomic.AtomicReference

/**
 * Заглушка транспорта: удерживает TUN-дескриптор и переключает статус,
 * но не передаёт трафик. Нужна, чтобы цикл Connect/Disconnect работал
 * end-to-end до подключения нативных клиентов протоколов.
 */
class NoopTransport(
    override val protocol: Protocol,
    private val tunFd: ParcelFileDescriptor,
) : Transport {

    private val state = AtomicReference(TransportStatus.STOPPED)

    override fun start() {
        check(tunFd.fileDescriptor.valid()) { "TUN-дескриптор уже закрыт" }
        state.set(TransportStatus.RUNNING)
    }

    override fun stop() {
        state.set(TransportStatus.STOPPED)
    }

    override fun status(): TransportStatus = state.get()
}
