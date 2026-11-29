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
import dz.sntp.market.ui.theme.SntpColors

@Composable
fun FeedbackDialog(
    result: String?,
    onSubmit: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val kinds = listOf(
        "wrong_time" to R.string.feedback_wrong_time,
        "wrong_shop" to R.string.feedback_wrong_shop,
        "ad" to R.string.feedback_ad,
        "other" to R.string.feedback_other,
    )
    var kind = remember { mutableStateOf(kinds[0].first) }
    var text = remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.feedback_title)) },
        text = {
            Column {
                kinds.forEach { (value, label) ->
                    TextButton(onClick = { kind.value = value }) {
                        Text(
                            stringResource(label),
                            color = if (kind.value == value) SntpColors.DeepGreen
                            else SntpColors.TextSecondary,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text.value,
                    onValueChange = { text.value = it },
                    label = { Text(stringResource(R.string.feedback_text)) },
                    minLines = 3,
                )
                if (result != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(
                            if (result == "sent") R.string.feedback_sent
                            else R.string.feedback_failed,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(kind.value, text.value) }) {
                Text(stringResource(R.string.feedback_submit))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
