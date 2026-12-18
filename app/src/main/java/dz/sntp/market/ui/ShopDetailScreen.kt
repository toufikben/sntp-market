package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import android.os.Build
import android.widget.Toast
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.Shop
import dz.sntp.market.ui.components.SectionHeader
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.components.SntpDivider
import dz.sntp.market.ui.components.ShopPresenceNote
import dz.sntp.market.ui.components.ShopPresenceTag
import dz.sntp.market.ui.components.StatusPill
import dz.sntp.market.ui.media.SntpRemoteImage
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.util.MarketTime

/** Full shop card: description, phone and a directions button only when pinned. */
@Composable
fun ShopDetailScreen(
    shop: Shop,
    onBack: () -> Unit,
    /**
     * The number is the paid slot on the list, so the detail page honours the
     * same rule. It used to print the phone and the WhatsApp link unconditionally,
     * which made the rewarded unlock a tap away from being free.
     */
    // No default: the number is the paid slot, so every caller must state
    // the unlock explicitly. A forgotten argument used to mean "unlocked".
    unlocked: Boolean,
    onUnlock: () -> Unit = {},
    /** Opens the ownership-claim dialog. Every claim is reviewed; nothing publishes. */
    onClaim: () -> Unit = {},
    /**
     * True when this device is the shop's recorded owner. Only then is the ad
     * request offered - the server re-checks the same fact, so showing the
     * button is a courtesy, not the authorization.
     */
    ownShop: Boolean = false,
    /** Asks the server to queue an ad for this shop. Null hides the action entirely. */
    onRequestAd: (() -> Unit)? = null,
    /** Play prices for the one-time 7-day ad boosts, keyed by SKU. Empty hides purchase. */
    boostPrices: Map<String, String> = emptyMap(),
    /** Starts the Play purchase flow for a boost SKU. */
    onBuyBoost: ((String) -> Unit)? = null,
    /** Active Pro gets one automatic free market ad per month (server grants it). */
    isPro: Boolean = false,
    /** This month's free boost is already spent - on this shop or another. */
    freeBoostClaimed: Boolean = false,
    /** Spends the monthly free boost on this shop. Null hides the action. */
    onClaimFreeBoost: (() -> Unit)? = null,
    /** Free-tier hint tap: opens the upgrade sheet. Null hides the hint. */
    onFreeBoostProRequired: (() -> Unit)? = null,
    /** Permanently deletes this shop (owner only, server re-checks). Null hides it. */
    onDeleteShop: (() -> Unit)? = null,
    /**
     * Claims are trader writes too: for guests the claim button becomes a
     * lock opening trader registration, instead of a form the server
     * always refuses.
     */
    isTrader: Boolean = true,
    onTraderRequired: (() -> Unit)? = null,
    /** A presence tap is on the wire; both state buttons wait. */
    presenceBusy: Boolean = false,
    /** A week save is on the wire; the dialog stays open and disabled. */
    hoursBusy: Boolean = false,
    /** Owner tapped "open now" (true) or "closed now" (false). */
    onTogglePresence: ((Boolean) -> Unit)? = null,
    /** Owner saved a declared week; null hides the editor. */
    onSaveShopHours: ((List<dz.sntp.market.data.model.DaySchedule>) -> Unit)? = null,
    /** Free-tier hint inside the owner panel: opens the upgrade sheet. */
    onUpgrade: (() -> Unit)? = null,
) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var showHours by remember { mutableStateOf(false) }
    // Computed once: the same value drives the header tag and the owner
    // panel's selected button, so the two can never disagree on one screen.
    val shopPresence = MarketTime.shopPresence(
        presence = shop.presence,
        presenceUntil = shop.presenceUntil,
        hours = shop.hours,
    )
    // The app ships `values/` (Arabic) and `values-fr/` only, so a phone set to
    // English shows Arabic. Reading the raw device locale picked the French
    // description on a phone whose every other word is Arabic.
    val language = dz.sntp.market.util.appLanguage(LocalContext.current)
    val initial = shop.name.trim().firstOrNull()?.toString() ?: "•"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = SntpColors.DeepGreen,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        if (shop.imagePath != null) {
            // The shopfront photo is the fastest way for a trader to recognise the
            // place; it is framed at 16:9 and clipped by the card itself.
            SntpCard(contentPadding = 0.dp) {
                SntpRemoteImage(
                    path = shop.imagePath,
                    contentDescription = shop.name,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f),
                    corner = 0.dp,
                )
            }
            Spacer(Modifier.height(10.dp))
        }
        SntpCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(SntpColors.SandDim),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = initial,
                        style = MaterialTheme.typography.headlineSmall,
                        color = SntpColors.DeepGreen,
                        fontWeight = FontWeight.Black,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = shop.name,
                            style = MaterialTheme.typography.headlineSmall,
                            color = SntpColors.TextPrimary,
                            fontWeight = FontWeight.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    // The state belongs beside the name, not under the photo:
                    // a fact the customer must scroll to find is a fact he
                    // will not use. Dot + words, never colour alone.
                    Spacer(Modifier.height(4.dp))
                    ShopPresenceTag(presence = shopPresence)
                    val sub = listOfNotNull(
                        shop.category,
                        shop.shopNumber?.let { "#$it" },
                    ).joinToString(" · ")
                    if (sub.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = SntpColors.TextSecondary,
                        )
                    }
                }
            }
            if (shop.isVerified) {
                Spacer(Modifier.height(12.dp))
                StatusPill(
                    text = stringResource(R.string.shop_verified),
                    foreground = SntpColors.Open,
                    background = SntpColors.OpenBg,
                )
            }
            // Today's declared window, when there is one. It is an addition to
            // the dot's own words, never a replacement: the dot says what is
            // confirmed NOW, the window says what the owner promised.
            val todayHours = MarketTime.shopHoursToday(shop.hours)
            if (todayHours?.open != null && todayHours.close != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(
                        R.string.shop_hours_today, todayHours.open, todayHours.close,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
            Spacer(Modifier.height(6.dp))
            ShopPresenceNote()
        }

        val description = if (language == "ar") shop.descriptionAr else shop.descriptionFr
        if (!description.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            SntpCard {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyLarge,
                    color = SntpColors.TextPrimary,
                )
            }
        }

        if (shop.hasPhone || shop.whatsapp != null) {
            Spacer(Modifier.height(12.dp))
            SntpCard {
                SectionHeader(title = stringResource(R.string.shop_call))
                Spacer(Modifier.height(12.dp))
                if (unlocked) {
                    shop.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                        SntpButton(
                            // An isolated LTR run: without it the leading «+» of
                            // an international number is reordered to the end in
                            // the Arabic paragraph, so «+213…» displayed as
                            // «213…+».
                            text = "\u2066$phone\u2069",
                            onClick = { runCatching { handler.openUri("tel:$phone") } },
                            modifier = Modifier.fillMaxWidth(),
                            icon = Icons.Filled.Phone,
                        )
                    }
                    shop.whatsapp?.takeIf { it.isNotBlank() }?.let { wa ->
                        Spacer(Modifier.height(8.dp))
                        SntpButton(
                            text = stringResource(R.string.shop_whatsapp),
                            onClick = {
                                val digits = wa.replace("+", "").replace(" ", "")
                                runCatching { handler.openUri("https://wa.me/$digits") }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            style = SntpButtonStyle.Secondary,
                        )
                    }
                } else {
                    // Same locked affordance as the list row, so the number is
                    // never reachable by simply opening the card.
                    Text(
                        text = stringResource(R.string.shop_watch_ad_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SntpColors.TextSecondary,
                    )
                    Spacer(Modifier.height(10.dp))
                    SntpButton(
                        text = stringResource(R.string.shop_watch_ad),
                        onClick = onUnlock,
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Filled.Lock,
                    )
                }
            }
        }

        if (shop.hasLocation) {
            Spacer(Modifier.height(12.dp))
            SntpCard {
                SectionHeader(title = stringResource(R.string.shop_directions))
                Spacer(Modifier.height(12.dp))
                SntpButton(
                    text = stringResource(R.string.shop_directions),
                    onClick = {
                        val geo = geoUri(shop)
                        val target = geo ?: osmUri(shop)
                        if (target != null) {
                            runCatching { handler.openUri(target) }.onFailure {
                                osmUri(shop)?.let { osm -> runCatching { handler.openUri(osm) } }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Filled.LocationOn,
                )
                Spacer(Modifier.height(8.dp))
                // Second way out: a phone with no map app and no browser still
                // has a chat window, and coordinates paste anywhere.
                val coords = coordsText(shop.lat, shop.lng)
                if (coords != null) {
                    SntpButton(
                        text = stringResource(R.string.copy_coords),
                        onClick = {
                            copyToClipboard(context, coords, "SNTP coordinates")
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                Toast.makeText(
                                    context,
                                    R.string.copy_coords_done,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        style = SntpButtonStyle.Secondary,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                // Required OSM attribution whenever an OSM link is presented.
                Text(
                    text = stringResource(R.string.map_attribution),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        SntpCard {
            Text(
                text = stringResource(R.string.shop_claim_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = SntpColors.TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            SntpDivider()
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
            ) {
                if (isTrader) {
                    SntpButton(
                        text = stringResource(R.string.shop_claim),
                        onClick = onClaim,
                        style = SntpButtonStyle.Ghost,
                    )
                } else {
                    SntpButton(
                        text = stringResource(R.string.shop_claim),
                        onClick = onTraderRequired ?: {},
                        style = SntpButtonStyle.Ghost,
                        icon = Icons.Filled.Lock,
                    )
                }
            }
        }

        // Owner controls come first, above the paid actions: the state of the
        // shop is free information the customer needs; the boosts are how the
        // owner gets seen. Putting the sale on top of the truth was backwards.
        if (ownShop && onTogglePresence != null) {
            Spacer(Modifier.height(12.dp))
            OwnerShopPanel(
                presence = shopPresence,
                isPro = isPro,
                isTrader = isTrader,
                busy = presenceBusy,
                onTogglePresence = onTogglePresence,
                onEditHours = { showHours = true },
                onUpgrade = onUpgrade ?: {},
                onTraderRequired = onTraderRequired,
            )
            if (showHours && onSaveShopHours != null) {
                ShopHoursDialog(
                    initial = shop.hours,
                    saving = hoursBusy,
                    onDismiss = { showHours = false },
                    onSave = { hours ->
                        showHours = false
                        onSaveShopHours(hours)
                    },
                )
            }
        }

        if (ownShop && (onRequestAd != null || onBuyBoost != null || onDeleteShop != null ||
                onClaimFreeBoost != null || onFreeBoostProRequired != null)) {
            Spacer(Modifier.height(12.dp))
            SntpCard {
                val freeBoostShown = (isPro && onClaimFreeBoost != null) ||
                    (!isPro && onFreeBoostProRequired != null)
                // Trader writes only: a guest who owns the shop by DEVICE
                // (mine=true after trader logout) still cannot request ads or
                // claim the free boost — the servers refuse unconfirmed
                // callers, so the buttons become locks instead of dead ends.
                onRequestAd?.let { request ->
                    if (isTrader) {
                        SntpButton(
                            text = stringResource(R.string.ad_request_shop),
                            icon = Icons.Filled.Star,
                            onClick = request,
                            style = SntpButtonStyle.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        SntpButton(
                            text = stringResource(R.string.ad_request_shop),
                            icon = Icons.Filled.Lock,
                            onClick = onTraderRequired ?: {},
                            style = SntpButtonStyle.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                // The monthly free boost: automatic for active Pro - the server
                // checks the entitlement and publishes the campaign itself, so
                // nothing waits for the owner. One grant per month (any shop);
                // after it is spent the button stays as a disabled receipt.
                if (!isTrader && onClaimFreeBoost != null) {
                    // Guest owner: the free boost is a trader grant — lock it
                    // to registration rather than a server refusal.
                    if (onRequestAd != null) Spacer(Modifier.height(10.dp))
                    SntpButton(
                        text = stringResource(R.string.ad_free_boost_pro),
                        icon = Icons.Filled.Lock,
                        onClick = onTraderRequired ?: {},
                        style = SntpButtonStyle.Ghost,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (isPro && onClaimFreeBoost != null) {
                    if (onRequestAd != null) Spacer(Modifier.height(10.dp))
                    if (freeBoostClaimed) {
                        SntpButton(
                            text = stringResource(R.string.ad_free_boost_used),
                            icon = Icons.Filled.CheckCircle,
                            onClick = {},
                            enabled = false,
                            style = SntpButtonStyle.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        SntpButton(
                            text = stringResource(R.string.ad_free_boost_claim),
                            icon = Icons.Filled.Star,
                            onClick = onClaimFreeBoost,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else if (!isPro && onFreeBoostProRequired != null) {
                    if (onRequestAd != null) Spacer(Modifier.height(10.dp))
                    SntpButton(
                        text = stringResource(R.string.ad_free_boost_pro),
                        icon = Icons.Filled.Lock,
                        onClick = onFreeBoostProRequired,
                        style = SntpButtonStyle.Ghost,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                // Instant Play boosts (7 days, consumable): shown only when
                // Play returned real prices for this device's country.
                onBuyBoost?.let { buy ->
                    boostPrices[dz.sntp.market.data.billing.BillingManager.SKU_AD_MARKET_7D]?.let { price ->
                        if (onRequestAd != null || freeBoostShown) Spacer(Modifier.height(10.dp))
                        SntpButton(
                            text = stringResource(R.string.ad_boost_buy_market, price),
                            icon = Icons.Filled.Star,
                            onClick = { buy(dz.sntp.market.data.billing.BillingManager.SKU_AD_MARKET_7D) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    boostPrices[dz.sntp.market.data.billing.BillingManager.SKU_AD_NATIONAL_7D]?.let { price ->
                        Spacer(Modifier.height(10.dp))
                        SntpButton(
                            text = stringResource(R.string.ad_boost_buy_national, price),
                            icon = Icons.Filled.LocationOn,
                            onClick = { buy(dz.sntp.market.data.billing.BillingManager.SKU_AD_NATIONAL_7D) },
                            style = SntpButtonStyle.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                onDeleteShop?.let { delete ->
                    Spacer(Modifier.height(14.dp))
                    SntpDivider()
                    Spacer(Modifier.height(10.dp))
                    SntpButton(
                        text = stringResource(R.string.shop_delete_button),
                        icon = Icons.Filled.Delete,
                        onClick = { confirmDelete = true },
                        style = SntpButtonStyle.Ghost,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (confirmDelete) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { confirmDelete = false },
                            title = { Text(stringResource(R.string.shop_delete_title)) },
                            text = { Text(stringResource(R.string.shop_delete_body)) },
                            confirmButton = {
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        confirmDelete = false
                                        delete()
                                    },
                                ) {
                                    Text(
                                        stringResource(R.string.shop_delete_confirm),
                                        color = SntpColors.Closed,
                                    )
                                }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(
                                    onClick = { confirmDelete = false },
                                ) {
                                    Text(stringResource(R.string.cancel))
                                }
                            },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(28.dp))
    }
}
