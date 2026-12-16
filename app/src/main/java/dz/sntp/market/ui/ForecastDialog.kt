package dz.sntp.market.ui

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
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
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
import dz.sntp.market.ui.components.IconTile
import dz.sntp.market.ui.components.SegmentedChoice
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SntpInfoBanner
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpShape

/**
 * One day per submission. The same form is used to add and to edit: the server
 * upserts on (market, day, user), so editing replaces the caller's own row.
 *
 * On success the form is replaced by a confirmation. It used to close on its own,
 * which gave the trader no proof the forecast had been recorded — and left the
 * shop and feedback forms in the opposite state, still open and still submitting.
 */
@Composable
fun ForecastDialog(
    day: String?,
    result: String?,
    sending: Boolean = false,
    onSubmit: (String, String?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    if (day == null) return
    var open by androidx.compose.runtime.saveable.rememberSaveable(day) { mutableStateOf(true) }
    var opensAt by androidx.compose.runtime.saveable.rememberSaveable(day) { mutableStateOf("") }
    var closesAt by androidx.compose.runtime.saveable.rememberSaveable(day) { mutableStateOf("") }

    val saved = result == "saved"
    val error = when (result) {
        "trader_required" -> stringResource(R.string.shop_trader_required)
        "bad_time" -> stringResource(R.string.forecast_bad_time)
        "integrity_failed" -> stringResource(R.string.shop_integrity_failed)
        "offline", "failed" -> stringResource(R.string.forecast_failed)
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(SntpShape.sheet),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = Icons.Filled.DateRange,
                    tint = SntpColors.DeepGreen,
                    background = SntpColors.DeepGreen.copy(alpha = 0.10f),
                    size = 40.dp,
                    corner = 12.dp,
                    iconSize = 20.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = stringResource(R.string.forecast_title, day),
                        style = MaterialTheme.typography.titleMedium,
                        color = SntpColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    // The label is part of the form, not fine print: this is a
                    // trader forecast, never an official opening.
                    Text(
                        text = stringResource(R.string.forecast_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.AmberDark,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (saved) {
                    SntpInfoBanner(
                        text = stringResource(R.string.forecast_saved),
                        icon = Icons.Filled.CheckCircle,
                        foreground = SntpColors.Open,
                        background = SntpColors.OpenBg,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.forecast_saved_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SntpColors.TextSecondary,
                    )
                } else {
                    // The error sits above the fields, not below them: with the
                    // keyboard open the bottom of the dialog is off-screen, so a
                    // failed submit used to look like a tap that did nothing.
                    if (error != null) {
                        SntpInfoBanner(
                            text = error,
                            icon = Icons.Filled.Warning,
                            foreground = SntpColors.Closed,
                            background = SntpColors.ClosedBg,
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    SegmentedChoice(
                        options = listOf(
                            stringResource(R.string.forecast_open_day),
                            stringResource(R.string.forecast_closed_day),
                        ),
                        selectedIndex = if (open) 0 else 1,
                        onSelect = { open = it == 0 },
                    )
                    if (open) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = opensAt,
                            onValueChange = { opensAt = it },
                            label = { Text(stringResource(R.string.forecast_opens)) },
                            placeholder = { Text("07:00") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = closesAt,
                            onValueChange = { closesAt = it },
                            label = { Text(stringResource(R.string.forecast_closes)) },
                            placeholder = { Text("13:00") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.forecast_time_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = SntpColors.TextSecondary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (saved) {
                SntpButton(
                    text = stringResource(R.string.done),
                    onClick = onDismiss,
                    icon = Icons.Filled.CheckCircle,
                )
            } else {
                SntpButton(
                    text = stringResource(if (sending) R.string.sending else R.string.forecast_submit),
                    onClick = {
                        onSubmit(
                            if (open) "open" else "closed",
                            opensAt.takeIf { it.isNotBlank() },
                            closesAt.takeIf { it.isNotBlank() },
                        )
                    },
                    icon = if (sending) null else Icons.Filled.Edit,
                    enabled = !sending,
                )
            }
        },
        dismissButton = {
            if (!saved) {
                SntpButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                    style = SntpButtonStyle.Ghost,
                )
            }
        },
    )
}
