package app.mimic.vpn.ui.data

import app.mimic.vpn.core.model.Profile
import org.json.JSONObject

data class ProfileDetails(
    val host: String,
    val port: String,
    val note: String,
    val secret: String,
) {
    val hostLine: String
        get() = when {
            host.isBlank() -> "—"
            port.isBlank() -> host
            else -> "$host:$port"
        }
}

/**
 * Представление деталей профиля (сервер, порт, заметка, секрет) поверх
 * строкового поля Profile.config, пока core-модель профиля не расширена.
 * Для профилей из ссылок в config хранится исходная ссылка целиком.
 */
object ProfileConfig {

    fun encode(host: String, port: String, note: String = "", secret: String = ""): String =
        JSONObject()
            .put(KEY_HOST, host)
            .put(KEY_PORT, port)
            .put(KEY_NOTE, note)
            .put(KEY_SECRET, secret)
            .toString()

    fun decode(profile: Profile, linkNote: String, linkHostFallback: String): ProfileDetails {
        val raw = profile.config.trim()
        if (raw.startsWith("{")) {
            runCatching {
                val obj = JSONObject(raw)
                if (obj.has("v") && obj.has("provider")) {
                    val port = obj.optString(KEY_PORT).ifBlank {
                        obj.optInt("peerPort", 0).takeIf { it > 0 }?.toString().orEmpty()
                    }
                    return ProfileDetails(
                        host = obj.optString(KEY_HOST),
                        port = port,
                        note = providerLabel(obj.optString("provider")),
                        secret = "",
                    )
                }
                return ProfileDetails(
                    host = obj.optString(KEY_HOST),
                    port = obj.optString(KEY_PORT),
                    note = obj.optString(KEY_NOTE),
                    secret = obj.optString(KEY_SECRET),
                )
            }
        }
        if (raw.contains("://")) {
            val parsed = LinkParser.parse(raw)
            if (parsed != null) {
                return ProfileDetails(
                    host = parsed.host.ifBlank { linkHostFallback },
                    port = parsed.port,
                    note = linkNote,
                    secret = "",
                )
            }
        }
        return ProfileDetails(host = raw, port = "", note = "", secret = "")
    }

    private fun providerLabel(wire: String): String = when (wire) {
        "vk_workspace" -> "VK Workspace"
        "vk_calls" -> "VK Звонки"
        else -> ""
    }

    private const val KEY_HOST = "host"
    private const val KEY_PORT = "port"
    private const val KEY_NOTE = "note"
    private const val KEY_SECRET = "secret"
}
