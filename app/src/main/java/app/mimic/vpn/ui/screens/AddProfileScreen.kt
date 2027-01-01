package app.mimic.vpn.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.mimic.vpn.R
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.ui.AddField
import app.mimic.vpn.ui.AddFormState
import app.mimic.vpn.ui.AddTab
import app.mimic.vpn.ui.BusyKind
import app.mimic.vpn.ui.MimicUiState
import app.mimic.vpn.ui.components.MimicButton
import app.mimic.vpn.ui.components.MimicButtonStyle
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.components.MimicIconButton
import app.mimic.vpn.ui.components.MimicSegmented
import app.mimic.vpn.ui.components.MimicTextField
import app.mimic.vpn.ui.components.ProtocolBadge
import app.mimic.vpn.ui.components.QrArt
import app.mimic.vpn.ui.components.SegmentItem
import app.mimic.vpn.ui.components.SegmentVariant
import app.mimic.vpn.ui.components.Spinner
import app.mimic.vpn.ui.components.rememberPressScale
import app.mimic.vpn.ui.components.rememberReducedMotion
import app.mimic.vpn.ui.data.RovsFormState
import app.mimic.vpn.ui.data.TotsFormMapper
import app.mimic.vpn.ui.data.TotsFormState
import app.mimic.vpn.ui.data.VpnFormState
import app.mimic.vpn.ui.data.VpnFormMapper
import app.mimic.vpn.ui.model.ui
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors

@Composable
fun AddProfileScreen(
    uiState: MimicUiState,
    onBack: () -> Unit,
    onTabSelect: (AddTab) -> Unit,
    onLinkChange: (String) -> Unit,
    onPasteLink: () -> Unit,
    onSubmitLink: () -> Unit,
    onPasteFromQr: () -> Unit,
    onSimulateQr: () -> Unit,
    onNameChange: (String) -> Unit,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onSecretChange: (String) -> Unit,
    onToggleSecret: () -> Unit,
    onRovsChange: ((RovsFormState) -> RovsFormState) -> Unit,
    onVpnChange: ((VpnFormState) -> VpnFormState) -> Unit,
    onTotsChange: ((TotsFormState) -> TotsFormState) -> Unit,
    onOpenMaxBinding: () -> Unit,
    onOpenWbLogin: () -> Unit,
    onOpenProtocolSheet: () -> Unit,
    onSubmitManual: () -> Unit,
) {
    val c = mimicColors()
    val form = uiState.addForm
    val editing = form.editing
    val tab = if (editing) AddTab.MANUAL else form.tab

    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(bottom = 14.dp),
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
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(if (editing) R.string.add_title_edit else R.string.add_title_new),
                style = MimicText.topTitle,
                color = c.text,
            )
        }

        if (!editing) {
            MimicSegmented(
                items = listOf(
                    SegmentItem(AddTab.LINK.name, stringResource(R.string.add_tab_link), MimicIcons.Link),
                    SegmentItem(AddTab.QR.name, stringResource(R.string.add_tab_qr), MimicIcons.Qr),
                    SegmentItem(AddTab.MANUAL.name, stringResource(R.string.add_tab_manual), MimicIcons.Edit),
                ),
                selectedKey = tab.name,
                onSelect = { key -> onTabSelect(AddTab.valueOf(key)) },
                modifier = Modifier.padding(horizontal = 20.dp),
                variant = SegmentVariant.Method,
                enabled = !form.busy && !form.qrScanning,
            )
            Spacer(Modifier.height(16.dp))
        } else {
            Spacer(Modifier.height(4.dp))
        }

        when (tab) {
            AddTab.LINK -> LinkTab(
                form = form,
                onLinkChange = onLinkChange,
                onPasteLink = onPasteLink,
                onSubmitLink = onSubmitLink,
            )
            AddTab.QR -> QrTab(
                form = form,
                onSimulateQr = onSimulateQr,
                onPasteFromQr = onPasteFromQr,
            )
            AddTab.MANUAL -> ManualTab(
                form = form,
                maxGroupId = uiState.totsMaxGroupId,
                wbSessionUserId = uiState.totsWbSessionUserId,
                onNameChange = onNameChange,
                onHostChange = onHostChange,
                onPortChange = onPortChange,
                onSecretChange = onSecretChange,
                onToggleSecret = onToggleSecret,
                onRovsChange = onRovsChange,
                onVpnChange = onVpnChange,
                onTotsChange = onTotsChange,
                onOpenMaxBinding = onOpenMaxBinding,
                onOpenWbLogin = onOpenWbLogin,
                onOpenProtocolSheet = onOpenProtocolSheet,
                onSubmitManual = onSubmitManual,
            )
        }
    }
}

