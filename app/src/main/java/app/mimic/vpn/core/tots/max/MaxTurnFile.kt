package app.mimic.vpn.core.tots.max

import app.mimic.vpn.core.tots.wb.writePrivateAtomically
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Одно TURN-назначение MAX. */
data class MaxTurnAssignment(
    val conversationId: String?,
    val username: String,
    val password: String,
    val urls: List<String>,
    val stun: List<String>,
    val expiresAt: Long,
)

/**
 * Формат `max-turn.json`, который читает `Providers/max.rs` на Android:
 * корень дублирует первый грант, `assignments` — обязательный массив.
 * Каждая запись: `expires_at > now + 60`, непустые логин/пароль, хотя бы один
 * UDP `turn:` URL.
 */
object MaxTurnFileCodec {
    const val MIN_TTL_SECONDS = 60L

    fun isUdpTurnUrl(url: String): Boolean =
        url.startsWith("turn:") && !url.lowercase().contains("transport=tcp")

    fun isStunUrl(url: String): Boolean = url.startsWith("stun:")

    /**
     * Разбирает файл; возвращает пустой список, если группа не совпала или
     * подходящих назначений нет. [nowSec] — unix-секунды.
     */
    fun parseAssignments(raw: String, expectedGroupId: String, nowSec: Long): List<MaxTurnAssignment> {
        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return emptyList()
        }
        if (root.optString("group_id") != expectedGroupId) return emptyList()
        val entries = root.optJSONArray("assignments") ?: return emptyList()
        val result = ArrayList<MaxTurnAssignment>()
        for (index in 0 until entries.length()) {
            val entry = entries.optJSONObject(index) ?: continue
            parseAssignment(entry, nowSec)?.let(result::add)
        }
        return result
    }

    fun parseAssignment(entry: JSONObject, nowSec: Long): MaxTurnAssignment? {
        val expiresAt = entry.optLong("expires_at", 0L)
        if (expiresAt <= nowSec + MIN_TTL_SECONDS) return null
        val username = entry.optString("username")
        val password = entry.optString("password")
        if (username.isEmpty() || password.isEmpty()) return null
        val urls = stringList(entry.optJSONArray("urls"))
            .map { it.trim() }
            .filter(::isUdpTurnUrl)
        if (urls.isEmpty()) return null
        val stun = stringList(entry.optJSONArray("stun"))
            .map { it.trim() }
            .filter(::isStunUrl)
        val conversationId = entry.optString("conversation_id").takeIf { it.isNotEmpty() }
        return MaxTurnAssignment(
            conversationId = conversationId,
            username = username,
            password = password,
            urls = urls,
            stun = stun,
            expiresAt = expiresAt,
        )
    }

    fun buildJson(groupId: String, assignments: List<MaxTurnAssignment>): String {
        require(assignments.isNotEmpty()) { "MAX turn assignments must not be empty" }
        val array = JSONArray()
        assignments.forEach { item -> array.put(toJson(item)) }
        val root = toJson(assignments.first())
            .put("group_id", groupId)
            .put("assignments", array)
        return root.toString()
    }

    private fun toJson(item: MaxTurnAssignment): JSONObject {
        val obj = JSONObject()
            .put("username", item.username)
            .put("password", item.password)
            .put("urls", JSONArray(item.urls))
            .put("stun", JSONArray(item.stun))
            .put("expires_at", item.expiresAt)
        item.conversationId?.let { obj.put("conversation_id", it) }
        return obj
    }

    private fun stringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = ArrayList<String>(array.length())
        for (index in 0 until array.length()) {
            val value = array.optString(index)
            if (value.isNotEmpty()) out.add(value)
        }
        return out
    }
}

/** Хранилище `${filesDir}/tots/max-turn.json` с атомарной записью. */
class MaxTurnFileStore(val file: File, private val clock: () -> Long = { System.currentTimeMillis() / 1000L }) {

    fun exists(): Boolean = file.isFile

    fun readFresh(groupId: String): List<MaxTurnAssignment> {
        if (!file.isFile) return emptyList()
        val raw = runCatching { file.readText() }.getOrNull() ?: return emptyList()
        return MaxTurnFileCodec.parseAssignments(raw, groupId, clock())
    }

    fun write(groupId: String, assignments: List<MaxTurnAssignment>) {
        val payload = MaxTurnFileCodec.buildJson(groupId, assignments)
        writePrivateAtomically(file, payload.toByteArray(Charsets.UTF_8))
    }

    fun clear() {
        runCatching { file.delete() }
    }
}
