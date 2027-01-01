package app.mimic.vpn.core.rovs

import org.json.JSONObject

/**
 * Разобранный TUNCONF:<client-ip>:<dns>[:<rest>]. Сервер RoVS отдаёт
 * `TUNCONF:<ip>:<dns>[:<port>:stream-v1[:workers=N]]`, где DNS может быть
 * списком IPv4 через запятую (по умолчанию `77.88.8.8,77.88.8.1`).
 */
data class TunConf(
    val ip: String,
    val dns: String,
    val suffix: String? = null,
) {
    /** IPv4-резолверы из [dns]; если валидных нет — fallback 77.88.8.8. */
    val dnsServers: List<String>
        get() = TunConfParser.parseDnsServers(dns)
}

sealed interface RovsEvent {
    data class Started(val message: String = "") : RovsEvent
    data class Stopped(val message: String = "") : RovsEvent
    data class Process(val pid: Int) : RovsEvent
    data class Ready(val worker: Int, val message: String = "") : RovsEvent
    data class Dtls(val worker: Int, val message: String = "") : RovsEvent
    data class ActiveZero(val message: String = "") : RovsEvent
    data class CallUnavailable(val hash: String, val code: Int) : RovsEvent
    data object NetworkSuspect : RovsEvent
    data class ServerRestart(val source: String = "") : RovsEvent
    data class Config(val config: String) : RovsEvent
    data class Routing(val routing: String) : RovsEvent
    data class Workers(val workers: Int) : RovsEvent
    data class Stats(val active: Int, val bytesUp: Long, val bytesDown: Long) : RovsEvent
    data object TunLost : RovsEvent
    data class CaptchaRequest(
        val mode: String,
        val redirectUri: String,
        val sessionToken: String,
    ) : RovsEvent
    data class CaptchaDone(val success: Boolean, val error: String?) : RovsEvent
    data class Progress(val kind: String) : RovsEvent
    data class Error(val code: String, val message: String, val fatal: Boolean) : RovsEvent
}

/** Парсер машиночитаемых строк `__ROVS_EVENT__|<TYPE>|<json>` (ROVS_EVENTS=1). */
object RovsEventParser {
    const val PREFIX = "__ROVS_EVENT__|"
    const val CALL_NOT_FOUND_CODE = 951
    private const val MIN_SERVER_WORKERS = 3
    private const val MAX_WORKERS = 100

    fun parse(line: String): RovsEvent? {
        if (!line.startsWith(PREFIX)) return null
        val withoutPrefix = line.substring(PREFIX.length)
        val typeEnd = withoutPrefix.indexOf('|')
        if (typeEnd == -1) return null
        val type = withoutPrefix.substring(0, typeEnd)
        val payload = try {
            JSONObject(withoutPrefix.substring(typeEnd + 1))
        } catch (_: Exception) {
            return null
        }
        return when (type) {
            "STARTED" -> RovsEvent.Started(payload.optString("message", ""))
            "STOPPED" -> RovsEvent.Stopped(payload.optString("message", ""))
            "PROCESS" -> payload.optInt("pid", 0)
                .takeIf { it > 0 }
                ?.let { RovsEvent.Process(it) }

            "READY" -> RovsEvent.Ready(
                worker = payload.optInt("worker", 0).coerceIn(0, MAX_WORKERS),
                message = payload.optString("message", ""),
            )

            "DTLS" -> RovsEvent.Dtls(
                worker = payload.optInt("worker", 0).coerceIn(0, MAX_WORKERS),
                message = payload.optString("message", ""),
            )

            "ACTIVE_ZERO" -> RovsEvent.ActiveZero(payload.optString("message", ""))
            "CALL_UNAVAILABLE" -> {
                val hash = payload.optString("hash", "").trim()
                if (hash.isBlank()) {
                    null
                } else {
                    RovsEvent.CallUnavailable(
                        hash = hash,
                        code = payload.optInt("code", CALL_NOT_FOUND_CODE).coerceAtLeast(0),
                    )
                }
            }

            "NETWORK_SUSPECT" -> RovsEvent.NetworkSuspect
            "SERVER_RESTART" -> RovsEvent.ServerRestart(payload.optString("source", ""))
            "CONFIG" -> RovsEvent.Config(payload.optString("config", ""))
            "ROUTING" -> RovsEvent.Routing(payload.optString("routing", ""))
            "TUN_LOST" -> RovsEvent.TunLost
            "WORKERS" -> payload.optInt("workers", -1)
                .takeIf { it == 0 || it in MIN_SERVER_WORKERS..MAX_WORKERS }
                ?.let { RovsEvent.Workers(it) }

            "STATS" -> RovsEvent.Stats(
                active = payload.optInt("active", 0).coerceAtLeast(0),
                bytesUp = payload.optLong("bytes_up", 0L).coerceAtLeast(0L),
                bytesDown = payload.optLong("bytes_down", 0L).coerceAtLeast(0L),
            )

            "ERROR" -> RovsEvent.Error(
                code = payload.optString("code", ""),
                message = payload.optString("message", ""),
                fatal = payload.optBoolean("fatal", false),
            )

            "CAPTCHA_REQUEST" -> RovsEvent.CaptchaRequest(
                mode = payload.optString("mode", "auto"),
                redirectUri = payload.optString("redirect_uri", ""),
                sessionToken = payload.optString("session_token", ""),
            )

            "CAPTCHA_DONE" -> RovsEvent.CaptchaDone(
                success = payload.optBoolean("success", false),
                error = payload.optString("error", "").takeIf { it.isNotBlank() },
            )

            "PROGRESS" -> {
                val kind = payload.optString("kind", "")
                if (kind == "credentials") RovsEvent.Progress(kind) else null
            }

            else -> null
        }
    }
}

/** Разбор и валидация строки TUNCONF из события CONFIG. */
object TunConfParser {
    const val PREFIX = "TUNCONF:"
    const val FALLBACK_DNS = "77.88.8.8"
    private val IPV4_REGEX = Regex("^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$")

    fun parse(config: String): TunConf? {
        val trimmed = config.trim()
        if (!trimmed.startsWith(PREFIX)) return null
        val body = trimmed.substring(PREFIX.length)
        val parts = body.split(":", limit = 3)
        if (parts.size < 2) return null
        val ip = parts[0].trim()
        val dns = parts[1].trim()
        if (!isValidIpv4(ip) || dns.isEmpty()) return null
        val suffix = parts.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
        return TunConf(ip = ip, dns = dns, suffix = suffix)
    }

    /** IPv4-резолверы из поля DNS (через запятую), fallback 77.88.8.8 при отсутствии валидных. */
    fun parseDnsServers(dns: String): List<String> {
        val servers = dns.split(',')
            .map { it.trim() }
            .filter { isValidIpv4(it) }
            .distinct()
        return servers.ifEmpty { listOf(FALLBACK_DNS) }
    }

    fun isValidIpv4(value: String): Boolean = IPV4_REGEX.matches(value)
}
