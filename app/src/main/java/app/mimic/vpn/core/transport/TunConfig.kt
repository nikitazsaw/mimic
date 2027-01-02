package app.mimic.vpn.core.transport

import android.os.ParcelFileDescriptor
import app.mimic.vpn.core.rovs.TunConf

data class TunRoute(
    val address: String,
    val prefixLength: Int,
)

data class TunAddress(
    val address: String,
    val prefixLength: Int,
)

/**
 * Итоговый набор параметров для [android.net.VpnService.Builder], полученный из
 * [TunConfig].
 *
 * Семейство адресов маршрутизируется через TUN только тогда, когда у интерфейса
 * есть адрес этого семейства (правило Rawline bg/VpnService.kt openTun: default
 * route добавляется только для семейства с адресом). Если IPv6-адреса нет, в
 * план не попадают ни IPv6-маршруты, ни IPv6-DNS-серверы, а allowFamily не
 * вызывается: Android сам блокирует IPv6 для VPN (RTN_UNREACHABLE ::/0 в
 * Vpn.java makeLinkProperties), поэтому IPv6 не утекает мимо VPN и не пропадает
 * в TUN, который не умеет IPv6. IPv6-маршрут или IPv6-DNS без IPv6-адреса,
 * наоборот, открыли бы семейство в обход туннеля.
 */
data class TunPlan(
    val addresses: List<TunAddress>,
    val routes: List<TunRoute>,
    val dnsServers: List<String>,
    val ipv6Enabled: Boolean,
    val excludedRoutes: List<TunRoute> = emptyList(),
)

/**
 * Параметры системного TUN-интерфейса для [android.net.VpnService.Builder].
 * Протоколы с динамической конфигурацией (RoVS) создают TUN после получения TUNCONF.
 * По умолчанию TUN IPv4-only, как в Rawline (vpnIpv6 = false и IPv4-only netstack
 * у релейных ядер): IPv6-семейство блокируется системой.
 */
