package app.mimic.vpn.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.mimic.vpn.R
import app.mimic.vpn.core.model.ConnectionState
import app.mimic.vpn.ui.MimicUiState
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun HomeScreen(
    uiState: MimicUiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onConsentDenied: () -> Unit,
    onOpenProtocols: () -> Unit,
    onOpenProfiles: () -> Unit,
) {
    val context = LocalContext.current
    val vpnConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) onConnect() else onConsentDenied()
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        val consent = VpnService.prepare(context)
        if (consent != null) vpnConsentLauncher.launch(consent) else onConnect()
    }

    fun requestConnection() {
        val needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsNotificationPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val consent = VpnService.prepare(context)
            if (consent != null) vpnConsentLauncher.launch(consent) else onConnect()
        }
    }

    val isConnected = uiState.connectionState == ConnectionState.Connected
    val connectedAt = uiState.connectedAt
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isConnected, connectedAt) {
        if (isConnected && connectedAt != null) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1_000L)
            }
        }
    }
    val elapsedSeconds = if (isConnected && connectedAt != null) {
        ((now - connectedAt) / 1_000L).coerceAtLeast(0L)
    } else {
        0L
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StatusCard(uiState)
        Spacer(Modifier.height(24.dp))
        ConnectButton(
            state = uiState.connectionState,
            onClick = {
                when (uiState.connectionState) {
                    ConnectionState.Connected -> onDisconnect()
                    ConnectionState.Disconnected, ConnectionState.Error -> requestConnection()
                    ConnectionState.Connecting -> Unit
                }
            },
        )
        Spacer(Modifier.height(24.dp))
        SelectionCard(
            uiState = uiState,
            onOpenProtocols = onOpenProtocols,
            onOpenProfiles = onOpenProfiles,
        )
        Spacer(Modifier.height(16.dp))
        StatsRow(elapsedSeconds = elapsedSeconds)
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.home_stats_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun StatusCard(uiState: MimicUiState) {
    val state = uiState.connectionState
    val statusLabel = stringResource(
        when (state) {
            ConnectionState.Disconnected -> R.string.home_status_disconnected
            ConnectionState.Connecting -> R.string.home_status_connecting
            ConnectionState.Connected -> R.string.home_status_connected
            ConnectionState.Error -> R.string.home_status_error
        },
    )
    val statusColor = when (state) {
        ConnectionState.Disconnected -> MaterialTheme.colorScheme.outline
        ConnectionState.Connecting -> MaterialTheme.colorScheme.tertiary
        ConnectionState.Connected -> MaterialTheme.colorScheme.primary
        ConnectionState.Error -> MaterialTheme.colorScheme.error
    }
    val detail: String? = when (state) {
        ConnectionState.Connected -> uiState.connectedProtocol?.let {
            stringResource(R.string.home_connected_detail, stringResource(it.titleRes))
        }

        ConnectionState.Error -> uiState.errorMessage ?: stringResource(R.string.error_vpn_unknown)
        else -> null
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(statusColor),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = statusLabel, style = MaterialTheme.typography.titleMedium)
                if (detail != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state == ConnectionState.Error) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectButton(state: ConnectionState, onClick: () -> Unit) {
    val label = stringResource(
        when (state) {
            ConnectionState.Disconnected -> R.string.home_connect
            ConnectionState.Connecting -> R.string.home_connecting
            ConnectionState.Connected -> R.string.home_disconnect
            ConnectionState.Error -> R.string.home_retry
        },
    )
    val containerColor = when (state) {
        ConnectionState.Connected -> MaterialTheme.colorScheme.error
        ConnectionState.Error -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }
    val contentColor = when (state) {
        ConnectionState.Connected -> MaterialTheme.colorScheme.onError
        ConnectionState.Error -> MaterialTheme.colorScheme.onSecondary
        else -> MaterialTheme.colorScheme.onPrimary
    }

    Button(
        onClick = onClick,
        enabled = state != ConnectionState.Connecting,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
            disabledContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        contentPadding = PaddingValues(16.dp),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp, pressedElevation = 1.dp),
        modifier = Modifier.size(180.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (state == ConnectionState.Connecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    color = contentColor,
                    strokeWidth = 3.dp,
                )
                Spacer(Modifier.height(10.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun SelectionCard(
    uiState: MimicUiState,
    onOpenProtocols: () -> Unit,
    onOpenProfiles: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.home_protocol_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(uiState.displayProtocol.titleRes),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                TextButton(onClick = onOpenProtocols) {
                    Text(stringResource(R.string.home_change))
                }
            }
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.home_profile_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = uiState.activeProfile?.name ?: stringResource(R.string.home_profile_none),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = onOpenProfiles) {
                    Text(stringResource(R.string.home_open))
                }
            }
        }
    }
}

@Composable
private fun StatsRow(elapsedSeconds: Long) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatTile(
            modifier = Modifier.weight(1f),
            label = stringResource(R.string.home_stats_received),
            value = formatBytes(0L),
        )
        StatTile(
            modifier = Modifier.weight(1f),
            label = stringResource(R.string.home_stats_sent),
            value = formatBytes(0L),
        )
        StatTile(
            modifier = Modifier.weight(1f),
            label = stringResource(R.string.home_stats_duration),
            value = formatDuration(elapsedSeconds),
        )
    }
}

@Composable
private fun StatTile(modifier: Modifier, label: String, value: String) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = value, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3_600
    val minutes = (totalSeconds % 3_600) / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

private fun formatBytes(bytes: Long): String = if (bytes <= 0L) "0 Б" else "$bytes Б"
