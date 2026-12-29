package app.mimic.vpn.core.tots.max

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.log.LogRepository
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Скрытый WebView, который держит открытой страницу MAX и публикует
 * TURN-назначение в `max-turn.json` для ядра ToTS.
 *
 * MAX разрешает один сокет приложения на аккаунт, поэтому ядро не открывает
 * своё соединение: страница MAX остаётся живой в невидимом WebView 1×1.
 * Шим (`assets/tots/max_shim.js`) подменяет `WebSocket` до старта бандла MAX
 * и даёт запросить токен звонка и параметры ICE; скрипт `max_turn.js`
 * превращает их в TURN-назначение. Назначение обновляется до истечения
 * `expires_at`.
 */
@SuppressLint("SetJavaScriptEnabled")
class MaxTurnBridge(
    private val context: Context,
    private val store: MaxTurnFileStore,
    private val logs: LogRepository,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var host: ViewGroup? = null
    private var webView: WebView? = null
    private var running = false
    private var groupId: String? = null
    private var lastReason: String? = null
    private var attemptStartedAt = 0L

    private val tag = "MAX"

    /** Окно, в которое добавляется невидимый WebView (корень Activity). */
    fun attachHost(view: ViewGroup) {
        handler.post {
            host = view
            if (running && webView == null) {
                val group = groupId
                if (group != null) startInternal(group)
            }
        }
    }

    /** Activity уничтожается: WebView больше не может жить. */
    fun detachHost() {
        handler.post {
            host = null
            stopInternal()
        }
    }

    fun start(group: String) {
        handler.post { startInternal(group) }
    }

    fun stop() {
        handler.post { stopInternal() }
    }

    /**
     * Блокирующее ожидание свежего `max-turn.json` для группы (вызывать из
     * фонового потока). Возвращает пустой список по таймауту.
     */
    fun awaitFresh(group: String, timeoutMs: Long): List<MaxTurnAssignment> {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val fresh = store.readFresh(group)
            if (fresh.isNotEmpty()) return fresh
            try {
                Thread.sleep(POLL_INTERVAL_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
        return store.readFresh(group)
    }

    private fun ensureHosted(): Boolean {
        val currentHost = host
        if (currentHost == null) {
            noteOnce("no-host", "MAX-мост: окно приложения недоступно, откройте Mimic для получения TURN")
            return false
        }
        return true
    }

    private fun startInternal(group: String) {
        if (running && groupId == group && webView != null) return
        stopInternal()
        if (!ensureHosted()) return
        val browser = try {
            WebView(context)
        } catch (error: RuntimeException) {
            noteOnce("webview:${error.javaClass.simpleName}", "MAX-мост: не удалось создать WebView: ${error.message}")
            return
        }
        browser.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        browser.layoutParams = ViewGroup.LayoutParams(1, 1)
        browser.alpha = 0f
        browser.isFocusable = false
        browser.isFocusableInTouchMode = false

        val shim = runCatching { assetText("tots/max_shim.js") }.getOrNull()
        if (shim == null) {
            noteOnce("shim-asset", "MAX-мост: не найден assets/tots/max_shim.js")
            runCatching { browser.destroy() }
            return
        }

        var injectedAtStart = false
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            injectedAtStart = runCatching {
                WebViewCompat.addDocumentStartJavaScript(browser, shim, setOf(MAX_ORIGIN))
                true
            }.getOrElse { error ->
                noteOnce("document-start", "MAX-мост: DOCUMENT_START_SCRIPT недоступен: ${error.message}")
                false
            }
        }
        if (!injectedAtStart) {
            browser.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse? {
                    if (!request.isForMainFrame || request.url.scheme != "https" ||
                        request.url.host != "web.max.ru"
                    ) {
                        return null
                    }
                    return fetchWithShim(request.url.toString(), shim)
                }
            }
        }

        running = true
        groupId = group
        lastReason = null
        webView = browser
        host?.addView(browser)
        logs.log(tag, "Открываю страницу MAX для группы $group", LogLevel.INFO)
        browser.loadUrl("$MAX_ORIGIN/$group")
        schedulePoll(POLL_INTERVAL_MS)
    }

    private fun stopInternal() {
        running = false
        handler.removeCallbacksAndMessages(null)
        val browser = webView
        webView = null
        if (browser != null) {
            runCatching { (browser.parent as? ViewGroup)?.removeView(browser) }
            runCatching { browser.stopLoading() }
            runCatching { browser.destroy() }
        }
        groupId = null
        attemptStartedAt = 0L
    }

    private fun schedulePoll(delayMs: Long) {
        if (!running) return
        handler.postDelayed({ poll() }, delayMs)
    }

    private fun poll() {
        if (!running) return
        val browser = webView ?: return
        evaluate(browser, "location.href") page@{ raw ->
            if (!running || webView !== browser) return@page
            val current = unquote(raw).orEmpty().trimEnd('/')
            val expected = "$MAX_ORIGIN/${groupId.orEmpty()}"
            if (!current.startsWith(expected)) {
                noteOnce(
                    "url:$current",
                    "MAX: страница не на группе ($current) — вероятно, нужен повторный вход в MAX",
                )
                schedulePoll(POLL_INTERVAL_MS)
                return@page
            }
            checkShim(browser)
        }
    }

    private fun checkShim(browser: WebView) {
        evaluate(
            browser,
            "JSON.stringify({shim:!!window.__mimicMax,ready:!!(window.__mimicMax&&window.__mimicMax.ready())})",
        ) raw@{ raw ->
            if (!running || webView !== browser) return@raw
            val facts = unquote(raw).orEmpty()
            if (!facts.contains("\"shim\":true")) {
                noteOnce("no-shim", "MAX: шим не выполнился на странице — TURN получить нельзя")
                schedulePoll(POLL_INTERVAL_MS)
                return@raw
            }
            if (!facts.contains("\"ready\":true")) {
                noteOnce("socket-wait", "MAX: ждём открытия сокета страницы")
                schedulePoll(1000)
                return@raw
            }
            attemptStartedAt = System.currentTimeMillis()
            requestTurn(browser)
        }
    }

    private fun requestTurn(browser: WebView) {
        val group = groupId ?: return
        val turnSource = runCatching {
            assetText("tots/max_turn.js").replace("__GROUP__", JSONObject.quote(group))
        }.getOrNull()
        if (turnSource == null) {
            noteOnce("turn-asset", "MAX: не найден assets/tots/max_turn.js")
            schedulePoll(REFRESH_RETRY_MS)
            return
        }
        val script = """
            (() => {
              if (!window.__mimicTurnAttempt) {
                const attempt = { done: false, result: null };
                window.__mimicTurnAttempt = attempt;
                Promise.resolve($turnSource)
                  .then(r => { attempt.result = JSON.stringify(r); })
                  .catch(() => { attempt.result = JSON.stringify({ ok: false, stage: 'script' }); })
                  .finally(() => { attempt.done = true; });
              }
              const attempt = window.__mimicTurnAttempt;
              if (!attempt.done) return null;
              delete window.__mimicTurnAttempt;
              return attempt.result;
            })()
        """.trimIndent()
        evaluate(browser, script) result@{ raw ->
            if (!running || webView !== browser) return@result
            val value = unquote(raw)
            if (value == null) {
                if (System.currentTimeMillis() - attemptStartedAt < TURN_SCRIPT_TIMEOUT_MS) {
                    handler.postDelayed({ if (running) requestTurn(browser) }, ATTEMPT_POLL_MS)
                } else {
                    runCatching {
                        evaluate(browser, "delete window.__mimicTurnAttempt") { }
                    }
                    noteOnce("turn-timeout", "MAX: не дождались TURN-назначения")
                    schedulePoll(REFRESH_RETRY_MS)
                }
                return@result
            }
            if (handleTurnResult(value)) {
                scheduleRefresh()
            } else {
                schedulePoll(REFRESH_RETRY_MS)
            }
        }
    }

    private fun handleTurnResult(raw: String): Boolean {
        val result = runCatching { JSONObject(raw) }.getOrNull() ?: return false
        if (!result.optBoolean("ok")) {
            val stage = result.optString("stage").takeIf { it.isNotEmpty() } ?: "unknown"
            noteOnce("turn:$stage", "MAX не выдал TURN на этапе $stage")
            return false
        }
        val group = groupId ?: return false
        val entries = result.optJSONArray("assignments") ?: return false
        val now = System.currentTimeMillis() / 1000L
        val merged = LinkedHashMap<String, MaxTurnAssignment>()
        for (index in 0 until entries.length()) {
            val entry = entries.optJSONObject(index) ?: continue
            val username = entry.optString("username").trim()
            val password = entry.optString("password")
            val stamp = username.substringBefore(':').toLongOrNull() ?: 0L
            if (username.isEmpty() || password.isEmpty() || stamp <= now + MaxTurnFileCodec.MIN_TTL_SECONDS) {
                continue
            }
            val urls = stringList(entry, "urls").filter(MaxTurnFileCodec::isUdpTurnUrl).distinct()
            if (urls.isEmpty()) continue
            val stun = stringList(entry, "stun").filter(MaxTurnFileCodec::isStunUrl).distinct()
            val conversationId = entry.optString("conversation_id").takeIf { it.isNotEmpty() }
            val key = "$username\u0000$password"
            val existing = merged[key]
            if (existing == null) {
                merged[key] = MaxTurnAssignment(
                    conversationId = conversationId,
                    username = username,
                    password = password,
                    urls = urls,
                    stun = stun,
                    expiresAt = stamp,
                )
            } else {
                merged[key] = existing.copy(
                    urls = (existing.urls + urls).distinct(),
                    stun = (existing.stun + stun).distinct(),
                )
            }
        }
        if (merged.isEmpty()) {
            noteOnce("turn:empty", "MAX вернул пустое TURN-назначение")
            return false
        }
        return try {
            store.write(group, merged.values.toList())
            lastReason = null
            val minExpiry = merged.values.minOf { it.expiresAt }
            logs.log(
                tag,
                "TURN MAX получен: наборов ${merged.size}, действует до ${formatStamp(minExpiry)}",
                LogLevel.INFO,
            )
            true
        } catch (error: Exception) {
            noteOnce("store:${error.javaClass.simpleName}", "MAX: не удалось сохранить max-turn.json: ${error.message}")
            false
        }
    }

    private fun scheduleRefresh() {
        if (!running) return
        val group = groupId ?: return
        val fresh = store.readFresh(group)
        if (fresh.isEmpty()) {
            schedulePoll(REFRESH_RETRY_MS)
            return
        }
        val minExpirySec = fresh.minOf { it.expiresAt }
        val nowMs = System.currentTimeMillis()
        val refreshAtMs = (minExpirySec - REFRESH_MARGIN_SECONDS) * 1000L
        val delay = (refreshAtMs - nowMs).coerceAtLeast(MIN_REFRESH_DELAY_MS)
        schedulePoll(delay)
    }

    private fun evaluate(browser: WebView, script: String, callback: (String?) -> Unit) {
        try {
            browser.evaluateJavascript(script, callback)
        } catch (error: Exception) {
            noteOnce("eval:${error.javaClass.simpleName}", "MAX-мост: WebView не выполнил скрипт: ${error.message}")
            stopInternal()
        } catch (error: LinkageError) {
            noteOnce("eval-linkage", "MAX-мост: WebView недоступен: ${error.message}")
            stopInternal()
        }
    }

    private fun fetchWithShim(url: String, shim: String): WebResourceResponse? = try {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.instanceFollowRedirects = true
        CookieManager.getInstance().getCookie(url)?.let { connection.setRequestProperty("Cookie", it) }
        connection.setRequestProperty("Accept", "text/html")
        val html = connection.inputStream.bufferedReader().use { it.readText() }
        connection.disconnect()
        val injected = injectIntoHead(html, shim)
        if (injected == null) {
            noteOnce("no-head", "MAX: в HTML не нашлось места для шима — TURN получить нельзя")
        }
        WebResourceResponse(
            "text/html",
            "utf-8",
            200,
            "OK",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream((injected ?: html).toByteArray()),
        )
    } catch (error: Exception) {
        noteOnce("fetch:${error.javaClass.simpleName}", "MAX: не удалось прочитать страницу: ${error.message}")
        null
    }

    private fun injectIntoHead(html: String, shim: String): String? {
        val script = "<script>$shim</script>"
        val head = Regex("<head(\\s[^>]*)?>", RegexOption.IGNORE_CASE).find(html)
        if (head != null) {
            return html.substring(0, head.range.last + 1) + script + html.substring(head.range.last + 1)
        }
        val htmlTag = Regex("<html(\\s[^>]*)?>", RegexOption.IGNORE_CASE).find(html)
        if (htmlTag != null) {
            return html.substring(0, htmlTag.range.last + 1) + script + html.substring(htmlTag.range.last + 1)
        }
        return null
    }

    private fun noteOnce(reason: String, message: String) {
        if (lastReason == reason) return
        lastReason = reason
        logs.log(tag, message, LogLevel.WARN)
    }

    private fun assetText(path: String): String =
        context.assets.open(path).bufferedReader().use { it.readText() }

    private fun stringList(entry: JSONObject, key: String): List<String> {
        val array = entry.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<String>(array.length())
        for (index in 0 until array.length()) {
            val value = array.optString(index).trim()
            if (value.isNotEmpty()) out.add(value)
        }
        return out
    }

    private fun unquote(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == "null") return null
        return try {
            JSONObject("{\"v\":$trimmed}").getString("v")
        } catch (_: Exception) {
            trimmed
        }
    }

    private fun formatStamp(unixSeconds: Long): String {
        val format = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)
        return format.format(java.util.Date(unixSeconds * 1000L))
    }

    companion object {
        private const val MAX_ORIGIN = "https://web.max.ru"
        private const val POLL_INTERVAL_MS = 2_000L
        private const val ATTEMPT_POLL_MS = 500L
        private const val TURN_SCRIPT_TIMEOUT_MS = 30_000L
        private const val REFRESH_RETRY_MS = 10_000L
        private const val REFRESH_MARGIN_SECONDS = 120L
        private const val MIN_REFRESH_DELAY_MS = 30_000L
        const val AWAIT_TIMEOUT_MS = 45_000L
    }
}
