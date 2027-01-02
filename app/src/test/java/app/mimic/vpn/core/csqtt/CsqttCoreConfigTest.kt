package app.mimic.vpn.core.csqtt

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    private fun profile(
        vararg extra: Pair<String, Any>,
        hashes: List<String> = listOf("a1b2c3d4e5f60718"),
    ): JSONObject = JSONObject()
        .put("type", "csqtt")
        .put("server", "vpn.example.com")
        .put("server_port", 46000)
        .put("password", "s3cret")
        .put("hashes", JSONArray().apply { hashes.forEach { put(it) } })
        .apply { for ((key, value) in extra) put(key, value) }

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
        assertEquals("auto", json.getString("srtp_mode"))
        assertFalse(json.has("native_srtp"))
        assertEquals("8202606,6287487", json.getString("client_ids"))
        assertEquals("auto", json.getString("captcha_mode"))
        assertEquals("manual", json.getString("hash_source"))
        assertEquals("vkcalls", json.getString("vk_anon_path"))
        assertEquals("unknown", json.getString("device_id"))
        assertEquals("firefox", json.getString("fingerprint"))
        assertEquals("unified", json.getString("obfs"))
        assertEquals("a1b2c3d4e5f60718", json.getJSONArray("hashes").getString(0))
        assertFalse(json.has("turn_account"))
        assertTrue(json.has("vk_access_token"))
        assertEquals(false, json.getBoolean("turn_tcp"))
        assertEquals(56002, json.getInt("direct_port"))
        assertEquals("", json.getString("diag_key"))
        assertEquals("", json.getString("custom_turn_ips"))
        assertFalse(json.has("mode"))
        assertFalse(json.has("raw_port"))
        assertFalse(json.has("go_dns"))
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
    fun profileFieldsTurnTcpDirectPortDiagKeyCustomTurnIpsAndDeviceIdReachCore() {
        val diagKey = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(32) { (it + 3).toByte() })
        val parsed = CsqttConfig.fromJson(
            profile(
                "turn_tcp" to true,
                "direct_port" to 46002,
                "diag_key" to diagKey,
                "custom_turn_ips" to " 1.2.3.4, 5.6.7.8 ",
                "device_id" to "profile-device",
            ),
        )
        assertNotNull(parsed)
        parsed!!
        assertTrue(parsed.turnTcp)
        assertEquals(46002, parsed.directPort)
        assertEquals(diagKey, parsed.diagKey)
        assertEquals(" 1.2.3.4, 5.6.7.8 ", parsed.customTurnIps)
        assertEquals("profile-device", parsed.deviceId)
        assertNull(parsed.validationError())
        val built = CsqttCoreConfig.build(
            parsed,
            1080,
            5555,
            "u",
            "p",
            deviceId = "installation-device",
        )
        assertEquals(true, built.getBoolean("turn_tcp"))
        assertEquals(46002, built.getInt("direct_port"))
        assertEquals(diagKey, built.getString("diag_key"))
        assertEquals(" 1.2.3.4, 5.6.7.8 ", built.getString("custom_turn_ips"))
        assertEquals("profile-device", built.getString("device_id"))
    }

    @Test
    fun teamsProfileStillEmitsDirectPortDiagKeyAndTurnTcp() {
        val parsed = CsqttConfig.fromJson(
            profile(
                "teams" to true,
                "turn_tcp" to true,
                "direct_port" to 46003,
                "custom_turn_ips" to "9.9.9.9",
            ),
        )!!
        val built = CsqttCoreConfig.build(parsed, 1080, 5555, "u", "p")
        assertEquals("teams", built.getJSONObject("turn_account").getString("provider"))
        assertEquals(true, built.getBoolean("turn_tcp"))
        assertEquals(46003, built.getInt("direct_port"))
        assertEquals("9.9.9.9", built.getString("custom_turn_ips"))
        assertEquals("vkcalls", built.getString("vk_anon_path"))
    }

    @Test
    fun rejectsInvalidDiagKeyAndDirectPort() {
        val base = config()
        assertEquals("Проверьте данные профиля CSQTT", base.copy(diagKey = "bad-key!").validationError())
        assertEquals(
            "Проверьте данные профиля CSQTT",
            base.copy(diagKey = java.util.Base64.getEncoder().encodeToString(ByteArray(16))).validationError(),
        )
        assertEquals("Проверьте данные профиля CSQTT", base.copy(directPort = 0).validationError())
        assertEquals("Проверьте данные профиля CSQTT", base.copy(directPort = 70000).validationError())
        val validKey = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32))
        assertNull(base.copy(diagKey = validKey, directPort = 46002).validationError())
        assertEquals(
            "Проверьте данные профиля CSQTT",
            base.copy(deviceId = "bad|device").validationError(),
        )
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

    @Test
    fun defaultsToTeamsTurnWhenSourceNotSpecified() {
        val parsed = CsqttConfig.fromJson(profile(hashes = emptyList()))
        assertNotNull(parsed)
        assertTrue(parsed!!.teams)
        assertNull(parsed.validationError())
        val built = CsqttCoreConfig.build(parsed, 1080, 5555, "u", "p", deviceId = "device-1")
        assertEquals("rawlinevkteamsguest", built.getJSONArray("hashes").getString(0))
        assertEquals(1, built.getJSONArray("hashes").length())
        assertEquals("manual", built.getString("hash_source"))
        assertEquals("vkcalls", built.getString("vk_anon_path"))
        assertEquals("teams", built.getJSONObject("turn_account").getString("provider"))
        assertEquals("device-1", built.getString("device_id"))
        assertFalse(built.has("vk_access_token"))
    }

    @Test
    fun linkWithoutHashesBuildsTeamsProfile() {
        val fields = CsqttLink.importLink(
            "csqtt://connect?v=2&host=vpn.example.com&peer=46000&password=s3cret",
        )
        assertNotNull(fields)
        val parsed = CsqttConfig.fromJson(fields!!.toJsonObject())
        assertNotNull(parsed)
        assertTrue(parsed!!.teams)
        assertTrue(parsed.hashes.isEmpty())
        assertNull(parsed.validationError())
        val built = CsqttCoreConfig.build(parsed, 1080, 5555, "u", "p")
        assertEquals("rawlinevkteamsguest", built.getJSONArray("hashes").getString(0))
        assertEquals("teams", built.getJSONObject("turn_account").getString("provider"))
    }

    @Test
    fun linkWithTokenAndHashesStillDefaultsToTeams() {
        val fields = CsqttLink.importLink(
            "csqtt://connect?v=2&host=vpn.example.com&peer=46000&password=s3cret" +
                "&hashes=abcdef0123456789&token=tok123",
        )
        assertNotNull(fields)
        val parsed = CsqttConfig.fromJson(fields!!.toJsonObject())
        assertNotNull(parsed)
        assertTrue(parsed!!.teams)
        val built = CsqttCoreConfig.build(parsed, 1080, 5555, "u", "p")
        assertEquals("rawlinevkteamsguest", built.getJSONArray("hashes").getString(0))
        assertEquals("manual", built.getString("hash_source"))
        assertEquals("vkcalls", built.getString("vk_anon_path"))
        assertFalse(built.has("vk_access_token"))
    }

    @Test
    fun explicitTeamsFalseUsesManualHashesAndToken() {
        val parsed = CsqttConfig.fromJson(
            profile(
                "teams" to false,
                "turn_source" to "vk",
                "vk_access_token" to "tok123",
                "hash_source" to "auto_js",
                "vk_anon_path" to "auto_js",
            ),
        )
        assertNotNull(parsed)
        assertFalse(parsed!!.teams)
        assertNull(parsed.validationError())
        val built = CsqttCoreConfig.build(parsed, 1080, 5555, "u", "p")
        assertEquals("a1b2c3d4e5f60718", built.getJSONArray("hashes").getString(0))
        assertEquals("auto_js", built.getString("hash_source"))
        assertEquals("auto_js", built.getString("vk_anon_path"))
        assertEquals("tok123", built.getString("vk_access_token"))
        assertFalse(built.has("turn_account"))
    }

    @Test
    fun teamsSourceFollowsExplicitFields() {
        assertEquals(false, CsqttConfig.fromJson(profile("turn_source" to "vk"))!!.teams)
        assertEquals(false, CsqttConfig.fromJson(profile("turn_source" to "max"))!!.teams)
        assertEquals(true, CsqttConfig.fromJson(profile("turn_source" to "teams"))!!.teams)
        assertEquals(true, CsqttConfig.fromJson(profile("vk_auth" to "teams"))!!.teams)
        assertEquals(true, CsqttConfig.fromJson(profile("vk_auth" to "anonymous"))!!.teams)
        assertEquals(true, CsqttConfig.fromJson(profile("teams" to true, "turn_source" to "vk"))!!.teams)
        assertEquals(false, CsqttConfig.fromJson(profile("teams" to false, "turn_source" to "teams"))!!.teams)
    }

    @Test
    fun teamsFalseWithoutHashesFailsValidation() {
        val parsed = CsqttConfig.fromJson(profile("teams" to false, "turn_source" to "vk", hashes = emptyList()))
        assertNotNull(parsed)
        assertFalse(parsed!!.teams)
        assertEquals("Добавьте хеши VK в профиль или выберите VK Teams", parsed.validationError())
        val error = runCatching {
            CsqttCoreConfig.build(parsed, 1080, 5555, "u", "p")
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
    }

    @Test
    fun tokenProfileRequiresTokenForAutoJs() {
        val parsed = CsqttConfig.fromJson(
            profile("teams" to false, "hash_source" to "auto_js", "vk_anon_path" to "auto_js", hashes = emptyList()),
        )
        assertNotNull(parsed)
        assertEquals("Проверьте VK-токен профиля CSQTT", parsed!!.validationError())
    }

    @Test
    fun normalizesLegacyTransportSrtpAndWorkers() {
        val parsed = CsqttConfig.fromJson(
            profile("turn_tcp" to true, "srtp_mode" to "wrap-srtp", "workers" to 18),
        )
        assertNotNull(parsed)
        parsed!!
        assertEquals("tcp_tls", parsed.turnTransport)
        assertEquals("wrap", parsed.srtpMode)
        assertEquals(10, parsed.workers)
        assertTrue(parsed.turnTcp)
        assertEquals(false, CsqttConfig.fromJson(profile())!!.turnTcp)
        assertEquals(5, CsqttConfig.normalizeWorkers(1))
        assertEquals(5, CsqttConfig.normalizeWorkers(9))
        assertEquals(90, CsqttConfig.normalizeWorkers(99))
        assertEquals(100, CsqttConfig.normalizeWorkers(126))
        assertEquals("dtls", CsqttConfig.fromJson(profile("srtp_mode" to "dtls-srtp"))!!.srtpMode)
        assertEquals("tcp_tls", CsqttConfig.fromJson(profile("turn_transport" to "tcp-tls"))!!.turnTransport)
    }

    @Test
    fun buildBracketsIpv6PeerAndKeepsClientFields() {
        val parsed = CsqttConfig.fromJson(
            profile("fingerprint" to "chrome", "client_ids" to "1,2", "captcha_mode" to "wv"),
        )
        assertNotNull(parsed)
        val built = CsqttCoreConfig.build(
            parsed!!.copy(server = "2001:db8::1", srtpMode = "dtls", obfuscation = "audio"),
            1080, 5555, "u", "p",
        )
        assertEquals("[2001:db8::1]:46000", built.getString("peer"))
        assertEquals("chrome", built.getString("fingerprint"))
        assertEquals("1,2", built.getString("client_ids"))
        assertEquals("wv", built.getString("captcha_mode"))
        assertEquals("dtls", built.getString("srtp_mode"))
        assertEquals("audio", built.getString("obfs"))
    }
}
