package app.mimic.vpn.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mimic.vpn.BuildConfig
import app.mimic.vpn.R
import app.mimic.vpn.core.data.AppSettings
import app.mimic.vpn.core.data.ThemePref
import app.mimic.vpn.ui.MimicUiState
import app.mimic.vpn.ui.components.Eyebrow
import app.mimic.vpn.ui.components.MarkChip
import app.mimic.vpn.ui.components.MimicGlyphs
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.components.MimicSegmented
import app.mimic.vpn.ui.components.MimicSwitch
import app.mimic.vpn.ui.components.SegmentItem
import app.mimic.vpn.ui.components.SegmentVariant
import app.mimic.vpn.ui.components.ValueChip
import app.mimic.vpn.ui.components.softShadow
import app.mimic.vpn.ui.model.softColor
import app.mimic.vpn.ui.model.tintColor
import app.mimic.vpn.ui.model.ui
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    uiState: MimicUiState,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onOpenDefaultProtocol: () -> Unit,
    onOpenLogs: () -> Unit,
    onResetSettings: () -> Unit,
    onExportBackup: (Uri, String) -> Unit,
    onImportBackup: (Uri, String) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
) {
    val c = mimicColors()
    val settings = uiState.settings
    val defaultInfo = uiState.defaultProtocol.ui()
    val version = BuildConfig.VERSION_NAME

    var backupMode by remember { mutableStateOf<BackupSheetMode?>(null) }
    var importUri by remember { mutableStateOf<Uri?>(null) }
    var pendingExportPassword by remember { mutableStateOf<String?>(null) }
    val backupFileName = remember {
        "mimic-backup-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.json"
    }
    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val password = pendingExportPassword
        pendingExportPassword = null
        if (uri != null && password != null) onExportBackup(uri, password)
    }
    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            importUri = uri
            backupMode = BackupSheetMode.IMPORT
        }
    }
    BackHandler(enabled = backupMode != null) { backupMode = null }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(bottom = 14.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MimicText.h1,
            color = c.text,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 12.dp),
        )

        SettingsGroup(title = stringResource(R.string.settings_group_connection)) {
            SettingsSwitchRow(
                icon = MimicIcons.Bolt,
                title = stringResource(R.string.settings_auto_connect_title),
                subtitle = stringResource(R.string.settings_auto_connect_sub),
                checked = settings.autoConnect,
                onCheckedChange = { value -> onSettingsChange { it.copy(autoConnect = value) } },
            )
            SettingsSwitchRow(
                icon = MimicIcons.Octopus,
                title = stringResource(R.string.settings_boot_autostart_title),
                subtitle = stringResource(R.string.settings_boot_autostart_sub),
                checked = settings.bootAutostart,
                onCheckedChange = { value -> onSettingsChange { it.copy(bootAutostart = value) } },
                divider = true,
            )
            SettingsSwitchRow(
                icon = MimicIcons.Refresh,
                title = stringResource(R.string.settings_auto_reconnect_title),
                subtitle = stringResource(R.string.settings_auto_reconnect_sub),
                checked = settings.autoReconnect,
                onCheckedChange = { value -> onSettingsChange { it.copy(autoReconnect = value) } },
                divider = true,
            )
            SettingsSwitchRow(
                icon = MimicIcons.Globe,
                title = stringResource(R.string.settings_dns_leak_title),
                subtitle = stringResource(R.string.settings_dns_leak_sub),
                checked = settings.dnsLeak,
                onCheckedChange = { value -> onSettingsChange { it.copy(dnsLeak = value) } },
                divider = true,
            )
            SettingsSwitchRow(
                icon = MimicIcons.Lan,
                title = stringResource(R.string.settings_allow_lan_title),
                subtitle = stringResource(R.string.settings_allow_lan_sub),
                checked = settings.allowLan,
                onCheckedChange = { value -> onSettingsChange { it.copy(allowLan = value) } },
                divider = true,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onOpenDefaultProtocol,
                    )
                    .drawBehind {
                        drawLine(
                            color = c.line,
                            start = Offset(57.dp.toPx(), 0f),
                            end = Offset(size.width, 0f),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                    .padding(horizontal = 13.dp, vertical = 10.dp)
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(defaultInfo.softColor(c)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MimicGlyphs.vector(defaultInfo.glyph),
                        contentDescription = null,
                        tint = defaultInfo.tintColor(c),
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_default_protocol_title),
                        style = MimicText.settingTitle,
                        color = c.text,
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = stringResource(R.string.settings_default_protocol_sub),
                        style = MimicText.settingSub,
                        color = c.faint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ValueChip(text = stringResource(defaultInfo.labelRes))
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = MimicIcons.ChevR,
                    contentDescription = null,
                    tint = c.muted,
                    modifier = Modifier.size(17.dp),
                )
            }
        }

        SettingsGroup(title = stringResource(R.string.settings_group_appearance)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 13.dp, vertical = 10.dp)
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsIcon(MimicIcons.Contrast)
                Spacer(Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_theme_title),
                        style = MimicText.settingTitle,
                        color = c.text,
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = stringResource(R.string.settings_theme_sub),
                        style = MimicText.settingSub,
                        color = c.faint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            MimicSegmented(
                items = listOf(
                    SegmentItem(ThemePref.SYSTEM.name, stringResource(R.string.settings_theme_system)),
                    SegmentItem(ThemePref.DARK.name, stringResource(R.string.settings_theme_dark)),
                    SegmentItem(ThemePref.LIGHT.name, stringResource(R.string.settings_theme_light)),
                ),
                selectedKey = settings.themePref.name,
                onSelect = { key ->
                    onSettingsChange { it.copy(themePref = ThemePref.valueOf(key)) }
                },
                modifier = Modifier.padding(start = 13.dp, end = 13.dp, bottom = 12.dp),
                variant = SegmentVariant.Theme,
            )
            SettingsSwitchRow(
                icon = MimicIcons.Pulse,
                title = stringResource(R.string.settings_haptics_title),
                subtitle = stringResource(R.string.settings_haptics_sub),
                checked = settings.haptics,
                onCheckedChange = { value -> onSettingsChange { it.copy(haptics = value) } },
                divider = true,
            )
        }

        SettingsGroup(title = stringResource(R.string.settings_group_notifications)) {
            SettingsSwitchRow(
                icon = MimicIcons.Bell,
                title = stringResource(R.string.settings_persistent_notif_title),
                subtitle = stringResource(R.string.settings_persistent_notif_sub),
                checked = settings.persistentNotif,
                onCheckedChange = { value -> onSettingsChange { it.copy(persistentNotif = value) } },
            )
            SettingsSwitchRow(
                icon = MimicIcons.Volume,
                title = stringResource(R.string.settings_sound_title),
                subtitle = stringResource(R.string.settings_sound_sub),
                checked = settings.sound,
                onCheckedChange = { value -> onSettingsChange { it.copy(sound = value) } },
                divider = true,
            )
        }

        SettingsGroup(title = stringResource(R.string.settings_group_backup)) {
            SettingsLinkRow(
                icon = MimicIcons.Download,
                title = stringResource(R.string.settings_backup_export_title),
                subtitle = stringResource(R.string.settings_backup_export_sub),
                onClick = { backupMode = BackupSheetMode.EXPORT },
            )
            SettingsLinkRow(
                icon = MimicIcons.Refresh,
                title = stringResource(R.string.settings_backup_import_title),
                subtitle = stringResource(R.string.settings_backup_import_sub),
                onClick = { openBackupLauncher.launch(arrayOf("*/*")) },
                divider = true,
            )
        }

        SettingsGroup(title = stringResource(R.string.settings_group_updates)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 13.dp, vertical = 10.dp)
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsIcon(MimicIcons.Info)
                Spacer(Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_update_current_title),
                        style = MimicText.settingTitle,
                        color = c.text,
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = stringResource(R.string.settings_update_current_sub),
                        style = MimicText.settingSub,
                        color = c.faint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ValueChip(text = version)
            }
            SettingsSwitchRow(
                icon = MimicIcons.Refresh,
                title = stringResource(R.string.settings_auto_update_check_title),
                subtitle = stringResource(R.string.settings_auto_update_check_sub),
                checked = settings.autoUpdateCheck,
                onCheckedChange = { value -> onSettingsChange { it.copy(autoUpdateCheck = value) } },
                divider = true,
            )
            UpdateSection(
                update = uiState.update,
                onCheckUpdates = onCheckUpdates,
                onDownloadUpdate = onDownloadUpdate,
            )
        }

        SettingsGroup(title = stringResource(R.string.settings_group_about)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 13.dp, vertical = 10.dp)
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsIcon(MimicIcons.Info)
                Spacer(Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_version_title),
                        style = MimicText.settingTitle,
                        color = c.text,
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = stringResource(R.string.settings_version_sub),
                        style = MimicText.settingSub,
                        color = c.faint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ValueChip(text = version)
            }
            SettingsLinkRow(
                icon = MimicIcons.Logs,
                title = stringResource(R.string.settings_logs_title),
                subtitle = stringResource(R.string.settings_logs_sub),
                onClick = onOpenLogs,
                divider = true,
            )
            SettingsLinkRow(
                icon = MimicIcons.Refresh,
                title = stringResource(R.string.settings_reset_title),
                subtitle = stringResource(R.string.settings_reset_sub),
                onClick = onResetSettings,
                divider = true,
                coral = true,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MarkChip(size = 26.dp)
            Text(
                text = stringResource(R.string.settings_footer, version),
                style = MimicText.bodySmall.copy(fontWeight = FontWeight.Normal),
                color = c.faint,
            )
        }
    }
    BackupPasswordSheet(
        mode = backupMode,
        onDismiss = { backupMode = null },
        onConfirm = { password ->
            when (backupMode) {
                BackupSheetMode.EXPORT -> {
                    backupMode = null
                    pendingExportPassword = password
                    createBackupLauncher.launch(backupFileName)
                }

                BackupSheetMode.IMPORT -> {
                    val uri = importUri
                    backupMode = null
                    importUri = null
                    if (uri != null) onImportBackup(uri, password)
                }

                null -> Unit
            }
        },
    )
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = mimicColors()
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
    ) {
        Eyebrow(text = title, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 7.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .softShadow(c, shape, 12.dp)
                .clip(shape)
                .background(c.surface)
                .border(1.dp, c.line, shape),
            content = content,
        )
    }
}

