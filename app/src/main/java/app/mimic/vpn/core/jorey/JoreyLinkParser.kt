package app.mimic.vpn.core.jorey

import org.json.JSONObject
import java.util.Base64

data class JoreyConfig(
    val version: Int = 1,
    val wss: String,
    val https: String,
    val tlsName: String,
    val caPem: String,
    val seed: String,
    val clientId: String? = null,
    val psk: String,
)

/**
 * Парсер ссылок `jorey://<base64url(JSON)>` по контракту Jorey (version=1,
 * wss/https как IP:port, PEM-сертификат, psk 64 hex, clientId 32 hex).
 */
object JoreyLinkParser {

    private const val PREFIX = "jorey://"
    const val MAX_PAYLOAD_LENGTH = 32768
    private const val PEM_MARKER = "-----BEGIN CERTIFICATE-----"
    private val PSK_REGEX = Regex("^[0-9a-fA-F]{64}$")
    private val CLIENT_ID_REGEX = Regex("^[0-9a-fA-F]{32}$")
    private val IPV4_REGEX = Regex("^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$")
    private val IPV6_CHARS_REGEX = Regex("^[0-9a-fA-F:.]+$")

    fun parse(raw: String): Result<JoreyConfig> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return failure("Ссылка Jorey пуста")
        if (!trimmed.startsWith(PREFIX, ignoreCase = true)) {
            return failure("Ссылка должна начинаться с jorey://")
        }
        val payload = trimmed.drop(PREFIX.length).trim()
        if (payload.isEmpty()) return failure("Пустая ссылка Jorey")
        if (payload.length > MAX_PAYLOAD_LENGTH) return failure("Ссылка Jorey слишком длинная")
        val bytes = decodeBase64Url(payload)
            ?: return failure("Не удалось декодировать ссылку Jorey")
        val json = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            ?: return failure("Ссылка Jorey не содержит корректный JSON")
        if (!json.has("version") || json.optInt("version", Int.MIN_VALUE) != 1) {
            return failure("Неподдерживаемая версия ссылки Jorey (нужна version=1)")
        }
        val wss = json.optString("wss", "").trim()
        if (!isValidIpPort(wss)) return failure("Некорректный адрес wss в ссылке Jorey")
        val https = json.optString("https", "").trim()
        if (!isValidIpPort(https)) return failure("Некорректный адрес https в ссылке Jorey")
        val tlsName = json.optString("tlsName", "").trim()
        if (tlsName.isEmpty()) return failure("В ссылке Jorey не указан tlsName")
        val caPem = json.optString("caPem", "")
        if (!caPem.contains(PEM_MARKER)) return failure("В ссылке Jorey нет корректного CA-сертификата")
        val seed = json.optString("seed", "")
        if (seed.isBlank()) return failure("В ссылке Jorey не указан seed")
        val psk = json.optString("psk", "")
        if (!PSK_REGEX.matches(psk)) return failure("Некорректный psk в ссылке Jorey (нужно 64 hex)")
        val clientId = if (json.has("clientId") && !json.isNull("clientId")) {
            val value = json.optString("clientId", "")
            if (!CLIENT_ID_REGEX.matches(value)) {
                return failure("Некорректный clientId в ссылке Jorey (нужно 32 hex)")
            }
            value
        } else {
            null
        }
        return Result.success(
            JoreyConfig(
                version = 1,
                wss = wss,
                https = https,
                tlsName = tlsName,
                caPem = caPem,
                seed = seed,
                clientId = clientId,
                psk = psk,
            ),
        )
    }

    private fun decodeBase64Url(payload: String): ByteArray? {
        val clean = payload.replace("\n", "").replace("\r", "").replace(" ", "").trim()
        if (clean.isEmpty()) return null
        val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
        return runCatching { Base64.getUrlDecoder().decode(padded) }
            .recoverCatching { Base64.getDecoder().decode(padded) }
            .getOrNull()
    }

    private fun isValidIpPort(value: String): Boolean {
        if (value.isEmpty() || value.any(Char::isWhitespace)) return false
        if (value.startsWith("[")) {
            val close = value.indexOf(']')
            if (close <= 1 || close + 2 > value.length || value[close + 1] != ':') return false
            val host = value.substring(1, close)
            val port = value.substring(close + 2).toIntOrNull() ?: return false
            return isIpv6(host) && !isLoopback(host) && port in 1..65535
        }
        val colon = value.lastIndexOf(':')
        if (colon <= 0) return false
        val host = value.substring(0, colon)
        val port = value.substring(colon + 1).toIntOrNull() ?: return false
        return IPV4_REGEX.matches(host) && !isLoopback(host) && port in 1..65535
    }

    private fun isIpv6(host: String): Boolean =
        host.contains(':') && IPV6_CHARS_REGEX.matches(host)

    private fun isLoopback(host: String): Boolean {
        val normalized = host.trim().removePrefix("[").removeSuffix("]").lowercase()
        return normalized == "0.0.0.0" || normalized == "::" || normalized == "::1" ||
            normalized == "localhost" || normalized.startsWith("127.")
    }

    private fun failure(message: String): Result<JoreyConfig> =
        Result.failure(IllegalArgumentException(message))
}
