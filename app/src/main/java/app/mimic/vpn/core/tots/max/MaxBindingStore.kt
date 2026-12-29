package app.mimic.vpn.core.tots.max

import app.mimic.vpn.core.tots.TotsMaxGroup
import app.mimic.vpn.core.tots.wb.writePrivateAtomically
import org.json.JSONObject
import java.io.File

/** Привязка группы MAX: `{ "group_url": "https://web.max.ru/-<id>", "group_id": "-<id>" }`. */
data class MaxBinding(
    val groupUrl: String,
    val groupId: String,
)

/** Хранилище `${filesDir}/tots/max-binding.json`. */
class MaxBindingStore(val file: File) {

    fun load(): MaxBinding? {
        if (!file.isFile) return null
        return try {
            val root = JSONObject(file.readText())
            val groupId = TotsMaxGroup.normalize(root.optString("group_id"))
                ?: TotsMaxGroup.normalize(root.optString("group_url"))
                ?: return null
            val url = root.optString("group_url").takeIf { it.isNotBlank() } ?: "https://web.max.ru/$groupId"
            MaxBinding(groupUrl = url, groupId = groupId)
        } catch (_: Exception) {
            null
        }
    }

    fun groupId(): String? = load()?.groupId

    fun save(binding: MaxBinding) {
        val root = JSONObject()
            .put("group_url", binding.groupUrl)
            .put("group_id", binding.groupId)
        writePrivateAtomically(file, root.toString().toByteArray(Charsets.UTF_8))
    }

    fun clear() {
        runCatching { file.delete() }
    }
}
