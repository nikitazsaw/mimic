package app.mimic.vpn.ui.components

import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors

enum class MimicButtonStyle { Lime, Soft, Danger, Ghost }

@Composable
fun MimicButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: MimicButtonStyle = MimicButtonStyle.Lime,
    small: Boolean = false,
    block: Boolean = false,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    leadingIconSize: Dp = if (small) 16.dp else 17.dp,
) {
    val c = mimicColors()
    val interaction = remember { MutableInteractionSource() }
    val active = enabled && !loading
    val scale = rememberPressScale(interaction, 0.97f, active)
    val shape = RoundedCornerShape(if (block) 18.dp else if (small) 13.dp else 16.dp)
    val height = if (block) 52.dp else if (small) 40.dp else 46.dp
    val horizontalPadding = if (small) 14.dp else 18.dp
    val background = when (style) {
        MimicButtonStyle.Lime -> c.lime
        MimicButtonStyle.Soft -> c.surface2
        MimicButtonStyle.Danger -> c.coral
        MimicButtonStyle.Ghost -> Color.Transparent
    }
    val contentColor = when (style) {
        MimicButtonStyle.Lime -> c.onLime
        MimicButtonStyle.Soft -> c.text
        MimicButtonStyle.Danger -> c.onCoral
        MimicButtonStyle.Ghost -> c.muted
    }
    val textStyle = when {
        block -> MimicText.buttonBlock
        small -> MimicText.buttonSmall
        else -> MimicText.button
    }
    var base = modifier
        .height(height)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    if (block) base = base.fillMaxWidth()
    if (style == MimicButtonStyle.Lime) {
        base = base.glowShadow(c.glow, shape, elevation = if (block) 12.dp else 8.dp)
    }
    if (!active) base = base.alpha(0.45f)
    Row(
        modifier = base
            .clip(shape)
            .background(background)
            .then(if (style == MimicButtonStyle.Soft) Modifier.border(1.dp, c.line, shape) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = active,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            Spinner(size = 16.dp, color = contentColor)
            Spacer(Modifier.width(8.dp))
        } else if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(leadingIconSize),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = textStyle, color = contentColor, maxLines = 1)
    }
}

@Composable
fun MimicIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    radius: Dp = 14.dp,
    lime: Boolean = false,
    ghost: Boolean = false,
    tonal: Boolean = false,
    iconSize: Dp = 20.dp,
    tint: Color? = null,
    enabled: Boolean = true,
) {
    val c = mimicColors()
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.94f, enabled)
    val shape = RoundedCornerShape(radius)
    val background = when {
        lime -> c.lime
        ghost -> Color.Transparent
        tonal -> c.surface2
        else -> c.surface
    }
    val foreground = tint ?: when {
        lime -> c.onLime
        tonal -> c.muted
        else -> c.text
    }
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(background)
            .then(
                if (!lime && !ghost && !tonal) Modifier.border(1.dp, c.line, shape) else Modifier,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = foreground,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun Spinner(
    size: Dp = 16.dp,
    color: Color,
    strokeWidth: Dp = 2.dp,
) {
    val reduceMotion = rememberReducedMotion()
    val transition = rememberInfiniteTransition(label = "spinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Restart),
        label = "spinnerAngle",
    )
    val rotation = if (reduceMotion) 0f else angle
    Canvas(
        modifier = Modifier
            .size(size)
            .graphicsLayer { rotationZ = rotation },
    ) {
        val stroke = strokeWidth.toPx()
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(this.size.width - stroke, this.size.height - stroke),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}
