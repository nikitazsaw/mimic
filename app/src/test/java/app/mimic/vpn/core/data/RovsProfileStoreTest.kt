package app.mimic.vpn.core.data

import app.mimic.vpn.core.model.DomainRouting
import app.mimic.vpn.core.model.IpRouting
import app.mimic.vpn.core.model.RovsCaptchaMode
import app.mimic.vpn.core.model.RovsConfig
import app.mimic.vpn.core.model.RovsFingerprint
import app.mimic.vpn.core.model.RovsObfs
import app.mimic.vpn.core.model.RovsProvider
import app.mimic.vpn.core.model.RovsSrtpMode
import app.mimic.vpn.core.model.RovsTurnTransport
import app.mimic.vpn.core.model.RovsVkAuthMode
import app.mimic.vpn.core.model.RovsVkHashMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RovsProfileStoreTest {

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
    private val store = RovsProfileStore(cipher)

    private fun fullConfig() = RovsConfig(
        host = "203.0.113.7",
        peerPort = 46000,
        password = "s3cret+pw",
        provider = RovsProvider.VK_CALLS,
        hashes = listOf(
            "a1b2c3d4e5f60718293a4b5c6d7e8f90",
            "11223344556677889900aabbccddeeff",
        ),
        vkAccessToken = null,
        workers = 30,
        obfs = RovsObfs.VIDEO,
        turnTransport = RovsTurnTransport.TCP_TLS,
        srtpMode = RovsSrtpMode.DTLS_SRTP,
        fingerprint = RovsFingerprint.EDGE,
        clientIds = "8202606",
        captchaMode = RovsCaptchaMode.WV,
        turnHost = "turn.example.test",
        turnPort = 8443,
        customTurnIps = "1.2.3.4",
        domainRouting = DomainRouting(
            enabled = true,
            whitelist = true,
            excludeRuZones = false,
            templateDomains = false,
            directDomains = "ya.ru",
            domainFiles = listOf("/data/domains.txt"),
        ),
        ipRouting = IpRouting(enabled = true, whitelist = false, directIps = "10.0.0.1"),
        vkHashMode = RovsVkHashMode.MANUAL,
        vkAuthMode = RovsVkAuthMode.LEGACY,
        generationId = 77L,
        sessionSalt = "salt",
    )

    @Test
    fun roundTripsFullConfigAndEncryptsSecrets() {
        val config = fullConfig()
        val json = store.encode(config)
        assertFalse("Пароль не должен храниться открыто", json.contains("s3cret"))
        assertFalse("Хеши не должны храниться открыто", json.contains("a1b2c3d4e5f60718293a4b5c6d7e8f90"))
        assertTrue(json.contains("\"secrets\""))
        assertEquals(config, store.decode(json))
    }

    @Test
    fun roundTripsWorkspaceConfigWithoutHashes() {
        val config = RovsConfig(
            host = "203.0.113.7",
            peerPort = 46000,
            password = "workspace-password",
            provider = RovsProvider.VK_WORKSPACE,
            hashes = emptyList(),
            vkAccessToken = "vk-token-value",
            workers = 20,
        )
        val json = store.encode(config)
        assertFalse(json.contains("workspace-password"))
        assertFalse(json.contains("vk-token-value"))
        assertEquals(config, store.decode(json))
    }

    @Test
    fun rejectsCorruptJsonAndTamperedSecrets() {
        val json = store.encode(fullConfig())
        val tampered = json.replace("\"secrets\":\"", "\"secrets\":\"AAAA")
        val error = runCatching { store.decode(tampered) }.exceptionOrNull()
        assertTrue(error is RovsProfileException)
        assertEquals("Профиль RoVS повреждён", error?.message)

        val badVersion = runCatching {
            store.decode(json.replace("\"v\":1", "\"v\":99"))
        }.exceptionOrNull()
        assertTrue(badVersion is RovsProfileException)

        val garbage = runCatching { store.decode("not json") }.exceptionOrNull()
        assertTrue(garbage is RovsProfileException)
        assertEquals("Профиль RoVS повреждён", garbage?.message)
    }

    @Test
    fun acceptsRawLinkForBackwardCompatibility() {
        val link = "rovs://connect?v=2&host=203.0.113.7&peer=46000&password=s3cret&provider=vk_workspace&workers=30"
        val config = store.decode(link)
        assertEquals("203.0.113.7", config.host)
        assertEquals(46000, config.peerPort)
        assertEquals("s3cret", config.password)
        assertEquals(RovsProvider.VK_WORKSPACE, config.provider)
        assertEquals(30, config.workers)
        assertTrue(config.hashes.isEmpty())
        assertNull(config.vkAccessToken)
    }

    @Test
    fun acceptsUiProfileConfigJsonForManualRovsProfiles() {
        val uiJson = """{"host":"203.0.113.7","port":"46000","note":"","secret":"manual-pass"}"""
        val config = store.decode(uiJson)
        assertEquals("203.0.113.7", config.host)
        assertEquals(46000, config.peerPort)
        assertEquals("manual-pass", config.password)
        assertEquals(RovsProvider.VK_WORKSPACE, config.provider)
        assertTrue(config.hashes.isEmpty())

        val noPort = store.decode("""{"host":"203.0.113.8","port":"","secret":"pw"}""")
        assertEquals(46000, noPort.peerPort)
    }

    @Test
    fun encodedJsonExposesPortForUiProfileDetails() {
        val json = store.encode(fullConfig())
        val root = org.json.JSONObject(json)
        assertEquals("46000", root.getString("port"))
        assertEquals(46000, root.getInt("peerPort"))
    }

    @Test
    fun normalizesLinkIntoEncryptedJson() {
        val link = "rovs://s3cret@203.0.113.7:46000"
        val stored = store.normalizeForStorage(link)
        assertTrue(stored.startsWith("{"))
        assertFalse(stored.contains("s3cret@"))
        val decoded = store.decode(stored)
        assertEquals("s3cret", decoded.password)
        assertEquals(RovsProvider.VK_CALLS, decoded.provider)

        val bad = runCatching { store.normalizeForStorage("something else") }.exceptionOrNull()
        assertTrue(bad is RovsProfileException)
        assertEquals("Неподдерживаемая ссылка RoVS", bad?.message)
    }
}
