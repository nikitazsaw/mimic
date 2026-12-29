package app.mimic.vpn.core.tots

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class TotsLinkParserTest {

    private fun vectors(): JSONObject {
        val stream = TotsLinkParserTest::class.java.classLoader!!
            .getResourceAsStream("tots-test-vectors.json")
            ?: error("Ресурс tots-test-vectors.json не найден")
        return JSONObject(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
    }

    private fun encode(obj: JSONObject): String {
        val encoded = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(obj.toString().toByteArray(Charsets.UTF_8))
        return "tots://$encoded"
    }

    private fun baseConfig(): JSONObject = JSONObject()
        .put("version", 1)
        .put("peer", "203.0.113.10")
        .put("webrtc_port", 7800)
        .put("turn_port", 7801)
        .put("password", "test-password-123")
        .put("device_id", "11111111-2222-3333-4444-555555555555")
        .put("provider", "vk-workspace")
        .put("provider_data", JSONObject().put("vk-workspace", JSONObject()))
        .put("mtu", 1200)

    @Test
    fun parsesWbChatFixture() {
        val fixture = vectors().getJSONObject("tots_uri_fixtures").getJSONObject("wb_chat")
        val link = TotsLinkParser.parse(fixture.getString("uri"))
        assertEquals(1, link.version)
        assertEquals("203.0.113.10", link.peer)
        assertEquals(7800, link.webrtcPort)
        assertEquals(7801, link.turnPort)
        assertEquals("test-password-123", link.password)
        assertEquals("11111111-2222-3333-4444-555555555555", link.deviceId)
        assertEquals("wb-chat", link.provider)
        assertEquals(1200, link.mtu)
        assertEquals(listOf("wb-chat"), link.providers.toList())
        val wb = link.providerData.getJSONObject("wb-chat")
        assertEquals("wb-client-0001", wb.getString("client_user_id"))
        assertEquals("wb-server-0002", wb.getString("server_user_id"))
        assertEquals("10.77.25.73", link.virtualIpv4)
    }

    @Test
    fun parsesWorkspaceMaxFixture() {
        val fixture = vectors().getJSONObject("tots_uri_fixtures").getJSONObject("vk_workspace_max")
        val link = TotsLinkParser.parse(fixture.getString("uri"))
        assertEquals("vk-workspace", link.provider)
        assertEquals(setOf("vk-workspace", "max"), link.providers)
        assertEquals("10.77.25.73", link.virtualIpv4)
    }

    @Test
    fun roundTripKeepsConfig() {
        val link = TotsLinkParser.parse(encode(baseConfig()))
        val reencoded = link.encodeUri()
        val again = TotsLinkParser.parse(reencoded)
        assertEquals(link.provider, again.provider)
        assertEquals(link.password, again.password)
        assertEquals(link.deviceId, again.deviceId)
        assertEquals(link.mtu, again.mtu)
    }

    @Test
    fun defaultsMtuTo1200WhenMissing() {
        val obj = baseConfig().apply { remove("mtu") }
        val link = TotsLinkParser.parse(encode(obj))
        assertEquals(1200, link.mtu)
    }

    @Test
    fun normalizesFlatProviderData() {
        val obj = baseConfig().apply {
            put("provider_data", JSONObject().put("vk_call_links", "test"))
            put("provider", "vk")
        }
        val link = TotsLinkParser.parse(encode(obj))
        assertEquals("vk", link.provider)
        assertEquals("test", link.providerData.getJSONObject("vk").getString("vk_call_links"))
    }

    @Test
    fun normalizesProviderAliases() {
        val obj = JSONObject()
            .put("version", 1)
            .put("peer", "203.0.113.10")
            .put("webrtc_port", 7800)
            .put("turn_port", 7801)
            .put("password", "test-password-123")
            .put("device_id", "11111111-2222-3333-4444-555555555555")
            .put("provider", "myteam")
            .put(
                "provider_data",
                JSONObject()
                    .put("workspace", JSONObject())
                    .put("max.ru", JSONObject()),
            )
        val link = TotsLinkParser.parse(encode(obj))
        assertEquals("vk-workspace", link.provider)
        assertEquals(setOf("vk-workspace", "max"), link.providers)
    }

    @Test
    fun rejectsInvalidLinks() {
        assertFailsRaw("not a link", "not a link")
        assertFailsRaw("tots://", "tots://")
        assertFailsRaw("broken base64", "tots://%%%")
        assertFails("version") { baseConfig().put("version", 2) }
        assertFails("peer") { baseConfig().put("peer", "  ") }
        assertFails("webrtc port") { baseConfig().put("webrtc_port", 0) }
        assertFails("turn port") { baseConfig().put("turn_port", 0) }
        assertFails("password") { baseConfig().put("password", "short") }
        assertFails("mtu low") { baseConfig().put("mtu", 575) }
        assertFails("mtu high") { baseConfig().put("mtu", 1401) }
        assertFails("device id") { baseConfig().put("device_id", "not-a-uuid") }
        assertFails("provider") { baseConfig().put("provider", "unknown-provider") }
        assertFails("provider_data not object") { baseConfig().put("provider_data", "oops") }
        assertFails("missing primary") { baseConfig().put("provider", "wb-chat") }
    }

    private fun assertFails(name: String, build: (JSONObject) -> JSONObject) {
        assertFailsRaw(name, encode(build(baseConfig())))
    }

    private fun assertFailsRaw(name: String, raw: String) {
        val result = try {
            TotsLinkParser.parse(raw)
            null
        } catch (e: TotsLinkException) {
            e
        }
        assertNotNull("$name: ожидалась ошибка разбора", result)
        assertTrue("$name: сообщение должно быть непустым", !result!!.message.isNullOrBlank())
    }
}
