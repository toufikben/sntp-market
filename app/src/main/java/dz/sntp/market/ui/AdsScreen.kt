package dz.sntp.market.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dz.sntp.market.data.model.Shop
import android.os.Build
import android.widget.Toast
import dz.sntp.market.R
import dz.sntp.market.data.model.AdItem
import dz.sntp.market.ui.components.EmptyState
import dz.sntp.market.ui.components.SectionHeader
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.components.SntpMiniAction
import dz.sntp.market.ui.components.StatusPill
import dz.sntp.market.ui.media.SntpRemoteImage
import dz.sntp.market.ui.media.storageImageUrl
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpDimens

/**
 * The offers tab. Every card carries the «VIP» badge plus the mandatory paid
 * disclosure right beside it; a card without the disclosure is a bug, so both
 * are the first thing emitted in the card.
 *
 * A plain `Column`, not a `LazyColumn`: the tab already lives inside a
 * `verticalScroll` container, and a lazy list measured with infinite height
 * throws as soon as the list has an item. The tab was only ever exercised with
 * an empty `ad_items` table, so the crash never fired in production.
 */
@Composable
fun AdsScreen(
    items: List<AdItem>,
    unreachable: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    /**
     * Pending advertiser requests awaiting the owner. Only ever non-empty for
     * an admin profile - the server decides, this is just the queue it returns.
     */
    adminRequests: List<dz.sntp.market.data.model.AdRequest> = emptyList(),
    onActivateAd: (Long) -> Unit = {},
    onRejectAd: (Long) -> Unit = {},
    /**
     * The shops this market knows, by id. An offer carries a `shop_id` and had
     * no way to say whose offer it was: the buyer read a paid card, liked it,
     * and could not reach the shop behind it without leaving for the directory
     * and searching for a name he had never been told.
     */
    shops: List<Shop> = emptyList(),
    onOpenShop: (Shop) -> Unit = {},
) {
    val shopIndex = remember(shops) { shops.associateBy { it.id } }
    var showAdvertise by remember { mutableStateOf(false) }
    // Admin-flavor only: in the public build AdminQueueHost is an empty stub
    // from src/public, so no review UI exists in the store binary at all.
    AdminQueueHost(adminRequests, onActivateAd, onRejectAd)
    if (items.isEmpty() && unreachable) {
        // "No connection" and "nothing on offer" are different facts. Saying the
        // first one looks like the second told a trader the market had no offers
        // while the phone simply had no signal.
        //
        // The retry belongs here, not in another tab: the previous wording sent
        // the reader to «Aujourd'hui» to press a button they could not see from
        // where they were standing.
        EmptyState(
            title = stringResource(R.string.ads_offline_title),
            body = stringResource(R.string.ads_offline_body),
            icon = Icons.Filled.Star,
            action = onRefresh?.let { retry ->
                {
                    SntpButton(
                        text = stringResource(R.string.refresh),
                        onClick = retry,
                    )
                }
            },
        )
        return
    }
    if (items.isEmpty()) {
        EmptyState(
            title = stringResource(R.string.ads_empty),
            body = stringResource(R.string.ad_placeholder_body),
            icon = Icons.Filled.Star,
            action = {
                SntpButton(
                    text = stringResource(R.string.ads_book),
                    onClick = { showAdvertise = true },
                )
            },
        )
        if (showAdvertise) {
            AdvertiseDialog(onDismiss = { showAdvertise = false })
        }
        return
    }

    SectionHeader(
        title = stringResource(R.string.tab_offers),
        subtitle = stringResource(R.string.ad_paid_label),
        trailing = {
            SntpMiniAction(
                text = stringResource(R.string.advertise_here),
                icon = Icons.Filled.Star,
                onClick = { showAdvertise = true },
            )
        },
    )
    Spacer(Modifier.height(12.dp))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEach { ad ->
            AdCard(
                ad = ad,
                // A `shop_id` that no longer resolves (shop deleted, or the
                // campaign is nationwide and belongs to another market) simply
                // shows no badge: a dead link is worse than no link.
                shop = ad.shopId?.let { shopIndex[it] },
                onOpenShop = onOpenShop,
            )
        }
    }
    if (showAdvertise) {
        AdvertiseDialog(onDismiss = { showAdvertise = false })
    }
}

