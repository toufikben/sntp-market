package dz.sntp.market.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.AdRequest
import dz.sntp.market.ui.components.SectionHeader
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.media.SntpRemoteImage
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpDimens

/**
 * The owner's review queue, compiled only into the admin flavor. The public
 * flavor's stub renders nothing, so the store binary has no activation surface
 * at all. Authorization is still the server's job (admin-ads re-checks the
 * role); this section is only where the owner's tap originates.
 */
@Composable
fun AdminQueueHost(
    requests: List<AdRequest>,
    onActivate: (Long) -> Unit,
    onReject: (Long) -> Unit,
) {
    val context = LocalContext.current
    var showChangePin by remember { mutableStateOf(false) }

    Column(modifier = Modifier.padding(bottom = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = { showChangePin = true }) {
                Text(stringResource(R.string.admin_pin_change))
            }
        }
        if (requests.isNotEmpty()) {
            SectionHeader(title = stringResource(R.string.ad_admin_title))
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                requests.forEach { request ->
                    SntpCard(contentPadding = SntpDimens.lg) {
                        request.imagePath?.let { path ->
                            SntpRemoteImage(
                                path = path,
                                contentDescription = request.title,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(110.dp),
                                corner = 12.dp,
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        Text(
                            text = request.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = SntpColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.ad_admin_days, request.days),
                            style = MaterialTheme.typography.bodyMedium,
                            color = SntpColors.TextSecondary,
                        )
                        request.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = phone,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SntpColors.TextSecondary,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SntpButton(
                                text = stringResource(R.string.ad_admin_activate),
                                onClick = { onActivate(request.id) },
                            )
                            SntpButton(
                                text = stringResource(R.string.ad_admin_reject),
                                onClick = { onReject(request.id) },
                                style = SntpButtonStyle.Ghost,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showChangePin) {
        var newPin by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showChangePin = false },
            title = { Text(stringResource(R.string.admin_pin_change_title)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it.filter(Char::isDigit).take(12) },
                        label = { Text(stringResource(R.string.admin_pin_label)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it.filter(Char::isDigit).take(12) },
                        label = { Text(stringResource(R.string.admin_pin_confirm_label)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = SntpColors.Closed, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        newPin.length < 4 -> error = context.getString(R.string.admin_pin_short)
                        newPin != confirm -> error = context.getString(R.string.admin_pin_mismatch)
                        else -> {
                            AdminPinStore.setPin(context, newPin)
                            showChangePin = false
                        }
                    }
                }) {
                    Text(stringResource(R.string.admin_pin_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showChangePin = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
