package app.mimic.vpn.core.mrtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MrttLaunchSpecTest {

    @Test
    fun `argv carries config mode and tun fd socket`() {
        val spec = MrttLaunchSpec.build(
            binaryPath = "/data/app/libmrtt.so",
            configPath = "/data/cache/mrtt/session-1/config.json",
            tunFdSocketName = "mimic-mrtt-abc",
            sessionDirectory = "/data/cache/mrtt/session-1",
        )
        assertEquals(
            listOf(
                "/data/app/libmrtt.so",
                "-config=/data/cache/mrtt/session-1/config.json",
                "-mode=rawtun",
                "-tun-fd-sock=mimic-mrtt-abc",
            ),
            spec.argv,
        )
        assertEquals("1", spec.env["MRTT_DIAGNOSTICS"])
        assertEquals("/data/cache/mrtt/session-1", spec.env["TMPDIR"])
    }

    @Test
    fun `argv contains no secrets`() {
        val spec = MrttLaunchSpec.build("/bin/libmrtt.so", "/tmp/config.json", "mimic", "/tmp")
        assertFalse(spec.argv.joinToString(" ").contains("password"))
        assertFalse(spec.argv.joinToString(" ").contains("p@ss"))
        assertTrue(spec.redactedArgs == spec.argv)
    }
}