@Composable
private fun LinkTab(
    form: AddFormState,
    onLinkChange: (String) -> Unit,
    onPasteLink: () -> Unit,
    onSubmitLink: () -> Unit,
) {
    val c = mimicColors()
    val hintPrefix = stringResource(R.string.add_link_hint_prefix)
    val hintSchemes = stringResource(R.string.add_link_hint_schemes)
    val hintAnd = stringResource(R.string.add_link_hint_and)
    val hintLast = stringResource(R.string.add_link_hint_last)
    val hintDot = stringResource(R.string.add_link_hint_dot)
    val hint = buildAnnotatedString {
        withStyle(SpanStyle(color = c.faint)) { append(hintPrefix) }
        withStyle(SpanStyle(color = c.muted, fontWeight = FontWeight.SemiBold)) { append(hintSchemes) }
        withStyle(SpanStyle(color = c.faint)) { append(hintAnd) }
        withStyle(SpanStyle(color = c.muted, fontWeight = FontWeight.SemiBold)) { append(hintLast) }
        withStyle(SpanStyle(color = c.faint)) { append(hintDot) }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.add_link_label),
                style = MimicText.fieldLabel,
                color = c.muted,
            )
            MimicTextField(
                value = form.link,
                onValueChange = onLinkChange,
                placeholder = stringResource(R.string.add_link_placeholder),
                isError = form.linkError != null,
                enabled = !form.busy,
                singleLine = false,
                textStyle = MimicText.textarea,
                minHeight = 92.dp,
                verticalPadding = 13.dp,
                startPadding = 14.dp,
                endPadding = 46.dp,
                trailingIcon = {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                    ) {
                        MimicIconButton(
                            icon = MimicIcons.Copy,
                            contentDescription = stringResource(R.string.add_link_paste_cd),
                            onClick = onPasteLink,
                            size = 36.dp,
                            radius = 11.dp,
                            tonal = true,
                            iconSize = 18.dp,
                            enabled = !form.busy,
                        )
                    }
                },
            )
            if (form.linkError != null) {
                FieldError(form.linkError)
            }
        }
        Text(
            text = hint,
            style = MimicText.hint,
            color = c.faint,
        )
        MimicButton(
            text = stringResource(if (form.busy) R.string.add_submitting else R.string.add_submit),
            onClick = onSubmitLink,
            block = true,
            loading = form.busy,
            enabled = !form.busy,
        )
    }
}

