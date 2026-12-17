package dz.sntp.market.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.ui.components.IconTile
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SntpInfoBanner
import dz.sntp.market.ui.components.SntpMiniAction
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpShape

/**
 * A shop submission, or an ownership claim on a shop that already exists.
 *
 * [claiming] changes what the dialog is asking for. A claim must name the shop it
 * is about, so the moderator can compare the two; a new shop has nothing to name.
 * Both land in the same queue and neither publishes anything.
 *
 * The dialog explains the review step before the fields, and turns into a
 * confirmation once the request is queued: leaving the form editable after a
 * successful submit invited the same claim twice.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddShopDialog(
    visible: Boolean,
    result: String?,
    sending: Boolean = false,
    /** Non-null when the trader is claiming this shop instead of adding one. */
    claiming: String? = null,
    onPickPhoto: () -> Unit = {},
    onUseLocation: () -> Unit = {},
    onSubmit: (String, String?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    // rememberSaveable: the dialog itself is VM-driven and survives activity
    // recreation; plain remember silently emptied the typed fields with it.
    var name by androidx.compose.runtime.saveable.rememberSaveable(claiming) { mutableStateOf("") }
    var category by androidx.compose.runtime.saveable.rememberSaveable(claiming) { mutableStateOf("") }
    var phone by androidx.compose.runtime.saveable.rememberSaveable(claiming) { mutableStateOf("") }

    val submitted = result == "pending"
    val info = when (result) {
        "photo_ready" -> stringResource(R.string.shop_photo_ready)
        else -> null
    }
    val error = when (result) {
        "trader_required" -> stringResource(R.string.shop_trader_required)
        "invalid_name" -> stringResource(R.string.shop_invalid_name)
        "bad_phone" -> stringResource(R.string.shop_bad_phone)
        "incomplete_location", "bad_location" -> stringResource(R.string.shop_bad_location)
        "integrity_failed" -> stringResource(R.string.shop_integrity_failed)
        "photo_failed" -> stringResource(R.string.shop_photo_failed)
        "offline", "failed" -> stringResource(R.string.shop_submit_failed)
        "limit" -> stringResource(R.string.shop_claim_limit)
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(SntpShape.sheet),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = if (claiming == null) Icons.Filled.Add else Icons.Filled.Edit,
                    tint = SntpColors.DeepGreen,
                    background = SntpColors.DeepGreen.copy(alpha = 0.10f),
                    size = 40.dp,
                    corner = 12.dp,
                    iconSize = 20.dp,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(
                        if (claiming == null) R.string.shop_add else R.string.shop_claim,
                    ),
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
                if (submitted) {
                    SntpInfoBanner(
                        text = stringResource(R.string.shop_submitted),
                        icon = Icons.Filled.CheckCircle,
                        foreground = SntpColors.Open,
                        background = SntpColors.OpenBg,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.shop_submitted_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SntpColors.TextSecondary,
                    )
                } else {
                    if (claiming != null) {
                        Text(
                            text = claiming,
                            style = MaterialTheme.typography.bodyLarge,
                            color = SntpColors.DeepGreen,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    // What happens after the tap is not obvious from the fields:
                    // say that a moderator reviews it and that photo/location are
                    // optional, otherwise traders skip them thinking they are required.
                    Text(
                        text = stringResource(
                            if (claiming == null) R.string.shop_review_hint else R.string.shop_claim_hint,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SntpColors.TextSecondary,
                    )
                    Spacer(Modifier.height(12.dp))
                    if (info != null) {
                        SntpInfoBanner(
                            text = info,
                            icon = Icons.Filled.CheckCircle,
                            foreground = SntpColors.Open,
                            background = SntpColors.OpenBg,
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    if (error != null) {
                        SntpInfoBanner(
                            text = error,
                            icon = Icons.Filled.Warning,
                            foreground = SntpColors.Closed,
                            background = SntpColors.ClosedBg,
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.shop_name)) },
                        placeholder = { Text(stringResource(R.string.shop_name_example)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text(stringResource(R.string.shop_category)) },
                        placeholder = { Text(stringResource(R.string.shop_category_example)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text(stringResource(R.string.shop_phone)) },
                        placeholder = { Text("05 55 12 34 56") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    // Wraps: the two labels do not fit side by side at 200% text,
                    // and the second one used to be clipped off the dialog.
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SntpMiniAction(
                            text = stringResource(R.string.shop_use_location),
                            icon = Icons.Filled.LocationOn,
                            onClick = onUseLocation,
                        )
                        SntpMiniAction(
                            text = stringResource(R.string.shop_add_photo),
                            icon = Icons.Filled.Add,
                            onClick = onPickPhoto,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (submitted) {
                SntpButton(
                    text = stringResource(R.string.done),
                    onClick = onDismiss,
                    icon = Icons.Filled.CheckCircle,
                )
            } else {
                SntpButton(
                    text = stringResource(if (sending) R.string.sending else R.string.shop_submit),
                    onClick = {
                        onSubmit(
                            name,
                            category.takeIf { it.isNotBlank() },
                            phone.takeIf { it.isNotBlank() },
                        )
                    },
                    enabled = !sending,
                )
            }
        },
        dismissButton = {
            if (!submitted) {
                SntpButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                    style = SntpButtonStyle.Ghost,
                )
            }
        },
    )
}
