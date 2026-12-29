package app.mimic.vpn.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mimic.vpn.R
import app.mimic.vpn.core.log.LogEntry
import app.mimic.vpn.core.log.LogLevel
import app.mimic.vpn.core.model.ConnectionState
import app.mimic.vpn.ui.LogFilter
import app.mimic.vpn.ui.MimicUiState
import app.mimic.vpn.ui.components.Eyebrow
import app.mimic.vpn.ui.components.MimicButton
import app.mimic.vpn.ui.components.MimicButtonStyle
import app.mimic.vpn.ui.components.MimicFilterChip
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.components.MimicIconButton
import app.mimic.vpn.ui.components.dashedBorder
import app.mimic.vpn.ui.components.rememberProfileDetails
import app.mimic.vpn.ui.components.rememberReducedMotion
import app.mimic.vpn.ui.components.softShadow
import app.mimic.vpn.ui.model.HomeState
import app.mimic.vpn.ui.model.ui
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.MimicPalette
import app.mimic.vpn.ui.theme.mimicColors
import app.mimic.vpn.ui.util.formatDuration
import app.mimic.vpn.ui.util.formatLogTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LogsScreen(
    uiState: MimicUiState,
    onFilterChange: (LogFilter) -> Unit,
    onToggleAutoScroll: () -> Unit,
    onExport: () -> Unit,
) {
    val c = mimicColors()
    val entries = uiState.logs
    val filter = uiState.logFilter
    val counts = remember(entries) {
        LogCounts(
            all = entries.size,
            info = entries.count { it.level == LogLevel.INFO },
            warn = entries.count { it.level == LogLevel.WARN },
            error = entries.count { it.level == LogLevel.ERROR },
        )
    }
    val rows = remember(entries, filter) {
        when (filter) {
            LogFilter.ALL -> entries
            LogFilter.INFO -> entries.filter { it.level == LogLevel.INFO }
            LogFilter.WARN -> entries.filter { it.level == LogLevel.WARN }
            LogFilter.ERROR -> entries.filter { it.level == LogLevel.ERROR }
        }
    }

    val knownIds = remember { mutableSetOf<Long>() }
    val freshIds = remember { mutableStateMapOf<Long, Boolean>() }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(entries) {
        val current = entries.map { it.id }.toSet()
        if (!initialized) {
            initialized = true
            knownIds.addAll(current)
            return@LaunchedEffect
        }
        val added = current - knownIds
        knownIds.clear()
        knownIds.addAll(current)
        added.forEach { id ->
            freshIds[id] = true
            launch {
                delay(1_600L)
                freshIds.remove(id)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.logs_title),
                style = MimicText.h1,
                color = c.text,
                modifier = Modifier.weight(1f),
            )
            MimicIconButton(
                icon = MimicIcons.Download,
                contentDescription = stringResource(R.string.logs_export_cd),
                onClick = onExport,
                iconSize = 19.dp,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 4.dp)
                .height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .semantics { role = Role.Tab },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MimicFilterChip(
                        label = stringResource(R.string.logs_filter_all),
                        count = counts.all,
                        selected = filter == LogFilter.ALL,
                        onClick = { onFilterChange(LogFilter.ALL) },
                    )
                    MimicFilterChip(
                        label = stringResource(R.string.logs_filter_info),
                        count = counts.info,
                        selected = filter == LogFilter.INFO,
                        onClick = { onFilterChange(LogFilter.INFO) },
                    )
                    MimicFilterChip(
                        label = stringResource(R.string.logs_filter_warn),
                        count = counts.warn,
                        selected = filter == LogFilter.WARN,
                        onClick = { onFilterChange(LogFilter.WARN) },
                    )
                    MimicFilterChip(
                        label = stringResource(R.string.logs_filter_error),
                        count = counts.error,
                        selected = filter == LogFilter.ERROR,
                        onClick = { onFilterChange(LogFilter.ERROR) },
                    )
                }
            }
            Spacer(Modifier.size(8.dp))
            MimicIconButton(
                icon = MimicIcons.ArrowDown,
                contentDescription = stringResource(R.string.logs_autoscroll_cd),
                onClick = onToggleAutoScroll,
                size = 34.dp,
                radius = 11.dp,
                lime = uiState.logAutoScroll,
                iconSize = 17.dp,
            )
        }

        LogsSummaryCard(uiState = uiState)

        val scrollState = rememberScrollState()
        LaunchedEffect(rows.size, filter, uiState.logAutoScroll) {
            if (uiState.logAutoScroll && rows.isNotEmpty()) {
                delay(30L)
                scrollState.animateScrollTo(scrollState.maxValue)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(bottom = 14.dp),
        ) {
            if (rows.isEmpty()) {
                EmptyLogsCard(onShowAll = { onFilterChange(LogFilter.ALL) })
            } else {
                val shape = RoundedCornerShape(22.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .softShadow(c, shape, 12.dp)
                        .clip(shape)
                        .background(c.surface)
                        .border(1.dp, c.line, shape),
                ) {
                    rows.forEachIndexed { index, entry ->
                        LogRow(
                            entry = entry,
                            fresh = freshIds[entry.id] == true,
                            last = index == rows.lastIndex,
                        )
                    }
                }
            }
        }
    }
}

