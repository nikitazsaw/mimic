package app.mimic.vpn.core.vpn

import org.junit.Assert.assertEquals
import org.junit.Test

class TrafficMeterTest {

    @Test
    fun firstSampleHasZeroSpeed() {
        val meter = TrafficMeter()
        val rate = meter.sample(rx = 1_000, tx = 500, nowMs = 10_000)
        assertEquals(1_000, rate.rx)
        assertEquals(500, rate.tx)
        assertEquals(0, rate.rxSpeed)
        assertEquals(0, rate.txSpeed)
    }

    @Test
    fun computesBytesPerSecondBetweenSamples() {
        val meter = TrafficMeter()
        meter.sample(rx = 1_000, tx = 500, nowMs = 10_000)
        val rate = meter.sample(rx = 3_000, tx = 1_500, nowMs = 12_000)
        assertEquals(3_000, rate.rx)
        assertEquals(1_500, rate.tx)
        assertEquals(1_000, rate.rxSpeed)
        assertEquals(500, rate.txSpeed)
    }

    @Test
    fun oneSecondIntervalMatchesDelta() {
        val meter = TrafficMeter()
        meter.sample(rx = 0, tx = 0, nowMs = 1_000)
        val rate = meter.sample(rx = 4_096, tx = 1_024, nowMs = 2_000)
        assertEquals(4_096, rate.rxSpeed)
        assertEquals(1_024, rate.txSpeed)
    }

    @Test
    fun counterResetGivesZeroSpeedAndNewBaseline() {
        val meter = TrafficMeter()
        meter.sample(rx = 10_000, tx = 5_000, nowMs = 1_000)
        val reset = meter.sample(rx = 200, tx = 100, nowMs = 2_000)
        assertEquals(200, reset.rx)
        assertEquals(100, reset.tx)
        assertEquals(0, reset.rxSpeed)
        assertEquals(0, reset.txSpeed)
        val next = meter.sample(rx = 1_200, tx = 600, nowMs = 3_000)
        assertEquals(1_000, next.rxSpeed)
        assertEquals(500, next.txSpeed)
    }

    @Test
    fun sameTimestampDoesNotDivideByZero() {
        val meter = TrafficMeter()
        meter.sample(rx = 100, tx = 100, nowMs = 5_000)
        val rate = meter.sample(rx = 500, tx = 400, nowMs = 5_000)
        assertEquals(500, rate.rx)
        assertEquals(0, rate.rxSpeed)
        assertEquals(0, rate.txSpeed)
    }

    @Test
    fun resetForcesNextSampleToZeroSpeed() {
        val meter = TrafficMeter()
        meter.sample(rx = 1_000, tx = 1_000, nowMs = 1_000)
        meter.reset()
        val rate = meter.sample(rx = 9_000, tx = 9_000, nowMs = 2_000)
        assertEquals(9_000, rate.rx)
        assertEquals(0, rate.rxSpeed)
    }

    @Test
    fun negativeCountersAreClampedToZero() {
        val meter = TrafficMeter()
        val rate = meter.sample(rx = -5, tx = -7, nowMs = 1_000)
        assertEquals(0, rate.rx)
        assertEquals(0, rate.tx)
    }
}
