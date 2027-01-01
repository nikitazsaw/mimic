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

class SoarLinkTest {

    private val key = Base64.getEncoder().encodeToString(ByteArray(32) { 7 })

    private fun encode(body: JSONObject, urlSafe: Boolean = false): String {
        val raw = body.toString().toByteArray(Charsets.UTF_8)
        val encoder = if (urlSafe) Base64.getUrlEncoder().withoutPadding() else Base64.getEncoder().withoutPadding()
        return "soar://" + encoder.encodeToString(raw)
    }

    private fun profileLink(
        profile: JSONObject,
        schema: String = "whitedns.profile",
        urlSafe: Boolean = false,
    ): String = encode(JSONObject().put("schema", schema).put("profile", profile), urlSafe)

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

    @Test
    fun formatLinkProducesWhiteDnsProfileWithoutResolvers() {
        val link = SoarLink.formatLink(
            SoarConfig(name = "My Soar", domain = "vpn.example.com", publicKey = key),
        )
        assertNotNull(link)
        assertTrue(link!!.startsWith("soar://"))
        val decoded = link.removePrefix("soar://")
        assertFalse(decoded.contains('='))
        val body = JSONObject(String(Base64.getUrlDecoder().decode(decoded), Charsets.UTF_8))
        assertEquals("whitedns.profile", body.getString("schema"))
        assertEquals("soar", body.getString("import_type"))
        val profile = body.getJSONObject("profile")
        assertEquals("My Soar", profile.getString("name"))
        assertFalse(profile.has("resolvers"))
        assertEquals("vpn.example.com", profile.getJSONObject("server").getString("domain"))
        assertEquals(key, profile.getJSONObject("server").getString("public_key"))

        val parsed = SoarLink.importLink(link)!!
        assertEquals("My Soar", parsed.name)
        assertTrue(parsed.resolvers.isEmpty())
    }

    @Test
    fun isLinkMatchesSchemeIgnoringCaseAndSurroundingSpaces() {
        assertTrue(SoarLink.isLink("soar://abc"))
        assertTrue(SoarLink.isLink("  SOAR://abc  "))
        assertFalse(SoarLink.isLink("https://abc"))
        assertFalse(SoarLink.isLink("soar:abc"))
        assertFalse(SoarLink.isLink(""))
    }

    @Test
    fun importLinkRejectsForeignAndBrokenContainers() {
        assertNull(SoarLink.importLink(""))
        assertNull(SoarLink.importLink("https://example.com/soar"))
        assertNull(SoarLink.importLink("soar://"))
        assertNull(SoarLink.importLink("soar://!!!not-base64!!!"))
        assertNull(SoarLink.importLink(encode(JSONObject().put("schema", "whitedns.profile"))))
        assertNull(SoarLink.importLink(encode(JSONObject().put("schema", "other").put("profile", JSONObject()))))
        assertNull(SoarLink.importLink(profileLink(JSONObject().put("name", "No server"))))
        assertNull(SoarLink.importLink(profileLink(JSONObject().put("server", JSONObject()))))
        assertNull(SoarLink.importLink(encode(JSONObject().put("profile", JSONObject().put("server", JSONObject())))))
        assertNull(SoarLink.importLink("soar://" + "A".repeat(70_000)))
    }

    @Test
    fun importLinkPrefersFirstNonEmptyDomainFromList() {
        val server = JSONObject()
            .put("domain", "fallback.example.com")
            .put("public_key", key)
            .put("domains", JSONArray().put("  ").put(" first.example.com ").put("second.example.com"))
        val profile = JSONObject()
            .put("name", "Soar")
            .put("server", server)
            .put("resolvers", JSONArray().put("").put(" 9.9.9.9:53 ").put("   "))
        val parsed = SoarLink.importLink(profileLink(profile))
        assertNotNull(parsed)
        assertEquals("first.example.com", parsed!!.domain)
        assertEquals(listOf("9.9.9.9:53"), parsed.resolvers)
        assertNull(parsed.validationError())
    }

    @Test
    fun importLinkFallsBackToServerDomainAndAcceptsUrlSafeBase64() {
        val server = JSONObject()
            .put("domain", " fallback.example.com ")
            .put("public_key", " sys")
        // "sys" is not a valid Soar key, but import must still map fields verbatim.
        val link = profileLink(JSONObject().put("server", server).put("name", "Raw"), urlSafe = true)
        val parsed = SoarLink.importLink(link)
        assertNotNull(parsed)
        assertEquals("fallback.example.com", parsed!!.domain)
        assertEquals("sys", parsed.publicKey)
        assertEquals("Raw", parsed.name)
    }

