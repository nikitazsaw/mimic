package app.mimic.vpn.ui.data

import app.mimic.vpn.core.csqtt.CsqttConfig
import app.mimic.vpn.core.csqtt.CsqttLink
import app.mimic.vpn.core.jorey.JoreyConfig
import app.mimic.vpn.core.jorey.JoreyConfigCodec
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.mrtt.MrttConfig
import app.mimic.vpn.core.mrtt.MrttLink
import app.mimic.vpn.core.qwdtt.QwdttConfig
import app.mimic.vpn.core.soar.SoarConfig
import app.mimic.vpn.core.wdtt.WdttConfig
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class VpnFormMapperTest {

    private val qwdttOpenLink =
        "qwdtt://config?peer=203.0.113.7:56000&pass=s3cret&name=Home&workers=18" +
            "&raw_port=56003&wg_port=56001&local_port=9000&mode=raw&obfs=video" +
            "&captcha=wv&device=dev-1&hashes=abcdef0123456789,1122334455667788"

    private val wdttConnectLink =
        "wdtt://connect?v=1&host=fi.example&dtls=56000&wg=56001&local=9000&password=pw" +
            "&hashes=abc123def4567890,1122334455667788&name=Home&workers=36" +
            "&turn_sni=sni.example&rt_masque=1&rt_masque_server_bootstrap=1&tcp_only=1" +
            "&fingerprint=chrome&client_ids=1,2"

    private val mrttV2Link =
        "mrtt://ohRbUjauzrWUxuI6PmMJafkouPQ7p-k_hO6xEYfcyKyQQPkqn477ZXL8Q0FAlrKWNWWOKcNVGaJWGdP0x1hoOyKaOW8Uq2CRotbE8wOIeLY8o8Y_UNtQfpSXFAm2yYGm4LJdwKf4QKIhRG4RFJli65YLXZxT6ThxTiGb"

    private val mrttV3Link =
        "mrtt://cN7iOgTerfFNRURxOjcI_3ot70fju3z3MWVriRAsbyBAHw_QyqdCguEPRurlAk8FrQYUUFfoWXHE6shJDXVGN9iIQeG58FxDUlB6wG35ghm_k9OEV4zoefOll5iFN-IgGc6oBZSpC2BYEihyNrjnDr_5xY4FMGi9aPiLw9vLMgyLn7lof6J_bDdyZtF1qeTKEXi1JfUSQh2SU28n7edGXetfTHbbsAJaIu5vlIxcDG16IQxReCTP6ugUDByvfJcuHlojrMQIGScFsG8GYyUXcNOaEnY1vSDwlWlTZRjARRRAhG9EEPSr3KBUewujU7eNb1CiAh0_j04qJKrqENyn54tYL4IC2Ds4iJ3o_iLjF6epHnS183a4UojxS-Pr8vq__IERyBP02W9z886cjrtdj7bcZjJclsRo-gmEBzNZk490ckmTSAH0MX-8F2dWKTPCKFA1gx0yaeYJdEUthPeepziNcHYdcOP8ovK5g4PPjErrZAX9cUutYTB3fAqPpQ6eu4rbyyPpE18yFTt2RiAyiABG_fa7lO0k1ERuWdeBFd_D4TGjaipR1Q_LkHYPYbAM5YQGWSF56A"

    private val soarKey = Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })

    private fun soarLink(
        domain: String = "soar.example.com",
        pubkey: String = soarKey,
        resolvers: List<String> = listOf("8.8.8.8:53", "1.1.1.1:53"),
        name: String = "Soar",
    ): String {
        val profile = JSONObject()
            .put("name", name)
            .put(
                "server",
                JSONObject()
                    .put("domain", domain)
                    .put("public_key", pubkey),
            )
            .put("resolvers", JSONArray().apply { resolvers.forEach { put(it) } })
        val body = JSONObject()
            .put("schema", "whitedns.profile")
            .put("import_type", "soar")
            .put("profile", profile)
        return "soar://" + Base64.getEncoder().withoutPadding()
            .encodeToString(body.toString().toByteArray(Charsets.UTF_8))
    }

    private fun joreyLink(): String = JoreyConfigCodec.toLink(
        JoreyConfig(
            version = 1,
            wss = "203.0.113.5:8443",
            https = "203.0.113.5:443",
            tlsName = "jorey.example.com",
            caPem = "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----",
            seed = "seed-value",
            clientId = "0123456789abcdef0123456789abcdef",
            psk = "a".repeat(64),
        ),
    )

    @Test
    fun seedsQwdttFormFromOpenLink() {
        val seed = VpnFormMapper.fromLink(qwdttOpenLink, Protocol.QWDTT)
        assertNotNull(seed)
        seed!!
        assertEquals("203.0.113.7", seed.host)
        assertEquals("56000", seed.port)
        assertEquals("s3cret", seed.secret)
        assertEquals("56003", seed.vpn.rawPort)
        assertEquals("56001", seed.vpn.wgPort)
        assertEquals("9000", seed.vpn.localPort)
        assertEquals(18, seed.vpn.workers)
        assertEquals(VpnTurnSource.TEAMS, seed.vpn.turnSource)
        assertTrue(seed.vpn.turnTcp)
    }

    @Test
    fun seedsQwdttFormFromLegacyLink() {
        val seed = VpnFormMapper.fromLink(
            "wdtt://203.0.113.7:56000:56001:9000:p%40ss#Old",
            Protocol.QWDTT,
        )
        assertNotNull(seed)
        seed!!
        assertEquals("203.0.113.7", seed.host)
        assertEquals("56000", seed.port)
        assertEquals("p@ss", seed.secret)
        assertEquals("56001", seed.vpn.wgPort)
        assertEquals("9000", seed.vpn.localPort)
        assertTrue(seed.vpn.turnTcp)
    }

    @Test
    fun seedsWdttFormFromConnectLink() {
        val seed = VpnFormMapper.fromLink(wdttConnectLink, Protocol.WDTT)
        assertNotNull(seed)
        seed!!
        assertEquals("fi.example", seed.host)
        assertEquals("56000", seed.port)
        assertEquals("pw", seed.secret)
        assertEquals("56001", seed.vpn.wgPort)
        assertEquals("9000", seed.vpn.localPort)
        assertEquals(36, seed.vpn.workers)
        assertEquals("sni.example", seed.vpn.turnSni)
        assertTrue(seed.vpn.turnTcp)
        assertTrue(seed.vpn.rtMasque)
        assertTrue(seed.vpn.rtMasqueBootstrap)
    }

    @Test
    fun seedsWdttFormFromCompactLink() {
        val seed = VpnFormMapper.fromLink(
            "wdtt://1.2.3.4:56000:0:0:p%40ss:hashhashhash12345#Profile",
            Protocol.WDTT,
        )
        assertNotNull(seed)
        seed!!
        assertEquals("1.2.3.4", seed.host)
        assertEquals("56000", seed.port)
        assertEquals("p@ss", seed.secret)
        assertEquals("56001", seed.vpn.wgPort)
        assertEquals("9000", seed.vpn.localPort)
        assertFalse(seed.vpn.turnTcp)
    }

    @Test
    fun seedsCsqttFormFromOpenAndEncryptedLinks() {
        val open = "csqtt://connect?v=2&host=vpn.example.com&peer=46000&password=s3cret" +
            "&hashes=abcdef0123456789&name=CS&csqtt_version=2.6.0"
        val openSeed = VpnFormMapper.fromLink(open, Protocol.CSQTT)
        assertNotNull(openSeed)
        openSeed!!
        assertEquals("vpn.example.com", openSeed.host)
        assertEquals("46000", openSeed.port)
        assertEquals("s3cret", openSeed.secret)
        assertEquals(10, openSeed.vpn.workers)
        assertFalse(openSeed.vpn.turnTcp)

        val encrypted = CsqttLink.formatLink(
            server = "vpn.example.com",
            serverPort = 46000,
            password = "pw",
            hashes = listOf("abcdef0123456789"),
            vkAccessToken = "tok123",
            name = "CS",
            version = "2.6.0",
        )
        assertNotNull(encrypted)
        val seed = VpnFormMapper.fromLink(encrypted!!, Protocol.CSQTT)
        assertNotNull(seed)
        assertEquals("vpn.example.com", seed!!.host)
        assertEquals("46000", seed.port)
        assertEquals("pw", seed.secret)
    }

    @Test
    fun seedsSoarFormFromLink() {
        val seed = VpnFormMapper.fromLink(soarLink(), Protocol.SOAR)
        assertNotNull(seed)
        seed!!
        assertEquals("soar.example.com", seed.host)
        assertEquals("", seed.port)
        assertEquals("", seed.secret)
        assertEquals(soarKey, seed.vpn.pubkey)
        assertEquals("8.8.8.8:53,1.1.1.1:53", seed.vpn.resolvers)
    }

    @Test
    fun seedsMrttFormFromLink() {
        val seed = VpnFormMapper.fromLink(mrttV2Link, Protocol.MRTT)
        assertNotNull(seed)
        seed!!
        assertEquals("mrtt.example.com", seed.host)
        assertEquals("46000", seed.port)
        assertEquals("hunter2-pass", seed.secret)
        assertEquals(VpnTurnSource.VK, seed.vpn.turnSource)
        assertEquals(9, seed.vpn.workers)
        assertFalse(seed.vpn.turnTcp)

        val v3Seed = VpnFormMapper.fromLink(mrttV3Link, Protocol.MRTT)
        val fields = MrttLink.importLink(mrttV3Link)
        assertNotNull(v3Seed)
        assertNotNull(fields)
        assertEquals(fields!!.server, v3Seed!!.host)
        assertEquals(fields.serverPort.toString(), v3Seed.port)
        assertEquals(fields.password, v3Seed.secret)
    }

    @Test
    fun seedsJoreyFormFromLink() {
        val seed = VpnFormMapper.fromLink(joreyLink(), Protocol.JOREY)
        assertNotNull(seed)
        assertEquals("203.0.113.5", seed!!.host)
        assertEquals("8443", seed.port)

        val json = JSONObject().put("wss", "198.51.100.9:9443").toString()
        val fromJson = VpnFormMapper.fromStoredConfig(json, Protocol.JOREY)
        assertNotNull(fromJson)
        assertEquals("198.51.100.9", fromJson!!.host)
        assertEquals("9443", fromJson.port)
    }

    @Test
    fun buildQwdttConfigPreservesHiddenFields() {
        val seed = VpnFormMapper.fromLink(qwdttOpenLink, Protocol.QWDTT)!!
        val built = VpnFormMapper.buildConfig(
            protocol = Protocol.QWDTT,
            name = "Home 2",
            host = seed.host,
            port = seed.port,
            secret = seed.secret,
            vpn = seed.vpn.copy(workers = 27),
            existingConfig = qwdttOpenLink,
        )
        val config = QwdttConfig.fromJson(built)
        assertNotNull(config)
        config!!
        assertEquals("Home 2", config.name)
        assertEquals("203.0.113.7", config.server)
        assertEquals(56000, config.serverPort)
        assertEquals("s3cret", config.password)
        assertEquals("raw", config.mode)
        assertEquals("video", config.obfuscation)
        assertEquals("wv", config.captchaMode)
        assertEquals("dev-1", config.deviceId)
        assertEquals(listOf("abcdef0123456789", "1122334455667788"), config.hashes)
        assertEquals(27, config.workers)
        assertTrue(config.turnTcp)
        assertEquals("203.0.113.7", built.optString("host"))
        assertEquals("56000", built.optString("port"))
        assertEquals("s3cret", built.optString("secret"))
    }

    @Test
    fun buildWdttConfigPreservesHiddenFieldsAndWritesCoreKeys() {
        val seed = VpnFormMapper.fromLink(wdttConnectLink, Protocol.WDTT)!!
        val built = VpnFormMapper.buildConfig(
            protocol = Protocol.WDTT,
            name = "Home",
            host = seed.host,
            port = seed.port,
            secret = seed.secret,
            vpn = seed.vpn.copy(workers = 18, rtMasque = false, rtMasqueBootstrap = false, turnTcp = true),
            existingConfig = wdttConnectLink,
        )
        val config = WdttConfig.fromJson(built)
        assertNotNull(config)
        config!!
        assertEquals("fi.example", config.server)
        assertEquals(56000, config.serverPort)
        assertEquals("pw", config.password)
        assertEquals(listOf("abc123def4567890", "1122334455667788"), config.hashes)
        assertEquals("chrome", config.fingerprint)
        assertEquals("1,2", config.clientIds)
        assertEquals("sni.example", config.turnSni)
        assertEquals(18, config.workers)
        assertTrue(config.tcpOnly)
        assertFalse(config.rtMasque)
        assertFalse(config.rtMasqueServerBootstrap)
        assertFalse(built.optBoolean("rt_masque_server_bootstrap"))
    }

    @Test
    fun buildCsqttConfigPreservesTokenAndVersion() {
        val encrypted = CsqttLink.formatLink(
            server = "vpn.example.com",
            serverPort = 46000,
            password = "pw",
            hashes = listOf("abcdef0123456789"),
            vkAccessToken = "tok123",
            name = "CS",
            version = "2.6.0",
        )!!
        val seed = VpnFormMapper.fromLink(encrypted, Protocol.CSQTT)!!
        val built = VpnFormMapper.buildConfig(
            protocol = Protocol.CSQTT,
            name = "CS",
            host = seed.host,
            port = seed.port,
            secret = seed.secret,
            vpn = seed.vpn.copy(turnTcp = true),
            existingConfig = encrypted,
        )
        val config = CsqttConfig.fromJson(built)
        assertNotNull(config)
        config!!
        assertEquals("vpn.example.com", config.server)
        assertEquals(46000, config.serverPort)
        assertEquals("pw", config.password)
        assertEquals("tok123", config.vkAccessToken)
        assertEquals("2.6.0", config.version)
        assertEquals(listOf("abcdef0123456789"), config.hashes)
        assertEquals("tcp", config.turnTransport)
    }

    @Test
    fun buildMrttConfigPreservesBindingAndServerAccess() {
        val fields = MrttLink.importLink(mrttV3Link)!!
        val seed = VpnFormMapper.fromLink(mrttV3Link, Protocol.MRTT)!!
        val built = VpnFormMapper.buildConfig(
            protocol = Protocol.MRTT,
            name = "V3 MRTT",
            host = seed.host,
            port = seed.port,
            secret = seed.secret,
            vpn = seed.vpn.copy(workers = 12, turnTcp = true),
            existingConfig = mrttV3Link,
        )
        val config = MrttConfig.fromJson(built)
        assertNotNull(config)
        config!!
        assertEquals("V3 MRTT", config.name)
        assertEquals(fields.server, config.server)
        assertEquals(fields.serverPort, config.serverPort)
        assertEquals(fields.password, config.password)
        assertEquals(fields.binding, config.binding)
        assertEquals(fields.serverAccess, config.serverAccess)
        assertEquals(fields.useServer, config.useServer)
        assertEquals(fields.clientPort, config.clientPort)
        assertEquals(fields.diagKey, config.diagKey)
        assertEquals(fields.provider, config.provider)
        assertEquals(12, config.workers)
        assertEquals("tcp", config.turnTransport)
    }

    @Test
    fun buildSoarConfigPreservesDomainKeyAndResolvers() {
        val link = soarLink()
        val seed = VpnFormMapper.fromLink(link, Protocol.SOAR)!!
        val built = VpnFormMapper.buildConfig(
            protocol = Protocol.SOAR,
            name = "Soar",
            host = seed.host,
            port = "",
            secret = "",
            vpn = seed.vpn,
            existingConfig = link,
        )
        val config = SoarConfig.fromJson(built)
        assertNotNull(config)
        config!!
        assertEquals("Soar", config.name)
        assertEquals("soar.example.com", config.domain)
        assertEquals(soarKey, config.publicKey)
        assertEquals(listOf("8.8.8.8:53", "1.1.1.1:53"), config.resolvers)
        assertNull(config.validationError())
        assertEquals("soar.example.com", built.optString("host"))
    }

    @Test
    fun buildQwdttConfigKeepsExplicitlyDisabledTurnTcp() {
        val built = VpnFormMapper.buildConfig(
            protocol = Protocol.QWDTT,
            name = "Home",
            host = "vpn.example.com",
            port = "56000",
            secret = "pw",
            vpn = VpnFormState(),
        )
        val config = QwdttConfig.fromJson(built)
        assertNotNull(config)
        config!!
        assertNull(config.validationError())
        assertFalse(config.turnTcp)
        assertFalse(built.optBoolean("turn_tcp", true))
    }

    @Test
    fun seedsFormFromLegacyPlainConfigJson() {
        val json = ProfileConfig.encode("vpn.example.com", "443", "с паролем", "secret")
        val seed = VpnFormMapper.fromStoredConfig(json, Protocol.WDTT)
        assertNotNull(seed)
        seed!!
        assertEquals("vpn.example.com", seed.host)
        assertEquals("443", seed.port)
        assertEquals("secret", seed.secret)
    }

    @Test
    fun storedConfigRoundtripRestoresFormFields() {
        val seed = VpnFormMapper.fromLink(wdttConnectLink, Protocol.WDTT)!!
        val built = VpnFormMapper.buildConfig(
            protocol = Protocol.WDTT,
            name = "Home",
            host = seed.host,
            port = seed.port,
            secret = seed.secret,
            vpn = seed.vpn.copy(workers = 27),
            existingConfig = wdttConnectLink,
        ).toString()
        val restored = VpnFormMapper.fromStoredConfig(built, Protocol.WDTT)
        assertNotNull(restored)
        restored!!
        assertEquals(seed.host, restored.host)
        assertEquals(seed.port, restored.port)
        assertEquals(seed.secret, restored.secret)
        assertEquals(27, restored.vpn.workers)
        assertEquals("sni.example", restored.vpn.turnSni)
        assertTrue(restored.vpn.turnTcp)
        assertTrue(restored.vpn.rtMasque)
        assertTrue(restored.vpn.rtMasqueBootstrap)
    }
}