private data class LogCounts(
    val all: Int,
    val info: Int,
    val warn: Int,
    val error: Int,
)

@Composable
private fun LogsSummaryCard(uiState: MimicUiState) {
    val c = mimicColors()
    val profile = uiState.activeProfile
    val protocol = profile?.protocol ?: uiState.displayProtocol
    val info = protocol.ui()
    val label = stringResource(info.labelRes)
    val tag = stringResource(info.tagRes)
    val details = profile?.let { rememberProfileDetails(it) }

    val elapsed = rememberElapsedSeconds(
        connectedAt = uiState.connectedAt,
        active = uiState.connectionState == ConnectionState.Connected,
    )

    val title: String
    val sub: String
    if (profile == null) {
        title = stringResource(R.string.logs_summary_no_profile)
        sub = stringResource(R.string.logs_summary_no_profile_sub)
    } else {
        val hostLine = details?.hostLine ?: "—"
        when (uiState.connectionState) {
            ConnectionState.Connected -> {
                title = stringResource(R.string.logs_summary_connected, label, formatDuration(elapsed))
                sub = "$hostLine · $tag"
            }
            ConnectionState.Connecting -> {
                title = stringResource(R.string.logs_summary_connecting, label)
                sub = "$hostLine · $tag"
            }
            ConnectionState.Error -> {
                title = stringResource(R.string.logs_summary_error, label)
                sub = uiState.errorMessage ?: stringResource(R.string.home_error_default)
            }
            ConnectionState.Disconnected -> {
                title = stringResource(R.string.logs_summary_idle, label)
                sub = "$hostLine · $tag"
            }
        }
    }

    val homeState = uiState.homeState
    val reduceMotion = rememberReducedMotion()
    val transition = rememberInfiniteTransition(label = "logDot")
    val blink by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(1000), RepeatMode.Reverse),
        label = "logDotBlink",
    )
    val dotColor = when (homeState) {
        HomeState.CONNECTED -> c.lime
        HomeState.CONNECTING -> c.amber
        HomeState.ERROR -> c.coral
        else -> c.faint
    }
    val dotAlpha = if (homeState == HomeState.CONNECTING && !reduceMotion) blink else 1f
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, bottom = 10.dp)
            .softShadow(c, shape, 12.dp)
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape)
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .graphicsLayer { alpha = dotAlpha }
                .clip(CircleShape)
                .background(dotColor),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MimicText.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = sub,
                style = MimicText.ipChip,
                color = c.faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EmptyLogsCard(onShowAll: () -> Unit) {
    val c = mimicColors()
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(shape)
            .background(c.surface)
            .dashedBorder(c.line2, 1.dp, shape)
            .padding(horizontal = 18.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = MimicIcons.Logs,
            contentDescription = null,
            tint = c.muted,
            modifier = Modifier.size(30.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.logs_empty_title),
            style = MimicText.logEmptyTitle,
            color = c.text,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.logs_empty_text),
            style = MimicText.bodySmall,
            color = c.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 260.dp),
        )
        Spacer(Modifier.height(12.dp))
        MimicButton(
            text = stringResource(R.string.logs_show_all),
            onClick = onShowAll,
            style = MimicButtonStyle.Soft,
            small = true,
        )
    }
}

@Composable
private fun LogRow(entry: LogEntry, fresh: Boolean, last: Boolean) {
    val c = mimicColors()
    val background by animateColorAsState(
        targetValue = if (fresh) c.limeSoft else Color.Transparent,
        animationSpec = tween(if (fresh) 120 else 1500),
        label = "logFresh",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .drawBehind {
                if (!last) {
                    drawLine(
                        color = c.line,
                        start = Offset(0f, size.height - 0.5.dp.toPx()),
                        end = Offset(size.width, size.height - 0.5.dp.toPx()),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
            .padding(start = 13.dp, end = 13.dp, top = 8.dp, bottom = 9.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(
                text = formatLogTime(entry.timestamp),
                style = MimicText.logTime,
                color = c.faint,
            )
            Text(
                text = entry.level.name,
                style = MimicText.logLevel,
                color = logLevelColor(c, entry.level),
            )
            Text(
                text = entry.tag,
                style = MimicText.logTag,
                color = c.muted,
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = entry.message,
            style = MimicText.logMessage,
            color = c.text,
        )
    }
}

private fun logLevelColor(c: MimicPalette, level: LogLevel): Color = when (level) {
    LogLevel.INFO -> c.skyText
    LogLevel.WARN -> c.amberText
    LogLevel.ERROR -> c.coralText
    LogLevel.DEBUG -> c.faint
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
