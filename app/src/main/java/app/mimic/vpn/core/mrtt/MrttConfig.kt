package app.mimic.vpn.core.mrtt

import org.json.JSONObject
import java.security.MessageDigest

/**
 * Конфигурация профиля MRTT. Соответствует полям `mrtt`-профиля референса
 * (provider, serverAccess, binding, useServer, workers, client_port,
 * turn_transport, srtp_mode) и настройкам владельца: Источник TURN,
 * Воркеры, TCP/TLS.
 */
data class MrttConfig(
    val name: String = "",
    val server: String = "",
    val serverPort: Int = DEFAULT_SERVER_PORT,
    val password: String = "",
    val provider: String = "vk",
    val turnSource: String = "",
    val serverAccess: String = "",
    val binding: String = "",
    val useServer: Boolean = true,
    val workers: Int = DEFAULT_WORKERS,
    val clientPort: Int = DEFAULT_CLIENT_PORT,
    val diagKey: String = "",
    val turnTransport: String = "udp",
    val srtpMode: String = "auto",
    val customTurnIps: String = "",
    /** Rawline: device_id профиля (пусто — берётся device_id установки). */
    val deviceId: String = "",
) {

    /** Правила валидности профиля из parseFromJson референса. */
    fun validationError(): String? {
        if (server.isBlank() || serverPort !in 1..65535) return MrttErrorMessages.SERVER_REQUIRED
        if (password.isBlank() || password.toByteArray(Charsets.UTF_8).size > MrttLink.MAX_PASSWORD_BYTES ||
            password.any { it == '|' || it.isISOControl() }
        ) return MrttErrorMessages.PASSWORD_INVALID
        if (provider !in PROVIDERS) return MrttErrorMessages.PROFILE_CORRUPT
        if (srtpMode !in SRTP_MODES) return MrttErrorMessages.PROFILE_CORRUPT
        if (clientPort !in 1..65535) return MrttErrorMessages.PROFILE_CORRUPT
        if (diagKey.length > MrttLink.MAX_DIAG_KEY_LENGTH) return MrttErrorMessages.PROFILE_CORRUPT
        if (serverAccess().length > MrttLink.MAX_SERVER_ACCESS_LENGTH) return MrttErrorMessages.PROFILE_CORRUPT
        if (binding.length > MAX_BINDING_LENGTH) return MrttErrorMessages.PROFILE_CORRUPT
        return null
    }

    /** Есть ли серверный доступ (привязка v3 или `sa` с dk/dns либо выбор сервера). */
    fun hasServerBinding(): Boolean {
        if (binding.isNotEmpty()) return true
        val access = MrttLink.parseObject(serverAccess) ?: return false
        return access.optBoolean("server_selected") ||
            (access.optString("dk").isNotEmpty() && access.optString("dns").isNotEmpty())
    }

    /** TurnBindings.forProfile референса: grant из привязки, иначе из пароля конфига. */
    fun serverBinding(wanted: String): JSONObject {
        val peer = MrttLink.displayAddress(server, serverPort)
        val grant: JSONObject
        if (binding.isNotEmpty()) {
            val saved = MrttLink.parseObject(binding)
                ?: throw IllegalStateException(MrttErrorMessages.PROFILE_CORRUPT)
            grant = MrttLink.bindingGrants(saved).lastOrNull { it.optString("provider") == wanted }
                ?: throw IllegalStateException(MrttErrorMessages.LINK_NO_BINDING)
        } else {
            val access = MrttLink.parseObject(serverAccess)
                ?: throw IllegalStateException(MrttErrorMessages.LINK_NOT_SECURE)
            require(access.optString("pin").startsWith("sha256/")) { MrttErrorMessages.LINK_NOT_SECURE }
            val apiPort = (if (access.has("bp")) access.optInt("bp") else BINDING_PORT)
                .takeIf { it in 1..65535 } ?: BINDING_PORT
            grant = JSONObject()
                .put("provider", wanted)
                .put("peer", peer)
                .put("url", "https://${MrttLink.displayAddress(server, apiPort)}/api/turn-binding")
                .put("grant", bindingGrant(wanted, password))
                .put("workers", MAX_WORKERS)
                .put("pin", access.optString("pin"))
                .put("dns", access.optString("dns"))
                .put("dk", access.optString("dk"))
        }
        require(grant.optString("peer") == peer) { MrttErrorMessages.BINDING_MISMATCH }
        check(grant.optString("dns").isEmpty() == grant.optString("dk").isEmpty()) {
            MrttErrorMessages.BINDING_INCOMPLETE
        }
        require(grant.optString("pin").isNotEmpty()) { MrttErrorMessages.LINK_NOT_SECURE }
        check(MrttLink.validGrant(grant, peer)) { MrttErrorMessages.BINDING_INVALID }
        return grant
    }

    private fun serverAccess(): String = serverAccess

    fun toJson(): JSONObject = JSONObject()
        .put("type", "mrtt")
        .put("tag", name)
        .put("server", server)
        .put("server_port", serverPort)
        .put("password", password)
        .put("provider", provider)
        .put("turn_source", turnSource)
        .put("server_access", serverAccess)
        .put("binding", binding)
        .put("use_server", useServer)
        .put("workers", workers)
        .put("client_port", clientPort)
        .put("diag_key", diagKey)
        .put("turn_transport", turnTransport)
        .put("srtp_mode", srtpMode)
        .put("custom_turn_ips", customTurnIps)
        .put("device_id", deviceId)

    companion object {
        const val MAX_WORKERS = 100
        const val DEFAULT_WORKERS = 9
        const val DEFAULT_SERVER_PORT = 46000
        const val DEFAULT_CLIENT_PORT = 9000
        const val BINDING_PORT = 56002
        const val MAX_BINDING_LENGTH = 8192
        val PROVIDERS = listOf("vk", "max", "teams")
        val SRTP_MODES = listOf("auto", "wrap", "dtls")

        /** Поля JSON профиля (exportToJson референса). */
        fun fromJson(obj: JSONObject): MrttConfig? {
            if (obj.optString("type") != "mrtt") return null
            val binding = obj.optString("binding")
            val serverAccess = obj.optString("server_access")
            val config = MrttConfig(
                name = obj.optString("tag").ifEmpty { obj.optString("name") },
                server = obj.optString("server").trim(),
                serverPort = if (obj.has("server_port")) obj.optInt("server_port") else DEFAULT_SERVER_PORT,
                password = obj.optString("password"),
                provider = obj.optString("provider").ifEmpty {
                    if (obj.optString("transport") == "max") "max" else "vk"
                },
                turnSource = obj.optString("turn_source"),
                serverAccess = if (MrttLink.parseObject(serverAccess) != null) serverAccess else "",
                binding = binding,
                useServer = when {
                    obj.has("use_server") -> obj.optBoolean("use_server")
                    MrttLink.parseObject(binding)?.has("server_selected") == true ->
                        MrttLink.parseObject(binding)!!.optBoolean("server_selected")
                    MrttLink.parseObject(binding) == null &&
                        MrttLink.parseObject(serverAccess)?.has("server_selected") == true ->
                        MrttLink.parseObject(serverAccess)!!.optBoolean("server_selected")
                    else -> true
                },
                workers = (if (obj.has("workers")) obj.optInt("workers") else DEFAULT_WORKERS)
                    .coerceIn(1, MAX_WORKERS),
                clientPort = if (obj.has("client_port")) obj.optInt("client_port") else DEFAULT_CLIENT_PORT,
                diagKey = obj.optString("diag_key"),
                turnTransport = when (val value = obj.optString("turn_transport").trim().lowercase()) {
                    "", "udp" -> "udp"
                    else -> "tcp"
                },
                srtpMode = obj.optString("srtp_mode").ifEmpty { "auto" },
                customTurnIps = obj.optString("custom_turn_ips").trim(),
                deviceId = obj.optString("device_id"),
            )
            return config.takeIf { it.validationError() == null }
        }

        /** mrtt-turn-binding референса: SHA-256 от провайдера и пароля конфига. */
        fun bindingGrant(provider: String, password: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("mrtt-turn-binding\u0000$provider\u0000$password".toByteArray(Charsets.UTF_8))
            return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }
    }
}
