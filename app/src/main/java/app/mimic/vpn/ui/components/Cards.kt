package app.mimic.vpn.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mimic.vpn.R
import app.mimic.vpn.core.model.Profile
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.ui.data.ProfileConfig
import app.mimic.vpn.ui.data.ProfileDetails
import app.mimic.vpn.ui.model.ProtocolGlyph
import app.mimic.vpn.ui.model.softColor
import app.mimic.vpn.ui.model.tintColor
import app.mimic.vpn.ui.model.ui
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors

@Composable
fun Eyebrow(
    text: String,
    modifier: Modifier = Modifier,
    color: Color? = null,
) {
    val c = mimicColors()
    Text(
        text = text.uppercase(),
        style = MimicText.eyebrow,
        color = color ?: c.faint,
        maxLines = 1,
        modifier = modifier,
    )
}

@Composable
fun ProtocolBadge(
    protocol: Protocol,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    glyphSize: Dp = 22.dp,
) {
    val c = mimicColors()
    val info = protocol.ui()
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(if (size >= 40.dp) 13.dp else 12.dp))
            .background(info.softColor(c)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = MimicGlyphs.vector(info.glyph),
            contentDescription = null,
            tint = info.tintColor(c),
            modifier = Modifier.size(glyphSize),
        )
    }
}

