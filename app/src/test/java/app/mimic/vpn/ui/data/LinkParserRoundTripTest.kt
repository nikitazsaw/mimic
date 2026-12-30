package app.mimic.vpn.ui.data

import app.mimic.vpn.core.csqtt.CsqttLink
import app.mimic.vpn.core.jorey.JoreyConfig
import app.mimic.vpn.core.jorey.JoreyConfigCodec
import app.mimic.vpn.core.jorey.JoreyLinkParser
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.model.RovsProvider
import app.mimic.vpn.core.mrtt.MrttLink
import app.mimic.vpn.core.qwdtt.QwdttLink
import app.mimic.vpn.core.rovs.RovsLinkParser
import app.mimic.vpn.core.soar.SoarConfig
import app.mimic.vpn.core.soar.SoarLink
import app.mimic.vpn.core.wdtt.WdttConfig
import app.mimic.vpn.core.wdtt.WdttLink
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * Сквозные проверки «ссылка → LinkParser → поля профиля» и отказов на битых
 * ссылках для всех протоколов с разбором ссылок.
 */
class LinkParserRoundTripTest {

    private fun valid(raw: String): ParsedLink {
        val result = LinkParser.parseDetailed(raw)
        assertTrue("ожидалась валидная ссылка: $raw -> $result", result is LinkParseResult.Valid)
        return (result as LinkParseResult.Valid).parsed
    }

    private fun assertRejected(raw: String) {
        val result = LinkParser.parseDetailed(raw)
        assertTrue("ожидался отказ: $raw -> $result", result is LinkParseResult.Invalid)
        assertNull("parse() должен вернуть null: $raw", LinkParser.parse(raw))
    }

    private fun assertInvalidNotThrowing(label: String, block: () -> Boolean) {
        val valid = try {
            block()
        } catch (e: Throwable) {
            throw AssertionError("$label: парсер упал с ${e.javaClass.simpleName}: ${e.message}", e)
        }
        assertTrue("$label: битая ссылка не отклонена", !valid)
    }

    private fun soarLink(
        domain: String,
        name: String = "Soar",
        resolvers: List<String> = listOf("8.8.8.8:53", "1.1.1.1:53"),
    ): String {
        val key = Base64.getEncoder().encodeToString(ByteArray(32) { 7 })
        val profile = JSONObject()
            .put("name", name)
            .put("server", JSONObject().put("domain", domain).put("public_key", key))
            .put("resolvers", JSONArray().apply { resolvers.forEach { put(it) } })
        val body = JSONObject().put("schema", "whitedns.profile").put("profile", profile)
        return "soar://" + Base64.getEncoder().withoutPadding()
            .encodeToString(body.toString().toByteArray(Charsets.UTF_8))
    }

    private fun joreyLink(wss: String = "203.0.113.10:4141"): String = JoreyConfigCodec.toLink(
        JoreyConfig(
            version = 1,
            wss = wss,
            https = "203.0.113.10:4142",
            tlsName = "jorey.example.test",
            caPem = "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----",
            seed = "luna-test-seed",
            clientId = "0123456789abcdef0123456789abcdef",
            psk = "ab".repeat(32),
        ),
    )

    private fun mrttLink(plain: String): String = MrttLink.SCHEME + MrttLink.encrypt(plain)

    // ---------- WDTT ----------

    private val wdttConnectLink =
        "wdtt://connect?v=1&host=vpn.example.com&dtls=56000&wg=56001&local=9000" +
            "&password=s3cret%21&hashes=abc123def4567890,1122334455667788" +
            "&name=%D0%94%D0%BE%D0%BC%20Net&workers=18"

