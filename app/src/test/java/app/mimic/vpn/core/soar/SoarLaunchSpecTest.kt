package app.mimic.vpn.core.soar

import org.junit.Assert.assertEquals
import org.junit.Test

class SoarLaunchSpecTest {

    @Test
    fun `constants match the core binary and config flag`() {
        assertEquals("libsoar.so", SoarLaunchSpec.BINARY_NAME)
        assertEquals("--rawline-config", SoarLaunchSpec.CONFIG_FLAG)
        assertEquals(24, SoarLaunchSpec.MIN_API)
    }

    @Test
    fun `build returns binary config flag and path in order`() {
        val argv = SoarLaunchSpec.build("/data/app/libsoar.so", "/data/user/0/app/files/soar.json")
        assertEquals(
            listOf("/data/app/libsoar.so", "--rawline-config", "/data/user/0/app/files/soar.json"),
            argv,
        )
        assertEquals(3, argv.size)
        assertEquals(SoarLaunchSpec.BINARY_NAME, argv[0].substringAfterLast('/'))
        assertEquals(SoarLaunchSpec.CONFIG_FLAG, argv[1])
    }

    @Test
    fun `build keeps paths with spaces untouched`() {
        val argv = SoarLaunchSpec.build("C:/tools/soar binaries/libsoar.so", "C:/my configs/soar profile.json")
        assertEquals(3, argv.size)
        assertEquals("C:/tools/soar binaries/libsoar.so", argv[0])
        assertEquals("C:/my configs/soar profile.json", argv[2])
    }
}
