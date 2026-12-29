package app.mimic.vpn.core.tots

import org.json.JSONObject
import java.io.File

/** Аргументы и окружение запуска `libtots.so`. */
data class TotsLaunchSpec(
    val argv: List<String>,
    val env: Map<String, String>,
) {
    /**
     * Безопасное для логов представление argv: `--config` (содержит пароль)
     * всегда скрывается, остальные флаги остаются.
     */
    fun redactedArgs(): List<String> {
        val out = ArrayList<String>(argv.size)
        var hideNext = false
        for (arg in argv) {
            when {
                hideNext -> {
                    out.add("[hidden]")
                    hideNext = false
                }
                arg == "--config" || arg == "--password" || arg == "--provider-data" -> {
                    out.add(arg)
                    hideNext = true
                }
                else -> out.add(arg)
            }
        }
        return out
    }
}

object TotsLaunchSpecBuilder {
    const val FLAG_CONFIG = "--config"
    const val FLAG_WORKERS = "--n"
    const val FLAG_WORKERS_PERCENT = "--workers_percent"
    const val FLAG_RELAY_ONLY = "--relay-only"
    const val FLAG_TUN_FD_SOCKET = "--tun-fd-socket"
    const val FLAG_NO_EGRESS_PINNING = "--no-egress-pinning"
    const val FLAG_PROBE_ONLY = "--probe-only"

    const val ENV_WB_CHAT_SESSION_FILE = "TOTS_WB_CHAT_SESSION_FILE"
    const val ENV_MAX_TURN_FILE = "TOTS_MAX_TURN_FILE"

    const val MIN_WORKERS = 1
    const val MAX_WORKERS = 256

    fun build(
        binaryPath: String,
        socketName: String,
        config: TotsEffectiveConfig,
        workers: Int,
        wbSessionFile: File? = null,
        maxTurnFile: File? = null,
        noEgressPinning: Boolean = true,
        probeOnly: Boolean = false,
    ): TotsLaunchSpec {
        val count = workers.coerceIn(MIN_WORKERS, MAX_WORKERS)
        val weightsJson = JSONObject()
        config.weights.forEach { (provider, percent) -> weightsJson.put(provider, percent) }

        val argv = buildList {
            add(binaryPath)
            add(FLAG_CONFIG)
            add(config.uri)
            add(FLAG_WORKERS)
            add(count.toString())
            add(FLAG_WORKERS_PERCENT)
            add(weightsJson.toString())
            add(FLAG_RELAY_ONLY)
            if (probeOnly) {
                add(FLAG_PROBE_ONLY)
            } else {
                add(FLAG_TUN_FD_SOCKET)
                add(socketName)
            }
            if (noEgressPinning) add(FLAG_NO_EGRESS_PINNING)
        }

        val env = LinkedHashMap<String, String>()
        if (config.needsWbSession && wbSessionFile != null) {
            env[ENV_WB_CHAT_SESSION_FILE] = wbSessionFile.absolutePath
        }
        if (config.needsMaxTurn && maxTurnFile != null) {
            env[ENV_MAX_TURN_FILE] = maxTurnFile.absolutePath
        }
        return TotsLaunchSpec(argv = argv, env = env)
    }
}
