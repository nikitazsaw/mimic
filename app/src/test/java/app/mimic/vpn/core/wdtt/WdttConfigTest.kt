package app.mimic.vpn.core.wdtt

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WdttConfigTest {

    private fun base(): JSONObject = JSONObject()
        .put("type", "wdttplus")
        .put("server", "wdtt.example.com")
        .put("password", "s3cret")

    @Test
    fun parsesCaptchaModeFingerprintAndNormalizesSni() {
        val config = WdttConfig.fromJson(
            base()
                .put("captcha_mode", "wv")
                .put("fingerprint", "chrome")
                .put("client_ids", "1,2,3")
                .put("turn_sni", "SNI.Example")
                .put("vkcalls_preflight", false),
        )!!
        assertEquals("wv", config.captchaMode)
        assertEquals("chrome", config.fingerprint)
        assertEquals("1,2,3", config.clientIds)
        assertEquals("sni.example", config.turnSni)
        assertEquals(false, config.vkCallsPreflight)
        assertNull(config.validationError())
    }

    @Test
    fun emptyTurnSniDisablesIt() {
        val config = WdttConfig.fromJson(base().put("turn_sni", ""))!!
        assertEquals("", config.turnSni)
        assertNull(config.validationError())
        val launch = WdttLaunchConfig.build(config, deviceId = "d", deviceInfo = "i")
        assertEquals(-1, launch.args.indexOf("-turn-sni"))
    }

    @Test
    fun stripsVkCallLinksAndDeduplicatesHashes() {
        val config = WdttConfig.fromJson(
            base().put(
                "hashes",
                "https://vk.com/call/join/hash0001a?x=1, hash0002b\nhash0001a",
            ),
        )!!
        assertEquals(listOf("hash0001a", "hash0002b"), config.hashes)
        val array = WdttConfig.fromJson(
            base().put("hashes", org.json.JSONArray().put("hash0001a").put("hash0001a").put("hash0002b")),
        )!!
        assertEquals(listOf("hash0001a", "hash0002b"), array.hashes)
    }

    @Test
    fun rejectsInvalidSniFingerprintCaptchaAndClientIds() {
        assertNull(WdttConfig.fromJson(base().put("turn_sni", "bad host")))
        assertNull(WdttConfig.fromJson(base().put("turn_sni", "localhost")))
        val badFingerprint = WdttConfig.fromJson(base().put("fingerprint", "opera"))!!
        assertEquals(WdttErrorMessages.PROFILE_CORRUPT, badFingerprint.validationError())
        val badCaptcha = WdttConfig.fromJson(base().put("captcha_mode", "hcaptcha"))!!
        assertEquals(WdttErrorMessages.PROFILE_CORRUPT, badCaptcha.validationError())
        val badClients = WdttConfig.fromJson(base().put("client_ids", "abc"))!!
        assertEquals(WdttErrorMessages.PROFILE_CORRUPT, badClients.validationError())
        val badDevice = WdttConfig.fromJson(base().put("device_id", "dev|1"))!!
        assertEquals(WdttErrorMessages.PROFILE_CORRUPT, badDevice.validationError())
    }

    @Test
    fun fromJsonNormalizesWorkersLikeReference() {
        fun workers(requested: Int, maxWorkers: Int? = null): Int {
            val json = base().put("workers", requested)
            if (maxWorkers != null) json.put("max_workers", maxWorkers)
            return WdttConfig.fromJson(json)!!.workers
        }
        assertEquals(18, workers(18))
        assertEquals(18, workers(20))
        assertEquals(9, workers(5))
        assertEquals(108, workers(200))
        assertEquals(27, workers(200, maxWorkers = 27))
        assertEquals(9, workers(54, maxWorkers = 9))
        assertEquals(27, WdttConfig.normalizeWorkers(27, 27))
    }

    @Test
    fun autoHashSourceAllowsEmptyHashesAndVkHashesAliasIsRead() {
        val auto = WdttConfig.fromJson(base().put("hash_source", "auto"))!!
        assertEquals("auto", auto.hashSource)
        assertTrue(auto.hashes.isEmpty())
        assertNull(auto.validationError())
        val manual = WdttConfig.fromJson(base().put("teams", false))!!
        assertEquals("manual", manual.hashSource)
        assertEquals(WdttErrorMessages.HASHES_REQUIRED, manual.validationError())
        val alias = WdttConfig.fromJson(
            base().put("vkHashes", "https://vk.com/call/join/hash0001a, hash0002b"),
        )!!
        assertEquals(listOf("hash0001a", "hash0002b"), alias.hashes)
    }

    @Test
    fun deviceIdFallsBackToUuidWhenAbsent() {
        val first = WdttConfig.fromJson(base())!!
        val second = WdttConfig.fromJson(base())!!
        assertNotNull(first.deviceId)
        assertEquals(36, first.deviceId.length)
        assertEquals(36, second.deviceId.length)
    }
}
