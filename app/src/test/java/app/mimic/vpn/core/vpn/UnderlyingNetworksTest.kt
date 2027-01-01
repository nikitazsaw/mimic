package app.mimic.vpn.core.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnderlyingNetworksTest {

    @Test
    fun availableNetworkBecomesCurrentAndIsReportedOnce() {
        val tracker = UnderlyingNetworkTracker<String>()
        assertNull(tracker.current())

        assertEquals(UnderlyingNetworkUpdate.Set("wifi"), tracker.onAvailable("wifi"))
        assertEquals("wifi", tracker.current())

        // Повторное onAvailable той же сети не должно дёргать setUnderlyingNetworks.
        assertEquals(UnderlyingNetworkUpdate.Unchanged, tracker.onAvailable("wifi"))
        assertEquals("wifi", tracker.current())
    }

    @Test
    fun lostOfForeignNetworkKeepsCurrentNetwork() {
        val tracker = UnderlyingNetworkTracker<String>()
        tracker.onAvailable("wifi")

        assertEquals(UnderlyingNetworkUpdate.Unchanged, tracker.onLost("mobile"))
        assertEquals("wifi", tracker.current())
    }

    @Test
    fun lostOfCurrentNetworkClearsIt() {
        val tracker = UnderlyingNetworkTracker<String>()
        tracker.onAvailable("wifi")

        assertEquals(UnderlyingNetworkUpdate.Clear, tracker.onLost("wifi"))
        assertNull(tracker.current())

        // Повторный onLost уже потерянной сети ничего не меняет.
        assertEquals(UnderlyingNetworkUpdate.Unchanged, tracker.onLost("wifi"))
    }

    @Test
    fun wifiToMobileSwitchWithLateLostOfOldNetwork() {
        val tracker = UnderlyingNetworkTracker<String>()
        assertEquals(UnderlyingNetworkUpdate.Set("wifi"), tracker.onAvailable("wifi"))
        assertEquals(UnderlyingNetworkUpdate.Set("mobile"), tracker.onAvailable("mobile"))
        // Запоздалый onLost старой сети не должен сбросить уже переключившийся VPN.
        assertEquals(UnderlyingNetworkUpdate.Unchanged, tracker.onLost("wifi"))
        assertEquals("mobile", tracker.current())

        assertEquals(UnderlyingNetworkUpdate.Clear, tracker.onLost("mobile"))
        assertNull(tracker.current())
    }

    @Test
    fun lostThenNewNetworkReappliesUnderlying() {
        val tracker = UnderlyingNetworkTracker<String>()
        tracker.onAvailable("wifi")
        assertEquals(UnderlyingNetworkUpdate.Clear, tracker.onLost("wifi"))
        assertEquals(UnderlyingNetworkUpdate.Set("mobile"), tracker.onAvailable("mobile"))
        assertEquals("mobile", tracker.current())
    }

    @Test
    fun resetClearsOnlyWhenSet() {
        val tracker = UnderlyingNetworkTracker<String>()
        assertEquals(UnderlyingNetworkUpdate.Unchanged, tracker.reset())

        tracker.onAvailable("wifi")
        assertEquals(UnderlyingNetworkUpdate.Clear, tracker.reset())
        assertNull(tracker.current())
        assertEquals(UnderlyingNetworkUpdate.Unchanged, tracker.reset())
    }

    @Test
    fun vpnNetworkIsNeverAnUnderlyingCandidate() {
        // Обычная опорная сеть: INTERNET + NOT_VPN, без VPN-транспорта.
        assertTrue(
            isUnderlyingNetworkCandidate(
                hasInternet = true,
                hasNotVpnCapability = true,
                isVpnTransport = false,
            ),
        )
        // Собственный TUN (registerDefaultNetworkCallback отдаёт его на Android 9+):
        // нет NOT_VPN и/или есть TRANSPORT_VPN — опорной быть не может.
        assertFalse(
            isUnderlyingNetworkCandidate(
                hasInternet = true,
                hasNotVpnCapability = false,
                isVpnTransport = false,
            ),
        )
        assertFalse(
            isUnderlyingNetworkCandidate(
                hasInternet = true,
                hasNotVpnCapability = true,
                isVpnTransport = true,
            ),
        )
        // Сеть без INTERNET (например, локальная) опорной для VPN не считается.
        assertFalse(
            isUnderlyingNetworkCandidate(
                hasInternet = false,
                hasNotVpnCapability = true,
                isVpnTransport = false,
            ),
        )
    }
}
