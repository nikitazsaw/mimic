package app.mimic.vpn.core.data

import app.mimic.vpn.core.model.DomainRouting
import app.mimic.vpn.core.model.IpRouting
import app.mimic.vpn.core.model.RovsCaptchaMode
import app.mimic.vpn.core.model.RovsConfig
import app.mimic.vpn.core.model.RovsFingerprint
import app.mimic.vpn.core.model.RovsObfs
import app.mimic.vpn.core.model.RovsProvider
import app.mimic.vpn.core.model.RovsSrtpMode
import app.mimic.vpn.core.model.RovsTurnTransport
import app.mimic.vpn.core.model.RovsVkAuthMode
import app.mimic.vpn.core.model.RovsVkHashMode
import app.mimic.vpn.core.rovs.RovsErrorMessages
import app.mimic.vpn.core.rovs.RovsLinkParser
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

class RovsProfileException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * JSON-кодек конфигурации RoVS для поля [app.mimic.vpn.core.model.Profile.config].
 * Несекретные поля хранятся открыто, секреты (пароль, хеши, VK-токен) — одним
 * зашифрованным блоком `secrets` (AES-GCM, ключ из Android Keystore).
 */
object RovsConfigCodec {
    const val VERSION = 1

    fun encode(config: RovsConfig, cipher: SecretCipher): String {
        val secretsJson = JSONObject()
            .put("password", config.password)
            .put("hashes", JSONArray(config.hashes))
            .put("vkAccessToken", config.vkAccessToken ?: "")
            .toString()
        val encrypted = cipher.encrypt(secretsJson.toByteArray(Charsets.UTF_8))
        val root = JSONObject()
            .put("v", VERSION)
            .put("host", config.host)
            .put("port", config.peerPort.toString())
            .put("peerPort", config.peerPort)
            .put("provider", config.provider.wire)
            .put("workers", config.workers)
            .put("obfs", config.obfs.wire)
            .put("turnTransport", config.turnTransport.wire)
            .put("srtpMode", config.srtpMode.wire)
            .put("fingerprint", config.fingerprint.wire)
            .put("clientIds", config.clientIds)
            .put("captchaMode", config.captchaMode.wire)
            .put("vkHashMode", config.vkHashMode.wire)
            .put("vkAuthMode", config.vkAuthMode.wire)
            .put("secrets", Base64.getEncoder().encodeToString(encrypted))
        config.turnHost?.let { root.put("turnHost", it) }
        config.turnPort?.let { root.put("turnPort", it) }
        config.customTurnIps?.let { root.put("customTurnIps", it) }
        config.generationId?.let { root.put("generationId", it) }
        config.sessionSalt?.let { root.put("sessionSalt", it) }
        root.put(
            "domainRouting",
            JSONObject()
                .put("enabled", config.domainRouting.enabled)
                .put("whitelist", config.domainRouting.whitelist)
                .put("excludeRuZones", config.domainRouting.excludeRuZones)
                .put("templateDomains", config.domainRouting.templateDomains)
                .put("directDomains", config.domainRouting.directDomains)
                .put("domainFiles", JSONArray(config.domainRouting.domainFiles)),
        )
        root.put(
            "ipRouting",
            JSONObject()
                .put("enabled", config.ipRouting.enabled)
                .put("whitelist", config.ipRouting.whitelist)
                .put("directIps", config.ipRouting.directIps),
        )
        return root.toString()
    }

