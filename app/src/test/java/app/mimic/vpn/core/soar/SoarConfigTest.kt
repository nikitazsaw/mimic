package app.mimic.vpn.core.soar

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SoarConfigTest {

    private val key = Base64.getEncoder().encodeToString(ByteArray(32) { 5 })

    private fun config(
        domain: String = "tunnel.example.com",
        publicKey: String = key,
    ) = SoarConfig(name = "Soar", domain = domain, publicKey = publicKey)

    @Test
    fun `valid domain and key pass validation`() {
        assertNull(config().validationError())
        assertNull(config(domain = "  tunnel.example.com  ").validationError())
        assertNull(config(domain = "a-b.c-d.example.com").validationError())
        assertNull(config(publicKey = key.trimEnd('=')).validationError())
    }

    @Test
    fun `trailing dot is normalized like reference parseFromJson`() {
        val dotted = config(domain = "  tunnel.example.com.  ")
        assertNull(dotted.validationError())
        assertEquals("tunnel.example.com", dotted.normalizedDomain())
        assertEquals("tunnel.example.com", config(domain = "tunnel.example.com..").normalizedDomain())
        assertEquals(SoarErrorMessages.SERVER_REQUIRED, config(domain = ".").validationError())
    }

    @Test
    fun `domain rejects empty no dot bad chars and bad labels`() {
        val invalid = listOf(
            "",
            "   ",
            "localhost",
            "tunnel .example.com",
            "tunnel/ex.example.com",
            "-tunnel.example.com",
            "tunnel-.example.com",
            "tun_nel.example.com",
            "а.пример.рф",
            "a".repeat(42) + ".com",
        )
        for (domain in invalid) {
            assertEquals("domain=$domain", SoarErrorMessages.SERVER_REQUIRED, config(domain = domain).validationError())
        }
    }

    @Test
    fun `loopback domains are rejected`() {
        for (domain in listOf("127.0.0.1", "127.1.2.3", "0.0.0.0")) {
            assertEquals("domain=$domain", SoarErrorMessages.SERVER_REQUIRED, config(domain = domain).validationError())
        }
    }

    @Test
    fun `domain length limit is enforced at boundary`() {
        val okDomain = "b".repeat(41) + ".com"
        assertEquals(45, okDomain.length)
        assertNull(config(domain = okDomain).validationError())
        val tooLong = "b".repeat(42) + ".com"
        assertEquals(46, tooLong.length)
        assertEquals(SoarErrorMessages.SERVER_REQUIRED, config(domain = tooLong).validationError())
    }

    @Test
    fun `domain check runs before key check`() {
        assertEquals(
            SoarErrorMessages.SERVER_REQUIRED,
            SoarConfig(domain = "bad", publicKey = "bad").validationError(),
        )
    }

    @Test
    fun `key rejects bad base64 wrong length and empty`() {
        val invalid = listOf(
            "",
            "   ",
            "not-base64!!!",
            Base64.getEncoder().encodeToString(ByteArray(31)),
            Base64.getEncoder().encodeToString(ByteArray(33)),
            Base64.getEncoder().encodeToString(ByteArray(16)),
        )
        for (publicKey in invalid) {
            assertEquals(
                "key=$publicKey",
                SoarErrorMessages.KEY_INVALID,
                config(publicKey = publicKey).validationError(),
            )
        }
    }

    @Test
    fun `key accepts unpadded padded and padded with whitespace`() {
        val raw = ByteArray(32) { (it * 11 + 1).toByte() }
        val standard = Base64.getEncoder().encodeToString(raw)
        assertNull(config(publicKey = standard.trimEnd('=')).validationError())
        assertNull(config(publicKey = standard).validationError())
        assertNull(config(publicKey = "  $standard  ").validationError())
    }

    @Test
    fun `resolvers with line breaks are rejected`() {
        val withNewline = SoarConfig(
            domain = "tunnel.example.com",
            publicKey = key,
            resolvers = listOf("8.8.8.8:53\n1.1.1.1:53"),
        )
        assertEquals(SoarErrorMessages.PROFILE_CORRUPT, withNewline.validationError())
        val withCr = withNewline.copy(resolvers = listOf("8.8.8.8:53\r"))
        assertEquals(SoarErrorMessages.PROFILE_CORRUPT, withCr.validationError())
    }

    @Test
    fun `fromJson parses soar profile and trims fields`() {
        val json = JSONObject()
            .put("type", "soar")
            .put("name", "My Soar")
            .put("domain", "  vpn.example.com. ")
            .put("pubkey", "  $key  ")
            .put("resolvers", JSONArray().put("8.8.8.8:53").put("").put("  ").put("1.1.1.1:53"))
            .put("soar", JSONObject().put("discovery", false).put("country", "ru"))
        val parsed = SoarConfig.fromJson(json)
        assertNotNull(parsed)
        assertEquals("My Soar", parsed!!.name)
        assertEquals("vpn.example.com", parsed.domain)
        assertEquals("vpn.example.com", parsed.normalizedDomain())
        assertEquals(key, parsed.publicKey)
        assertEquals(listOf("8.8.8.8:53", "1.1.1.1:53"), parsed.resolvers)
        val soar = parsed.soarSettings()
        assertNotNull(soar)
        assertFalse(soar!!.getBoolean("discovery"))
        assertEquals("ru", soar.getString("country"))
        assertNull(parsed.validationError())
    }

    @Test
    fun `fromJson falls back to tag for name`() {
        val parsed = SoarConfig.fromJson(
            JSONObject().put("type", "soar").put("tag", "Tagged").put("domain", "vpn.example.com").put("pubkey", key),
        )
        assertNotNull(parsed)
        assertEquals("Tagged", parsed!!.name)
    }

    @Test
    fun `fromJson ignores empty or non-object soar settings`() {
        val base = JSONObject().put("type", "soar").put("domain", "vpn.example.com").put("pubkey", key)
        assertNull(SoarConfig.fromJson(JSONObject(base.toString()).put("soar", JSONObject()))!!.soarSettings())
        assertNull(SoarConfig.fromJson(JSONObject(base.toString()).put("soar", "text"))!!.soarSettings())
    }

    @Test
    fun `fromJson rejects other types and defaults missing fields`() {
        assertNull(SoarConfig.fromJson(JSONObject().put("type", "wdtt")))
        assertNull(SoarConfig.fromJson(JSONObject()))

        val minimal = SoarConfig.fromJson(JSONObject().put("type", "soar"))
        assertNotNull(minimal)
        assertEquals("", minimal!!.name)
        assertEquals("", minimal.domain)
        assertEquals("", minimal.publicKey)
        assertTrue(minimal.resolvers.isEmpty())
        assertNull(minimal.soarSettings())
        assertEquals(SoarErrorMessages.SERVER_REQUIRED, minimal.validationError())
    }
}
