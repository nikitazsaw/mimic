package app.mimic.vpn.core.transport

import app.mimic.vpn.core.rovs.TunConf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TunHandoffTest {

    @Test
    fun generatesRandomRovsSocketNames() {
        val hex = Regex("^mimic-rvs-[0-9a-f]{16}$")
        val names = (1..200).map { TunHandoff.generateSocketName() }
        names.forEach { name ->
            assertTrue("Неожиданное имя сокета: $name", hex.matches(name))
            assertTrue(name.toByteArray(Charsets.UTF_8).size <= TunHandoff.MAX_ABSTRACT_NAME_BYTES)
        }
        assertTrue("Имена сокетов должны быть уникальными", names.toSet().size == names.size)
    }

    @Test
    fun supportsCustomPrefix() {
        val name = TunHandoff.generateSocketName(TunHandoff.PREFIX_JOREY)
        assertTrue(Regex("^mimic-jry-[0-9a-f]{16}$").matches(name))
    }

    @Test
    fun buildsRovsTunConfigFromTunConf() {
        val tunConf = TunConf(ip = "10.66.67.2", dns = "1.1.1.1", suffix = "stream-v2")
        val config = TunConfig.rovs(tunConf)
        assertEquals("Mimic · RoVS", config.sessionName)
        assertEquals(1500, config.mtu)
        assertEquals("10.66.67.2", config.address)
        assertEquals(32, config.prefixLength)
        assertEquals(listOf("1.1.1.1"), config.dnsServers)
        assertEquals(
            listOf(TunRoute("0.0.0.0", 0), TunRoute("1.1.1.1", 32)),
            config.routes,
        )
        assertTrue(config.disallowOwnPackage)
    }

    @Test
    fun rovstTunConfigAddsRouteForEveryDnsServer() {
        val tunConf = TunConf(ip = "10.66.67.42", dns = "77.88.8.8,77.88.8.1")
        val config = TunConfig.rovs(tunConf)
        assertEquals(1500, config.mtu)
        assertEquals("10.66.67.42", config.address)
        assertEquals(listOf("77.88.8.8", "77.88.8.1"), config.dnsServers)
        assertEquals(
            listOf(
                TunRoute("0.0.0.0", 0),
                TunRoute("77.88.8.8", 32),
                TunRoute("77.88.8.1", 32),
            ),
            config.routes,
        )
    }

    @Test
    fun defaultTunConfigMatchesSkeletonParameters() {
        val config = TunConfig.default()
        assertEquals("Mimic", config.sessionName)
        assertEquals(1500, config.mtu)
        assertEquals("10.111.222.1", config.address)
        assertEquals(24, config.prefixLength)
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), config.dnsServers)
        assertEquals(listOf(TunRoute("0.0.0.0", 0)), config.routes)
    }
}
