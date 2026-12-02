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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.Shop
import dz.sntp.market.data.model.Sponsor
import dz.sntp.market.ui.components.IconTile
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.components.SntpMiniAction
import dz.sntp.market.ui.components.StatusPill
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpShape

/**
 * A paid placement, or an empty one that says it is for sale. Direct local
 * sponsors are what this market can sell today; no ad network account, no
 * tracking SDK, and the slot still renders something honest when unsold.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SponsorSlot(sponsor: Sponsor?, modifier: Modifier = Modifier) {
    val uri = LocalUriHandler.current
    SntpCard(
        modifier = modifier,
        containerColor = SntpColors.Amber.copy(alpha = 0.09f),
        borderColor = SntpColors.Amber.copy(alpha = 0.38f),
    ) {
        StatusPill(
            text = stringResource(R.string.ad_paid_label),
            foreground = SntpColors.AmberDark,
            background = SntpColors.Amber.copy(alpha = 0.22f),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = sponsor?.name?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.ad_placeholder_title),
            style = MaterialTheme.typography.titleMedium,
            color = SntpColors.TextPrimary,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.ad_placeholder_body),
            style = MaterialTheme.typography.bodySmall,
            color = SntpColors.TextSecondary,
        )
        if (sponsor == null) return@SntpCard

        val phone = sponsor.phone?.takeIf { it.isNotBlank() }
        // Only http(s) is opened, so a stored value cannot hand the launcher an
        // arbitrary scheme.
        val link = sponsor.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        if (phone != null || link != null) {
            Spacer(Modifier.height(12.dp))
            // Wraps: «Appeler» and «Visiter» do not fit side by side at 200% text.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                phone?.let {
                    SntpMiniAction(
                        text = stringResource(R.string.ad_sponsor_contact),
                        icon = Icons.Filled.Phone,
                        onClick = { runCatching { uri.openUri("tel:$it") } },
                    )
                }
                link?.let {
                    SntpMiniAction(
                        text = stringResource(R.string.ad_sponsor_visit),
                        icon = Icons.Filled.Share,
                        onClick = { runCatching { uri.openUri(it) } },
                    )
                }
            }
        }
    }
}

/**
 * Stands where a rewarded ad would be. Watching it unlocks one shop's number,
 * and the unlock is written to disk so it is still there after a relaunch — the
 * user spent attention on it. Pro skips it. Kept as a card, not a fake countdown.
 */
@Composable
fun RewardedDialog(
    shop: Shop,
    sponsor: Sponsor?,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(SntpShape.sheet),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = Icons.Filled.Star,
                    tint = SntpColors.AmberDark,
                    background = SntpColors.Amber.copy(alpha = 0.20f),
                    size = 40.dp,
                    corner = 12.dp,
                    iconSize = 20.dp,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.ad_rewarded_title),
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
                Text(
                    text = shop.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = SntpColors.DeepGreen,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.ad_rewarded_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SntpColors.TextSecondary,
                )
                Spacer(Modifier.height(12.dp))
                SponsorSlot(sponsor = sponsor)
            }
        },
        confirmButton = {
            SntpButton(
                text = stringResource(R.string.ad_continue),
                onClick = onContinue,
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
