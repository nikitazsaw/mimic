package app.mimic.vpn.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.mimic.vpn.ui.navigation.MimicDestination
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors

@Composable
fun MimicTabBar(
    currentRoute: String,
    onSelect: (MimicDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = mimicColors()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(c.tabBg)
            .navigationBarsPadding(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(c.line),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(67.dp)
                .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 8.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            MimicDestination.entries.forEach { destination ->
                TabItem(
                    destination = destination,
                    selected = destination.route == currentRoute,
                    onClick = { onSelect(destination) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun TabItem(
    destination: MimicDestination,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = mimicColors()
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.97f)
    val background by animateColorAsState(
        targetValue = if (selected) c.limeSoft else androidx.compose.ui.graphics.Color.Transparent,
        animationSpec = tween(150),
        label = "tabBg",
    )
    val foreground by animateColorAsState(
        targetValue = if (selected) c.limeText else c.faint,
        animationSpec = tween(150),
        label = "tabFg",
    )
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .height(52.dp)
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
                role = Role.Tab,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = destination.icon,
            contentDescription = null,
            tint = foreground,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = stringResource(destination.labelRes),
            style = MimicText.tabLabel.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = foreground,
            maxLines = 1,
        )
    }
}
