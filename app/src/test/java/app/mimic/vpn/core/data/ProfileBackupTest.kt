package app.mimic.vpn.core.data

import app.mimic.vpn.core.model.DomainRouting
import app.mimic.vpn.core.model.IpRouting
import app.mimic.vpn.core.model.Profile
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.model.RovsCaptchaMode
import app.mimic.vpn.core.model.RovsConfig
import app.mimic.vpn.core.model.RovsFingerprint
import app.mimic.vpn.core.model.RovsObfs
import app.mimic.vpn.core.model.RovsProvider
import app.mimic.vpn.core.model.RovsSrtpMode
import app.mimic.vpn.core.model.RovsTurnTransport
import app.mimic.vpn.core.model.RovsVkAuthMode
import app.mimic.vpn.core.model.RovsVkHashMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileBackupTest {

    private class XorCipher(private val mask: Int) : SecretCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray =
            ByteArray(plaintext.size) { index -> (plaintext[index].toInt() xor mask).toByte() }

        override fun decrypt(blob: ByteArray): ByteArray = encrypt(blob)
    }

    private val sourceStore = RovsProfileStore(XorCipher(0x5A))
    private val targetStore = RovsProfileStore(XorCipher(0x33))
    private val password = "backup-pass-42"
    private val iterations = ProfileBackup.MIN_ITERATIONS

    private fun rovsConfig() = RovsConfig(
        host = "203.0.113.7",
        peerPort = 46000,
        password = "s3cret+pw",
        provider = RovsProvider.VK_CALLS,
        hashes = listOf(
            "a1b2c3d4e5f60718293a4b5c6d7e8f90",
            "11223344556677889900aabbccddeeff",
        ),
        vkAccessToken = "vk-token",
        workers = 30,
        obfs = RovsObfs.VIDEO,
        turnTransport = RovsTurnTransport.TCP_TLS,
        srtpMode = RovsSrtpMode.DTLS_SRTP,
        fingerprint = RovsFingerprint.EDGE,
        clientIds = "8202606",
        captchaMode = RovsCaptchaMode.RJS,
        turnHost = "turn.example",
        turnPort = 3478,
        customTurnIps = "1.2.3.4,5.6.7.8",
        domainRouting = DomainRouting(
            enabled = true,
            whitelist = true,
            excludeRuZones = true,
            templateDomains = true,
            directDomains = "example.com",
            domainFiles = listOf("ru.lst"),
        ),
        ipRouting = IpRouting(enabled = true, whitelist = true, directIps = "10.0.0.0/8"),
        vkHashMode = RovsVkHashMode.AUTO_JS,
        vkAuthMode = RovsVkAuthMode.AUTO_JS,
        generationId = 7L,
        sessionSalt = "salt",
    )

    private fun profiles(): List<Profile> = listOf(
        Profile(
            id = "rovs-1",
            name = "Дом · RoVS",
            protocol = Protocol.ROVS,
            config = sourceStore.encode(rovsConfig()),
            createdAt = 1000L,
        ),
        Profile(
            id = "wdtt-1",
            name = "Работа",
            protocol = Protocol.WDTT,
            config = "wdtt://config?name=Work&peer=fi.example:56000&pass=secret-link",
            createdAt = 2000L,
        ),
        Profile(
            id = "soar-1",
            name = "Резерв",
            protocol = Protocol.SOAR,
            config = "{\"host\":\"de.example\",\"port\":\"53\",\"note\":\"\",\"secret\":\"\"}",
            createdAt = 3000L,
        ),
    )

    @Test
    fun roundTripRestoresProfilesAndReEncryptsRovsForTargetDevice() {
        val backup = ProfileBackup.export(profiles(), sourceStore, password, iterations)
        val restored = ProfileBackup.import(backup, targetStore, password)

        assertEquals(3, restored.size)
        assertEquals(listOf("rovs-1", "wdtt-1", "soar-1"), restored.map { it.id })
        assertEquals("Дом · RoVS", restored[0].name)
        assertEquals(Protocol.ROVS, restored[0].protocol)
        assertEquals(1000L, restored[0].createdAt)
        assertEquals(rovsConfig(), targetStore.decode(restored[0].config))
        assertEquals(profiles()[1].config, restored[1].config)
        assertEquals(profiles()[2].config, restored[2].config)
    }

    @Test
    fun backupFileContainsNoPlaintextSecretsOrProfileData() {
        val backup = ProfileBackup.export(profiles(), sourceStore, password, iterations)
        assertFalse(backup.contains(password))
        assertFalse(backup.contains("s3cret"))
        assertFalse(backup.contains("203.0.113.7"))
        assertFalse(backup.contains("Дом"))
        assertFalse(backup.contains("a1b2c3d4e5f60718293a4b5c6d7e8f90"))
        assertFalse(backup.contains("secret-link"))

        val root = JSONObject(backup)
        assertEquals(ProfileBackup.FORMAT, root.getString("format"))
        assertEquals(ProfileBackup.VERSION, root.getInt("version"))
        assertEquals(iterations, root.getInt("iterations"))
        assertTrue(root.getString("salt").isNotBlank())
        assertTrue(root.getString("iv").isNotBlank())
        assertTrue(root.getString("data").isNotBlank())
    }

    @Test
    fun wrongPasswordFails() {
        val backup = ProfileBackup.export(profiles(), sourceStore, password, iterations)
        val error = runCatching { ProfileBackup.import(backup, targetStore, "wrong-pass") }.exceptionOrNull()
        assertTrue(error is BackupException)
        assertEquals(ProfileBackup.ERR_DECRYPT, error?.message)
    }

    @Test
    fun tamperedBackupFails() {
        val backup = ProfileBackup.export(profiles(), sourceStore, password, iterations)
        val root = JSONObject(backup)
        val data = root.getString("data").toCharArray()
        data[data.size / 2] = if (data[data.size / 2] == 'A') 'B' else 'A'
        root.put("data", String(data))
        val error = runCatching {
            ProfileBackup.import(root.toString(), targetStore, password)
        }.exceptionOrNull()
        assertTrue(error is BackupException)
        assertEquals(ProfileBackup.ERR_DECRYPT, error?.message)
    }

    @Test
    fun rejectsForeignFilesAndUnsupportedVersion() {
        val notBackup = runCatching {
            ProfileBackup.import("{\"hello\":\"world\"}", targetStore, password)
        }.exceptionOrNull()
        assertTrue(notBackup is BackupException)
        assertEquals(ProfileBackup.ERR_NOT_BACKUP, notBackup?.message)

        val garbage = runCatching {
            ProfileBackup.import("not json at all", targetStore, password)
        }.exceptionOrNull()
        assertTrue(garbage is BackupException)
        assertEquals(ProfileBackup.ERR_NOT_BACKUP, garbage?.message)

        val backup = ProfileBackup.export(profiles(), sourceStore, password, iterations)
        val root = JSONObject(backup).put("version", 99)
        val versionError = runCatching {
            ProfileBackup.import(root.toString(), targetStore, password)
        }.exceptionOrNull()
        assertTrue(versionError is BackupException)
        assertEquals(ProfileBackup.ERR_VERSION, versionError?.message)
    }

    @Test
    fun rejectsShortPasswordAndExportsEmptyList() {
        val shortError = runCatching {
            ProfileBackup.export(profiles(), sourceStore, "12345", iterations)
        }.exceptionOrNull()
        assertTrue(shortError is BackupException)
        assertEquals(ProfileBackup.ERR_PASSWORD_SHORT, shortError?.message)

        val emptyBackup = ProfileBackup.export(emptyList(), sourceStore, password, iterations)
        assertEquals(emptyList<Profile>(), ProfileBackup.import(emptyBackup, targetStore, password))
    }

    @Test
    fun rawRovsLinkIsReencodedForTargetDevice() {
        val raw = "rovs://connect?v=2&host=203.0.113.7&peer=46000&provider=vk_workspace&password=pw"
        val legacy = listOf(
            Profile(id = "rovs-raw", name = "Старый RoVS", protocol = Protocol.ROVS, config = raw, createdAt = 5L),
        )
        val backup = ProfileBackup.export(legacy, sourceStore, password, iterations)
        val restored = ProfileBackup.import(backup, targetStore, password)
        assertEquals(1, restored.size)
        val config = targetStore.decode(restored[0].config)
        assertEquals("203.0.113.7", config.host)
        assertEquals(46000, config.peerPort)
        assertEquals(RovsProvider.VK_WORKSPACE, config.provider)
        assertEquals("pw", config.password)
    }

    @Test
    fun exportsUndecodableRovsConfigAsRawString() {
        val broken = listOf(
            Profile(id = "rovs-broken", name = "Сломанный RoVS", protocol = Protocol.ROVS, config = "rovs://broken", createdAt = 6L),
        )
        val backup = ProfileBackup.export(broken, sourceStore, password, iterations)
        val restored = ProfileBackup.import(backup, targetStore, password)
        assertEquals(1, restored.size)
        assertEquals("rovs://broken", restored[0].config)
    }
}
