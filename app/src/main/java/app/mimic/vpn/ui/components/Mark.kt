package app.mimic.vpn.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mimic.vpn.ui.theme.mimicColors

@Composable
fun MimicMark(
    modifier: Modifier = Modifier,
    color: Color,
    eyeColor: Color,
    eyeOpen: Float = 1f,
) {
    Box(modifier) {
        Icon(
            imageVector = MimicIcons.Octopus,
            contentDescription = null,
            tint = color,
            modifier = Modifier.fillMaxSize(),
        )
        if (eyeOpen > 0.01f) {
            Canvas(Modifier.fillMaxSize()) {
                val unit = size.width / 120f
                val eyeW = 9.2f * unit
                val eyeH = 9.2f * unit * eyeOpen
                val cy = 45.5f * unit
                drawOval(
                    color = eyeColor,
                    topLeft = Offset(49.5f * unit - eyeW / 2f, cy - eyeH / 2f),
                    size = Size(eyeW, eyeH),
                )
                drawOval(
                    color = eyeColor,
                    topLeft = Offset(70.5f * unit - eyeW / 2f, cy - eyeH / 2f),
                    size = Size(eyeW, eyeH),
                )
            }
        }
    }
}

@Composable
fun MarkChip(
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val c = mimicColors()
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.34f))
            .background(c.lime),
        contentAlignment = Alignment.Center,
    ) {
        MimicMark(
            modifier = Modifier.size(size * 0.69f),
            color = c.onLime,
            eyeColor = c.lime,
        )
    }
}

@Composable
fun OctoCircle(
    size: Dp,
    modifier: Modifier = Modifier,
    background: Color,
    markColor: Color,
    eyeColor: Color,
    border: Color? = null,
    markFraction: Float = 0.58f,
) {
    var box = modifier
        .size(size)
        .clip(CircleShape)
        .background(background)
    if (border != null) {
        box = box.border(1.dp, border, CircleShape)
    }
    Box(modifier = box, contentAlignment = Alignment.Center) {
        MimicMark(
            modifier = Modifier.size(size * markFraction),
            color = markColor,
            eyeColor = eyeColor,
        )
    }
}
