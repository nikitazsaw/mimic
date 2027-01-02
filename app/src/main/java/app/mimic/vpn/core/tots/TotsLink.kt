package app.mimic.vpn.core.tots

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Base64
import java.util.UUID

class TotsLinkException(message: String) : Exception(message)

/**
 * Разобранная и провалидированная ссылка `tots://` (base64url JSON
 * `ConnectionConfig` из ToTS). Правила повторяют `tots-core/src/config.rs`,
 * алиасы провайдеров — `ProviderName::parse`, «плоский» `provider_data`
 * нормализуется в `{provider: data}`.
 */
data class TotsLink(
    val version: Int,
    val peer: String,
    val webrtcPort: Int,
    val turnPort: Int,
    val password: String,
    val deviceId: String,
    val provider: String,
    val providerData: JSONObject,
    val mtu: Int,
) {
    val virtualIpv4: String get() = TotsVirtualIp.fromDeviceId(deviceId)
    val providers: Set<String> get() = providerData.keys().asSequence().toSet()
    val rawLink: String by lazy { encodeUri() }

    fun encodeUri(): String {
        val root = JSONObject()
        root.put("version", version)
        root.put("peer", peer)
        root.put("webrtc_port", webrtcPort)
        root.put("turn_port", turnPort)
        root.put("password", password)
        root.put("device_id", deviceId)
        root.put("provider", provider)
        root.put("provider_data", providerData)
        root.put("mtu", mtu)
        val encoded = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(root.toString().toByteArray(Charsets.UTF_8))
        return "$SCHEME$encoded"
    }

    companion object {
        const val SCHEME = "tots://"
        const val DEFAULT_MTU = 1200
        const val MIN_MTU = 576
        const val MAX_MTU = 1400
        const val MIN_PASSWORD_BYTES = 8
    }
}

object TotsProviders {
    /** Канонические имена провайдеров ToTS в порядке `ProviderName::ALL`. */
    val ALL: List<String> = listOf(
        "vk",
        "jazz",
        "ya-docs",
        "mail-docs",
        "cups",
        "max",
        "telemost",
        "wb-chat",
        "vk-workspace",
        "mine-turns",
        "dion",
    )

    private val aliases: Map<String, String> = mapOf(
        "vk" to "vk",
        "jazz" to "jazz",
        "ya-docs" to "ya-docs",
        "yadocs" to "ya-docs",
        "yandex-docs" to "ya-docs",
        "mail-docs" to "mail-docs",
        "maildocs" to "mail-docs",
        "mailru" to "mail-docs",
        "cups" to "cups",
        "cupsonline" to "cups",
        "cups-online" to "cups",
        "max" to "max",
        "max.ru" to "max",
        "max-messenger" to "max",
        "telemost" to "telemost",
        "wb-chat" to "wb-chat",
        "wbchat" to "wb-chat",
        "vk-workspace" to "vk-workspace",
        "workspace" to "vk-workspace",
        "vk-teams" to "vk-workspace",
        "myteam" to "vk-workspace",
        "mine-turns" to "mine-turns",
        "dion" to "dion",
    )

    /** Возвращает каноническое имя провайдера или null для неизвестного. */
    fun canonical(raw: String?): String? = aliases[raw?.trim()?.lowercase()]
}

object TotsLinkParser {

    fun parseOrNull(raw: String?): TotsLink? = try {
        parse(raw)
    } catch (_: TotsLinkException) {
        null
    }

