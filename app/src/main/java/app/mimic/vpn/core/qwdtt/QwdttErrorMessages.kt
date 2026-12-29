package app.mimic.vpn.core.qwdtt

/** Русские сообщения об ошибках и статусах qWDTT. */
object QwdttErrorMessages {
    const val CORE_NOT_INSTALLED = "Ядро qWDTT не установлено для этой архитектуры"
    const val CORE_START_FAILED = "Не удалось запустить ядро qWDTT"
    const val CORE_TIMEOUT = "Ядро qWDTT не ответило вовремя"
    const val CONNECTION_LOST = "Соединение потеряно"
    const val NO_PROFILE = "Профиль qWDTT не выбран"
    const val PROFILE_CORRUPT = "Профиль qWDTT повреждён: ожидается ссылка wdtt:// или qwdtt:// либо JSON профиля"
    const val LINK_INVALID = "Ссылка недействительна или устарела"
    const val SERVER_REQUIRED = "Проверьте адрес и порт сервера"
    const val PASSWORD_INVALID = "Проверьте пароль профиля. Допускается до 256 символов без | и управляющих символов"
    const val HASH_TOO_SHORT = "Хеш VK слишком короткий (минимум 16 символов)"
    const val TUN_NOT_ACCEPTED = "Ядро не приняло TUN-интерфейс"
    const val TUN_HANDOFF_CANCELLED = "Передача TUN отменена"

    fun processExited(exitCode: Int): String = "Ядро qWDTT завершилось (код $exitCode)"
}
