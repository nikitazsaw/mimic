package app.mimic.vpn.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.mimic.vpn.R
import app.mimic.vpn.core.model.ConnectionState
import app.mimic.vpn.ui.MimicUiState
import app.mimic.vpn.ui.components.ConnectOrb
import app.mimic.vpn.ui.components.Eyebrow
import app.mimic.vpn.ui.components.InfoNote
import app.mimic.vpn.ui.components.MarkChip
import app.mimic.vpn.ui.components.MimicButton
import app.mimic.vpn.ui.components.MimicButtonStyle
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.components.MimicIconButton
import app.mimic.vpn.ui.components.MiniCard
import app.mimic.vpn.ui.components.StatColumn
import app.mimic.vpn.ui.components.boldBody
import app.mimic.vpn.ui.components.rememberProfileDetails
import app.mimic.vpn.ui.components.rememberReducedMotion
import app.mimic.vpn.ui.components.softShadow
import app.mimic.vpn.ui.model.HomeState
import app.mimic.vpn.ui.model.tintColor
import app.mimic.vpn.ui.model.ui
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors
import app.mimic.vpn.ui.util.formatBytes
import app.mimic.vpn.ui.util.formatDuration
import app.mimic.vpn.ui.util.formatSpeed
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    uiState: MimicUiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onConsentDenied: () -> Unit,
    onOpenProtocolPicker: () -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenLogs: () -> Unit,
    onAddProfile: () -> Unit,
) {
    val c = mimicColors()
    val context = LocalContext.current
    val vpnConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) onConnect() else onConsentDenied()
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        val consent = VpnService.prepare(context)
        if (consent != null) vpnConsentLauncher.launch(consent) else onConnect()
    }

    fun requestConnection() {
        val needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsNotificationPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val consent = VpnService.prepare(context)
            if (consent != null) vpnConsentLauncher.launch(consent) else onConnect()
        }
    }

    val state = uiState.homeState
    val profile = uiState.activeProfile
    val protocol = uiState.displayProtocol
    val haptic = LocalHapticFeedback.current
    var lastConnection by remember { mutableStateOf(uiState.connectionState) }
    LaunchedEffect(uiState.connectionState) {
        if (uiState.connectionState != lastConnection) {
            lastConnection = uiState.connectionState
            if (uiState.settings.haptics) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(bottom = 14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MarkChip(size = 32.dp)
            Spacer(Modifier.width(9.dp))
            Text(
                text = stringResource(R.string.home_brand),
                style = MimicText.wordmark,
                color = c.text,
            )
            Spacer(Modifier.weight(1f))
            if (state == HomeState.CONNECTED || state == HomeState.CONNECTING) {
                VpnChip(connecting = state == HomeState.CONNECTING)
                Spacer(Modifier.width(8.dp))
            }
            MimicIconButton(
                icon = MimicIcons.Logs,
                contentDescription = stringResource(R.string.home_open_logs),
                onClick = onOpenLogs,
                iconSize = 20.dp,
            )
        }

        HeroCard(
            uiState = uiState,
            onOrbClick = {
                when (state) {
                    HomeState.IDLE, HomeState.ERROR -> requestConnection()
                    HomeState.CONNECTING, HomeState.CONNECTED -> onDisconnect()
                    HomeState.EMPTY -> Unit
                }
            },
            onAddProfile = onAddProfile,
            onRetry = { requestConnection() },
            onChangeProtocol = onOpenProtocolPicker,
        )

        if (state == HomeState.EMPTY) {
            val lead = stringResource(R.string.home_empty_note_title)
            val body = stringResource(R.string.home_empty_note_body)
            InfoNote(
                text = boldBody(lead, body, c.text, c.muted),
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
                dashed = true,
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val info = protocol.ui()
                MiniCard(
                    eyebrow = stringResource(R.string.home_mini_protocol),
                    onClick = onOpenProtocolPicker,
                    modifier = Modifier.weight(1f),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(info.tintColor(c)),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(info.labelRes),
                            style = MimicText.cardValue,
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(info.tagRes),
                        style = MimicText.miniSub,
                        color = c.faint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (profile != null) {
                    val details = rememberProfileDetails(profile)
                    MiniCard(
                        eyebrow = stringResource(R.string.home_mini_profile),
                        onClick = onOpenProfiles,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = profile.name,
                            style = MimicText.miniValueText,
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = details.hostLine,
                            style = MimicText.miniSub,
                            color = c.faint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            StatsCard(
                uiState = uiState,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(c.lime.copy(alpha = 0.85f)),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = stringResource(R.string.home_footer),
                    style = MimicText.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                    color = c.faint,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun VpnChip(connecting: Boolean) {
    val c = mimicColors()
    val background = if (connecting) c.amberSoft else c.limeSoft
    val foreground = if (connecting) c.amberText else c.limeText
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = MimicIcons.Key,
            contentDescription = null,
            tint = foreground,
            modifier = Modifier.size(9.dp),
        )
        Text(
            text = stringResource(
                if (connecting) R.string.home_vpn_chip_connecting else R.string.home_vpn_chip,
            ),
            style = MimicText.tagChip.copy(fontSize = 8.5.sp, letterSpacing = 0.04.em),
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
private fun HeroCard(
    uiState: MimicUiState,
    onOrbClick: () -> Unit,
    onAddProfile: () -> Unit,
    onRetry: () -> Unit,
    onChangeProtocol: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = mimicColors()
    val state = uiState.homeState
    val profile = uiState.activeProfile
    val protocol = uiState.displayProtocol
    val isError = state == HomeState.ERROR
    val shape = RoundedCornerShape(32.dp)

    var connectStep by remember { mutableIntStateOf(0) }
    LaunchedEffect(state) {
        if (state == HomeState.CONNECTING) {
            connectStep = 0
            delay(950L)
            connectStep = 1
        } else {
            connectStep = 0
        }
    }

    val title = when (state) {
        HomeState.EMPTY -> stringResource(R.string.home_state_empty_title)
        HomeState.IDLE -> stringResource(R.string.home_state_idle_title)
        HomeState.CONNECTING -> stringResource(R.string.home_state_connecting_title)
        HomeState.CONNECTED -> stringResource(R.string.home_state_connected_title)
        HomeState.ERROR -> stringResource(R.string.home_state_error_title)
    }
    val subtitle = when (state) {
        HomeState.EMPTY -> stringResource(R.string.home_state_empty_sub)
        HomeState.IDLE -> stringResource(R.string.home_state_idle_sub)
        HomeState.CONNECTING -> stringResource(
            if (connectStep == 0) R.string.home_connecting_step_keys else R.string.home_connecting_step_check,
        )
        HomeState.CONNECTED -> stringResource(protocol.ui().maskRes)
        HomeState.ERROR -> uiState.errorMessage ?: stringResource(R.string.home_error_default)
    }

    Column(
        modifier = modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .softShadow(c, shape, 16.dp)
            .clip(shape)
            .drawBehind {
                drawRect(
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0f to c.heroA,
                            0.78f to c.heroB,
                            1f to c.heroB,
                        ),
                        start = Offset(size.width * 0.68f, 0f),
                        end = Offset(size.width * 0.32f, size.height),
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            (if (isError) c.coral else c.lime).copy(alpha = 0.17f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 1.06f, size.height * -0.08f),
                        radius = 250.dp.toPx(),
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            c.heroAqua.copy(alpha = if (isError) 0.09f else 0.13f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * -0.10f, size.height * 1.10f),
                        radius = 220.dp.toPx(),
                    ),
                )
            }
            .border(1.dp, c.line, shape)
            .heightIn(min = if (state == HomeState.EMPTY) 0.dp else 392.dp)
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Eyebrow(stringResource(R.string.home_status_eyebrow))
            if (profile != null) {
                val info = protocol.ui()
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(c.surface2)
                        .border(1.dp, c.line, RoundedCornerShape(999.dp))
                        .padding(start = 7.dp, end = 9.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(info.tintColor(c)),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(info.labelRes),
                        style = MimicText.protoPill,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 140.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ConnectOrb(state = state, onClick = onOrbClick)
            Spacer(Modifier.height(4.dp))
            Text(
                text = title,
                style = if (isError) MimicText.heroTitleError else MimicText.heroTitle,
                color = when (state) {
                    HomeState.CONNECTED -> c.limeText
                    HomeState.ERROR -> c.coralText
                    else -> c.text
                },
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MimicText.bodyMedium,
                color = c.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .widthIn(max = 272.dp)
                    .heightIn(min = 19.dp),
            )
        }

        when (state) {
            HomeState.EMPTY -> Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MimicButton(
                    text = stringResource(R.string.home_add_profile),
                    onClick = onAddProfile,
                    style = MimicButtonStyle.Lime,
                    small = true,
                    leadingIcon = MimicIcons.Plus,
                )
            }
            HomeState.CONNECTED -> Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val elapsed = rememberElapsedSeconds(uiState.connectedAt, active = true)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PulsingDot()
                    Text(
                        text = formatDuration(elapsed),
                        style = MimicText.timer,
                        color = c.text,
                    )
                }
            }
            HomeState.ERROR -> Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                MimicButton(
                    text = stringResource(R.string.action_retry),
                    onClick = onRetry,
                    style = MimicButtonStyle.Lime,
                    small = true,
                    leadingIcon = MimicIcons.Refresh,
                )
                MimicButton(
                    text = stringResource(R.string.home_switch_protocol),
                    onClick = onChangeProtocol,
                    style = MimicButtonStyle.Soft,
                    small = true,
                )
            }
            else -> Spacer(Modifier.height(0.dp))
        }
    }
}

@Composable
private fun rememberElapsedSeconds(connectedAt: Long?, active: Boolean): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(connectedAt, active) {
        if (active && connectedAt != null) {
            now = System.currentTimeMillis()
            while (true) {
                delay(1_000L)
                now = System.currentTimeMillis()
            }
        }
    }
    if (!active || connectedAt == null) return 0L
    return ((now - connectedAt) / 1_000L).coerceAtLeast(0L)
}

@Composable
private fun PulsingDot() {
    val c = mimicColors()
    val reduceMotion = rememberReducedMotion()
    val transition = rememberInfiniteTransition(label = "liveDot")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "liveDotPulse",
    )
    val progress = if (reduceMotion) 1f else t
    Canvas(Modifier.size(18.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        if (progress < 1f) {
            drawCircle(
                color = c.lime.copy(alpha = 0.45f * (1f - progress)),
                radius = (3.5f + 6f * progress).dp.toPx(),
                center = center,
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
        drawCircle(
            color = c.lime,
            radius = 3.5.dp.toPx(),
            center = center,
        )
    }
}

@Composable
private fun StatsCard(
    uiState: MimicUiState,
    modifier: Modifier = Modifier,
) {
    val c = mimicColors()
    val connected = uiState.homeState == HomeState.CONNECTED
    val stats = uiState.stats
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .softShadow(c, shape, 12.dp)
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape),
    ) {
        if (connected) {
            StatColumn(
                label = stringResource(R.string.home_stats_received),
                value = formatBytes(stats.rx),
                sub = "↓ " + formatSpeed(stats.rxSpeed),
                modifier = Modifier.weight(1f),
                mintSub = true,
            )
            StatColumn(
                label = stringResource(R.string.home_stats_sent),
                value = formatBytes(stats.tx),
                sub = "↑ " + formatSpeed(stats.txSpeed),
                modifier = Modifier.weight(1f),
                divider = true,
            )
            StatColumn(
                label = stringResource(R.string.home_stats_latency),
                value = stats.pingMs?.let { "$it мс" } ?: "—",
                sub = if (stats.pingMs != null) {
                    stringResource(R.string.home_stats_until_server)
                } else {
                    stringResource(R.string.home_stats_no_data)
                },
                modifier = Modifier.weight(1f),
                dim = stats.pingMs == null,
                divider = true,
            )
        } else {
            StatColumn(
                label = stringResource(R.string.home_stats_received),
                value = "0 Б",
                sub = "—",
                modifier = Modifier.weight(1f),
                dim = true,
            )
            StatColumn(
                label = stringResource(R.string.home_stats_sent),
                value = "0 Б",
                sub = "—",
                modifier = Modifier.weight(1f),
                dim = true,
                divider = true,
            )
            StatColumn(
                label = stringResource(R.string.home_stats_latency),
                value = "—",
                sub = stringResource(R.string.home_stats_no_data),
                modifier = Modifier.weight(1f),
                dim = true,
                divider = true,
            )
        }
    }
}
