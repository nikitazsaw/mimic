package app.mimic.vpn.core.csqtt

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsqttCoreConfigTest {

    private fun config(
        version: String = "2.5.3",
        password: String = "s3cret",
    ): CsqttConfig = CsqttConfig(
        name = "CSQTT",
        server = "vpn.example.com",
        serverPort = 46000,
        password = password,
        hashes = listOf("a1b2c3d4e5f60718"),
        version = version,
        workers = 10,
    )

    @Test
    fun variantForMapsKnownVersionsAndFallsBackToLegacy() {
        assertEquals("compat", CsqttCoreConfig.variantFor("2.1.9"))
        assertEquals("csqttr", CsqttCoreConfig.variantFor("2.5.3"))
        assertEquals("csqtt26", CsqttCoreConfig.variantFor("2.6.0"))
        assertEquals("legacy", CsqttCoreConfig.variantFor("2.5.0"))
        assertEquals("legacy", CsqttCoreConfig.variantFor(""))
        assertEquals("legacy", CsqttCoreConfig.variantFor("9.9.9"))
    }

    @Test
    fun buildContainsGenerationSaltAndBridgeEndpoints() {
        val json = CsqttCoreConfig.build(
            config = config(),
            socksPort = 1080,
            udpPort = 5555,
            socksUser = "user",
            socksPassword = "pass",
        )
        assertTrue(json.getLong("generation") > 0)
        val salt = json.getString("salt")
        assertTrue(salt.isNotEmpty())
        assertTrue(salt.none { it == '-' })
        assertEquals("csqttr", json.getString("protocol_variant"))
        assertEquals("csqtt", json.getString("backend"))
        assertEquals("csqtt", json.getString("type"))
        assertEquals("vpn.example.com:46000", json.getString("peer"))
        assertEquals("127.0.0.1:5555", json.getString("listen"))
        assertEquals("127.0.0.1:1080", json.getString("socks"))
        assertEquals("user", json.getString("socks_user"))
        assertEquals("pass", json.getString("socks_pass"))
        assertEquals("s3cret", json.getString("password"))
        assertEquals(10, json.getInt("workers"))
        assertEquals("vpn.example.com", json.getString("server"))
        assertEquals(46000, json.getInt("server_port"))
    }

    @Test
    fun eachBuildCreatesNewGenerationAndSalt() {
        val first = CsqttCoreConfig.build(config(), 1080, 5555, "u", "p")
        val second = CsqttCoreConfig.build(config(), 1080, 5555, "u", "p")
        assertTrue(second.getLong("generation") > first.getLong("generation"))
        assertNotEquals(first.getString("salt"), second.getString("salt"))
    }

    @Test
    fun protocolVariantFollowsProfileVersion() {
        assertEquals("compat", CsqttCoreConfig.build(config(version = "2.1.9"), 1080, 5555, "u", "p").getString("protocol_variant"))
        assertEquals("csqtt26", CsqttCoreConfig.build(config(version = "2.6.0"), 1080, 5555, "u", "p").getString("protocol_variant"))
        assertEquals("legacy", CsqttCoreConfig.build(config(version = "2.5.0"), 1080, 5555, "u", "p").getString("protocol_variant"))
    }

    @Test
    fun invalidPasswordThrows() {
        for (password in listOf("", "bad|pass", "line\nbreak", "carriage\rreturn")) {
            val error = runCatching {
                CsqttCoreConfig.build(config(password = password), 1080, 5555, "u", "p")
            }.exceptionOrNull()
            assertTrue("password=$password error=$error", error is IllegalStateException)
            assertEquals("Проверьте пароль профиля CSQTT", error?.message)
        }
    }

    @Test
    fun fromJsonKeepsWorkersForCoreConfig() {
        val parsed = CsqttConfig.fromJson(
            JSONObject()
                .put("type", "csqtt")
                .put("server", "vpn.example.com")
                .put("server_port", 46000)
                .put("password", "s3cret")
                .put("csqtt_version", "2.5.3")
                .put("workers", 40),
        )
        assertTrue(parsed != null)
        assertEquals(40, parsed!!.workers)
        val built = CsqttCoreConfig.build(parsed, 1080, 5555, "u", "p")
        assertEquals(40, built.optInt("workers"))
        val clamped = CsqttConfig.fromJson(
            JSONObject()
                .put("type", "csqtt")
                .put("server", "vpn.example.com")
                .put("password", "s3cret")
                .put("workers", 500),
        )
        assertEquals(100, clamped!!.workers)
    }

    @Test
    fun invalidServerThrows() {
        val error = runCatching {
            CsqttCoreConfig.build(config().copy(server = " "), 1080, 5555, "u", "p")
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals("Проверьте адрес и порт сервера CSQTT", error?.message)
    }
}
