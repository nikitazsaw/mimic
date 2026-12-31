package app.mimic.vpn.core.wdtt

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Base64

/**
 * Дополнения запуска из CarrierProcess референса: состояние VK Teams
 * (`teams_store`/`teams_key` в START_CONFIG) и флаги конфига MASQUE.
 */
object WdttLaunchExtras {

    private fun digest(value: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))

    fun teamsStoreFile(dir: File, peer: String, deviceId: String, password: String): File {
        val id = digest("wdttplus/teams/id\u0000$peer\u0000$deviceId\u0000$password")
            .take(16).joinToString("") { "%02x".format(it.toInt() and 255) }
        return File(dir, "$id.enc")
    }

    fun teamsKey(peer: String, deviceId: String, password: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(
            digest("wdttplus/teams/key\u0000$deviceId\u0000$password\u0000$peer"),
        )

    /** Дописывает `teams_store` и `teams_key` в START_CONFIG, как референс при `-vk-teams=true`. */
    fun applyTeams(start: JSONObject, args: List<String>, teamsDir: File): JSONObject {
        if ("-vk-teams=true" !in args) return start
        val peer = args.valueAfter("-peer") ?: return start
        val deviceId = args.valueAfter("-device-id") ?: return start
        val password = start.optString("connection_password")
        start.put("teams_store", teamsStoreFile(teamsDir, peer, deviceId, password).absolutePath)
        start.put("teams_key", teamsKey(peer, deviceId, password))
        return start
    }

    /** Флаги MASQUE-конфига, как референс добавляет их к argv при `-rt-masque=true`. */
    fun masqueArgs(args: List<String>, configFile: File): List<String> {
        if ("-rt-masque=true" !in args) return args
        return args + listOf("-rt-masque-config", configFile.absolutePath, "-rt-masque-accept-tos=true")
    }

    private fun List<String>.valueAfter(flag: String): String? =
        indexOf(flag).takeIf { it >= 0 }?.let { getOrNull(it + 1) }
}
