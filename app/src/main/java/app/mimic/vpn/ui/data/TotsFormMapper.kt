package app.mimic.vpn.ui.data

import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.tots.TotsErrorMessages
import app.mimic.vpn.core.tots.TotsLink
import app.mimic.vpn.core.tots.TotsLinkException
import app.mimic.vpn.core.tots.TotsLinkParser
import app.mimic.vpn.core.tots.TotsMaxGroup
import app.mimic.vpn.core.tots.TotsVariant
import app.mimic.vpn.ui.AddField
import org.json.JSONObject
import java.util.UUID

/** Набор провайдеров варианта VK Workspace / MAX в форме профиля ToTS. */
enum class TotsWorkspaceMode(val wire: String) {
    WORKSPACE("vk-workspace"),
    WORKSPACE_MAX("vk-workspace+max"),
    MAX("max"),
}

/** Состояние ToTS-части формы ручного ввода/редактирования профиля. */
data class TotsFormState(
    val webrtcPort: String = TotsFormMapper.DEFAULT_WEBRTC_PORT.toString(),
    val deviceId: String = "",
    val mtu: String = TotsFormMapper.DEFAULT_MTU.toString(),
    val wbClientUserId: String = "",
    val wbServerUserId: String = "",
    val workspaceMode: TotsWorkspaceMode = TotsWorkspaceMode.WORKSPACE,
)

/** Поля формы ToTS, восстановленные из сохранённой ссылки профиля. */
data class TotsFormSeed(
    val host: String,
    val port: String,
    val secret: String,
    val state: TotsFormState,
)

/**
 * Преобразование полей формы ToTS в каноническую ссылку `tots://` и обратно.
 * Ссылка — единственный формат хранения профиля ToTS: её разбирает
 * [TotsLinkParser] при подключении и при редактировании. Поля провайдеров,
 * которых нет в форме (например, lanes/lane_workers ВБ Чата), сохраняются из
 * исходной ссылки при редактировании.
 */
object TotsFormMapper {

    const val DEFAULT_WEBRTC_PORT = 7800
    const val DEFAULT_TURN_PORT = 7801
    const val DEFAULT_MTU = TotsLink.DEFAULT_MTU

    const val ERR_PEER_REQUIRED = TotsErrorMessages.FORM_PEER_REQUIRED
    const val ERR_PEER_SPACES = TotsErrorMessages.FORM_PEER_SPACES
    const val ERR_PORT_REQUIRED = TotsErrorMessages.FORM_PORT_REQUIRED
    const val ERR_PORT_RANGE = TotsErrorMessages.FORM_PORT_RANGE
    const val ERR_PASSWORD_REQUIRED = TotsErrorMessages.FORM_PASSWORD_REQUIRED
    const val ERR_PASSWORD_SHORT = TotsErrorMessages.FORM_PASSWORD_SHORT
    const val ERR_WEBRTC_PORT = TotsErrorMessages.FORM_WEBRTC_PORT
    const val ERR_DEVICE_ID = TotsErrorMessages.FORM_DEVICE_ID
    const val ERR_MTU = TotsErrorMessages.FORM_MTU
    const val ERR_WB_CLIENT = TotsErrorMessages.FORM_WB_CLIENT
    const val ERR_WB_SERVER = TotsErrorMessages.FORM_WB_SERVER
    const val ERR_WB_SAME = TotsErrorMessages.FORM_WB_SAME

    private const val PROVIDER_WB_CHAT = "wb-chat"
    private const val PROVIDER_WORKSPACE = "vk-workspace"
    private const val PROVIDER_MAX = "max"

    private val ID_REGEX = Regex("^[A-Za-z0-9_.:-]{1,256}$")

    private val TOTS_PROTOCOLS = setOf(Protocol.TOTS_VB_CHAT, Protocol.TOTS_VK_WORKSPACE_MAX)

    fun supports(protocol: Protocol): Boolean = protocol in TOTS_PROTOCOLS

    fun variantFor(protocol: Protocol): TotsVariant = when (protocol) {
        Protocol.TOTS_VK_WORKSPACE_MAX -> TotsVariant.VK_WORKSPACE_MAX
        else -> TotsVariant.WB_CHAT
    }

    /**
     * Начальное состояние формы. Для VK Workspace / MAX по умолчанию выбирается
     * Workspace+MAX только при привязанном MAX, иначе — самодостаточный
     * VK Workspace (без ошибки MAX_NOT_BOUND).
     */
    fun defaultState(protocol: Protocol, maxBound: Boolean = false): TotsFormState = TotsFormState(
        deviceId = UUID.randomUUID().toString(),
        workspaceMode = if (protocol == Protocol.TOTS_VK_WORKSPACE_MAX && maxBound) {
            TotsWorkspaceMode.WORKSPACE_MAX
        } else {
            TotsWorkspaceMode.WORKSPACE
        },
    )

