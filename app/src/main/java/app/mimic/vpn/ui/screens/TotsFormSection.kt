package app.mimic.vpn.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.mimic.vpn.R
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.ui.AddField
import app.mimic.vpn.ui.AddFormState
import app.mimic.vpn.ui.components.MimicButton
import app.mimic.vpn.ui.components.MimicButtonStyle
import app.mimic.vpn.ui.components.MimicIconButton
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.components.MimicSegmented
import app.mimic.vpn.ui.components.MimicTextField
import app.mimic.vpn.ui.components.SegmentItem
import app.mimic.vpn.ui.data.TotsFormState
import app.mimic.vpn.ui.data.TotsWorkspaceMode
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors

/**
 * Поля профиля ToTS: пароль, порты, device_id, MTU и данные выбранного
 * варианта (аккаунты ВБ Чата либо провайдеры VK Workspace / MAX с привязкой MAX).
 */
@Composable
internal fun TotsFormSection(
    protocol: Protocol,
    form: AddFormState,
    maxGroupId: String?,
    wbSessionUserId: String?,
    onSecretChange: (String) -> Unit,
    onToggleSecret: () -> Unit,
    onTotsChange: ((TotsFormState) -> TotsFormState) -> Unit,
    onOpenMaxBinding: () -> Unit,
    onOpenWbLogin: () -> Unit,
    onSubmit: () -> Unit,
) {
    val c = mimicColors()
    val tots = form.tots
    val errors = form.fieldErrors
    val enabled = !form.busy
    val isWb = protocol == Protocol.TOTS_VB_CHAT

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.add_tots_password_label), required = true)
            MimicTextField(
                value = form.secret,
                onValueChange = onSecretChange,
                placeholder = stringResource(R.string.add_vpn_password_hint),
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

        if (isWb) {
            WbChatFields(
                tots = tots,
                errors = errors,
                wbSessionUserId = wbSessionUserId,
                enabled = enabled,
                onTotsChange = onTotsChange,
                onOpenWbLogin = onOpenWbLogin,
            )
        } else {
            WorkspaceMaxFields(
                tots = tots,
                errors = errors,
                maxGroupId = maxGroupId,
                enabled = enabled,
                onTotsChange = onTotsChange,
                onOpenMaxBinding = onOpenMaxBinding,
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
                FieldLabel(stringResource(R.string.add_tots_webrtc_port_label), required = true)
                MimicTextField(
                    value = tots.webrtcPort,
                    onValueChange = { value ->
                        val digits = value.filter { it.isDigit() }.take(5)
                        onTotsChange { it.copy(webrtcPort = digits) }
                    },
                    placeholder = stringResource(R.string.add_tots_webrtc_port_hint),
                    isError = errors.containsKey(AddField.WEBRTC_PORT),
                    enabled = enabled,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next,
                    ),
                )
                errors[AddField.WEBRTC_PORT]?.let { FieldError(it) }
            }
            Column(
                modifier = Modifier.width(118.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FieldLabel(stringResource(R.string.add_tots_mtu_label), required = true)
                MimicTextField(
                    value = tots.mtu,
                    onValueChange = { value ->
                        val digits = value.filter { it.isDigit() }.take(4)
                        onTotsChange { it.copy(mtu = digits) }
                    },
                    placeholder = stringResource(R.string.add_tots_mtu_hint),
                    isError = errors.containsKey(AddField.MTU),
                    enabled = enabled,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next,
                    ),
                )
                errors[AddField.MTU]?.let { FieldError(it) }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.add_tots_device_id_label), required = true)
            MimicTextField(
                value = tots.deviceId,
                onValueChange = { value -> onTotsChange { it.copy(deviceId = value.trim()) } },
                placeholder = stringResource(R.string.add_tots_device_id_hint),
                isError = errors.containsKey(AddField.DEVICE_ID),
                enabled = enabled,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            )
            errors[AddField.DEVICE_ID]?.let { FieldError(it) }
            Text(
                text = stringResource(R.string.add_tots_device_id_help),
                style = MimicText.hint,
                color = c.faint,
            )
        }
    }
}

