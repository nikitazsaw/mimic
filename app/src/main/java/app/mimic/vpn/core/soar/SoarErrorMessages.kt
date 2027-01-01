package app.mimic.vpn.core.soar

/** Русские сообщения об ошибках и статусах Soar. */
object SoarErrorMessages {
    const val CORE_NOT_INSTALLED = "Ядро Soar не установлено для этой архитектуры"
    const val CORE_START_FAILED = "Не удалось запустить ядро Soar"
    const val CORE_TIMEOUT = "Ядро Soar не ответило вовремя"
    const val CONNECTION_LOST = "Соединение потеряно"
    const val PROFILE_CORRUPT = "Профиль Soar повреждён"
    const val LINK_INVALID = "Ссылка Soar недействительна или устарела"
    const val SERVER_REQUIRED = "Проверьте адрес и порт сервера Soar"
    const val KEY_INVALID = "Проверьте публичный ключ Soar"
    const val PROFILE_NOT_FOUND = "Профиль Soar не найден"

    /** Ошибка ядра из строки вывода `Soar: ...` — как startupFailure референса. */
    fun coreError(detail: String): String = "Ошибка Soar: $detail"

    fun processExited(code: Int): String = "Ядро Soar завершилось до готовности (код $code)"
}
