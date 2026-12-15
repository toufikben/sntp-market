package dz.sntp.market.ui

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle

/**
 * "Advertise your shop here" — the manual path, for advertisers who cannot
 * pay through Google Play (no payment card) or who simply prefer to talk
 * first. Nothing is sent until the buyer presses a channel; the conversation
 * (details, price, payment) happens outside the app, and the owner then
 * activates the campaign in the admin app or publishes it himself.
 */
@Composable
fun AdvertiseDialog(onDismiss: () -> Unit) {
    val handler = LocalUriHandler.current
    var launchFailed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val whatsappPrefill = stringResource(R.string.advertise_prefill_whatsapp)
    val emailSubject = stringResource(R.string.advertise_prefill_subject)
    val emailBody = stringResource(R.string.advertise_prefill_body)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.advertise_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.advertise_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (launchFailed) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.advertise_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = dz.sntp.market.ui.theme.SntpColors.Closed,
                    )
                }
                Spacer(Modifier.height(16.dp))
                if (AdvertiseContacts.WHATSAPP_NUMBER.isNotBlank()) {
                    SntpButton(
                        text = stringResource(R.string.advertise_whatsapp),
                        icon = Icons.Filled.Send,
                        style = SntpButtonStyle.Secondary,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val text = Uri.encode(whatsappPrefill)
                            // Dismiss only when a handler actually took the
                            // intent: with neither WhatsApp nor a browser the
                            // old code closed the dialog anyway, telling the
                            // advertiser they had reached the owner when
                            // nothing had happened at all.
                            val opened = runCatching {
                                handler.openUri(
                                    "https://wa.me/${AdvertiseContacts.WHATSAPP_NUMBER}?text=$text",
                                )
                            }.isSuccess
                            if (opened) onDismiss() else launchFailed = true
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                }
                if (AdvertiseContacts.EMAIL.isNotBlank()) {
                    SntpButton(
                        text = stringResource(R.string.advertise_email),
                        icon = Icons.Filled.Email,
                        style = SntpButtonStyle.Ghost,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val subject = Uri.encode(emailSubject)
                            val body = Uri.encode(emailBody)
                            val opened = runCatching {
                                handler.openUri(
                                    "mailto:${AdvertiseContacts.EMAIL}?subject=$subject&body=$body",
                                )
                            }.isSuccess
                            if (opened) onDismiss() else launchFailed = true
                        },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
