package app.mimic.vpn.core.transport

import org.junit.Assert.assertEquals
import org.junit.Test

class BridgeStatsTest {

    @Test
    fun mapsHevStatsArrayOrder() {
        val stats = parseBridgeStats(longArrayOf(12L, 3456L, 78L, 91011L))
        assertEquals(12L, stats.txPackets)
        assertEquals(3456L, stats.txBytes)
        assertEquals(78L, stats.rxPackets)
        assertEquals(91011L, stats.rxBytes)
    }

    @Test
    fun treatsShortOrNullArrayAsEmpty() {
        assertEquals(SocksTunBridge.BridgeStats(), parseBridgeStats(null))
        assertEquals(SocksTunBridge.BridgeStats(), parseBridgeStats(LongArray(0)))
        assertEquals(SocksTunBridge.BridgeStats(), parseBridgeStats(longArrayOf(1L, 2L, 3L)))
    }

    @Test
    fun clampsNegativeValues() {
        val stats = parseBridgeStats(longArrayOf(-1L, -2L, -3L, -4L))
        assertEquals(SocksTunBridge.BridgeStats(), stats)
    }
}
