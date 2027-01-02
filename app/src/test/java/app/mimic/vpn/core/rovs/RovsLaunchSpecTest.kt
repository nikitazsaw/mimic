package app.mimic.vpn.core.rovs

import app.mimic.vpn.core.model.DomainRouting
import app.mimic.vpn.core.model.IpRouting
import app.mimic.vpn.core.model.RovsCaptchaMode
import app.mimic.vpn.core.model.RovsConfig
import app.mimic.vpn.core.model.RovsFingerprint
import app.mimic.vpn.core.model.RovsObfs
import app.mimic.vpn.core.model.RovsProvider
import app.mimic.vpn.core.model.RovsSrtpMode
import app.mimic.vpn.core.model.RovsTurnTransport
import app.mimic.vpn.core.model.RovsVkAuthMode
import app.mimic.vpn.core.model.RovsVkHashMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RovsLaunchSpecTest {

    private val binary = "/data/app/app.mimic.vpn/lib/arm64/librovs.so"
    private val nativeDir = "/data/app/app.mimic.vpn/lib/arm64"
    private val socket = "mimic-rvs-0123456789abcdef"

    private fun baseConfig(
        provider: RovsProvider = RovsProvider.VK_CALLS,
        password: String = "s3cret+pw",
        hashes: List<String> = listOf(
            "a1b2c3d4e5f60718293a4b5c6d7e8f90",
            "11223344556677889900aabbccddeeff",
        ),
    ) = RovsConfig(
        host = "203.0.113.7",
        peerPort = 46000,
        password = password,
        provider = provider,
        hashes = hashes,
    )

    private fun assertPair(argv: List<String>, flag: String, value: String) {
        val index = argv.indexOf(flag)
        assertTrue("В argv нет флага $flag: $argv", index >= 0)
        assertEquals("Значение флага $flag", value, argv.getOrNull(index + 1))
    }

    @Test
    fun mapsAllFieldsToArgvAndEnv() {
        val config = RovsConfig(
            host = "203.0.113.7",
            peerPort = 46000,
            password = "s3cret+pw",
            provider = RovsProvider.VK_CALLS,
            hashes = listOf(
                "a1b2c3d4e5f60718293a4b5c6d7e8f90",
                "11223344556677889900aabbccddeeff",
            ),
            workers = 30,
            obfs = RovsObfs.AUDIO,
            turnTransport = RovsTurnTransport.TCP_TLS,
            srtpMode = RovsSrtpMode.WRAP_SRTP,
            fingerprint = RovsFingerprint.CHROME,
            clientIds = "1,2",
            captchaMode = RovsCaptchaMode.RJS,
            turnHost = "turn.example.test",
            turnPort = 443,
            customTurnIps = "1.2.3.4,5.6.7.8",
            domainRouting = DomainRouting(
                enabled = true,
                whitelist = false,
                excludeRuZones = true,
                templateDomains = true,
                directDomains = "ya.ru,vk.com",
                domainFiles = listOf("/data/user/0/app.mimic.vpn/files/domains.txt"),
            ),
            ipRouting = IpRouting(enabled = true, whitelist = true, directIps = "10.0.0.1"),
            vkHashMode = RovsVkHashMode.MANUAL,
            vkAuthMode = RovsVkAuthMode.LEGACY,
            generationId = 42L,
            sessionSalt = "salt-value",
        )
        val spec = RovsLaunchSpec.build(config, socket, binary, nativeDir)
        val argv = spec.argv

        assertEquals(binary, argv.first())
        assertPair(argv, "--peer", "203.0.113.7:46000")
        assertPair(argv, "--provider", "vk_calls")
        assertPair(argv, "-n", "30")
        assertPair(argv, "--tun-uds", socket)
        assertPair(argv, "--vk-hash-mode", "manual")
        assertPair(argv, "--vk-auth-mode", "legacy")
        assertPair(argv, "--obfs", "audio")
        assertPair(argv, "--turn-transport", "tcp_tls")
        assertPair(argv, "--srtp-mode", "wrap-srtp")
        assertPair(argv, "--fingerprint", "chrome")
        assertPair(argv, "--client-ids", "1,2")
        assertPair(argv, "--captcha-mode", "rjs")
        assertPair(
            argv,
            "--vk",
            "a1b2c3d4e5f60718293a4b5c6d7e8f90,11223344556677889900aabbccddeeff",
        )
        assertPair(argv, "--turn", "turn.example.test")
        assertPair(argv, "--port", "443")
        assertPair(argv, "--custom-turn-ips", "1.2.3.4,5.6.7.8")
        assertTrue(argv.contains("--domain-routing"))
        assertTrue(argv.contains("--exclude-ru-zones"))
        assertTrue(argv.contains("--template-domains"))
        assertFalse(argv.contains("--domain-whitelist"))
        assertPair(argv, "--domains-file", "/data/user/0/app.mimic.vpn/files/domains.txt")
        assertPair(argv, "--direct-domains", "ya.ru,vk.com")
        assertTrue(argv.contains("--ip-routing"))
        assertTrue(argv.contains("--ip-whitelist"))
        assertPair(argv, "--direct-ips", "10.0.0.1")
        assertPair(argv, "--gen", "42")
        assertPair(argv, "--salt", "salt-value")

        assertTrue("Пароль не должен попадать в argv", argv.none { it.contains("s3cret") })
        assertTrue(argv.none { it == "--password" })
        assertEquals("s3cret+pw", spec.env["ROVS_PASSWORD"])
        assertEquals("1", spec.env["ROVS_EVENTS"])
        assertEquals("2", spec.env["RAYON_NUM_THREADS"])
        assertEquals(nativeDir, spec.env["LD_LIBRARY_PATH"])
        assertEquals(
            setOf("ROVS_PASSWORD", "ROVS_EVENTS", "RAYON_NUM_THREADS", "LD_LIBRARY_PATH"),
            spec.env.keys,
        )
    }

    @Test
    fun workspaceOmitsVkHashesAndForcesVkcallsAuth() {
        val config = baseConfig(provider = RovsProvider.VK_WORKSPACE).copy(
            vkAuthMode = RovsVkAuthMode.AUTO_JS,
            vkHashMode = RovsVkHashMode.AUTO_JS,
        )
        val argv = RovsLaunchSpec.build(config, socket, binary, nativeDir).argv
        assertPair(argv, "--provider", "vk_workspace")
        assertPair(argv, "--vk-auth-mode", "vkcalls")
        assertPair(argv, "--vk-hash-mode", "manual")
        assertFalse(argv.contains("--vk"))
        assertPair(argv, "-n", "10")
    }

    @Test
    fun vkCallsRequiresHashesInValidation() {
        val config = baseConfig(hashes = emptyList())
        assertEquals(RovsErrorMessages.HASH_REQUIRED, config.validationError())
    }

    @Test
    fun hashesAreTruncatedToSix() {
        val hashes = (1..8).map { "hash%02d_0123456789abcdef".format(it) }
        val config = baseConfig(hashes = hashes)
        val argv = RovsLaunchSpec.build(config, socket, binary, nativeDir).argv
        val index = argv.indexOf("--vk")
        assertTrue(index >= 0)
        val passed = argv[index + 1].split(",")
        assertEquals(6, passed.size)
        assertEquals(hashes.take(6), passed)
    }

    @Test
    fun workersNormalizeToStepOfTen() {
        fun workersArg(value: Int): String {
            val argv = RovsLaunchSpec.build(baseConfig().copy(workers = value), socket, binary, nativeDir).argv
            return argv[argv.indexOf("-n") + 1]
        }
        assertEquals("10", workersArg(5))
        assertEquals("10", workersArg(18))
        assertEquals("20", workersArg(20))
        assertEquals("90", workersArg(99))
        assertEquals("100", workersArg(150))
    }

    @Test
    fun ipv6PeerIsBracketed() {
        val config = baseConfig().copy(host = "2001:db8::1", peerPort = 46000)
        val argv = RovsLaunchSpec.build(config, socket, binary, nativeDir).argv
        assertPair(argv, "--peer", "[2001:db8::1]:46000")
    }

    @Test
    fun blankOptionalValuesAreOmitted() {
        val config = baseConfig().copy(
            clientIds = "  ",
            turnHost = null,
            turnPort = null,
            customTurnIps = null,
            generationId = 0L,
            sessionSalt = " ",
        )
        val argv = RovsLaunchSpec.build(config, socket, binary, nativeDir).argv
        assertFalse(argv.contains("--client-ids"))
        assertFalse(argv.contains("--turn"))
        assertFalse(argv.contains("--port"))
        assertFalse(argv.contains("--custom-turn-ips"))
        assertFalse(argv.contains("--gen"))
        assertFalse(argv.contains("--salt"))
        assertFalse(argv.contains("--domain-routing"))
        assertFalse(argv.contains("--ip-routing"))
    }

    @Test
    fun whitelistSuppressesExcludeAndTemplateFlags() {
        val config = baseConfig().copy(
            domainRouting = DomainRouting(
                enabled = true,
                whitelist = true,
                excludeRuZones = true,
                templateDomains = true,
            ),
        )
        val argv = RovsLaunchSpec.build(config, socket, binary, nativeDir).argv
        assertTrue(argv.contains("--domain-routing"))
        assertTrue(argv.contains("--domain-whitelist"))
        assertFalse(argv.contains("--exclude-ru-zones"))
        assertFalse(argv.contains("--template-domains"))
    }

    @Test
    fun buildsVkJsBootstrapLineForAutoJs() {
        val line = RovsLaunchSpec.vkJsBootstrapLine("vk-token-123")
        assertTrue(line.startsWith(RovsLaunchSpec.VK_JS_BOOTSTRAP_PREFIX))
        val encoded = line.removePrefix(RovsLaunchSpec.VK_JS_BOOTSTRAP_PREFIX)
        val json = String(java.util.Base64.getDecoder().decode(encoded), Charsets.UTF_8)
        assertEquals("vk-token-123", org.json.JSONObject(json).getString("token"))
    }

    @Test
    fun autoJsModeKeepsTokenOutOfArgv() {
        val config = baseConfig(hashes = emptyList()).copy(
            vkHashMode = RovsVkHashMode.AUTO_JS,
            vkAuthMode = RovsVkAuthMode.AUTO_JS,
            vkAccessToken = "secret-token-value",
        )
        val spec = RovsLaunchSpec.build(config, socket, binary, nativeDir)
        assertPair(spec.argv, "--vk-hash-mode", "auto_js")
        assertPair(spec.argv, "--vk-auth-mode", "auto_js")
        assertFalse(spec.argv.contains("--vk"))
        assertTrue(spec.argv.none { it.contains("secret-token-value") })
        assertNull(config.validationError())
    }

    @Test
    fun validationRejectsBadConfigs() {
        assertEquals("Недопустимый адрес сервера RoVS", baseConfig().copy(host = "127.0.0.1").validationError())
        assertEquals("Недопустимый адрес сервера RoVS", baseConfig().copy(host = "localhost").validationError())
        assertEquals("Недопустимый порт сервера RoVS", baseConfig().copy(peerPort = 70000).validationError())
        assertEquals(RovsErrorMessages.PASSWORD_REQUIRED, baseConfig(password = " ").validationError())
        assertEquals("Недопустимый порт TURN", baseConfig().copy(turnPort = 0).validationError())
        assertNull(baseConfig().validationError())
        assertNull(baseConfig(provider = RovsProvider.VK_WORKSPACE, hashes = emptyList()).validationError())
        assertNotNull(baseConfig().copy(vkHashMode = RovsVkHashMode.AUTO_JS, hashes = emptyList()).validationError())
    }
}
