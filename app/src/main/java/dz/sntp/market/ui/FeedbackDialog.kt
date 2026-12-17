package dz.sntp.market.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.ui.components.ChoiceChip
import dz.sntp.market.ui.components.IconTile
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SntpInfoBanner
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpShape

@Composable
fun FeedbackDialog(
    result: String?,
    sending: Boolean = false,
    onSubmit: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val kinds = listOf(
        "wrong_time" to R.string.feedback_wrong_time,
        "wrong_shop" to R.string.feedback_wrong_shop,
        "ad" to R.string.feedback_ad,
        "other" to R.string.feedback_other,
    )
    var kind by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(kinds[0].first) }
    var text by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val sent = result == "sent"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(SntpShape.sheet),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = Icons.Filled.Info,
                    tint = SntpColors.DeepGreen,
                    background = SntpColors.DeepGreen.copy(alpha = 0.10f),
                    size = 40.dp,
                    corner = 12.dp,
                    iconSize = 20.dp,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.feedback_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = SntpColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (sent) {
                    SntpInfoBanner(
                        text = stringResource(R.string.feedback_sent),
                        icon = Icons.Filled.CheckCircle,
                        foreground = SntpColors.Open,
                        background = SntpColors.OpenBg,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.feedback_sent_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SntpColors.TextSecondary,
                    )
                } else {
                    // Above the chips, not below the text box: the keyboard covers
                    // the bottom of the dialog, so a message placed last was
                    // invisible exactly when it mattered.
                    when (result) {
                        "empty" -> {
                            SntpInfoBanner(
                                text = stringResource(R.string.feedback_empty),
                                icon = Icons.Filled.Info,
                                foreground = SntpColors.AmberDark,
                                background = SntpColors.Amber.copy(alpha = 0.18f),
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                        "failed" -> {
                            SntpInfoBanner(
                                text = stringResource(R.string.feedback_failed),
                                icon = Icons.Filled.Warning,
                                foreground = SntpColors.Closed,
                                background = SntpColors.ClosedBg,
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                        "limit" -> {
                            // Named as a limit, not a failure: the report was
                            // refused on purpose, and retrying right now will
                            // only be refused again.
                            SntpInfoBanner(
                                text = stringResource(R.string.feedback_limit),
                                icon = Icons.Filled.Info,
                                foreground = SntpColors.AmberDark,
                                background = SntpColors.Amber.copy(alpha = 0.18f),
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                    kinds.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEach { (value, label) ->
                                ChoiceChip(
                                    text = stringResource(label),
                                    selected = kind == value,
                                    onClick = { kind = value },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text(stringResource(R.string.feedback_text)) },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            if (sent) {
                SntpButton(
                    text = stringResource(R.string.done),
                    onClick = onDismiss,
                    icon = Icons.Filled.CheckCircle,
                )
            } else {
                SntpButton(
                    text = stringResource(if (sending) R.string.sending else R.string.feedback_submit),
                    onClick = { onSubmit(kind, text) },
                    enabled = !sending,
                )
            }
        },
        dismissButton = {
            if (!sent) {
                SntpButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                    style = SntpButtonStyle.Ghost,
                )
            }
        },
    )
}
