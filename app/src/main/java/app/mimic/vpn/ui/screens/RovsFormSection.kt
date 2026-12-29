package app.mimic.vpn.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.mimic.vpn.R
import app.mimic.vpn.core.model.RovsCaptchaMode
import app.mimic.vpn.core.model.RovsFingerprint
import app.mimic.vpn.core.model.RovsObfs
import app.mimic.vpn.core.model.RovsProvider
import app.mimic.vpn.core.model.RovsSrtpMode
import app.mimic.vpn.core.model.RovsTurnTransport
import app.mimic.vpn.ui.AddField
import app.mimic.vpn.ui.AddFormState
import app.mimic.vpn.ui.components.MimicIconButton
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.components.MimicSegmented
import app.mimic.vpn.ui.components.MimicSwitch
import app.mimic.vpn.ui.components.MimicTextField
import app.mimic.vpn.ui.components.SegmentItem
import app.mimic.vpn.ui.components.rememberPressScale
import app.mimic.vpn.ui.data.RovsFormMapper
import app.mimic.vpn.ui.data.RovsFormState
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors

@Composable
internal fun RovsFormSection(
    form: AddFormState,
    onSecretChange: (String) -> Unit,
    onToggleSecret: () -> Unit,
    onRovsChange: ((RovsFormState) -> RovsFormState) -> Unit,
    onSubmit: () -> Unit,
) {
    val c = mimicColors()
    val rovs = form.rovs
    val errors = form.fieldErrors
    val enabled = !form.busy
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.add_rovs_password_label), required = true)
            MimicTextField(
                value = form.secret,
                onValueChange = onSecretChange,
                placeholder = stringResource(R.string.add_field_secret_hint),
                isError = errors.containsKey(AddField.SECRET),
                enabled = enabled,
                singleLine = true,
                endPadding = 50.dp,
                visualTransformation = if (form.showSecret) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                trailingIcon = {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 6.dp),
                    ) {
                        MimicIconButton(
                            icon = if (form.showSecret) MimicIcons.EyeOff else MimicIcons.Eye,
                            contentDescription = stringResource(
                                if (form.showSecret) {
                                    R.string.add_field_hide_secret
                                } else {
                                    R.string.add_field_show_secret
                                },
                            ),
                            onClick = onToggleSecret,
                            size = 36.dp,
                            radius = 11.dp,
                            tonal = true,
                            iconSize = 18.dp,
                            enabled = enabled,
                        )
                    }
                },
            )
            errors[AddField.SECRET]?.let { FieldError(it) }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.add_rovs_provider_label), required = true)
            MimicSegmented(
                items = listOf(
                    SegmentItem(
                        RovsProvider.VK_CALLS.name,
                        stringResource(R.string.add_rovs_provider_calls),
                    ),
                    SegmentItem(
                        RovsProvider.VK_WORKSPACE.name,
                        stringResource(R.string.add_rovs_provider_workspace),
                    ),
                ),
                selectedKey = rovs.provider.name,
                onSelect = { key ->
                    val provider = RovsProvider.valueOf(key)
                    onRovsChange { it.copy(provider = provider) }
                },
                enabled = enabled,
            )
            Text(
                text = stringResource(
                    if (rovs.provider == RovsProvider.VK_WORKSPACE) {
                        R.string.add_rovs_hint_workspace
                    } else {
                        R.string.add_rovs_hint_calls
                    },
                ),
                style = MimicText.hint,
                color = c.faint,
            )
        }

        if (rovs.provider == RovsProvider.VK_CALLS) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    FieldLabel(stringResource(R.string.add_rovs_workers_label), required = true)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.add_rovs_workers_hint),
                        style = MimicText.hint,
                        color = c.faint,
                    )
                }
                MimicIconButton(
                    icon = MimicIcons.Minus,
                    contentDescription = stringResource(R.string.add_rovs_workers_dec_cd),
                    onClick = {
                        onRovsChange {
                            it.copy(
                                workers = RovsFormMapper.normalizeWorkers(
                                    it.workers - RovsFormMapper.WORKERS_STEP,
                                ),
                            )
                        }
                    },
                    size = 38.dp,
                    radius = 12.dp,
                    tonal = true,
                    iconSize = 17.dp,
                    enabled = enabled && rovs.workers > RovsFormMapper.WORKERS_MIN,
                )
                Text(
                    text = rovs.workers.toString(),
                    style = MimicText.input.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(44.dp),
                )
                MimicIconButton(
                    icon = MimicIcons.Plus,
                    contentDescription = stringResource(R.string.add_rovs_workers_inc_cd),
                    onClick = {
                        onRovsChange {
                            it.copy(
                                workers = RovsFormMapper.normalizeWorkers(
                                    it.workers + RovsFormMapper.WORKERS_STEP,
                                ),
                            )
                        }
                    },
                    size = 38.dp,
                    radius = 12.dp,
                    tonal = true,
                    iconSize = 17.dp,
                    enabled = enabled && rovs.workers < RovsFormMapper.WORKERS_MAX,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(stringResource(R.string.add_rovs_hashes_label), required = true)
                MimicTextField(
                    value = rovs.hashes,
                    onValueChange = { value -> onRovsChange { it.copy(hashes = value) } },
                    placeholder = stringResource(R.string.add_rovs_hashes_hint),
                    isError = errors.containsKey(AddField.HASHES),
                    enabled = enabled,
                    singleLine = false,
                    textStyle = MimicText.textarea,
                    minHeight = 92.dp,
                    verticalPadding = 13.dp,
                    startPadding = 14.dp,
                    endPadding = 14.dp,
                )
                errors[AddField.HASHES]?.let { FieldError(it) }
            }
        }

        AdvancedToggle(
            expanded = rovs.advancedOpen,
            enabled = enabled,
            onToggle = { onRovsChange { it.copy(advancedOpen = !it.advancedOpen) } },
        )

        if (rovs.advancedOpen) {
            AdvancedFields(
                rovs = rovs,
                errors = errors,
                enabled = enabled,
                onRovsChange = onRovsChange,
            )
        }
    }
}

