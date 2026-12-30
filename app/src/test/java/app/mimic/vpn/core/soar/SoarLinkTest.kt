package app.mimic.vpn.core.soar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class SoarLinkTest {

    private val key = Base64.getEncoder().encodeToString(ByteArray(32) { 7 })

    @Test
    fun formatLinkRoundTripKeepsDomainAndResolversApart() {
        val config = SoarConfig(
            name = "Soar",
            domain = "vpn.example.com",
            publicKey = key,
            resolvers = listOf("8.8.8.8:53", "1.1.1.1:53"),
        )
        val link = SoarLink.formatLink(config)
        assertNotNull(link)
        val parsed = SoarLink.importLink(link!!)
        assertNotNull(parsed)
        assertEquals("vpn.example.com", parsed!!.domain)
        assertEquals(key, parsed.publicKey)
        assertEquals(listOf("8.8.8.8:53", "1.1.1.1:53"), parsed.resolvers)
    }

    @Test
    fun formatLinkRejectsInvalidConfig() {
        assertNull(SoarLink.formatLink(SoarConfig(domain = "", publicKey = key)))
        assertNull(SoarLink.formatLink(SoarConfig(domain = "vpn.example.com", publicKey = "bad")))
    }
}