    @Test
    fun wdttConnectRoundTrip() {
        val parsed = valid(wdttConnectLink)
        assertEquals(Protocol.WDTT, parsed.protocol)
        assertEquals("Дом Net", parsed.name)
        assertEquals("vpn.example.com", parsed.host)
        assertEquals("56000", parsed.port)

        val json = WdttLink.importLink(wdttConnectLink)
        assertNotNull(json)
        val config = WdttConfig.fromJson(json!!)
        assertNotNull(config)
        config!!
        assertEquals("vpn.example.com", config.server)
        assertEquals(56000, config.serverPort)
        assertEquals(56001, config.wgPort)
        assertEquals(9000, config.localPort)
        assertEquals("s3cret!", config.password)
        assertEquals(listOf("abc123def4567890", "1122334455667788"), config.hashes)
        assertEquals("Дом Net", config.name)
        assertEquals(18, config.workers)
        assertNull(config.validationError())
    }

    @Test
    fun wdttCompactRoundTrip() {
        val link = "wdtt://vpn.example.com:56000:56001:9000:s3cret%21:abc123def4567890#%D0%94%D0%BE%D0%BC"
        val parsed = valid(link)
        assertEquals(Protocol.WDTT, parsed.protocol)
        assertEquals("Дом", parsed.name)
        assertEquals("vpn.example.com", parsed.host)
        assertEquals("56000", parsed.port)

        val json = WdttLink.importLink(link)
        assertNotNull(json)
        val config = WdttConfig.fromJson(json!!)!!
        assertEquals("vpn.example.com", config.server)
        assertEquals(56000, config.serverPort)
        assertEquals("s3cret!", config.password)
        assertEquals(listOf("abc123def4567890"), config.hashes)
        assertEquals("Дом", config.name)
    }

    @Test
    fun wdttPanelBase64RoundTrip() {
        val panel = JSONObject()
            .put("ip", "panel.example.com")
            .put("dtls", 56000)
            .put("pass", "panel-pass")
            .put("hash", "abc123def4567890")
            .put("name", "Panel")
        val link = "wdtt://" + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(panel.toString().toByteArray(Charsets.UTF_8))
        val parsed = valid(link)
        assertEquals(Protocol.WDTT, parsed.protocol)
        assertEquals("Panel", parsed.name)
        assertEquals("panel.example.com", parsed.host)
        assertEquals("56000", parsed.port)

        val config = WdttConfig.fromJson(WdttLink.importLink(link)!!)!!
        assertEquals("panel-pass", config.password)
        assertEquals(listOf("abc123def4567890"), config.hashes)
        assertEquals("Panel", config.name)
    }

    // ---------- QWDTT ----------

    private val qwdttOpenLink =
        "qwdtt://config?peer=vpn.example.com:56000&pass=s3cret&hashes=hash0001a,hash0002b" +
            "&mode=raw&raw_port=56003&wg_port=56001&local_port=9000&workers=18&name=Home%20Q"

    @Test
    fun qwdttOpenConfigRoundTrip() {
        val parsed = valid(qwdttOpenLink)
        assertEquals(Protocol.QWDTT, parsed.protocol)
        assertEquals("Home Q", parsed.name)
        assertEquals("vpn.example.com", parsed.host)
        assertEquals("56000", parsed.port)

        val json = QwdttLink.importLink(qwdttOpenLink)
        assertNotNull(json)
        json!!
        assertEquals("vpn.example.com", json.optString("server"))
        assertEquals(56000, json.optInt("server_port"))
        assertEquals("s3cret", json.optString("password"))
        assertEquals(18, json.optInt("workers"))
        assertEquals("raw", json.optString("mode"))
        assertEquals(56003, json.optInt("raw_port"))
        assertEquals("Home Q", json.optString("tag"))
        assertEquals(listOf("hash0001a", "hash0002b"), json.optJSONArray("hashes").toStringList())
    }

