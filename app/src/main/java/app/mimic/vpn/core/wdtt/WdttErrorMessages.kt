package app.mimic.vpn.core.wdtt

/** Русские сообщения об ошибках и статусах WDTT Plus. */
object WdttErrorMessages {
    const val CORE_NOT_INSTALLED = "Ядро WDTT Plus не установлено для этой архитектуры"
    const val CORE_START_FAILED = "Не удалось запустить ядро WDTT Plus"
    const val CORE_TIMEOUT = "Ядро WDTT Plus не ответило вовремя"
    const val CONNECTION_LOST = "Соединение потеряно"
    const val NO_PROFILE = "Профиль WDTT не выбран"
    const val PROFILE_CORRUPT = "Профиль WDTT повреждён"
    const val LINK_INVALID = "Ссылка недействительна или устарела"
    const val SERVER_REQUIRED = "Проверьте адрес и порт сервера"
    const val PASSWORD_INVALID = "Проверьте пароль профиля"
    const val HASHES_REQUIRED = "Добавьте хеши VK в профиль или выберите источник TURN VK Teams"
    const val SOCKS_NOT_READY = "Мост WDTT Plus не открыл SOCKS-порт"

    /** Порог START_CONFIG, который ядро читает по stdin (base64 url-safe без набивки). */
    const val START_CONFIG_PREFIX = "START_CONFIG|"
}
