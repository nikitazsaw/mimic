package app.mimic.vpn.core.transport

import app.mimic.vpn.core.rovs.TunConf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TunConfigPlanTest {

    private fun ipv6Entries(routes: List<TunRoute>) = routes.filter { it.address.contains(':') }

    private fun ipv6Dns(servers: List<String>) = servers.filter { it.contains(':') }

    @Test
    fun defaultConfigIsIpv4OnlySoAndroidBlocksIpv6() {
        val plan = TunConfig.default().plan()
        assertEquals(listOf(TunAddress("10.111.222.1", 24)), plan.addresses)
        assertEquals(listOf(TunRoute("0.0.0.0", 0)), plan.routes)
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), plan.dnsServers)
        assertFalse(plan.ipv6Enabled)
        // Ни IPv6-маршрута, ни IPv6-DNS без IPv6-адреса: иначе Android открыл бы
        // IPv6-семейство в обход TUN (утечка) или отправил бы его в IPv4-only TUN.
        assertTrue(ipv6Entries(plan.routes).isEmpty())
        assertTrue(ipv6Dns(plan.dnsServers).isEmpty())
    }

    @Test
    fun rovsConfigPlanKeepsTunConfAddressDnsAndRoutes() {
        val tunConf = TunConf(ip = "10.66.67.2", dns = "1.1.1.1", suffix = "stream-v2")
        val plan = TunConfig.rovs(tunConf).plan()
        assertEquals(listOf(TunAddress("10.66.67.2", 32)), plan.addresses)
        assertEquals(listOf(TunRoute("0.0.0.0", 0), TunRoute("1.1.1.1", 32)), plan.routes)
        assertEquals(listOf("1.1.1.1"), plan.dnsServers)
        assertFalse(plan.ipv6Enabled)
    }

    @Test
    fun totsConfigPlanKeepsVirtualIpMtuAndDns() {
        val config = TunConfig.tots("10.66.67.5", 1400)
        assertEquals("10.66.67.5", config.address)
        assertEquals(32, config.prefixLength)
        assertEquals(1400, config.mtu)
        val plan = config.plan()
        assertEquals(listOf(TunAddress("10.66.67.5", 32)), plan.addresses)
        assertEquals(listOf(TunRoute("0.0.0.0", 0)), plan.routes)
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), plan.dnsServers)
        assertFalse(plan.ipv6Enabled)
    }

    @Test
    fun joreyConfigPlanKeepsSingleDnsAndHostRoute() {
        val plan = TunConfig.jorey().plan()
        assertEquals(listOf(TunAddress("10.66.67.12", 32)), plan.addresses)
        assertEquals(listOf(TunRoute("0.0.0.0", 0), TunRoute("1.1.1.1", 32)), plan.routes)
        assertEquals(listOf("1.1.1.1"), plan.dnsServers)
        assertFalse(plan.ipv6Enabled)
    }

    @Test
    fun mrttConfigPlanMatchesDefault() {
        val plan = TunConfig.mrtt().plan()
        assertEquals(listOf(TunAddress("10.111.222.1", 24)), plan.addresses)
        assertEquals(listOf(TunRoute("0.0.0.0", 0)), plan.routes)
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), plan.dnsServers)
        assertFalse(plan.ipv6Enabled)
    }

    @Test
    fun ipv6AddressAddsIpv6AddressAndDefaultRouteLikeRawline() {
        val config = TunConfig.default().copy(
            ipv6Address = TunConfig.DEFAULT_IPV6_ADDRESS,
            ipv6PrefixLength = TunConfig.DEFAULT_IPV6_PREFIX_LENGTH,
        )
        val plan = config.plan()
        assertTrue(plan.ipv6Enabled)
        assertEquals(
            listOf(
                TunAddress("10.111.222.1", 24),
                TunAddress("fdfe:dcba:9876::1", 96),
            ),
            plan.addresses,
        )
        assertEquals(
            listOf(TunRoute("0.0.0.0", 0), TunRoute("::", 0)),
            plan.routes,
        )
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), plan.dnsServers)
    }

    @Test
    fun explicitIpv6RoutesReplaceDefaultIpv6RouteWithoutDuplicates() {
        val config = TunConfig.default().copy(
            ipv6Address = "fdfe:dcba:9876::1",
            routes = listOf(
                TunRoute("0.0.0.0", 0),
                TunRoute("2000::", 3),
            ),
        )
        val plan = config.plan()
        assertTrue(plan.ipv6Enabled)
        assertEquals(
            listOf(TunRoute("0.0.0.0", 0), TunRoute("2000::", 3)),
            plan.routes,
        )
    }

    @Test
    fun ipv6RoutesAndDnsAreDroppedWithoutIpv6Address() {
        val config = TunConfig.default().copy(
            routes = listOf(
                TunRoute("0.0.0.0", 0),
                TunRoute("::", 0),
                TunRoute("2000::", 3),
            ),
            dnsServers = listOf("1.1.1.1", "2606:4700:4700::1111"),
        )
        val plan = config.plan()
        assertFalse(plan.ipv6Enabled)
        assertEquals(listOf(TunAddress("10.111.222.1", 24)), plan.addresses)
        assertEquals(listOf(TunRoute("0.0.0.0", 0)), plan.routes)
        assertEquals(listOf("1.1.1.1"), plan.dnsServers)
    }

    @Test
    fun ipv6DnsIsKeptWhenIpv6AddressExists() {
        val config = TunConfig.default().copy(
            ipv6Address = "fdfe:dcba:9876::1",
            dnsServers = listOf("1.1.1.1", "2606:4700:4700::1111"),
        )
        val plan = config.plan()
        assertTrue(plan.ipv6Enabled)
        assertEquals(listOf("1.1.1.1", "2606:4700:4700::1111"), plan.dnsServers)
        assertEquals(listOf(TunRoute("0.0.0.0", 0), TunRoute("::", 0)), plan.routes)
    }

    @Test
    fun emptyRoutesGetDefaultRouteForEveryAddressFamily() {
        val ipv4Only = TunConfig.default().copy(routes = emptyList()).plan()
        assertEquals(listOf(TunRoute("0.0.0.0", 0)), ipv4Only.routes)
        assertFalse(ipv4Only.ipv6Enabled)

        val dualStack = TunConfig.default().copy(
            routes = emptyList(),
            ipv6Address = "fdfe:dcba:9876::1",
        ).plan()
        assertEquals(listOf(TunRoute("0.0.0.0", 0), TunRoute("::", 0)), dualStack.routes)
        assertTrue(dualStack.ipv6Enabled)
    }

    @Test
    fun allowLanOffHasNoExcludedRoutes() {
        val plan = TunConfig.default().plan()
        assertTrue(plan.excludedRoutes.isEmpty())
    }

    @Test
    fun allowLanExcludesPrivateAndMulticastRoutesWithoutBreakingDefault() {
        val plan = TunConfig.default().copy(allowLan = true).plan()
        assertEquals(
            listOf(
                TunRoute("10.0.0.0", 8),
                TunRoute("172.16.0.0", 12),
                TunRoute("192.168.0.0", 16),
                TunRoute("169.254.0.0", 16),
                TunRoute("224.0.0.0", 4),
            ),
            plan.excludedRoutes,
        )
        // Маршруты в TUN и DNS не меняются: 0.0.0.0/0 остаётся, LAN лишь исключён из VPN.
        assertEquals(listOf(TunRoute("0.0.0.0", 0)), plan.routes)
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), plan.dnsServers)
        assertFalse(plan.ipv6Enabled)
    }

    @Test
    fun allowLanAddsIpv6MulticastExclusionOnlyWithIpv6Address() {
        val ipv4Only = TunConfig.default().copy(
            allowLan = true,
            ipv6Address = null,
        ).plan()
        assertTrue(ipv4Only.excludedRoutes.none { it.address.contains(':') })

        val dualStack = TunConfig.default().copy(
            allowLan = true,
            ipv6Address = TunConfig.DEFAULT_IPV6_ADDRESS,
        ).plan()
        assertEquals(TunRoute("ff00::", 8), dualStack.excludedRoutes.last())
        assertEquals(
            listOf(TunRoute("0.0.0.0", 0), TunRoute("::", 0)),
            dualStack.routes,
        )
    }

    @Test
    fun allowLanAppliesToProtocolPlans() {
        val rovs = TunConfig.rovs(TunConf(ip = "10.66.67.2", dns = "1.1.1.1", suffix = "stream-v2"))
            .copy(allowLan = true)
            .plan()
        val jorey = TunConfig.jorey().copy(allowLan = true).plan()
        val tots = TunConfig.tots("10.66.67.5", 1400).copy(allowLan = true).plan()
        assertTrue(rovs.excludedRoutes.contains(TunRoute("192.168.0.0", 16)))
        assertTrue(jorey.excludedRoutes.contains(TunRoute("10.0.0.0", 8)))
        assertTrue(tots.excludedRoutes.contains(TunRoute("172.16.0.0", 12)))
    }

    @Test
    fun ipv6LiteralDetectionAndRawlineDefaults() {
        assertTrue(TunConfig.isIpv6Address("::"))
        assertTrue(TunConfig.isIpv6Address("fdfe:dcba:9876::1"))
        assertTrue(TunConfig.isIpv6Address("2606:4700:4700::1111"))
        assertFalse(TunConfig.isIpv6Address("0.0.0.0"))
        assertFalse(TunConfig.isIpv6Address("1.1.1.1"))
        assertEquals("fdfe:dcba:9876::1", TunConfig.DEFAULT_IPV6_ADDRESS)
        assertEquals(96, TunConfig.DEFAULT_IPV6_PREFIX_LENGTH)
        assertEquals("::", TunConfig.IPV6_ANY)
        assertEquals("0.0.0.0", TunConfig.IPV4_ANY)
    }
}
