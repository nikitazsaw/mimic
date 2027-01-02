package app.mimic.vpn.core.rovs

import app.mimic.vpn.core.model.RovsConfig
import app.mimic.vpn.core.model.RovsProvider
import app.mimic.vpn.core.model.RovsVkAuthMode
import app.mimic.vpn.core.model.RovsVkHashMode
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class RovsLink(
    val host: String,
    val peerPort: Int,
    val password: String = "",
    val hashes: List<String> = emptyList(),
    val vkAccessToken: String = "",
    val power: Int? = null,
    val provider: RovsProvider? = null,
) {
    fun toConfig(): RovsConfig {
        val workspace = provider == RovsProvider.VK_WORKSPACE
        val token = vkAccessToken.takeIf { it.isNotBlank() && !workspace }
        return RovsConfig(
            host = host,
            peerPort = peerPort,
            password = password,
            provider = provider ?: RovsProvider.VK_CALLS,
            hashes = if (workspace) emptyList() else hashes,
            vkAccessToken = token,
            workers = power ?: 10,
            vkHashMode = if (token != null) RovsVkHashMode.AUTO_JS else RovsVkHashMode.MANUAL,
            vkAuthMode = if (token != null) RovsVkAuthMode.AUTO_JS else RovsVkAuthMode.VKCALLS,
        )
    }
}

/**
 * Парсер ссылок `rovs://` (v2 `connect?...`, легаси `password@host:port` и
 * зашифрованный payload AES-256-GCM с ключами `rovs-chiper-key` /
 * `csqtt-chiper-key`). Повторяет правила `parseRovsLink` из приложения RoVS.
 */
object RovsLinkParser {

    private const val PREFIX = "rovs://"
    private const val ROVS_CIPHER_KEY_SEED = "rovs-chiper-key"
    private const val CSQTT_CIPHER_KEY_SEED = "csqtt-chiper-key"

    private val cipherKey: SecretKeySpec by lazy { linkCipherKey(ROVS_CIPHER_KEY_SEED) }
    private val legacyCipherKey: SecretKeySpec by lazy { linkCipherKey(CSQTT_CIPHER_KEY_SEED) }

    fun parse(raw: String): Result<RovsLink> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return failure("Ссылка RoVS пуста")
        if (!trimmed.startsWith(PREFIX, ignoreCase = true)) {
            return failure("Ссылка должна начинаться с rovs://")
        }
        val payload = trimmed.drop(PREFIX.length).trim()
        if (payload.isEmpty()) return failure("Пустая ссылка RoVS")

        // Открытые форматы не требуют расшифровки: v2 connect?... и легаси password@host:port.
        if (payload.startsWith("connect?", ignoreCase = true)) return parseOpenRovsLink(payload)
        if (payload.contains('@')) return parseLegacyRovsLink(payload)

