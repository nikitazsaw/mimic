package app.mimic.vpn.ui.screens

import android.widget.FrameLayout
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.mimic.vpn.MimicApplication
import app.mimic.vpn.R
import app.mimic.vpn.core.tots.wb.WbChatLoginController
import app.mimic.vpn.core.tots.wb.WbSession
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.components.MimicIconButton
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors

/**
 * Экран входа в ВБ Чат: WebView на `https://chat.wb.ru` с внедрённым
 * сборщиком сессии. Сохранённая сессия используется ядром ToTS.
 */
@Composable
fun WbChatLoginScreen(
    expectedUserId: String?,
    onBack: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val c = mimicColors()
    val context = LocalContext.current
    val app = context.applicationContext as MimicApplication
    val controller = remember {
        WbChatLoginController(app, app.container.totsWbSessions, app.container.logs)
    }
    val latestOnSaved by rememberUpdatedState(onSaved)
    var status by remember { mutableStateOf<String?>(null) }
    val savedText = stringResource(R.string.tots_wb_status_saved)

    DisposableEffect(Unit) {
        onDispose { controller.release() }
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
        ) {
            MimicIconButton(
                icon = MimicIcons.Back,
                contentDescription = stringResource(R.string.action_back),
                onClick = onBack,
                iconSize = 20.dp,
            )
            Column(modifier = Modifier.padding(start = 10.dp)) {
                Text(
                    text = stringResource(R.string.tots_wb_title),
                    style = MimicText.topTitle,
                    color = c.text,
                )
                Text(
                    text = status ?: stringResource(
                        R.string.tots_wb_subtitle,
                        expectedUserId ?: "—",
                    ),
                    style = MimicText.hint,
                    color = c.muted,
                )
            }
        }
        Text(
            text = stringResource(R.string.tots_wb_instruction),
            style = MimicText.bodySmall,
            color = c.muted,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            factory = { ctx ->
                FrameLayout(ctx).also { host ->
                    controller.attach(
                        host,
                        object : WbChatLoginController.Listener {
                            override fun onSessionSaved(session: WbSession) {
                                status = savedText.format(session.userId)
                                latestOnSaved(session.userId)
                            }

                            override fun onError(message: String) {
                                status = message
                            }
                        },
                    )
                }
            },
        )
    }
}
