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
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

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
    /** Режим qWDTT/WDTT из ссылки или конфига: wg (по умолчанию) или raw. */
    val mode: String = "",
    /** Порт direct_port qWDTT/WDTT из ссылки или конфига. */
    val directPort: String = "",
    /** Источник хешей VK: manual, auto или auto_js. */
    val hashSource: String = "",
    /** Обфускация qWDTT/CSQTT: audio, video или unified. */
    val obfs: String = "",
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
 * Дефолты и поля ссылок — как в референсе (Qwdtt.kt, Csqtt.kt, Mrtt.kt, WdttPlus.kt):
 * qWDTT стартует в WG с TURN over TCP, raw_port 56003, wg_port 56001, local_port 9000,
 * direct_port 56002, workers 9, obfs audio; CSQTT — workers 10, версия 2.5.0,
 * obfs unified, turn_transport udp, srtp auto; MRTT — workers 9, turn_transport udp,
 * srtp auto; WDTT — workers 9, wg_port 56001, local_port 9000.
 */
object VpnFormMapper {

    val QWDTT_PROTOCOLS = setOf(Protocol.QWDTT, Protocol.WDTT)

    const val DEFAULT_RAW_PORT = 56003
    const val DEFAULT_WG_PORT = 56001
    const val DEFAULT_LOCAL_PORT = 9000
    const val DEFAULT_DIRECT_PORT = 56002
    const val DEFAULT_QWDTT_WORKERS = 9
    const val DEFAULT_WDTT_WORKERS = 9
    const val DEFAULT_CSQTT_WORKERS = 10
    const val DEFAULT_MRTT_WORKERS = 9
    const val DEFAULT_CSQTT_VERSION = "2.5.0"
    const val DEFAULT_QWDTT_OBFS = "audio"
    const val DEFAULT_CSQTT_OBFS = "unified"
    const val DEFAULT_TURN_SNI = "ya.ru"
    const val DEFAULT_HASH_SOURCE = "manual"
    const val DEFAULT_TURN_TRANSPORT = "udp"
    const val DEFAULT_SRTP_MODE = "auto"

