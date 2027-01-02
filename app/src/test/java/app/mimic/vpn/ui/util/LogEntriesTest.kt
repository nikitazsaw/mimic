package app.mimic.vpn.ui.util

import app.mimic.vpn.core.log.LogEntry
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.ui.LogFilter
import org.junit.Assert.assertEquals
import org.junit.Test

class LogEntriesTest {

    private fun entry(id: Long, level: LogLevel) = LogEntry(
        id = id,
        timestamp = 1_000L + id,
        level = level,
        tag = "vpn",
        message = "message $id",
    )

    private val entries = listOf(
        entry(1, LogLevel.DEBUG),
        entry(2, LogLevel.INFO),
        entry(3, LogLevel.INFO),
        entry(4, LogLevel.WARN),
        entry(5, LogLevel.ERROR),
    )

    @Test
    fun countsEveryLevelAndIncludesDebugInAll() {
        val counts = countLogLevels(entries)
        assertEquals(5, counts.all)
        assertEquals(2, counts.info)
        assertEquals(1, counts.warn)
        assertEquals(1, counts.error)
    }

    @Test
    fun countsOnEmptyListAreZero() {
        val counts = countLogLevels(emptyList())
        assertEquals(LogLevelCounts(all = 0, info = 0, warn = 0, error = 0), counts)
    }

    @Test
    fun allFilterReturnsEveryEntryIncludingDebug() {
        assertEquals(entries, filterLogEntries(entries, LogFilter.ALL))
    }

    @Test
    fun levelFiltersKeepOnlyMatchingEntries() {
        assertEquals(listOf(2L, 3L), filterLogEntries(entries, LogFilter.INFO).map { it.id })
        assertEquals(listOf(4L), filterLogEntries(entries, LogFilter.WARN).map { it.id })
        assertEquals(listOf(5L), filterLogEntries(entries, LogFilter.ERROR).map { it.id })
    }

    @Test
    fun filterWithNoMatchesIsEmptyButAllStillShowsEntries() {
        val onlyInfo = listOf(entry(2, LogLevel.INFO))
        assertEquals(emptyList<LogEntry>(), filterLogEntries(onlyInfo, LogFilter.ERROR))
        assertEquals(onlyInfo, filterLogEntries(onlyInfo, LogFilter.ALL))
    }
}
