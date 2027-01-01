package app.mimic.vpn.core.rovs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RovsEventParserTest {

    @Test
    fun parsesLifecycleEvents() {
        assertEquals(
            RovsEvent.Started(""),
            RovsEventParser.parse("""__ROVS_EVENT__|STARTED|{}"""),
        )
        assertEquals(
            RovsEvent.Process(4321),
            RovsEventParser.parse("""__ROVS_EVENT__|PROCESS|{"pid":4321}"""),
        )
        assertEquals(
            RovsEvent.Ready(worker = 3, message = "ok"),
            RovsEventParser.parse("""__ROVS_EVENT__|READY|{"worker":3,"message":"ok"}"""),
        )
        assertEquals(
            RovsEvent.Stopped("bye"),
            RovsEventParser.parse("""__ROVS_EVENT__|STOPPED|{"message":"bye"}"""),
        )
    }

    @Test
    fun parsesConfigRoutingWorkersAndStats() {
        assertEquals(
            RovsEvent.Config("TUNCONF:10.66.67.2:1.1.1.1:stream-v2"),
            RovsEventParser.parse(
                """__ROVS_EVENT__|CONFIG|{"config":"TUNCONF:10.66.67.2:1.1.1.1:stream-v2"}""",
            ),
        )
        assertEquals(
            RovsEvent.Routing("""{"mode":"direct"}"""),
            RovsEventParser.parse("""__ROVS_EVENT__|ROUTING|{"routing":"{\"mode\":\"direct\"}"}"""),
        )
        assertEquals(
            RovsEvent.Workers(20),
            RovsEventParser.parse("""__ROVS_EVENT__|WORKERS|{"workers":20}"""),
        )
        assertEquals(
            RovsEvent.Workers(0),
            RovsEventParser.parse("""__ROVS_EVENT__|WORKERS|{"workers":0}"""),
        )
        assertNull(RovsEventParser.parse("""__ROVS_EVENT__|WORKERS|{"workers":2}"""))
        assertEquals(
            RovsEvent.Stats(active = 4, bytesUp = 1000L, bytesDown = 2048L),
            RovsEventParser.parse(
                """__ROVS_EVENT__|STATS|{"active":4,"bytes_up":1000,"bytes_down":2048}""",
            ),
        )
    }

    @Test
    fun parsesErrorsCaptchaAndSignals() {
        assertEquals(
            RovsEvent.Error(code = "authentication_rejected", message = "FATAL_AUTH", fatal = true),
            RovsEventParser.parse(
                """__ROVS_EVENT__|ERROR|{"code":"authentication_rejected","message":"FATAL_AUTH","fatal":true}""",
            ),
        )
        assertEquals(
            RovsEvent.CallUnavailable(hash = "a1b2c3d4e5f60718293a4b5c6d7e8f90", code = 951),
            RovsEventParser.parse(
                """__ROVS_EVENT__|CALL_UNAVAILABLE|{"hash":"a1b2c3d4e5f60718293a4b5c6d7e8f90"}""",
            ),
        )
        assertNull(RovsEventParser.parse("""__ROVS_EVENT__|CALL_UNAVAILABLE|{"hash":"  "}"""))
        assertEquals(
            RovsEvent.CaptchaRequest(mode = "auto", redirectUri = "https://vk.ru/captcha", sessionToken = "tok"),
            RovsEventParser.parse(
                """__ROVS_EVENT__|CAPTCHA_REQUEST|{"mode":"auto","redirect_uri":"https://vk.ru/captcha","session_token":"tok"}""",
            ),
        )
        assertEquals(
            RovsEvent.CaptchaDone(success = true, error = null),
            RovsEventParser.parse("""__ROVS_EVENT__|CAPTCHA_DONE|{"success":true}"""),
        )
        assertEquals(RovsEvent.TunLost, RovsEventParser.parse("""__ROVS_EVENT__|TUN_LOST|{}"""))
        assertEquals(RovsEvent.NetworkSuspect, RovsEventParser.parse("""__ROVS_EVENT__|NETWORK_SUSPECT|{}"""))
        assertEquals(
            RovsEvent.ServerRestart("panel"),
            RovsEventParser.parse("""__ROVS_EVENT__|SERVER_RESTART|{"source":"panel"}"""),
        )
        assertEquals(RovsEvent.Progress("credentials"), RovsEventParser.parse("""__ROVS_EVENT__|PROGRESS|{"kind":"credentials"}"""))
        assertNull(RovsEventParser.parse("""__ROVS_EVENT__|PROGRESS|{"kind":"other"}"""))
        assertEquals(
            RovsEvent.ActiveZero("none"),
            RovsEventParser.parse("""__ROVS_EVENT__|ACTIVE_ZERO|{"message":"none"}"""),
        )
        assertEquals(
            RovsEvent.Dtls(worker = 1, message = "handshake"),
            RovsEventParser.parse("""__ROVS_EVENT__|DTLS|{"worker":1,"message":"handshake"}"""),
        )
    }

    @Test
    fun ignoresPlainLinesAndMalformedEvents() {
        assertNull(RovsEventParser.parse("обычная строка лога"))
        assertNull(RovsEventParser.parse("__ROVS_EVENT__|UNKNOWN|{}"))
        assertNull(RovsEventParser.parse("__ROVS_EVENT__|ERROR|not-json"))
        assertNull(RovsEventParser.parse("__ROVS_EVENT__|NO_SEPARATOR"))
        assertNull(RovsEventParser.parse("""__ROVS_EVENT__|PROCESS|{"pid":0}"""))
    }

    @Test
    fun parsesTunConf() {
        assertEquals(
            TunConf(ip = "10.66.67.2", dns = "1.1.1.1", suffix = "stream-v2"),
            TunConfParser.parse("TUNCONF:10.66.67.2:1.1.1.1:stream-v2"),
        )
        assertEquals(
            TunConf(ip = "10.66.67.2", dns = "1.1.1.1", suffix = null),
            TunConfParser.parse("  TUNCONF:10.66.67.2:1.1.1.1  "),
        )
        assertNull(TunConfParser.parse("TUNCONF:10.66.67.2"))
        assertNull(TunConfParser.parse("TUNCONF:10.66.67.2:"))
        assertNull(TunConfParser.parse("TUNCONF:999.1.1.1:1.1.1.1"))
        assertNull(TunConfParser.parse("10.66.67.2:1.1.1.1"))
        assertTrue(TunConfParser.isValidIpv4("10.0.0.1"))
        assertTrue(TunConfParser.isValidIpv4("0.0.0.0"))
        assertFalse(TunConfParser.isValidIpv4("256.0.0.1"))
        assertFalse(TunConfParser.isValidIpv4("10.0.0"))
        assertFalse(TunConfParser.isValidIpv4("10.0.0.1/32"))
    }

    @Test
    fun parsesServerTunConfWithDnsList() {
        val server = requireNotNull(
            TunConfParser.parse("TUNCONF:10.66.67.42:8.8.8.8,8.8.4.4:0:stream-v1:workers=70"),
        )
        assertEquals("10.66.67.42", server.ip)
        assertEquals("8.8.8.8,8.8.4.4", server.dns)
        assertEquals(listOf("8.8.8.8", "8.8.4.4"), server.dnsServers)
        val defaultDns = requireNotNull(
            TunConfParser.parse("TUNCONF:10.66.67.2:77.88.8.8,77.88.8.1:0:stream-v1"),
        )
        assertEquals(listOf("77.88.8.8", "77.88.8.1"), defaultDns.dnsServers)
    }

    @Test
    fun dnsFallbackAndFilteringMatchRovsApp() {
        val fallback = requireNotNull(TunConfParser.parse("TUNCONF:10.66.67.2:not-a-dns"))
        assertEquals(listOf("77.88.8.8"), fallback.dnsServers)
        assertEquals(
            listOf("1.1.1.1", "8.8.8.8"),
            TunConfParser.parseDnsServers(" 1.1.1.1 , 1.1.1.1, 8.8.8.8 , 2a00::1 "),
        )
        assertEquals(listOf("77.88.8.8"), TunConfParser.parseDnsServers(" "))
    }
}