@Composable
private fun QrTab(
    form: AddFormState,
    onSimulateQr: () -> Unit,
    onPasteFromQr: () -> Unit,
) {
    val c = mimicColors()
    val scanning = form.qrScanning
    val reduceMotion = rememberReducedMotion()
    val transition = rememberInfiniteTransition(label = "qrScan")
    val scanProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (scanning) 850 else 2400,
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "scanProgress",
    )
    val scanFraction = if (reduceMotion) 0.5f else scanProgress
    val qrViewCd = stringResource(R.string.add_qr_view_cd)
    val shape = RoundedCornerShape(30.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(236.dp)
                    .clip(shape)
                    .background(c.surface)
                    .border(1.5.dp, c.line, shape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = !scanning && !form.busy,
                        role = Role.Button,
                        onClick = onSimulateQr,
                    )
                    .semantics { contentDescription = qrViewCd },
            ) {
                QrArt(
                    color = c.text.copy(alpha = if (scanning) 0.14f else 0.42f),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(189.dp),
                )
                QrCorners(modifier = Modifier.matchParentSize())
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = (26f + 180f * scanFraction).dp)
                        .padding(horizontal = 20.dp)
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, c.lime, Color.Transparent),
                            ),
                        ),
                )
                if (scanning) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(c.surface.copy(alpha = 0.72f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Spinner(size = 22.dp, color = c.text, strokeWidth = 2.5.dp)
                            Text(
                                text = stringResource(R.string.add_qr_recognizing),
                                style = MimicText.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = c.text,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(
                    if (scanning) R.string.add_qr_scanning_title else R.string.add_qr_title,
                ),
                style = MimicText.qrTitle,
                color = c.text,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = stringResource(R.string.add_qr_text),
                style = MimicText.bodySmall,
                color = c.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 270.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MimicButton(
                text = stringResource(if (scanning) R.string.add_qr_scanning else R.string.add_qr_simulate),
                onClick = onSimulateQr,
                block = true,
                loading = scanning,
                enabled = !scanning && !form.busy,
            )
            MimicButton(
                text = stringResource(R.string.add_qr_paste),
                onClick = onPasteFromQr,
                style = MimicButtonStyle.Ghost,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun QrCorners(modifier: Modifier = Modifier) {
    val c = mimicColors()
    Canvas(modifier) {
        val inset = 14.dp.toPx()
        val len = 26.dp.toPx()
        val radius = 10.dp.toPx()
        val stroke = Stroke(
            width = 3.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        data class Corner(val left: Boolean, val top: Boolean)
        val corners = listOf(
            Corner(left = true, top = true),
            Corner(left = false, top = true),
            Corner(left = true, top = false),
            Corner(left = false, top = false),
        )
        corners.forEach { corner ->
            val x0 = if (corner.left) inset else size.width - inset
            val x1 = if (corner.left) inset + len else size.width - inset - len
            val y0 = if (corner.top) inset else size.height - inset
            val y1 = if (corner.top) inset + len else size.height - inset - len
            val dx = if (corner.left) radius else -radius
            val dy = if (corner.top) radius else -radius
            val path = Path()
            path.moveTo(x0, y1)
            path.lineTo(x0, y0 + dy)
            path.quadraticTo(x0, y0, x0 + dx, y0)
            path.lineTo(x1, y0)
            drawPath(path = path, color = c.lime, style = stroke)
        }
    }
}

@Composable
private fun ManualTab(
    form: AddFormState,
    maxGroupId: String?,
    wbSessionUserId: String?,
    onNameChange: (String) -> Unit,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onSecretChange: (String) -> Unit,
    onToggleSecret: () -> Unit,
    onRovsChange: ((RovsFormState) -> RovsFormState) -> Unit,
    onVpnChange: ((VpnFormState) -> VpnFormState) -> Unit,
    onTotsChange: ((TotsFormState) -> TotsFormState) -> Unit,
    onOpenMaxBinding: () -> Unit,
    onOpenWbLogin: () -> Unit,
    onOpenProtocolSheet: () -> Unit,
    onSubmitManual: () -> Unit,
) {
    val c = mimicColors()
    val errors = form.fieldErrors
    val isTots = TotsFormMapper.supports(form.protocol)
    val submitLabel = when {
        form.busy && form.busyKind == BusyKind.SAVING -> stringResource(R.string.add_saving)
        form.busy -> stringResource(R.string.add_submitting)
        form.editing -> stringResource(R.string.add_save)
        else -> stringResource(R.string.add_submit)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.add_field_name_label), required = true)
            MimicTextField(
                value = form.name,
                onValueChange = onNameChange,
                placeholder = stringResource(R.string.add_field_name_hint),
                isError = errors.containsKey(AddField.NAME),
                enabled = !form.busy,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onDone = { onSubmitManual() }),
            )
            errors[AddField.NAME]?.let { FieldError(it) }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(stringResource(R.string.add_field_protocol_label), required = true)
            ProtocolSelectRow(
                protocol = form.protocol,
                onClick = onOpenProtocolSheet,
                enabled = !form.busy,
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
                FieldLabel(
                    stringResource(
                        if (form.protocol == Protocol.SOAR) {
                            R.string.add_vpn_soar_domain_label
                        } else {
                            R.string.add_field_host_label
                        },
                    ),
                    required = true,
                )
                MimicTextField(
                    value = form.host,
                    onValueChange = onHostChange,
                    placeholder = stringResource(
                        if (isTots) R.string.add_tots_peer_hint else R.string.add_field_host_hint,
                    ),
                    isError = errors.containsKey(AddField.HOST),
                    enabled = !form.busy,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onSubmitManual() }),
                )
                errors[AddField.HOST]?.let { FieldError(it) }
            }
            if (form.protocol != Protocol.SOAR) {
                Column(
                    modifier = Modifier.width(102.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FieldLabel(
                        stringResource(
                            if (isTots) R.string.add_tots_turn_port_label else R.string.add_field_port_label,
                        ),
                        required = true,
                    )
                    MimicTextField(
                        value = form.port,
                        onValueChange = onPortChange,
                        placeholder = stringResource(
                            when {
                                isTots -> R.string.add_tots_turn_port_hint
                                form.protocol == Protocol.ROVS -> R.string.add_rovs_port_hint
                                else -> R.string.add_field_port_hint
                            },
                        ),
                        isError = errors.containsKey(AddField.PORT),
                        enabled = !form.busy,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { onSubmitManual() }),
                    )
                    errors[AddField.PORT]?.let { FieldError(it) }
                }
            }
        }

        if (form.protocol == Protocol.ROVS) {
            RovsFormSection(
                form = form,
                onSecretChange = onSecretChange,
                onToggleSecret = onToggleSecret,
                onRovsChange = onRovsChange,
                onSubmit = onSubmitManual,
            )
        } else if (TotsFormMapper.supports(form.protocol)) {
            TotsFormSection(
                protocol = form.protocol,
                form = form,
                maxGroupId = maxGroupId,
                wbSessionUserId = wbSessionUserId,
                onSecretChange = onSecretChange,
                onToggleSecret = onToggleSecret,
                onTotsChange = onTotsChange,
                onOpenMaxBinding = onOpenMaxBinding,
                onOpenWbLogin = onOpenWbLogin,
                onSubmit = onSubmitManual,
            )
        } else if (VpnFormMapper.supportsForm(form.protocol)) {
            VpnFormSection(
                protocol = form.protocol,
                form = form,
                onSecretChange = onSecretChange,
                onToggleSecret = onToggleSecret,
                onVpnChange = onVpnChange,
                onSubmit = onSubmitManual,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.add_field_secret_label),
                        style = MimicText.fieldLabel,
                        color = c.muted,
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.add_field_secret_optional),
                        style = MimicText.fieldLabel.copy(fontWeight = FontWeight.Normal),
                        color = c.faint,
                    )
                }
                MimicTextField(
                    value = form.secret,
                    onValueChange = onSecretChange,
                    placeholder = stringResource(R.string.add_field_secret_hint),
                    enabled = !form.busy,
                    singleLine = true,
                    endPadding = 50.dp,
                    visualTransformation = if (form.showSecret) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onSubmitManual() }),
                    trailingIcon = {
                        Box(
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
            }
        }

        MimicButton(
            text = submitLabel,
            onClick = onSubmitManual,
            block = true,
            loading = form.busy,
            enabled = !form.busy,
        )
    }
}

