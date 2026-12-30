package app.mimic.vpn.core.soar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    ): SoarConfig = SoarConfig(
        name = "Soar",
        domain = domain,
        publicKey = publicKey,
        resolvers = listOf("77.88.8.8:53", "1.1.1.1:53"),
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
    }

    @Test
    fun `already padded key passes through unchanged`() {
        val json = SoarCoreConfig.build(config(publicKey = paddedKey), 1080, "u", "p")
        assertEquals(paddedKey, json.getString("server_public_key"))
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
}