data class TunConfig(
    val sessionName: String,
    val mtu: Int,
    val address: String,
    val prefixLength: Int,
    val dnsServers: List<String>,
    val routes: List<TunRoute>,
    val disallowOwnPackage: Boolean = true,
    val ipv6Address: String? = null,
    val ipv6PrefixLength: Int = DEFAULT_IPV6_PREFIX_LENGTH,
    val allowLan: Boolean = false,
) {
    /** Чистый расчёт адресов, маршрутов, DNS и исключений для Builder по правилам Rawline openTun. */
    fun plan(): TunPlan {
        val hasIpv6 = !ipv6Address.isNullOrBlank()
        val addresses = buildList {
            add(TunAddress(address, prefixLength))
            if (hasIpv6) add(TunAddress(ipv6Address!!, ipv6PrefixLength))
        }
        val ipv4Routes = routes.filter { !isIpv6Address(it.address) }
        val ipv6Routes = routes.filter { isIpv6Address(it.address) }
        val plannedRoutes = buildList {
            if (ipv4Routes.isNotEmpty()) {
                addAll(ipv4Routes)
            } else {
                add(TunRoute(IPV4_ANY, 0))
            }
            if (hasIpv6) {
                if (ipv6Routes.isNotEmpty()) {
                    addAll(ipv6Routes)
                } else {
                    add(TunRoute(IPV6_ANY, 0))
                }
            }
        }
        val plannedDns = if (hasIpv6) dnsServers else dnsServers.filter { !isIpv6Address(it) }
        val excludedRoutes = if (allowLan) {
            buildList {
                addAll(LAN_IPV4_EXCLUDES)
                if (hasIpv6) addAll(LAN_IPV6_EXCLUDES)
            }
        } else {
            emptyList()
        }
        return TunPlan(
            addresses = addresses,
            routes = plannedRoutes,
            dnsServers = plannedDns,
            ipv6Enabled = hasIpv6,
            excludedRoutes = excludedRoutes,
        )
    }

    companion object {
        const val DEFAULT_SESSION = "Mimic"
        const val DEFAULT_ADDRESS = "10.111.222.1"
        const val DEFAULT_PREFIX_LENGTH = 24
        const val DEFAULT_MTU = 1500
        const val DEFAULT_DNS_PRIMARY = "1.1.1.1"
        const val DEFAULT_DNS_SECONDARY = "8.8.8.8"

        const val IPV4_ANY = "0.0.0.0"
        const val IPV6_ANY = "::"
        const val DEFAULT_IPV6_ADDRESS = "fdfe:dcba:9876::1"
        const val DEFAULT_IPV6_PREFIX_LENGTH = 96

        /**
         * LAN-адреса, которые при allowLan идут мимо TUN (VpnService.Builder.excludeRoute,
         * API 33+). Multicast (224.0.0.0/4, ff00::/8) и link-local тоже исключены, как в
         * Rawline KillSwitch.kt.
         */
        val LAN_IPV4_EXCLUDES: List<TunRoute> = listOf(
            TunRoute("10.0.0.0", 8),
            TunRoute("172.16.0.0", 12),
            TunRoute("192.168.0.0", 16),
            TunRoute("169.254.0.0", 16),
            TunRoute("224.0.0.0", 4),
        )
        val LAN_IPV6_EXCLUDES: List<TunRoute> = listOf(TunRoute("ff00::", 8))

        const val ROVS_SESSION = "Mimic · RoVS"
        const val ROVS_MTU = 1500
        const val TOTS_SESSION = "Mimic · ToTS"
        const val JOREY_SESSION = "Mimic · Jorey"
        const val JOREY_MTU = 1400
        const val JOREY_ADDRESS = "10.66.67.12"
        const val MRTT_SESSION = "Mimic · MRTT"

        /** Числовой IPv6-адрес всегда содержит двоеточие, IPv4 — никогда. */
        fun isIpv6Address(address: String): Boolean = address.contains(':')

        fun default(): TunConfig = TunConfig(
            sessionName = DEFAULT_SESSION,
            mtu = DEFAULT_MTU,
            address = DEFAULT_ADDRESS,
            prefixLength = DEFAULT_PREFIX_LENGTH,
            dnsServers = listOf(DEFAULT_DNS_PRIMARY, DEFAULT_DNS_SECONDARY),
            routes = listOf(TunRoute(IPV4_ANY, 0)),
        )

        fun rovs(tunConf: TunConf): TunConfig {
            val dnsServers = tunConf.dnsServers
            return TunConfig(
                sessionName = ROVS_SESSION,
                mtu = ROVS_MTU,
                address = tunConf.ip,
                prefixLength = 32,
                dnsServers = dnsServers,
                routes = listOf(TunRoute(IPV4_ANY, 0)) + dnsServers.map { TunRoute(it, 32) },
            )
        }

        fun tots(virtualIpv4: String, mtu: Int): TunConfig = TunConfig(
            sessionName = TOTS_SESSION,
            mtu = mtu,
            address = virtualIpv4,
            prefixLength = 32,
            dnsServers = listOf(DEFAULT_DNS_PRIMARY, DEFAULT_DNS_SECONDARY),
            routes = listOf(TunRoute(IPV4_ANY, 0)),
        )

        fun mrtt(): TunConfig = TunConfig(
            sessionName = MRTT_SESSION,
            mtu = DEFAULT_MTU,
            address = DEFAULT_ADDRESS,
            prefixLength = DEFAULT_PREFIX_LENGTH,
            dnsServers = listOf(DEFAULT_DNS_PRIMARY, DEFAULT_DNS_SECONDARY),
            routes = listOf(TunRoute(IPV4_ANY, 0)),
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
                TunRoute(IPV4_ANY, 0),
                TunRoute(DEFAULT_DNS_PRIMARY, 32),
            ),
        )
    }
}

/** Создаёт TUN средствами VpnService; дескриптор остаётся во владении сервиса. */
fun interface TunProvider {
    fun establish(config: TunConfig): ParcelFileDescriptor
}