    @Test
    fun qwdttLegacyLinkRoundTrip() {
        val link = "wdtt://vpn.example.com:56000:56001:9000:s3cret:hash0001a,hash0002b#%D0%94%D0%BE%D0%BC"
        val json = QwdttLink.importLink(link)
        assertNotNull(json)
        json!!
        assertEquals("vpn.example.com", json.optString("server"))
        assertEquals(56000, json.optInt("server_port"))
        assertEquals(56001, json.optInt("wg_port"))
        assertEquals(9000, json.optInt("local_port"))
        assertEquals("s3cret", json.optString("password"))
        assertEquals("Дом", json.optString("tag"))
        assertEquals(listOf("hash0001a", "hash0002b"), json.optJSONArray("hashes").toStringList())

        // LinkParser относит схему wdtt к WDTT; поля хоста/порта/имени должны совпасть.
        val parsed = valid(link)
        assertEquals(Protocol.WDTT, parsed.protocol)
        assertEquals("vpn.example.com", parsed.host)
        assertEquals("56000", parsed.port)
        assertEquals("Дом", parsed.name)
    }

    // ---------- CSQTT ----------

    @Test
    fun csqttFormatLinkRoundTrip() {
        val link = CsqttLink.formatLink(
            server = "vpn.example.com",
            serverPort = 56000,
            password = "p+w",
            hashes = listOf("abc123def456ghi7", "jkl890mno123pqr4"),
            vkAccessToken = "vk-token-1",
            name = "Дом CS",
            version = "2.6.0",
        )
        assertNotNull(link)
        link!!

        val parsed = valid(link)
        assertEquals(Protocol.CSQTT, parsed.protocol)
        assertEquals("Дом CS", parsed.name)
        assertEquals("vpn.example.com", parsed.host)
        assertEquals("56000", parsed.port)

        val fields = CsqttLink.importLink(link)
        assertNotNull(fields)
        fields!!
        assertEquals("vpn.example.com", fields.server)
        assertEquals(56000, fields.serverPort)
        assertEquals("p+w", fields.password)
        assertEquals(listOf("abc123def456ghi7", "jkl890mno123pqr4"), fields.hashes)
        assertEquals("vk-token-1", fields.vkAccessToken)
        assertEquals("Дом CS", fields.name)
        assertEquals("2.6.0", fields.version)
    }

    // ---------- SOAR ----------

    @Test
    fun soarFormatLinkRoundTrip() {
        val key = Base64.getEncoder().encodeToString(ByteArray(32) { 7 })
        val config = SoarConfig(
            name = "Дом Soar",
            domain = "soar.example.com",
            publicKey = key,
            resolvers = listOf("8.8.8.8:53", "1.1.1.1:53"),
        )
        val link = SoarLink.formatLink(config)
        assertNotNull(link)
        link!!

        val parsed = valid(link)
        assertEquals(Protocol.SOAR, parsed.protocol)
        assertEquals("Дом Soar", parsed.name)
        assertEquals("soar.example.com", parsed.host)
        assertEquals("", parsed.port)

        val imported = SoarLink.importLink(link)
        assertNotNull(imported)
        imported!!
        assertEquals("Дом Soar", imported.name)
        assertEquals("soar.example.com", imported.domain)
        assertEquals(key, imported.publicKey)
        assertEquals(listOf("8.8.8.8:53", "1.1.1.1:53"), imported.resolvers)
        assertNull(imported.validationError())
    }

    // ---------- MRTT ----------

    @Test
    fun mrttEncryptedLinkRoundTrip() {
        val link = mrttLink(
            "v=2&name=MRTT+Home&host=mrtt.example.com&peer=46000&password=s3cret&workers=9&client=9000",
        )
        val parsed = valid(link)
        assertEquals(Protocol.MRTT, parsed.protocol)
        assertEquals("MRTT Home", parsed.name)
        assertEquals("mrtt.example.com", parsed.host)
        assertEquals("46000", parsed.port)

        val fields = MrttLink.importLink(link)
        assertNotNull(fields)
        fields!!
        assertEquals("MRTT Home", fields.name)
        assertEquals("mrtt.example.com", fields.server)
        assertEquals(46000, fields.serverPort)
        assertEquals("s3cret", fields.password)
        assertEquals(9, fields.workers)
        assertEquals(9000, fields.clientPort)
    }

