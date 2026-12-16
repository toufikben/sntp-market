package dz.sntp.market.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.ui.components.IconTile
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpInfoBanner
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpShape
import androidx.compose.foundation.layout.width

/**
 * Completes a password recovery: the emailed link adopted a session, and
 * until a new password is set here the recovery was a dead end (the link
 * landed nowhere). Two fields, one submit, settled replaces the form.
 * Passwords are plain remember — never saveable, never persisted.
 */
@Composable
fun PasswordResetDialog(
    visible: Boolean,
    busy: Boolean,
    result: String?,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(SntpShape.sheet),
        title = {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                IconTile(
                    icon = Icons.Filled.Lock,
                    tint = SntpColors.DeepGreen,
                    background = SntpColors.DeepGreen.copy(alpha = 0.10f),
                    size = 40.dp,
                    corner = 12.dp,
                    iconSize = 20.dp,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.reset_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = SntpColors.TextPrimary,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                )
            }
        },
        text = {
            Column {
                if (result == "settled") {
                    SntpInfoBanner(
                        text = stringResource(R.string.reset_done),
                        icon = Icons.Filled.CheckCircle,
                        foreground = SntpColors.Open,
                        background = SntpColors.OpenBg,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.reset_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SntpColors.TextSecondary,
                    )
                    Spacer(Modifier.height(12.dp))
                    val banner = when (localError) {
                        "short" -> stringResource(R.string.reset_short)
                        "mismatch" -> stringResource(R.string.reset_mismatch)
                        else -> if (result == "failed") {
                            stringResource(R.string.reset_failed)
                        } else {
                            null
                        }
                    }
                    if (banner != null) {
                        SntpInfoBanner(
                            text = banner,
                            icon = Icons.Filled.Warning,
                            foreground = SntpColors.Closed,
                            background = SntpColors.ClosedBg,
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; localError = null },
                        label = { Text(stringResource(R.string.reset_new_label)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it; localError = null },
                        label = { Text(stringResource(R.string.reset_confirm_label)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            if (result == "settled") {
                SntpButton(
                    text = stringResource(R.string.done),
                    onClick = onDismiss,
                    icon = Icons.Filled.CheckCircle,
                )
            } else {
                SntpButton(
                    text = stringResource(if (busy) R.string.sending else R.string.reset_submit),
                    enabled = !busy && password.length >= 6 && confirm.isNotEmpty(),
                    onClick = {
                        localError = when {
                            password.length < 6 -> "short"
                            password != confirm -> "mismatch"
                            else -> null
                        }
                        if (localError == null) onSubmit(password)
                    },
                )
            }
        },
        dismissButton = {
            if (result != "settled") {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
            }
        },
    )
}