    /** Заполняет форму значениями из разобранной ссылки. */
    fun fromLink(link: TotsLink, protocol: Protocol): TotsFormSeed {
        val wbData = if (protocol == Protocol.TOTS_VB_CHAT) {
            link.providerData.optJSONObject(PROVIDER_WB_CHAT)
        } else {
            null
        }
        val workspaceMode = if (protocol == Protocol.TOTS_VK_WORKSPACE_MAX) {
            val hasWorkspace = link.providerData.optJSONObject(PROVIDER_WORKSPACE) != null
            val hasMax = link.providerData.optJSONObject(PROVIDER_MAX) != null
            when {
                hasWorkspace && hasMax -> TotsWorkspaceMode.WORKSPACE_MAX
                hasMax -> TotsWorkspaceMode.MAX
                else -> TotsWorkspaceMode.WORKSPACE
            }
        } else {
            TotsWorkspaceMode.WORKSPACE
        }
        return TotsFormSeed(
            host = link.peer,
            port = link.turnPort.toString(),
            secret = link.password,
            state = TotsFormState(
                webrtcPort = link.webrtcPort.toString(),
                deviceId = link.deviceId,
                mtu = link.mtu.toString(),
                wbClientUserId = wbData?.optString("client_user_id").orEmpty(),
                wbServerUserId = wbData?.optString("server_user_id").orEmpty(),
                workspaceMode = workspaceMode,
            ),
        )
    }

    /** Восстанавливает поля формы из сохранённой ссылки `tots://` (или старого JSON). */
    fun fromStoredConfig(raw: String?, protocol: Protocol): TotsFormSeed? {
        if (!supports(protocol)) return null
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (text.startsWith(TotsLink.SCHEME, ignoreCase = true)) {
            val link = TotsLinkParser.parseOrNull(text) ?: return null
            return fromLink(link, protocol)
        }
        if (text.startsWith("{")) {
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: return null
            val host = obj.optString("host").trim()
            val port = obj.optString("port").trim().ifEmpty { DEFAULT_TURN_PORT.toString() }
            return TotsFormSeed(
                host = host,
                port = port,
                secret = obj.optString("secret"),
                state = defaultState(protocol, maxBound = false),
            )
        }
        return null
    }

    /**
     * Проверяет поля формы ToTS. Возвращает русские сообщения об ошибках по
     * полям; [maxGroupId] — текущая привязка MAX устройства. Если выбран MAX, а
     * привязки нет, возвращается [TotsErrorMessages.MAX_NOT_BOUND].
     */
    fun validate(
        protocol: Protocol,
        host: String,
        port: String,
        password: String,
        state: TotsFormState,
        maxGroupId: String?,
    ): Map<AddField, String> {
        val errors = linkedMapOf<AddField, String>()
        val trimmedHost = host.trim()
        when {
            trimmedHost.isEmpty() -> errors[AddField.HOST] = ERR_PEER_REQUIRED
            trimmedHost.any(Char::isWhitespace) -> errors[AddField.HOST] = ERR_PEER_SPACES
        }
        val portText = port.trim()
        when {
            portText.isEmpty() -> errors[AddField.PORT] = ERR_PORT_REQUIRED
            portText.toIntOrNull()?.takeIf { it in 1..65535 } == null ->
                errors[AddField.PORT] = ERR_PORT_RANGE
        }
        when {
            password.isEmpty() -> errors[AddField.SECRET] = ERR_PASSWORD_REQUIRED
            password.toByteArray(Charsets.UTF_8).size < TotsLink.MIN_PASSWORD_BYTES ->
                errors[AddField.SECRET] = ERR_PASSWORD_SHORT
        }
        if (state.webrtcPort.trim().toIntOrNull()?.takeIf { it in 1..65535 } == null) {
            errors[AddField.WEBRTC_PORT] = ERR_WEBRTC_PORT
        }
        if (parseUuid(state.deviceId) == null) {
            errors[AddField.DEVICE_ID] = ERR_DEVICE_ID
        }
        if (state.mtu.trim().toIntOrNull()?.takeIf { it in TotsLink.MIN_MTU..TotsLink.MAX_MTU } == null) {
            errors[AddField.MTU] = ERR_MTU
        }
        when (protocol) {
            Protocol.TOTS_VB_CHAT -> validateWbAccounts(state, errors)
            Protocol.TOTS_VK_WORKSPACE_MAX -> {
                if (state.workspaceMode != TotsWorkspaceMode.WORKSPACE &&
                    TotsMaxGroup.normalize(maxGroupId) == null
                ) {
                    errors[AddField.TOTS_MAX] = TotsErrorMessages.MAX_NOT_BOUND
                }
            }
            else -> Unit
        }
        return errors
    }

