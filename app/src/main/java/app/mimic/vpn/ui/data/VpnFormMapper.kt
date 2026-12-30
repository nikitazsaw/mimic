package app.mimic.vpn.ui.data

import app.mimic.vpn.core.csqtt.CsqttLink
import app.mimic.vpn.core.jorey.JoreyLinkParser
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.mrtt.MrttLink
import app.mimic.vpn.core.qwdtt.QwdttLink
import app.mimic.vpn.core.soar.SoarConfig
import app.mimic.vpn.core.soar.SoarLink
import app.mimic.vpn.core.wdtt.WdttLink
import org.json.JSONArray
import org.json.JSONObject

/** Источник TURN для qWDTT/WDTT: VK Teams без аккаунта, VK Teams с аккаунтом, VK, MAX. */
enum class VpnTurnSource(val wire: String) {
    TEAMS("teams"),
    TEAMS_ACCOUNT("teams_account"),
    VK("vk"),
    MAX("max"),
}

/** Состояние формы qWDTT/WDTT/CSQTT/Soar: поля экрана настроек профиля. */
data class VpnFormState(
    val turnSource: VpnTurnSource = VpnTurnSource.TEAMS,
    val rawPort: String = "",
    val wgPort: String = "",
    val localPort: String = "",
    val workers: Int = 9,
    val turnTcp: Boolean = false,
    val turnSni: String = "ya.ru",
    val rtMasque: Boolean = false,
    val rtMasqueBootstrap: Boolean = false,
    val advancedOpen: Boolean = false,
    /** Публичный ключ Soar (base64, 32 байта). */
    val pubkey: String = "",
    /** Резолверы Soar через запятую (необязательно). */
    val resolvers: String = "",
)

/** Поля формы, восстановленные из сохранённого конфига или ссылки профиля. */
data class ProfileFormSeed(
    val host: String = "",
    val port: String = "",
    val secret: String = "",
    val vpn: VpnFormState = VpnFormState(),
)

/**
 * Преобразование полей формы qWDTT/WDTT/CSQTT/Soar в JSON профиля и обратно.
 * Порты RAW/WG/локальный — только у qWDTT и WDTT; SNI и резерв MASQUE — у WDTT.
 */
object VpnFormMapper {

    val QWDTT_PROTOCOLS = setOf(Protocol.QWDTT, Protocol.WDTT)

    private val TCP_TRANSPORTS = setOf("tcp", "tcp_tls")

    fun supportsForm(protocol: Protocol): Boolean = protocol in setOf(
        Protocol.QWDTT,
        Protocol.WDTT,
        Protocol.CSQTT,
        Protocol.SOAR,
        Protocol.MRTT,
    )

    fun normalizeQwdttWorkers(value: Int): Int {
        val rounded = value / 9 * 9
        return rounded.coerceIn(9, 162)
    }

    fun normalizeWdttWorkers(value: Int): Int {
        val rounded = (value + 4) / 9 * 9
        return rounded.coerceIn(9, 108)
    }

    fun normalizeMrttWorkers(value: Int): Int = value.coerceIn(1, 100)

    fun normalizeCsqttWorkers(value: Int): Int {
        val rounded = (value.coerceIn(5, 100)) / 10 * 10
        return rounded.coerceAtLeast(5)
    }

