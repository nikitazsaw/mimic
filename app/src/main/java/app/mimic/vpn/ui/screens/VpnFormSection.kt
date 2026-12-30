package app.mimic.vpn.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.mimic.vpn.R
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.ui.components.MimicIconButton
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.components.MimicSegmented
import app.mimic.vpn.ui.components.MimicSwitch
import app.mimic.vpn.ui.components.MimicTextField
import app.mimic.vpn.ui.components.SegmentItem
import app.mimic.vpn.ui.data.VpnFormState
import app.mimic.vpn.ui.data.VpnTurnSource
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors

/**
 * Поля настроек профиля qWDTT/WDTT/CSQTT/Soar: порты RAW/WG/локальный, пароль,
 * источник TURN (VK Teams без аккаунта / с аккаунтом / VK / MAX), воркеры,
 * TCP/TLS, внешний SNI и резерв MASQUE Cloudflare — как на референсных экранах.
 */
@Composable
internal fun VpnFormSection(
    protocol: Protocol,
    form: app.mimic.vpn.ui.AddFormState,
    onSecretChange: (String) -> Unit,
    onToggleSecret: () -> Unit,
    onVpnChange: ((VpnFormState) -> VpnFormState) -> Unit,
    onSubmit: () -> Unit,
) {
    val c = mimicColors()
    val vpn = form.vpn
    val enabled = !form.busy
    val isWdtt = protocol == Protocol.WDTT
    val isQwdtt = protocol == Protocol.QWDTT
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (protocol == Protocol.SOAR) {
            SoarFields(form = form, onVpnChange = onVpnChange, onSubmit = onSubmit)
            return@Column
        }

        PasswordField(form = form, onSecretChange = onSecretChange, onToggleSecret = onToggleSecret, onSubmit = onSubmit)

        if (isQwdtt || isWdtt) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isQwdtt) {
                    NumberField(
                        label = stringResource(R.string.add_vpn_raw_port_label),
                        hint = stringResource(R.string.add_vpn_raw_port_hint),
                        value = vpn.rawPort,
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                        onValueChange = { value -> onVpnChange { it.copy(rawPort = value.filter(Char::isDigit)) } },
                        onSubmit = onSubmit,
                    )
                }
                NumberField(
                    label = stringResource(R.string.add_vpn_wg_port_label),
                    hint = stringResource(R.string.add_vpn_wg_port_hint),
                    value = vpn.wgPort,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    onValueChange = { value -> onVpnChange { it.copy(wgPort = value.filter(Char::isDigit)) } },
                    onSubmit = onSubmit,
                )
                NumberField(
                    label = stringResource(R.string.add_vpn_local_port_label),
                    hint = stringResource(R.string.add_vpn_local_port_hint),
                    value = vpn.localPort,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    onValueChange = { value -> onVpnChange { it.copy(localPort = value.filter(Char::isDigit)) } },
                    onSubmit = onSubmit,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.add_vpn_turn_source_label), required = true)
            MimicSegmented(
                items = listOf(
                    SegmentItem(VpnTurnSource.TEAMS.name, stringResource(R.string.add_vpn_source_teams)),
                    SegmentItem(VpnTurnSource.TEAMS_ACCOUNT.name, stringResource(R.string.add_vpn_source_teams_account)),
                    SegmentItem(VpnTurnSource.VK.name, stringResource(R.string.add_vpn_source_vk)),
                    SegmentItem(VpnTurnSource.MAX.name, stringResource(R.string.add_vpn_source_max)),
                ),
                selectedKey = vpn.turnSource.name,
                onSelect = { key ->
                    val source = VpnTurnSource.valueOf(key)
                    onVpnChange { it.copy(turnSource = source) }
                },
                enabled = enabled,
            )
            Text(
                text = stringResource(
                    when (vpn.turnSource) {
                        VpnTurnSource.TEAMS -> R.string.add_vpn_hint_teams
                        VpnTurnSource.TEAMS_ACCOUNT -> R.string.add_vpn_hint_teams_account
                        VpnTurnSource.VK -> R.string.add_vpn_hint_vk
                        VpnTurnSource.MAX -> R.string.add_vpn_hint_max
                    },
                ),
                style = MimicText.hint,
                color = c.faint,
            )
        }

        WorkersRow(
            protocol = protocol,
            workers = vpn.workers,
            enabled = enabled,
            onVpnChange = onVpnChange,
        )

        SwitchRow(
            title = stringResource(R.string.add_vpn_turn_tcp),
            checked = vpn.turnTcp,
            enabled = enabled,
            onChange = { value -> onVpnChange { it.copy(turnTcp = value) } },
        )

        if (isWdtt) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(stringResource(R.string.add_vpn_turn_sni_label))
                MimicTextField(
                    value = vpn.turnSni,
                    onValueChange = { value -> onVpnChange { it.copy(turnSni = value) } },
                    placeholder = stringResource(R.string.add_vpn_turn_sni_hint),
                    enabled = enabled,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(stringResource(R.string.add_vpn_masque_label))
                SwitchRow(
                    title = stringResource(R.string.add_vpn_masque_title),
                    checked = vpn.rtMasque,
                    enabled = enabled,
                    onChange = { value -> onVpnChange { it.copy(rtMasque = value) } },
                )
                if (vpn.rtMasque) {
                    SwitchRow(
                        title = stringResource(R.string.add_vpn_masque_bootstrap),
                        checked = vpn.rtMasqueBootstrap,
                        enabled = enabled,
                        onChange = { value -> onVpnChange { it.copy(rtMasqueBootstrap = value) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkersRow(
    protocol: Protocol,
    workers: Int,
    enabled: Boolean,
    onVpnChange: ((VpnFormState) -> VpnFormState) -> Unit,
) {
    val c = mimicColors()
    val min = when (protocol) {
        Protocol.CSQTT -> 5
        Protocol.MRTT -> 1
        else -> 9
    }
    val max = when (protocol) {
        Protocol.QWDTT -> 162
        Protocol.CSQTT -> 100
        Protocol.MRTT -> 100
        else -> 108
    }
    val step = when (protocol) {
        Protocol.CSQTT -> 10
        Protocol.MRTT -> 1
        else -> 9
    }
    val hint = when (protocol) {
        Protocol.QWDTT -> stringResource(R.string.add_vpn_workers_hint_qwdtt)
        Protocol.CSQTT -> stringResource(R.string.add_vpn_workers_hint_csqtt)
        Protocol.MRTT -> stringResource(R.string.add_vpn_workers_hint_mrtt)
        else -> stringResource(R.string.add_vpn_workers_hint_wdtt)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            FieldLabel(stringResource(R.string.add_vpn_workers_label), required = true)
            Spacer(Modifier.height(2.dp))
            Text(text = hint, style = MimicText.hint, color = c.faint)
        }
        MimicIconButton(
            icon = MimicIcons.Minus,
            contentDescription = stringResource(R.string.add_rovs_workers_dec_cd),
            onClick = {
                onVpnChange {
                    val next = when (protocol) {
                        Protocol.CSQTT -> app.mimic.vpn.ui.data.VpnFormMapper.normalizeCsqttWorkers(workers - step)
                        Protocol.MRTT -> app.mimic.vpn.ui.data.VpnFormMapper.normalizeMrttWorkers(workers - step)
                        else -> app.mimic.vpn.ui.data.VpnFormMapper.normalizeQwdttWorkers(workers - step)
                    }
                    it.copy(workers = next)
                }
            },
            size = 38.dp,
            radius = 12.dp,
            tonal = true,
            iconSize = 17.dp,
            enabled = enabled && workers > min,
        )
        Text(
            text = workers.toString(),
            style = MimicText.input.copy(fontWeight = FontWeight.SemiBold),
            color = c.text,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(44.dp),
        )
        MimicIconButton(
            icon = MimicIcons.Plus,
            contentDescription = stringResource(R.string.add_rovs_workers_inc_cd),
            onClick = {
                onVpnChange {
                    val next = when (protocol) {
                        Protocol.QWDTT -> app.mimic.vpn.ui.data.VpnFormMapper.normalizeQwdttWorkers(workers + step)
                        Protocol.CSQTT -> app.mimic.vpn.ui.data.VpnFormMapper.normalizeCsqttWorkers(workers + step)
                        Protocol.MRTT -> app.mimic.vpn.ui.data.VpnFormMapper.normalizeMrttWorkers(workers + step)
                        else -> app.mimic.vpn.ui.data.VpnFormMapper.normalizeWdttWorkers(workers + step)
                    }
                    it.copy(workers = next)
                }
            },
            size = 38.dp,
            radius = 12.dp,
            tonal = true,
            iconSize = 17.dp,
            enabled = enabled && workers < max,
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val c = mimicColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.surface, androidx.compose.foundation.shape.RoundedCornerShape(17.dp))
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MimicText.bodyMedium,
            color = c.text,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        MimicSwitch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun NumberField(
    label: String,
    hint: String,
    value: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(label)
        MimicTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = hint,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next,
            ),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        )
    }
}

@Composable
private fun PasswordField(
    form: app.mimic.vpn.ui.AddFormState,
    onSecretChange: (String) -> Unit,
    onToggleSecret: () -> Unit,
    onSubmit: () -> Unit,
) {
    val errors = form.fieldErrors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(stringResource(R.string.add_vpn_password_label), required = true)
        MimicTextField(
            value = form.secret,
            onValueChange = onSecretChange,
            placeholder = stringResource(R.string.add_vpn_password_hint),
            isError = errors.containsKey(app.mimic.vpn.ui.AddField.SECRET),
            enabled = !form.busy,
            singleLine = true,
            endPadding = 50.dp,
            visualTransformation = if (form.showSecret) {
                androidx.compose.ui.text.input.VisualTransformation.None
            } else {
                androidx.compose.ui.text.input.PasswordVisualTransformation()
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Next,
            ),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            trailingIcon = {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 6.dp),
                ) {
                    MimicIconButton(
                        icon = if (form.showSecret) MimicIcons.EyeOff else MimicIcons.Eye,
                        contentDescription = stringResource(
                            if (form.showSecret) R.string.add_field_hide_secret else R.string.add_field_show_secret,
                        ),
                        onClick = onToggleSecret,
                        size = 36.dp,
                        radius = 11.dp,
                        tonal = true,
                        iconSize = 18.dp,
                        enabled = !form.busy,
                    )
                }
            },
        )
        errors[app.mimic.vpn.ui.AddField.SECRET]?.let { FieldError(it) }
    }
}

