package app.mimic.vpn.core.wdtt

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun invalidConfigThrows() {
        val error = runCatching {
            WdttLaunchConfig.build(config().copy(server = ""), deviceId = "d", deviceInfo = "i")
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(WdttErrorMessages.SERVER_REQUIRED, error?.message)
    }
}
