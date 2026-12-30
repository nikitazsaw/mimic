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
        assertEquals(2, json.getJSONArray("network_dns").length())
        assertEquals("77.88.8.8:53", json.getJSONArray("network_dns").getString(0))
        assertEquals("77.88.8.1:53", json.getJSONArray("network_dns").getString(1))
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
