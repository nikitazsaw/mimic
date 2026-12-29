package app.mimic.vpn.ui.components

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mimic.vpn.ui.theme.MimicPalette

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

@Composable
fun rememberPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f,
    enabled: Boolean = true,
): Float {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "pressScale",
    )
    return scale
}

fun Modifier.mimicBackground(c: MimicPalette): Modifier = this.drawBehind {
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(0f to c.bg1, 1f to c.bg),
            startY = 0f,
            endY = size.height * 0.34f,
            tileMode = TileMode.Clamp,
        ),
    )
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(c.lime.copy(alpha = 0.07f), Color.Transparent),
            center = Offset(size.width, 0f),
            radius = 260.dp.toPx(),
        ),
    )
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(c.heroAqua.copy(alpha = 0.05f), Color.Transparent),
            center = Offset(0f, size.height),
            radius = 240.dp.toPx(),
        ),
    )
}

fun Modifier.dashedBorder(
    color: Color,
    width: Dp = 1.dp,
    shape: Shape = RectangleShape,
    dashOn: Dp = 5.dp,
    dashOff: Dp = 4.dp,
): Modifier = this.drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = when (outline) {
        is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
        is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
        is Outline.Generic -> outline.path
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(
            width = width.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashOn.toPx(), dashOff.toPx())),
        ),
    )
}

fun Modifier.softShadow(
    palette: MimicPalette,
    shape: Shape,
    elevation: Dp = 12.dp,
): Modifier = if (palette.isDark) {
    this
} else {
    this.shadow(
        elevation = elevation,
        shape = shape,
        ambientColor = palette.shadow,
        spotColor = palette.shadow,
    )
}

fun Modifier.glowShadow(
    glow: Color,
    shape: Shape,
    elevation: Dp = 12.dp,
): Modifier = this.shadow(
    elevation = elevation,
    shape = shape,
    clip = false,
    ambientColor = glow,
    spotColor = glow,
)
