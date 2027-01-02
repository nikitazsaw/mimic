package app.mimic.vpn.core.wdtt

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

class WdttLaunchConfigTest {

    private fun config(
        teams: Boolean = false,
        hashes: List<String> = listOf("h1hashvalue12345", "h2hashvalue12345"),
        workers: Int = 18,
    ): WdttConfig = WdttConfig(
        name = "WDTT",
        server = "wdtt.example.com",
        serverPort = 56000,
        password = "s3cret",
        hashes = hashes,
        workers = workers,
        teams = teams,
        socksPort = 1080,
        udpPort = 5555,
        socksUser = "user",
        socksPassword = "pass",
    )

    private fun List<String>.valueAfter(flag: String): String {
        val index = indexOf(flag)
        assertTrue("no $flag in $this", index >= 0)
        assertTrue("no value after $flag in $this", index + 1 < size)
        return this[index + 1]
    }

    @Test
    fun argvCarriesPeerSocksListenerWorkersAndMode() {
        val launch = WdttLaunchConfig.build(config(), deviceId = "device-1", deviceInfo = "info")
        assertEquals("wdtt.example.com:56000", launch.args.valueAfter("-peer"))
        assertTrue(launch.args.contains("-startup-config-stdin=true"))
        assertEquals("127.0.0.1:1080", launch.args.valueAfter("-socks-listen"))
        assertEquals("18", launch.args.valueAfter("-n"))
        assertEquals("socks5", launch.args.valueAfter("-mode"))
        assertEquals("127.0.0.1:5555", launch.args.valueAfter("-listen"))
        assertEquals("device-1", launch.args.valueAfter("-device-id"))
        assertEquals("info", launch.args.valueAfter("-device-info"))
    }

    @Test
    fun startJsonCarriesHashesPasswordAndSocksCredentials() {
        val launch = WdttLaunchConfig.build(config(), deviceId = "device-1", deviceInfo = "info")
        assertEquals("h1hashvalue12345,h2hashvalue12345", launch.start.getString("vk_hashes"))
        assertEquals("s3cret", launch.start.getString("connection_password"))
        assertEquals("user", launch.start.getString("socks_username"))
        assertEquals("pass", launch.start.getString("socks_password"))
        assertEquals("", launch.start.getString("custom_vk_client_id"))
        assertEquals("", launch.start.getString("custom_vk_client_secret"))
        assertEquals(listOf("h1hashvalue12345", "h2hashvalue12345"), launch.hashes)
    }

    @Test
    fun socksPortIsPreservedOnLaunchConfig() {
        val launch = WdttLaunchConfig.build(config(), deviceId = "d", deviceInfo = "i")
        assertEquals(1080, launch.socksPort)
        assertEquals("127.0.0.1:1080", launch.args.valueAfter("-socks-listen"))
    }

    @Test
    fun teamsProfileAddsVkTeamsFlag() {
        val teams = WdttLaunchConfig.build(config(teams = true), deviceId = "d", deviceInfo = "i")
        assertTrue(teams.args.contains("-vk-teams=true"))
        val plain = WdttLaunchConfig.build(config(teams = false), deviceId = "d", deviceInfo = "i")
        assertFalse(plain.args.contains("-vk-teams=true"))
    }

    @Test
    fun hashFallbackOnlyForMultipleHashes() {
        val multiple = WdttLaunchConfig.build(config(), deviceId = "d", deviceInfo = "i")
        assertTrue(multiple.args.contains("-hash-fallback=true"))
        val single = WdttLaunchConfig.build(
            config(hashes = listOf("onlyonehash12345")),
            deviceId = "d",
            deviceInfo = "i",
        )
        assertFalse(single.args.contains("-hash-fallback=true"))
        assertEquals("onlyonehash12345", single.start.getString("vk_hashes"))
    }

    @Test
    fun fromJsonReadsTeamsTurnSource() {
        val parsed = WdttConfig.fromJson(
            JSONObject()
                .put("type", "wdttplus")
                .put("server", "wdtt.example.com")
                .put("password", "s3cret")
                .put("turn_source", "teams")
                .put("tcp_only", true),
        )
        assertTrue(parsed != null)
        assertTrue(parsed!!.teams)
        assertTrue(parsed.tcpOnly)
        val launch = WdttLaunchConfig.build(parsed, deviceId = "d", deviceInfo = "i")
        assertTrue(launch.args.contains("-vk-teams=true"))
    }

    @Test
    fun defaultsToTeamsTurnAndSkipsHashes() {
        val parsed = WdttConfig.fromJson(
            JSONObject().put("type", "wdttplus").put("server", "wdtt.example.com").put("password", "s3cret"),
        )!!
        assertTrue(parsed.teams)
        assertNull(parsed.validationError())
        val launch = WdttLaunchConfig.build(parsed, deviceId = "", deviceInfo = "i")
        assertTrue(launch.args.contains("-vk-teams=true"))
        assertEquals("", launch.start.getString("vk_hashes"))
        assertTrue(launch.hashes.isEmpty())
        assertFalse(launch.args.contains("-hash-fallback=true"))
    }

