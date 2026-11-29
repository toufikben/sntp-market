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

/**
 * One day per submission. The same form is used to add and to edit: the server
 * upserts on (market, day, user), so editing replaces the caller's own row.
 */
@Composable
fun ForecastDialog(
    day: String?,
    result: String?,
    onSubmit: (String, String?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    if (day == null) return
    var open = remember(day) { mutableStateOf(true) }
    var opensAt = remember(day) { mutableStateOf("") }
    var closesAt = remember(day) { mutableStateOf("") }
    val message = when (result) {
        "saved" -> stringResource(R.string.forecast_saved)
        "bad_time" -> stringResource(R.string.forecast_bad_time)
        "integrity_failed" -> stringResource(R.string.shop_integrity_failed)
        "offline", "failed" -> stringResource(R.string.forecast_failed)
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.forecast_title, day)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.forecast_label),
                    style = MaterialTheme.typography.labelSmall,
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { open.value = true }) {
                    Text(
                        stringResource(R.string.forecast_open_day),
                        fontWeight = if (open.value) androidx.compose.ui.text.font.FontWeight.Bold
                        else androidx.compose.ui.text.font.FontWeight.Normal,
                    )
                }
                TextButton(onClick = { open.value = false }) {
                    Text(
                        stringResource(R.string.forecast_closed_day),
                        fontWeight = if (!open.value) androidx.compose.ui.text.font.FontWeight.Bold
                        else androidx.compose.ui.text.font.FontWeight.Normal,
                    )
                }
                if (open.value) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = opensAt.value,
                        onValueChange = { opensAt.value = it },
                        label = { Text(stringResource(R.string.forecast_opens)) },
                        singleLine = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = closesAt.value,
                        onValueChange = { closesAt.value = it },
                        label = { Text(stringResource(R.string.forecast_closes)) },
                        singleLine = true,
                    )
                }
                if (message != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(message, style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSubmit(
                    if (open.value) "open" else "closed",
                    opensAt.value.takeIf { it.isNotBlank() },
                    closesAt.value.takeIf { it.isNotBlank() },
                )
            }) {
                Text(stringResource(R.string.forecast_submit))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
