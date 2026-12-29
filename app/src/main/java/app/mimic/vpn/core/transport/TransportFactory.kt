package app.mimic.vpn.core.transport

import android.content.Context
import android.os.ParcelFileDescriptor
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.model.Protocol

/**
 * Точка расширения для подключения нативных клиентов протоколов.
 *
 * Когда бинарник протокола добавлен в `jniLibs`, здесь появляется транспорт,
 * который запускает его через [TunFdSocket.startChild] и следит за процессом;
 * пока для всех протоколов возвращается [NoopTransport].
 */
object TransportFactory {

    fun create(
        context: Context,
        protocol: Protocol,
        tunFd: ParcelFileDescriptor,
        logs: LogRepository,
    ): Transport = NoopTransport(protocol, tunFd)
}
