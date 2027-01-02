package app.mimic.vpn.core.qwdtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun defaultsToTeamsTurnWhenSourceNotSpecified() {
        val config = QwdttConfig.fromJson(
            org.json.JSONObject().put("type", "qwdtt").put("server", "vpn.example.com").put("password", "pw"),
        )
        assertNotNull(config)
        assertEquals(true, config!!.teams)
        val explicitVk = QwdttConfig.fromJson(
            org.json.JSONObject().put("type", "qwdtt").put("server", "vpn.example.com").put("password", "pw")
                .put("teams", false).put("turn_source", "vk"),
        )
        assertEquals(false, explicitVk!!.teams)
    }

    @Test
    fun normalizesWorkersTurnTransportAndReadsReferenceFields() {
        val diagKey = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(32) { 9 })
        val config = QwdttConfig.fromJson(
            org.json.JSONObject().put("type", "qwdtt").put("server", "vpn.example.com").put("password", "pw")
                .put("hashes", org.json.JSONArray().put("a1b2c3d4e5f60718").put("1122334455667788"))
                .put("workers", 200)
                .put("turn_transport", "udp")
                .put("go_dns", "system")
                .put("vk_anon_path", "legacy")
                .put("diag_key", diagKey)
                .put("custom_turn_ips", " 1.2.3.4,5.6.7.8 ")
                .put("legacy", true),
        )!!
        assertEquals(54, config.workers)
        assertEquals(false, config.turnTcp)
        assertEquals("system", config.goDns)
        assertEquals("legacy", config.vkAnonPath)
        assertEquals(diagKey, config.diagKey)
        assertEquals("1.2.3.4,5.6.7.8", config.customTurnIps)
        assertTrue(config.isLegacy)
        assertNull(config.validationError())

        val auto = QwdttConfig.fromJson(
            org.json.JSONObject().put("type", "qwdtt").put("server", "vpn.example.com").put("password", "pw")
                .put("hash_source", "auto").put("workers", 200),
        )!!
        assertEquals(162, auto.workers)
        val invalidTransport = QwdttConfig.fromJson(
            org.json.JSONObject().put("type", "qwdtt").put("server", "vpn.example.com").put("password", "pw")
                .put("turn_transport", "quic"),
        )
        assertNull(invalidTransport)
        val tcp = QwdttConfig.fromJson(
            org.json.JSONObject().put("type", "qwdtt").put("server", "vpn.example.com").put("password", "pw")
                .put("turn_transport", "tls"),
        )!!
        assertTrue(tcp.turnTcp)
    }

    @Test
    fun rejectsInvalidVkAnonPathAndDiagKey() {
        val base = QwdttConfig(server = "vpn.example.com", password = "pw")
        assertEquals(QwdttErrorMessages.PROFILE_CORRUPT, base.copy(vkAnonPath = "auto_js").validationError())
        assertEquals(QwdttErrorMessages.PROFILE_CORRUPT, base.copy(diagKey = "not-base64!").validationError())
        assertEquals(
            QwdttErrorMessages.PROFILE_CORRUPT,
            base.copy(diagKey = java.util.Base64.getEncoder().encodeToString(ByteArray(16))).validationError(),
        )
        val valid = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32))
        assertNull(base.copy(diagKey = valid).validationError())
        assertNull(base.copy(vkAnonPath = "legacy").validationError())
    }

    @Test
    fun normalizesRawtunModeAndDirectPort() {
        val config = QwdttConfig.fromJson(
            org.json.JSONObject().put("type", "qwdtt").put("server", "vpn.example.com").put("password", "pw")
                .put("mode", "rawtun").put("direct", 56009),
        )
        assertEquals(QwdttConfig.MODE_RAW, config!!.mode)
        assertEquals(56009, config.directPort)
    }
}
