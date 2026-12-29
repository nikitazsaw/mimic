package app.mimic.vpn.core.qwdtt

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QwdttLinkTest {

    @Test
    fun parsesLegacyWdttLink() {
        val link = "wdtt://vpn.example.com:56001:56009:9000:s3cret%21pw:a1b2c3d4e5f60718,1122334455667788#Дом"
        val profile = QwdttLink.importLink(link)
        assertNotNull(profile)
        assertEquals("vpn.example.com", profile!!.optString("server"))
        assertEquals(56001, profile.optInt("server_port"))
        assertEquals(9000, profile.optInt("local_port"))
        assertEquals("s3cret!pw", profile.optString("password"))
        val hashes = profile.optJSONArray("hashes")!!
        assertEquals(2, hashes.length())
        assertEquals("a1b2c3d4e5f60718", hashes.optString(0))
        assertEquals("Дом", profile.optString("tag"))
        assertEquals(true, profile.optBoolean("legacy"))
    }

    @Test
    fun parsesLegacyLinkWithoutName() {
        val profile = QwdttLink.importLink("wdtt://vpn.example.com:443:9000:pass")
        assertNull(profile)
    }

    @Test
    fun parsesOpenConfigLink() {
        val link = "qwdtt://config?peer=vpn.example.com:56000&pass=pw&hashes=h1,h2&workers=18&mode=raw&raw_port=56003"
        val profile = QwdttLink.importLink(link)
        assertNotNull(profile)
        assertEquals("vpn.example.com", profile!!.optString("server"))
        assertEquals(56000, profile.optInt("server_port"))
        assertEquals("pw", profile.optString("password"))
        assertEquals(18, profile.optInt("workers"))
        assertEquals("raw", profile.optString("mode"))
        assertEquals(56003, profile.optInt("raw_port"))
    }

    @Test
    fun rejectsNonLink() {
        assertNull(QwdttLink.importLink("https://vpn.example.com"))
        assertNull(QwdttLink.importLink("wdtt://host:port:wg:local:pass:extra:more"))
        assertNull(QwdttLink.importLink("qwdtt://other?peer=h:1"))
    }
}
