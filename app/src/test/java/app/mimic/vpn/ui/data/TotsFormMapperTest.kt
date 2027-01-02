package app.mimic.vpn.ui.data

import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.tots.TotsEffectiveConfigBuilder
import app.mimic.vpn.core.tots.TotsErrorMessages
import app.mimic.vpn.core.tots.TotsLinkException
import app.mimic.vpn.core.tots.TotsLinkParser
import app.mimic.vpn.core.tots.TotsVariant
import app.mimic.vpn.ui.AddField
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64
import java.util.UUID

class TotsFormMapperTest {

    private val deviceId = "11111111-2222-3333-4444-555555555555"
    private val password = "test-password-123"
    private val peer = "203.0.113.10"
    private val turnPort = "7801"
    private val maxGroup = "-80425095163241"

    private fun wbState() = TotsFormState(
        webrtcPort = "7800",
        deviceId = deviceId,
        mtu = "1200",
        wbClientUserId = "wb-client-0001",
        wbServerUserId = "wb-server-0002",
    )

    private fun workspaceState(mode: TotsWorkspaceMode) = TotsFormState(
        webrtcPort = "7800",
        deviceId = deviceId,
        mtu = "1200",
        workspaceMode = mode,
    )

    private fun vectors(): JSONObject {
        val stream = TotsFormMapperTest::class.java.classLoader!!
            .getResourceAsStream("tots-test-vectors.json")
            ?: error("Ресурс tots-test-vectors.json не найден")
        return JSONObject(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
    }

    private fun fixture(name: String): String =
        vectors().getJSONObject("tots_uri_fixtures").getJSONObject(name).getString("uri")

    private fun encode(obj: JSONObject): String =
        "tots://" + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(obj.toString().toByteArray(Charsets.UTF_8))

    private fun baseConfig(): JSONObject = JSONObject()
        .put("version", 1)
        .put("peer", peer)
        .put("webrtc_port", 7800)
        .put("turn_port", 7801)
        .put("password", password)
        .put("device_id", deviceId)
        .put("mtu", 1200)

    @Test
    fun wbChatFormRoundTrip() {
        val state = wbState()
        val built = TotsFormMapper.buildLink(
            protocol = Protocol.TOTS_VB_CHAT,
            host = peer,
            turnPort = turnPort,
            password = password,
            state = state,
        )
        assertTrue(built.startsWith("tots://"))
        val link = TotsLinkParser.parse(built)
        assertEquals(1, link.version)
        assertEquals(peer, link.peer)
        assertEquals(7800, link.webrtcPort)
        assertEquals(7801, link.turnPort)
        assertEquals(password, link.password)
        assertEquals(deviceId, link.deviceId)
        assertEquals("wb-chat", link.provider)
        assertEquals(1200, link.mtu)
        assertEquals(setOf("wb-chat"), link.providers)
        val wb = link.providerData.getJSONObject("wb-chat")
        assertEquals("wb-client-0001", wb.getString("client_user_id"))
        assertEquals("wb-server-0002", wb.getString("server_user_id"))

        val seed = TotsFormMapper.fromStoredConfig(built, Protocol.TOTS_VB_CHAT)
        assertNotNull(seed)
        seed!!
        assertEquals(peer, seed.host)
        assertEquals(turnPort, seed.port)
        assertEquals(password, seed.secret)
        assertEquals(state, seed.state)
        val rebuilt = TotsFormMapper.buildLink(
            protocol = Protocol.TOTS_VB_CHAT,
            host = seed.host,
            turnPort = seed.port,
            password = seed.secret,
            state = seed.state,
        )
        assertEquals(built, rebuilt)

        val effective = TotsEffectiveConfigBuilder.build(link, TotsVariant.WB_CHAT)
        assertEquals(listOf("wb-chat"), effective.providers)
        assertEquals("wb-client-0001", effective.wbClientUserId)
        assertEquals(link.virtualIpv4, effective.virtualIpv4)
    }

    @Test
    fun workspaceOnlyFormRoundTrip() {
        val state = workspaceState(TotsWorkspaceMode.WORKSPACE)
        val errors = TotsFormMapper.validate(
            Protocol.TOTS_VK_WORKSPACE_MAX, peer, turnPort, password, state, maxGroupId = null,
        )
        assertTrue(errors.isEmpty())

        val built = TotsFormMapper.buildLink(
            Protocol.TOTS_VK_WORKSPACE_MAX, peer, turnPort, password, state,
        )
        val link = TotsLinkParser.parse(built)
        assertEquals("vk-workspace", link.provider)
        assertEquals(setOf("vk-workspace"), link.providers)
        val seed = TotsFormMapper.fromStoredConfig(built, Protocol.TOTS_VK_WORKSPACE_MAX)!!
        assertEquals(TotsWorkspaceMode.WORKSPACE, seed.state.workspaceMode)
        assertEquals(state, seed.state)
        assertEquals(
            built,
            TotsFormMapper.buildLink(
                Protocol.TOTS_VK_WORKSPACE_MAX, seed.host, seed.port, seed.secret, seed.state,
            ),
        )

        val effective = TotsEffectiveConfigBuilder.build(link, TotsVariant.VK_WORKSPACE_MAX)
        assertEquals(listOf("vk-workspace"), effective.providers)
        assertEquals(mapOf("vk-workspace" to 100), effective.weights)
        assertEquals(false, effective.needsMaxTurn)
    }

    @Test
    fun workspaceMaxFormRequiresBindingAndRoundTrips() {
        val state = workspaceState(TotsWorkspaceMode.WORKSPACE_MAX)
        val unbound = TotsFormMapper.validate(
            Protocol.TOTS_VK_WORKSPACE_MAX, peer, turnPort, password, state, maxGroupId = null,
        )
        assertEquals(TotsErrorMessages.MAX_NOT_BOUND, unbound[AddField.TOTS_MAX])
        assertTrue(
            TotsFormMapper.validate(
                Protocol.TOTS_VK_WORKSPACE_MAX, peer, turnPort, password, state, maxGroupId = maxGroup,
            ).isEmpty(),
        )

        val built = TotsFormMapper.buildLink(
            Protocol.TOTS_VK_WORKSPACE_MAX, peer, turnPort, password, state,
        )
        val link = TotsLinkParser.parse(built)
        assertEquals("vk-workspace", link.provider)
        assertEquals(setOf("vk-workspace", "max"), link.providers)
        val seed = TotsFormMapper.fromStoredConfig(built, Protocol.TOTS_VK_WORKSPACE_MAX)!!
        assertEquals(TotsWorkspaceMode.WORKSPACE_MAX, seed.state.workspaceMode)
        assertEquals(
            built,
            TotsFormMapper.buildLink(
                Protocol.TOTS_VK_WORKSPACE_MAX, seed.host, seed.port, seed.secret, seed.state,
            ),
        )

        val effective = TotsEffectiveConfigBuilder.build(
            link, TotsVariant.VK_WORKSPACE_MAX, maxGroupId = maxGroup,
        )
        assertEquals(listOf("vk-workspace", "max"), effective.providers)
        assertEquals(mapOf("vk-workspace" to 50, "max" to 50), effective.weights)
        assertEquals(
            maxGroup,
            effective.link.providerData.getJSONObject("max").getString("group_id"),
        )
        expectLinkFailure(TotsErrorMessages.MAX_NOT_BOUND) {
            TotsEffectiveConfigBuilder.build(link, TotsVariant.VK_WORKSPACE_MAX)
        }
    }

    @Test
    fun maxOnlyFormRequiresBindingAndRoundTrips() {
        val state = workspaceState(TotsWorkspaceMode.MAX)
        val unbound = TotsFormMapper.validate(
            Protocol.TOTS_VK_WORKSPACE_MAX, peer, turnPort, password, state, maxGroupId = null,
        )
        assertEquals(TotsErrorMessages.MAX_NOT_BOUND, unbound[AddField.TOTS_MAX])
        assertTrue(
            TotsFormMapper.validate(
                Protocol.TOTS_VK_WORKSPACE_MAX, peer, turnPort, password, state, maxGroupId = maxGroup,
            ).isEmpty(),
        )

        val built = TotsFormMapper.buildLink(
            Protocol.TOTS_VK_WORKSPACE_MAX, peer, turnPort, password, state,
        )
        val link = TotsLinkParser.parse(built)
        assertEquals("max", link.provider)
        assertEquals(setOf("max"), link.providers)
        val seed = TotsFormMapper.fromStoredConfig(built, Protocol.TOTS_VK_WORKSPACE_MAX)!!
        assertEquals(TotsWorkspaceMode.MAX, seed.state.workspaceMode)
        assertEquals(
            built,
            TotsFormMapper.buildLink(
                Protocol.TOTS_VK_WORKSPACE_MAX, seed.host, seed.port, seed.secret, seed.state,
            ),
        )

        val effective = TotsEffectiveConfigBuilder.build(
            link, TotsVariant.VK_WORKSPACE_MAX, maxGroupId = maxGroup,
        )
        assertEquals(listOf("max"), effective.providers)
        assertEquals("max", effective.primaryProvider)
        assertEquals(mapOf("max" to 100), effective.weights)
    }

    @Test
    fun importedLinksMatchManualFormCanonicalLink() {
        val wbFixture = fixture("wb_chat")
        val wbCanonical = TotsLinkParser.parse(wbFixture).encodeUri()
        val wbSeed = TotsFormMapper.fromStoredConfig(wbFixture, Protocol.TOTS_VB_CHAT)!!
        val wbManual = TotsFormMapper.buildLink(
            Protocol.TOTS_VB_CHAT, wbSeed.host, wbSeed.port, wbSeed.secret, wbSeed.state,
        )
        assertEquals(wbCanonical, wbManual)
        assertEquals(
            TotsLinkParser.parse(wbFixture).providerData.toString(),
            TotsLinkParser.parse(wbManual).providerData.toString(),
        )

        val maxFixture = fixture("vk_workspace_max")
        val maxCanonical = TotsLinkParser.parse(maxFixture).encodeUri()
        val maxSeed = TotsFormMapper.fromStoredConfig(maxFixture, Protocol.TOTS_VK_WORKSPACE_MAX)!!
        assertEquals(TotsWorkspaceMode.WORKSPACE_MAX, maxSeed.state.workspaceMode)
        val maxEdited = TotsFormMapper.buildLink(
            Protocol.TOTS_VK_WORKSPACE_MAX,
            maxSeed.host,
            maxSeed.port,
            maxSeed.secret,
            maxSeed.state,
            base = TotsLinkParser.parse(maxFixture),
        )
        assertEquals(maxCanonical, maxEdited)
        val maxManual = TotsFormMapper.buildLink(
            Protocol.TOTS_VK_WORKSPACE_MAX,
            maxSeed.host,
            maxSeed.port,
            maxSeed.secret,
            maxSeed.state,
        )
        assertEquals(maxCanonical, maxManual)
    }

    @Test
    fun builtLinksAreClassifiedByLinkParser() {
        val cases = listOf(
            Triple(Protocol.TOTS_VB_CHAT, wbState(), Protocol.TOTS_VB_CHAT),
            Triple(
                Protocol.TOTS_VK_WORKSPACE_MAX,
                workspaceState(TotsWorkspaceMode.WORKSPACE),
                Protocol.TOTS_VK_WORKSPACE_MAX,
            ),
            Triple(
                Protocol.TOTS_VK_WORKSPACE_MAX,
                workspaceState(TotsWorkspaceMode.WORKSPACE_MAX),
                Protocol.TOTS_VK_WORKSPACE_MAX,
            ),
            Triple(
                Protocol.TOTS_VK_WORKSPACE_MAX,
                workspaceState(TotsWorkspaceMode.MAX),
                Protocol.TOTS_VK_WORKSPACE_MAX,
            ),
        )
        for ((source, state, expected) in cases) {
            val built = TotsFormMapper.buildLink(source, peer, turnPort, password, state)
            val result = LinkParser.parseDetailed(built)
            assertTrue("ожидалась валидная ссылка: $built -> $result", result is LinkParseResult.Valid)
            val parsed = (result as LinkParseResult.Valid).parsed
            assertEquals(expected, parsed.protocol)
            assertEquals(peer, parsed.host)
            assertEquals(turnPort, parsed.port)
        }
    }

    @Test
    fun linkParserRejectsUnsupportedTotsProvider() {
        val link = encode(
            baseConfig()
                .put("provider", "vk")
                .put("provider_data", JSONObject().put("vk", JSONObject().put("vk_call_links", "x"))),
        )
        val result = LinkParser.parseDetailed(link)
        assertTrue(result is LinkParseResult.Invalid)
        assertEquals(
            TotsErrorMessages.LINK_UNSUPPORTED_PROVIDER,
            (result as LinkParseResult.Invalid).message,
        )
    }

    @Test
    fun validationReportsRussianErrors() {
        val state = TotsFormState(
            webrtcPort = "0",
            deviceId = "bad-id",
            mtu = "500",
            wbClientUserId = "same",
            wbServerUserId = "same",
        )
        val errors = TotsFormMapper.validate(
            Protocol.TOTS_VB_CHAT, "", "", "", state, maxGroupId = null,
        )
        assertEquals(TotsErrorMessages.FORM_PEER_REQUIRED, errors[AddField.HOST])
        assertEquals(TotsErrorMessages.FORM_PORT_REQUIRED, errors[AddField.PORT])
        assertEquals(TotsErrorMessages.FORM_PASSWORD_REQUIRED, errors[AddField.SECRET])
        assertEquals(TotsErrorMessages.FORM_WEBRTC_PORT, errors[AddField.WEBRTC_PORT])
        assertEquals(TotsErrorMessages.FORM_DEVICE_ID, errors[AddField.DEVICE_ID])
        assertEquals(TotsErrorMessages.FORM_MTU, errors[AddField.MTU])
        assertEquals(TotsErrorMessages.FORM_WB_SAME, errors[AddField.TOTS_WB_SERVER])
        assertTrue(errors.values.all { it.isNotBlank() })

        val bad = TotsFormMapper.validate(
            Protocol.TOTS_VB_CHAT,
            "bad host",
            "70000",
            "short",
            state.copy(wbClientUserId = "", wbServerUserId = ""),
            maxGroupId = null,
        )
        assertEquals(TotsErrorMessages.FORM_PEER_SPACES, bad[AddField.HOST])
        assertEquals(TotsErrorMessages.FORM_PORT_RANGE, bad[AddField.PORT])
        assertEquals(TotsErrorMessages.FORM_PASSWORD_SHORT, bad[AddField.SECRET])
        assertEquals(TotsErrorMessages.FORM_WB_CLIENT, bad[AddField.TOTS_WB_CLIENT])
        assertEquals(TotsErrorMessages.FORM_WB_SERVER, bad[AddField.TOTS_WB_SERVER])
    }

    @Test
    fun buildLinkRejectsInvalidFieldsWithRussianMessages() {
        val state = wbState()
        expectLinkFailure(TotsErrorMessages.FORM_PEER_REQUIRED) {
            TotsFormMapper.buildLink(Protocol.TOTS_VB_CHAT, "", turnPort, password, state)
        }
        expectLinkFailure(TotsErrorMessages.FORM_PEER_SPACES) {
            TotsFormMapper.buildLink(Protocol.TOTS_VB_CHAT, "bad host", turnPort, password, state)
        }
        expectLinkFailure(TotsErrorMessages.FORM_PORT_RANGE) {
            TotsFormMapper.buildLink(Protocol.TOTS_VB_CHAT, peer, "0", password, state)
        }
        expectLinkFailure(TotsErrorMessages.FORM_PASSWORD_SHORT) {
            TotsFormMapper.buildLink(Protocol.TOTS_VB_CHAT, peer, turnPort, "short", state)
        }
        expectLinkFailure(TotsErrorMessages.FORM_DEVICE_ID) {
            TotsFormMapper.buildLink(
                Protocol.TOTS_VB_CHAT, peer, turnPort, password, state.copy(deviceId = "nope"),
            )
        }
        expectLinkFailure(TotsErrorMessages.FORM_MTU) {
            TotsFormMapper.buildLink(
                Protocol.TOTS_VB_CHAT, peer, turnPort, password, state.copy(mtu = "1500"),
            )
        }
        expectLinkFailure(TotsErrorMessages.FORM_WEBRTC_PORT) {
            TotsFormMapper.buildLink(
                Protocol.TOTS_VB_CHAT, peer, turnPort, password, state.copy(webrtcPort = "70000"),
            )
        }
        expectLinkFailure(TotsErrorMessages.FORM_WB_SAME) {
            TotsFormMapper.buildLink(
                Protocol.TOTS_VB_CHAT,
                peer,
                turnPort,
                password,
                state.copy(wbClientUserId = "same", wbServerUserId = "same"),
            )
        }
    }

    @Test
    fun editPreservesProviderExtrasAndCanDropMax() {
        val wbConfig = baseConfig()
            .put("provider", "wb-chat")
            .put(
                "provider_data",
                JSONObject().put(
                    "wb-chat",
                    JSONObject()
                        .put("client_user_id", "wb-client-0001")
                        .put("server_user_id", "wb-server-0002")
                        .put("lanes", 8)
                        .put("lane_workers", 2),
                ),
            )
        val wbBase = TotsLinkParser.parse(encode(wbConfig))
        val wbSeed = TotsFormMapper.fromStoredConfig(wbBase.encodeUri(), Protocol.TOTS_VB_CHAT)!!
        val wbRebuilt = TotsFormMapper.buildLink(
            Protocol.TOTS_VB_CHAT,
            wbSeed.host,
            wbSeed.port,
            wbSeed.secret,
            wbSeed.state,
            base = wbBase,
        )
        val wb = TotsLinkParser.parse(wbRebuilt).providerData.getJSONObject("wb-chat")
        assertEquals(8, wb.getInt("lanes"))
        assertEquals(2, wb.getInt("lane_workers"))
        assertEquals("wb-client-0001", wb.getString("client_user_id"))
        assertEquals("wb-server-0002", wb.getString("server_user_id"))

        val maxBase = TotsLinkParser.parse(fixture("vk_workspace_max"))
        val maxSeed = TotsFormMapper.fromStoredConfig(maxBase.encodeUri(), Protocol.TOTS_VK_WORKSPACE_MAX)!!
        val workspaceOnly = TotsFormMapper.buildLink(
            Protocol.TOTS_VK_WORKSPACE_MAX,
            maxSeed.host,
            maxSeed.port,
            maxSeed.secret,
            maxSeed.state.copy(workspaceMode = TotsWorkspaceMode.WORKSPACE),
            base = maxBase,
        )
        val parsed = TotsLinkParser.parse(workspaceOnly)
        assertEquals("vk-workspace", parsed.provider)
        assertEquals(setOf("vk-workspace"), parsed.providers)
        assertTrue(TotsEffectiveConfigBuilder.build(parsed, TotsVariant.VK_WORKSPACE_MAX).providers == listOf("vk-workspace"))
    }

    @Test
    fun defaultStateUsesValidUuidAndSafeWorkspaceMode() {
        val wb = TotsFormMapper.defaultState(Protocol.TOTS_VB_CHAT, maxBound = false)
        assertNotNull(UUID.fromString(wb.deviceId))
        assertEquals("7800", wb.webrtcPort)
        assertEquals("1200", wb.mtu)
        assertEquals(
            TotsWorkspaceMode.WORKSPACE,
            TotsFormMapper.defaultState(Protocol.TOTS_VK_WORKSPACE_MAX, maxBound = false).workspaceMode,
        )
        assertEquals(
            TotsWorkspaceMode.WORKSPACE_MAX,
            TotsFormMapper.defaultState(Protocol.TOTS_VK_WORKSPACE_MAX, maxBound = true).workspaceMode,
        )
    }

    @Test
    fun uppercaseTotsSchemeParsesLikeLowercase() {
        val built = TotsFormMapper.buildLink(
            Protocol.TOTS_VB_CHAT, peer, turnPort, password, wbState(),
        )
        val upper = "TOTS://" + built.removePrefix("tots://")
        val parsed = TotsLinkParser.parse(upper)
        assertEquals(peer, parsed.peer)
        assertNotNull(TotsFormMapper.fromStoredConfig(upper, Protocol.TOTS_VB_CHAT))
        val viaLinkParser = LinkParser.parseDetailed(upper)
        assertTrue(viaLinkParser is LinkParseResult.Valid)
        assertEquals(Protocol.TOTS_VB_CHAT, (viaLinkParser as LinkParseResult.Valid).parsed.protocol)
    }

    @Test
    fun singleProviderWeightsRejectWrongSumWithSumError() {
        val built = TotsFormMapper.buildLink(
            Protocol.TOTS_VK_WORKSPACE_MAX,
            peer,
            turnPort,
            password,
            workspaceState(TotsWorkspaceMode.WORKSPACE),
        )
        val link = TotsLinkParser.parse(built)
        try {
            TotsEffectiveConfigBuilder.build(
                link,
                TotsVariant.VK_WORKSPACE_MAX,
                weights = mapOf("vk-workspace" to 50),
            )
            fail("Ожидалась ошибка суммы долей")
        } catch (e: TotsLinkException) {
            assertEquals(TotsErrorMessages.WEIGHTS_SUM, e.message)
        }
        try {
            TotsEffectiveConfigBuilder.build(
                link,
                TotsVariant.VK_WORKSPACE_MAX,
                weights = mapOf("max" to 100),
            )
            fail("Ожидалась ошибка провайдера")
        } catch (e: TotsLinkException) {
            assertEquals(TotsErrorMessages.WEIGHTS_PROVIDER, e.message)
        }
        val effective = TotsEffectiveConfigBuilder.build(
            link,
            TotsVariant.VK_WORKSPACE_MAX,
            weights = mapOf("vk-workspace" to 100),
        )
        assertEquals(mapOf("vk-workspace" to 100), effective.weights)
    }

    @Test
    fun storedJsonLegacyConfigPrefillsForm() {
        val legacy = JSONObject()
            .put("host", peer)
            .put("port", turnPort)
            .put("note", "")
            .put("secret", password)
            .toString()
        val seed = TotsFormMapper.fromStoredConfig(legacy, Protocol.TOTS_VB_CHAT)!!
        assertEquals(peer, seed.host)
        assertEquals(turnPort, seed.port)
        assertEquals(password, seed.secret)
        assertNotNull(UUID.fromString(seed.state.deviceId))
    }

    private fun expectLinkFailure(message: String, block: () -> Unit) {
        try {
            block()
            fail("Ожидалась ошибка ToTS: $message")
        } catch (e: TotsLinkException) {
            assertEquals(message, e.message)
        }
    }
}
