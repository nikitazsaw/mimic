package app.mimic.vpn.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.mimic.vpn.R
import app.mimic.vpn.ui.model.HomeState
import app.mimic.vpn.ui.theme.mimicColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val ShimmerLime = Color(0xFFC9F45B)
private val ShimmerAqua = Color(0xFF7EE0E0)
private val ShimmerViolet = Color(0xFFC6B6FF)

private fun shimmerColor(t: Float): Color = when {
    t < 0.32f -> lerp(ShimmerLime, ShimmerAqua, t / 0.32f)
    t < 0.66f -> lerp(ShimmerAqua, ShimmerViolet, (t - 0.32f) / 0.34f)
    else -> lerp(ShimmerViolet, ShimmerLime, (t - 0.66f) / 0.34f)
}

@Composable
fun ConnectOrb(
    state: HomeState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = mimicColors()
    val reduceMotion = rememberReducedMotion()
    val transition = rememberInfiniteTransition(label = "orb")

    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1050, easing = LinearEasing), RepeatMode.Restart),
        label = "orbRotation",
    )
    val shimmer by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2100, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "orbShimmer",
    )
    val halo by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2800, easing = LinearEasing), RepeatMode.Restart),
        label = "orbHalo",
    )

    val shake = remember { Animatable(0f) }
    LaunchedEffect(state, reduceMotion) {
        if (state == HomeState.ERROR && !reduceMotion) {
            shake.snapTo(0f)
            shake.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 420
                    -2f at 42
                    4f at 84
                    -6f at 126
                    6f at 168
                    -6f at 210
                    6f at 252
                    -6f at 294
                    4f at 336
                    -2f at 378
                    0f at 420
                },
            )
        } else {
            shake.snapTo(0f)
        }
    }

    val eyeAnim = remember { Animatable(1f) }
    LaunchedEffect(state, reduceMotion) {
        if (state == HomeState.CONNECTED && !reduceMotion) {
            eyeAnim.snapTo(1f)
            while (isActive) {
                delay(4370)
                eyeAnim.animateTo(0.12f, tween(70))
                eyeAnim.animateTo(1f, tween(70))
            }
        } else {
            eyeAnim.snapTo(1f)
        }
    }

    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.955f, state != HomeState.EMPTY)

    val orbBackground = when (state) {
        HomeState.EMPTY, HomeState.IDLE, HomeState.CONNECTING -> c.surface2
        HomeState.CONNECTED -> c.lime
        HomeState.ERROR -> c.coralSoft
    }
    val orbBorder = when (state) {
        HomeState.EMPTY, HomeState.IDLE -> c.line
        HomeState.CONNECTING -> c.line2
        HomeState.CONNECTED -> c.lime
        HomeState.ERROR -> Color.Transparent
    }
    val octoColor = when (state) {
        HomeState.EMPTY, HomeState.IDLE -> c.octoIdle
        HomeState.CONNECTING -> shimmerColor(if (reduceMotion) 0f else shimmer)
        HomeState.CONNECTED -> c.onLime
        HomeState.ERROR -> c.coral
    }
    val trackColor = when (state) {
        HomeState.CONNECTED -> c.lime.copy(alpha = 0.28f)
        HomeState.ERROR -> c.coral.copy(alpha = 0.25f)
        else -> c.track
    }
    val labelRes = when (state) {
        HomeState.EMPTY -> R.string.home_orb_disabled
        HomeState.IDLE -> R.string.home_orb_connect
        HomeState.CONNECTING -> R.string.home_orb_cancel
        HomeState.CONNECTED -> R.string.home_orb_disconnect
        HomeState.ERROR -> R.string.home_orb_retry
    }
    val label = stringResource(labelRes)
    val density = LocalDensity.current
    val shakePx = with(density) { shake.value.dp.toPx() }

    Box(
        modifier = modifier
            .size(192.dp)
            .graphicsLayer { translationX = shakePx },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val unit = size.minDimension / 192f
            val center = Offset(size.width / 2f, size.height / 2f)

            if (state == HomeState.CONNECTED && !reduceMotion) {
                val t = halo
                if (t < 1f) {
                    drawCircle(
                        color = c.lime.copy(alpha = 0.55f * (1f - t)),
                        radius = 88f * unit * (1f + 0.13f * t),
                        center = center,
                        style = Stroke(width = 2f * unit),
                    )
                }
            }

            drawCircle(
                color = trackColor,
                radius = 88f * unit,
                center = center,
                style = Stroke(width = 5f * unit),
            )

            if (state == HomeState.IDLE || state == HomeState.EMPTY) {
                drawCircle(
                    color = c.line2.copy(alpha = 0.9f),
                    radius = 95f * unit,
                    center = center,
                    style = Stroke(
                        width = 2.5f * unit,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(1f * unit, 8f * unit),
                            0f,
                        ),
                    ),
                )
            }

            when (state) {
                HomeState.CONNECTING -> {
                    val radius = 88f * unit
                    drawArc(
                        color = c.lime,
                        startAngle = (if (reduceMotion) 0f else rotation) - 90f,
                        sweepAngle = 104f / 553f * 360f,
                        useCenter = false,
                        topLeft = Offset(center.x - radius, center.y - radius),
                        size = Size(radius * 2f, radius * 2f),
                        style = Stroke(width = 5.5f * unit, cap = StrokeCap.Round),
                    )
                }
                HomeState.CONNECTED -> drawCircle(
                    color = c.lime,
                    radius = 88f * unit,
                    center = center,
                    style = Stroke(width = 5.5f * unit),
                )
                HomeState.ERROR -> drawCircle(
                    color = c.coral,
                    radius = 88f * unit,
                    center = center,
                    style = Stroke(width = 5.5f * unit),
                )
                else -> Unit
            }
        }

        Box(
            modifier = Modifier
                .size(156.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .then(
                    if (state == HomeState.CONNECTED) {
                        Modifier.glowShadow(c.glow, CircleShape, elevation = 18.dp)
                    } else {
                        Modifier
                    },
                )
                .clip(CircleShape)
                .background(orbBackground)
                .border(1.dp, orbBorder, CircleShape)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = state != HomeState.EMPTY,
                    role = Role.Button,
                    onClick = onClick,
                )
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            MimicMark(
                modifier = Modifier.size(84.dp),
                color = octoColor,
                eyeColor = orbBackground,
                eyeOpen = eyeAnim.value,
            )
        }

        AnimatedVisibility(
            visible = state == HomeState.CONNECTED,
            enter = scaleIn(
                animationSpec = spring(dampingRatio = 0.5f, stiffness = 380f),
                initialScale = 0.4f,
            ) + fadeIn(tween(160)),
            exit = scaleOut(tween(120), targetScale = 0.4f) + fadeOut(tween(120)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 8.dp, bottom = 12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(c.heroB),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(c.onLime),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MimicIcons.Check,
                        contentDescription = null,
                        tint = c.lime,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
