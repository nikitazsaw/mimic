package app.mimic.vpn.core.rovs

/** Русские сообщения об ошибках и статусах RoVS. */
object RovsErrorMessages {
    const val INVALID_PASSWORD = "Неверный пароль подключения"
    const val PASSWORD_EXPIRED = "Срок действия пароля истёк"
    const val ACCOUNT_DEACTIVATED = "Аккаунт деактивирован"
    const val PROTOCOL_MISMATCH = "Клиент и сервер используют разные версии протокола"
    const val CAPTCHA_REQUIRED = "Требуется подтверждение VK (капча)"
    const val CALL_UNAVAILABLE = "Хеш/звонок недоступен"
    const val NO_TUN_CONF = "Сервер не выдал конфигурацию TUN"
    const val TUN_NOT_ACCEPTED = "Ядро не приняло TUN-интерфейс"
    const val CORE_NOT_INSTALLED = "Ядро RoVS не установлено для этой архитектуры"
    const val PROFILE_CORRUPT = "Профиль RoVS повреждён"
    const val CONNECTION_LOST = "Соединение потеряно"
    const val NO_PROFILE = "Профиль RoVS не выбран"
    const val CORE_TIMEOUT = "Ядро RoVS не ответило вовремя"
    const val CORE_START_FAILED = "Не удалось запустить ядро RoVS"
    const val HASH_REQUIRED = "Не указаны хеши VK для VK Звонков"
    const val PASSWORD_REQUIRED = "Не указан пароль подключения"
    const val VK_TOKEN_REQUIRED = "Не указан VK access token"
    const val UNKNOWN_CORE_ERROR = "Ошибка ядра RoVS"
    const val TUN_HANDOFF_CANCELLED = "Передача TUN отменена"

    fun fatalError(code: String, message: String): String {
        val normalized = message.trim()
        val lower = normalized.lowercase()
        val codeLower = code.trim().lowercase()
        val authRejected = codeLower == "authentication_rejected" ||
            codeLower.contains("auth") ||
            lower.contains("fatal_auth") ||
            lower.contains("invalid password") ||
            lower.contains("wrong password") ||
            lower.contains("неверный пароль")
        if (authRejected) {
            return when {
                lower.contains("истёк") || lower.contains("expired") -> PASSWORD_EXPIRED
                lower.contains("деактивирован") || lower.contains("deactivated") -> ACCOUNT_DEACTIVATED
                else -> INVALID_PASSWORD
            }
        }
        if (codeLower.contains("protocol") || lower.contains("fatal_protocol")) {
            return PROTOCOL_MISMATCH
        }
        if (codeLower.contains("captcha") || lower.contains("captcha")) {
            return CAPTCHA_REQUIRED
        }
        return normalized.ifBlank { UNKNOWN_CORE_ERROR }
    }

    fun callUnavailable(hash: String, code: Int): String =
        "$CALL_UNAVAILABLE: $hash (код $code)"

    fun processExited(exitCode: Int): String =
        "Ядро RoVS завершилось (код $exitCode)"
}
