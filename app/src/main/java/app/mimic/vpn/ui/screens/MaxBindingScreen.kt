package app.mimic.vpn.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import app.mimic.vpn.R
import app.mimic.vpn.core.tots.TotsMaxGroup
import app.mimic.vpn.core.tots.max.MaxBinding
import app.mimic.vpn.core.tots.max.MaxBindingStore
import app.mimic.vpn.ui.components.MimicButton
import app.mimic.vpn.ui.components.MimicButtonStyle
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.components.MimicIconButton
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors
import org.json.JSONObject

/**
 * Видимый WebView для привязки группы MAX: пользователь входит в MAX и
 * открывает нужную группу. Когда адрес становится
 * `https://web.max.ru/-<цифры>` и в `localStorage.__oneme_auth` есть токен,
 * привязка сохраняется в `max-binding.json`.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MaxBindingScreen(
    currentGroupId: String?,
    store: MaxBindingStore,
    onBack: () -> Unit,
    onBound: (String) -> Unit,
    onUnbound: () -> Unit,
) {
    val c = mimicColors()
    val context = LocalContext.current
    val latestOnBound by rememberUpdatedState(onBound)
    val latestOnUnbound by rememberUpdatedState(onUnbound)
    var boundGroup by remember { mutableStateOf(currentGroupId) }
    var message by remember { mutableStateOf<String?>(null) }
    val notOnGroup = stringResource(R.string.tots_max_need_group)
    val webViewRef = remember { arrayOfNulls<WebView>(1) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef[0]?.let { view ->
                runCatching { CookieManager.getInstance().flush() }
                runCatching { view.stopLoading() }
                runCatching { view.destroy() }
            }
            webViewRef[0] = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
                .heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MimicIconButton(
                    icon = MimicIcons.Back,
                    contentDescription = stringResource(R.string.action_back),
                    onClick = onBack,
                    iconSize = 20.dp,
                )
                Column(modifier = Modifier.padding(start = 10.dp)) {
                    Text(
                        text = stringResource(R.string.tots_max_title),
                        style = MimicText.topTitle,
                        color = c.text,
                    )
                    Text(
                        text = boundGroup?.let { stringResource(R.string.tots_max_bound_status, it) }
                            ?: stringResource(R.string.tots_max_unbound_status),
                        style = MimicText.hint,
                        color = c.muted,
                    )
                }
            }
            if (boundGroup != null) {
                MimicButton(
                    text = stringResource(R.string.tots_max_unbind),
                    onClick = {
                        store.clear()
                        boundGroup = null
                        message = null
                        latestOnUnbound()
                    },
                    style = MimicButtonStyle.Soft,
                    small = true,
                )
            }
        }
        Text(
            text = message ?: stringResource(R.string.tots_max_instruction),
            style = MimicText.bodySmall,
            color = c.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    webViewRef[0] = this
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        cacheMode = WebSettings.LOAD_DEFAULT
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean = request.url.scheme != "https"

                        override fun onPageFinished(view: WebView, url: String?) {
                            inspectPage(view)
                        }

                        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                            inspectPage(view)
                        }

                        private fun inspectPage(view: WebView) {
                            view.evaluateJavascript(DETECT_SCRIPT) { raw ->
                                val group = unquoteRaw(raw) ?: return@evaluateJavascript
                                if (!TotsMaxGroup.GROUP_ID_REGEX.matches(group)) return@evaluateJavascript
                                val binding = MaxBinding(
                                    groupUrl = "https://web.max.ru/$group",
                                    groupId = group,
                                )
                                val saved = runCatching { store.save(binding) }.isSuccess
                                if (saved) {
                                    runCatching { CookieManager.getInstance().flush() }
                                    boundGroup = group
                                    message = null
                                    latestOnBound(group)
                                }
                            }
                        }
                    }
                    loadUrl("https://web.max.ru/")
                }
            },
        )
    }
}

private const val DETECT_SCRIPT = """
(() => {
  const href = location.href || '';
  const match = /^https:\/\/web\.max\.ru\/(-\d{1,19})\/?$/.exec(href);
  if (!match) return '';
  let token = '';
  try {
    const auth = JSON.parse(localStorage.getItem('__oneme_auth') || 'null');
    token = (auth && auth.token) || '';
  } catch (e) { token = ''; }
  return token ? match[1] : '';
})()
"""

private fun unquoteRaw(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed == "null") return null
    return try {
        JSONObject("{\"v\":$trimmed}").getString("v")
    } catch (_: Exception) {
        trimmed
    }
}
