package app.mimic.vpn.ui.util

import app.mimic.vpn.core.log.LogEntry
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.ui.LogFilter

data class LogLevelCounts(
    val all: Int,
    val info: Int,
    val warn: Int,
    val error: Int,
)

fun countLogLevels(entries: List<LogEntry>): LogLevelCounts = LogLevelCounts(
    all = entries.size,
    info = entries.count { it.level == LogLevel.INFO },
    warn = entries.count { it.level == LogLevel.WARN },
    error = entries.count { it.level == LogLevel.ERROR },
)

fun filterLogEntries(entries: List<LogEntry>, filter: LogFilter): List<LogEntry> = when (filter) {
    LogFilter.ALL -> entries
    LogFilter.INFO -> entries.filter { it.level == LogLevel.INFO }
    LogFilter.WARN -> entries.filter { it.level == LogLevel.WARN }
    LogFilter.ERROR -> entries.filter { it.level == LogLevel.ERROR }
}
