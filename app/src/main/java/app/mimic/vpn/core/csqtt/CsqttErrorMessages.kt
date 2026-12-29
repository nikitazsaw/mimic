package app.mimic.vpn.core.csqtt

/** Русские сообщения об ошибках и статусах CSQTT. */
object CsqttErrorMessages {
    const val CORE_NOT_INSTALLED = "Транспорт CSQTT не установлен для этой архитектуры"
    const val CORE_START_FAILED = "Не удалось запустить ядро CSQTT"
    const val CORE_TIMEOUT = "Ядро CSQTT не ответило вовремя"
    const val CONNECTION_LOST = "Соединение потеряно"
    const val NO_PROFILE = "Профиль CSQTT не выбран"
    const val PROFILE_CORRUPT = "Профиль CSQTT повреждён"
    const val LINK_INVALID = "Ссылка CSQTT недействительна или устарела"
    const val SOCKS_NOT_READY = "Мост CSQTT не открыл SOCKS-порт"
    fun processExited(code: Int): String = "Ядро CSQTT завершилось до готовности (код $code)"
}
