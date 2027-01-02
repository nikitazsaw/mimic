package app.mimic.vpn.core.tots

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

class TotsLaunchSpecTest {

    private fun link(): TotsLink {
        val obj = JSONObject()
            .put("version", 1)
            .put("peer", "203.0.113.10")
            .put("webrtc_port", 7800)
            .put("turn_port", 7801)
            .put("password", "test-password-123")
            .put("device_id", "11111111-2222-3333-4444-555555555555")
            .put("provider", "vk-workspace")
            .put("provider_data", JSONObject().put("vk-workspace", JSONObject()).put("max", JSONObject()))
            .put("mtu", 1200)
        val uri = "tots://" + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(obj.toString().toByteArray(Charsets.UTF_8))
        return TotsLinkParser.parse(uri)
    }

    private fun effective(): TotsEffectiveConfig =
        TotsEffectiveConfigBuilder.build(link(), TotsVariant.VK_WORKSPACE_MAX, maxGroupId = "-99")

    @Test
    fun buildsCanonicalArgv() {
        val config = effective()
        val spec = TotsLaunchSpecBuilder.build(
            binaryPath = "/data/app/libtots.so",
            socketName = "mimic-tots-0123456789abcdef",
            config = config,
            workers = 12,
            maxTurnFile = File("/data/user/0/app.mimic.vpn/files/tots/max-turn.json"),
        )
        val argv = spec.argv
        assertEquals("/data/app/libtots.so", argv[0])
        assertEquals("--config", argv[1])
        assertEquals(config.uri, argv[2])
        assertEquals("--n", argv[3])
        assertEquals("12", argv[4])
        assertEquals("--workers_percent", argv[5])
        assertEquals(
            mapOf("vk-workspace" to 50, "max" to 50),
            JSONObject(argv[6]).let { json ->
                json.keys().asSequence().associateWith { json.getInt(it) }
            },
        )
        assertTrue(argv.contains("--relay-only"))
        val socketIndex = argv.indexOf("--tun-fd-socket")
        assertEquals("mimic-tots-0123456789abcdef", argv[socketIndex + 1])
        assertTrue(argv.contains("--no-egress-pinning"))
        assertEquals(
            File("/data/user/0/app.mimic.vpn/files/tots/max-turn.json").absolutePath,
            spec.env[TotsLaunchSpecBuilder.ENV_MAX_TURN_FILE],
        )
        assertFalse(spec.env.containsKey(TotsLaunchSpecBuilder.ENV_WB_CHAT_SESSION_FILE))
        assertEquals(setOf(TotsLaunchSpecBuilder.ENV_MAX_TURN_FILE), spec.env.keys)
    }

    @Test
    fun clampsWorkersAndHidesSecretsInRedactedArgs() {
        val spec = TotsLaunchSpecBuilder.build(
            binaryPath = "/bin/libtots.so",
            socketName = "mimic-tots-abc",
            config = effective(),
            workers = 1000,
        )
        assertEquals("256", spec.argv[spec.argv.indexOf("--n") + 1])
        val redacted = spec.redactedArgs().joinToString(" ")
        assertTrue(redacted.contains("--config [hidden]"))
        assertFalse(redacted.contains("tots://"))
    }

    @Test
    fun probeModeOmitsSocketAndSetsNoEnv() {
        val spec = TotsLaunchSpecBuilder.build(
            binaryPath = "/bin/libtots.so",
            socketName = "mimic-tots-abc",
            config = effective(),
            workers = 1,
            probeOnly = true,
        )
        assertTrue(spec.argv.contains("--probe-only"))
        assertFalse(spec.argv.contains("--tun-fd-socket"))
        assertTrue(spec.env.isEmpty())
    }

    @Test
    fun wbChatPassesSessionFileAnd100Percent() {
        val obj = JSONObject()
            .put("version", 1)
            .put("peer", "203.0.113.10")
            .put("webrtc_port", 7800)
            .put("turn_port", 7801)
            .put("password", "test-password-123")
            .put("device_id", "11111111-2222-3333-4444-555555555555")
            .put("provider", "wb-chat")
            .put(
                "provider_data",
                JSONObject().put(
                    "wb-chat",
                    JSONObject().put("client_user_id", "c-1").put("server_user_id", "s-2"),
                ),
            )
            .put("mtu", 1200)
        val uri = "tots://" + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(obj.toString().toByteArray(Charsets.UTF_8))
        val config = TotsEffectiveConfigBuilder.build(TotsLinkParser.parse(uri), TotsVariant.WB_CHAT)
        val spec = TotsLaunchSpecBuilder.build(
            binaryPath = "/bin/libtots.so",
            socketName = "mimic-tots-abc",
            config = config,
            workers = 10,
            wbSessionFile = File("/data/files/tots/wb-session.json"),
        )
        assertEquals("100", JSONObject(spec.argv[spec.argv.indexOf("--workers_percent") + 1]).getInt("wb-chat").toString())
        assertEquals(
            File("/data/files/tots/wb-session.json").absolutePath,
            spec.env[TotsLaunchSpecBuilder.ENV_WB_CHAT_SESSION_FILE],
        )
        assertFalse(spec.env.containsKey(TotsLaunchSpecBuilder.ENV_MAX_TURN_FILE))
        assertEquals(setOf(TotsLaunchSpecBuilder.ENV_WB_CHAT_SESSION_FILE), spec.env.keys)
    }
}
