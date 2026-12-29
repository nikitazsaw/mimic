package app.mimic.vpn.core.tots

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

class TotsEffectiveConfigTest {

    private fun encode(fields: JSONObject.() -> Unit): String {
        val obj = JSONObject()
            .put("version", 1)
            .put("peer", "203.0.113.10")
            .put("webrtc_port", 7800)
            .put("turn_port", 7801)
            .put("password", "test-password-123")
            .put("device_id", "11111111-2222-3333-4444-555555555555")
            .put("mtu", 1200)
        obj.apply(fields)
        val uri = "tots://" + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(obj.toString().toByteArray(Charsets.UTF_8))
        return uri
    }

    private fun wbLink(): TotsLink = TotsLinkParser.parse(
        encode {
            put("provider", "wb-chat")
            put(
                "provider_data",
                JSONObject().put(
                    "wb-chat",
                    JSONObject()
                        .put("client_user_id", "client-1")
                        .put("server_user_id", "server-2")
                        .put("lanes", 8)
                        .put("lane_workers", 2),
                ).put("max", JSONObject()),
            )
        },
    )

    private fun workspaceMaxLink(): TotsLink = TotsLinkParser.parse(
        encode {
            put("provider", "vk-workspace")
            put(
                "provider_data",
                JSONObject()
                    .put("vk-workspace", JSONObject())
                    .put("max", JSONObject())
                    .put("vk", JSONObject().put("vk_call_links", "x")),
            )
        },
    )

    @Test
    fun wbChatDropsOtherProvidersAndKeepsTuning() {
        val link = wbLink()
        val effective = TotsEffectiveConfigBuilder.build(link, TotsVariant.WB_CHAT)
        assertEquals(listOf("wb-chat"), effective.providers)
        assertEquals(mapOf("wb-chat" to 100), effective.weights)
        assertEquals("wb-chat", effective.primaryProvider)
        assertEquals("client-1", effective.wbClientUserId)
        assertTrue(effective.needsWbSession)
        assertNotNull(effective.uri)
        val decoded = JSONObject(
            String(
                Base64.getUrlDecoder().decode(effective.uri.removePrefix("tots://")),
                Charsets.UTF_8,
            ),
        )
        assertEquals("wb-chat", decoded.getString("provider"))
        val data = decoded.getJSONObject("provider_data")
        assertEquals(setOf("wb-chat"), data.keys().asSequence().toSet())
        val wb = data.getJSONObject("wb-chat")
        assertEquals(8, wb.getInt("lanes"))
        assertEquals(2, wb.getInt("lane_workers"))
    }

    @Test
    fun wbChatRequiresProviderData() {
        val link = TotsLinkParser.parse(
            encode {
                put("provider", "vk-workspace")
                put("provider_data", JSONObject().put("vk-workspace", JSONObject()))
            },
        )
        expectFailure { TotsEffectiveConfigBuilder.build(link, TotsVariant.WB_CHAT) }
    }

    @Test
    fun wbChatRejectsSameAccounts() {
        val link = TotsLinkParser.parse(
            encode {
                put("provider", "wb-chat")
                put(
                    "provider_data",
                    JSONObject().put(
                        "wb-chat",
                        JSONObject()
                            .put("client_user_id", "same")
                            .put("server_user_id", "same"),
                    ),
                )
            },
        )
        expectFailure { TotsEffectiveConfigBuilder.build(link, TotsVariant.WB_CHAT) }
    }

    @Test
    fun workspaceMaxDefaultsTo5050AndInjectsGroup() {
        val effective = TotsEffectiveConfigBuilder.build(
            workspaceMaxLink(),
            TotsVariant.VK_WORKSPACE_MAX,
            maxGroupId = "-80425095163241",
        )
        assertEquals(listOf("vk-workspace", "max"), effective.providers)
        assertEquals(mapOf("vk-workspace" to 50, "max" to 50), effective.weights)
        assertEquals("vk-workspace", effective.primaryProvider)
        assertEquals("-80425095163241", effective.maxGroupId)
        assertTrue(effective.needsMaxTurn)
        val data = effective.link.providerData
        assertEquals(setOf("vk-workspace", "max"), data.keys().asSequence().toSet())
        assertEquals("-80425095163241", data.getJSONObject("max").getString("group_id"))
        assertEquals(0, data.getJSONObject("vk-workspace").length())
    }

    @Test
    fun workspaceOnlyUses100AndSingleProvider() {
        val link = TotsLinkParser.parse(
            encode {
                put("provider", "vk-workspace")
                put("provider_data", JSONObject().put("vk-workspace", JSONObject()))
            },
        )
        val effective = TotsEffectiveConfigBuilder.build(link, TotsVariant.VK_WORKSPACE_MAX)
        assertEquals(listOf("vk-workspace"), effective.providers)
        assertEquals(mapOf("vk-workspace" to 100), effective.weights)
        assertEquals(false, effective.needsMaxTurn)
    }

    @Test
    fun maxRequiresBinding() {
        expectFailure { TotsEffectiveConfigBuilder.build(workspaceMaxLink(), TotsVariant.VK_WORKSPACE_MAX) }
    }

    @Test
    fun maxOnlyLinkBecomesPrimary() {
        val link = TotsLinkParser.parse(
            encode {
                put("provider", "max")
                put("provider_data", JSONObject().put("max", JSONObject()))
            },
        )
        val effective = TotsEffectiveConfigBuilder.build(
            link,
            TotsVariant.VK_WORKSPACE_MAX,
            maxGroupId = "https://web.max.ru/-42/",
        )
        assertEquals(listOf("max"), effective.providers)
        assertEquals("max", effective.primaryProvider)
        assertEquals("-42", effective.maxGroupId)
    }

    @Test
    fun customWeightsValidated() {
        val link = workspaceMaxLink()
        val effective = TotsEffectiveConfigBuilder.build(
            link,
            TotsVariant.VK_WORKSPACE_MAX,
            maxGroupId = "-1",
            weights = mapOf("vk-workspace" to 70, "max" to 30),
        )
        assertEquals(mapOf("vk-workspace" to 70, "max" to 30), effective.weights)
        expectFailure {
            TotsEffectiveConfigBuilder.build(
                link,
                TotsVariant.VK_WORKSPACE_MAX,
                maxGroupId = "-1",
                weights = mapOf("vk-workspace" to 70, "max" to 20),
            )
        }
        expectFailure {
            TotsEffectiveConfigBuilder.build(
                link,
                TotsVariant.VK_WORKSPACE_MAX,
                maxGroupId = "-1",
                weights = mapOf("vk-workspace" to 50, "vk" to 50),
            )
        }
    }

    @Test
    fun maxGroupNormalization() {
        assertEquals("-123", TotsMaxGroup.normalize("-123"))
        assertEquals("-123", TotsMaxGroup.normalize("https://web.max.ru/-123/"))
        assertEquals(null, TotsMaxGroup.normalize("123"))
        assertEquals(null, TotsMaxGroup.normalize("-"))
        assertEquals(null, TotsMaxGroup.normalize("-12345x"))
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
            fail("Ожидалась ошибка конфигурации")
        } catch (e: TotsLinkException) {
            assertTrue(!e.message.isNullOrBlank())
        }
    }
}