    // ---------- JOREY ----------

    @Test
    fun joreyLinkRoundTrip() {
        val link = joreyLink()
        val parsed = valid(link)
        assertEquals(Protocol.JOREY, parsed.protocol)
        assertNull(parsed.name)
        assertEquals("203.0.113.10", parsed.host)
        assertEquals("4141", parsed.port)

        val config = JoreyLinkParser.parse(link).getOrThrow()
        assertEquals(1, config.version)
        assertEquals("203.0.113.10:4141", config.wss)
        assertEquals("203.0.113.10:4142", config.https)
        assertEquals("jorey.example.test", config.tlsName)
        assertEquals("luna-test-seed", config.seed)
        assertEquals("0123456789abcdef0123456789abcdef", config.clientId)
        assertEquals("ab".repeat(32), config.psk)
    }

    // ---------- ROVS ----------

    @Test
    fun rovsVkCallsRoundTrip() {
        val link = "rovs://connect?v=2&host=203.0.113.7&peer=46000&password=s3cret%2Bpw" +
            "&provider=vk_calls&hashes=a1b2c3d4e5f60718293a4b5c6d7e8f90+11223344556677889900aabbccddeeff" +
            "&power=20&name=%D0%94%D0%BE%D0%BC"
        val parsed = valid(link)
        assertEquals(Protocol.ROVS, parsed.protocol)
        assertEquals("Дом", parsed.name)
        assertEquals("203.0.113.7", parsed.host)
        assertEquals("46000", parsed.port)

        val rovslink = parsed.rovs
        assertNotNull(rovslink)
        rovslink!!
        assertEquals("203.0.113.7", rovslink.host)
        assertEquals(46000, rovslink.peerPort)
        assertEquals("s3cret+pw", rovslink.password)
        assertEquals(
            listOf("a1b2c3d4e5f60718293a4b5c6d7e8f90", "11223344556677889900aabbccddeeff"),
            rovslink.hashes,
        )
        assertEquals(RovsProvider.VK_CALLS, rovslink.provider)
        assertEquals("", rovslink.vkAccessToken)
        assertEquals(20, rovslink.power)
        assertEquals(rovslink, RovsLinkParser.parse(link).getOrThrow())
    }

    @Test
    fun rovsWorkspaceAndLegacyRoundTrip() {
        val workspace = "rovs://connect?v=2&host=203.0.113.7&peer=46000&password=s3cret" +
            "&provider=vk_workspace&workers=30&name=Work"
        val parsed = valid(workspace)
        assertEquals(Protocol.ROVS, parsed.protocol)
        assertEquals("Work", parsed.name)
        val link = parsed.rovs!!
        assertEquals(RovsProvider.VK_WORKSPACE, link.provider)
        assertEquals("s3cret", link.password)
        assertTrue(link.hashes.isEmpty())
        assertEquals(30, link.power)

        val legacy = valid("rovs://s3cret@203.0.113.7:46000")
        assertEquals(Protocol.ROVS, legacy.protocol)
        assertNull(legacy.name)
        assertEquals("203.0.113.7", legacy.host)
        assertEquals("46000", legacy.port)
        assertEquals("s3cret", legacy.rovs?.password)
    }

    // ---------- Битые ссылки ----------

    @Test
    fun rejectsGarbageAndWrongSchemes() {
        val raws = listOf(
            "",
            "   ",
            "short",
            "просто текст без схемы",
            "vpn.example.com:56000",
            "https://example.com",
            "http://vpn.example.com:56000",
            "ftp://vpn.example.com",
            "unknown://config?host=vpn.example.com&port=56000",
            "://vpn.example.com",
            "wdtt://",
        )
        raws.forEach(::assertRejected)
        assertNull(LinkParser.parse(null))
    }

