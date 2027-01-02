package app.mimic.vpn.ui.data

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
import app.mimic.vpn.core.rovs.RovsErrorMessages
import app.mimic.vpn.ui.AddField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RovsFormMapperTest {

    private val hashA = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
    private val hashB = "11223344556677889900aabbccddeeff"

    @Test
    fun parseHashesAcceptsLinksAndRawValues() {
        val result = RovsFormMapper.parseHashes(
            "https://vk.com/call/join/$hashA?ref=1\n$hashB, https://m.vk.com/call/join/$hashA",
        )
        assertNull(result.error)
        assertEquals(listOf(hashA, hashB), result.hashes)
    }

    @Test
    fun parseHashesRejectsEmptyShortAndTooMany() {
        assertEquals(RovsErrorMessages.HASH_REQUIRED, RovsFormMapper.parseHashes("   ").error)
        assertEquals(RovsFormMapper.ERR_HASH_SHORT, RovsFormMapper.parseHashes("short-hash").error)
        val seven = (1..7).joinToString("\n") { index ->
            index.toString().padStart(16, '0')
        }
        assertEquals(RovsFormMapper.ERR_HASH_TOO_MANY, RovsFormMapper.parseHashes(seven).error)
    }

    @Test
    fun toConfigMapsWorkspaceProviderAndClearsHashes() {
        val rovs = RovsFormState(
            provider = RovsProvider.VK_WORKSPACE,
            hashes = hashA,
            workers = 35,
            obfs = RovsObfs.VIDEO,
            turnTransport = RovsTurnTransport.TCP_TLS,
            srtpMode = RovsSrtpMode.DTLS_SRTP,
            fingerprint = RovsFingerprint.EDGE,
            clientIds = "  ",
            captchaMode = RovsCaptchaMode.RJS,
            turnHost = " turn.example ",
            turnPort = "3478",
            customTurnIps = " 1.2.3.4 ",
            domainEnabled = true,
            domainWhitelist = true,
            directDomains = " example.com ",
            ipEnabled = true,
            ipWhitelist = true,
            directIps = " 10.0.0.1 ",
        )
        val config = RovsFormMapper.toConfig(
            host = " 203.0.113.7 ",
            port = "46000",
            password = " s3cret ",
            rovs = rovs,
        )
        assertEquals("203.0.113.7", config.host)
        assertEquals(46000, config.peerPort)
        assertEquals("s3cret", config.password)
        assertEquals(RovsProvider.VK_WORKSPACE, config.provider)
        assertTrue(config.hashes.isEmpty())
        assertNull(config.vkAccessToken)
        assertEquals(40, config.workers)
        assertEquals(RovsObfs.VIDEO, config.obfs)
        assertEquals(RovsTurnTransport.TCP_TLS, config.turnTransport)
        assertEquals(RovsSrtpMode.DTLS_SRTP, config.srtpMode)
        assertEquals(RovsFingerprint.EDGE, config.fingerprint)
        assertEquals(RovsConfig.DEFAULT_CLIENT_IDS, config.clientIds)
        assertEquals(RovsCaptchaMode.RJS, config.captchaMode)
        assertEquals("turn.example", config.turnHost)
        assertEquals(3478, config.turnPort)
        assertEquals("1.2.3.4", config.customTurnIps)
        assertEquals(
            DomainRouting(
                enabled = true,
                whitelist = true,
                excludeRuZones = false,
                templateDomains = false,
                directDomains = "example.com",
            ),
            config.domainRouting,
        )
        assertEquals(IpRouting(enabled = true, whitelist = true, directIps = "10.0.0.1"), config.ipRouting)
        assertNull(config.validationError())
    }

    @Test
    fun toConfigMapsCallsProviderWithHashes() {
        val rovs = RovsFormState(
            provider = RovsProvider.VK_CALLS,
            hashes = "https://vk.com/call/join/$hashA\n$hashB",
            workers = 150,
        )
        val config = RovsFormMapper.toConfig("203.0.113.7", "46000", "pw", rovs)
        assertEquals(RovsProvider.VK_CALLS, config.provider)
        assertEquals(listOf(hashA, hashB), config.hashes)
        assertEquals(100, config.workers)
        assertNull(config.validationError())
    }

    @Test
    fun toConfigPreservesBaseFieldsForSameProvider() {
        val base = RovsConfig(
            host = "203.0.113.7",
            peerPort = 46000,
            password = "old",
            provider = RovsProvider.VK_CALLS,
            hashes = listOf(hashA),
            vkAccessToken = "token",
            workers = 20,
            vkHashMode = RovsVkHashMode.AUTO_JS,
            vkAuthMode = RovsVkAuthMode.AUTO_JS,
            generationId = 7L,
            sessionSalt = "salt",
            domainRouting = DomainRouting(enabled = true, domainFiles = listOf("ru.lst")),
        )
        val rovs = RovsFormMapper.fromConfig(base).copy(hashes = hashB, workers = 30)
        val updated = RovsFormMapper.toConfig(base.host, base.peerPort.toString(), "new", rovs, base)
        assertEquals(listOf(hashB), updated.hashes)
        assertEquals(30, updated.workers)
        assertEquals("token", updated.vkAccessToken)
        assertEquals(RovsVkHashMode.AUTO_JS, updated.vkHashMode)
        assertEquals(RovsVkAuthMode.AUTO_JS, updated.vkAuthMode)
        assertEquals(7L, updated.generationId)
        assertEquals("salt", updated.sessionSalt)
        assertEquals(listOf("ru.lst"), updated.domainRouting.domainFiles)
        assertEquals("new", updated.password)

        val switched = RovsFormMapper.toConfig(
            base.host,
            base.peerPort.toString(),
            "new",
            rovs.copy(provider = RovsProvider.VK_WORKSPACE),
            base,
        )
        assertNull(switched.vkAccessToken)
        assertEquals(RovsVkHashMode.MANUAL, switched.vkHashMode)
        assertEquals(RovsVkAuthMode.VKCALLS, switched.vkAuthMode)
        assertTrue(switched.hashes.isEmpty())
    }

    @Test
    fun fromConfigRestoresFormFields() {
        val config = RovsConfig(
            host = "203.0.113.7",
            peerPort = 46000,
            password = "pw",
            provider = RovsProvider.VK_CALLS,
            hashes = listOf(hashA, hashB),
            workers = 50,
            obfs = RovsObfs.AUDIO,
            turnTransport = RovsTurnTransport.TCP_TLS,
            srtpMode = RovsSrtpMode.WRAP_SRTP,
            fingerprint = RovsFingerprint.SAFARI,
            clientIds = "1,2",
            captchaMode = RovsCaptchaMode.WV,
            turnHost = "turn.example",
            turnPort = 443,
            customTurnIps = "1.2.3.4,5.6.7.8",
            domainRouting = DomainRouting(
                enabled = true,
                excludeRuZones = true,
                templateDomains = true,
                directDomains = "example.com",
            ),
            ipRouting = IpRouting(enabled = true, whitelist = true, directIps = "10.0.0.0/8"),
        )
        val form = RovsFormMapper.fromConfig(config)
        assertEquals(RovsProvider.VK_CALLS, form.provider)
        assertEquals("$hashA\n$hashB", form.hashes)
        assertEquals(50, form.workers)
        assertFalse(form.advancedOpen)
        assertEquals(RovsObfs.AUDIO, form.obfs)
        assertEquals(RovsTurnTransport.TCP_TLS, form.turnTransport)
        assertEquals(RovsSrtpMode.WRAP_SRTP, form.srtpMode)
        assertEquals(RovsFingerprint.SAFARI, form.fingerprint)
        assertEquals("1,2", form.clientIds)
        assertEquals(RovsCaptchaMode.WV, form.captchaMode)
        assertEquals("turn.example", form.turnHost)
        assertEquals("443", form.turnPort)
        assertEquals("1.2.3.4,5.6.7.8", form.customTurnIps)
        assertTrue(form.domainEnabled)
        assertTrue(form.domainExcludeRu)
        assertTrue(form.domainTemplate)
        assertEquals("example.com", form.directDomains)
        assertTrue(form.ipEnabled)
        assertTrue(form.ipWhitelist)
        assertEquals("10.0.0.0/8", form.directIps)
    }

    @Test
    fun validateReturnsFieldErrors() {
        val workspace = RovsFormState(provider = RovsProvider.VK_WORKSPACE)
        val ok = RovsFormMapper.validate("203.0.113.7", "46000", "pw", workspace)
        assertTrue(ok.isEmpty())

        val missing = RovsFormMapper.validate("", "", "", workspace)
        assertEquals(RovsFormMapper.ERR_HOST_EMPTY, missing[AddField.HOST])
        assertEquals(RovsFormMapper.ERR_PORT_EMPTY, missing[AddField.PORT])
        assertEquals(RovsErrorMessages.PASSWORD_REQUIRED, missing[AddField.SECRET])

        val invalidHost = RovsFormMapper.validate("localhost", "70000", "pass word", workspace)
        assertEquals(RovsFormMapper.ERR_HOST_INVALID, invalidHost[AddField.HOST])
        assertEquals(RovsFormMapper.ERR_PORT_RANGE, invalidHost[AddField.PORT])
        assertEquals(RovsFormMapper.ERR_PASSWORD_INVALID_CHARS, invalidHost[AddField.SECRET])

        val spaces = RovsFormMapper.validate("bad host", "46000", "pw", workspace)
        assertEquals(RovsFormMapper.ERR_HOST_SPACES, spaces[AddField.HOST])

        val longPassword = RovsFormMapper.validate("203.0.113.7", "46000", "x".repeat(129), workspace)
        assertEquals(RovsFormMapper.ERR_PASSWORD_TOO_LONG, longPassword[AddField.SECRET])

        val calls = RovsFormState(provider = RovsProvider.VK_CALLS, hashes = "", turnPort = "99999")
        val callsErrors = RovsFormMapper.validate("203.0.113.7", "46000", "pw", calls)
        assertEquals(RovsErrorMessages.HASH_REQUIRED, callsErrors[AddField.HASHES])
        assertEquals(RovsFormMapper.ERR_TURN_PORT, callsErrors[AddField.TURN_PORT])
        assertNotNull(callsErrors[AddField.HASHES])
    }

    @Test
    fun validateAllowsEmptyHashesForAutoJsTokenProfile() {
        val link = app.mimic.vpn.core.rovs.RovsLinkParser.parse(
            "rovs://connect?v=2&host=203.0.113.7&peer=46000&password=pw&token=abcdef0123456789",
        ).getOrThrow()
        val base = link.toConfig()
        val form = RovsFormMapper.fromConfig(base)
        assertTrue(form.hashes.isEmpty())
        // Без сохранённой конфигурации пустые хеши — ошибка.
        assertEquals(
            RovsErrorMessages.HASH_REQUIRED,
            RovsFormMapper.validate("203.0.113.7", "46000", "pw", form)[AddField.HASHES],
        )
        // С base (auto_js + токен) форма сохраняется, токен переносится в конфиг.
        assertTrue(RovsFormMapper.validate("203.0.113.7", "46000", "pw", form, base).isEmpty())
        val saved = RovsFormMapper.toConfig("203.0.113.7", "46000", "pw", form, base)
        assertEquals("abcdef0123456789", saved.vkAccessToken)
        assertEquals(RovsVkHashMode.AUTO_JS, saved.vkHashMode)
        assertNull(saved.validationError())
    }

    @Test
    fun tokenLinkConfigUsesAutoJsMode() {
        val link = app.mimic.vpn.core.rovs.RovsLinkParser.parse(
            "rovs://connect?v=2&host=203.0.113.7&peer=46000&password=pw&token=abcdef0123456789",
        ).getOrThrow()
        val config = link.toConfig()
        assertEquals("abcdef0123456789", config.vkAccessToken)
        assertEquals(RovsVkHashMode.AUTO_JS, config.vkHashMode)
        assertEquals(RovsVkAuthMode.AUTO_JS, config.vkAuthMode)
        assertNull(config.validationError())
        assertEquals(RovsVkAuthMode.AUTO_JS, config.effectiveVkAuthMode())
        assertEquals(RovsVkHashMode.AUTO_JS, config.effectiveVkHashMode())
    }
}