    /** Заполняет форму значениями из сохранённого конфига профиля. */
    fun fromConfig(config: JSONObject, protocol: Protocol): VpnFormState {
        val rawTurnSource = config.optString("turn_source").ifBlank {
            when {
                config.optBoolean("teams") -> VpnTurnSource.TEAMS.wire
                config.optString("turn_account").isNotEmpty() -> VpnTurnSource.TEAMS_ACCOUNT.wire
                protocol == Protocol.MRTT -> when (config.optString("provider")) {
                    "vk" -> VpnTurnSource.VK.wire
                    "max" -> VpnTurnSource.MAX.wire
                    else -> VpnTurnSource.TEAMS.wire
                }
                else -> VpnTurnSource.TEAMS.wire
            }
        }
        val turnTcp = when {
            config.has("turn_tcp") -> config.optBoolean("turn_tcp")
            config.has("tcp_only") -> config.optBoolean("tcp_only")
            config.has("tcpOnly") -> config.optBoolean("tcpOnly")
            config.optString("turn_transport") in TCP_TRANSPORTS -> true
            else -> protocol == Protocol.QWDTT
        }
        return VpnFormState(
            turnSource = VpnTurnSource.entries.firstOrNull { it.wire == rawTurnSource } ?: VpnTurnSource.TEAMS,
            rawPort = config.optInt("raw_port", 0).takeIf { it > 0 }?.toString().orEmpty(),
            wgPort = config.optInt("wg_port", 0).takeIf { it > 0 }?.toString().orEmpty(),
            localPort = config.optInt("local_port", 0).takeIf { it > 0 }?.toString().orEmpty(),
            workers = config.optInt("workers", when (protocol) {
                Protocol.CSQTT -> 10
                Protocol.MRTT -> 9
                else -> 9
            }),
            turnTcp = turnTcp,
            turnSni = config.optString("turn_sni").ifBlank { "ya.ru" },
            rtMasque = config.optBoolean("rt_masque"),
            rtMasqueBootstrap = config.optBoolean("rt_masque_server_bootstrap") ||
                config.optBoolean("masque_server_bootstrap"),
            pubkey = config.optString("pubkey"),
            resolvers = buildList {
                config.optJSONArray("resolvers")?.let { array ->
                    for (i in 0 until array.length()) add(array.optString(i))
                }
            }.joinToString(","),
        )
    }

    /**
     * Разбирает ссылку профиля ядром соответствующего протокола и заполняет
     * поля формы: сервер, порт, секрет и расширенные настройки.
     */
    fun fromLink(link: String, protocol: Protocol): ProfileFormSeed? {
        val text = link.trim()
        if (text.isEmpty()) return null
        if (protocol == Protocol.JOREY) return joreySeed(text)
        val json = linkJson(text, protocol) ?: return null
        return seedFromJson(json, protocol)
    }

