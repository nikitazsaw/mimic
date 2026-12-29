package app.mimic.vpn.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.mimic.vpn.R
import app.mimic.vpn.core.data.ProfileBackup
import app.mimic.vpn.ui.components.MimicButton
import app.mimic.vpn.ui.components.MimicButtonStyle
import app.mimic.vpn.ui.components.MimicSheetOverlay
import app.mimic.vpn.ui.components.MimicTextField
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors

enum class BackupSheetMode { EXPORT, IMPORT }

@Composable
fun BoxScope.BackupPasswordSheet(
    mode: BackupSheetMode?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val c = mimicColors()
    var password by remember(mode) { mutableStateOf("") }
    var error by remember(mode) { mutableStateOf<String?>(null) }
    val shortError = stringResource(R.string.backup_password_short)
    MimicSheetOverlay(visible = mode != null, onDismiss = onDismiss) {
        if (mode != null) {
            val export = mode == BackupSheetMode.EXPORT
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(
                        if (export) R.string.backup_export_title else R.string.backup_import_title,
                    ),
                    style = MimicText.topTitle,
                    color = c.text,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(
                        if (export) R.string.backup_export_desc else R.string.backup_import_desc,
                    ),
                    style = MimicText.bodySmall,
                    color = c.muted,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.backup_password_label),
                    style = MimicText.fieldLabel,
                    color = c.muted,
                )
                Spacer(Modifier.height(6.dp))
                MimicTextField(
                    value = password,
                    onValueChange = { value ->
                        password = value
                        error = null
                    },
                    placeholder = stringResource(R.string.backup_password_placeholder),
                    isError = error != null,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = {
                        if (password.length < ProfileBackup.MIN_PASSWORD_LENGTH) {
                            error = shortError
                        } else {
                            onConfirm(password)
                        }
                    }),
                )
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = error.orEmpty(),
                        style = MimicText.errorText,
                        color = c.coralText,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MimicButton(
                        text = stringResource(
                            if (export) R.string.backup_action_export else R.string.backup_action_import,
                        ),
                        onClick = {
                            if (password.length < ProfileBackup.MIN_PASSWORD_LENGTH) {
                                error = shortError
                            } else {
                                onConfirm(password)
                            }
                        },
                        block = true,
                    )
                    MimicButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = onDismiss,
                        style = MimicButtonStyle.Ghost,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
