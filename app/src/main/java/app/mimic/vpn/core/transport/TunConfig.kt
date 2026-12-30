package app.mimic.vpn.core.transport

import android.os.ParcelFileDescriptor
import app.mimic.vpn.core.rovs.TunConf

data class TunRoute(
    val address: String,
    val prefixLength: Int,
)

/**
 * Параметры системного TUN-интерфейса для [android.net.VpnService.Builder].
 * Протоколы с динамической конфигурацией (RoVS) создают TUN после получения TUNCONF.
 */
data class TunConfig(
    val sessionName: String,
    val mtu: Int,
    val address: String,
    val prefixLength: Int,
    val dnsServers: List<String>,
    val routes: List<TunRoute>,
    val disallowOwnPackage: Boolean = true,
) {
    companion object {
        const val DEFAULT_SESSION = "Mimic"
        const val DEFAULT_ADDRESS = "10.111.222.1"
        const val DEFAULT_PREFIX_LENGTH = 24
        const val DEFAULT_MTU = 1500
        const val DEFAULT_DNS_PRIMARY = "1.1.1.1"
        const val DEFAULT_DNS_SECONDARY = "8.8.8.8"

        const val ROVS_SESSION = "Mimic · RoVS"
        const val ROVS_MTU = 1040
        const val TOTS_SESSION = "Mimic · ToTS"
        const val JOREY_SESSION = "Mimic · Jorey"
        const val JOREY_MTU = 1400
        const val JOREY_ADDRESS = "10.66.67.12"
        const val MRTT_SESSION = "Mimic · MRTT"

        fun default(): TunConfig = TunConfig(
            sessionName = DEFAULT_SESSION,
            mtu = DEFAULT_MTU,
            address = DEFAULT_ADDRESS,
            prefixLength = DEFAULT_PREFIX_LENGTH,
            dnsServers = listOf(DEFAULT_DNS_PRIMARY, DEFAULT_DNS_SECONDARY),
            routes = listOf(TunRoute("0.0.0.0", 0)),
        )

        fun rovs(tunConf: TunConf): TunConfig = TunConfig(
            sessionName = ROVS_SESSION,
            mtu = ROVS_MTU,
            address = tunConf.ip,
            prefixLength = 32,
            dnsServers = listOf(tunConf.dns),
            routes = listOf(
                TunRoute("0.0.0.0", 0),
                TunRoute(tunConf.dns, 32),
            ),
        )

        fun tots(virtualIpv4: String, mtu: Int): TunConfig = TunConfig(
            sessionName = TOTS_SESSION,
            mtu = mtu,
            address = virtualIpv4,
            prefixLength = 32,
            dnsServers = listOf(DEFAULT_DNS_PRIMARY, DEFAULT_DNS_SECONDARY),
            routes = listOf(TunRoute("0.0.0.0", 0)),
        )

        fun mrtt(): TunConfig = TunConfig(
            sessionName = MRTT_SESSION,
            mtu = DEFAULT_MTU,
            address = DEFAULT_ADDRESS,
            prefixLength = DEFAULT_PREFIX_LENGTH,
            dnsServers = listOf(DEFAULT_DNS_PRIMARY, DEFAULT_DNS_SECONDARY),
            routes = listOf(TunRoute("0.0.0.0", 0)),
        )

        /**
         * Статичный TUN для Jorey: адрес условный, DNS один (ядро tun2proxy
         * резолвит DNS через TCP на 1.1.1.1), IPv6 выключен.
         */
        fun jorey(): TunConfig = TunConfig(
            sessionName = JOREY_SESSION,
            mtu = JOREY_MTU,
            address = JOREY_ADDRESS,
            prefixLength = 32,
            dnsServers = listOf(DEFAULT_DNS_PRIMARY),
            routes = listOf(
                TunRoute("0.0.0.0", 0),
                TunRoute(DEFAULT_DNS_PRIMARY, 32),
            ),
        )
    }
}

/** Создаёт TUN средствами VpnService; дескриптор остаётся во владении сервиса. */
fun interface TunProvider {
    fun establish(config: TunConfig): ParcelFileDescriptor
}
