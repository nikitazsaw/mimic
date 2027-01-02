package app.mimic.vpn.core.mrtt

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MrttConfigTest {

    private fun validConfig(): MrttConfig = MrttConfig(
        server = "mrtt.example.com",
        serverPort = 46000,
        password = "hunter2-pass",
        provider = "vk",
        serverAccess = """{"pin":"sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","dk":"0123456789abcdef","dns":"dns.mrtt.example.com"}""",
    )

    @Test
    fun `valid profile passes validation`() {
        assertNull(validConfig().validationError())
    }

    @Test
    fun `rejects blank server bad port and bad password`() {
        assertNotNull(validConfig().copy(server = " ").validationError())
        assertNotNull(validConfig().copy(serverPort = 0).validationError())
        assertNotNull(validConfig().copy(serverPort = 70000).validationError())
        assertNotNull(validConfig().copy(password = "").validationError())
        assertNotNull(validConfig().copy(password = "a|b").validationError())
        assertNotNull(validConfig().copy(password = "п".repeat(200)).validationError())
    }

    @Test
    fun `rejects unknown provider and srtp mode`() {
        assertNotNull(validConfig().copy(provider = "jitsi").validationError())
        assertNotNull(validConfig().copy(srtpMode = "bogus").validationError())
    }

    @Test
    fun `teams provider needs no binding`() {
        val config = validConfig().copy(provider = "teams", serverAccess = "")
        assertNull(config.validationError())
    }

    @Test
    fun `coreConfig without binding and account reports missing account`() {
        val config = validConfig().copy(serverAccess = "", useServer = false)
        assertNull(config.validationError())
        val error = runCatching {
            MrttCoreConfig.build(
                config, "device-1", null,
                socksPort = 1080, udpPort = 1081, socksUser = "u", socksPassword = "p",
            )
        }.exceptionOrNull()
        assertEquals(MrttErrorMessages.ACCOUNT_REQUIRED, error?.message)
    }

    @Test
    fun `serverBinding derives grant from password`() {
        val grant = validConfig().serverBinding("vk")
        assertEquals("vk", grant.optString("provider"))
        assertEquals("mrtt.example.com:46000", grant.optString("peer"))
        assertEquals("https://mrtt.example.com:56002/api/turn-binding", grant.optString("url"))
        assertEquals(43, grant.optString("grant").length)
        assertEquals("sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", grant.optString("pin"))
        assertEquals("0123456789abcdef", grant.optString("dk"))
        assertEquals("dns.mrtt.example.com", grant.optString("dns"))
    }

    @Test
    fun `bindingGrant is a stable sha256 urlsafe vector`() {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest("mrtt-turn-binding\u0000vk\u0000hunter2-pass".toByteArray(Charsets.UTF_8))
        val expected = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        assertEquals(expected, MrttConfig.bindingGrant("vk", "hunter2-pass"))
        assertEquals(43, expected.length)
    }

    @Test
    fun `fromJson parses profile json and rejects invalid`() {
        val json = validConfig().toJson()
        val parsed = MrttConfig.fromJson(json)
        assertNotNull(parsed)
        assertEquals("mrtt.example.com", parsed!!.server)
        assertEquals(46000, parsed.serverPort)
        assertEquals(46000, json.optInt("server_port"))
        assertNull(MrttConfig.fromJson(JSONObject().put("type", "other")))
        val broken = validConfig().copy(server = "").toJson()
        assertNull(MrttConfig.fromJson(broken))
    }

    @Test
    fun `fromJson normalizes turn transport like reference`() {
        fun parsed(value: Any?): MrttConfig? {
            val json = JSONObject()
                .put("type", "mrtt")
                .put("server", "mrtt.example.com")
                .put("password", "hunter2-pass")
                .put("provider", "teams")
            if (value != null) json.put("turn_transport", value)
            return MrttConfig.fromJson(json)
        }
        assertEquals("udp", parsed(null)!!.turnTransport)
        assertEquals("udp", parsed("")!!.turnTransport)
        assertEquals("udp", parsed("udp")!!.turnTransport)
        assertEquals("tcp", parsed("tcp")!!.turnTransport)
        assertEquals("tcp", parsed("tcp_tls")!!.turnTransport)
        assertEquals("tcp", parsed("tls")!!.turnTransport)
    }

    @Test
    fun `fromJson reads profile device id and transport alias`() {
        val parsed = MrttConfig.fromJson(
            JSONObject()
                .put("type", "mrtt")
                .put("server", "mrtt.example.com")
                .put("password", "hunter2-pass")
                .put("transport", "max")
                .put("device_id", "profile-device"),
        )!!
        assertEquals("profile-device", parsed.deviceId)
        assertEquals("max", parsed.provider)
        val roundTrip = MrttConfig.fromJson(parsed.toJson())!!
        assertEquals("profile-device", roundTrip.deviceId)
    }

    @Test
    fun `coreConfig builds binding from server access`() {
        val built = MrttCoreConfig.build(
            validConfig(), "device-1", null,
            socksPort = 1080, udpPort = 1081, socksUser = "u", socksPassword = "p",
        )
        assertEquals("mrtt.example.com:46000", built.optString("peer"))
        assertEquals("vk", built.optJSONObject("binding")!!.optString("provider"))
        assertEquals(validConfig().workers, built.optInt("workers"))
        assertNull(built.opt("turn_account"))
        assertNull(built.opt("teams"))
    }
}
