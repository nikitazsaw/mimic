package app.mimic.vpn.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.mimic.vpn.R
import app.mimic.vpn.core.captcha.CaptchaAddressPolicy
import app.mimic.vpn.core.captcha.CaptchaAutoScripts
import app.mimic.vpn.core.captcha.CaptchaClient
import app.mimic.vpn.core.captcha.CaptchaPrompt
import app.mimic.vpn.core.captcha.CaptchaProtocol
import app.mimic.vpn.core.captcha.CaptchaRequest
import app.mimic.vpn.core.captcha.VkTurnPayload
import app.mimic.vpn.ui.components.MimicButton
import app.mimic.vpn.ui.components.MimicButtonStyle
import app.mimic.vpn.ui.components.MimicIconButton
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * Полноэкранное окно подтверждения VK: страница капчи или звонка VK
 * открывается в WebView на своём HTTPS-адресе, результат перехватывается
 * скриптом и отправляется ядру через [onResult]. Закрытие окна — отмена.
 */
@Composable
fun CaptchaPromptOverlay(
    prompt: CaptchaPrompt,
    onResult: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val c = mimicColors()
    val context = LocalContext.current
    val latestOnResult by rememberUpdatedState(onResult)
    val latestOnCancel by rememberUpdatedState(onCancel)
    val turn = prompt.request as? CaptchaRequest.TurnCreds
    val captcha = prompt.request as? CaptchaRequest.Captcha
    var status by remember(prompt.id) { mutableStateOf<String?>(null) }
    val webRef = remember(prompt.id) { arrayOfNulls<WebView>(1) }
    val turnUrlIndex = remember(prompt.id) { intArrayOf(0) }
    val interaction = remember { MutableInteractionSource() }

    BackHandler(enabled = true) { }

    DisposableEffect(prompt.id) {
        onDispose {
            val web = webRef[0]
            webRef[0] = null
            if (web != null) {
                runCatching { web.stopLoading() }
                runCatching { web.destroy() }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .clickable(interactionSource = interaction, indication = null) { },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            if (turn != null) R.string.captcha_turn_title else R.string.captcha_title,
                        ),
                        style = MimicText.topTitle,
                        color = c.text,
                    )
                    Text(
                        text = stringResource(
                            if (turn != null) R.string.captcha_turn_instruction else R.string.captcha_instruction,
                        ),
                        style = MimicText.hint,
                        color = c.muted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                MimicIconButton(
                    icon = MimicIcons.Close,
                    contentDescription = stringResource(R.string.captcha_cancel),
                    onClick = { latestOnCancel() },
                    size = 38.dp,
                    radius = 12.dp,
                    ghost = true,
                    iconSize = 18.dp,
                )
            }
            status?.let { message ->
                Text(
                    text = message,
                    style = MimicText.bodySmall,
                    color = c.coralText,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                factory = { ctx ->
                    createCaptchaWebView(
                        context = ctx,
                        prompt = prompt,
                        webRef = webRef,
                        turnUrlIndex = turnUrlIndex,
                        onStatus = { status = it },
                    )
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                MimicButton(
                    text = stringResource(R.string.captcha_cancel),
                    onClick = { latestOnCancel() },
                    modifier = Modifier.fillMaxWidth(),
                    style = MimicButtonStyle.Soft,
                    block = true,
                )
            }
        }
    }

    LaunchedEffect(prompt.id) {
        while (true) {
            delay(400)
            val web = webRef[0] ?: continue
            val url = runCatching { web.url }.getOrNull() ?: continue
            if (!CaptchaAddressPolicy.allowed(url)) continue
            if (turn != null) {
                val serverRaw = withTimeoutOrNull(1_500) {
                    evaluateJs(web, "window.__mimicTurnServer || null")
                }
                val serverJson = decodeJsString(serverRaw)
                if (serverJson != null) {
                    val payload = VkTurnPayload.encode(turn.hash, serverJson)
                    if (payload != null) {
                        latestOnResult(payload)
                        return@LaunchedEffect
                    }
                }
                withTimeoutOrNull(1_500) { evaluateJs(web, CaptchaAutoScripts.turnJoinTry) }
                val missing = decodeJsString(
                    withTimeoutOrNull(1_500) { evaluateJs(web, CaptchaAutoScripts.page404Check) },
                )
                if (missing == "404") {
                    val candidates = CaptchaAddressPolicy.turnJoinCandidates(turn.hash)
                    if (turnUrlIndex[0] < candidates.lastIndex) {
                        turnUrlIndex[0]++
                        web.loadUrl(candidates[turnUrlIndex[0]])
                    }
                }
            } else if (captcha != null) {
                val stateRaw = withTimeoutOrNull(1_500) {
                    evaluateJs(web, CaptchaAutoScripts.captchaState)
                }
                val stateJson = decodeJsString(stateRaw) ?: continue
                val state = runCatching { JSONObject(stateJson) }.getOrNull() ?: continue
                val token = state.optString("token").takeIf { !state.isNull("token") && it.isNotEmpty() }
                if (token != null) {
                    if (token.length <= CaptchaProtocol.MAX_RESULT_LENGTH &&
                        token.none(Char::isISOControl)
                    ) {
                        latestOnResult(token)
                        return@LaunchedEffect
                    }
                }
                if (state.optString("failure") == "error") {
                    latestOnResult("error:VK captcha error")
                    return@LaunchedEffect
                }
                if (state.optBoolean("dismissed")) {
                    latestOnCancel()
                    return@LaunchedEffect
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createCaptchaWebView(
    context: Context,
    prompt: CaptchaPrompt,
    webRef: Array<WebView?>,
    turnUrlIndex: IntArray,
    onStatus: (String?) -> Unit,
): WebView {
    val turn = prompt.request as? CaptchaRequest.TurnCreds
    val captcha = prompt.request as? CaptchaRequest.Captcha
    val hook = if (turn != null) CaptchaAutoScripts.turnHook else CaptchaAutoScripts.captchaHook
    val web = WebView(context)
    webRef[0] = web
    web.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        mediaPlaybackRequiresUserGesture = false
        loadWithOverviewMode = true
        useWideViewPort = true
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        if (prompt.client == CaptchaClient.QWDTT && captcha != null) {
            userAgentString = CaptchaAutoScripts.desktopUserAgent(WebSettings.getDefaultUserAgent(context))
        }
    }
    web.webChromeClient = WebChromeClient()
    runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(web, true) }
    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
        runCatching {
            WebViewCompat.addDocumentStartJavaScript(
                web,
                hook,
                setOf(
                    "https://vk.ru",
                    "https://*.vk.ru",
                    "https://vk.com",
                    "https://*.vk.com",
                    "https://ok.ru",
                    "https://*.ok.ru",
                    "https://*.okcdn.ru",
                ),
            )
        }
    }
    web.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            !CaptchaAddressPolicy.allowed(request.url.toString())

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (url != null && CaptchaAddressPolicy.allowed(url)) {
                view.evaluateJavascript(hook, null)
            }
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (url != null && CaptchaAddressPolicy.allowed(url)) {
                view.evaluateJavascript(hook, null)
                if (turn != null) view.evaluateJavascript(CaptchaAutoScripts.turnJoinSetup, null)
                onStatus(null)
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                onStatus(context.getString(R.string.captcha_load_error, error.description?.toString().orEmpty()))
            }
        }
    }
    val startUrl = if (turn != null) {
        CaptchaAddressPolicy.turnJoinCandidates(turn.hash).getOrElse(turnUrlIndex[0]) {
            CaptchaAddressPolicy.turnJoinCandidates(turn.hash).first()
        }
    } else {
        captcha?.uri.orEmpty()
    }
    if (prompt.client == CaptchaClient.QWDTT && captcha != null) {
        loadCaptchaWithFreshCookies(web, startUrl)
    } else {
        web.loadUrl(startUrl)
    }
    return web
}

private fun loadCaptchaWithFreshCookies(web: WebView, url: String) {
    val manager = CookieManager.getInstance()
    val hosts = listOf("https://id.vk.ru", "https://id.vk.com", "https://vk.ru", "https://vk.com")
    val stale = hosts.flatMap { host ->
        manager.getCookie(host).orEmpty().split(';')
            .map { it.trim().substringBefore('=').trim() }
            .filter { it.isNotEmpty() }
            .map { host to "$it=; Max-Age=0; Path=/" }
    }
    if (stale.isEmpty()) {
        web.loadUrl(url)
        return
    }
    val pending = AtomicInteger(stale.size)
    for ((host, cookie) in stale) {
        manager.setCookie(host, cookie) {
            if (pending.decrementAndGet() == 0) {
                runCatching { manager.flush() }
                web.loadUrl(url)
            }
        }
    }
}

private suspend fun evaluateJs(web: WebView, script: String): String? =
    suspendCancellableCoroutine { continuation ->
        try {
            web.evaluateJavascript(script) { value ->
                if (continuation.isActive) continuation.resume(value)
            }
        } catch (_: Exception) {
            if (continuation.isActive) continuation.resume(null)
        } catch (_: LinkageError) {
            if (continuation.isActive) continuation.resume(null)
        }
    }

private fun decodeJsString(raw: String?): String? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty() || text == "null") return null
    return runCatching { JSONTokener(text).nextValue() as? String }.getOrNull()
}
