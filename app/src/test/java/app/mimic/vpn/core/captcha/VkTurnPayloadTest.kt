package app.mimic.vpn.core.captcha

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class VkTurnPayloadTest {

    private val hash = "abcdefghijklmnop"

    @Test
    fun encodesCredentialsAsBase64JsonAfterHash() {
        val wire = VkTurnPayload.encode(
            hash,
            """{"username":"turn-user","credential":"turn-pass","urls":["turn:relay.example:3478?transport=udp"]}""",
        )
        assertNotNull(wire)
        assertEquals(hash, wire!!.substringBefore('|'))
        val json = JSONObject(String(Base64.getDecoder().decode(wire.substringAfter('|')), Charsets.UTF_8))
        assertEquals("turn-user", json.getString("u"))
        assertEquals("turn-pass", json.getString("p"))
        assertEquals(1, json.getJSONArray("urls").length())
        assertFalse(wire.contains("turn-pass"))
        assertEquals("TURN_CREDS|$wire", CaptchaProtocol.answer(CaptchaRequest.TurnCreds(hash), wire))
    }

    @Test
    fun rejectsInvalidPayloads() {
        assertNull(VkTurnPayload.encode("short", """{"username":"u","credential":"p","urls":["turn:relay:3478"]}"""))
        assertNull(VkTurnPayload.encode(hash, """{"username":"u","credential":"","urls":["turn:relay:3478"]}"""))
        assertNull(VkTurnPayload.encode(hash, """{"username":"","credential":"p","urls":["turn:relay:3478"]}"""))
        assertNull(VkTurnPayload.encode(hash, """{"username":"u","credential":"p","urls":[]}"""))
        assertNull(VkTurnPayload.encode(hash, """{"username":"u","credential":"p","urls":["https://evil.example"]}"""))
        assertNull(VkTurnPayload.encode(hash, """{"username":"u","credential":"p","urls":["turn:relay:3478","stun:relay:3478"]}"""))
        assertNull(VkTurnPayload.encode(hash, "not json"))
    }

    @Test
    fun acceptsTurnsUrlsAndJsonResponseWrapper() {
        val payload = VkTurnPayload.encode(
            hash,
            """{"username":"u","credential":"p","urls":["turn:relay:3478","turns:relay:5349"]}""",
        )
        assertNotNull(payload)
        val json = JSONObject(String(Base64.getDecoder().decode(payload!!.substringAfter('|')), Charsets.UTF_8))
        assertEquals(2, json.getJSONArray("urls").length())
    }
}
