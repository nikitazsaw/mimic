package app.mimic.vpn.core.data

import app.mimic.vpn.core.model.DomainRouting
import app.mimic.vpn.core.model.IpRouting
import app.mimic.vpn.core.model.Profile
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.core.model.RovsCaptchaMode
import app.mimic.vpn.core.model.RovsConfig
import app.mimic.vpn.core.model.RovsFingerprint
import app.mimic.vpn.core.model.RovsObfs
import app.mimic.vpn.core.model.RovsProvider
import app.mimic.vpn.core.model.RovsSrtpMode
import app.mimic.vpn.core.model.RovsTurnTransport
import app.mimic.vpn.core.model.RovsVkAuthMode
import app.mimic.vpn.core.model.RovsVkHashMode
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Резервная копия профилей: один JSON-файл, зашифрованный паролем пользователя
 * (PBKDF2-HMAC-SHA256 + AES-256-GCM). Внутри шифрованного блока — все профили;
 * конфигурации RoVS переносятся в переносимом виде (без привязки к Android
 * Keystore устройства) и при импорте заново шифруются ключом Keystore.
 */
object ProfileBackup {

    const val FORMAT = "mimic-backup"
    const val VERSION = 1
    const val MIN_PASSWORD_LENGTH = 6
    const val DEFAULT_ITERATIONS = 120_000
    const val MIN_ITERATIONS = 10_000
    const val MAX_ITERATIONS = 1_000_000

    const val ERR_PASSWORD_SHORT = "Пароль должен быть не короче 6 символов"
    const val ERR_NOT_BACKUP = "Файл не является резервной копией Mimic"
    const val ERR_VERSION = "Неподдерживаемая версия резервной копии"
    const val ERR_DECRYPT = "Неверный пароль или повреждённый файл резервной копии"
    const val ERR_CONTENT = "Повреждённое содержимое резервной копии"
    const val ERR_ROVS_ENCODE = "Не удалось зашифровать профиль RoVS"

    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val KDF = "PBKDF2WithHmacSHA256"
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val AAD = "mimic-backup:v1"

    fun export(
        profiles: List<Profile>,
        rovsStore: RovsProfileStore,
        password: String,
        iterations: Int = DEFAULT_ITERATIONS,
        random: SecureRandom = SecureRandom(),
    ): String {
        if (password.length < MIN_PASSWORD_LENGTH) throw BackupException(ERR_PASSWORD_SHORT)
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) throw BackupException(ERR_CONTENT)

        val entries = JSONArray()
        for (profile in profiles) {
            val entry = JSONObject()
                .put("id", profile.id)
                .put("name", profile.name)
                .put("protocol", profile.protocol.id)
                .put("createdAt", profile.createdAt)
            if (profile.protocol == Protocol.ROVS) {
                val config = runCatching { rovsStore.decode(profile.config) }.getOrNull()
                if (config != null) {
                    entry.put("rovs", encodeRovsConfig(config))
                } else {
                    entry.put("config", profile.config)
                }
            } else {
                entry.put("config", profile.config)
            }
            entries.put(entry)
        }

