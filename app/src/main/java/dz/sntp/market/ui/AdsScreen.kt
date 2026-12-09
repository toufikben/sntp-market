package dz.sntp.market.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
) {
    val handler = LocalUriHandler.current
    if (adminRequests.isNotEmpty()) {
        AdminAdQueue(adminRequests, onActivateAd, onRejectAd)
        Spacer(Modifier.height(16.dp))
    }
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
                    onClick = { runCatching { handler.openUri(ADS_CONTACT_URL) } },
                )
            },
        )
        return
    }

    SectionHeader(
        title = stringResource(R.string.tab_offers),
        subtitle = stringResource(R.string.ad_paid_label),
    )
    Spacer(Modifier.height(12.dp))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEach { ad -> AdCard(ad) }
    }
}

@Composable
private fun AdCard(ad: AdItem) {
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
            AdCardBody(ad)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdCardBody(ad: AdItem) {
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
                    ad.url?.takeIf { it.isNotBlank() }?.let { url ->
                        SntpMiniAction(
                            text = stringResource(R.string.shop_website),
                            onClick = { runCatching { handler.openUri(url) } },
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

// A paying advertiser's first contact cannot be a GitHub issue tracker: that
// reads as a developer toy, not a market with an advertising rate card. The
// support mailbox is the channel the listing itself publishes.
/**
 * The owner's review queue, at the top of the offers tab. Rendered only when
 * the server returned pending requests for an admin caller; every other user
 * gets an empty list and this section does not exist.
 */
@Composable
private fun AdminAdQueue(
    requests: List<dz.sntp.market.data.model.AdRequest>,
    onActivate: (Long) -> Unit,
    onReject: (Long) -> Unit,
) {
    SectionHeader(title = stringResource(R.string.ad_admin_title))
    Spacer(Modifier.height(12.dp))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        requests.forEach { request ->
            SntpCard(contentPadding = SntpDimens.lg) {
                request.imagePath?.let { path ->
                    SntpRemoteImage(
                        path = path,
                        contentDescription = request.title,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp),
                        corner = 12.dp,
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Text(
                    text = request.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = SntpColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.ad_admin_days, request.days),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SntpColors.TextSecondary,
                )
                request.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = phone,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SntpColors.TextSecondary,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SntpButton(
                        text = stringResource(R.string.ad_admin_activate),
                        onClick = { onActivate(request.id) },
                    )
                    SntpButton(
                        text = stringResource(R.string.ad_admin_reject),
                        onClick = { onReject(request.id) },
                        style = SntpButtonStyle.Ghost,
                    )
                }
            }
        }
    }
}

private const val ADS_CONTACT_URL =
    "mailto:www.toufik.bendjeddah@gmail.com?subject=SNTP%20advertising%20request"
