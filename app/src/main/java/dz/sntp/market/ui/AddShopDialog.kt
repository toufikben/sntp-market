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
 */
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
    var name by remember(claiming) { mutableStateOf("") }
    var category by remember(claiming) { mutableStateOf("") }
    var phone by remember(claiming) { mutableStateOf("") }

    val success = result == "pending" || result == "photo_ready"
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
                if (claiming != null) {
                    Text(
                        text = claiming,
                        style = MaterialTheme.typography.bodyLarge,
                        color = SntpColors.DeepGreen,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(10.dp))
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.shop_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text(stringResource(R.string.shop_category)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text(stringResource(R.string.shop_phone)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                if (message != null) {
                    Spacer(Modifier.height(12.dp))
                    SntpInfoBanner(
                        text = message,
                        icon = if (success) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                        foreground = if (success) SntpColors.Open else SntpColors.Closed,
                        background = if (success) SntpColors.OpenBg else SntpColors.ClosedBg,
                    )
                }
            }
        },
        confirmButton = {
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
        },
        dismissButton = {
            SntpButton(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
                style = SntpButtonStyle.Ghost,
            )
        },
    )
}