@Composable
fun TagChip(
    text: String,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(),
        style = MimicText.tagChip,
        color = foreground,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(background)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
fun ValueChip(
    text: String,
    modifier: Modifier = Modifier,
) {
    val c = mimicColors()
    Text(
        text = text,
        style = MimicText.valueChip,
        color = c.muted,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(c.surface2)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
fun ProtocolCard(
    protocol: Protocol,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
) {
    val c = mimicColors()
    val info = protocol.ui()
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.98f)
    val shape = RoundedCornerShape(22.dp)
    val borderColor = if (selected) c.lime else c.line
    val label = stringResource(info.labelRes)
    val tag = stringResource(info.tagRes)
    val desc = stringResource(info.descRes)

    Box(
        modifier = modifier
            .then(if (wide) Modifier.fillMaxWidth() else Modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .softShadow(c, shape, 12.dp)
            .clip(shape)
            .drawBehind {
                drawRect(c.surface)
                if (selected) {
                    if (c.isDark) {
                        drawRect(
                            brush = Brush.linearGradient(
                                colorStops = arrayOf(
                                    0f to c.lime.copy(alpha = 0.13f),
                                    0.70f to c.lime.copy(alpha = 0.03f),
                                    1f to c.lime.copy(alpha = 0.03f),
                                ),
                                start = Offset.Zero,
                                end = Offset(size.width * 0.36f, size.height),
                            ),
                        )
                    } else {
                        drawRect(
                            brush = Brush.linearGradient(
                                colorStops = arrayOf(
                                    0f to c.limeSoft,
                                    0.72f to c.surface,
                                    1f to c.surface,
                                ),
                                start = Offset.Zero,
                                end = Offset(size.width * 0.36f, size.height),
                            ),
                        )
                    }
                }
            }
            .border(1.5.dp, borderColor, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        if (wide) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProtocolBadge(protocol, size = 40.dp, glyphSize = 22.dp)
                Spacer(Modifier.width(13.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MimicText.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = tag.uppercase(),
                        style = MimicText.protocolTag,
                        color = info.tintColor(c),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = desc,
                        style = MimicText.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.5.sp),
                        color = c.muted,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 142.dp)
                    .padding(start = 13.dp, end = 13.dp, top = 13.dp, bottom = 12.dp),
            ) {
                ProtocolBadge(protocol, size = 40.dp, glyphSize = 22.dp)
                Spacer(Modifier.height(11.dp))
                Text(
                    text = label,
                    style = MimicText.protocolName,
                    color = c.text,
                )
                Spacer(Modifier.height(7.dp))
                Text(
                    text = tag.uppercase(),
                    style = MimicText.protocolTag,
                    color = info.tintColor(c),
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = desc,
                    style = MimicText.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.5.sp),
                    color = c.muted,
                )
            }
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 11.dp, end = 11.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(c.lime),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MimicIcons.Check,
                    contentDescription = null,
                    tint = c.onLime,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
fun rememberProfileDetails(profile: Profile): ProfileDetails {
    val linkNote = stringResource(R.string.profile_link_note)
    return remember(profile.config, linkNote) { ProfileConfig.decode(profile, linkNote, linkNote) }
}

@Composable
fun ProfileRow(
    profile: Profile,
    active: Boolean,
    onActivate: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = mimicColors()
    val details = rememberProfileDetails(profile)
    val info = profile.protocol.ui()
    val shape = RoundedCornerShape(22.dp)
    val borderColor = if (active) c.lime else c.line
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.985f)
    val label = stringResource(info.labelRes)
    val activeLabel = stringResource(R.string.profiles_active_chip).uppercase()
    val moreCd = stringResource(R.string.profile_actions_cd, profile.name)
    val activateCd = stringResource(R.string.profile_make_active_cd, profile.name)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .softShadow(c, shape, 12.dp)
            .clip(shape)
            .drawBehind {
                drawRect(c.surface)
                if (active) {
                    if (c.isDark) {
                        drawRect(
                            brush = Brush.linearGradient(
                                colorStops = arrayOf(
                                    0f to c.lime.copy(alpha = 0.10f),
                                    0.62f to c.lime.copy(alpha = 0.02f),
                                    1f to c.lime.copy(alpha = 0.02f),
                                ),
                                start = Offset.Zero,
                                end = Offset(size.width * 0.33f, size.height),
                            ),
                        )
                    } else {
                        drawRect(
                            brush = Brush.linearGradient(
                                colorStops = arrayOf(
                                    0f to c.limeSoft,
                                    0.70f to c.surface,
                                    1f to c.surface,
                                ),
                                start = Offset.Zero,
                                end = Offset(size.width * 0.33f, size.height),
                            ),
                        )
                    }
                }
            }
            .border(1.5.dp, borderColor, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClickLabel = activateCd,
                        onClick = onActivate,
                    )
                    .padding(start = 13.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProtocolBadge(profile.protocol, size = 36.dp, glyphSize = 20.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = profile.name,
                        style = MimicText.profileName,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = details.hostLine,
                        style = MimicText.host,
                        color = c.faint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TagChip(
                            text = label,
                            background = info.softColor(c),
                            foreground = info.tintColor(c),
                        )
                        if (active) {
                            TagChip(
                                text = activeLabel,
                                background = c.lime,
                                foreground = c.onLime,
                            )
                        }
                        if (details.note.isNotBlank()) {
                            Text(
                                text = details.note,
                                style = MimicText.profileNote,
                                color = c.faint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClickLabel = moreCd,
                        onClick = onMore,
                    )
                    .drawBehind {
                        drawLine(
                            color = c.line,
                            start = Offset(0f, 0f),
                            end = Offset(0f, size.height),
                            strokeWidth = 1.dp.toPx(),
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MimicIcons.More,
                    contentDescription = moreCd,
                    tint = c.faint,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
fun MiniCard(
    eyebrow: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = mimicColors()
    val shape = RoundedCornerShape(22.dp)
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.98f)
    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .softShadow(c, shape, 12.dp)
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
            )
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 11.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = eyebrow.uppercase(),
                style = MimicText.eyebrow,
                color = c.faint,
                maxLines = 1,
            )
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.surface2),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MimicIcons.ChevR,
                    contentDescription = null,
                    tint = c.faint,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
fun InfoNote(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    icon: ImageVector = MimicIcons.Info,
    iconBackground: Color? = null,
    iconTint: Color? = null,
    dashed: Boolean = false,
) {
    val c = mimicColors()
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .softShadow(c, shape, 12.dp)
            .clip(shape)
            .background(c.surface)
            .then(
                if (dashed) {
                    Modifier.dashedBorder(c.line2, 1.dp, shape)
                } else {
                    Modifier.border(1.dp, c.line, shape)
                },
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(iconBackground ?: c.limeSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint ?: c.limeText,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(11.dp))
        Text(
            text = text,
            style = MimicText.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = c.muted,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun StatColumn(
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier,
    dim: Boolean = false,
    mintSub: Boolean = false,
    divider: Boolean = false,
) {
    val c = mimicColors()
    Column(
        modifier = modifier
            .then(
                if (divider) {
                    Modifier.drawBehind {
                        drawLine(
                            color = c.line,
                            start = Offset(0f, 12.dp.toPx()),
                            end = Offset(0f, size.height - 12.dp.toPx()),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                } else {
                    Modifier
                },
            )
            .padding(
                start = if (divider) 13.dp else 12.dp,
                end = 12.dp,
                top = 11.dp,
                bottom = 12.dp,
            ),
    ) {
        Text(
            text = label,
            style = MimicText.statLabel,
            color = c.faint,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            style = MimicText.statValue.copy(
                fontWeight = if (dim) androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.SemiBold,
            ),
            color = if (dim) c.faint else c.text,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = sub,
            style = MimicText.statSub,
            color = if (mintSub) c.mintText else c.faint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
