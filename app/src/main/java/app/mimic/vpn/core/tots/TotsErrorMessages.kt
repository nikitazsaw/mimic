package app.mimic.vpn.core.tots

/** Русские сообщения об ошибках и статусах ToTS. */
object TotsErrorMessages {
    const val LINK_SCHEME = "Ссылка ToTS должна начинаться с tots://"
    const val LINK_BASE64 = "Ссылка ToTS повреждена: неверная base64-кодировка"
    const val LINK_JSON = "Ссылка ToTS повреждена: не JSON-объект"
    const val LINK_VERSION = "Неподдерживаемая версия ссылки ToTS"
    const val LINK_PEER = "В ссылке ToTS не указан сервер (peer)"
    const val LINK_PORTS = "В ссылке ToTS некорректные порты"
    const val LINK_PASSWORD = "Пароль в ссылке ToTS короче 8 символов"
    const val LINK_MTU = "MTU в ссылке ToTS должен быть в диапазоне 576..1400"
    const val LINK_DEVICE_ID = "В ссылке ToTS некорректный device_id (нужен UUID)"
    const val LINK_PROVIDER = "В ссылке ToTS неизвестный провайдер"
    const val LINK_PROVIDER_DATA = "В ссылке ToTS поле provider_data должно быть объектом"
    const val LINK_UNSUPPORTED_PROVIDER =
        "Ссылка ToTS не содержит провайдеров ВБ Чата, VK Workspace или MAX"

    fun missingPrimaryProvider(provider: String): String =
        "В ссылке ToTS нет данных основного провайдера $provider"

    fun providerDataNotObject(provider: String): String =
        "В ссылке ToTS provider_data.$provider должен быть объектом"

    const val NO_WB_CHAT_PROVIDER = "Ссылка не для ВБ Чата: нет provider_data[\"wb-chat\"]"
    const val WB_CHAT_ACCOUNTS = "В ссылке ToTS некорректные ID аккаунтов ВБ Чата"
    const val NO_WORKSPACE_PROVIDERS = "В ссылке нет провайдеров VK Workspace или MAX"
    const val MAX_NOT_BOUND = "MAX не привязан — нажмите «Привязать» в настройках профиля"
    const val MAX_TURN_NOT_READY =
        "MAX не выдал TURN-назначение: откройте приложение Mimic и проверьте вход в MAX"
    const val MAX_BINDING_INVALID = "Привязка MAX повреждена — привяжите группу заново"
    const val WEIGHTS_SUM = "Сумма долей провайдеров должна быть 100"
    const val WEIGHTS_PROVIDER = "Доли указаны для провайдера, которого нет в ссылке"

    const val FORM_PEER_REQUIRED = "Укажите сервер"
    const val FORM_PEER_SPACES = "Адрес не должен содержать пробелы"
    const val FORM_PORT_REQUIRED = "Укажите порт TURN"
    const val FORM_PORT_RANGE = "Порт от 1 до 65535"
    const val FORM_PASSWORD_REQUIRED = "Укажите пароль подключения"
    const val FORM_PASSWORD_SHORT = "Пароль должен быть не короче 8 символов"
    const val FORM_WEBRTC_PORT = "Порт WebRTC от 1 до 65535"
    const val FORM_DEVICE_ID = "Укажите device_id (UUID)"
    const val FORM_MTU = "MTU должен быть в диапазоне 576..1400"
    const val FORM_WB_CLIENT = "Укажите ID аккаунта клиента ВБ Чата"
    const val FORM_WB_SERVER = "Укажите ID аккаунта сервера ВБ Чата"
    const val FORM_WB_SAME = "ID аккаунта клиента и сервера должны отличаться"

    const val WB_SESSION_MISSING =
        "Нет сессии ВБ Чата: войдите в ВБ Чат под аккаунтом клиента или импортируйте session.wb-session"
    const val WB_SESSION_INVALID = "Файл сессии ВБ Чата повреждён или устарел — войдите заново"

    fun wbSessionWrongAccount(expected: String): String =
        "Сессия ВБ Чата сохранена для другого аккаунта (нужен $expected) — войдите под ним"

    const val CORE_NOT_INSTALLED = "Ядро ToTS не установлено для этой архитектуры"
    const val CORE_TIMEOUT = "Ядро ToTS не ответило вовремя"
    const val CORE_START_FAILED = "Не удалось запустить ядро ToTS"
    const val TUN_TIMEOUT = "Ядро ToTS не приняло TUN-интерфейс"
    const val TUN_CONNECT_TIMEOUT = "Ядро ToTS не подключилось к TUN-интерфейсу"
    const val NO_PROFILE = "Профиль ToTS не выбран"
    const val CONNECTION_LOST = "Соединение ToTS потеряно"
    const val TUN_CLOSED = "TUN-интерфейс закрыт"
    const val UNKNOWN_CORE_ERROR = "Ошибка ядра ToTS"
    const val PAGE_SIZE_16K = "Ядро ToTS не поддерживает 16 КБ страницы памяти устройства"

    fun processExited(exitCode: Int): String =
        "Ядро ToTS завершилось (код $exitCode)"
}
