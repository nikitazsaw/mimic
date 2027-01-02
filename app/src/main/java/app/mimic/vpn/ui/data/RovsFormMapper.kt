package app.mimic.vpn.ui.data

import app.mimic.vpn.core.model.DomainRouting
import app.mimic.vpn.core.model.IpRouting
import app.mimic.vpn.core.model.RovsCaptchaMode
import app.mimic.vpn.core.model.RovsConfig
import app.mimic.vpn.core.model.RovsFingerprint
import app.mimic.vpn.core.model.RovsObfs
import app.mimic.vpn.core.model.RovsProvider
import app.mimic.vpn.core.model.RovsSrtpMode
import app.mimic.vpn.core.model.RovsTurnTransport
import app.mimic.vpn.core.model.RovsVkAuthMode
import app.mimic.vpn.core.model.RovsVkHashMode
import app.mimic.vpn.core.rovs.RovsErrorMessages
import app.mimic.vpn.core.rovs.RovsLinkParser
import app.mimic.vpn.ui.AddField

/** Состояние RoVS-части формы ручного ввода/редактирования профиля. */
data class RovsFormState(
    val provider: RovsProvider = RovsProvider.VK_WORKSPACE,
    val hashes: String = "",
    val workers: Int = RovsFormMapper.WORKERS_MIN,
    val advancedOpen: Boolean = false,
    val obfs: RovsObfs = RovsObfs.UNIFIED,
    val turnTransport: RovsTurnTransport = RovsTurnTransport.UDP,
    val srtpMode: RovsSrtpMode = RovsSrtpMode.AUTO,
    val fingerprint: RovsFingerprint = RovsFingerprint.FIREFOX,
    val clientIds: String = RovsConfig.DEFAULT_CLIENT_IDS,
    val captchaMode: RovsCaptchaMode = RovsCaptchaMode.AUTO,
    val turnHost: String = "",
    val turnPort: String = "",
    val customTurnIps: String = "",
    val domainEnabled: Boolean = false,
    val domainWhitelist: Boolean = false,
    val domainExcludeRu: Boolean = false,
    val domainTemplate: Boolean = false,
    val directDomains: String = "",
    val ipEnabled: Boolean = false,
    val ipWhitelist: Boolean = false,
    val directIps: String = "",
)

data class HashParseResult(
    val hashes: List<String>,
    val error: String?,
)

/**
 * Преобразование полей формы RoVS в [RovsConfig] и обратно, разбор хешей VK
 * и валидация с русскими сообщениями (те же правила, что у ядра RoVS).
 */
object RovsFormMapper {

    const val DEFAULT_PORT = 46000
    const val WORKERS_MIN = 10
    const val WORKERS_MAX = 100
    const val WORKERS_STEP = 10
    const val HASH_MIN_LENGTH = 16
    const val MAX_HASHES = RovsConfig.MAX_VK_HASHES

    const val ERR_HOST_EMPTY = "Укажите сервер"
    const val ERR_HOST_SPACES = "Адрес не должен содержать пробелы"
    const val ERR_HOST_INVALID = "Недопустимый адрес сервера RoVS"
    const val ERR_PORT_EMPTY = "Укажите порт"
    const val ERR_PORT_RANGE = "Порт от 1 до 65535"
    const val ERR_HASH_SHORT = "Хеш VK слишком короткий (минимум 16 символов)"
    const val ERR_HASH_TOO_MANY = "Можно указать не более 6 хешей VK"
    const val ERR_TURN_PORT = "Недопустимый порт TURN"
    const val ERR_PASSWORD_INVALID_CHARS = "Пароль подключения содержит недопустимые символы"
    const val ERR_PASSWORD_TOO_LONG = "Пароль подключения длиннее ${RovsConfig.MAX_PASSWORD_BYTES} байт"

    private val hashSeparators = Regex("[\\s,;]+")

    fun normalizeWorkers(value: Int): Int {
        val clamped = value.coerceIn(WORKERS_MIN, WORKERS_MAX)
        return ((clamped + WORKERS_STEP / 2) / WORKERS_STEP) * WORKERS_STEP
    }