@Composable
internal fun FieldLabel(text: String, required: Boolean = false) {
    val c = mimicColors()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = text, style = MimicText.fieldLabel, color = c.muted)
        if (required) {
            Spacer(Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.add_required_mark),
                style = MimicText.fieldLabel,
                color = c.coralText,
            )
        }
    }
}

@Composable
internal fun FieldError(text: String) {
    val c = mimicColors()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = MimicIcons.Alert,
            contentDescription = null,
            tint = c.coralText,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = text,
            style = MimicText.errorText,
            color = c.coralText,
        )
    }
}

@Composable
private fun ProtocolSelectRow(
    protocol: Protocol,
    onClick: () -> Unit,
    enabled: Boolean,
) {
    val c = mimicColors()
    val info = protocol.ui()
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.98f, enabled)
    val shape = RoundedCornerShape(17.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(c.surface)
            .border(1.5.dp, c.line, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(start = 10.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProtocolBadge(protocol, size = 36.dp, glyphSize = 20.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(info.labelRes),
                style = MimicText.input.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = stringResource(info.tagRes).uppercase(),
                style = MimicText.miniSub.copy(letterSpacing = 0.05.em),
                color = c.faint,
                maxLines = 1,
            )
        }
        Icon(
            imageVector = MimicIcons.ChevD,
            contentDescription = null,
            tint = c.muted,
            modifier = Modifier.size(18.dp),
        )
    }
}
