package app.mimic.vpn.core.data

import app.mimic.vpn.core.model.Profile
import app.mimic.vpn.core.model.Protocol
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class ProfileRepository(private val filesDir: File) {

    private val file: File
        get() = File(filesDir, FILE_NAME)

    fun load(): List<Profile> {
        val source = file
        if (!source.isFile) return emptyList()
        return runCatching {
            val array = JSONArray(source.readText(Charsets.UTF_8))
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString(KEY_ID).takeIf { it.isNotBlank() } ?: continue
                    val protocol = Protocol.fromId(item.optString(KEY_PROTOCOL)) ?: continue
                    add(
                        Profile(
                            id = id,
                            name = item.optString(KEY_NAME),
                            protocol = protocol,
                            config = item.optString(KEY_CONFIG),
                            createdAt = item.optLong(KEY_CREATED_AT),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(profiles: List<Profile>) {
        filesDir.mkdirs()
        val array = JSONArray()
        profiles.forEach { profile ->
            array.put(
                JSONObject()
                    .put(KEY_ID, profile.id)
                    .put(KEY_NAME, profile.name)
                    .put(KEY_PROTOCOL, profile.protocol.id)
                    .put(KEY_CONFIG, profile.config)
                    .put(KEY_CREATED_AT, profile.createdAt),
            )
        }
        val payload = array.toString(2)
        val temp = File(filesDir, "$FILE_NAME.tmp")
        temp.writeText(payload, Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            file.writeText(payload, Charsets.UTF_8)
            temp.delete()
        }
    }

    private companion object {
        const val FILE_NAME = "profiles.json"
        const val KEY_ID = "id"
        const val KEY_NAME = "name"
        const val KEY_PROTOCOL = "protocol"
        const val KEY_CONFIG = "config"
        const val KEY_CREATED_AT = "createdAt"
    }
}