    /**
     * Собирает каноническую ссылку `tots://` из полей формы. [base] — разобранная
     * сохранённая ссылка при редактировании: из неё переносятся данные
     * провайдеров, которых нет в форме.
     */
    @Throws(TotsLinkException::class)
    fun buildLink(
        protocol: Protocol,
        host: String,
        turnPort: String,
        password: String,
        state: TotsFormState,
        base: TotsLink? = null,
    ): String {
        val trimmedHost = host.trim()
        if (trimmedHost.isEmpty()) throw TotsLinkException(ERR_PEER_REQUIRED)
        if (trimmedHost.any(Char::isWhitespace)) throw TotsLinkException(ERR_PEER_SPACES)
        val turn = parsePort(turnPort, ERR_PORT_REQUIRED, ERR_PORT_RANGE)
        if (password.isEmpty()) throw TotsLinkException(ERR_PASSWORD_REQUIRED)
        if (password.toByteArray(Charsets.UTF_8).size < TotsLink.MIN_PASSWORD_BYTES) {
            throw TotsLinkException(ERR_PASSWORD_SHORT)
        }
        val webrtc = parsePort(state.webrtcPort, ERR_WEBRTC_PORT, ERR_WEBRTC_PORT)
        val mtu = state.mtu.trim().toIntOrNull()
            ?.takeIf { it in TotsLink.MIN_MTU..TotsLink.MAX_MTU }
            ?: throw TotsLinkException(ERR_MTU)
        val deviceId = parseUuid(state.deviceId) ?: throw TotsLinkException(ERR_DEVICE_ID)

        val providerData = base?.providerData?.let { JSONObject(it.toString()) } ?: JSONObject()
        val provider = when (protocol) {
            Protocol.TOTS_VB_CHAT -> buildWbProviderData(state, providerData)
            Protocol.TOTS_VK_WORKSPACE_MAX -> buildWorkspaceMaxProviderData(state, providerData, base)
            else -> throw TotsLinkException(TotsErrorMessages.LINK_UNSUPPORTED_PROVIDER)
        }

        val link = TotsLink(
            version = 1,
            peer = trimmedHost,
            webrtcPort = webrtc,
            turnPort = turn,
            password = password,
            deviceId = deviceId.toString(),
            provider = provider,
            providerData = providerData,
            mtu = mtu,
        )
        return link.encodeUri()
    }

    private fun buildWbProviderData(state: TotsFormState, providerData: JSONObject): String {
        val clientId = state.wbClientUserId.trim()
        val serverId = state.wbServerUserId.trim()
        if (!validId(clientId)) throw TotsLinkException(ERR_WB_CLIENT)
        if (!validId(serverId)) throw TotsLinkException(ERR_WB_SERVER)
        if (clientId == serverId) throw TotsLinkException(ERR_WB_SAME)
        val wb = providerData.optJSONObject(PROVIDER_WB_CHAT)?.let { JSONObject(it.toString()) }
            ?: JSONObject()
        wb.put("client_user_id", clientId)
        wb.put("server_user_id", serverId)
        providerData.put(PROVIDER_WB_CHAT, wb)
        return PROVIDER_WB_CHAT
    }

    private fun buildWorkspaceMaxProviderData(
        state: TotsFormState,
        providerData: JSONObject,
        base: TotsLink?,
    ): String {
        val hasWorkspace = providerData.optJSONObject(PROVIDER_WORKSPACE) != null
        val hasMax = providerData.optJSONObject(PROVIDER_MAX) != null
        return when (state.workspaceMode) {
            TotsWorkspaceMode.WORKSPACE -> {
                providerData.remove(PROVIDER_MAX)
                if (!hasWorkspace) providerData.put(PROVIDER_WORKSPACE, JSONObject())
                PROVIDER_WORKSPACE
            }
            TotsWorkspaceMode.WORKSPACE_MAX -> {
                if (!hasWorkspace) providerData.put(PROVIDER_WORKSPACE, JSONObject())
                if (!hasMax) providerData.put(PROVIDER_MAX, JSONObject())
                if (base?.provider == PROVIDER_MAX) PROVIDER_MAX else PROVIDER_WORKSPACE
            }
            TotsWorkspaceMode.MAX -> {
                providerData.remove(PROVIDER_WORKSPACE)
                if (!hasMax) providerData.put(PROVIDER_MAX, JSONObject())
                PROVIDER_MAX
            }
        }
    }

    private fun validateWbAccounts(state: TotsFormState, errors: MutableMap<AddField, String>) {
        val clientId = state.wbClientUserId.trim()
        val serverId = state.wbServerUserId.trim()
        if (!validId(clientId)) errors[AddField.TOTS_WB_CLIENT] = ERR_WB_CLIENT
        if (!validId(serverId)) {
            errors[AddField.TOTS_WB_SERVER] = ERR_WB_SERVER
        } else if (validId(clientId) && clientId == serverId) {
            errors[AddField.TOTS_WB_SERVER] = ERR_WB_SAME
        }
    }

    private fun validId(value: String): Boolean = ID_REGEX.matches(value)

    private fun parsePort(raw: String, emptyError: String, rangeError: String): Int {
        val text = raw.trim()
        if (text.isEmpty()) throw TotsLinkException(emptyError)
        return text.toIntOrNull()?.takeIf { it in 1..65535 } ?: throw TotsLinkException(rangeError)
    }

    private fun parseUuid(raw: String): UUID? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        return runCatching { UUID.fromString(text) }.getOrNull()
    }
}
