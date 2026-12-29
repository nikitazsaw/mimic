package app.mimic.vpn.core.transport

import app.mimic.vpn.core.model.Protocol

enum class TransportStatus { STOPPED, STARTING, RUNNING, FAILED }

/**
 * Транспорт протокола: владеет соединением поверх уже созданного TUN-интерфейса.
 *
 * Сервис создаёт TUN через [android.net.VpnService.Builder], передаёт
 * [android.os.ParcelFileDescriptor] в [TransportFactory] и вызывает [start] при
 * подключении и [stop] при отключении. Дескриптор TUN остаётся во владении
 * сервиса: транспорт не должен его закрывать.
 */
interface Transport {
    val protocol: Protocol

    fun start()

    fun stop()

    fun status(): TransportStatus
}