@Composable
private fun SettingsIcon(icon: ImageVector, coral: Boolean = false) {
    val c = mimicColors()
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (coral) c.coralSoft else c.surface2),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (coral) c.coralText else c.muted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    divider: Boolean = false,
) {
    val c = mimicColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .then(
                if (divider) {
                    Modifier.drawBehind {
                        drawLine(
                            color = c.line,
                            start = Offset(57.dp.toPx(), 0f),
                            end = Offset(size.width, 0f),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 13.dp, vertical = 10.dp)
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIcon(icon)
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MimicText.settingTitle,
                color = c.text,
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = subtitle,
                style = MimicText.settingSub,
                color = c.faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        MimicSwitch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingsLinkRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    divider: Boolean = false,
    coral: Boolean = false,
) {
    val c = mimicColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .then(
                if (divider) {
                    Modifier.drawBehind {
                        drawLine(
                            color = c.line,
                            start = Offset(57.dp.toPx(), 0f),
                            end = Offset(size.width, 0f),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 13.dp, vertical = 10.dp)
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIcon(icon, coral = coral)
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MimicText.settingTitle.copy(
                    fontWeight = if (coral) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (coral) c.coralText else c.text,
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = subtitle,
                style = MimicText.settingSub,
                color = c.faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = MimicIcons.ChevR,
            contentDescription = null,
            tint = c.muted,
            modifier = Modifier.size(17.dp),
        )
    }
}
