package app.mimic.vpn.core.tots.wb

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.log.LogRepository
import org.json.JSONObject

/**
 * Вход в ВБ Чат в WebView Mimic: открывает `https://chat.wb.ru`, внедряет
 * `assets/tots/wb_session.js`, поддерживает всплывающие окна ВБ ID и
 * забирает готовую сессию из `window.__mimicWbChat.session()`, сохраняя её
 * в `filesDir/tots/wb-session.json`.
 *
 * Токен не логируется и не показывается в UI.
 */
@SuppressLint("SetJavaScriptEnabled")
class WbChatLoginController(
    private val context: Context,
    private val store: WbSessionStore,
    private val logs: LogRepository,
) {
    interface Listener {
        fun onSessionSaved(session: WbSession)
        fun onError(message: String)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var popup: WebView? = null
    private var listener: Listener? = null
    private var script: String? = null
    private var pollTask: Runnable? = null
    private var delivered = false

    /**
     * Создаёт WebView входа для [host] и начинает загрузку chat.wb.ru.
     * [host] — контейнер, куда добавляется WebView (и всплывающие окна).
     */
    fun attach(host: ViewGroup, listener: Listener) {
        release()
        this.listener = listener
        delivered = false
        script = runCatching {
            context.assets.open("tots/wb_session.js").bufferedReader().use { it.readText() }
        }.getOrNull()
        val browser = WebView(host.context)
        configure(browser)
        browser.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                return request.url.scheme != "https"
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                val inject = script
                if (inject != null && !supportsDocumentStart()) {
                    view.evaluateJavascript(inject, null)
                }
            }
        }
        browser.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message,
            ): Boolean {
                val child = WebView(view.context)
                configure(child)
                child.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        return request.url.scheme != "https"
                    }

                    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                        val inject = script
                        if (inject != null && !supportsDocumentStart()) view.evaluateJavascript(inject, null)
                    }
                }
                child.webChromeClient = WebChromeClient()
                popup = child
                host.addView(child)
                val transport = resultMsg.obj as? WebView.WebViewTransport
                transport?.webView = child
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView) {
                if (window === popup) popup = null
                runCatching { (window.parent as? ViewGroup)?.removeView(window) }
                runCatching { window.destroy() }
            }
        }
        if (supportsDocumentStart()) {
            val inject = script
            if (inject != null) {
                runCatching {
                    WebViewCompat.addDocumentStartJavaScript(browser, inject, setOf(WB_ORIGIN))
                }.onFailure { logs.log(TAG, "Не удалось подключить скрипт сессии ВБ Чата: ${it.message}", LogLevel.WARN) }
            }
        }
        webView = browser
        host.addView(browser, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        browser.loadUrl(WB_ORIGIN + "/")
        schedulePoll()
    }

    /** Останавливает опрос и уничтожает WebView. Сохранённая сессия остаётся. */
    fun release() {
        pollTask?.let { handler.removeCallbacks(it) }
        pollTask = null
        listener = null
        listOfNotNull(webView, popup).forEach { view ->
            runCatching { (view.parent as? ViewGroup)?.removeView(view) }
            runCatching { view.stopLoading() }
            runCatching { view.destroy() }
        }
        webView = null
        popup = null
    }

    private fun configure(browser: WebView) {
        browser.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
    }

    private fun supportsDocumentStart(): Boolean = runCatching {
        WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
    }.getOrDefault(false)

    private fun schedulePoll() {
        val task = object : Runnable {
            override fun run() {
                pollOnce()
                if (webView != null) handler.postDelayed(this, POLL_MS)
            }
        }
        pollTask = task
        handler.postDelayed(task, POLL_MS)
    }

    private fun pollOnce() {
        if (delivered) return
        val browser = popup?.takeIf { it.url?.startsWith(WB_ORIGIN) == true } ?: webView ?: return
        browser.evaluateJavascript(
            "window.__mimicWbChat ? window.__mimicWbChat.session() : ''",
        ) { raw ->
            if (delivered) return@evaluateJavascript
            val sessionJson = unquote(raw) ?: return@evaluateJavascript
            if (sessionJson.isBlank()) return@evaluateJavascript
            val session = runCatching { WbSession.parse(sessionJson) }.getOrNull() ?: return@evaluateJavascript
            runCatching { store.save(session) }.onSuccess {
                delivered = true
                logs.log(TAG, "Сессия ВБ Чата сохранена (аккаунт ${session.userId})", LogLevel.INFO)
                listener?.onSessionSaved(session)
            }.onFailure {
                listener?.onError("Не удалось сохранить сессию ВБ Чата: ${it.message}")
            }
        }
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

    companion object {
        const val WB_ORIGIN = "https://chat.wb.ru"
        private const val POLL_MS = 3_000L
        private const val TAG = "WB Chat"
    }
}