@Composable
private fun AdCard(
    ad: AdItem,
    shop: Shop?,
    onOpenShop: (Shop) -> Unit,
) {
    val hasImage = storageImageUrl(ad.imagePath) != null
    // Zero padding when there is a photo: the image must reach the card edge,
    // and its top corners are cut by the card's own clip.
    SntpCard(contentPadding = if (hasImage) 0.dp else SntpDimens.lg) {
        if (hasImage) {
            SntpRemoteImage(
                path = ad.imagePath,
                contentDescription = ad.title,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f),
                corner = 0.dp,
            )
        }
        Column(Modifier.padding(if (hasImage) SntpDimens.lg else 0.dp)) {
            AdCardBody(ad = ad, shop = shop, onOpenShop = onOpenShop)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdCardBody(
    ad: AdItem,
    shop: Shop?,
    onOpenShop: (Shop) -> Unit,
) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    // «VIP» is the visible badge; the paid disclosure stays as a quiet caption
    // next to it, because a promoted card must never read as editorial content.
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusPill(
            text = stringResource(R.string.ad_vip),
            foreground = SntpColors.AmberDark,
            background = SntpColors.Amber.copy(alpha = 0.24f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.ad_paid_label),
            style = MaterialTheme.typography.labelSmall,
            color = SntpColors.TextSecondary,
        )
    }
        Spacer(Modifier.height(10.dp))
        Text(
            text = ad.title,
            style = MaterialTheme.typography.titleLarge,
            color = SntpColors.TextPrimary,
            fontWeight = FontWeight.Bold,
        )
        ad.description?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = SntpColors.TextSecondary,
            )
        }

        // Whose offer this is, and the door to it. The badge is a second line
        // under the title rather than a corner chip because the title is the
        // only thing the buyer already reads: attaching the shop there makes
        // the ownership obvious without competing with the VIP disclosure.
        shop?.let { owner ->
            val openLabel = stringResource(R.string.ad_open_shop, owner.name)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.ShoppingCart,
                    contentDescription = null,
                    tint = SntpColors.TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                TextButton(
                    onClick = { onOpenShop(owner) },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        // The accessible name must say where the tap goes: a
                        // bare shop name reads as plain text to TalkBack.
                        .semantics { contentDescription = openLabel },
                ) {
                    Text(
                        text = owner.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SntpColors.DeepGreen,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        if (ad.phone != null || ad.whatsapp != null || ad.url != null || (ad.lat != null && ad.lng != null)) {
            Spacer(Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ad.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                    SntpMiniAction(
                        text = phone,
                        icon = Icons.Filled.Phone,
                        onClick = { runCatching { handler.openUri("tel:$phone") } },
                    )
                }
                ad.whatsapp?.takeIf { it.isNotBlank() }?.let { wa ->
                    SntpMiniAction(
                        text = stringResource(R.string.shop_whatsapp),
                        onClick = {
                            // Same normalisation as the shops list: a stored number
                            // with «+» or spaces produced a wa.me link that opened
                            // WhatsApp's error page instead of the chat.
                            val digits = wa.replace("+", "").replace(" ", "")
                            runCatching { handler.openUri("https://wa.me/$digits") }
                        },
                    )
                }
            }
            if (ad.url != null || (ad.lat != null && ad.lng != null)) {
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ad.url?.takeIf { it.isNotBlank() }?.let { rawUrl ->
                        SntpMiniAction(
                            text = stringResource(R.string.shop_website),
                            // http(s) only: the owner types this string by hand in
                            // the admin app, and an ad row is exactly where a typo
                            // or a pasted `intent://`/`market://` target would be
                            // handed straight to the launcher.
                            onClick = {
                                normalizeWebUrl(rawUrl)?.let {
                                    runCatching { handler.openUri(it) }
                                }
                            },
                        )
                    }
                    if (ad.lat != null && ad.lng != null) {
                        val lat = ad.lat
                        val lng = ad.lng
                        SntpMiniAction(
                            text = stringResource(R.string.shop_directions),
                            icon = Icons.Filled.LocationOn,
                            onClick = {
                                // Any installed map app, not just the one whose SDK
                                // we happen to ship. Falls back to OSM on the web.
                                val geo = geoUri(lat, lng, ad.title)
                                runCatching { handler.openUri(geo!!) }.onFailure {
                                    osmUri(lat, lng)?.let { web ->
                                        runCatching { handler.openUri(web) }
                                    }
                                }
                            },
                        )
                        // A phone whose map intent resolves to nothing and that has
                        // no browser can still paste coordinates into a chat.
                        val coords = coordsText(lat, lng)
                        SntpMiniAction(
                            text = stringResource(R.string.copy_coords),
                            onClick = {
                                if (coords != null) {
                                    copyToClipboard(context, coords, "SNTP coordinates")
                                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                        Toast.makeText(
                                            context,
                                            R.string.copy_coords_done,
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }
                            },
                        )
                    }
                }
            }
            if (ad.lat != null && ad.lng != null) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.LocationOn,
                        contentDescription = null,
                        tint = SntpColors.TextSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.map_attribution),
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.TextSecondary,
                    )
                }
            }
        }
}

// Manual ad sales live in AdvertiseDialog/AdvertiseContacts: WhatsApp and
// email conversations the owner then activates in the admin app. Nothing in
// the offers tab opens a payment link - not having a card is the whole point
// of the manual path, and the conversation is where terms are agreed.