    fun parseHashes(raw: String): HashParseResult {
        val tokens = raw.split(hashSeparators).map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) {
            return HashParseResult(emptyList(), RovsErrorMessages.HASH_REQUIRED)
        }
        val normalized = tokens.map { RovsLinkParser.stripVkUrlStatic(it) }
        if (normalized.any { it.length < HASH_MIN_LENGTH }) {
            return HashParseResult(emptyList(), ERR_HASH_SHORT)
        }
        val distinct = normalized.distinct()
        if (distinct.size > MAX_HASHES) {
            return HashParseResult(emptyList(), ERR_HASH_TOO_MANY)
        }
        return HashParseResult(distinct, null)
    }

    fun fromConfig(config: RovsConfig): RovsFormState = RovsFormState(
        provider = config.provider,
        hashes = config.hashes.joinToString("\n"),
        workers = config.normalizedWorkers(),
        advancedOpen = false,
        obfs = config.obfs,
        turnTransport = config.turnTransport,
        srtpMode = config.srtpMode,
        fingerprint = config.fingerprint,
        clientIds = config.clientIds,
        captchaMode = config.captchaMode,
        turnHost = config.turnHost.orEmpty(),
        turnPort = config.turnPort?.toString().orEmpty(),
        customTurnIps = config.customTurnIps.orEmpty(),
        domainEnabled = config.domainRouting.enabled,
        domainWhitelist = config.domainRouting.whitelist,
        domainExcludeRu = config.domainRouting.excludeRuZones,
        domainTemplate = config.domainRouting.templateDomains,
        directDomains = config.domainRouting.directDomains,
        ipEnabled = config.ipRouting.enabled,
        ipWhitelist = config.ipRouting.whitelist,
        directIps = config.ipRouting.directIps,
    )

    /**
     * Собирает конфигурацию RoVS из полей формы. [base] — ранее сохранённая
     * конфигурация при редактировании: из неё переносятся поля, которых нет
     * в форме (файлы доменов, генерация, соль сессии, VK-токен для auto_js).
     */
    fun toConfig(
        host: String,
        port: String,
        password: String,
        rovs: RovsFormState,
        base: RovsConfig? = null,
    ): RovsConfig {
        val workspace = rovs.provider == RovsProvider.VK_WORKSPACE
        val hashes = if (workspace) emptyList() else parseHashes(rovs.hashes).hashes
        val keepBase = base != null && base.provider == rovs.provider
        val vkHashMode = if (keepBase) base!!.vkHashMode else RovsVkHashMode.MANUAL
        val vkAuthMode = if (keepBase) base!!.vkAuthMode else RovsVkAuthMode.VKCALLS
        val vkToken = if (!workspace && keepBase && vkHashMode == RovsVkHashMode.AUTO_JS) {
            base!!.vkAccessToken
        } else {
            null
        }
        return RovsConfig(
            host = host.trim(),
            peerPort = port.trim().toIntOrNull() ?: 0,
            password = password.trim(),
            provider = rovs.provider,
            hashes = hashes,
            vkAccessToken = vkToken,
            workers = normalizeWorkers(rovs.workers),
            obfs = rovs.obfs,
            turnTransport = rovs.turnTransport,
            srtpMode = rovs.srtpMode,
            fingerprint = rovs.fingerprint,
            clientIds = rovs.clientIds.trim().ifBlank { RovsConfig.DEFAULT_CLIENT_IDS },
            captchaMode = rovs.captchaMode,
            turnHost = rovs.turnHost.trim().takeIf { it.isNotEmpty() },
            turnPort = rovs.turnPort.trim().toIntOrNull(),
            customTurnIps = rovs.customTurnIps.trim().takeIf { it.isNotEmpty() },
            domainRouting = DomainRouting(
                enabled = rovs.domainEnabled,
                whitelist = rovs.domainWhitelist,
                excludeRuZones = rovs.domainExcludeRu,
                templateDomains = rovs.domainTemplate,
                directDomains = rovs.directDomains.trim(),
                domainFiles = base?.domainRouting?.domainFiles.orEmpty(),
            ),
            ipRouting = IpRouting(
                enabled = rovs.ipEnabled,
                whitelist = rovs.ipWhitelist,
                directIps = rovs.directIps.trim(),
            ),
            vkHashMode = vkHashMode,
            vkAuthMode = vkAuthMode,
            generationId = base?.generationId,
            sessionSalt = base?.sessionSalt,
        )
    }

    /**
     * [base] — сохранённая конфигурация при редактировании: профиль из ссылки
     * с VK-токеном (auto_js) хранит токен вместо хешей, поэтому пустые хеши в
     * форме для него допустимы — токен переносится в [toConfig].
     */
    fun validate(
        host: String,
        port: String,
        password: String,
        rovs: RovsFormState,
        base: RovsConfig? = null,
    ): Map<AddField, String> {
        val errors = linkedMapOf<AddField, String>()
        val trimmedHost = host.trim()
        when {
            trimmedHost.isEmpty() -> errors[AddField.HOST] = ERR_HOST_EMPTY
            trimmedHost.any(Char::isWhitespace) -> errors[AddField.HOST] = ERR_HOST_SPACES
            !RovsConfig.isUsableHost(trimmedHost) -> errors[AddField.HOST] = ERR_HOST_INVALID
        }
        val portText = port.trim()
        val portNumber = portText.toIntOrNull()
        when {
            portText.isEmpty() -> errors[AddField.PORT] = ERR_PORT_EMPTY
            portNumber == null || portNumber !in 1..65535 -> errors[AddField.PORT] = ERR_PORT_RANGE
        }
        val trimmedPassword = password.trim()
        when {
            trimmedPassword.isEmpty() -> errors[AddField.SECRET] = RovsErrorMessages.PASSWORD_REQUIRED
            trimmedPassword.any(Char::isWhitespace) ||
                trimmedPassword.any { it == '|' || it.isISOControl() } ->
                errors[AddField.SECRET] = ERR_PASSWORD_INVALID_CHARS

            trimmedPassword.toByteArray(Charsets.UTF_8).size > RovsConfig.MAX_PASSWORD_BYTES ->
                errors[AddField.SECRET] = ERR_PASSWORD_TOO_LONG
        }
        if (rovs.provider == RovsProvider.VK_CALLS) {
            val keepAutoJs = base != null && base.provider == rovs.provider &&
                base.vkHashMode == RovsVkHashMode.AUTO_JS && !base.vkAccessToken.isNullOrBlank()
            if (!(keepAutoJs && rovs.hashes.isBlank())) {
                parseHashes(rovs.hashes).error?.let { errors[AddField.HASHES] = it }
            }
        }
        val turnPort = rovs.turnPort.trim()
        if (turnPort.isNotEmpty()) {
            val turnNumber = turnPort.toIntOrNull()
            if (turnNumber == null || turnNumber !in 1..65535) {
                errors[AddField.TURN_PORT] = ERR_TURN_PORT
            }
        }
        return errors
    }
}
