package dz.sntp.market.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.ui.theme.SntpColors

/**
 * A shop submission, or an ownership claim on a shop that already exists.
 *
 * [claiming] changes what the dialog is asking for. A claim must name the shop it
 * is about, so the moderator can compare the two; a new shop has nothing to name.
 * Both land in the same queue and neither publishes anything.
 */
@Composable
fun AddShopDialog(
    visible: Boolean,
    result: String?,
    /** Non-null when the trader is claiming this shop instead of adding one. */
    claiming: String? = null,
    onPickPhoto: () -> Unit = {},
    onUseLocation: () -> Unit = {},
    onSubmit: (String, String?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    var name by remember(claiming) { mutableStateOf("") }
    var category by remember(claiming) { mutableStateOf("") }
    var phone by remember(claiming) { mutableStateOf("") }
    val message = when (result) {
        "pending" -> stringResource(R.string.shop_submitted)
        "invalid_name" -> stringResource(R.string.shop_invalid_name)
        "bad_phone" -> stringResource(R.string.shop_bad_phone)
        "incomplete_location", "bad_location" -> stringResource(R.string.shop_bad_location)
        "integrity_failed" -> stringResource(R.string.shop_integrity_failed)
        "photo_ready" -> stringResource(R.string.shop_photo_ready)
        "photo_failed" -> stringResource(R.string.shop_photo_failed)
        "offline", "failed" -> stringResource(R.string.shop_submit_failed)
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (claiming == null) R.string.shop_add else R.string.shop_claim,
                ),
            )
        },
        text = {
            Column {
                if (claiming != null) {
                    Text(
                        claiming,
                        style = MaterialTheme.typography.labelMedium,
                        color = SntpColors.TextSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.shop_name)) },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text(stringResource(R.string.shop_category)) },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text(stringResource(R.string.shop_phone)) },
                    singleLine = true,
                )
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onUseLocation) {
                    Text(stringResource(R.string.shop_use_location), color = SntpColors.DeepGreen)
                }
                TextButton(onClick = onPickPhoto) {
                    Text(stringResource(R.string.shop_add_photo), color = SntpColors.DeepGreen)
                }
                if (message != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(message, style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSubmit(
                    name,
                    category.takeIf { it.isNotBlank() },
                    phone.takeIf { it.isNotBlank() },
                )
            }) {
                Text(stringResource(R.string.shop_submit))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