@Composable
private fun SoarFields(
    form: app.mimic.vpn.ui.AddFormState,
    onVpnChange: ((VpnFormState) -> VpnFormState) -> Unit,
    onSubmit: () -> Unit,
) {
    val errors = form.fieldErrors
    val enabled = !form.busy
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.add_vpn_soar_pubkey_label), required = true)
            MimicTextField(
                value = form.vpn.pubkey,
                onValueChange = { value -> onVpnChange { it.copy(pubkey = value.trim()) } },
                placeholder = stringResource(R.string.add_vpn_soar_pubkey_hint),
                isError = errors.containsKey(app.mimic.vpn.ui.AddField.SECRET),
                enabled = enabled,
                singleLine = false,
                textStyle = MimicText.textarea,
                minHeight = 76.dp,
                verticalPadding = 13.dp,
                startPadding = 14.dp,
                endPadding = 14.dp,
            )
            errors[app.mimic.vpn.ui.AddField.SECRET]?.let { FieldError(it) }
            Text(
                text = stringResource(R.string.add_vpn_soar_pubkey_help),
                style = MimicText.hint,
                color = mimicColors().faint,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.add_vpn_soar_resolvers_label))
            MimicTextField(
                value = form.vpn.resolvers,
                onValueChange = { value -> onVpnChange { it.copy(resolvers = value) } },
                placeholder = stringResource(R.string.add_vpn_soar_resolvers_hint),
                enabled = enabled,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            )
        }
    }
}
