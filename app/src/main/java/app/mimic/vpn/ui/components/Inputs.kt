package app.mimic.vpn.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors

@Composable
fun MimicTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    isError: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    textStyle: TextStyle = MimicText.input,
    minHeight: Dp = 48.dp,
    verticalPadding: Dp = 13.dp,
    startPadding: Dp = 14.dp,
    endPadding: Dp = 14.dp,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable BoxScope.() -> Unit)? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
) {
    val c = mimicColors()
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(17.dp)
    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> c.coral
            focused -> c.lime
            else -> c.line
        },
        animationSpec = tween(150),
        label = "inputBorder",
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                if (focused != state.isFocused) {
                    focused = state.isFocused
                    onFocusChanged?.invoke(state.isFocused)
                }
            },
        enabled = enabled,
        textStyle = textStyle.copy(color = c.text),
        singleLine = singleLine,
        maxLines = if (singleLine) 1 else 8,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        cursorBrush = SolidColor(c.lime),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = minHeight)
                    .clip(shape)
                    .background(c.surface)
                    .border(1.5.dp, borderColor, shape),
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = startPadding,
                            end = endPadding,
                            top = verticalPadding,
                            bottom = verticalPadding,
                        ),
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = textStyle.copy(color = c.faint),
                            maxLines = if (singleLine) 1 else 3,
                        )
                    }
                    inner()
                }
                trailingIcon?.invoke(this)
            }
        },
    )
}

@Composable
fun MimicSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = mimicColors()
    val interaction = remember { MutableInteractionSource() }
    val trackColor by animateColorAsState(
        targetValue = if (checked) c.lime else c.surface3,
        animationSpec = tween(200),
        label = "switchTrack",
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) c.lime else c.line,
        animationSpec = tween(200),
        label = "switchBorder",
    )
    val knobColor by animateColorAsState(
        targetValue = if (checked) c.onLime else c.faint,
        animationSpec = tween(200),
        label = "switchKnob",
    )
    val knobOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 4.dp,
        animationSpec = spring(
            dampingRatio = 0.65f,
            stiffness = Spring.StiffnessMediumLow * 2f,
        ),
        label = "switchOffset",
    )
    val shape = RoundedCornerShape(999.dp)
    val toggleModifier = if (onCheckedChange != null) {
        Modifier.toggleable(
            value = checked,
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        )
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .size(width = 46.dp, height = 28.dp)
            .clip(shape)
            .background(trackColor)
            .border(1.dp, borderColor, shape)
            .then(toggleModifier),
    ) {
        Box(
            modifier = Modifier
                .offset(x = knobOffset, y = 4.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(knobColor),
        )
    }
}

@Composable
fun MimicSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    clearContentDescription: String = "",
) {
    val c = mimicColors()
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val borderColor by animateColorAsState(
        targetValue = if (focused) c.line2 else c.line,
        animationSpec = tween(150),
        label = "searchBorder",
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .onFocusChanged { focused = it.isFocused },
        textStyle = MimicText.input.copy(fontSize = 14.sp, color = c.text),
        singleLine = true,
        cursorBrush = SolidColor(c.lime),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(c.surface)
                    .border(1.dp, borderColor, shape),
                contentAlignment = Alignment.CenterStart,
            ) {
                Icon(
                    imageVector = MimicIcons.Search,
                    contentDescription = null,
                    tint = c.faint,
                    modifier = Modifier
                        .padding(start = 13.dp)
                        .size(18.dp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 40.dp, end = 40.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MimicText.input.copy(fontSize = 14.sp, color = c.faint),
                            maxLines = 1,
                        )
                    }
                    inner()
                }
                if (value.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 6.dp),
                    ) {
                        MimicIconButton(
                            icon = MimicIcons.Close,
                            contentDescription = clearContentDescription,
                            onClick = { onValueChange("") },
                            size = 34.dp,
                            radius = 11.dp,
                            ghost = true,
                            iconSize = 17.dp,
                            tint = c.muted,
                        )
                    }
                }
            }
        },
    )
}

@Composable
fun MimicFilterChip(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = mimicColors()
    val interaction = remember { MutableInteractionSource() }
    val background by animateColorAsState(
        targetValue = if (selected) c.lime else c.surface,
        animationSpec = tween(150),
        label = "chipBg",
    )
    val foreground by animateColorAsState(
        targetValue = if (selected) c.onLime else c.muted,
        animationSpec = tween(150),
        label = "chipFg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) c.lime else c.line,
        animationSpec = tween(150),
        label = "chipBorder",
    )
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(shape)
            .background(background)
            .border(1.dp, borderColor, shape)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MimicText.chip.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = foreground,
            maxLines = 1,
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = count.toString(),
            style = MimicText.valueChip.copy(fontSize = 10.sp),
            color = foreground.copy(alpha = if (selected) 0.75f else 0.7f),
            maxLines = 1,
        )
    }
}

data class SegmentItem(
    val key: String,
    val label: String,
    val icon: ImageVector? = null,
)

enum class SegmentVariant { Method, Theme }

@Composable
fun MimicSegmented(
    items: List<SegmentItem>,
    selectedKey: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    variant: SegmentVariant = SegmentVariant.Method,
    enabled: Boolean = true,
) {
    val c = mimicColors()
    val shape = RoundedCornerShape(if (variant == SegmentVariant.Method) 17.dp else 15.dp)
    val background = if (variant == SegmentVariant.Method) c.surface else c.surface2
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .then(
                if (variant == SegmentVariant.Method) Modifier.border(1.dp, c.line, shape) else Modifier,
            )
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(if (variant == SegmentVariant.Method) 3.dp else 4.dp),
    ) {
        items.forEach { item ->
            key(item.key) {
                SegmentCell(
                    item = item,
                    selected = item.key == selectedKey,
                    variant = variant,
                    enabled = enabled,
                    onClick = { onSelect(item.key) },
                )
            }
        }
    }
}

@Composable
private fun RowScope.SegmentCell(
    item: SegmentItem,
    selected: Boolean,
    variant: SegmentVariant,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val c = mimicColors()
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.97f, enabled)
    val activeBackground = if (variant == SegmentVariant.Method) {
        if (c.isDark) c.surface3 else c.limeSoft
    } else {
        if (c.isDark) c.surface3 else c.surface
    }
    val activeForeground = if (variant == SegmentVariant.Method) {
        if (c.isDark) c.text else Color(0xFF3B5E06)
    } else {
        c.text
    }
    val background by animateColorAsState(
        targetValue = if (selected) activeBackground else Color.Transparent,
        animationSpec = tween(150),
        label = "segBg",
    )
    val foreground by animateColorAsState(
        targetValue = if (selected) activeForeground else c.muted,
        animationSpec = tween(150),
        label = "segFg",
    )
    val shape = RoundedCornerShape(if (variant == SegmentVariant.Method) 13.dp else 11.dp)
    val height = if (variant == SegmentVariant.Method) 38.dp else 36.dp
    val baseStyle = if (variant == SegmentVariant.Method) {
        MimicText.segment
    } else {
        MimicText.chip.copy(fontSize = 12.5.sp)
    }
    Row(
        modifier = Modifier
            .weight(1f)
            .height(height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(background)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (item.icon != null) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = foreground,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = item.label,
            style = baseStyle.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = foreground,
            maxLines = 1,
        )
    }
}
