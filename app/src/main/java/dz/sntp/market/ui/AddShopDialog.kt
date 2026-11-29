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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dz.sntp.market.R

/** Location is optional here: a claim without a pin is still reviewable. */
@Composable
fun AddShopDialog(
    visible: Boolean,
    result: String?,
    onSubmit: (String, String?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    var name = remember { mutableStateOf("") }
    var category = remember { mutableStateOf("") }
    var phone = remember { mutableStateOf("") }
    val message = when (result) {
        "pending" -> stringResource(R.string.shop_submitted)
        "invalid_name" -> stringResource(R.string.shop_invalid_name)
        "bad_phone" -> stringResource(R.string.shop_bad_phone)
        "integrity_failed" -> stringResource(R.string.shop_integrity_failed)
        "offline", "failed" -> stringResource(R.string.shop_submit_failed)
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shop_add)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name.value,
                    onValueChange = { name.value = it },
                    label = { Text(stringResource(R.string.shop_name)) },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = category.value,
                    onValueChange = { category.value = it },
                    label = { Text(stringResource(R.string.shop_category)) },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = phone.value,
                    onValueChange = { phone.value = it },
                    label = { Text(stringResource(R.string.shop_phone)) },
                    singleLine = true,
                )
                if (message != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(message, style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSubmit(
                    name.value,
                    category.value.takeIf { it.isNotBlank() },
                    phone.value.takeIf { it.isNotBlank() },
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
