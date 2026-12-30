package app.mimic.vpn.core.csqtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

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
    fun parsesOpenInvitationWithPlusSeparatedHashes() {
        val link = "csqtt://connect?v=2&host=1.2.3.4&peer=46000&password=Sup3rSecret" +
            "&hashes=abc123def456ghi7+jkl890mno123pqr4&name=CSQTT-1"
        val fields = CsqttLink.importLink(link)
        assertNotNull(fields)
        fields!!
        assertEquals("1.2.3.4", fields.server)
        assertEquals(46000, fields.serverPort)
        assertEquals("Sup3rSecret", fields.password)
        assertEquals(listOf("abc123def456ghi7", "jkl890mno123pqr4"), fields.hashes)
        assertEquals("CSQTT-1", fields.name)
    }

    @Test
    fun keepsEncodedPlusInsideSingleHash() {
        val fields = CsqttLink.importLink(
            "csqtt://connect?v=2&host=1.2.3.4&peer=46000&password=pw&hashes=abc%2Bdef+jkl890mno123pqr4",
        )
        assertNotNull(fields)
        assertEquals(listOf("abc+def", "jkl890mno123pqr4"), fields!!.hashes)
    }

    @Test
    fun acceptsFullVkCallUrlsInHashes() {
        val link = "csqtt://connect?v=2&host=1.2.3.4&peer=46000&password=pw" +
            "&hashes=https%3A%2F%2Fvk.com%2Fcall%2Fjoin%2Fabc123def456ghi7+vk.ru/call/join/jkl890mno123pqr4"
        val fields = CsqttLink.importLink(link)
        assertNotNull(fields)
        assertEquals(listOf("abc123def456ghi7", "jkl890mno123pqr4"), fields!!.hashes)
    }

    @Test
    fun tokenParamEnablesVkAccountMode() {
        val fields = CsqttLink.importLink(
            "csqtt://connect?v=2&host=vpn.example.com&peer=46000&password=pw&token=vk-token-1",
        )
        assertNotNull(fields)
        fields!!
        assertEquals("vk-token-1", fields.vkAccessToken)
        assertEquals("auto_js", fields.raw.optString("hash_source"))
        assertEquals("auto_js", fields.raw.optString("vk_anon_path"))
    }

    @Test
    fun acceptsRawCyrillicNameAndIpv6Host() {
        val fields = CsqttLink.importLink(
            "csqtt://connect?v=2&host=2001:db8::1&peer=46000&password=pw&name=Мой сервер",
        )
        assertNotNull(fields)
        fields!!
        assertEquals("2001:db8::1", fields.server)
        assertEquals("Мой сервер", fields.name)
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
    fun formatLinkUsesOfficialSeparatorsAndEncoding() {
        val link = CsqttLink.formatLink(
            server = "vpn.example.com",
            serverPort = 46000,
            password = "p+w",
            hashes = listOf("abc123def456ghi7", "jkl890mno123pqr4"),
            vkAccessToken = "tok",
            name = "Дом Сервер",
            version = "2.6.0",
        )
        assertNotNull(link)
        val plain = decryptForTest(link!!)
        assertEquals(
            "csqtt://connect?v=2&host=vpn.example.com&peer=46000&password=p%2Bw" +
                "&hashes=abc123def456ghi7+jkl890mno123pqr4&token=tok" +
                "&name=%D0%94%D0%BE%D0%BC%20%D0%A1%D0%B5%D1%80%D0%B2%D0%B5%D1%80" +
                "&csqtt_version=2.6.0",
            plain,
        )
        val fields = CsqttLink.importLink(link)
        assertNotNull(fields)
        fields!!
        assertEquals("p+w", fields.password)
        assertEquals(listOf("abc123def456ghi7", "jkl890mno123pqr4"), fields.hashes)
        assertEquals("tok", fields.vkAccessToken)
        assertEquals("Дом Сервер", fields.name)
    }

    @Test
    fun parsesPanelEncryptedLinkWithPlusHashes() {
        val plain = "connect?v=2&host=1.2.3.4&peer=46000&password=Sup3rSecret" +
            "&hashes=abc123def456ghi7+jkl890mno123pqr4"
        val fields = CsqttLink.importLink("csqtt://" + encryptForTest(plain))
        assertNotNull(fields)
        assertEquals("1.2.3.4", fields!!.server)
        assertEquals(46000, fields.serverPort)
        assertEquals(listOf("abc123def456ghi7", "jkl890mno123pqr4"), fields.hashes)
    }

    @Test
    fun openInvitationReadsWorkers() {
        val fields = CsqttLink.importLink(
            "csqtt://connect?v=2&host=vpn.example.com&peer=443&password=pw&workers=40",
        )
        assertNotNull(fields)
        assertEquals(40, fields!!.raw.optInt("workers"))
        val clamped = CsqttLink.importLink(
            "csqtt://connect?v=2&host=vpn.example.com&peer=443&password=pw&workers=500",
        )
        assertEquals(100, clamped!!.raw.optInt("workers"))
    }

    @Test
    fun rejectsGarbagePayload() {
        assertNull(CsqttLink.importLink("csqtt://not-a-valid-container"))
        assertNull(CsqttLink.importLink("wdtt://connect?v=2&host=vpn.example.com"))
    }

    private fun key(): SecretKeySpec {
        val digest = MessageDigest.getInstance("SHA-256")
        return SecretKeySpec(digest.digest("csqtt-chiper-key".toByteArray(Charsets.UTF_8)), "AES")
    }

    private fun encryptForTest(plain: String): String {
        val iv = ByteArray(12) { it.toByte() }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(iv + ciphertext)
    }

    private fun decryptForTest(link: String): String {
        val bytes = Base64.getUrlDecoder().decode(link.removePrefix("csqtt://"))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }
}
