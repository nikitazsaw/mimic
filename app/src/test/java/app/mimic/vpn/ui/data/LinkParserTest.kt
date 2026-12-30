package app.mimic.vpn.ui.data

import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.model.RovsProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkParserTest {

    @Test
    fun parsesRovsV2WorkspaceLink() {
        val raw = "rovs://connect?v=2&host=203.0.113.7&peer=46000&provider=vk_workspace" +
            "&password=s3cret&name=%D0%94%D0%BE%D0%BC"
        val result = LinkParser.parseDetailed(raw)
        assertTrue(result is LinkParseResult.Valid)
        val parsed = (result as LinkParseResult.Valid).parsed
        assertEquals(Protocol.ROVS, parsed.protocol)
        assertEquals("Дом", parsed.name)
        assertEquals("203.0.113.7", parsed.host)
        assertEquals("46000", parsed.port)
        val link = parsed.rovs
        assertNotNull(link)
        assertEquals(RovsProvider.VK_WORKSPACE, link!!.provider)
        assertEquals("s3cret", link.password)
        assertEquals("203.0.113.7", link.host)
        assertEquals(46000, link.peerPort)
    }

    @Test
    fun parsesRovsLegacyLink() {
        val result = LinkParser.parseDetailed("rovs://s3cret@203.0.113.7:46000")
        assertTrue(result is LinkParseResult.Valid)
        val parsed = (result as LinkParseResult.Valid).parsed
        assertEquals(Protocol.ROVS, parsed.protocol)
        assertNull(parsed.name)
        assertEquals("203.0.113.7", parsed.host)
        assertEquals("46000", parsed.port)
        assertEquals("s3cret", parsed.rovs?.password)
    }

    @Test
    fun reportsRovsParserErrors() {
        val badVersion = LinkParser.parseDetailed("rovs://connect?v=1&host=203.0.113.7&peer=46000")
        assertTrue(badVersion is LinkParseResult.Invalid)
        assertEquals(
            "Неподдерживаемая версия ссылки RoVS (нужна v=2)",
            (badVersion as LinkParseResult.Invalid).message,
        )

        val badCipher = LinkParser.parseDetailed("rovs://" + "A".repeat(64))
        assertTrue(badCipher is LinkParseResult.Invalid)
        assertEquals(
            "Не удалось расшифровать ссылку RoVS",
            (badCipher as LinkParseResult.Invalid).message,
        )

        val bothSecrets = LinkParser.parseDetailed(
            "rovs://connect?v=2&host=203.0.113.7&peer=46000&password=pw" +
                "&hashes=a1b2c3d4e5f60718293a4b5c6d7e8f90&token=abc",
        )
        assertTrue(bothSecrets is LinkParseResult.Invalid)
        assertNotNull((bothSecrets as LinkParseResult.Invalid).message)

        val missingHost = LinkParser.parseDetailed("rovs://connect?v=2&peer=46000&password=pw")
        assertTrue(missingHost is LinkParseResult.Invalid)
        assertEquals(
            "В ссылке RoVS не указан адрес сервера",
            (missingHost as LinkParseResult.Invalid).message,
        )
    }

    @Test
    fun parsesOtherProtocolLinksAsBefore() {
        val result = LinkParser.parseDetailed("wdtt://config?name=%D0%94%D0%B0%D1%87%D0%B0&peer=fi.example:56000")
        assertTrue(result is LinkParseResult.Valid)
        val parsed = (result as LinkParseResult.Valid).parsed
        assertEquals(Protocol.WDTT, parsed.protocol)
        assertEquals("Дача", parsed.name)
        assertEquals("fi.example", parsed.host)
        assertEquals("56000", parsed.port)
        assertNull(parsed.rovs)
    }

    @Test
    fun parsesWdttConnectAndQwdttConfigWithCoreParsers() {
        val wdtt = LinkParser.parseDetailed(
            "wdtt://connect?v=1&host=fi.example&dtls=56000&wg=56001&local=9000&password=pw&name=Home",
        )
        assertTrue(wdtt is LinkParseResult.Valid)
        val wdttParsed = (wdtt as LinkParseResult.Valid).parsed
        assertEquals(Protocol.WDTT, wdttParsed.protocol)
        assertEquals("Home", wdttParsed.name)
        assertEquals("fi.example", wdttParsed.host)
        assertEquals("56000", wdttParsed.port)

        val qwdtt = LinkParser.parseDetailed("qwdtt://config?peer=203.0.113.7:56000&pass=pw&name=Home")
        assertTrue(qwdtt is LinkParseResult.Valid)
        val qwdttParsed = (qwdtt as LinkParseResult.Valid).parsed
        assertEquals(Protocol.QWDTT, qwdttParsed.protocol)
        assertEquals("Home", qwdttParsed.name)
        assertEquals("203.0.113.7", qwdttParsed.host)
        assertEquals("56000", qwdttParsed.port)
    }

    @Test
    fun parsesCsqttAndSoarLinksWithCoreParsers() {
        val csqtt = LinkParser.parseDetailed(
            "csqtt://connect?v=2&host=vpn.example.com&peer=46000&password=pw&name=CS",
        )
        assertTrue(csqtt is LinkParseResult.Valid)
        val csqttParsed = (csqtt as LinkParseResult.Valid).parsed
        assertEquals(Protocol.CSQTT, csqttParsed.protocol)
        assertEquals("CS", csqttParsed.name)
        assertEquals("vpn.example.com", csqttParsed.host)
        assertEquals("46000", csqttParsed.port)

        val profile = org.json.JSONObject()
            .put("name", "Soar")
            .put(
                "server",
                org.json.JSONObject()
                    .put("domain", "soar.example.com")
                    .put("public_key", java.util.Base64.getEncoder().encodeToString(ByteArray(32))),
            )
        val body = org.json.JSONObject()
            .put("schema", "whitedns.profile")
            .put("profile", profile)
        val link = "soar://" + java.util.Base64.getEncoder().withoutPadding()
            .encodeToString(body.toString().toByteArray(Charsets.UTF_8))
        val soar = LinkParser.parseDetailed(link)
        assertTrue(soar is LinkParseResult.Valid)
        val soarParsed = (soar as LinkParseResult.Valid).parsed
        assertEquals(Protocol.SOAR, soarParsed.protocol)
        assertEquals("Soar", soarParsed.name)
        assertEquals("soar.example.com", soarParsed.host)
        assertEquals("", soarParsed.port)
    }

    @Test
    fun rejectsUnknownOrShortLinks() {
        assertTrue(LinkParser.parseDetailed("https://example.com") is LinkParseResult.Invalid)
        val unknown = LinkParser.parseDetailed("unknown://config?host=example.com")
        assertTrue(unknown is LinkParseResult.Invalid)
        assertNull((unknown as LinkParseResult.Invalid).message)
        assertNull(LinkParser.parse("short"))
    }
}
