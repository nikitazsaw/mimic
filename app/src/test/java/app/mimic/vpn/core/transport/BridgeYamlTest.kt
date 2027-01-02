package app.mimic.vpn.core.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeYamlTest {

    private fun yaml(mapDns: Boolean = true, user: String = "mimic", pass: String = "secret", udp: String = "udp") =
        buildBridgeYaml(
            mtu = 1500,
            ipv4 = "10.111.222.1",
            socksAddress = "127.0.0.1",
            socksPort = 1080,
            socksUser = user,
            socksPassword = pass,
            udpMode = udp,
            mapDns = mapDns,
        )

    @Test
    fun includesMappedDnsSectionAtTopLevel() {
        val text = yaml()
        val section = "mapdns:\n" +
            "  address: 1.1.1.1\n" +
            "  port: 53\n" +
            "  network: 198.18.0.0\n" +
            "  netmask: 255.255.0.0\n" +
            "  cache-size: 4096\n"
        assertTrue(text.contains(section))
        // Секция верхнего уровня: перед ней нет отступа, идёт после socks5 и до misc.
        assertTrue(text.indexOf("\nmapdns:\n") > text.indexOf("\nsocks5:\n"))
        assertTrue(text.indexOf("\nmapdns:\n") < text.indexOf("\nmisc:\n"))
    }

    @Test
    fun mappedDnsAnswersTheSameAddressAsTunDns() {
        assertEquals(TunConfig.DEFAULT_DNS_PRIMARY, MAPDNS_ADDRESS)
        assertTrue(yaml().contains("  address: ${TunConfig.DEFAULT_DNS_PRIMARY}\n"))
    }

    @Test
    fun mappedDnsPoolFitsNetmask() {
        // hev: max > ~netmask — ошибка конфигурации; сеть fake-IP внутри 198.18.0.0/15.
        val mask = MAPDNS_NETMASK.split(".").fold(0L) { acc, part -> (acc shl 8) or part.toLong() }
        val hosts = mask.inv() and 0xFFFFFFFFL
        assertTrue(MAPDNS_CACHE_SIZE.toLong() <= hosts)
        assertEquals("198.18.0.0", MAPDNS_NETWORK)
        val net = MAPDNS_NETWORK.split(".").fold(0L) { acc, part -> (acc shl 8) or part.toLong() }
        assertEquals(0L, (net and 0xFFFF0000L) xor 0xC6120000L) // 198.18.0.0/16
    }

    @Test
    fun omitsMappedDnsWhenDisabled() {
        val text = yaml(mapDns = false)
        assertFalse(text.contains("mapdns"))
        assertTrue(text.contains("socks5:\n"))
        assertTrue(text.contains("misc:\n"))
    }

    @Test
    fun keepsTunnelSocksAndCredentials() {
        val text = yaml()
        assertTrue(text.startsWith("tunnel:\n  name: fd\n  mtu: 1500\n  ipv4: 10.111.222.1\n  icmp: off\n"))
        assertTrue(text.contains("socks5:\n  port: 1080\n  address: 127.0.0.1\n  udp: udp\n"))
        assertTrue(text.contains("  username: 'mimic'\n  password: 'secret'\n"))
        assertTrue(text.contains("misc:\n  log-level: warn\n  connect-timeout: 15000\n"))
    }

    @Test
    fun escapesQuotesNewlinesAndControlCharsInCredentials() {
        val quoted = yaml(user = "o'brien", pass = "p\"a\\s\ns\ttrue")
        assertTrue(quoted.contains("  username: \"o'brien\"\n"))
        assertTrue(quoted.contains("  password: \"p\\\"a\\\\s\\ns\\ttrue\"\n"))
        // Внутри значения не должно остаться настоящего перевода строки — иначе YAML ломается.
        val passwordLine = quoted.lines().first { it.startsWith("  password: ") }
        assertEquals(1, quoted.lines().count { it.startsWith("  password: ") })
        assertTrue(passwordLine.endsWith("\""))

        val control = yaml(user = "u\u0001", pass = "p")
        assertTrue(control.contains("  username: \"u\\x01\"\n"))
    }

    @Test
    fun omitsCredentialsUnlessBothAreSet() {
        // hev-config.c: "Must be set both socks5 username and password!" — одиночный ключ ломает конфиг.
        val onlyUser = yaml(user = "mimic", pass = "")
        assertFalse(onlyUser.contains("username:"))
        assertFalse(onlyUser.contains("password:"))
        val onlyPass = yaml(user = "", pass = "secret")
        assertFalse(onlyPass.contains("username:"))
        assertFalse(onlyPass.contains("password:"))
    }

    @Test
    fun omitsEmptyCredentialsAndHonoursUdpMode() {
        val text = yaml(user = "", pass = "", udp = "none")
        assertFalse(text.contains("username:"))
        assertFalse(text.contains("password:"))
        assertTrue(text.contains("  udp: none\n"))
    }
}

