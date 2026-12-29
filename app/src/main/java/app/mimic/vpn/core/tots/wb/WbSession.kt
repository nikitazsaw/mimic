package app.mimic.vpn.core.tots.wb

import app.mimic.vpn.core.tots.TotsErrorMessages
import org.json.JSONException
import org.json.JSONObject

class WbSessionException(message: String) : Exception(message)

/**
 * Сессия клиентского аккаунта ВБ Чата — формат `session.wb-session` из ToTS:
 * `{"version":1,"user_id":"…","access_token":"…","validation_key":"…"}`.
 * Ограничения повторяют `Providers/wb-chat/src/lib.rs`.
 */
data class WbSession(
    val userId: String,
    val accessToken: String,
    val validationKey: String? = null,
) {
    fun toJson(): String {
        val root = JSONObject()
            .put("version", 1)
            .put("user_id", userId)
            .put("access_token", accessToken)
        if (validationKey != null) root.put("validation_key", validationKey)
        return root.toString()
    }

    companion object {
        const val MAX_BYTES = 32 * 1024

        @Throws(WbSessionException::class)
        fun parse(bytes: ByteArray): WbSession {
            if (bytes.size > MAX_BYTES) throw WbSessionException(TotsErrorMessages.WB_SESSION_INVALID)
            return parse(String(bytes, Charsets.UTF_8))
        }

        @Throws(WbSessionException::class)
        fun parse(json: String): WbSession {
            if (json.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
                throw WbSessionException(TotsErrorMessages.WB_SESSION_INVALID)
            }
            val root = try {
                JSONObject(json)
            } catch (_: JSONException) {
                throw WbSessionException(TotsErrorMessages.WB_SESSION_INVALID)
            }
            if (root.optInt("version", -1) != 1) {
                throw WbSessionException(TotsErrorMessages.WB_SESSION_INVALID)
            }
            val userId = root.optString("user_id")
            val accessToken = root.optString("access_token")
            val validationKey = if (root.has("validation_key") && !root.isNull("validation_key")) {
                root.optString("validation_key")
            } else {
                null
            }
            if (!validId(userId) || !validSecret(accessToken)) {
                throw WbSessionException(TotsErrorMessages.WB_SESSION_INVALID)
            }
            if (validationKey != null && !validSecret(validationKey)) {
                throw WbSessionException(TotsErrorMessages.WB_SESSION_INVALID)
            }
            return WbSession(userId = userId, accessToken = accessToken, validationKey = validationKey)
        }

        fun validId(value: String): Boolean =
            value.isNotEmpty() &&
                value.length <= 256 &&
                value != "." &&
                value != ".." &&
                value.all { it.isLetterOrDigit() && it.code < 128 || it in "-_.:" }

        fun validSecret(value: String): Boolean =
            value.isNotEmpty() && value.all { it.code in 0x21..0x7E }
    }
}

/**
 * Хранилище `filesDir/tots/wb-session.json`: атомарная запись (временный
 * файл рядом + rename) с правами только владельца.
 */
class WbSessionStore(val file: java.io.File) {

    fun exists(): Boolean = file.isFile

    fun loadOrNull(): WbSession? = try {
        if (!file.isFile) null else WbSession.parse(file.readBytes())
    } catch (_: Exception) {
        null
    }

    /** Проверяет сохранённую сессию и соответствие аккаунту из ссылки. */
    @Throws(WbSessionException::class)
    fun requireFor(clientUserId: String): WbSession {
        if (!file.isFile) throw WbSessionException(TotsErrorMessages.WB_SESSION_MISSING)
        val session = try {
            WbSession.parse(file.readBytes())
        } catch (e: WbSessionException) {
            throw WbSessionException(TotsErrorMessages.WB_SESSION_INVALID)
        }
        if (session.userId != clientUserId) {
            throw WbSessionException(TotsErrorMessages.wbSessionWrongAccount(clientUserId))
        }
        return session
    }

    @Throws(WbSessionException::class)
    fun save(session: WbSession) {
        val payload = session.toJson().toByteArray(Charsets.UTF_8)
        if (payload.size > WbSession.MAX_BYTES) {
            throw WbSessionException(TotsErrorMessages.WB_SESSION_INVALID)
        }
        writePrivateAtomically(file, payload)
    }

    fun clear() {
        runCatching { file.delete() }
    }
}

internal fun writePrivateAtomically(target: java.io.File, payload: ByteArray) {
    target.parentFile?.mkdirs()
    val staging = java.io.File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
    staging.writeBytes(payload)
    runCatching {
        staging.setReadable(false, false)
        staging.setWritable(false, false)
        staging.setReadable(true, true)
        staging.setWritable(true, true)
    }
    if (!staging.renameTo(target)) {
        target.writeBytes(payload)
        staging.delete()
    }
}
