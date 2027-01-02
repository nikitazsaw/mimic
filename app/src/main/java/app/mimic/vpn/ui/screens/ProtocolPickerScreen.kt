package app.mimic.vpn.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mimic.vpn.R
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.ui.MimicUiState
import app.mimic.vpn.ui.components.Eyebrow
import app.mimic.vpn.ui.components.InfoNote
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.components.MimicIconButton
import app.mimic.vpn.ui.components.ProtocolCard
import app.mimic.vpn.ui.components.boldBody
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors

@Composable
fun ProtocolPickerScreen(
    uiState: MimicUiState,
    forDefault: Boolean,
    onBack: () -> Unit,
    onSelect: (Protocol) -> Unit,
) {
    val c = mimicColors()
    val current = if (forDefault) {
        uiState.defaultProtocol
    } else {
        uiState.activeProfile?.protocol ?: uiState.defaultProtocol
    }
    var picked by remember { mutableStateOf(false) }
    fun select(protocol: Protocol) {
        if (picked) return
        picked = true
        onSelect(protocol)
    }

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
                text = stringResource(R.string.protocol_picker_title),
                style = MimicText.topTitle,
                color = c.text,
            )
        }

        Column(
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 12.dp),
        ) {
            Eyebrow(
                text = stringResource(R.string.protocol_picker_eyebrow),
                color = c.limeText,
            )
            Spacer(Modifier.height(7.dp))
            Text(
                text = stringResource(R.string.protocol_picker_h2),
                style = MimicText.h2,
                color = c.text,
            )
            Spacer(Modifier.height(7.dp))
            Text(
                text = stringResource(R.string.protocol_picker_sub),
                style = MimicText.bodySmall,
                color = c.muted,
                modifier = Modifier.widthIn(max = 312.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val rows = listOf(
                listOf(Protocol.WDTT, Protocol.QWDTT),
                listOf(Protocol.CSQTT, Protocol.ROVS),
                listOf(Protocol.SOAR, Protocol.JOREY),
                listOf(Protocol.MRTT, Protocol.TOTS_VB_CHAT),
            )
            rows.forEach { pair ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    pair.forEach { protocol ->
                        ProtocolCard(
                            protocol = protocol,
                            selected = current == protocol,
                            onClick = { select(protocol) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
            }
            ProtocolCard(
                protocol = Protocol.TOTS_VK_WORKSPACE_MAX,
                selected = current == Protocol.TOTS_VK_WORKSPACE_MAX,
                onClick = { select(Protocol.TOTS_VK_WORKSPACE_MAX) },
                wide = true,
            )
        }

        val tipLead = stringResource(R.string.protocol_picker_tip_lead)
        val tipBody = stringResource(R.string.protocol_picker_tip_body)
        InfoNote(
            text = boldBody(tipLead, tipBody, c.text, c.muted),
            iconBackground = c.skySoft,
            iconTint = c.skyText,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
        )
    }
}