    @Test
    fun importLinkStripsFragmentAndQueryAndPadding() {
        val body = JSONObject()
            .put("schema", "whitedns.profile")
            .put(
                "profile",
                JSONObject()
                    .put("name", "Soar")
                    .put("server", JSONObject().put("domain", "vpn.example.com").put("public_key", key)),
            )
        val padded = "soar://" + Base64.getEncoder().encodeToString(body.toString().toByteArray(Charsets.UTF_8))
        assertNotNull(SoarLink.importLink(padded))
        assertNotNull(SoarLink.importLink(padded + "#frag"))
        assertNotNull(SoarLink.importLink(padded + "?x=1"))
        assertNotNull(SoarLink.importLink("  $padded  "))
    }

    @Test
    fun formatLinkUsesUrlSafeAlphabetVersionAndSoarSettings() {
        val settings = JSONObject()
            .put("discovery", false)
            .put("country", "RU")
            .put("transport", "tcp")
        val config = SoarConfig(
            name = "Soar",
            domain = "vpn.example.com.",
            publicKey = key,
            resolvers = listOf("8.8.8.8:53"),
            soar = settings,
        )
        val link = SoarLink.formatLink(config)
        assertNotNull(link)
        val payload = link!!.removePrefix("soar://")
        assertFalse(payload.contains('+'))
        assertFalse(payload.contains('/'))
        assertFalse(payload.contains('='))
        val body = JSONObject(String(Base64.getUrlDecoder().decode(payload), Charsets.UTF_8))
        assertEquals(1, body.getInt("version"))
        val profile = body.getJSONObject("profile")
        assertEquals("vpn.example.com", profile.getJSONObject("server").getString("domain"))
        val decodedSettings = profile.getJSONObject("soarSettings")
        assertFalse(decodedSettings.getBoolean("discovery"))
        assertEquals("RU", decodedSettings.getString("country"))
        assertEquals("tcp", decodedSettings.getString("transport"))

        val parsed = SoarLink.importLink(link)!!
        assertEquals("vpn.example.com", parsed.domain)
        assertEquals("vpn.example.com", parsed.normalizedDomain())
        val parsedSettings = parsed.soarSettings()
        assertNotNull(parsedSettings)
        assertFalse(parsedSettings!!.getBoolean("discovery"))
        assertEquals("RU", parsedSettings.getString("country"))
        assertEquals("tcp", parsedSettings.getString("transport"))
        assertNull(parsed.validationError())
    }

    @Test
    fun importLinkReadsSoarSettingsAndIgnoresEmptyOnes() {
        val server = JSONObject().put("domain", "vpn.example.com").put("public_key", key)
        val withSettings = JSONObject()
            .put("name", "Soar")
            .put("server", server)
            .put("soarSettings", JSONObject().put("country", "DE").put("maxStreams", 8))
        val parsed = SoarLink.importLink(profileLink(withSettings))
        assertNotNull(parsed)
        assertEquals("DE", parsed!!.soarSettings()!!.getString("country"))
        assertEquals(8, parsed.soarSettings()!!.getInt("maxStreams"))

        val emptySettings = JSONObject()
            .put("name", "Soar")
            .put("server", JSONObject().put("domain", "vpn.example.com").put("public_key", key))
            .put("soarSettings", JSONObject())
        val parsedEmpty = SoarLink.importLink(profileLink(emptySettings))
        assertNotNull(parsedEmpty)
        assertNull(parsedEmpty!!.soarSettings())
    }

    @Test
    fun importLinkNormalizesTrailingDotAndRejectsLoopback() {
        val server = JSONObject().put("domain", " vpn.example.com. ").put("public_key", key)
        val parsed = SoarLink.importLink(profileLink(JSONObject().put("name", "Soar").put("server", server)))
        assertNotNull(parsed)
        assertEquals("vpn.example.com", parsed!!.domain)
        assertNull(parsed.validationError())

        val loopback = JSONObject().put("domain", "127.0.0.1.").put("public_key", key)
        assertNull(SoarLink.importLink(profileLink(JSONObject().put("server", loopback))))
    }

    @Test
    fun importLinkKeepsResolversWithLineBreaksForValidationToReject() {
        val server = JSONObject().put("domain", "vpn.example.com").put("public_key", key)
        val profile = JSONObject()
            .put("name", "Soar")
            .put("server", server)
            .put("resolvers", JSONArray().put("8.8.8.8:53\n1.1.1.1:53"))
        val parsed = SoarLink.importLink(profileLink(profile))
        assertNotNull(parsed)
        assertEquals(SoarErrorMessages.PROFILE_CORRUPT, parsed!!.validationError())
        assertNull(SoarLink.formatLink(parsed))
    }
}
