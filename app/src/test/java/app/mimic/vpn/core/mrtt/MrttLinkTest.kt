package app.mimic.vpn.core.mrtt

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Векторы [docs/mrtt-test-vectors.json] сгенерированы по контракту референса
 * (AES-256-GCM, ключ `mrtt-chiper-key`, nonce = HMAC-SHA256 от plaintextа).
 */
class MrttLinkTest {

    private val v2Link =
        "mrtt://ohRbUjauzrWUxuI6PmMJafkouPQ7p-k_hO6xEYfcyKyQQPkqn477ZXL8Q0FAlrKWNWWOKcNVGaJWGdP0x1hoOyKaOW8Uq2CRotbE8wOIeLY8o8Y_UNtQfpSXFAm2yYGm4LJdwKf4QKIhRG4RFJli65YLXZxT6ThxTiGb"

    private val v3Link =
        "mrtt://cN7iOgTerfFNRURxOjcI_3ot70fju3z3MWVriRAsbyBAHw_QyqdCguEPRurlAk8FrQYUUFfoWXHE6shJDXVGN9iIQeG58FxDUlB6wG35ghm_k9OEV4zoefOll5iFN-IgGc6oBZSpC2BYEihyNrjnDr_5xY4FMGi9aPiLw9vLMgyLn7lof6J_bDdyZtF1qeTKEXi1JfUSQh2SU28n7edGXetfTHbbsAJaIu5vlIxcDG16IQxReCTP6ugUDByvfJcuHlojrMQIGScFsG8GYyUXcNOaEnY1vSDwlWlTZRjARRRAhG9EEPSr3KBUewujU7eNb1CiAh0_j04qJKrqENyn54tYL4IC2Ds4iJ3o_iLjF6epHnS183a4UojxS-Pr8vq__IERyBP02W9z886cjrtdj7bcZjJclsRo-gmEBzNZk490ckmTSAH0MX-8F2dWKTPCKFA1gx0yaeYJdEUthPeepziNcHYdcOP8ovK5g4PPjErrZAX9cUutYTB3fAqPpQ6eu4rbyyPpE18yFTt2RiAyiABG_fa7lO0k1ERuWdeBFd_D4TGjaipR1Q_LkHYPYbAM5YQGWSF56A"

    @Test
    fun `decrypts pinned v2 vector`() {
        val fields = MrttLink.importLink(v2Link)
        assertNotNull(fields)
        assertEquals("Test MRTT", fields!!.name)
        assertEquals("mrtt.example.com", fields.server)
        assertEquals(46000, fields.serverPort)
        assertEquals("hunter2-pass", fields.password)
        assertEquals(9, fields.workers)
        assertEquals(9000, fields.clientPort)
        assertEquals("vk", fields.provider)
        assertEquals("", fields.binding)
        assertTrue(fields.useServer)
    }

    @Test
    fun `decrypts pinned v3 vector with binding`() {
        val fields = MrttLink.importLink(v3Link)
        assertNotNull(fields)
        assertEquals("V3 MRTT", fields!!.name)
        assertEquals("vk", fields.provider)
        assertTrue(fields.binding.isNotEmpty())
    }

    @Test
    fun `roundtrip encrypt decrypt`() {
        val plain =
            "v=2&name=Test+MRTT&host=mrtt.example.com&peer=46000&password=hunter2-pass&workers=9&client=9000"
        val link = MrttLink.SCHEME + MrttLink.encrypt(plain)
        assertEquals(plain, MrttLink.decrypt(link.removePrefix(MrttLink.SCHEME)))
        val fields = MrttLink.importLink(link)
        assertNotNull(fields)
        assertEquals("Test MRTT", fields!!.name)
    }

    @Test
    fun `rejects tampered link`() {
        val tampered = v2Link.dropLast(5) + "AAAAA"
        assertNull(MrttLink.importLink(tampered))
    }

    @Test
    fun `rejects non-mrtt input`() {
        assertNull(MrttLink.importLink("https://example.com"))
        assertNull(MrttLink.importLink(""))
        assertNull(MrttLink.importLink("mrtt://not-base64!!!"))
        assertFalse(MrttLink.isLink("mrttlink://abc"))
    }

    @Test
    fun `query rejects duplicate keys`() {
        assertNull(MrttLink.query("v=2&host=a&peer=1&host=b"))
        assertNull(MrttLink.query("name=a"))
    }

    @Test
    fun `query accepts amp entities`() {
        val values = MrttLink.query("v=2&amp;host=a&amp;peer=1")
        assertNotNull(values)
        assertEquals("a", values!!["host"])
    }

    @Test
    fun `displayAddress brackets ipv6`() {
        assertEquals("[2001:db8::1]:46000", MrttLink.displayAddress("2001:db8::1", 46000))
        assertEquals("mrtt.example.com:46000", MrttLink.displayAddress("mrtt.example.com", 46000))
    }

    @Test
    fun `validGrant checks every field`() {
        val peer = "mrtt.example.com:46000"
        val grant = JSONObject()
            .put("provider", "vk")
            .put("peer", peer)
            .put("url", "https://mrtt.example.com:56002/api/turn-binding")
            .put("grant", "a".repeat(43))
            .put("pin", "")
        assertTrue(MrttLink.validGrant(grant, peer))
        assertFalse(MrttLink.validGrant(grant.put("grant", "short"), peer))
        assertFalse(MrttLink.validGrant(grant.put("grant", "a".repeat(43)).put("provider", "teams"), peer))
        assertFalse(
            MrttLink.validGrant(
                grant.put("provider", "vk").put("url", "http://mrtt.example.com/api/turn-binding"),
                peer,
            ),
        )
    }
}
