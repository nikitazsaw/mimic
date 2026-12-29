package app.mimic.vpn.ui.data

import app.mimic.vpn.core.data.RovsProfileStore
import app.mimic.vpn.core.data.SecretCipher
import app.mimic.vpn.core.model.Profile
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.model.RovsConfig
import app.mimic.vpn.core.model.RovsProvider
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileConfigTest {

    private class FakeCipher : SecretCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext.reversedArray()

        override fun decrypt(blob: ByteArray): ByteArray = blob.reversedArray()
    }

    private val store = RovsProfileStore(FakeCipher())

    private fun profile(protocol: Protocol, config: String) = Profile(
        id = "id",
        name = "Профиль",
        protocol = protocol,
        config = config,
    )

    @Test
    fun decodesRovsEncryptedConfigWithProviderNote() {
        val workspace = RovsConfig(
            host = "203.0.113.7",
            peerPort = 46000,
            password = "pw",
            provider = RovsProvider.VK_WORKSPACE,
        )
        val details = ProfileConfig.decode(
            profile(Protocol.ROVS, store.encode(workspace)),
            linkNote = "из ссылки",
            linkHostFallback = "из ссылки",
        )
        assertEquals("203.0.113.7", details.host)
        assertEquals("46000", details.port)
        assertEquals("VK Workspace", details.note)
        assertEquals("", details.secret)
        assertEquals("203.0.113.7:46000", details.hostLine)

        val calls = workspace.copy(provider = RovsProvider.VK_CALLS)
        val callsDetails = ProfileConfig.decode(
            profile(Protocol.ROVS, store.encode(calls)),
            linkNote = "из ссылки",
            linkHostFallback = "из ссылки",
        )
        assertEquals("VK Звонки", callsDetails.note)
    }

    @Test
    fun decodesPlainProfileConfigJson() {
        val config = ProfileConfig.encode("vpn.example.com", "443", "с паролем", "secret")
        val details = ProfileConfig.decode(
            profile(Protocol.WDTT, config),
            linkNote = "из ссылки",
            linkHostFallback = "из ссылки",
        )
        assertEquals("vpn.example.com", details.host)
        assertEquals("443", details.port)
        assertEquals("с паролем", details.note)
        assertEquals("secret", details.secret)
    }

    @Test
    fun decodesRawRovsLink() {
        val raw = "rovs://connect?v=2&host=203.0.113.7&peer=46000&provider=vk_workspace&password=pw"
        val details = ProfileConfig.decode(
            profile(Protocol.ROVS, raw),
            linkNote = "из ссылки",
            linkHostFallback = "из ссылки",
        )
        assertEquals("203.0.113.7", details.host)
        assertEquals("46000", details.port)
        assertEquals("из ссылки", details.note)
    }

    @Test
    fun fallsBackToRawConfigAsHost() {
        val details = ProfileConfig.decode(
            profile(Protocol.WDTT, "vpn.example.com"),
            linkNote = "из ссылки",
            linkHostFallback = "из ссылки",
        )
        assertEquals("vpn.example.com", details.host)
        assertEquals("", details.port)
        assertEquals("", details.note)
    }
}