@Composable
private fun WbChatFields(
    tots: TotsFormState,
    errors: Map<AddField, String>,
    wbSessionUserId: String?,
    enabled: Boolean,
    onTotsChange: ((TotsFormState) -> TotsFormState) -> Unit,
    onOpenWbLogin: () -> Unit,
) {
    val c = mimicColors()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(stringResource(R.string.add_tots_wb_client_label), required = true)
        MimicTextField(
            value = tots.wbClientUserId,
            onValueChange = { value -> onTotsChange { it.copy(wbClientUserId = value.trim()) } },
            placeholder = stringResource(R.string.add_tots_wb_client_hint),
            isError = errors.containsKey(AddField.TOTS_WB_CLIENT),
            enabled = enabled,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Next,
            ),
        )
        errors[AddField.TOTS_WB_CLIENT]?.let { FieldError(it) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(stringResource(R.string.add_tots_wb_server_label), required = true)
        MimicTextField(
            value = tots.wbServerUserId,
            onValueChange = { value -> onTotsChange { it.copy(wbServerUserId = value.trim()) } },
            placeholder = stringResource(R.string.add_tots_wb_server_hint),
            isError = errors.containsKey(AddField.TOTS_WB_SERVER),
            enabled = enabled,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Next,
            ),
        )
        errors[AddField.TOTS_WB_SERVER]?.let { FieldError(it) }
        Text(
            text = stringResource(R.string.add_tots_wb_hint),
            style = MimicText.hint,
            color = c.faint,
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            val saved = wbSessionUserId?.takeIf { it.isNotBlank() }
            Text(
                text = if (saved != null) {
                    stringResource(R.string.tots_wb_status_saved, saved)
                } else {
                    stringResource(R.string.add_tots_wb_no_session)
                },
                style = MimicText.hint,
                color = c.muted,
            )
        }
        Spacer(Modifier.width(10.dp))
        MimicButton(
            text = stringResource(R.string.tots_wb_action),
            onClick = onOpenWbLogin,
            style = MimicButtonStyle.Soft,
            small = true,
            enabled = enabled,
        )
    }
}

@Composable
private fun WorkspaceMaxFields(
    tots: TotsFormState,
    errors: Map<AddField, String>,
    maxGroupId: String?,
    enabled: Boolean,
    onTotsChange: ((TotsFormState) -> TotsFormState) -> Unit,
    onOpenMaxBinding: () -> Unit,
) {
    val c = mimicColors()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(stringResource(R.string.add_tots_mode_label), required = true)
        MimicSegmented(
            items = listOf(
                SegmentItem(
                    TotsWorkspaceMode.WORKSPACE.name,
                    stringResource(R.string.add_tots_mode_workspace),
                ),
                SegmentItem(
                    TotsWorkspaceMode.WORKSPACE_MAX.name,
                    stringResource(R.string.add_tots_mode_workspace_max),
                ),
                SegmentItem(
                    TotsWorkspaceMode.MAX.name,
                    stringResource(R.string.add_tots_mode_max),
                ),
            ),
            selectedKey = tots.workspaceMode.name,
            onSelect = { key ->
                val mode = TotsWorkspaceMode.valueOf(key)
                onTotsChange { it.copy(workspaceMode = mode) }
            },
            enabled = enabled,
        )
        Text(
            text = stringResource(
                when (tots.workspaceMode) {
                    TotsWorkspaceMode.WORKSPACE -> R.string.add_tots_mode_hint_workspace
                    TotsWorkspaceMode.WORKSPACE_MAX -> R.string.add_tots_mode_hint_workspace_max
                    TotsWorkspaceMode.MAX -> R.string.add_tots_mode_hint_max
                },
            ),
            style = MimicText.hint,
            color = c.faint,
        )
    }
    if (tots.workspaceMode != TotsWorkspaceMode.WORKSPACE) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.add_tots_max_label),
                        style = MimicText.fieldLabel,
                        color = c.muted,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = maxGroupId?.let { stringResource(R.string.tots_max_bound_status, it) }
                            ?: stringResource(R.string.tots_max_unbound_status),
                        style = MimicText.hint,
                        color = if (maxGroupId != null) c.muted else c.coralText,
                    )
                }
                Spacer(Modifier.width(10.dp))
                MimicButton(
                    text = stringResource(R.string.tots_max_action),
                    onClick = onOpenMaxBinding,
                    style = MimicButtonStyle.Soft,
                    small = true,
                    enabled = enabled,
                )
            }
            errors[AddField.TOTS_MAX]?.let { FieldError(it) }
        }
    }
}
