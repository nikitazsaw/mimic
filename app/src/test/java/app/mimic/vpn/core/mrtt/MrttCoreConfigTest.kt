package app.mimic.vpn.core.mrtt

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class MrttCoreConfigTest {

    private val pin = "sha256/" + Base64.getEncoder().encodeToString(ByteArray(32))
    private val grant = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { 7 })

    private fun serverAccess(): String = JSONObject()
        .put("pin", pin)
        .put("dk", "0123456789abcdef")
        .put("dns", "dns.mrtt.example.com")
        .toString()

    private fun baseConfig(provider: String = "vk"): MrttConfig = MrttConfig(
        name = "MRTT",
        server = "mrtt.example.com",
        serverPort = 46000,
        password = "hunter2-pass",
        provider = provider,
    )

    private fun build(
        config: MrttConfig,
        deviceId: String,
        turnAccount: JSONObject?,
        resolvers: List<String> = listOf("10.0.0.1:53"),
    ): JSONObject = MrttCoreConfig.build(
        config = config,
        deviceId = deviceId,
        turnAccount = turnAccount,
        socksPort = 1080,
        udpPort = 1081,
        socksUser = "mimic-user",
        socksPassword = "mimic-pass",
        resolvers = resolvers,
    )

    @Test
    fun teamsProviderEnablesTeamsFlagAndKeepsWorkers() {
        val built = build(
            config = baseConfig(provider = "teams").copy(workers = 12),
            deviceId = "device-1",
            turnAccount = null,
        )
        assertTrue(built.getBoolean("teams"))
        assertEquals(12, built.getInt("workers"))
        assertEquals("mrtt.example.com:46000", built.getString("peer"))
        assertEquals("device-1", built.getString("device_id"))
        assertEquals("hunter2-pass", built.getString("password"))
        assertFalse(built.has("binding"))
        assertFalse(built.has("turn_account"))
        assertEquals("127.0.0.1:1080", built.getString("socks"))
        assertEquals("127.0.0.1:1081", built.getString("listen"))
        assertEquals("mimic-user", built.getString("socks_user"))
        assertEquals("mimic-pass", built.getString("socks_pass"))
        assertEquals("10.0.0.1:53", built.getJSONArray("network_dns").getString(0))
        assertTrue(built.has("custom_turn_ips"))
        assertEquals("", built.getString("custom_turn_ips"))
        assertTrue(built.has("diag_key"))
        assertEquals("", built.getString("diag_key"))
    }

    @Test
    fun customTurnIpsDiagKeyAndProfileDeviceIdReachCore() {
        val built = build(
            config = baseConfig(provider = "teams").copy(
                customTurnIps = "1.2.3.4,5.6.7.8",
                diagKey = "diag-key-1",
                deviceId = "profile-device",
            ),
            deviceId = "installation-device",
            turnAccount = null,
        )
        assertEquals("1.2.3.4,5.6.7.8", built.getString("custom_turn_ips"))
        assertEquals("diag-key-1", built.getString("diag_key"))
        assertEquals("profile-device", built.getString("device_id"))
    }

    @Test
    fun vkWithoutBindingOrServerAccessRequiresAccount() {
        val error = runCatching {
            build(baseConfig(), deviceId = "device-1", turnAccount = null)
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(MrttErrorMessages.ACCOUNT_REQUIRED, error?.message)

        val disabled = runCatching {
            build(baseConfig().copy(useServer = false), deviceId = "device-1", turnAccount = null)
        }.exceptionOrNull()
        assertTrue(disabled is IllegalStateException)
        assertEquals(MrttErrorMessages.ACCOUNT_REQUIRED, disabled?.message)
    }

    @Test
    fun workersAreClampedToCoreLimit() {
        val high = build(baseConfig(provider = "teams").copy(workers = 500), "d", null)
        assertEquals(MrttConfig.MAX_WORKERS, high.getInt("workers"))
        val low = build(baseConfig(provider = "teams").copy(workers = 0), "d", null)
        assertEquals(1, low.getInt("workers"))
    }

    @Test
    fun workersAreClampedToBindingGrantLimit() {
        val binding = JSONObject()
            .put("provider", "vk")
            .put("peer", "mrtt.example.com:46000")
            .put("url", "https://mrtt.example.com:56002/api/turn-binding")
            .put("grant", grant)
            .put("workers", 4)
            .put("pin", pin)
            .put("dns", "")
            .put("dk", "")
            .toString()
        val config = baseConfig().copy(binding = binding, workers = 20)
        assertNull(config.validationError())
        val built = build(config, deviceId = "d", turnAccount = null)
        assertEquals(4, built.getInt("workers"))
        assertEquals("mrtt.example.com:46000", built.getString("peer"))
        val builtBinding = built.getJSONObject("binding")
        assertEquals("vk", builtBinding.getString("provider"))
        assertEquals(pin, builtBinding.getString("pin"))
        assertEquals(grant, builtBinding.getString("grant"))
        assertEquals("https://mrtt.example.com:56002/api/turn-binding", builtBinding.getString("url"))
    }

    @Test
    fun serverAccessBuildsBindingAndClampsWorkersToMax() {
        val built = build(
            baseConfig().copy(serverAccess = serverAccess(), workers = 250),
            deviceId = "d",
            turnAccount = null,
        )
        assertEquals(MrttConfig.MAX_WORKERS, built.getInt("workers"))
        val binding = built.getJSONObject("binding")
        assertEquals("vk", binding.getString("provider"))
        assertEquals("https://mrtt.example.com:56002/api/turn-binding", binding.getString("url"))
        assertEquals(MrttConfig.bindingGrant("vk", "hunter2-pass"), binding.getString("grant"))
        assertEquals("0123456789abcdef", binding.getString("dk"))
        assertEquals("dns.mrtt.example.com", binding.getString("dns"))
        assertFalse(built.has("teams"))
        assertFalse(built.has("turn_account"))
    }

    @Test
    fun turnAccountIsUsedWhenServerAccessIsDisabled() {
        val account = JSONObject().put("user_id", "42")
        val built = build(
            baseConfig().copy(useServer = false, workers = 250),
            deviceId = "d",
            turnAccount = account,
        )
        assertEquals("42", built.getJSONObject("turn_account").getString("user_id"))
        assertEquals(MrttConfig.MAX_WORKERS, built.getInt("workers"))
        assertFalse(built.has("binding"))
        assertFalse(built.has("teams"))
    }

    @Test
    fun invalidProfileThrowsValidationError() {
        val error = runCatching {
            build(baseConfig().copy(server = ""), "d", null)
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(MrttErrorMessages.SERVER_REQUIRED, error?.message)
    }
}
