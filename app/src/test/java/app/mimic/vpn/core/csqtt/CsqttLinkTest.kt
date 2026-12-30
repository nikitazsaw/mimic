package app.mimic.vpn.core.csqtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CsqttLinkTest {

    @Test
    fun parsesOpenInvitation() {
        val link = "csqtt://connect?v=2&host=vpn.example.com&peer=56000&password=s3cret&hashes=aa11,bb22&name=Home&csqtt_version=2.5.0"
        val fields = CsqttLink.importLink(link)
        assertNotNull(fields)
        fields!!
        assertEquals("vpn.example.com", fields.server)
        assertEquals(56000, fields.serverPort)
        assertEquals("s3cret", fields.password)
        assertEquals(listOf("aa11", "bb22"), fields.hashes)
        assertEquals("Home", fields.name)
        assertEquals("2.5.0", fields.version)
        assertEquals("csqtt", fields.raw.optString("type"))
        assertEquals("manual", fields.raw.optString("hash_source"))
    }

    @Test
    fun openInvitationWithVkTokenUsesAutoJs() {
        val link = "csqtt://connect?v=2&host=vpn.example.com&peer=443&password=pw&vk_access_token=tok123"
        val fields = CsqttLink.importLink(link)
        assertNotNull(fields)
        fields!!
        assertEquals("tok123", fields.vkAccessToken)
        assertEquals("auto_js", fields.raw.optString("hash_source"))
    }

    @Test
    fun openInvitationInfersVersionFromMcrfGeneration() {
        val fields = CsqttLink.importLink("csqtt://connect?v=2&host=vpn.example.com&peer=443&password=pw&mcrf_generation=7")
        assertNotNull(fields)
        assertEquals("2.1.9", fields!!.version)
    }

    @Test
    fun openInvitationInfersVersionFromV26Keys() {
        val fields = CsqttLink.importLink("csqtt://connect?v=2&host=vpn.example.com&peer=443&password=pw&calls=1")
        assertNotNull(fields)
        assertEquals("2.6.0", fields!!.version)
    }

    @Test
    fun openInvitationWithoutVersionKeepsEmpty() {
        val fields = CsqttLink.importLink("csqtt://connect?v=2&host=vpn.example.com&peer=443&password=pw")
        assertNotNull(fields)
        assertEquals("", fields!!.version)
    }

    @Test
    fun rejectsLoopbackHosts() {
        for (host in listOf("127.0.0.1", "0.0.0.0", "localhost", "::1")) {
            assertNull(host, CsqttLink.importLink("csqtt://connect?v=2&host=$host&peer=443&password=pw"))
        }
    }

    @Test
    fun rejectsWrongVersionAndBadPort() {
        assertNull(CsqttLink.importLink("csqtt://connect?v=1&host=vpn.example.com&peer=443&password=pw"))
        assertNull(CsqttLink.importLink("csqtt://connect?v=2&host=vpn.example.com&peer=0&password=pw"))
        assertNull(CsqttLink.importLink("csqtt://connect?v=2&host=vpn.example.com&peer=70000&password=pw"))
        assertNull(CsqttLink.importLink("csqtt://connect?v=2&peer=443&password=pw"))
    }

    @Test
    fun encryptedRoundTripStillWorks() {
        val link = CsqttLink.formatLink(
            server = "vpn.example.com",
            serverPort = 56000,
            password = "s3cret",
            hashes = listOf("aa11", "bb22"),
            vkAccessToken = "tok",
            name = "Дом",
            version = "2.6.0",
        )
        assertNotNull(link)
        val fields = CsqttLink.importLink(link!!)
        assertNotNull(fields)
        fields!!
        assertEquals("vpn.example.com", fields.server)
        assertEquals(56000, fields.serverPort)
        assertEquals("s3cret", fields.password)
        assertEquals(listOf("aa11", "bb22"), fields.hashes)
        assertEquals("tok", fields.vkAccessToken)
        assertEquals("Дом", fields.name)
        assertEquals("2.6.0", fields.version)
    }

    @Test
    fun rejectsGarbagePayload() {
        assertNull(CsqttLink.importLink("csqtt://not-a-valid-container"))
        assertNull(CsqttLink.importLink("wdtt://connect?v=2&host=vpn.example.com"))
    }
}
