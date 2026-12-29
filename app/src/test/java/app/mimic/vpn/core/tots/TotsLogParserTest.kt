package app.mimic.vpn.core.tots

import app.mimic.vpn.core.log.LogRedactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TotsLogParserTest {

    private val statusLine =
        "2026-12-29T12:00:00Z  INFO tots_android::workers: " +
            "tun_tx_mb=1.5 tun_rx_mb=2.25 tun_total_mb=3.75 workers=7 workers_target=10 " +
            "workers_vk=0 workers_jazz=0 workers_ya_docs=0 workers_mail_docs=0 workers_cups=0 " +
            "workers_max=4 workers_telemost=0 workers_wb_chat=3 workers_dion=0 " +
            "workers_mine_turns=0 workers_vk_workspace=0 workers_vk_target=0 " +
            "workers_max_target=5 workers_wb_chat_target=5 workers_vk_workspace_target=0 " +
            "turn_credentials_seen=2 rtt_min_ms=12.5 rtt_max_ms=34.25 queued=0 " +
            "vk_estimated_capacity_mbps=0.0 ToTS status"

    @Test
    fun parsesStatusLine() {
        val status = requireNotNull(TotsLogParser.parseStatus(statusLine))
        assertEquals(7, status.workers)
        assertEquals(10, status.workersTarget)
        assertEquals(4, status.providerWorkers["max"])
        assertEquals(3, status.providerWorkers["wb-chat"])
        assertEquals(5, status.providerTargets["max"])
        assertEquals(5, status.providerTargets["wb-chat"])
        assertEquals(7, status.totalWorkers)
        assertEquals((1.5 * 1024 * 1024).toLong(), status.tunTxBytes)
        assertEquals((2.25 * 1024 * 1024).toLong(), status.tunRxBytes)
        assertEquals(12.5, status.rttMinMs!!, 0.001)
        assertEquals(34.25, status.rttMaxMs!!, 0.001)
    }

    @Test
    fun statusIgnoresNonStatusLines() {
        assertNull(TotsLogParser.parseStatus("ToTS Android TUN connected"))
    }

    @Test
    fun detectsLifecycleLines() {
        assertTrue(
            TotsLogParser.isTunConnected(
                "2026-12-29T12:00:00Z INFO tots_android: tun_fd=42 workers=0 virtual_ip=10.77.25.73 mtu=1200 ToTS Android TUN connected",
            ),
        )
        assertTrue(
            TotsLogParser.isSupervisorsLaunched(
                "INFO tots_android: workers_healthy=0 workers_target=10 ToTS Android worker supervisors launched; TUN startup is not gated on worker health",
            ),
        )
        assertTrue(TotsLogParser.isTunClosed("Error: Android TUN fd closed unexpectedly (read returned EOF)"))
        assertTrue(TotsLogParser.isMediaLane("INFO tots_core: lane=0 lanes=1 WB Chat media lane added"))
    }

    @Test
    fun stripsAnsiSequences() {
        val dirty = "\u001B[2m2026-12-29T12:00:00Z\u001B[0m  \u001B[32mINFO\u001B[0m ToTS Android TUN connected"
        assertEquals("2026-12-29T12:00:00Z  INFO ToTS Android TUN connected", TotsLogParser.clean(dirty))
    }

    @Test
    fun extractsFatalErrorText() {
        assertEquals("unsupported config version", TotsLogParser.errorText("Error: unsupported config version"))
        assertNull(TotsLogParser.errorText("INFO something"))
        assertEquals(app.mimic.vpn.core.log.LogLevel.ERROR, TotsLogParser.level("Error: boom"))
        assertEquals(app.mimic.vpn.core.log.LogLevel.WARN, TotsLogParser.level("2026 WARN something"))
    }

    @Test
    fun redactorHidesTotsLinks() {
        val redactor = LogRedactor(listOf("test-password-123"))
        val result = redactor.redact("loaded tots://abcdef password=test-password-123")
        assertTrue(result.contains("tots://***"))
        assertTrue(!result.contains("test-password-123"))
    }
}
