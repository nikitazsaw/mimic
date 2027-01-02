package app.mimic.vpn.core.soar

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SoarCoreConfigTest {

    private val rawKey = ByteArray(32) { (it * 7 + 3).toByte() }
    private val paddedKey = Base64.getEncoder().encodeToString(rawKey)
    private val unpaddedKey = paddedKey.trimEnd('=')

    private fun config(
        publicKey: String = unpaddedKey,
        domain: String = " tunnel.example.com ",
        soar: JSONObject? = null,
    ): SoarConfig = SoarConfig(
        name = "Soar",
        domain = domain,
        publicKey = publicKey,
        resolvers = listOf("77.88.8.8:53", "1.1.1.1:53"),
        soar = soar,
    )

    @Test
    fun `key without padding is normalized to padded base64`() {
        assertTrue(paddedKey.endsWith("="))
        assertFalse(unpaddedKey.contains('='))
        val json = SoarCoreConfig.build(config(), socksPort = 1080, socksUser = "user", socksPassword = "pass")
        assertEquals(paddedKey, json.getString("server_public_key"))
        assertEquals(32, Base64.getDecoder().decode(json.getString("server_public_key")).size)
    }

    @Test
    fun `build maps domain resolvers socks and credentials`() {
        val json = SoarCoreConfig.build(config(), socksPort = 1080, socksUser = "user", socksPassword = "pass")
        assertEquals("soar", json.getString("type"))
        assertEquals("tunnel.example.com", json.getString("domain"))
        assertEquals("127.0.0.1:1080", json.getString("socks"))
        assertEquals("user", json.getString("socks_user"))
        assertEquals("pass", json.getString("socks_pass"))
        assertEquals(2, json.getJSONArray("resolvers").length())
        assertEquals("77.88.8.8:53", json.getJSONArray("resolvers").getString(0))
        assertEquals("1.1.1.1:53", json.getJSONArray("resolvers").getString(1))
        assertEquals(0, json.getJSONArray("system_resolvers").length())
        assertEquals(unpaddedKey, json.getString("pubkey"))
        assertFalse(json.has("soar"))
    }

    @Test
    fun `system resolvers are passed through distinct like reference`() {
        val json = SoarCoreConfig.build(
            config(),
            socksPort = 1080,
            socksUser = "user",
            socksPassword = "pass",
            systemResolvers = listOf("192.168.1.1:53", "77.88.8.8:53", "192.168.1.1:53"),
        )
        val system = json.getJSONArray("system_resolvers")
        assertEquals(2, system.length())
        assertEquals("192.168.1.1:53", system.getString(0))
        assertEquals("77.88.8.8:53", system.getString(1))
    }

    @Test
    fun `domain trailing dot is normalized in core config`() {
        val json = SoarCoreConfig.build(config(domain = "  tunnel.example.com. "), 1080, "u", "p")
        assertEquals("tunnel.example.com", json.getString("domain"))
    }

    @Test
    fun `soar settings are passed to the core and omitted when empty`() {
        val settings = JSONObject()
            .put("discovery", false)
            .put("country", "RU")
            .put("transport", "tcp")
            .put("maxStreams", 16)
        val json = SoarCoreConfig.build(config(soar = settings), 1080, "u", "p")
        val soar = json.getJSONObject("soar")
        assertFalse(soar.getBoolean("discovery"))
        assertEquals("RU", soar.getString("country"))
        assertEquals("tcp", soar.getString("transport"))
        assertEquals(16, soar.getInt("maxStreams"))

        val without = SoarCoreConfig.build(config(soar = JSONObject()), 1080, "u", "p")
        assertFalse(without.has("soar"))
        assertNull(without.optJSONObject("soar"))
    }

    @Test
    fun `already padded key passes through unchanged`() {
        val json = SoarCoreConfig.build(config(publicKey = paddedKey), 1080, "u", "p")
        assertEquals(paddedKey, json.getString("server_public_key"))
    }

    @Test
    fun `core config keys match reference private config`() {
        val settings = JSONObject().put("country", "RU")
        val full = SoarCoreConfig.build(
            config(soar = settings),
            socksPort = 1080,
            socksUser = "u",
            socksPassword = "p",
            systemResolvers = listOf("192.168.1.1:53"),
        )
        assertEquals(
            setOf(
                "type", "domain", "pubkey", "server_public_key", "resolvers",
                "system_resolvers", "socks", "socks_user", "socks_pass", "soar",
            ),
            full.keys().asSequence().toSet(),
        )
        val withoutSettings = SoarCoreConfig.build(config(), 1080, "u", "p")
        assertEquals(
            setOf(
                "type", "domain", "pubkey", "server_public_key", "resolvers",
                "system_resolvers", "socks", "socks_user", "socks_pass",
            ),
            withoutSettings.keys().asSequence().toSet(),
        )
    }

    @Test
    fun `invalid key throws illegal state`() {
        for (key in listOf("not-base64!!!", Base64.getEncoder().encodeToString(ByteArray(16)), "")) {
            val error = runCatching {
                SoarCoreConfig.build(config(publicKey = key), socksPort = 1080, socksUser = "u", socksPassword = "p")
            }.exceptionOrNull()
            assertTrue("key=$key error=$error", error is IllegalStateException)
            assertEquals(SoarErrorMessages.KEY_INVALID, error?.message)
        }
    }

    @Test
    fun `invalid domain throws illegal state`() {
        val error = runCatching {
            SoarCoreConfig.build(config(domain = "localhost"), socksPort = 1080, socksUser = "u", socksPassword = "p")
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(SoarErrorMessages.SERVER_REQUIRED, error?.message)
    }

    @Test
    fun `invalid socks listener and credentials throw illegal state`() {
        for (port in listOf(0, -1, 65_536)) {
            val error = runCatching {
                SoarCoreConfig.build(config(), socksPort = port, socksUser = "u", socksPassword = "p")
            }.exceptionOrNull()
            assertTrue("port=$port error=$error", error is IllegalStateException)
            assertEquals(SoarErrorMessages.CORE_START_FAILED, error?.message)
        }
        for ((user, pass) in listOf("" to "p", "u" to "", "u".repeat(256) to "p", "u" to "p".repeat(256))) {
            val error = runCatching {
                SoarCoreConfig.build(config(), socksPort = 1080, socksUser = user, socksPassword = pass)
            }.exceptionOrNull()
            assertTrue("user=${user.length} pass=${pass.length} error=$error", error is IllegalStateException)
            assertEquals(SoarErrorMessages.CORE_START_FAILED, error?.message)
        }
    }
}
