package app.mimic.vpn.core.qwdtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class QwdttLaunchSpecTest {

    @Test
    fun `qwdtt argv matches reference config flag only`() {
        val spec = QwdttLaunchSpec.build("/data/app/libqwdtt.so", "/data/cache/config.json")
        assertEquals(listOf("/data/app/libqwdtt.so", "-config", "/data/cache/config.json"), spec.argv)
        assertFalse(spec.argv.any { it.contains("rawtun") || it.contains("tun-fd-sock") })
        assertEquals(emptyMap<String, String>(), spec.env)
    }

    @Test
    fun `csqtt argv uses csqtt config flag only`() {
        val spec = QwdttLaunchSpec.build("/data/app/libqwdtt.so", "/data/cache/config.json", isCsqtt = true)
        assertEquals(listOf("/data/app/libqwdtt.so", "-csqtt-config", "/data/cache/config.json"), spec.argv)
    }
}
