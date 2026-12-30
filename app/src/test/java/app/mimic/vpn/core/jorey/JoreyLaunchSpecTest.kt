package app.mimic.vpn.core.jorey

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JoreyLaunchSpecTest {

    private val config = JoreyConfig(
        version = 1,
        wss = "203.0.113.10:4141",
        https = "203.0.113.10:4142",
        tlsName = "jorey.example.test",
        caPem = "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n",
        seed = "luna-test-seed",
        clientId = "0123456789abcdef0123456789abcdef",
        psk = "ab".repeat(32),
    )

    @Test
    fun `spec carries handoff name in argv and link on stdin`() {
        val spec = JoreyLaunchSpec.build(
            config = config,
            handoffName = "mimic-jry-0123456789abcdef",
            binaryPath = "/data/app/libmimic-jorey.so",
            nativeLibraryDir = "/data/app",
        )
        assertEquals(listOf("/data/app/libmimic-jorey.so", "mimic-jry-0123456789abcdef"), spec.argv)
        assertEquals(mapOf("LD_LIBRARY_PATH" to "/data/app"), spec.env)
        assertTrue(spec.stdinLine.endsWith("\n"))
        assertTrue(spec.stdinLine.startsWith("jorey://"))
        // Ссылку из stdin обёртка должна уметь прочитать обратно.
        val parsed = JoreyLinkParser.parse(spec.stdinLine.trim()).getOrThrow()
        assertEquals(config, parsed)
    }

    @Test
    fun `spec without clientId omits key_id payload field`() {
        val spec = JoreyLaunchSpec.build(
            config = config.copy(clientId = null),
            handoffName = "mimic-jry-ffffffffffffffff",
            binaryPath = "libmimic-jorey.so",
            nativeLibraryDir = "/data/app",
        )
        val payloadBase64 = spec.stdinLine.removePrefix("jorey://").trim()
        val padded = payloadBase64 + "=".repeat((4 - payloadBase64.length % 4) % 4)
        val payload = java.util.Base64.getUrlDecoder()
            .decode(padded)
            .toString(Charsets.UTF_8)
        assertTrue(!payload.contains("clientId"))
        assertTrue(payload.contains("\"psk\""))
    }
}
