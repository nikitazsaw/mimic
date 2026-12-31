package app.mimic.vpn.core.transport

import android.content.Context
import android.net.ConnectivityManager

/**
 * DNS-резолверы активной сети телефона в формате `host:53` — как
 * `DnsTunnel.systemResolvers()` в референсе: ядра получают в `network_dns`
 * резолверы текущей сети (мобильной или Wi-Fi), а не зашитые адреса.
 */
object SystemResolvers {
    fun resolve(context: Context): List<String> = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        val network = cm.activeNetwork ?: return emptyList()
        val props = cm.getLinkProperties(network) ?: return emptyList()
        props.dnsServers.mapNotNull { address ->
            val host = address.hostAddress?.substringBefore('%') ?: return@mapNotNull null
            Hosts.displayAddress(host, 53)
        }
    }.getOrDefault(emptyList())
}