    /** Восстанавливает поля формы из ссылки или сохранённого JSON-конфига профиля. */
    fun fromStoredConfig(raw: String, protocol: Protocol): ProfileFormSeed? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (protocol == Protocol.JOREY) return joreySeed(text)
        if (text.startsWith("{")) {
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: return null
            if (matchesConfig(obj, protocol)) return seedFromJson(obj, protocol)
            if (!supportsForm(protocol)) return null
            return ProfileFormSeed(
                host = obj.optString("host").trim(),
                port = obj.optString("port").trim(),
                secret = obj.optString("secret"),
                vpn = fromConfig(obj, protocol),
            )
        }
        if (text.contains("://")) return fromLink(text, protocol)
        return null
    }

    /**
     * JSON профиля из сохранённого config (ссылка или JSON) для переноса полей,
     * которых нет в форме: хеши, VK-токен, привязка MRTT, версия CSQTT и т. п.
     */
    fun configJson(raw: String, protocol: Protocol): JSONObject? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (text.startsWith("{")) {
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: return null
            return obj.takeIf { matchesConfig(it, protocol) }
        }
        return linkJson(text, protocol)
    }

    /**
     * Собирает JSON профиля qWDTT/WDTT/CSQTT/Soar/MRTT из полей формы.
     * Поля [existingConfig], которых нет в форме, сохраняются; host/port/note/secret
     * дублируются для карточки профиля (ProfileConfig.decode).
     */
    fun buildConfig(
        protocol: Protocol,
        name: String,
        host: String,
        port: String,
        secret: String,
        vpn: VpnFormState,
        existingConfig: String? = null,
        note: String = "",
    ): JSONObject {
        val base = existingConfig?.let { configJson(it, protocol) }
        val config = base?.let { JSONObject(it.toString()) } ?: JSONObject()
        val trimmedName = name.trim()
        val trimmedHost = host.trim()
        if (protocol == Protocol.SOAR) {
            val resolvers = vpn.resolvers.split(',', ' ', '\n')
                .map { it.trim() }.filter { it.isNotEmpty() }
            return config
                .put("type", "soar")
                .put("tag", trimmedName)
                .put("name", trimmedName)
                .put("domain", trimmedHost)
                .put("pubkey", vpn.pubkey.trim())
                .put("resolvers", JSONArray().apply { resolvers.forEach { put(it) } })
                .put("host", trimmedHost)
                .put("port", "")
                .put("note", note)
                .put("secret", "")
        }
        val type = when (protocol) {
            Protocol.WDTT -> "wdttplus"
            Protocol.CSQTT -> "csqtt"
            Protocol.MRTT -> "mrtt"
            else -> "qwdtt"
        }
        val defaultPort = when (protocol) {
            Protocol.CSQTT, Protocol.MRTT -> 46000
            else -> 56000
        }
        val portNumber = port.trim().toIntOrNull() ?: defaultPort
        config
            .put("type", type)
            .put("tag", trimmedName)
            .put("server", trimmedHost)
            .put("server_port", portNumber)
            .put("password", secret)
            .put("host", trimmedHost)
            .put("port", portNumber.toString())
            .put("note", note)
            .put("secret", secret)
        val effective = vpn.takeIf { it != VpnFormState() } ?: fromConfig(JSONObject(), protocol)
        applyTo(config, protocol, effective)
        return config
    }

    /**
     * Дописывает значения формы в конфиг профиля [config] (модифицируется на месте).
     * Поля формы — расширенные настройки: порты, воркеры, источник TURN, SNI, MASQUE.
     */
    fun applyTo(config: JSONObject, protocol: Protocol, vpn: VpnFormState) {
        when (protocol) {
            Protocol.QWDTT -> {
                vpn.rawPort.toIntOrNull()?.let { config.put("raw_port", it) }
                vpn.wgPort.toIntOrNull()?.let { config.put("wg_port", it) }
                vpn.localPort.toIntOrNull()?.let { config.put("local_port", it) }
                config.put("workers", normalizeQwdttWorkers(vpn.workers))
                config.put("turn_source", vpn.turnSource.wire)
                config.put("teams", vpn.turnSource == VpnTurnSource.TEAMS)
                config.put("turn_tcp", vpn.turnTcp)
            }

            Protocol.WDTT -> {
                vpn.wgPort.toIntOrNull()?.let { config.put("wg_port", it) }
                vpn.localPort.toIntOrNull()?.let { config.put("local_port", it) }
                config.put("workers", normalizeWdttWorkers(vpn.workers))
                config.put("turn_source", vpn.turnSource.wire)
                config.put("teams", vpn.turnSource == VpnTurnSource.TEAMS)
                if (vpn.turnSni.isNotBlank()) config.put("turn_sni", vpn.turnSni.trim())
                config.put("rt_masque", vpn.rtMasque)
                config.put("rt_masque_server_bootstrap", vpn.rtMasqueBootstrap)
                config.put("masque_server_bootstrap", vpn.rtMasqueBootstrap)
                config.put("tcp_only", vpn.turnTcp)
                config.put("turn_tcp", vpn.turnTcp)
            }

            Protocol.CSQTT -> {
                config.put("workers", normalizeCsqttWorkers(vpn.workers))
                config.put("turn_source", vpn.turnSource.wire)
                config.put("teams", vpn.turnSource == VpnTurnSource.TEAMS)
                val transport = when {
                    !vpn.turnTcp -> "udp"
                    config.optString("turn_transport") == "tcp_tls" -> "tcp_tls"
                    else -> "tcp"
                }
                config.put("turn_transport", transport)
                config.put("turn_tcp", vpn.turnTcp)
            }

            Protocol.MRTT -> {
                config.put("workers", normalizeMrttWorkers(vpn.workers))
                config.put("turn_source", vpn.turnSource.wire)
                config.put(
                    "provider",
                    when (vpn.turnSource) {
                        VpnTurnSource.VK -> "vk"
                        VpnTurnSource.MAX -> "max"
                        else -> "teams"
                    },
                )
                config.put("turn_transport", if (vpn.turnTcp) "tcp" else "udp")
            }

            else -> Unit
        }
    }

    private fun linkJson(text: String, protocol: Protocol): JSONObject? = when (protocol) {
        Protocol.QWDTT -> QwdttLink.importLink(text)
        Protocol.WDTT -> WdttLink.importLink(text)
        Protocol.CSQTT -> CsqttLink.importLink(text)?.toJsonObject()
        Protocol.MRTT -> MrttLink.importLink(text)?.let(::mrttFieldsJson)
        Protocol.SOAR -> SoarLink.importLink(text)?.let(::soarConfigJson)
        else -> null
    }

    private fun mrttFieldsJson(fields: MrttLink.MrttProfileFields): JSONObject = JSONObject()
        .put("type", "mrtt")
        .put("tag", fields.name)
        .put("server", fields.server)
        .put("server_port", fields.serverPort)
        .put("password", fields.password)
        .put("provider", fields.provider)
        .put("server_access", fields.serverAccess)
        .put("binding", fields.binding)
        .put("use_server", fields.useServer)
        .put("workers", fields.workers)
        .put("client_port", fields.clientPort)
        .put("diag_key", fields.diagKey)

    private fun soarConfigJson(config: SoarConfig): JSONObject = JSONObject()
        .put("type", "soar")
        .put("name", config.name)
        .put("domain", config.domain)
        .put("pubkey", config.publicKey)
        .put("resolvers", JSONArray().apply { config.resolvers.forEach { put(it) } })

    private fun seedFromJson(json: JSONObject, protocol: Protocol): ProfileFormSeed {
        if (protocol == Protocol.SOAR) {
            return ProfileFormSeed(
                host = json.optString("domain").trim(),
                port = "",
                secret = "",
                vpn = fromConfig(json, protocol),
            )
        }
        val rawPort = json.optString("server_port").trim().toIntOrNull()
        val port = json.optInt("server_port", 0).takeIf { it in 1..65535 }?.toString()
            ?: rawPort?.takeIf { it in 1..65535 }?.toString().orEmpty()
        return ProfileFormSeed(
            host = json.optString("server").trim(),
            port = port,
            secret = json.optString("password").ifEmpty { json.optString("pass") },
            vpn = fromConfig(json, protocol),
        )
    }

    private fun matchesConfig(obj: JSONObject, protocol: Protocol): Boolean {
        val type = obj.optString("type")
        return when (protocol) {
            Protocol.QWDTT -> type in setOf("qwdtt", "wdtt") || (type.isEmpty() && obj.has("server"))
            Protocol.WDTT -> type in setOf("wdttplus", "wdtt") || (type.isEmpty() && obj.has("server"))
            Protocol.CSQTT -> type == "csqtt" || (type.isEmpty() && obj.has("server"))
            Protocol.MRTT -> type == "mrtt" || (type.isEmpty() && obj.has("server"))
            Protocol.SOAR -> type == "soar" || (type.isEmpty() && obj.has("domain"))
            else -> false
        }
    }

    private fun joreySeed(raw: String): ProfileFormSeed? {
        val address = if (raw.startsWith("{")) {
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
            obj.optString("wss")
        } else {
            JoreyLinkParser.parse(raw).getOrNull()?.wss ?: return null
        }
        val (host, port) = splitHostPort(address)
        if (host.isBlank()) return null
        return ProfileFormSeed(host = host, port = port)
    }

    private fun splitHostPort(value: String): Pair<String, String> {
        val text = value.trim()
        if (text.startsWith("[")) {
            val end = text.indexOf(']')
            if (end > 0) {
                val rest = text.substring(end + 1)
                return text.substring(1, end) to if (rest.startsWith(":")) rest.substring(1) else ""
            }
        }
        val colon = text.lastIndexOf(':')
        if (colon > 0) return text.substring(0, colon) to text.substring(colon + 1)
        return text to ""
    }
}
