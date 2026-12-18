package dz.sntp.market.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.billing.BillingManager
import dz.sntp.market.data.model.Tier
import dz.sntp.market.ui.components.IconTile
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.components.SntpInfoBanner
import dz.sntp.market.ui.components.StatusPill
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpDimens

/**
 * Three plans, prices shown even before Play answers so the offer is readable
 * offline. The buy buttons stay disabled until Play returns real product
 * details — a button that can only fail is worse than a disabled one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpgradeSheet(
    visible: Boolean,
    billingReady: Boolean,
    buyError: Boolean,
    prices: Map<String, String>,
    tier: Tier,
    activeSku: String?,
    onDismiss: () -> Unit,
    onBuy: (String) -> Unit,
) {
    if (!visible) return

    // A connected client is not the same as something being purchasable.
    //
    // `ready` comes from `queryProductDetails` returning products, but a product
    // can come back without a subscription offer (a console misconfiguration, or a
    // base plan that is not active yet). `buy()` then returns "offer_unavailable"
    // and the sheet printed "check your connection" — a lie about a working network
    // over a product the console will not sell. `prices` is built from the offer's
    // first pricing phase, so it is empty in exactly that case; requiring it keeps
    // the button disabled, which is the honest state.
    val productsKnown = prices.isNotEmpty()
    // Nothing on this sheet is purchasable while a live plan is held: the rows
    // would charge for a second Pro, and Play would treat it as an upgrade of a
    // subscription that is already running.
    val canBuy = billingReady && productsKnown && activeSku == null && tier == Tier.FREE

    // Fully expanded on open: this sheet exists to compare two plans, and a
    // half-height sheet hid the yearly price below the fold once the feature
    // list grew (monthly free ad, live countdown, trust details). The user
    // came to choose; show both choices.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SntpColors.Sand,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SntpDimens.lg)
                .padding(bottom = SntpDimens.xl)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = Icons.Filled.Star,
                    tint = SntpColors.AmberDark,
                    background = SntpColors.Amber.copy(alpha = 0.20f),
                    size = 44.dp,
                    corner = 14.dp,
                    iconSize = 22.dp,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.upgrade_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = SntpColors.TextPrimary,
                    fontWeight = FontWeight.Black,
                )
            }
            Spacer(Modifier.height(SntpDimens.md))
            SntpInfoBanner(
                text = stringResource(R.string.upgrade_promo),
                icon = Icons.Filled.Star,
                foreground = SntpColors.AmberDark,
                background = SntpColors.Amber.copy(alpha = 0.16f),
            )
            Spacer(Modifier.height(SntpDimens.lg))

            PlanCard(
                title = stringResource(R.string.plan_pro_monthly),
                // Play's own localized price wins; the string is only the offline
                // fallback so the offer is still readable without a connection.
                price = prices[BillingManager.SKU_PRO_MONTHLY]
                    ?: stringResource(R.string.plan_pro_monthly_price),
                features = stringResource(R.string.plan_pro_features),
                // Which row is paid for, not just which tier: both plans are PRO,
                // so keying the badge on the tier marked the monthly and the yearly
                // row "current" at once for a monthly subscriber.
                active = activeSku == BillingManager.SKU_PRO_MONTHLY,
                enabled = canBuy,
                onClick = { onBuy(BillingManager.SKU_PRO_MONTHLY) },
            )
            Spacer(Modifier.height(SntpDimens.sm))
            PlanCard(
                title = stringResource(R.string.plan_pro_yearly),
                price = prices[BillingManager.SKU_PRO_YEARLY]
                    ?: stringResource(R.string.plan_pro_yearly_price),
                features = stringResource(R.string.plan_pro_features),
                active = activeSku == BillingManager.SKU_PRO_YEARLY,
                enabled = canBuy,
                onClick = { onBuy(BillingManager.SKU_PRO_YEARLY) },
            )
            // The Boutique plan is deliberately not offered: nothing in the app
            // implements a verified shop page or a live "open now" badge, so
            // charging 2500 DZD for it would sell features that do not exist.
            // It is also no longer in BillingManager.SKUS, so it is never even
            // queried; the Tier stays in the model so a server grant still
            // resolves instead of silently reading as free.

            Spacer(Modifier.height(SntpDimens.md))
            Text(
                text = stringResource(upgradeCaptionRes(buyError, billingReady, productsKnown, tier)),
                style = MaterialTheme.typography.labelSmall,
                color = if (buyError) SntpColors.Closed else SntpColors.TextSecondary,
            )
        }
    }
}

/**
 * Which sentence the sheet prints under the two plan cards.
 *
 * Kept as a pure function of its inputs, not inline in the composable, because
 * this is the one line in the app that can tell a user something untrue about
 * their own money. It used to key «already Pro» on `activeSku == null`, so a
 * subscriber paying through Play fell through to the free-plan caption. That is
 * a logic bug, and here it is testable on the JVM instead of only on a device.
 */
@StringRes
internal fun upgradeCaptionRes(
    buyError: Boolean,
    billingReady: Boolean,
    productsKnown: Boolean,
    tier: Tier,
): Int = when {
    buyError -> R.string.upgrade_failed
    // Already Pro — whether the tier came from a live Play subscription or a
    // grant (the first-100 shop-owner promo, an admin grant). Both rows are
    // disabled in that state, so the free-plan caption would be wrong on someone
    // who is paying.
    tier != Tier.FREE -> R.string.upgrade_already_pro
    // Play answered but no product carries a usable offer, so no row can actually
    // be bought. "Not activated" is the honest message; "check your connection"
    // would send the user chasing a network that is fine.
    billingReady && !productsKnown -> R.string.upgrade_unavailable
    billingReady -> R.string.upgrade_free_note
    else -> R.string.upgrade_unavailable
}

@Composable
private fun PlanCard(
    title: String,
    price: String,
    features: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    SntpCard(
        containerColor = if (active) SntpColors.OpenBg else MaterialTheme.colorScheme.surface,
        borderColor = if (active) SntpColors.Open.copy(alpha = 0.5f) else SntpColors.Divider,
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = SntpColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = features,
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
            if (active) {
                StatusPill(
                    text = stringResource(R.string.upgrade_current),
                    foreground = SntpColors.Open,
                    background = SntpColors.OpenBg,
                )
            }
        }
        Spacer(Modifier.height(SntpDimens.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = price,
                style = MaterialTheme.typography.titleLarge,
                color = SntpColors.DeepGreen,
                fontWeight = FontWeight.Black,
                // The price takes the leftover width and wraps: at 200% text
                // «9 000 DZD / an» and «S'abonner» together are wider than the
                // sheet, and the button used to be pushed off its edge.
                modifier = Modifier.weight(1f),
            )
            if (!active) {
                Spacer(Modifier.width(SntpDimens.sm))
                SntpButton(
                    text = stringResource(R.string.upgrade_buy),
                    onClick = onClick,
                    enabled = enabled,
                    style = SntpButtonStyle.Primary,
                )
            }
        }
    }
}
