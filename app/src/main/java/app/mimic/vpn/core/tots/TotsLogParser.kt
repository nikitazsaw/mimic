package app.mimic.vpn.core.tots

import app.mimic.vpn.core.log.LogLevel

/** Разобранная строка `ToTS status` (телеметрия каждые 5 секунд). */
data class TotsStatus(
    val workers: Int,
    val workersTarget: Int,
    val providerWorkers: Map<String, Int>,
    val providerTargets: Map<String, Int>,
    val tunTxBytes: Long,
    val tunRxBytes: Long,
    val rttMinMs: Double?,
    val rttMaxMs: Double?,
    val fields: Map<String, String>,
) {
    val totalWorkers: Int get() = providerWorkers.values.sum()
}

/**
 * Разбор вывода `libtots.so` (tracing в stdout, ANSI-последовательности
 * выключены, но на всякий случай вычищаются). Поля `key=value` извлекаются
 * без опоры на их порядок.
 */
object TotsLogParser {

    private const val TUN_CONNECTED = "ToTS Android TUN connected"
    private const val SUPERVISORS = "worker supervisors launched"
    private const val TUN_CLOSED = "Android TUN fd closed unexpectedly"
    private const val MEDIA_LANE = "WB Chat media lane added"
    private const val STATUS = "ToTS status"

    private val ansiRegex = Regex("\u001B\\[[0-?]*[ -/]*[@-~]")
    private val fieldRegex = Regex("([A-Za-z_][A-Za-z0-9_]*)=(\"([^\"]*)\"|\\S+)")

    private val providerFields: Map<String, String> = TotsProviders.ALL.associateWith { provider ->
        "workers_" + provider.replace('-', '_')
    }

    fun clean(line: String): String = ansiRegex.replace(line, "").trimEnd('\r', '\n').trim()

    fun parseFields(line: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (match in fieldRegex.findAll(line)) {
            val key = match.groupValues[1]
            val quoted = match.groups[3]?.value
            val raw = match.groupValues[2]
            result[key] = quoted ?: raw
        }
        return result
    }

    fun isTunConnected(line: String): Boolean = line.contains(TUN_CONNECTED)

    fun isSupervisorsLaunched(line: String): Boolean = line.contains(SUPERVISORS)

    fun isTunClosed(line: String): Boolean = line.contains(TUN_CLOSED)

    fun isMediaLane(line: String): Boolean = line.contains(MEDIA_LANE)

    fun isStatusLine(line: String): Boolean = line.contains(STATUS)

    /** Текст фатальной ошибки из последней строки `Error: …`, если она есть. */
    fun errorText(line: String): String? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("Error:")) return null
        return trimmed.removePrefix("Error:").trim().takeIf { it.isNotEmpty() }
    }

    fun level(line: String): LogLevel = when {
        line.startsWith("Error:") || line.contains(" ERROR ") -> LogLevel.ERROR
        line.contains(" WARN ") -> LogLevel.WARN
        else -> LogLevel.INFO
    }

    /**
     * Разбирает строку статуса. Возвращает null, если строка не `ToTS status`.
     */
    fun parseStatus(line: String): TotsStatus? {
        if (!isStatusLine(line)) return null
        val fields = parseFields(line)
        val workers = fields["workers"]?.toIntOrNull() ?: 0
        val target = fields["workers_target"]?.toIntOrNull() ?: 0

        val perProvider = LinkedHashMap<String, Int>()
        val perTarget = LinkedHashMap<String, Int>()
        for ((provider, field) in providerFields) {
            val count = fields[field]?.toIntOrNull()
            if (count != null) perProvider[provider] = count
            val providerTarget = fields["${field}_target"]?.toIntOrNull()
            if (providerTarget != null) perTarget[provider] = providerTarget
        }

        val txBytes = mbToBytes(fields["tun_tx_mb"])
        val rxBytes = mbToBytes(fields["tun_rx_mb"])
        val rttMin = fields["rtt_min_ms"]?.toDoubleOrNull()
        val rttMax = fields["rtt_max_ms"]?.toDoubleOrNull()

        return TotsStatus(
            workers = workers,
            workersTarget = target,
            providerWorkers = perProvider,
            providerTargets = perTarget,
            tunTxBytes = txBytes,
            tunRxBytes = rxBytes,
            rttMinMs = rttMin,
            rttMaxMs = rttMax,
            fields = fields,
        )
    }

    private fun mbToBytes(value: String?): Long {
        val mb = value?.toDoubleOrNull() ?: return 0L
        return (mb * 1024.0 * 1024.0).toLong().coerceAtLeast(0L)
    }
}
