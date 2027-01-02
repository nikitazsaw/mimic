package app.mimic.vpn.core.qwdtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QwdttCoreConfigTest {

    private fun config(
        mode: String = QwdttConfig.MODE_WG,
        server: String = "vpn.example.com",
    ): QwdttConfig = QwdttConfig(
        name = "Дом",
        server = server,
        serverPort = 56000,
        password = "s3cret",
        hashes = listOf("a1b2c3d4e5f60718", "1122334455667788"),
        mode = mode,
        rawPort = 56003,
        workers = 18,
    )

    @Test
    fun `wg config maps peer socks credentials workers mode and dns`() {
        val json = QwdttCoreConfig.build(
            config = config(),
            deviceId = "device-1",
            socksPort = 1080,
            udpPort = 5555,
            socksUser = "user",
            socksPassword = "pass",
        )
        assertEquals("vpn.example.com:56000", json.getString("peer"))
        assertEquals("127.0.0.1:1080", json.getString("socks"))
        assertEquals("user", json.getString("socks_user"))
        assertEquals("pass", json.getString("socks_pass"))
        assertEquals("127.0.0.1:5555", json.getString("listen"))
        assertEquals(18, json.getInt("workers"))
        assertEquals("wg", json.getString("mode"))
        assertEquals("manual", json.getString("hash_source"))
        assertEquals("qwdtt", json.getString("type"))
        assertEquals("vpn.example.com", json.getString("server"))
        assertEquals(56000, json.getInt("server_port"))
        assertEquals(56003, json.getInt("raw_port"))
        assertEquals("device-1", json.getString("device_id"))
        assertEquals(0, json.getJSONArray("network_dns").length())
        assertFalse(json.has("legacy"))
    }

    @Test
    fun `raw mode uses raw port as peer`() {
        val json = QwdttCoreConfig.build(
            config = config(mode = QwdttConfig.MODE_RAW),
            deviceId = "",
            socksPort = 1081,
            udpPort = 5556,
            socksUser = "u",
            socksPassword = "p",
        )
        assertEquals("raw", json.getString("mode"))
        assertEquals("vpn.example.com:56003", json.getString("peer"))
        assertEquals(56000, json.getInt("server_port"))
        assertEquals(56003, json.getInt("raw_port"))
        assertEquals("unknown", json.getString("device_id"))
    }

    @Test
    fun `legacy mode reports wg mode plus legacy ports`() {
        val json = QwdttCoreConfig.build(
            config = config(mode = QwdttConfig.MODE_LEGACY),
            deviceId = "d",
            socksPort = 1080,
            udpPort = 5555,
            socksUser = "u",
            socksPassword = "p",
        )
        assertEquals("wg", json.getString("mode"))
        assertTrue(json.getBoolean("legacy"))
        assertEquals(QwdttConfig.DEFAULT_WG_PORT, json.getInt("wg_port"))
        assertEquals(QwdttConfig.DEFAULT_LOCAL_PORT, json.getInt("local_port"))
        assertEquals("vpn.example.com:56000", json.getString("peer"))
    }

    @Test
    fun `network dns passes system resolvers through without fallback`() {
        val json = QwdttCoreConfig.build(
            config = config(),
            deviceId = "d",
            socksPort = 1080,
            udpPort = 5555,
            socksUser = "u",
            socksPassword = "p",
            resolvers = listOf("192.168.1.1:53", "10.0.0.1:53"),
        )
        assertEquals(2, json.getJSONArray("network_dns").length())
        assertEquals("192.168.1.1:53", json.getJSONArray("network_dns").getString(0))
        assertEquals("10.0.0.1:53", json.getJSONArray("network_dns").getString(1))
    }

    @Test
    fun `profile fields go dns vk anon path diag key custom turn ips reach the core`() {
        val diagKey = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(32) { (it + 1).toByte() })
        val json = QwdttCoreConfig.build(
            config = config().copy(
                goDns = "system",
                vkAnonPath = "legacy",
                diagKey = diagKey,
                customTurnIps = "1.2.3.4,5.6.7.8",
                teams = false,
            ),
            deviceId = "d",
            socksPort = 1080,
            udpPort = 5555,
            socksUser = "u",
            socksPassword = "p",
        )
        assertEquals("system", json.getString("go_dns"))
        assertEquals("legacy", json.getString("vk_anon_path"))
        assertEquals(diagKey, json.getString("diag_key"))
        assertEquals("1.2.3.4,5.6.7.8", json.getString("custom_turn_ips"))
    }

    @Test
    fun `profile device id wins over installation fallback`() {
        val json = QwdttCoreConfig.build(
            config = config().copy(deviceId = "profile-device"),
            deviceId = "installation-device",
            socksPort = 1080,
            udpPort = 5555,
            socksUser = "u",
            socksPassword = "p",
        )
        assertEquals("profile-device", json.getString("device_id"))
    }

    @Test
    fun `legacy wdtt link profile emits legacy ports and wg mode`() {
        val profile = QwdttLink.importLink(
            "wdtt://vpn.example.com:56000:56001:9000:s3cret:a1b2c3d4e5f60718,1122334455667788#Home",
        )!!
        val parsed = QwdttConfig.fromJson(profile)!!
        assertTrue(parsed.isLegacy)
        val json = QwdttCoreConfig.build(
            config = parsed,
            deviceId = "d",
            socksPort = 1080,
            udpPort = 5555,
            socksUser = "u",
            socksPassword = "p",
        )
        assertEquals("wg", json.getString("mode"))
        assertTrue(json.getBoolean("legacy"))
        assertEquals(56001, json.getInt("wg_port"))
        assertEquals(9000, json.getInt("local_port"))
    }

    @Test
    fun `invalid config throws illegal state`() {
        val error = runCatching {
            QwdttCoreConfig.build(
                config = config(server = ""),
                deviceId = "d",
                socksPort = 1080,
                udpPort = 5555,
                socksUser = "u",
                socksPassword = "p",
            )
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(QwdttErrorMessages.SERVER_REQUIRED, error?.message)
    }
}
