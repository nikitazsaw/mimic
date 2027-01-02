package app.mimic.vpn.core.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoReconnectPolicyTest {

    private val policy = AutoReconnectPolicy()

    private fun connected(): AutoReconnectState =
        policy.onConnected(AutoReconnectState()).state

    @Test
    fun networkLossIgnoredWhenDisabledOrNotConnected() {
        assertEquals(
            AutoReconnectAction.None,
            policy.onNetworkLost(AutoReconnectState(), enabled = true).action,
        )
        assertEquals(
            AutoReconnectAction.None,
            policy.onNetworkLost(connected(), enabled = false).action,
        )
    }

    @Test
    fun networkLossSchedulesFirstAttemptWithBackoff() {
        val step = policy.onNetworkLost(connected(), enabled = true)
        assertEquals(AutoReconnectAction.Schedule(1, 1_500L), step.action)
        assertTrue(step.state.pending)
        assertEquals(1, step.state.attempts)
        assertTrue(step.state.connected)
    }

    @Test
    fun failedAttemptsBackOffAndStopAfterMaxAttempts() {
        var state = policy.onNetworkLost(connected(), enabled = true).state

        val second = policy.onAttemptFailed(state, enabled = true)
        assertEquals(AutoReconnectAction.Schedule(2, 3_000L), second.action)
        state = second.state

        val third = policy.onAttemptFailed(state, enabled = true)
        assertEquals(AutoReconnectAction.Schedule(3, 6_000L), third.action)
        state = third.state

        val exhausted = policy.onAttemptFailed(state, enabled = true)
        assertEquals(AutoReconnectAction.GiveUp, exhausted.action)
        assertFalse(exhausted.state.connected)
        assertFalse(exhausted.state.pending)
    }

    @Test
    fun disabledSettingStopsRetries() {
        val state = policy.onNetworkLost(connected(), enabled = true).state
        val step = policy.onAttemptFailed(state, enabled = false)
        assertEquals(AutoReconnectAction.GiveUp, step.action)
        assertFalse(step.state.connected)
    }

    @Test
    fun successResetsAttempts() {
        val waiting = policy.onAttemptFailed(
            policy.onNetworkLost(connected(), enabled = true).state,
            enabled = true,
        ).state
        assertEquals(2, waiting.attempts)
        val resumed = policy.onConnected(waiting).state
        assertEquals(0, resumed.attempts)
        assertFalse(resumed.pending)
        assertTrue(resumed.connected)
        // Следующий обрыв снова начинает с первой попытки.
        assertEquals(
            AutoReconnectAction.Schedule(1, 1_500L),
            policy.onNetworkLost(resumed, enabled = true).action,
        )
    }

    @Test
    fun manualDisconnectCancelsPendingAndBlocksReconnect() {
        val waiting = policy.onNetworkLost(connected(), enabled = true).state
        val manual = policy.onUserDisconnected(waiting)
        assertEquals(AutoReconnectAction.Cancel, manual.action)
        assertFalse(manual.state.connected)
        assertTrue(manual.state.userDisconnected)

        assertEquals(
            AutoReconnectAction.None,
            policy.onNetworkLost(manual.state, enabled = true).action,
        )
        assertEquals(
            AutoReconnectAction.None,
            policy.onNetworkAvailable(manual.state, enabled = true).action,
        )
        assertEquals(
            AutoReconnectAction.GiveUp,
            policy.onAttemptFailed(manual.state, enabled = true).action,
        )
    }

    @Test
    fun networkReturnReconnectsImmediatelyInsteadOfWaiting() {
        val waiting = policy.onNetworkLost(connected(), enabled = true).state
        val step = policy.onNetworkAvailable(waiting, enabled = true)
        assertEquals(AutoReconnectAction.ReconnectNow, step.action)
        assertEquals(1, step.state.attempts)
    }

    @Test
    fun duplicateNetworkLossWhilePendingIsIgnored() {
        val waiting = policy.onNetworkLost(connected(), enabled = true).state
        val again = policy.onNetworkLost(waiting, enabled = true)
        assertEquals(AutoReconnectAction.None, again.action)
        assertEquals(1, again.state.attempts)
    }

    @Test
    fun backoffIsExponentialAndCapped() {
        val capped = AutoReconnectPolicy(
            maxAttempts = 10,
            baseDelayMs = 1_000L,
            maxDelayMs = 5_000L,
        )
        assertEquals(1_000L, capped.backoffMs(1))
        assertEquals(2_000L, capped.backoffMs(2))
        assertEquals(4_000L, capped.backoffMs(3))
        assertEquals(5_000L, capped.backoffMs(4))
        assertEquals(5_000L, capped.backoffMs(30))
    }
}