@Composable
private fun AdvancedToggle(
    expanded: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val c = mimicColors()
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(17.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .border(1.5.dp, c.line, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onToggle,
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.add_rovs_advanced),
            style = MimicText.fieldLabel,
            color = c.text,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (expanded) MimicIcons.ChevD else MimicIcons.ChevR,
            contentDescription = stringResource(R.string.add_rovs_advanced_cd),
            tint = c.muted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun AdvancedFields(
    rovs: RovsFormState,
    errors: Map<AddField, String>,
    enabled: Boolean,
    onRovsChange: ((RovsFormState) -> RovsFormState) -> Unit,
) {
    val c = mimicColors()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        OptionChips(
            label = stringResource(R.string.add_rovs_obfs_label),
            options = listOf(
                RovsObfs.AUDIO to stringResource(R.string.add_rovs_obfs_audio),
                RovsObfs.VIDEO to stringResource(R.string.add_rovs_obfs_video),
                RovsObfs.UNIFIED to stringResource(R.string.add_rovs_obfs_unified),
            ),
            selected = rovs.obfs,
            enabled = enabled,
            onSelect = { value -> onRovsChange { it.copy(obfs = value) } },
        )
        OptionChips(
            label = stringResource(R.string.add_rovs_turn_transport_label),
            options = listOf(
                RovsTurnTransport.UDP to "UDP",
                RovsTurnTransport.TCP_TLS to "TCP-TLS",
            ),
            selected = rovs.turnTransport,
            enabled = enabled,
            onSelect = { value -> onRovsChange { it.copy(turnTransport = value) } },
        )
        OptionChips(
            label = stringResource(R.string.add_rovs_srtp_label),
            options = listOf(
                RovsSrtpMode.AUTO to stringResource(R.string.add_rovs_srtp_auto),
                RovsSrtpMode.WRAP_SRTP to "Wrap-SRTP",
                RovsSrtpMode.DTLS_SRTP to "DTLS-SRTP",
            ),
            selected = rovs.srtpMode,
            enabled = enabled,
            onSelect = { value -> onRovsChange { it.copy(srtpMode = value) } },
        )
        OptionChips(
            label = stringResource(R.string.add_rovs_fingerprint_label),
            options = listOf(
                RovsFingerprint.CHROME to "Chrome",
                RovsFingerprint.FIREFOX to "Firefox",
                RovsFingerprint.SAFARI to "Safari",
                RovsFingerprint.EDGE to "Edge",
                RovsFingerprint.OPERA to "Opera",
            ),
            selected = rovs.fingerprint,
            enabled = enabled,
            onSelect = { value -> onRovsChange { it.copy(fingerprint = value) } },
        )
        OptionChips(
            label = stringResource(R.string.add_rovs_captcha_label),
            options = listOf(
                RovsCaptchaMode.AUTO to stringResource(R.string.add_rovs_captcha_auto),
                RovsCaptchaMode.WV to stringResource(R.string.add_rovs_captcha_wv),
                RovsCaptchaMode.RJS to stringResource(R.string.add_rovs_captcha_rjs),
            ),
            selected = rovs.captchaMode,
            enabled = enabled,
            onSelect = { value -> onRovsChange { it.copy(captchaMode = value) } },
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.add_rovs_client_ids_label))
            MimicTextField(
                value = rovs.clientIds,
                onValueChange = { value -> onRovsChange { it.copy(clientIds = value) } },
                placeholder = stringResource(R.string.add_rovs_client_ids_hint),
                enabled = enabled,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Next,
                ),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FieldLabel(stringResource(R.string.add_rovs_turn_host_label))
                MimicTextField(
                    value = rovs.turnHost,
                    onValueChange = { value -> onRovsChange { it.copy(turnHost = value) } },
                    placeholder = stringResource(R.string.add_rovs_turn_host_hint),
                    enabled = enabled,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                )
            }
            Column(
                modifier = Modifier.width(118.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FieldLabel(stringResource(R.string.add_rovs_turn_port_label))
                MimicTextField(
                    value = rovs.turnPort,
                    onValueChange = { value ->
                        val digits = value.filter { it.isDigit() }.take(5)
                        onRovsChange { it.copy(turnPort = digits) }
                    },
                    placeholder = stringResource(R.string.add_rovs_turn_port_hint),
                    isError = errors.containsKey(AddField.TURN_PORT),
                    enabled = enabled,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next,
                    ),
                )
            }
        }
        errors[AddField.TURN_PORT]?.let { FieldError(it) }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.add_rovs_custom_turn_ips_label))
            MimicTextField(
                value = rovs.customTurnIps,
                onValueChange = { value -> onRovsChange { it.copy(customTurnIps = value) } },
                placeholder = stringResource(R.string.add_rovs_custom_turn_ips_hint),
                enabled = enabled,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Next,
                ),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.add_rovs_domain_routing_title),
                style = MimicText.fieldLabel,
                color = c.muted,
            )
            SwitchRow(
                title = stringResource(R.string.add_rovs_domain_enabled),
                checked = rovs.domainEnabled,
                enabled = enabled,
                onChange = { value -> onRovsChange { it.copy(domainEnabled = value) } },
            )
            SwitchRow(
                title = stringResource(R.string.add_rovs_domain_whitelist),
                checked = rovs.domainWhitelist,
                enabled = enabled,
                onChange = { value -> onRovsChange { it.copy(domainWhitelist = value) } },
            )
            SwitchRow(
                title = stringResource(R.string.add_rovs_domain_exclude_ru),
                checked = rovs.domainExcludeRu,
                enabled = enabled,
                onChange = { value -> onRovsChange { it.copy(domainExcludeRu = value) } },
            )
            SwitchRow(
                title = stringResource(R.string.add_rovs_domain_template),
                checked = rovs.domainTemplate,
                enabled = enabled,
                onChange = { value -> onRovsChange { it.copy(domainTemplate = value) } },
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(stringResource(R.string.add_rovs_direct_domains_label))
                MimicTextField(
                    value = rovs.directDomains,
                    onValueChange = { value -> onRovsChange { it.copy(directDomains = value) } },
                    placeholder = stringResource(R.string.add_rovs_direct_domains_hint),
                    enabled = enabled,
                    singleLine = false,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                    ),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.add_rovs_ip_routing_title),
                style = MimicText.fieldLabel,
                color = c.muted,
            )
            SwitchRow(
                title = stringResource(R.string.add_rovs_ip_enabled),
                checked = rovs.ipEnabled,
                enabled = enabled,
                onChange = { value -> onRovsChange { it.copy(ipEnabled = value) } },
            )
            SwitchRow(
                title = stringResource(R.string.add_rovs_ip_whitelist),
                checked = rovs.ipWhitelist,
                enabled = enabled,
                onChange = { value -> onRovsChange { it.copy(ipWhitelist = value) } },
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(stringResource(R.string.add_rovs_direct_ips_label))
                MimicTextField(
                    value = rovs.directIps,
                    onValueChange = { value -> onRovsChange { it.copy(directIps = value) } },
                    placeholder = stringResource(R.string.add_rovs_direct_ips_hint),
                    enabled = enabled,
                    singleLine = false,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                    ),
                )
            }
        }
    }
}

@Composable
private fun <T> OptionChips(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(label)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            options.forEach { (value, text) ->
                OptionChip(
                    text = text,
                    selected = value == selected,
                    enabled = enabled,
                    onClick = { onSelect(value) },
                )
            }
        }
    }
}

@Composable
private fun OptionChip(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val c = mimicColors()
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.97f, enabled)
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(if (selected) c.lime else c.surface)
            .border(1.dp, if (selected) c.lime else c.line, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MimicText.chip.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) c.onLime else c.muted,
            maxLines = 1,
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
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                onClick = { onChange(!checked) },
            )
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
        MimicSwitch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
        )
    }
}
