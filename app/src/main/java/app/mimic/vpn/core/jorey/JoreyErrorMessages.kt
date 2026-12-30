package app.mimic.vpn.core.jorey

/** Русские сообщения об ошибках и статусах Jorey. */
object JoreyErrorMessages {
    const val CORE_NOT_INSTALLED = "Ядро Jorey не установлено для этой архитектуры"
    const val PROFILE_CORRUPT = "Профиль Jorey повреждён"
    const val NO_PROFILE = "Профиль Jorey не выбран"
    const val CORE_TIMEOUT = "Jorey не ответил вовремя"
    const val CORE_START_FAILED = "Не удалось запустить ядро Jorey"
    const val CONNECTION_LOST = "Соединение потеряно"
    const val TUN_HANDOFF_FAILED = "Ядро не приняло TUN-интерфейс"
    const val TUN_CONNECT_TIMEOUT = "Ядро Jorey не подключилось к сокету передачи TUN"
    const val TUN_TIMEOUT = "Не удалось передать TUN-интерфейс ядру Jorey"
    const val UNKNOWN_CORE_ERROR = "Ошибка ядра Jorey"

    fun processExited(exitCode: Int): String =
        "Ядро Jorey завершилось (код $exitCode)"
}
