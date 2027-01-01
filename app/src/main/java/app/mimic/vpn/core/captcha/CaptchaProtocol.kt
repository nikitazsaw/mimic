package app.mimic.vpn.core.captcha

/**
 * Протокол подтверждения VK между приложением и нативными ядрами
 * (qWDTT, CSQTT, MRTT, WDTT Plus) через stdout/stdin:
 *  - `VK_AUTH_REQUIRED|<hash>` -> `TURN_CREDS|<hash>|<base64>`
 *  - `CAPTCHA_SOLVE|<mode>|<uri>|<token>` -> `CAPTCHA_RESULT|<value>`
 *  - `CAPTCHA_SOLVE|<id>|<mode>|<uri>|<token>` (WDTT Plus) -> `CAPTCHA_RESULT|<id>|<value>`
 *  - ошибки передаются как `error:<код>`.
 */
enum class CaptchaClient(
    val numbered: Boolean,
    val visibleTimeoutMs: Long,
    val automaticTimeoutMs: Long,
) {
    QWDTT(numbered = false, visibleTimeoutMs = 60_000L, automaticTimeoutMs = 10_000L),
    CSQTT(numbered = false, visibleTimeoutMs = 60_000L, automaticTimeoutMs = 10_000L),
    MRTT(numbered = false, visibleTimeoutMs = 60_000L, automaticTimeoutMs = 10_000L),
    WDTTPLUS(numbered = true, visibleTimeoutMs = 180_000L, automaticTimeoutMs = 18_000L),
}

sealed interface CaptchaRequest {
    data class TurnCreds(val hash: String) : CaptchaRequest
    data class Captcha(
        val nativeId: String?,
        val mode: String,
        val uri: String,
        val token: String,
    ) : CaptchaRequest {
        val automatic: Boolean get() = mode == CaptchaProtocol.MODE_AUTO
    }
}

object CaptchaProtocol {
    const val PREFIX_CAPTCHA_SOLVE = "CAPTCHA_SOLVE|"
    const val PREFIX_VK_AUTH_REQUIRED = "VK_AUTH_REQUIRED|"
    const val PREFIX_CAPTCHA_RESULT = "CAPTCHA_RESULT|"
    const val PREFIX_TURN_CREDS = "TURN_CREDS|"
    const val MODE_AUTO = "auto"
    const val MAX_URI_LENGTH = 8192
    const val MAX_RESULT_LENGTH = 16384
    const val MAX_TURN_JSON_LENGTH = 12000
    const val MIN_HASH_LENGTH = 16
    const val MAX_HASH_LENGTH = 512
    val HASH_REGEX = Regex("[A-Za-z0-9_-]{16,512}")
    val NATIVE_ID_REGEX = Regex("[A-Za-z0-9_.:-]{1,128}")

    fun isRequestLine(line: String): Boolean =
        line.startsWith(PREFIX_CAPTCHA_SOLVE) || line.startsWith(PREFIX_VK_AUTH_REQUIRED)

    fun isProtocolLine(line: String): Boolean =
        isRequestLine(line) ||
            line.startsWith(PREFIX_CAPTCHA_RESULT) ||
            line.startsWith(PREFIX_TURN_CREDS)

    fun parse(line: String, client: CaptchaClient): CaptchaRequest? {
        val text = line.trim()
        if (text.startsWith(PREFIX_VK_AUTH_REQUIRED)) {
            val fields = text.split('|', limit = 3)
            if (fields.size != 2) return null
            val hash = fields[1]
            if (!HASH_REGEX.matches(hash)) return null
            return CaptchaRequest.TurnCreds(hash)
        }
        if (!text.startsWith(PREFIX_CAPTCHA_SOLVE)) return null
        return if (client.numbered) parseNumbered(text) else parseUnnumbered(text)
    }

    private fun parseUnnumbered(line: String): CaptchaRequest.Captcha? {
        val fields = line.split('|', limit = 4)
        if (fields.size != 4) return null
        val mode = fields[1]
        val uri = fields[2]
        val token = fields[3]
        if (uri.length > MAX_URI_LENGTH) return null
        return CaptchaRequest.Captcha(nativeId = null, mode = mode, uri = uri, token = token)
    }

    private fun parseNumbered(line: String): CaptchaRequest.Captcha? {
        val fields = line.split('|', limit = 5)
        if (fields.size != 5) return null
        val nativeId = fields[1]
        val mode = fields[2]
        val uri = fields[3]
        val token = fields[4]
        if (!NATIVE_ID_REGEX.matches(nativeId)) return null
        if (uri.length > MAX_URI_LENGTH) return null
        return CaptchaRequest.Captcha(nativeId = nativeId, mode = mode, uri = uri, token = token)
    }

    fun sanitizeValue(value: String): String? {
        if (value.isEmpty() || value.length > MAX_RESULT_LENGTH) return null
        if (value.any { it == '\n' || it == '\r' }) return null
        return value
    }

    fun answer(request: CaptchaRequest, value: String): String? {
        val safe = sanitizeValue(value) ?: return null
        return when (request) {
            is CaptchaRequest.TurnCreds -> PREFIX_TURN_CREDS + safe
            is CaptchaRequest.Captcha -> if (request.nativeId != null) {
                PREFIX_CAPTCHA_RESULT + request.nativeId + "|" + safe
            } else {
                PREFIX_CAPTCHA_RESULT + safe
            }
        }
    }

    fun errorValue(code: String): String {
        val clean = code.replace('\n', ' ').replace('\r', ' ').trim().take(200)
        return if (clean.startsWith("error:")) clean else "error:$clean"
    }
}

/** Строки ядра, которыми оно сообщает о неудачном прохождении проверки VK. */
object CaptchaFailure {
    const val MESSAGE = "Не удалось пройти проверку VK (капча)"
    private val PATTERN = Regex(
        "капча не решена|ошибка решения капчи|автоцепочка не прошла|" +
            "captcha (?:chain )?failed|captcha attempts exhausted|" +
            "webview captcha (?:failed|timed out)|captcha error|ошибка капчи|" +
            "VK confirmation unavailable",
        RegexOption.IGNORE_CASE,
    )

    fun matches(line: String): Boolean = PATTERN.containsMatchIn(line)
}
