package app.mimic.vpn.core.jorey

import app.mimic.vpn.core.data.SecretCipher
import org.json.JSONObject
import java.util.Base64

class JoreyProfileException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * JSON-кодек конфигурации Jorey для поля `Profile.config` и сборка ссылок
 * `jorey://` обратно из конфига (для stdin обёртки mimic-jorey).
 * Несекретные поля (wss, https, tlsName, caPem, clientId) хранятся открыто,
 * секреты (seed, psk) — одним зашифрованным блоком `secrets` (AES-GCM,
 * ключ из Android Keystore).
 */
object JoreyConfigCodec {
    const val VERSION = 1

    fun encode(config: JoreyConfig, cipher: SecretCipher): String {
        val secretsJson = JSONObject()
            .put("seed", config.seed)
            .put("psk", config.psk)
            .toString()
        val encrypted = cipher.encrypt(secretsJson.toByteArray(Charsets.UTF_8))
        val root = JSONObject()
            .put("v", VERSION)
            .put("wss", config.wss)
            .put("https", config.https)
            .put("tlsName", config.tlsName)
            .put("caPem", config.caPem)
            .put("secrets", Base64.getEncoder().encodeToString(encrypted))
        config.clientId?.let { root.put("clientId", it) }
        return root.toString()
    }

    /**
     * Разбирает сохранённый JSON; для совместимости принимает и сырую ссылку
     * `jorey://...` (профиль, добавленный до кодека хранилища).
     */
    fun decode(json: String, cipher: SecretCipher): JoreyConfig {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw JoreyProfileException(JoreyErrorMessages.PROFILE_CORRUPT, e)
        }
        if (root.optInt("v", 0) != VERSION) {
            throw JoreyProfileException(JoreyErrorMessages.PROFILE_CORRUPT)
        }
        val secretsEncoded = root.optString("secrets", "")
        if (secretsEncoded.isBlank()) {
            throw JoreyProfileException(JoreyErrorMessages.PROFILE_CORRUPT)
        }
        val decrypted = runCatching {
            cipher.decrypt(Base64.getDecoder().decode(secretsEncoded))
        }.getOrNull() ?: throw JoreyProfileException(JoreyErrorMessages.PROFILE_CORRUPT)
        val secrets = try {
            JSONObject(String(decrypted, Charsets.UTF_8))
        } catch (e: Exception) {
            throw JoreyProfileException(JoreyErrorMessages.PROFILE_CORRUPT, e)
        }
        val clientId = root.optString("clientId", "").takeIf { it.isNotBlank() }
        // Валидация повторяет правила парсера ссылок: собираем ссылку обратно
        // и прогоняем через парсер.
        val reconstructed = toLink(
            JoreyConfig(
                version = VERSION,
                wss = root.optString("wss", ""),
                https = root.optString("https", ""),
                tlsName = root.optString("tlsName", ""),
                caPem = root.optString("caPem", ""),
                seed = secrets.optString("seed", ""),
                clientId = clientId,
                psk = secrets.optString("psk", ""),
            ),
        )
        return JoreyLinkParser.parse(reconstructed).getOrElse { error ->
            throw JoreyProfileException(error.message ?: JoreyErrorMessages.PROFILE_CORRUPT, error)
        }
    }

    /** Собирает ссылку `jorey://` из конфига (base64url без padding). */
    fun toLink(config: JoreyConfig): String {
        val payload = JSONObject()
            .put("version", config.version)
            .put("wss", config.wss)
            .put("https", config.https)
            .put("tlsName", config.tlsName)
            .put("caPem", config.caPem)
            .put("seed", config.seed)
        config.clientId?.let { payload.put("clientId", it) }
        payload.put("psk", config.psk)
        val encoded = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(payload.toString().toByteArray(Charsets.UTF_8))
        return "jorey://" + encoded
    }
}

/** Хранилище конфигурации Jorey в поле `Profile.config`. */
class JoreyProfileStore(private val cipher: SecretCipher) {

    fun encode(config: JoreyConfig): String = JoreyConfigCodec.encode(config, cipher)

    fun decode(config: String): JoreyConfig {
        val trimmed = config.trim()
        if (trimmed.isEmpty()) throw JoreyProfileException(JoreyErrorMessages.PROFILE_CORRUPT)
        if (trimmed.startsWith("{")) {
            return JoreyConfigCodec.decode(trimmed, cipher)
        }
        if (trimmed.startsWith("jorey://", ignoreCase = true)) {
            val link = JoreyLinkParser.parse(trimmed).getOrElse { error ->
                throw JoreyProfileException(error.message ?: JoreyErrorMessages.PROFILE_CORRUPT, error)
            }
            return link
        }
        throw JoreyProfileException(JoreyErrorMessages.PROFILE_CORRUPT)
    }

    /** Преобразует ввод пользователя (ссылку или JSON) в шифрованный JSON профиля. */
    fun normalizeForStorage(input: String): String {
        val trimmed = input.trim()
        if (trimmed.startsWith("{") || trimmed.startsWith("jorey://", ignoreCase = true)) {
            return encode(decode(trimmed))
        }
        throw JoreyProfileException("Неподдерживаемая ссылка Jorey")
    }

    /** Ссылка для stdin обёртки; содержит секреты, не логировать. */
    fun toLink(config: JoreyConfig): String = JoreyConfigCodec.toLink(config)
}
