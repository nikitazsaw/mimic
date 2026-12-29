package app.mimic.vpn.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mimic.vpn.R
import app.mimic.vpn.core.model.Profile
import app.mimic.vpn.core.model.Protocol

private enum class AddProfileMode { LINK, QR, MANUAL }

@Composable
fun ProfilesScreen(
    profiles: List<Profile>,
    activeProfileId: String?,
    defaultProtocol: Protocol,
    onActivate: (String) -> Unit,
    onDelete: (String) -> Unit,
    onAdd: (name: String, protocol: Protocol, config: String) -> Unit,
) {
    var addMode by rememberSaveable { mutableStateOf<AddProfileMode?>(null) }
    var deleteCandidate by remember { mutableStateOf<Profile?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = { addMode = AddProfileMode.LINK },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.profiles_add_link), maxLines = 1)
                }
                FilledTonalButton(
                    onClick = { addMode = AddProfileMode.QR },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.profiles_add_qr), maxLines = 1)
                }
                FilledTonalButton(
                    onClick = { addMode = AddProfileMode.MANUAL },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.profiles_add_manual), maxLines = 1)
                }
            }
        }

        if (profiles.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(R.string.profiles_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.profiles_empty_text),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(profiles, key = { it.id }) { profile ->
                ProfileCard(
                    profile = profile,
                    active = profile.id == activeProfileId,
                    onActivate = { onActivate(profile.id) },
                    onDeleteRequest = { deleteCandidate = profile },
                )
            }
        }
    }

    addMode?.let { mode ->
        AddProfileDialog(
            mode = mode,
            defaultProtocol = defaultProtocol,
            onDismiss = { addMode = null },
            onAdd = { name, protocol, config ->
                onAdd(name, protocol, config)
                addMode = null
            },
        )
    }

    deleteCandidate?.let { profile ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text(stringResource(R.string.profiles_delete_title)) },
            text = { Text(stringResource(R.string.profiles_delete_text, profile.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(profile.id)
                        deleteCandidate = null
                    },
                ) {
                    Text(stringResource(R.string.profiles_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileCard(
    profile: Profile,
    active: Boolean,
    onActivate: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    val borderColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val containerColor = if (active) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Card(
        onClick = onActivate,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(if (active) 2.dp else 1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = active, onClick = onActivate)
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (active) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(
                                text = stringResource(R.string.profiles_active),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(profile.protocol.titleRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (profile.config.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = profile.config,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onDeleteRequest) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.profiles_delete),
                )
            }
        }
    }
}

@Composable
private fun AddProfileDialog(
    mode: AddProfileMode,
    defaultProtocol: Protocol,
    onDismiss: () -> Unit,
    onAdd: (name: String, protocol: Protocol, config: String) -> Unit,
) {
    if (mode == AddProfileMode.QR) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.profiles_dialog_qr_title)) },
            text = { Text(stringResource(R.string.profiles_dialog_qr_text)) },
            confirmButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_ok))
                }
            },
        )
        return
    }

    var name by remember { mutableStateOf("") }
    var config by remember { mutableStateOf("") }
    var protocol by remember { mutableStateOf(defaultProtocol) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (mode == AddProfileMode.LINK) {
                        R.string.profiles_dialog_link_title
                    } else {
                        R.string.profiles_dialog_manual_title
                    },
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.profiles_dialog_name_label)) },
                    placeholder = { Text(stringResource(R.string.profiles_dialog_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (mode == AddProfileMode.MANUAL) {
                    Text(
                        text = stringResource(R.string.profiles_dialog_protocol_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ProtocolDropdown(
                        selected = protocol,
                        onSelect = { protocol = it },
                    )
                }
                OutlinedTextField(
                    value = config,
                    onValueChange = { config = it },
                    label = {
                        Text(
                            stringResource(
                                if (mode == AddProfileMode.LINK) {
                                    R.string.profiles_dialog_link_hint
                                } else {
                                    R.string.profiles_dialog_config_label
                                },
                            ),
                        )
                    },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAdd(name, protocol, config) },
                enabled = name.isNotBlank() || config.isNotBlank(),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun ProtocolDropdown(
    selected: Protocol,
    onSelect: (Protocol) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(selected.titleRes),
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = null,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            Protocol.entries.forEach { item ->
                DropdownMenuItem(
                    text = { Text(stringResource(item.titleRes)) },
                    onClick = {
                        onSelect(item)
                        expanded = false
                    },
                )
            }
        }
    }
}