        val bytes = decodeBase64Safe(payload)
            ?: return failure("Не удалось декодировать ссылку RoVS")
        val decoded = decryptLinkBytes(bytes, cipherKey)
            ?: decryptLinkBytes(bytes, legacyCipherKey)
            ?: return failure("Не удалось расшифровать ссылку RoVS")
        return parseDecodedRovsLink(decoded)
    }

    private fun parseDecodedRovsLink(decodedRaw: String): Result<RovsLink> {
        val decoded = decodedRaw.trim()
        if (decoded.isEmpty()) return failure("Расшифрованная ссылка RoVS пуста")
        val body = if (decoded.startsWith(PREFIX, ignoreCase = true)) {
            decoded.drop(PREFIX.length).trim()
        } else {
            decoded
        }
        if (body.isEmpty()) return failure("Расшифрованная ссылка RoVS пуста")
        return when {
            body.startsWith("connect?", ignoreCase = true) -> parseOpenRovsLink(body)
            body.contains('@') -> parseLegacyRovsLink(body)
            body.contains("host=") -> parseOpenRovsLink("connect?$body")
            else -> failure("Некорректный формат расшифрованной ссылки RoVS")
        }
    }

    private fun parseOpenRovsLink(body: String): Result<RovsLink> {
        if (!body.startsWith("connect?", ignoreCase = true)) {
            return failure("Некорректная ссылка RoVS: ожидается connect?...")
        }
        val uri = runCatching { URI("rovs://$body") }.getOrNull()
            ?: return failure("Некорректный формат ссылки RoVS")
        return parseRovsV2(uri)
    }

    private fun parseLegacyRovsLink(body: String): Result<RovsLink> {
        val trimmed = body.trim()
        val raw = if (trimmed.startsWith(PREFIX, ignoreCase = true)) {
            trimmed.substring(PREFIX.length)
        } else {
            trimmed
        }
        if (raw.isEmpty()) return failure("Пустая ссылка RoVS")
        val at = raw.lastIndexOf('@')
        if (at <= 0 || at >= raw.length - 1) {
            return failure("Некорректный формат легаси-ссылки RoVS")
        }
        val password = decodeQueryComponent(raw.substring(0, at))
            ?: return failure("Некорректный пароль в ссылке RoVS")
        if (password.isEmpty() || password.any(Char::isWhitespace)) {
            return failure("Некорректный пароль в ссылке RoVS")
        }
        val address = raw.substring(at + 1)
        val host: String
        val port: Int
        if (address.startsWith('[')) {
            val close = address.indexOf(']')
            if (close <= 1) return failure("Некорректный адрес сервера в ссылке RoVS")
            host = address.substring(1, close)
            if (close + 1 >= address.length || address[close + 1] != ':') {
                return failure("Некорректный порт в ссылке RoVS")
            }
            port = address.substring(close + 2).toIntOrNull()
                ?: return failure("Некорректный порт в ссылке RoVS")
        } else {
            val colon = address.lastIndexOf(':')
            if (colon <= 0) return failure("Некорректный адрес сервера в ссылке RoVS")
            host = address.substring(0, colon)
            port = address.substring(colon + 1).toIntOrNull()
                ?: return failure("Некорректный порт в ссылке RoVS")
        }
        if (!RovsConfig.isUsableHost(host)) {
            return failure("Недопустимый адрес сервера в ссылке RoVS")
        }
        if (port !in 1..65535) return failure("Недопустимый порт в ссылке RoVS")
        return Result.success(RovsLink(host = host, peerPort = port, password = password))
    }

    private fun parseRovsV2(uri: URI): Result<RovsLink> {
        if (uri.rawUserInfo != null || uri.port != -1 || uri.rawPath.orEmpty().isNotEmpty()) {
            return failure("Некорректный формат ссылки RoVS")
        }
        val rawQuery = uri.rawQuery ?: return failure("В ссылке RoVS нет параметров")
        val parameters = parseRawQuery(rawQuery)
            ?: return failure("Некорректные или повторяющиеся параметры ссылки RoVS")
        if (parameters["v"]?.let(::decodeQueryComponent) != "2") {
            return failure("Неподдерживаемая версия ссылки RoVS (нужна v=2)")
        }
        val host = parameters["host"]?.let(::decodeQueryComponent)?.takeIf { it.isNotBlank() }
            ?: return failure("В ссылке RoVS не указан адрес сервера")
        if (!RovsConfig.isUsableHost(host)) {
            return failure("Недопустимый адрес сервера в ссылке RoVS")
        }
        val port = parameters["peer"]?.let(::decodeQueryComponent)?.toIntOrNull()
            ?.takeIf { it in 1..65535 }
            ?: return failure("Недопустимый порт в ссылке RoVS")
        val password = parameters["password"]?.let(::decodeQueryComponent)?.trim().orEmpty()
        if (password.isEmpty() || password.any(Char::isWhitespace)) {
            return failure("Некорректный пароль в ссылке RoVS")
        }
        val providerRaw = parameters["provider"]?.let {
            decodeQueryComponent(it) ?: return failure("Некорректный провайдер в ссылке RoVS")
        }
        val provider = if (providerRaw == null) {
            null
        } else {
            RovsProvider.fromWire(providerRaw)
                ?: return failure("Недопустимый провайдер в ссылке RoVS")
        }
        val hashes = if (parameters.containsKey("hashes")) {
            parseLinkHashes(parameters.getValue("hashes")).also {
                if (it.isEmpty()) return failure("Некорректный список хешей VK в ссылке RoVS")
            }
        } else {
            emptyList()
        }
        val vkAccessToken = if (parameters.containsKey("token")) {
            parseLinkVkAccessToken(parameters.getValue("token"))
                ?: return failure("Некорректный VK-токен в ссылке RoVS")
        } else {
            ""
        }
        if (hashes.isNotEmpty() && vkAccessToken.isNotEmpty()) {
            return failure("Хеши и токен нельзя указывать одновременно")
        }
        val powerRaw = (parameters["power"] ?: parameters["workers"])
            ?.let(::decodeQueryComponent)
            ?.toIntOrNull()
        val power = normalizeRovsPower(powerRaw)
        val workspace = provider == RovsProvider.VK_WORKSPACE
        return Result.success(
            RovsLink(
                host = host,
                peerPort = port,
                password = password,
                hashes = if (workspace) emptyList() else hashes,
                vkAccessToken = if (workspace) "" else vkAccessToken,
                power = power,
                provider = provider,
            ),
        )
    }

    private fun parseRawQuery(rawQuery: String): Map<String, String>? {
        if (rawQuery.isEmpty()) return null
        val sanitized = rawQuery.replace("&amp;", "&")
        val result = linkedMapOf<String, String>()
        if (sanitized.contains('&') || sanitized.contains(';')) {
            for (part in sanitized.split(Regex("[&;]"))) {
                if (part.isBlank()) continue
                val separator = part.indexOf('=')
                if (separator <= 0) continue
                val key = decodeQueryComponent(part.substring(0, separator)) ?: continue
                val value = part.substring(separator + 1)
                if (key.isNotBlank()) {
                    if (result.containsKey(key)) return null
                    result[key] = value
                }
            }
            if (result.isNotEmpty() &&
                result.containsKey("v") && result.containsKey("host") && result.containsKey("peer")
            ) {
                return result
            }
        }

        val pattern = Regex(
            "(?:^|[&;]|(?<=[a-zA-Z0-9_]))(v|host|peer|password|client|hashes|token|workers|power|provider)=([^&?]*?)(?=(?:v|host|peer|password|client|hashes|token|workers|power|provider)=|$)",
            RegexOption.IGNORE_CASE,
        )
        val matches = pattern.findAll(sanitized).toList()
        if (matches.isNotEmpty()) {
            val extracted = linkedMapOf<String, String>()
            for (match in matches) {
                val key = decodeQueryComponent(match.groupValues[1].lowercase()) ?: continue
                val value = match.groupValues[2]
                if (extracted.containsKey(key)) return null
                extracted[key] = value
            }
            if (extracted.isNotEmpty() &&
                extracted.containsKey("v") && extracted.containsKey("host") && extracted.containsKey("peer")
            ) {
                return extracted
            }
        }

        return if (result.isNotEmpty()) result else null
    }

    private fun parseLinkHashes(rawHashes: String): List<String> {
        val parts = rawHashes.split('+')
        if (parts.size !in 1..RovsConfig.MAX_VK_HASHES || parts.any { it.isEmpty() }) return emptyList()
        val hashes = parts.map { encoded ->
            decodeQueryComponent(encoded)?.let(::stripVkUrlStatic).orEmpty()
        }
        if (hashes.any { it.length < 16 || it.any(Char::isWhitespace) }) return emptyList()
        return hashes.distinct().takeIf { it.size == hashes.size }.orEmpty()
    }

    private fun parseLinkVkAccessToken(rawToken: String): String? {
        val token = decodeQueryComponent(rawToken)?.trim().orEmpty()
        return token.takeIf { it.isNotEmpty() && it.length <= 4096 && it.none(Char::isWhitespace) }
    }

    private fun decodeQueryComponent(value: String): String? = runCatching {
        URLDecoder.decode(value.replace("+", "%2B"), Charsets.UTF_8.name())
    }.getOrNull()

    fun stripVkUrlStatic(input: String): String {
        var s = input.trim()
        val lower = s.lowercase()
        val prefixes = listOf(
            "https://vk.com/call/join/",
            "http://vk.com/call/join/",
            "https://m.vk.com/call/join/",
            "http://m.vk.com/call/join/",
            "m.vk.com/call/join/",
            "vk.com/call/join/",
            "https://vk.ru/call/join/",
            "http://vk.ru/call/join/",
            "https://m.vk.ru/call/join/",
            "http://m.vk.ru/call/join/",
            "m.vk.ru/call/join/",
            "vk.ru/call/join/",
        )
        for (prefix in prefixes) {
            if (lower.startsWith(prefix)) {
                s = s.substring(prefix.length)
                break
            }
        }
        val queryIndex = s.indexOf('?')
        if (queryIndex != -1) s = s.substring(0, queryIndex)
        val hashIndex = s.indexOf('#')
        if (hashIndex != -1) s = s.substring(0, hashIndex)
        return s.trimEnd('/')
    }

    private fun decodeBase64Safe(input: String): ByteArray? {
        val clean = input.replace("\n", "").replace("\r", "").replace(" ", "").trim()
        if (clean.isEmpty()) return null
        return runCatching { Base64.getUrlDecoder().decode(clean) }
            .recoverCatching { Base64.getDecoder().decode(clean) }
            .getOrNull()
    }

    private fun linkCipherKey(seed: String): SecretKeySpec {
        val digest = MessageDigest.getInstance("SHA-256")
        return SecretKeySpec(digest.digest(seed.toByteArray(Charsets.UTF_8)), "AES")
    }

    private fun decryptLinkBytes(bytes: ByteArray, key: SecretKeySpec): String? {
        if (bytes.size < 28) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val spec = GCMParameterSpec(128, bytes, 0, 12)
            cipher.init(Cipher.DECRYPT_MODE, key, spec)
            String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun normalizeRovsPower(value: Int?): Int? =
        value?.takeIf { it > 0 }?.coerceIn(10, 100)

    private fun failure(message: String): Result<RovsLink> =
        Result.failure(IllegalArgumentException(message))
}