    @Test
    fun explicitSourceOverridesTeamsDefault() {
        fun parse(vararg pairs: Pair<String, Any>) = WdttConfig.fromJson(
            JSONObject().put("type", "wdttplus").put("server", "wdtt.example.com").put("password", "s3cret")
                .apply { pairs.forEach { (key, value) -> put(key, value) } },
        )!!
        assertFalse(parse("teams" to false, "turn_source" to "vk").teams)
        assertTrue(parse("turn_source" to "teams").teams)
        assertTrue(parse("vk_auth" to "teams").teams)
        assertTrue(parse("teams" to true, "turn_source" to "vk").teams)
        assertFalse(parse("turn_source" to "max").teams)
    }

    @Test
    fun teamsProfileSendsNoHashesAndNoHashFallback() {
        val launch = WdttLaunchConfig.build(config(teams = true), deviceId = "d", deviceInfo = "i")
        assertTrue(launch.args.contains("-vk-teams=true"))
        assertEquals("", launch.start.getString("vk_hashes"))
        assertTrue(launch.hashes.isEmpty())
        assertFalse(launch.args.contains("-hash-fallback=true"))
    }

    @Test
    fun manualSourceWithoutHashesFailsValidation() {
        val manual = config(teams = false, hashes = emptyList())
        assertEquals(WdttErrorMessages.HASHES_REQUIRED, manual.validationError())
        val error = runCatching { WdttLaunchConfig.build(manual, deviceId = "d", deviceInfo = "i") }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(WdttErrorMessages.HASHES_REQUIRED, error?.message)
    }

    @Test
    fun workersRoundedToGroupsAndCappedByMaxWorkers() {
        val rounded = WdttLaunchConfig.build(config(workers = 20), deviceId = "d", deviceInfo = "i")
        assertEquals("18", rounded.args.valueAfter("-n"))
        val capped = WdttLaunchConfig.build(
            config(workers = 54).copy(maxWorkers = 9),
            deviceId = "d",
            deviceInfo = "i",
        )
        assertEquals("9", capped.args.valueAfter("-n"))
    }

    @Test
    fun deviceIdComesFromProfileOrFallbackUuid() {
        val parsed = WdttConfig.fromJson(
            JSONObject().put("type", "wdttplus").put("server", "wdtt.example.com").put("password", "s3cret")
                .put("device_id", "dev-42"),
        )!!
        assertEquals("dev-42", parsed.deviceId)
        val launch = WdttLaunchConfig.build(parsed, deviceId = "", deviceInfo = "i")
        assertEquals("dev-42", launch.args.valueAfter("-device-id"))
        val fallback = WdttConfig.fromJson(
            JSONObject().put("type", "wdttplus").put("server", "wdtt.example.com").put("password", "s3cret"),
        )!!
        assertTrue(fallback.deviceId.isNotBlank())
        assertEquals(
            fallback.deviceId,
            WdttLaunchConfig.build(fallback, deviceId = "", deviceInfo = "i").args.valueAfter("-device-id"),
        )
    }

    @Test
    fun teamsStoreAndKeyMatchReference() {
        val launch = WdttLaunchConfig.build(
            config(teams = true).copy(deviceId = "device-1"),
            deviceId = "device-1",
            deviceInfo = "i",
        )
        val start = WdttLaunchExtras.applyTeams(
            JSONObject(launch.start.toString()),
            launch.args,
            File("/tmp/teams"),
        )
        assertEquals("CbfxpFAdHdUPfVa3kGhC_wSLlxGPJgwaxjF7MvU37pA", start.getString("teams_key"))
        assertTrue(
            start.getString("teams_store").replace('\\', '/')
                .endsWith("/bd36a259a3db439ec2f5cf10377da400.enc"),
        )
        assertEquals(
            "CbfxpFAdHdUPfVa3kGhC_wSLlxGPJgwaxjF7MvU37pA",
            WdttLaunchExtras.teamsKey("wdtt.example.com:56000", "device-1", "s3cret"),
        )
    }

    @Test
    fun masqueArgsOnlyWhenEnabled() {
        val masqueFile = File("/tmp/rt-masque-v1.json")
        val disabled = WdttLaunchConfig.build(config(), deviceId = "d", deviceInfo = "i")
        assertEquals(disabled.args, WdttLaunchExtras.masqueArgs(disabled.args, masqueFile))
        val enabled = WdttLaunchConfig.build(config().copy(rtMasque = true), deviceId = "d", deviceInfo = "i")
        val args = WdttLaunchExtras.masqueArgs(enabled.args, masqueFile)
        assertTrue(args.contains("-rt-masque-accept-tos=true"))
        assertEquals(masqueFile.absolutePath, args.valueAfter("-rt-masque-config"))
        assertFalse(args.contains("-warp-api-relay"))
    }

    @Test
    fun deviceInfoContainsCountryAndReferenceKeys() {
        val info = JSONObject(WdttDeviceInfo.build(Locale.forLanguageTag("ru-RU"), "Asia/Yekaterinburg"))
        assertEquals("RU", info.getString("country"))
        assertEquals("ru-RU", info.getString("locale"))
        assertEquals("Asia/Yekaterinburg", info.getString("time_zone"))
        assertEquals("Mimic", info.getString("app_version"))
        for (key in listOf(
            "name", "manufacturer", "brand", "model", "android_version", "sdk", "abi",
            "app_version", "locale", "country", "time_zone",
        )) {
            assertTrue("device_info без ключа $key", info.has(key))
        }
    }

    @Test
    fun invalidConfigThrows() {
        val error = runCatching {
            WdttLaunchConfig.build(config().copy(server = ""), deviceId = "d", deviceInfo = "i")
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(WdttErrorMessages.SERVER_REQUIRED, error?.message)
    }
}
