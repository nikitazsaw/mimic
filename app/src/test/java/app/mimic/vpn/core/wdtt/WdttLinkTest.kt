package app.mimic.vpn.core.wdtt

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WdttLinkTest {

    @Test
    fun parsesConnectLink() {
        val obj = WdttLink.importLink(
            "wdtt://connect?v=1&host=vpn.example.com&dtls=56000&wg=56001&local=9000" +
                "&password=secret&hashes=abc123def4567890,1122334455667788&name=Home&workers=18",
        )
        assertNotNull(obj)
        val config = WdttConfig.fromJson(obj!!)!!
        assertEquals("Home", config.name)
        assertEquals("vpn.example.com", config.server)
        assertEquals(56000, config.serverPort)
        assertEquals(56001, config.wgPort)
        assertEquals(9000, config.localPort)
        assertEquals("secret", config.password)
        assertEquals(listOf("abc123def4567890", "1122334455667788"), config.hashes)
        assertEquals(18, config.workers)
    }

    @Test
    fun parsesCompactLink() {
        val obj = WdttLink.importLink("wdtt://1.2.3.4:56000:0:0:p%40ss:hashhashhash12345#Profile")
        assertNotNull(obj)
        val config = WdttConfig.fromJson(obj!!)!!
        assertEquals("1.2.3.4", config.server)
        assertEquals(56000, config.serverPort)
        assertEquals(56001, config.wgPort)
        assertEquals(9000, config.localPort)
        assertEquals("p@ss", config.password)
        assertEquals(listOf("hashhashhash12345"), config.hashes)
        assertEquals("Profile", config.name)
    }

    @Test
    fun parsesMaxWorkersLimit() {
        val obj = WdttLink.importLink(
            "wdtt://connect?v=1&host=vpn.example.com&dtls=56000&wg=56001&local=9000" +
                "&password=secret&hashes=abc123def4567890&max_workers=27",
        )
        assertNotNull(obj)
        val config = WdttConfig.fromJson(obj!!)!!
        assertEquals(27, config.maxWorkers)
        assertEquals(27, config.workers)
        assertTrue(config.teams)
        assertNull(
            WdttLink.importLink(
                "wdtt://connect?v=1&host=vpn.example.com&dtls=56000&wg=56001&local=9000" +
                    "&password=secret&max_workers=20",
            ),
        )
    }

    @Test
    fun rejectsForeignLink() {
        assertNull(WdttLink.importLink("qwdtt://config?peer=1.2.3.4:56000"))
        assertNull(WdttLink.importLink("wdtt://connect?v=2&host=x&dtls=1&wg=1&local=1"))
        assertNull(WdttLink.importLink("wdtt://broken"))
    }
}