    private val TCP_TRANSPORTS = setOf("tcp", "tcp_tls", "tcp-tls", "tcp/tls", "tls")
    private val OBFUSCATIONS = listOf("audio", "video", "unified")
    private val CAPTCHA_MODES = setOf("auto", "wv", "rjs")
    private val HASH_SOURCES = setOf("manual", "auto", "auto_js")
    private val CSQTT_VERSIONS = setOf("2.5.0", "2.5.3", "2.6.0", "2.1.9")
    private val SRTP_MODES = setOf("auto", "wrap", "dtls")
    private val RAW_PORT_KEYS = listOf("raw_port", "rawPort", "raw")
    private val WG_PORT_KEYS = listOf("wg_port")
    private val LOCAL_PORT_KEYS = listOf("local_port")
    private val DIRECT_PORT_KEYS = listOf("direct_port", "directPort", "direct")
    private val LINK_TRUE_VALUES = setOf("1", "true")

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
                config.has("teams") ->
                    if (config.optBoolean("teams")) VpnTurnSource.TEAMS.wire else VpnTurnSource.VK.wire
                config.optString("turn_account").isNotEmpty() -> VpnTurnSource.TEAMS_ACCOUNT.wire
                config.optString("vk_auth") == "teams" -> VpnTurnSource.TEAMS.wire
                protocol == Protocol.MRTT -> when (config.optString("provider")) {
                    "vk" -> VpnTurnSource.VK.wire
                    "max" -> VpnTurnSource.MAX.wire
                    else -> VpnTurnSource.TEAMS.wire
                }
                else -> VpnTurnSource.TEAMS.wire
            }
        }
        val transport = config.optString("turn_transport").trim().lowercase()
        val turnTcp = when {
            transport.isNotEmpty() && protocol != Protocol.WDTT -> transport in TCP_TRANSPORTS
            config.has("turn_tcp") -> config.optBoolean("turn_tcp")
            config.has("tcp_only") -> config.optBoolean("tcp_only")
            config.has("tcpOnly") -> config.optBoolean("tcpOnly")
            transport.isNotEmpty() -> transport in TCP_TRANSPORTS
            else -> protocol == Protocol.QWDTT
        }
        val workers = (intValue(config, "workers")
            ?: if (protocol == Protocol.QWDTT) intValue(config, "workersPerHash") else null)
            ?.takeIf { it > 0 }
            ?: defaultWorkers(protocol)
        return VpnFormState(
            turnSource = VpnTurnSource.entries.firstOrNull { it.wire == rawTurnSource } ?: VpnTurnSource.TEAMS,
            rawPort = portValue(config, RAW_PORT_KEYS, defaultRawPort(protocol)),
            wgPort = portValue(config, WG_PORT_KEYS, defaultWgPort(protocol)),
            localPort = portValue(config, LOCAL_PORT_KEYS, defaultLocalPort(protocol)),
            workers = workers,
            turnTcp = turnTcp,
            turnSni = config.optString("turn_sni").ifBlank { DEFAULT_TURN_SNI },
            rtMasque = config.optBoolean("rt_masque"),
            rtMasqueBootstrap = config.optBoolean("rt_masque_server_bootstrap") ||
                config.optBoolean("masque_server_bootstrap"),
            pubkey = config.optString("pubkey"),
            resolvers = buildList {
                config.optJSONArray("resolvers")?.let { array ->
                    for (i in 0 until array.length()) add(array.optString(i))
                }
            }.joinToString(","),
            mode = modeValue(config.optString("mode"), protocol),
            directPort = portValue(config, DIRECT_PORT_KEYS, defaultDirectPort(protocol)),
            hashSource = hashSourceValue(config.optString("hash_source"), protocol),
            obfs = obfsFromConfig(config.optString("obfs"), protocol),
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
        applyTo(config, protocol, vpn)
        return config
    }

    /**
     * Дописывает значения формы в конфиг профиля [config] (модифицируется на месте).
     * Поля формы — расширенные настройки: порты, воркеры, источник TURN, SNI, MASQUE.
     * Незаданные поля получают дефолты референса; значения из ссылки/конфига сохраняются.
     */
    fun applyTo(config: JSONObject, protocol: Protocol, vpn: VpnFormState) {
        when (protocol) {
            Protocol.QWDTT -> applyQwdtt(config, vpn)
            Protocol.WDTT -> applyWdtt(config, vpn)
            Protocol.CSQTT -> applyCsqtt(config, vpn)
            Protocol.MRTT -> applyMrtt(config, vpn)
            else -> Unit
        }
    }

    private fun applyQwdtt(config: JSONObject, vpn: VpnFormState) {
        config.put("mode", resolvedMode(vpn.mode, config.optString("mode")))
        config.put("raw_port", resolvePort(vpn.rawPort, config, RAW_PORT_KEYS, DEFAULT_RAW_PORT))
        config.put("wg_port", resolvePort(vpn.wgPort, config, WG_PORT_KEYS, DEFAULT_WG_PORT))
        config.put("local_port", resolvePort(vpn.localPort, config, LOCAL_PORT_KEYS, DEFAULT_LOCAL_PORT))
        config.put("direct_port", resolvePort(vpn.directPort, config, DIRECT_PORT_KEYS, DEFAULT_DIRECT_PORT))
        config.put("workers", normalizeQwdttWorkers(vpn.workers.takeIf { it > 0 } ?: DEFAULT_QWDTT_WORKERS))
        config.put("turn_tcp", vpn.turnTcp)
        config.put("turn_transport", if (vpn.turnTcp) "tcp" else DEFAULT_TURN_TRANSPORT)
        config.put("obfs", resolveObfs(vpn.obfs, config.optString("obfs"), DEFAULT_QWDTT_OBFS))
        config.put("hash_source", resolveHashSource(vpn.hashSource, config.optString("hash_source")))
        config.put("turn_source", vpn.turnSource.wire)
        config.put("teams", vpn.turnSource == VpnTurnSource.TEAMS)
        removePortAliases(config)
    }

    private fun applyWdtt(config: JSONObject, vpn: VpnFormState) {
        config.put("mode", resolvedMode(vpn.mode, config.optString("mode")))
        config.put("raw_port", resolvePort(vpn.rawPort, config, RAW_PORT_KEYS, DEFAULT_RAW_PORT))
        config.put("wg_port", resolvePort(vpn.wgPort, config, WG_PORT_KEYS, DEFAULT_WG_PORT))
        config.put("local_port", resolvePort(vpn.localPort, config, LOCAL_PORT_KEYS, DEFAULT_LOCAL_PORT))
        config.put("direct_port", resolvePort(vpn.directPort, config, DIRECT_PORT_KEYS, DEFAULT_DIRECT_PORT))
        config.put("workers", normalizeWdttWorkers(vpn.workers.takeIf { it > 0 } ?: DEFAULT_WDTT_WORKERS))
        config.put("turn_source", vpn.turnSource.wire)
        config.put("teams", vpn.turnSource == VpnTurnSource.TEAMS)
        if (vpn.turnSni.isNotBlank()) config.put("turn_sni", vpn.turnSni.trim())
        config.put("rt_masque", vpn.rtMasque)
        config.put("rt_masque_server_bootstrap", vpn.rtMasqueBootstrap)
        config.put("masque_server_bootstrap", vpn.rtMasqueBootstrap)
        config.put("tcp_only", vpn.turnTcp)
        config.put("turn_tcp", vpn.turnTcp)
        config.put("hash_source", resolveHashSource(vpn.hashSource, config.optString("hash_source")))
        removePortAliases(config)
    }

    private fun applyCsqtt(config: JSONObject, vpn: VpnFormState) {
        config.put("workers", normalizeCsqttWorkers(vpn.workers.takeIf { it > 0 } ?: DEFAULT_CSQTT_WORKERS))
        config.put("turn_source", vpn.turnSource.wire)
        config.put("teams", vpn.turnSource == VpnTurnSource.TEAMS)
        config.put("turn_transport", if (vpn.turnTcp) "tcp_tls" else DEFAULT_TURN_TRANSPORT)
        config.put("turn_tcp", vpn.turnTcp)
        config.put("csqtt_version", resolveCsqttVersion(config.optString("csqtt_version")))
        config.put("obfs", resolveObfs(vpn.obfs, config.optString("obfs"), DEFAULT_CSQTT_OBFS))
        config.put("srtp_mode", resolveSrtp(config.optString("srtp_mode")))
        config.put("hash_source", resolveHashSource(vpn.hashSource, config.optString("hash_source")))
    }

    private fun applyMrtt(config: JSONObject, vpn: VpnFormState) {
        config.put("workers", normalizeMrttWorkers(vpn.workers.takeIf { it > 0 } ?: DEFAULT_MRTT_WORKERS))
        config.put("turn_source", vpn.turnSource.wire)
        config.put("provider", when (vpn.turnSource) {
            VpnTurnSource.VK -> "vk"
            VpnTurnSource.MAX -> "max"
            else -> "teams"
        })
        config.put("turn_transport", if (vpn.turnTcp) "tcp" else DEFAULT_TURN_TRANSPORT)
        config.put("srtp_mode", resolveSrtp(config.optString("srtp_mode")))
    }

    private fun linkJson(text: String, protocol: Protocol): JSONObject? {
        val json = when (protocol) {
            Protocol.QWDTT -> QwdttLink.importLink(text)
            Protocol.WDTT -> WdttLink.importLink(text)
            Protocol.CSQTT -> CsqttLink.importLink(text)?.toJsonObject()
            Protocol.MRTT -> MrttLink.importLink(text)?.let(::mrttFieldsJson)
            Protocol.SOAR -> SoarLink.importLink(text)?.let(::soarConfigJson)
            else -> null
        } ?: return null
        if (protocol == Protocol.QWDTT || protocol == Protocol.WDTT ||
            protocol == Protocol.CSQTT || protocol == Protocol.MRTT
        ) {
            mergeLinkExtras(text, protocol, json)
        }
        return json
    }

    /**
     * Дописывает в JSON ссылки поля, которые парсеры ядра не читают:
     * mode, raw_port/raw, direct_port/direct, hash_source, teams/turn_source,
     * turn_tcp/turn_transport, obfs, srtp_mode и служебные ключи референса.
     */
    private fun mergeLinkExtras(text: String, protocol: Protocol, json: JSONObject) {
        val params = linkQueryParams(text, protocol) ?: return
        params["mode"]?.trim()?.takeIf { it.isNotEmpty() }?.let { json.put("mode", normalizeMode(it)) }
        queryPort(params, *RAW_PORT_KEYS.toTypedArray())?.let { json.put("raw_port", it) }
        queryPort(params, *DIRECT_PORT_KEYS.toTypedArray())?.let { json.put("direct_port", it) }
        params["hash_source"]?.trim()?.lowercase()?.takeIf { it in HASH_SOURCES }
            ?.let { json.put("hash_source", it) }
        params["turn_source"]?.trim()?.takeIf { it.isNotEmpty() }?.let { json.put("turn_source", it) }
        parseLinkBool(params["teams"])?.let { json.put("teams", it) }
        if (parseLinkBool(params["prefer_teams"]) == true) json.put("teams", true)
        params["obfs"]?.trim()?.lowercase()?.takeIf { it in OBFUSCATIONS }?.let { json.put("obfs", it) }
        params["srtp_mode"]?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { json.put("srtp_mode", normalizeSrtp(it)) }
        params["captcha_mode"]?.trim()?.takeIf { it in CAPTCHA_MODES }?.let { json.put("captcha_mode", it) }
        params["device_id"]?.trim()?.takeIf { it.isNotEmpty() }?.let { json.put("device_id", it) }
        (params["diag_key"] ?: params["dk"])?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { json.put("diag_key", it) }
        params["custom_turn_ips"]?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { json.put("custom_turn_ips", it) }
        params["go_dns"]?.trim()?.takeIf { it.isNotEmpty() }?.let { json.put("go_dns", it) }
        params["vk_anon_path"]?.trim()?.takeIf { it.isNotEmpty() }?.let { json.put("vk_anon_path", it) }
        mergeLinkTransport(params, protocol, json)
    }

    private fun mergeLinkTransport(params: Map<String, String>, protocol: Protocol, json: JSONObject) {
        val transport = params["turn_transport"]?.trim()?.lowercase().orEmpty()
        when (protocol) {
            Protocol.QWDTT -> {
                params["turn_tcp"]?.let {
                    json.put("turn_tcp", it.trim().lowercase() in LINK_TRUE_VALUES)
                }
                when (transport) {
                    "tcp", "tls", "tcp_tls", "tcp-tls", "tcp/tls" -> json.put("turn_tcp", true)
                    "udp" -> json.put("turn_tcp", false)
                }
            }
            Protocol.CSQTT -> {
                params["turn_tcp"]?.let {
                    json.put("turn_tcp", it.trim().lowercase() in LINK_TRUE_VALUES)
                }
                when (transport) {
                    "tcp", "tls", "tcp_tls", "tcp-tls", "tcp/tls" -> {
                        json.put("turn_tcp", true)
                        json.put("turn_transport", "tcp_tls")
                    }
                    "udp" -> {
                        json.put("turn_tcp", false)
                        json.put("turn_transport", "udp")
                    }
                }
            }
            Protocol.WDTT -> params["turn_tcp"]?.let {
                json.put("turn_tcp", it.trim().lowercase() in LINK_TRUE_VALUES)
            }
            Protocol.MRTT -> when (transport) {
                "tcp", "tls", "tcp_tls", "tcp-tls", "tcp/tls" -> {
                    json.put("turn_tcp", true)
                    json.put("turn_transport", "tcp")
                }
                "udp" -> {
                    json.put("turn_tcp", false)
                    json.put("turn_transport", "udp")
                }
            }
            else -> Unit
        }
    }

    private fun linkQueryParams(text: String, protocol: Protocol): Map<String, String>? {
        val raw = when (protocol) {
            Protocol.QWDTT -> qwdttLinkQuery(text)
            Protocol.WDTT -> wdttLinkQuery(text)
            Protocol.CSQTT -> csqttLinkQuery(text)
            Protocol.MRTT -> mrttLinkQuery(text)
            else -> null
        } ?: return null
        if (raw.isBlank()) return null
        return parseQuery(raw)
    }

    private fun qwdttLinkQuery(text: String): String? {
        val trimmed = text.trim()
        val isOpen = trimmed.startsWith("qwdtt://config", ignoreCase = true) ||
            trimmed.startsWith("qwdtt:config", ignoreCase = true)
        if (!isOpen) return null
        return trimmed.substringAfter('?', "").substringBefore('#')
    }

    private fun wdttLinkQuery(text: String): String? {
        val trimmed = text.trim()
        if (!trimmed.startsWith("wdtt://connect?", ignoreCase = true)) return null
        return trimmed.substringAfter('?', "").substringBefore('#')
    }

    private fun csqttLinkQuery(text: String): String? {
        val trimmed = text.trim()
        if (!trimmed.startsWith("csqtt://", ignoreCase = true)) return null
        val payload = trimmed.substring("csqtt://".length).trim()
        val candidate = if (payload.startsWith("connect?", ignoreCase = true)) {
            "csqtt://$payload"
        } else {
            val decoded = decryptCsqtt(payload)?.trim() ?: return null
            when {
                decoded.startsWith("csqtt://connect?", ignoreCase = true) -> decoded
                decoded.startsWith("connect?", ignoreCase = true) -> "csqtt://$decoded"
                decoded.startsWith("csqtt://", ignoreCase = true) ->
                    "csqtt://connect?" + decoded.substring("csqtt://".length)
                else -> "csqtt://connect?$decoded"
            }
        }
        val rest = candidate.substring("csqtt://".length)
        val queryIndex = rest.indexOf('?')
        if (queryIndex < 0) return null
        val path = rest.substring(0, queryIndex)
        if (!path.equals("connect", ignoreCase = true) && !path.equals("connect/", ignoreCase = true)) {
            return null
        }
        return rest.substring(queryIndex + 1).substringBefore('#')
    }

    private fun mrttLinkQuery(text: String): String? {
        val trimmed = text.trim()
        if (!trimmed.startsWith("mrtt://", ignoreCase = true)) return null
        val plain = MrttLink.decrypt(trimmed.substring("mrtt://".length))?.trim() ?: return null
        val query = if (plain.startsWith("connect?", ignoreCase = true)) {
            plain.substring("connect?".length)
        } else {
            plain
        }
        return query.substringBefore('#')
    }

    private fun parseQuery(raw: String): Map<String, String>? {
        val result = linkedMapOf<String, String>()
        for (part in raw.replace("&amp;", "&").split('&', ';')) {
            if (part.isEmpty()) continue
            val at = part.indexOf('=')
            if (at <= 0) continue
            val key = decodeQuery(part.substring(0, at)) ?: continue
            val value = decodeQuery(part.substring(at + 1)) ?: continue
            if (!result.containsKey(key)) result[key] = value
        }
        return result.takeIf { it.isNotEmpty() }
    }

    private fun decodeQuery(value: String): String? =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull()

    private fun queryPort(params: Map<String, String>, vararg keys: String): Int? {
        for (key in keys) {
            val value = params[key]?.trim()?.toIntOrNull() ?: continue
            if (value in 1..65535) return value
        }
        return null
    }

    private fun parseLinkBool(value: String?): Boolean? = when (value?.trim()?.lowercase()) {
        null, "" -> null
        "1", "true", "yes", "on" -> true
        "0", "false", "no", "off" -> false
        else -> null
    }

    private val csqttCipherKey: SecretKeySpec by lazy {
        val digest = MessageDigest.getInstance("SHA-256")
        SecretKeySpec(digest.digest("csqtt-chiper-key".toByteArray(Charsets.UTF_8)), "AES")
    }

    private fun decryptCsqtt(payload: String): String? {
        val clean = payload.replace("\n", "").replace("\r", "").replace(" ", "").trim()
        val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
        val bytes = runCatching { Base64.getUrlDecoder().decode(padded) }
            .recoverCatching { Base64.getDecoder().decode(padded) }
            .getOrNull() ?: return null
        if (bytes.size < 28) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, csqttCipherKey, GCMParameterSpec(128, bytes, 0, 12))
            String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun intValue(obj: JSONObject, key: String): Int? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return when (val value = obj.opt(key)) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull()
            else -> null
        }
    }

    private fun portValue(obj: JSONObject, keys: List<String>, default: Int = 0): String {
        for (key in keys) {
            val value = intValue(obj, key) ?: continue
            if (value in 1..65535) return value.toString()
        }
        return default.takeIf { it in 1..65535 }?.toString().orEmpty()
    }

    private fun resolvePort(formValue: String, config: JSONObject, keys: List<String>, default: Int): Int {
        formValue.trim().toIntOrNull()?.takeIf { it in 1..65535 }?.let { return it }
        for (key in keys) {
            intValue(config, key)?.takeIf { it in 1..65535 }?.let { return it }
        }
        return default
    }

    private fun removePortAliases(config: JSONObject) {
        for (key in listOf("raw", "rawPort", "direct", "directPort")) config.remove(key)
    }

    private fun normalizeMode(value: String): String = when (value.trim().lowercase()) {
        "raw", "rawtun" -> "raw"
        else -> "wg"
    }

    private fun modeValue(mode: String, protocol: Protocol): String {
        val trimmed = mode.trim()
        return when {
            trimmed.isNotEmpty() -> normalizeMode(trimmed)
            protocol == Protocol.QWDTT || protocol == Protocol.WDTT -> "wg"
            else -> ""
        }
    }

    private fun resolvedMode(formMode: String, configMode: String): String {
        val value = formMode.trim().ifBlank { configMode.trim() }
        return if (value.isBlank()) "wg" else normalizeMode(value)
    }

    private fun resolveObfs(form: String, existing: String, default: String): String {
        val value = form.trim().lowercase().ifBlank { existing.trim().lowercase() }
        return value.takeIf { it in OBFUSCATIONS } ?: default
    }

    private fun obfsFromConfig(raw: String, protocol: Protocol): String {
        val value = raw.trim().lowercase()
        if (value in OBFUSCATIONS) return value
        return when (protocol) {
            Protocol.QWDTT -> DEFAULT_QWDTT_OBFS
            Protocol.CSQTT -> DEFAULT_CSQTT_OBFS
            else -> ""
        }
    }

    private fun resolveHashSource(form: String, existing: String): String {
        val value = form.trim().lowercase().ifBlank { existing.trim().lowercase() }
        return value.takeIf { it in HASH_SOURCES } ?: DEFAULT_HASH_SOURCE
    }

    private fun hashSourceValue(raw: String, protocol: Protocol): String {
        val value = raw.trim().lowercase()
        if (value in HASH_SOURCES) return value
        return if (protocol == Protocol.QWDTT || protocol == Protocol.WDTT || protocol == Protocol.CSQTT) {
            DEFAULT_HASH_SOURCE
        } else {
            ""
        }
    }

    private fun normalizeSrtp(value: String): String = when (value.trim().lowercase()) {
        "wrap-srtp", "wrap_srtp", "legacy" -> "wrap"
        "dtls-srtp", "dtls_srtp" -> "dtls"
        else -> value.trim().lowercase()
    }

    private fun resolveSrtp(existing: String): String {
        val value = normalizeSrtp(existing)
        return value.takeIf { it in SRTP_MODES } ?: DEFAULT_SRTP_MODE
    }

    private fun resolveCsqttVersion(existing: String): String {
        val value = existing.trim()
        return value.takeIf { it in CSQTT_VERSIONS } ?: DEFAULT_CSQTT_VERSION
    }

    private fun defaultWorkers(protocol: Protocol): Int = when (protocol) {
        Protocol.CSQTT -> DEFAULT_CSQTT_WORKERS
        Protocol.MRTT -> DEFAULT_MRTT_WORKERS
        Protocol.WDTT -> DEFAULT_WDTT_WORKERS
        else -> DEFAULT_QWDTT_WORKERS
    }

    private fun defaultRawPort(protocol: Protocol): Int =
        if (protocol == Protocol.QWDTT || protocol == Protocol.WDTT) DEFAULT_RAW_PORT else 0

    private fun defaultWgPort(protocol: Protocol): Int =
        if (protocol == Protocol.QWDTT || protocol == Protocol.WDTT) DEFAULT_WG_PORT else 0

    private fun defaultLocalPort(protocol: Protocol): Int =
        if (protocol == Protocol.QWDTT || protocol == Protocol.WDTT) DEFAULT_LOCAL_PORT else 0

    private fun defaultDirectPort(protocol: Protocol): Int =
        if (protocol == Protocol.QWDTT || protocol == Protocol.WDTT) DEFAULT_DIRECT_PORT else 0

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

    private fun soarConfigJson(config: SoarConfig): JSONObject {
        val json = JSONObject()
            .put("type", "soar")
            .put("name", config.name)
            .put("domain", config.normalizedDomain())
            .put("pubkey", config.publicKey)
            .put("resolvers", JSONArray().apply { config.resolvers.forEach { put(it) } })
        config.soarSettings()?.let { json.put("soar", JSONObject(it.toString())) }
        return json
    }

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
