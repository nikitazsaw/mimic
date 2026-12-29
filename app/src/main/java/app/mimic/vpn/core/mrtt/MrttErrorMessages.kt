package app.mimic.vpn.core.mrtt

/** Русские сообщения об ошибках и статусах MRTT. */
object MrttErrorMessages {
    const val CORE_NOT_INSTALLED = "Ядро MRTT не установлено для этой архитектуры"
    const val CORE_START_FAILED = "Не удалось запустить ядро MRTT"
    const val CORE_TIMEOUT = "Ядро MRTT не ответило вовремя"
    const val CONNECTION_LOST = "Соединение потеряно"
    const val NO_PROFILE = "Профиль MRTT не выбран"
    const val PROFILE_CORRUPT = "Профиль MRTT повреждён: ожидается ссылка mrtt:// или JSON профиля"
    const val LINK_INVALID = "Ссылка mrtt:// недействительна или устарела"
    const val LINK_NOT_SECURE = "В ссылке нет отпечатка сертификата сервера. Попросите у владельца сервера новую ссылку на конфиг."
    const val LINK_NO_BINDING = "В этом профиле нет серверного доступа для выбранного провайдера"
    const val BINDING_MISMATCH = "У привязки другой адрес или порт подключения"
    const val BINDING_INCOMPLETE = "Неполные параметры MDTT. Обновите ссылку профиля."
    const val BINDING_INVALID = "Некорректные данные серверной привязки. Обновите ссылку профиля."
    const val SERVER_REQUIRED = "Проверьте адрес и порт сервера"
    const val PASSWORD_INVALID = "Проверьте пароль профиля. Допускается до 256 символов без | и управляющих символов"
    const val ACCOUNT_REQUIRED = "Привяжите аккаунт VK или MAX либо используйте профиль с серверной привязкой (VK Teams)"
    const val TUN_NOT_ACCEPTED = "Ядро не приняло TUN-интерфейс"
    const val TUN_HANDOFF_CANCELLED = "Передача TUN отменена"

    fun processExited(exitCode: Int): String = "Ядро MRTT завершилось (код $exitCode)"
}
