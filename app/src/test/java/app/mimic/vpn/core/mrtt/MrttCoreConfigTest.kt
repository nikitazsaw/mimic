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

    @Test
    fun teamsProviderEnablesTeamsFlagAndKeepsWorkers() {
        val built = MrttCoreConfig.build(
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
    }

    @Test
    fun vkWithoutBindingOrServerAccessRequiresAccount() {
        val error = runCatching {
            MrttCoreConfig.build(baseConfig(), deviceId = "device-1", turnAccount = null)
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(MrttErrorMessages.ACCOUNT_REQUIRED, error?.message)

        val disabled = runCatching {
            MrttCoreConfig.build(baseConfig().copy(useServer = false), deviceId = "device-1", turnAccount = null)
        }.exceptionOrNull()
        assertTrue(disabled is IllegalStateException)
        assertEquals(MrttErrorMessages.ACCOUNT_REQUIRED, disabled?.message)
    }

    @Test
    fun workersAreClampedToCoreLimit() {
        val high = MrttCoreConfig.build(baseConfig(provider = "teams").copy(workers = 500), "d", null)
        assertEquals(MrttConfig.MAX_WORKERS, high.getInt("workers"))
        val low = MrttCoreConfig.build(baseConfig(provider = "teams").copy(workers = 0), "d", null)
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
        val built = MrttCoreConfig.build(config, deviceId = "d", turnAccount = null)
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
        val built = MrttCoreConfig.build(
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
        val built = MrttCoreConfig.build(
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
            MrttCoreConfig.build(baseConfig().copy(server = ""), "d", null)
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(MrttErrorMessages.SERVER_REQUIRED, error?.message)
    }
}
