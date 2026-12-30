package app.mimic.vpn.core.jorey

import app.mimic.vpn.core.data.SecretCipher
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JoreyProfileStoreTest {

    private class FakeCipher : SecretCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray {
            val out = ByteArray(plaintext.size + 4)
            "enc!".toByteArray(Charsets.UTF_8).copyInto(out)
            for (index in plaintext.indices) {
                out[index + 4] = (plaintext[index].toInt() xor 0x5A).toByte()
            }
            return out
        }

        override fun decrypt(blob: ByteArray): ByteArray {
            require(blob.size >= 4 && String(blob, 0, 4, Charsets.UTF_8) == "enc!") {
                "повреждённый шифротекст"
            }
            return ByteArray(blob.size - 4) { index ->
                (blob[index + 4].toInt() xor 0x5A).toByte()
            }
        }
    }

    private val cipher = FakeCipher()
    private val store = JoreyProfileStore(cipher)

    private fun fullConfig() = JoreyConfig(
        version = 1,
        wss = "203.0.113.10:4141",
        https = "203.0.113.10:4142",
        tlsName = "jorey.example.test",
        caPem = "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n",
        seed = "luna-test-seed",
        clientId = "0123456789abcdef0123456789abcdef",
        psk = "ab".repeat(32),
    )

    @Test
    fun `encode then decode preserves config and hides secrets in plaintext`() {
        val config = fullConfig()
        val encoded = store.encode(config)
        val root = JSONObject(encoded)
        assertEquals(1, root.getInt("v"))
        assertEquals(config.wss, root.getString("wss"))
        assertEquals(config.https, root.getString("https"))
        assertEquals(config.tlsName, root.getString("tlsName"))
        assertEquals(config.caPem, root.getString("caPem"))
        assertEquals(config.clientId, root.getString("clientId"))
        // Секреты не должны встречаться в открытом JSON.
        assertFalse(encoded.contains(config.seed))
        assertFalse(encoded.contains(config.psk))
        val decoded = store.decode(encoded)
        assertEquals(config, decoded)
    }

    @Test
    fun `encode without clientId keeps clientId absent`() {
        val config = fullConfig().copy(clientId = null)
        val encoded = store.encode(config)
        assertFalse(JSONObject(encoded).has("clientId"))
        assertNull(store.decode(encoded).clientId)
    }

    @Test
    fun `decode accepts raw jorey link from vectors`() {
        val vectors = JoreyLinkParserTest.loadLinkVectors("jorey")
        val vector = vectors.first { it.getString("name") == "full_link_unpadded" && it.getBoolean("valid") }
        val decoded = store.decode(vector.getString("link"))
        assertEquals(vector.getJSONObject("expect").getString("psk"), decoded.psk)
        assertEquals(
            vector.getJSONObject("expect").optString("clientId").takeIf { it.isNotEmpty() },
            decoded.clientId,
        )
    }

    @Test
    fun `normalizeForStorage turns link into encrypted json`() {
        val vectors = JoreyLinkParserTest.loadLinkVectors("jorey")
        val link = vectors.first { it.getString("name") == "link_without_client_id" }.getString("link")
        val stored = store.normalizeForStorage(link)
        assertTrue(stored.startsWith("{"))
        assertTrue(JSONObject(stored).has("secrets"))
        val decoded = store.decode(stored)
        assertEquals(
            vectors.first { it.getString("name") == "link_without_client_id" }
                .getJSONObject("expect").getString("wss"),
            decoded.wss,
        )
    }

    @Test
    fun `toLink roundtrip is parseable and unpadded`() {
        val config = fullConfig()
        val link = JoreyConfigCodec.toLink(config)
        assertTrue(link.startsWith("jorey://"))
        assertFalse(link.substringAfter("jorey://").contains("="))
        assertEquals(config, JoreyLinkParser.parse(link).getOrThrow())
    }

    @Test
    fun `decode rejects garbage`() {
        for (input in listOf("", "   ", "not-a-link", "{", "{\"v\":2}", "{\"wss\":\"x\"}")) {
            try {
                store.decode(input)
                throw AssertionError("ожидалась ошибка декодирования для: '$input'")
            } catch (expected: JoreyProfileException) {
                assertFalse(expected.message.isNullOrBlank())
            }
        }
    }

    @Test
    fun `corrupted secrets blob fails with friendly error`() {
        val encoded = store.encode(fullConfig())
        val root = JSONObject(encoded)
        root.put("secrets", "!!!not-base64!!!")
        try {
            store.decode(root.toString())
            throw AssertionError("ожидалась ошибка декодирования")
        } catch (expected: JoreyProfileException) {
            assertEquals(JoreyErrorMessages.PROFILE_CORRUPT, expected.message)
        }
    }
}