    @Test
    fun rejectsLoopbackHosts() {
        val raws = listOf(
            "rovs://connect?v=2&host=127.0.0.1&peer=46000&password=pw",
            "rovs://connect?v=2&host=localhost&peer=46000&password=pw",
            "rovs://connect?v=2&host=0.0.0.0&peer=46000&password=pw",
            "rovs://connect?v=2&host=::1&peer=46000&password=pw",
            "wdtt://connect?v=1&host=127.0.0.1&dtls=56000&wg=56001&local=9000&password=pw",
            "wdtt://connect?v=1&host=localhost&dtls=56000&wg=56001&local=9000&password=pw",
            "wdtt://127.0.0.1:56000:56001:9000:pw",
            "wdtt://localhost:56000:56001:9000:pw",
            "qwdtt://config?peer=127.0.0.1:56000&pass=pw",
            "qwdtt://config?peer=localhost:56000&pass=pw",
            "qwdtt://config?peer=[::1]:56000&pass=pw",
            "qwdtt://config?peer=[127.0.0.1]:56000&pass=pw",
            "csqtt://connect?v=2&host=127.0.0.1&peer=46000&password=pw",
            "csqtt://connect?v=2&host=localhost&peer=46000&password=pw",
            "csqtt://connect?v=2&host=::1&peer=46000&password=pw",
            soarLink("127.0.0.1"),
            soarLink("localhost"),
            mrttLink("v=2&name=Loop&host=127.0.0.1&peer=46000&password=pw"),
            mrttLink("v=2&name=Loop&host=localhost&peer=46000&password=pw"),
            joreyLink("127.0.0.1:4141"),
            joreyLink("0.0.0.0:4141"),
            joreyLink("[::1]:4141"),
        )
        raws.forEach(::assertRejected)
    }

    @Test
    fun rejectsEmptyPasswords() {
        val raws = listOf(
            "rovs://connect?v=2&host=203.0.113.7&peer=46000&password=",
            "rovs://@203.0.113.7:46000",
            "wdtt://connect?v=1&host=vpn.example.com&dtls=56000&wg=56001&local=9000&password=",
            "wdtt://vpn.example.com:56000:56001:9000:",
            "wdtt://vpn.example.com:56000:56001:9000:#Home",
            "qwdtt://config?peer=vpn.example.com:56000&pass=",
            "qwdtt://config?peer=vpn.example.com:56000",
            "wdtt://vpn.example.com:56000:56001:9000:",
            "csqtt://connect?v=2&host=vpn.example.com&peer=46000&password=",
            "csqtt://connect?v=2&host=vpn.example.com&peer=46000",
            mrttLink("v=2&name=Empty&host=mrtt.example.com&peer=46000&password="),
        )
        raws.forEach(::assertRejected)
    }

    @Test
    fun rejectsBrokenCoreContainers() {
        val raws = listOf(
            "csqtt://not-a-valid-container",
            "csqtt://connect?v=1&host=vpn.example.com&peer=46000&password=pw",
            "csqtt://connect?v=2&host=vpn.example.com&peer=0&password=pw",
            "soar://not-a-valid-container",
            "mrtt://not-a-valid-container",
            mrttLink("v=2&name=Bad&host=mrtt.example.com&peer=70000&password=pw"),
            joreyLink("not-an-ip:4141"),
            "wdtt://connect?v=2&host=vpn.example.com&dtls=56000&wg=56001&local=9000&password=pw",
            "wdtt://connect?v=1&host=vpn.example.com&dtls=0&wg=56001&local=9000&password=pw",
            "qwdtt://config?peer=vpn.example.com:70000&pass=pw",
        )
        raws.forEach(::assertRejected)
    }

