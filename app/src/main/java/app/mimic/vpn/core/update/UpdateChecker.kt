package app.mimic.vpn.core.update

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateAsset(
    val name: String,
    val downloadUrl: String,
    val size: Long = 0L,
    val sha256: String? = null,
)

data class UpdateInfo(
    val version: String,
    val tagName: String,
    val title: String,
    val notes: String,
    val publishedAt: String,
    val apk: UpdateAsset,
)

class UpdateException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Проверка обновлений по последнему релизу GitHub (публичный API, без токена),
 * сравнение версий по компонентам и загрузка APK-ассета с проверкой SHA-256.
 */
object UpdateChecker {

    const val LATEST_RELEASE_URL = "https://api.github.com/repos/nikitazsaw/mimic/releases/latest"
    const val RELEASES_URL = "https://api.github.com/repos/nikitazsaw/mimic/releases?per_page=30"
    const val CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000
    private const val USER_AGENT = "Mimic-Android"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val BUFFER_SIZE = 64 * 1024

    private val versionPattern = Regex("^\\d+(\\.\\d+)*$")

    fun normalizeVersion(raw: String): String = raw.trim().removePrefix("v").removePrefix("V")

    /** Сравнивает версии по числовым компонентам: -1, 0 или 1. */
    fun compareVersions(a: String, b: String): Int {
        val left = versionParts(a)
        val right = versionParts(b)
        val count = maxOf(left.size, right.size)
        for (index in 0 until count) {
            val l = left.getOrElse(index) { 0 }
            val r = right.getOrElse(index) { 0 }
            if (l != r) return if (l > r) 1 else -1
        }
        return 0
    }

    fun isNewer(remote: String, current: String): Boolean =
        compareVersions(normalizeVersion(remote), normalizeVersion(current)) > 0

    fun parseLatestRelease(json: String): UpdateInfo {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: throw UpdateException("GitHub вернул некорректный ответ")
        val tagName = root.optString("tag_name").trim()
        if (tagName.isEmpty()) {
            val apiMessage = root.optString("message").trim()
            throw UpdateException(
                if (apiMessage.isNotEmpty()) "Релиз недоступен: $apiMessage" else "В ответе GitHub нет тега релиза",
            )
        }
        val version = normalizeVersion(tagName)
        if (!versionPattern.matches(version)) {
            throw UpdateException("Некорректный тег версии: $tagName")
        }
        val assets = root.optJSONArray("assets")
        val apk = pickApkAsset(assets)
            ?: throw UpdateException("В релизе $tagName нет APK-файла")
        return UpdateInfo(
            version = version,
            tagName = tagName,
            title = root.optString("name", "").trim().ifEmpty { tagName },
            notes = root.optString("body", "").trim(),
            publishedAt = root.optString("published_at", "").trim(),
            apk = apk,
        )
    }

    fun fetchLatest(): UpdateInfo {
        val connection = openConnection(RELEASES_URL, "application/vnd.github+json")
        try {
            val code = connection.responseCode
            when {
                code == 404 -> throw UpdateException("Опубликованных релизов пока нет")
                code == 403 || code == 429 -> throw UpdateException("GitHub временно ограничил запросы — попробуйте позже")
                code !in 200..299 -> throw UpdateException("GitHub ответил кодом $code")
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return pickLatestRelease(body)
        } catch (e: UpdateException) {
            throw e
        } catch (e: Exception) {
            throw UpdateException("Не удалось проверить обновления: ${e.message ?: "сеть недоступна"}", e)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Выбирает самый новый релиз приложения среди списка релизов GitHub.
     * Служебные релизы ядер (jorey-core, qwdtt-core-…, hev-core-…) имеют
     * неверсионные теги и пропускаются, чтобы не ломать проверку обновлений.
     */
    fun pickLatestRelease(json: String): UpdateInfo {
        val array = runCatching { org.json.JSONArray(json) }.getOrNull()
            ?: return parseLatestRelease(json)
        var best: UpdateInfo? = null
        for (index in 0 until array.length()) {
            val release = array.optJSONObject(index) ?: continue
            if (release.optBoolean("draft", false)) continue
            if (release.optBoolean("prerelease", false)) continue
            val tag = release.optString("tag_name").trim()
            if (!versionPattern.matches(normalizeVersion(tag))) continue
            val info = runCatching { parseLatestRelease(release.toString()) }.getOrNull() ?: continue
            if (best == null || compareVersions(info.version, best.version) > 0) {
                best = info
            }
        }
        return best ?: throw UpdateException("В релизах GitHub пока нет версий приложения")
    }

    fun downloadApk(
        asset: UpdateAsset,
        target: File,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): File {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val temp = File(target.parentFile, "${target.name}.part")
        val connection = openConnection(asset.downloadUrl, "application/octet-stream")
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw UpdateException("Не удалось скачать обновление (код $code)")
            }
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: asset.size
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                }
            }
            val expected = asset.sha256?.trim()?.lowercase()
            if (!expected.isNullOrEmpty()) {
                val actual = digest.digest().joinToString("") { byte -> "%02x".format(byte) }
                if (actual != expected) {
                    temp.delete()
                    throw UpdateException("Контрольная сумма обновления не совпала")
                }
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            return target
        } catch (e: UpdateException) {
            temp.delete()
            throw e
        } catch (e: Exception) {
            temp.delete()
            throw UpdateException("Не удалось скачать обновление: ${e.message ?: "сеть недоступна"}", e)
        } finally {
            connection.disconnect()
        }
    }

    private fun pickApkAsset(assets: org.json.JSONArray?): UpdateAsset? {
        if (assets == null) return null
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val name = asset.optString("name").trim()
            val url = asset.optString("browser_download_url").trim()
            if (!name.endsWith(".apk", ignoreCase = true) || url.isEmpty()) continue
            val digest = asset.optString("digest").trim()
            val sha256 = if (digest.startsWith("sha256:", ignoreCase = true)) {
                digest.substringAfter(':').trim().takeIf { it.isNotEmpty() }
            } else {
                null
            }
            return UpdateAsset(
                name = name,
                downloadUrl = url,
                size = asset.optLong("size", 0L).coerceAtLeast(0L),
                sha256 = sha256,
            )
        }
        return null
    }

    private fun versionParts(raw: String): List<Int> {
        val normalized = normalizeVersion(raw)
        if (normalized.isEmpty()) return emptyList()
        return normalized.split('.').map { part ->
            val digits = part.takeWhile { it.isDigit() }
            digits.toIntOrNull() ?: 0
        }
    }

    private fun openConnection(url: String, accept: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
}
