package app.mimic.vpn.core.qwdtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QwdttConfigTest {

    @Test
    fun validConfigPasses() {
        val config = QwdttConfig(
            server = "vpn.example.com",
            serverPort = 56000,
            password = "s3cret",
            hashes = listOf("a1b2c3d4e5f60718", "1122334455667788"),
            workers = 18,
        )
        assertNull(config.validationError())
    }

    @Test
    fun rejectsBadServer() {
        val config = QwdttConfig(server = "", password = "pw")
        assertEquals(QwdttErrorMessages.SERVER_REQUIRED, config.validationError())
    }

    @Test
    fun rejectsTooManyHashes() {
        val config = QwdttConfig(server = "vpn.example.com", password = "pw", hashes = List(7) { "h$it" })
        assertEquals(QwdttErrorMessages.PROFILE_CORRUPT, config.validationError())
    }

    @Test
    fun workersMustBeMultipleOfNine() {
        val config = QwdttConfig(server = "vpn.example.com", password = "pw", workers = 10)
        assertEquals(QwdttErrorMessages.PROFILE_CORRUPT, config.validationError())
    }

    @Test
    fun fromJsonParsesStoredProfile() {
        val json = org.json.JSONObject()
            .put("type", "qwdtt")
            .put("server", "vpn.example.com")
            .put("server_port", 56001)
            .put("password", "pw")
            .put("hashes", org.json.JSONArray().put("h1"))
            .put("mode", "wg")
            .put("workers", 9)
        val config = QwdttConfig.fromJson(json)
        assertNotNull(config)
        assertEquals("vpn.example.com", config!!.server)
        assertEquals(56001, config.serverPort)
        assertEquals(listOf("h1"), config.hashes)
        assertEquals(QwdttConfig.MODE_WG, config.mode)
    }
}
