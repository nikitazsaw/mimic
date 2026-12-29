package app.mimic.vpn.core.transport

import android.content.Context
import android.os.ParcelFileDescriptor
import app.mimic.vpn.MimicApplication
import app.mimic.vpn.core.data.AndroidKeystoreSecretCipher
import app.mimic.vpn.core.data.RovsProfileException
import app.mimic.vpn.core.data.RovsProfileStore
import app.mimic.vpn.core.log.LogRepository
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.rovs.RovsErrorMessages
import java.io.IOException

/**
 * Точка расширения для подключения нативных клиентов протоколов.
 *
 * RoVS получает собственный адаптер [RovsAdapter]: TUN для него создаётся
 * после события CONFIG/TUNCONF через [TunProvider], а не заранее. Для остальных
 * протоколов пока возвращается [NoopTransport], удерживающий TUN.
 */
object TransportFactory {

    fun create(
        context: Context,
        protocol: Protocol,
        tunFd: ParcelFileDescriptor,
        logs: LogRepository,
    ): Transport = when (protocol) {
        Protocol.ROVS -> throw IllegalArgumentException(
            "Для RoVS TUN создаётся после CONFIG; используйте createRovs",
        )

        else -> NoopTransport(protocol, tunFd)
    }

    fun createRovs(
        context: Context,
        config: String?,
        logs: LogRepository,
        tunProvider: TunProvider,
    ): Transport {
        val app = context.applicationContext as? MimicApplication
        val store = app?.container?.rovsProfiles ?: RovsProfileStore(AndroidKeystoreSecretCipher())
        val rovConfig = try {
            store.decode(config.orEmpty())
        } catch (e: RovsProfileException) {
            throw IOException(e.message ?: RovsErrorMessages.PROFILE_CORRUPT, e)
        }
        return RovsAdapter(context = context, config = rovConfig, logs = logs, tunProvider = tunProvider)
    }
}