    fun decode(json: String, cipher: SecretCipher): RovsConfig {
        try {
            val root = JSONObject(json)
            if (root.optInt("v", 0) != VERSION) {
                throw RovsProfileException(RovsErrorMessages.PROFILE_CORRUPT)
            }
            val secretsEncoded = root.optString("secrets", "")
            if (secretsEncoded.isBlank()) {
                throw RovsProfileException(RovsErrorMessages.PROFILE_CORRUPT)
            }
            val decrypted = runCatching {
                cipher.decrypt(Base64.getDecoder().decode(secretsEncoded))
            }.getOrNull() ?: throw RovsProfileException(RovsErrorMessages.PROFILE_CORRUPT)
            val secrets = JSONObject(String(decrypted, Charsets.UTF_8))
            val hashesArray = secrets.optJSONArray("hashes") ?: JSONArray()
            val hashes = (0 until hashesArray.length()).mapNotNull { index ->
                hashesArray.optString(index, "").takeIf { it.isNotBlank() }
            }
            val domain = root.optJSONObject("domainRouting") ?: JSONObject()
            val domainFilesArray = domain.optJSONArray("domainFiles") ?: JSONArray()
            val domainFiles = (0 until domainFilesArray.length()).mapNotNull { index ->
                domainFilesArray.optString(index, "").takeIf { it.isNotBlank() }
            }
            val ip = root.optJSONObject("ipRouting") ?: JSONObject()
            return RovsConfig(
                host = root.getString("host"),
                peerPort = root.getInt("peerPort"),
                password = secrets.optString("password", ""),
                provider = RovsProvider.fromWire(root.optString("provider", RovsProvider.VK_CALLS.wire))
                    ?: throw RovsProfileException(RovsErrorMessages.PROFILE_CORRUPT),
                hashes = hashes,
                vkAccessToken = secrets.optString("vkAccessToken", "").takeIf { it.isNotBlank() },
                workers = root.optInt("workers", 10),
                obfs = RovsObfs.fromWire(root.optString("obfs", RovsObfs.UNIFIED.wire))
                    ?: RovsObfs.UNIFIED,
                turnTransport = RovsTurnTransport.fromWire(
                    root.optString("turnTransport", RovsTurnTransport.UDP.wire),
                ) ?: RovsTurnTransport.UDP,
                srtpMode = RovsSrtpMode.fromWire(root.optString("srtpMode", RovsSrtpMode.AUTO.wire))
                    ?: RovsSrtpMode.AUTO,
                fingerprint = RovsFingerprint.fromWire(
                    root.optString("fingerprint", RovsFingerprint.FIREFOX.wire),
                ) ?: RovsFingerprint.FIREFOX,
                clientIds = root.optString("clientIds", RovsConfig.DEFAULT_CLIENT_IDS),
                captchaMode = RovsCaptchaMode.fromWire(
                    root.optString("captchaMode", RovsCaptchaMode.AUTO.wire),
                ) ?: RovsCaptchaMode.AUTO,
                turnHost = root.optString("turnHost", "").takeIf { it.isNotBlank() },
                turnPort = if (root.has("turnPort") && !root.isNull("turnPort")) root.getInt("turnPort") else null,
                customTurnIps = root.optString("customTurnIps", "").takeIf { it.isNotBlank() },
                domainRouting = DomainRouting(
                    enabled = domain.optBoolean("enabled", false),
                    whitelist = domain.optBoolean("whitelist", false),
                    excludeRuZones = domain.optBoolean("excludeRuZones", false),
                    templateDomains = domain.optBoolean("templateDomains", false),
                    directDomains = domain.optString("directDomains", ""),
                    domainFiles = domainFiles,
                ),
                ipRouting = IpRouting(
                    enabled = ip.optBoolean("enabled", false),
                    whitelist = ip.optBoolean("whitelist", false),
                    directIps = ip.optString("directIps", ""),
                ),
                vkHashMode = RovsVkHashMode.fromWire(
                    root.optString("vkHashMode", RovsVkHashMode.MANUAL.wire),
                ) ?: RovsVkHashMode.MANUAL,
                vkAuthMode = RovsVkAuthMode.fromWire(
                    root.optString("vkAuthMode", RovsVkAuthMode.VKCALLS.wire),
                ) ?: RovsVkAuthMode.VKCALLS,
                generationId = if (root.has("generationId") && !root.isNull("generationId")) {
                    root.getLong("generationId")
                } else {
                    null
                },
                sessionSalt = root.optString("sessionSalt", "").takeIf { it.isNotBlank() },
            )
        } catch (e: RovsProfileException) {
            throw e
        } catch (e: Exception) {
            throw RovsProfileException(RovsErrorMessages.PROFILE_CORRUPT, e)
        }
    }
}

/** Хранилище конфигурации RoVS в [app.mimic.vpn.core.model.Profile.config]. */
class RovsProfileStore(private val cipher: SecretCipher) {

    fun encode(config: RovsConfig): String = RovsConfigCodec.encode(config, cipher)

    /**
     * Декодирует сохранённый JSON; для совместимости принимает и сырую ссылку
     * `rovs://...`, если профиль был добавлен до шифрования секретов.
     */
    fun decode(config: String): RovsConfig {
        val trimmed = config.trim()
        if (trimmed.isEmpty()) throw RovsProfileException(RovsErrorMessages.PROFILE_CORRUPT)
        if (trimmed.startsWith("{")) {
            val json = runCatching { JSONObject(trimmed) }.getOrNull()
                ?: throw RovsProfileException(RovsErrorMessages.PROFILE_CORRUPT)
            if (json.has("v")) return RovsConfigCodec.decode(trimmed, cipher)
            if (json.has("host")) {
                // Формат ui.data.ProfileConfig (ручная форма UI): host/port/secret.
                val portText = json.optString("port", "").trim()
                val peerPort = when {
                    portText.isEmpty() -> 46000
                    else -> portText.toIntOrNull() ?: 0
                }
                return RovsConfig(
                    host = json.optString("host", "").trim(),
                    peerPort = peerPort,
                    password = json.optString("secret", "").trim(),
                    provider = RovsProvider.VK_WORKSPACE,
                )
            }
            throw RovsProfileException(RovsErrorMessages.PROFILE_CORRUPT)
        }
        if (trimmed.startsWith("rovs://", ignoreCase = true)) {
            val link = RovsLinkParser.parse(trimmed).getOrElse { error ->
                throw RovsProfileException(error.message ?: RovsErrorMessages.PROFILE_CORRUPT, error)
            }
            return link.toConfig()
        }
        throw RovsProfileException(RovsErrorMessages.PROFILE_CORRUPT)
    }

    /** Преобразует ввод пользователя (ссылку или JSON) в шифрованный JSON профиля. */
    fun normalizeForStorage(input: String): String {
        val trimmed = input.trim()
        if (trimmed.startsWith("{") || trimmed.startsWith("rovs://", ignoreCase = true)) {
            return encode(decode(trimmed))
        }
        throw RovsProfileException("Неподдерживаемая ссылка RoVS")
    }
}
