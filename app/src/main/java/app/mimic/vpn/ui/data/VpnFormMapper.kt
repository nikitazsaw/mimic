package app.mimic.vpn.ui.data

import app.mimic.vpn.core.csqtt.CsqttLink
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.mrtt.MrttLink
import app.mimic.vpn.core.qwdtt.QwdttLink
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
                else -> VpnTurnSource.TEAMS.wire
            }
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
            turnTcp = config.optBoolean("turn_tcp") || config.optString("turn_transport") == "tcp",
            turnSni = config.optString("turn_sni").ifBlank { "ya.ru" },
            rtMasque = config.optBoolean("rt_masque"),
            rtMasqueBootstrap = config.optBoolean("masque_server_bootstrap"),
            pubkey = config.optString("pubkey"),
            resolvers = buildList {
                config.optJSONArray("resolvers")?.let { array ->
                    for (i in 0 until array.length()) add(array.optString(i))
                }
            }.joinToString(","),
        )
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
            }

            Protocol.WDTT -> {
                vpn.wgPort.toIntOrNull()?.let { config.put("wg_port", it) }
                vpn.localPort.toIntOrNull()?.let { config.put("local_port", it) }
                config.put("workers", normalizeWdttWorkers(vpn.workers))
                config.put("turn_source", vpn.turnSource.wire)
                config.put("teams", vpn.turnSource == VpnTurnSource.TEAMS)
                if (vpn.turnSni.isNotBlank()) config.put("turn_sni", vpn.turnSni.trim())
                config.put("rt_masque", vpn.rtMasque)
                config.put("masque_server_bootstrap", vpn.rtMasqueBootstrap)
            }

            Protocol.CSQTT -> {
                config.put("workers", normalizeCsqttWorkers(vpn.workers))
                config.put("turn_source", vpn.turnSource.wire)
                config.put("teams", vpn.turnSource == VpnTurnSource.TEAMS)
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
        if (supportsForm(protocol) && protocol != Protocol.SOAR && protocol != Protocol.MRTT) {
            config.put("turn_tcp", vpn.turnTcp)
        }
    }
}
