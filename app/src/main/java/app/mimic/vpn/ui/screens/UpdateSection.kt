package app.mimic.vpn.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.mimic.vpn.R
import app.mimic.vpn.ui.UpdateUiState
import app.mimic.vpn.ui.components.MimicButton
import app.mimic.vpn.ui.components.MimicButtonStyle
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors
import java.util.Locale

@Composable
fun UpdateSection(
    update: UpdateUiState,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = mimicColors()
    val info = update.available
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 13.dp, end = 13.dp, top = 4.dp, bottom = 13.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when {
            update.downloading -> {
                Text(
                    text = stringResource(R.string.update_downloading),
                    style = MimicText.settingTitle,
                    color = c.text,
                )
                val progress = update.progress
                LinearProgressIndicator(
                    progress = { progress ?: 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = c.lime,
                    trackColor = c.surface3,
                )
                val total = update.totalBytes
                Text(
                    text = if (progress != null && total > 0) {
                        stringResource(
                            R.string.update_progress,
                            (progress * 100).toInt().coerceIn(0, 100),
                            formatUpdateBytes(update.downloadedBytes),
                            formatUpdateBytes(total),
                        )
                    } else {
                        formatUpdateBytes(update.downloadedBytes)
                    },
                    style = MimicText.settingSub,
                    color = c.muted,
                )
            }

            info != null -> {
                Text(
                    text = stringResource(R.string.update_available_title, info.tagName),
                    style = MimicText.settingTitle,
                    color = c.text,
                )
                Text(
                    text = stringResource(R.string.update_available_sub),
                    style = MimicText.settingSub,
                    color = c.muted,
                )
            }

            update.upToDate -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = MimicIcons.Check,
                    contentDescription = null,
                    tint = c.limeText,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.update_up_to_date),
                    style = MimicText.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = c.text,
                )
            }

            update.checking -> Text(
                text = stringResource(R.string.update_checking),
                style = MimicText.bodyMedium,
                color = c.muted,
            )

            else -> Text(
                text = stringResource(R.string.update_idle),
                style = MimicText.bodyMedium,
                color = c.muted,
            )
        }
        if (update.error != null && !update.checking) {
            Text(
                text = update.error,
                style = MimicText.errorText,
                color = c.coralText,
            )
        }
        if (info != null && !update.downloading) {
            MimicButton(
                text = if (update.readyApk != null) {
                    stringResource(R.string.update_action_install, info.tagName)
                } else {
                    stringResource(R.string.update_action_download, info.tagName)
                },
                onClick = onDownloadUpdate,
                block = true,
            )
        }
        MimicButton(
            text = stringResource(
                if (update.checking) R.string.update_checking else R.string.update_action_check,
            ),
            onClick = onCheckUpdates,
            style = MimicButtonStyle.Soft,
            block = true,
            loading = update.checking,
            enabled = !update.checking && !update.downloading,
        )
    }
}

private fun formatUpdateBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe Б"
        safe < 1024L * 1024L -> String.format(Locale.ROOT, "%.1f КБ", safe / 1024.0)
        else -> String.format(Locale.ROOT, "%.1f МБ", safe / (1024.0 * 1024.0))
    }
}