    @Test
    fun coreParsersRejectBrokenLinksWithoutThrowing() {
        val wdtt = listOf(
            "wdtt://garbage",
            "https://vpn.example.com",
            "wdtt://connect?v=1&host=127.0.0.1&dtls=56000&wg=56001&local=9000&password=pw",
            "wdtt://connect?v=1&host=vpn.example.com&dtls=56000&wg=56001&local=9000&password=",
            "wdtt://127.0.0.1:56000:56001:9000:pw",
            "wdtt://vpn.example.com:56000:56001:9000:",
        )
        for (raw in wdtt) assertInvalidNotThrowing("WdttLink $raw") { WdttLink.importLink(raw) != null }

        val qwdtt = listOf(
            "qwdtt://garbage",
            "https://vpn.example.com",
            "qwdtt://config?peer=127.0.0.1:56000&pass=pw",
            "qwdtt://config?peer=[::1]:56000&pass=pw",
            "qwdtt://config?peer=vpn.example.com:56000&pass=",
            "wdtt://127.0.0.1:56000:56001:9000:pw",
            "wdtt://vpn.example.com:56000:56001:9000:",
        )
        for (raw in qwdtt) assertInvalidNotThrowing("QwdttLink $raw") { QwdttLink.importLink(raw) != null }

        val csqtt = listOf(
            "csqtt://not-a-valid-container",
            "https://vpn.example.com",
            "csqtt://connect?v=2&host=127.0.0.1&peer=46000&password=pw",
            "csqtt://connect?v=2&host=vpn.example.com&peer=46000&password=",
        )
        for (raw in csqtt) assertInvalidNotThrowing("CsqttLink $raw") { CsqttLink.importLink(raw) != null }

        val soar = listOf(
            "soar://not-a-valid-container",
            "https://vpn.example.com",
            soarLink("127.0.0.1"),
            soarLink("localhost"),
        )
        for (raw in soar) assertInvalidNotThrowing("SoarLink $raw") { SoarLink.importLink(raw) != null }

        val mrtt = listOf(
            "mrtt://not-a-valid-container",
            "https://vpn.example.com",
            mrttLink("v=2&name=Loop&host=127.0.0.1&peer=46000&password=pw"),
            mrttLink("v=2&name=Empty&host=mrtt.example.com&peer=46000&password="),
        )
        for (raw in mrtt) assertInvalidNotThrowing("MrttLink $raw") { MrttLink.importLink(raw) != null }

        val jorey = listOf(
            "jorey://not-a-valid-container",
            "https://vpn.example.com",
            joreyLink("127.0.0.1:4141"),
            joreyLink("[::1]:4141"),
        )
        for (raw in jorey) assertInvalidNotThrowing("JoreyLinkParser $raw") { JoreyLinkParser.parse(raw).isSuccess }

        val rovs = listOf(
            "rovs://garbage",
            "https://vpn.example.com",
            "rovs://connect?v=2&host=127.0.0.1&peer=46000&password=pw",
            "rovs://connect?v=2&host=203.0.113.7&peer=46000&password=",
            "rovs://@203.0.113.7:46000",
        )
        for (raw in rovs) assertInvalidNotThrowing("RovsLinkParser $raw") { RovsLinkParser.parse(raw).isSuccess }
    }

    @Test
    fun formatLinkRefusesInvalidFields() {
        assertNull(
            CsqttLink.formatLink(
                server = "127.0.0.1",
                serverPort = 56000,
                password = "pw",
                hashes = emptyList(),
                vkAccessToken = "",
                name = "Loop",
                version = "",
            ),
        )
        assertNull(
            CsqttLink.formatLink(
                server = "vpn.example.com",
                serverPort = 56000,
                password = "",
                hashes = emptyList(),
                vkAccessToken = "",
                name = "Empty",
                version = "",
            ),
        )
        val key = Base64.getEncoder().encodeToString(ByteArray(32) { 7 })
        assertNull(SoarLink.formatLink(SoarConfig(name = "Loop", domain = "127.0.0.1", publicKey = key)))
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).map { optString(it) }
    }
}