        val payload = JSONObject().put("profiles", entries).toString()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val key = deriveKey(password, salt, iterations)
        val encrypted = runCatching {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(AAD.toByteArray(Charsets.UTF_8))
            cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
        }.getOrElse { error ->
            throw BackupException("Не удалось зашифровать резервную копию", error)
        }
        val base64 = Base64.getEncoder()
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("createdAt", System.currentTimeMillis())
            .put("kdf", KDF)
            .put("iterations", iterations)
            .put("salt", base64.encodeToString(salt))
            .put("cipher", CIPHER)
            .put("iv", base64.encodeToString(iv))
            .put("data", base64.encodeToString(encrypted))
            .toString(2)
    }

    fun import(
        json: String,
        rovsStore: RovsProfileStore,
        password: String,
    ): List<Profile> {
        if (password.isEmpty()) throw BackupException(ERR_DECRYPT)
        val root = runCatching { JSONObject(json.trim()) }.getOrNull()
            ?: throw BackupException(ERR_NOT_BACKUP)
        if (root.optString("format") != FORMAT) throw BackupException(ERR_NOT_BACKUP)
        if (root.optInt("version", 0) != VERSION) throw BackupException(ERR_VERSION)
        if (root.optString("kdf") != KDF || root.optString("cipher") != CIPHER) {
            throw BackupException(ERR_CONTENT)
        }
        val iterations = root.optInt("iterations", 0)
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) throw BackupException(ERR_CONTENT)
        val salt = decodeBase64(root.optString("salt")) ?: throw BackupException(ERR_CONTENT)
        val iv = decodeBase64(root.optString("iv")) ?: throw BackupException(ERR_CONTENT)
        val data = decodeBase64(root.optString("data")) ?: throw BackupException(ERR_CONTENT)
        if (salt.size != SALT_BYTES || iv.size != IV_BYTES) throw BackupException(ERR_CONTENT)

        val key = deriveKey(password, salt, iterations)
        val decrypted = runCatching {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(AAD.toByteArray(Charsets.UTF_8))
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.getOrElse { error ->
            throw BackupException(ERR_DECRYPT, error)
        }
        val payload = runCatching { JSONObject(decrypted) }.getOrNull()
            ?: throw BackupException(ERR_CONTENT)
        val array = payload.optJSONArray("profiles") ?: throw BackupException(ERR_CONTENT)

        val profiles = mutableListOf<Profile>()
        val seenIds = mutableSetOf<String>()
        for (index in 0 until array.length()) {
            val entry = array.optJSONObject(index) ?: throw BackupException(ERR_CONTENT)
            val id = entry.optString("id").trim()
            val name = entry.optString("name").trim()
            val protocol = Protocol.fromId(entry.optString("protocol"))
                ?: throw BackupException(ERR_CONTENT)
            if (id.isEmpty() || name.isEmpty() || !seenIds.add(id)) {
                throw BackupException(ERR_CONTENT)
            }
            val config = if (entry.has("rovs")) {
                if (protocol != Protocol.ROVS) throw BackupException(ERR_CONTENT)
                val rovsObject = entry.optJSONObject("rovs") ?: throw BackupException(ERR_CONTENT)
                val rovsConfig = parseRovsConfig(rovsObject)
                runCatching { rovsStore.encode(rovsConfig) }.getOrElse { error ->
                    throw BackupException(ERR_ROVS_ENCODE, error)
                }
            } else {
                entry.optString("config", "")
            }
            profiles += Profile(
                id = id,
                name = name,
                protocol = protocol,
                config = config,
                createdAt = entry.optLong("createdAt", 0L),
            )
        }
        return profiles
    }

    private fun encodeRovsConfig(config: RovsConfig): JSONObject = JSONObject()
        .put("host", config.host)
        .put("peerPort", config.peerPort)
        .put("password", config.password)
        .put("provider", config.provider.wire)
        .put("hashes", JSONArray(config.hashes))
        .put("vkAccessToken", config.vkAccessToken.orEmpty())
        .put("workers", config.workers)
        .put("obfs", config.obfs.wire)
        .put("turnTransport", config.turnTransport.wire)
        .put("srtpMode", config.srtpMode.wire)
        .put("fingerprint", config.fingerprint.wire)
        .put("clientIds", config.clientIds)
        .put("captchaMode", config.captchaMode.wire)
        .putOpt("turnHost", config.turnHost)
        .putOpt("turnPort", config.turnPort)
        .putOpt("customTurnIps", config.customTurnIps)
        .put(
            "domainRouting",
            JSONObject()
                .put("enabled", config.domainRouting.enabled)
                .put("whitelist", config.domainRouting.whitelist)
                .put("excludeRuZones", config.domainRouting.excludeRuZones)
                .put("templateDomains", config.domainRouting.templateDomains)
                .put("directDomains", config.domainRouting.directDomains)
                .put("domainFiles", JSONArray(config.domainRouting.domainFiles)),
        )
        .put(
            "ipRouting",
            JSONObject()
                .put("enabled", config.ipRouting.enabled)
                .put("whitelist", config.ipRouting.whitelist)
                .put("directIps", config.ipRouting.directIps),
        )
        .put("vkHashMode", config.vkHashMode.wire)
        .put("vkAuthMode", config.vkAuthMode.wire)
        .putOpt("generationId", config.generationId)
        .putOpt("sessionSalt", config.sessionSalt)

    private fun parseRovsConfig(obj: JSONObject): RovsConfig {
        val host = obj.optString("host", "").trim()
        if (host.isEmpty()) throw BackupException(ERR_CONTENT)
        val hashesArray = obj.optJSONArray("hashes") ?: JSONArray()
        val hashes = (0 until hashesArray.length()).mapNotNull { index ->
            hashesArray.optString(index, "").takeIf { it.isNotBlank() }
        }
        val domain = obj.optJSONObject("domainRouting") ?: JSONObject()
        val domainFilesArray = domain.optJSONArray("domainFiles") ?: JSONArray()
        val domainFiles = (0 until domainFilesArray.length()).mapNotNull { index ->
            domainFilesArray.optString(index, "").takeIf { it.isNotBlank() }
        }
        val ip = obj.optJSONObject("ipRouting") ?: JSONObject()
        return RovsConfig(
            host = host,
            peerPort = obj.optInt("peerPort", 0),
            password = obj.optString("password", ""),
            provider = RovsProvider.fromWire(obj.optString("provider", RovsProvider.VK_CALLS.wire))
                ?: throw BackupException(ERR_CONTENT),
            hashes = hashes,
            vkAccessToken = obj.optString("vkAccessToken", "").takeIf { it.isNotBlank() },
            workers = obj.optInt("workers", 10),
            obfs = RovsObfs.fromWire(obj.optString("obfs", RovsObfs.UNIFIED.wire))
                ?: RovsObfs.UNIFIED,
            turnTransport = RovsTurnTransport.fromWire(
                obj.optString("turnTransport", RovsTurnTransport.UDP.wire),
            ) ?: RovsTurnTransport.UDP,
            srtpMode = RovsSrtpMode.fromWire(obj.optString("srtpMode", RovsSrtpMode.AUTO.wire))
                ?: RovsSrtpMode.AUTO,
            fingerprint = RovsFingerprint.fromWire(
                obj.optString("fingerprint", RovsFingerprint.FIREFOX.wire),
            ) ?: RovsFingerprint.FIREFOX,
            clientIds = obj.optString("clientIds", RovsConfig.DEFAULT_CLIENT_IDS),
            captchaMode = RovsCaptchaMode.fromWire(
                obj.optString("captchaMode", RovsCaptchaMode.AUTO.wire),
            ) ?: RovsCaptchaMode.AUTO,
            turnHost = obj.optString("turnHost", "").takeIf { it.isNotBlank() },
            turnPort = if (obj.has("turnPort") && !obj.isNull("turnPort")) {
                obj.optInt("turnPort").takeIf { it > 0 }
            } else {
                null
            },
            customTurnIps = obj.optString("customTurnIps", "").takeIf { it.isNotBlank() },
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
                obj.optString("vkHashMode", RovsVkHashMode.MANUAL.wire),
            ) ?: RovsVkHashMode.MANUAL,
            vkAuthMode = RovsVkAuthMode.fromWire(
                obj.optString("vkAuthMode", RovsVkAuthMode.VKCALLS.wire),
            ) ?: RovsVkAuthMode.VKCALLS,
            generationId = if (obj.has("generationId") && !obj.isNull("generationId")) {
                obj.optLong("generationId").takeIf { it > 0 }
            } else {
                null
            },
            sessionSalt = obj.optString("sessionSalt", "").takeIf { it.isNotBlank() },
        )
    }

    private fun deriveKey(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(KDF)
            SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun decodeBase64(value: String): ByteArray? {
        if (value.isBlank()) return null
        return runCatching { Base64.getDecoder().decode(value) }.getOrNull()
    }
}