    @Throws(TotsLinkException::class)
    fun parse(raw: String?): TotsLink {
        val text = raw?.trim().orEmpty()
        if (!text.startsWith(TotsLink.SCHEME, ignoreCase = true)) throw TotsLinkException(TotsErrorMessages.LINK_SCHEME)
        val payload = text.substring(TotsLink.SCHEME.length)
        if (payload.isEmpty()) throw TotsLinkException(TotsErrorMessages.LINK_BASE64)

        val bytes = try {
            Base64.getUrlDecoder().decode(padBase64(payload))
        } catch (_: IllegalArgumentException) {
            throw TotsLinkException(TotsErrorMessages.LINK_BASE64)
        }
        val root = try {
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (_: JSONException) {
            throw TotsLinkException(TotsErrorMessages.LINK_JSON)
        }

        val version = root.optInt("version", -1)
        if (version != 1) throw TotsLinkException(TotsErrorMessages.LINK_VERSION)

        val peer = root.optString("peer").trim()
        if (peer.isEmpty()) throw TotsLinkException(TotsErrorMessages.LINK_PEER)

        val webrtcPort = root.optInt("webrtc_port", 0)
        val turnPort = root.optInt("turn_port", 0)
        if (webrtcPort !in 1..65535 || turnPort !in 1..65535) {
            throw TotsLinkException(TotsErrorMessages.LINK_PORTS)
        }

        val password = root.optString("password")
        if (password.toByteArray(Charsets.UTF_8).size < TotsLink.MIN_PASSWORD_BYTES) {
            throw TotsLinkException(TotsErrorMessages.LINK_PASSWORD)
        }

        val mtu = if (root.has("mtu") && !root.isNull("mtu")) root.optInt("mtu", -1) else TotsLink.DEFAULT_MTU
        if (mtu !in TotsLink.MIN_MTU..TotsLink.MAX_MTU) {
            throw TotsLinkException(TotsErrorMessages.LINK_MTU)
        }

        val deviceIdRaw = root.optString("device_id").trim()
        val deviceId = try {
            UUID.fromString(deviceIdRaw).toString()
        } catch (_: IllegalArgumentException) {
            throw TotsLinkException(TotsErrorMessages.LINK_DEVICE_ID)
        }

        val providerRaw = root.optString("provider").trim()
        val provider = TotsProviders.canonical(providerRaw)
            ?: throw TotsLinkException(TotsErrorMessages.LINK_PROVIDER)

        val dataValue = if (root.has("provider_data")) root.opt("provider_data") else null
        if (dataValue !is JSONObject) {
            throw TotsLinkException(TotsErrorMessages.LINK_PROVIDER_DATA)
        }
        val providerData = normalizeProviderData(dataValue, provider)

        if (!providerData.has(provider)) {
            throw TotsLinkException(TotsErrorMessages.missingPrimaryProvider(provider))
        }
        for (key in providerData.keys().asSequence().toList()) {
            if (providerData.opt(key) !is JSONObject) {
                throw TotsLinkException(TotsErrorMessages.providerDataNotObject(key))
            }
        }

        return TotsLink(
            version = version,
            peer = peer,
            webrtcPort = webrtcPort,
            turnPort = turnPort,
            password = password,
            deviceId = deviceId,
            provider = provider,
            providerData = providerData,
            mtu = mtu,
        )
    }

    /**
     * Новый формат — объект с ключами-провайдерами; старый плоский объект
     * относится к основному провайдеру. Ключи-алиасы приводятся к каноническим.
     */
    private fun normalizeProviderData(raw: JSONObject, primaryProvider: String): JSONObject {
        val keyed = JSONObject()
        var anyProviderKey = false
        for (key in raw.keys()) {
            val canonical = TotsProviders.canonical(key) ?: continue
            anyProviderKey = true
            val value = raw.opt(key)
            if (value is JSONObject) {
                keyed.put(canonical, value)
            }
        }
        if (anyProviderKey) return keyed
        return JSONObject().put(primaryProvider, raw)
    }

    private fun padBase64(value: String): String {
        val remainder = value.length % 4
        return if (remainder == 0) value else value + "=".repeat(4 - remainder)
    }
}

/** Утилиты работы с провайдер-данными для сборки эффективного конфига. */
internal object TotsProviderData {
    fun copy(data: JSONObject): JSONObject = JSONObject(data.toString())

    fun string(data: JSONObject, key: String): String? =
        if (data.has(key) && !data.isNull(key)) data.optString(key).takeIf { it.isNotEmpty() } else null

    fun intInRange(data: JSONObject, key: String, range: IntRange): Int? {
        if (!data.has(key) || data.isNull(key)) return null
        val value = data.optInt(key, Int.MIN_VALUE)
        return if (value in range) value else null
    }

    fun stringArray(data: JSONObject, key: String): JSONArray? = data.optJSONArray(key)
}
