package app.mimic.vpn.core.mrtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MrttLaunchSpecTest {

    @Test
    fun `argv launches the core with config only, like the reference`() {
        val spec = MrttLaunchSpec.build(
            binaryPath = "/data/app/libmrtt.so",
            configPath = "/data/cache/mrtt/session-1/config.json",
            sessionDirectory = "/data/cache/mrtt/session-1",
        )
        assertEquals(
            listOf(
                "/data/app/libmrtt.so",
                "-config",
                "/data/cache/mrtt/session-1/config.json",
            ),
            spec.argv,
        )
        assertFalse(spec.argv.any { it.contains("rawtun") || it.contains("tun-fd-sock") })
        assertEquals("1", spec.env["MRTT_DIAGNOSTICS"])
        assertEquals("/data/cache/mrtt/session-1", spec.env["TMPDIR"])
        assertEquals("/data/cache/mrtt/session-1", spec.env["XDG_CACHE_HOME"])
    }

    @Test
    fun `argv contains no secrets`() {
        val spec = MrttLaunchSpec.build("/bin/libmrtt.so", "/tmp/config.json", "/tmp")
        assertFalse(spec.argv.joinToString(" ").contains("password"))
        assertFalse(spec.argv.joinToString(" ").contains("p@ss"))
        assertTrue(spec.redactedArgs == spec.argv)
    }
}
