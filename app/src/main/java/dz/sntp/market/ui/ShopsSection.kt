package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.Shop
import dz.sntp.market.ui.components.EmptyState
import dz.sntp.market.ui.components.SectionHeader
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.components.SntpMiniAction
import dz.sntp.market.ui.components.ShopPresenceTag
import dz.sntp.market.ui.media.SntpRemoteImage
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.util.ArabicText
import dz.sntp.market.util.MarketTime

/**
 * The shop directory. Free users see names and categories; the telephone number
 * is the rewarded slot. That keeps one ad where the user actively wants
 * something instead of three ads where they do not.
 */
@Composable
fun ShopsSection(
    shops: List<Shop>,
    isPro: Boolean,
    unlocked: Set<String>,
    onUnlock: (Shop) -> Unit,
    onOpenShop: (Shop) -> Unit,
    onAddShop: () -> Unit,
    /**
     * Add-shop is a trader write: guests see a lock that opens Settings
     * instead of a form whose every submit the server refuses.
     */
    isTrader: Boolean = true,
    onTraderRequired: () -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    // Category chips over the same list the search filters: a trader who knows
    // he wants shoes should not have to spell the category to get them. Null
    // (the «الكل» chip) means no category filter.
    var category by remember { mutableStateOf<String?>(null) }
    var mineOnly by remember { mutableStateOf(false) }
    val categories = remember(shops) {
        shops.mapNotNull { it.category?.takeIf { c -> c.isNotBlank() } }.distinct()
    }
    val hasMine = shops.any { it.mine }
    // Folded on both sides. The directory is Arabic, and a trader types «شلبي»
    // or «السعيد» with whichever hamza and final letter the keyboard offers: the
    // raw `contains` treated every variant as a different word, so a correct
    // search over seven shop names came back empty and the screen said there was
    // no match.
    val filtered = remember(query, shops, category, mineOnly) {
        val mine = if (mineOnly) shops.filter { it.mine } else shops
        val byCategory = if (category == null) mine else mine.filter { it.category == category }
        if (query.isBlank()) byCategory
        else byCategory.filter {
            ArabicText.matches(it.name, query) ||
                it.category?.let { c -> ArabicText.matches(c, query) } == true
        }
    }

    SectionHeader(
        title = stringResource(R.string.shops_title),
        trailing = {
            if (isTrader) {
                SntpMiniAction(
                    text = stringResource(R.string.shop_add),
                    icon = Icons.Filled.Add,
                    onClick = onAddShop,
                )
            } else {
                SntpMiniAction(
                    text = stringResource(R.string.shop_add),
                    icon = Icons.Filled.Lock,
                    tint = SntpColors.AmberDark,
                    onClick = onTraderRequired,
                )
            }
        },
    )
    Spacer(Modifier.height(12.dp))

    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        placeholder = { Text(stringResource(R.string.shops_search)) },
        singleLine = true,
        leadingIcon = {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = SntpColors.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        },
        trailingIcon = if (query.isNotBlank()) {
            {
                IconButton(onClick = { query = "" }) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.close),
                        tint = SntpColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        } else {
            null
        },
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = SntpColors.DeepGreen,
            unfocusedBorderColor = SntpColors.Divider,
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            cursorColor = SntpColors.DeepGreen,
        ),
        modifier = Modifier.fillMaxWidth(),
    )

    if (categories.size > 1 || hasMine) {
        Spacer(Modifier.height(10.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hasMine) {
                item {
                    CategoryChip(
                        label = stringResource(R.string.shop_mine_only),
                        selected = mineOnly,
                        onClick = { mineOnly = !mineOnly },
                    )
                }
            }
            item {
                CategoryChip(
                    label = stringResource(R.string.shops_all_categories),
                    selected = category == null,
                    onClick = { category = null },
                )
            }
            items(categories, key = { it }) { c ->
                CategoryChip(
                    label = c,
                    selected = category == c,
                    onClick = { category = if (category == c) null else c },
                )
            }
        }
    }

    Spacer(Modifier.height(14.dp))

    if (filtered.isEmpty()) {
        // An empty directory and a search that matched nothing are two different
        // facts. The tab printed "لا توجد محلات محفوظة بعد" — no shops saved yet —
        // over a full directory whenever a typo missed, telling the trader the
        // market has no shops instead of that the word was wrong.
        if (query.isBlank()) {
            EmptyState(
                title = stringResource(R.string.shops_empty),
                icon = Icons.Filled.ShoppingCart,
                action = {
                    if (isTrader) {
                        SntpButton(
                            text = stringResource(R.string.shop_add),
                            onClick = onAddShop,
                            icon = Icons.Filled.Add,
                        )
                    } else {
                        SntpButton(
                            text = stringResource(R.string.shop_add),
                            onClick = onTraderRequired,
                            icon = Icons.Filled.Lock,
                        )
                    }
                },
            )
        } else {
            EmptyState(
                title = stringResource(R.string.shops_no_match, query.trim()),
                icon = Icons.Filled.Search,
            )
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        filtered.forEach { shop ->
            ShopRow(
                shop = shop,
                isPro = isPro,
                unlocked = unlocked.contains(shop.id),
                onUnlock = { onUnlock(shop) },
                onOpen = { onOpenShop(shop) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShopRow(
    shop: Shop,
    isPro: Boolean,
    unlocked: Boolean,
    onUnlock: () -> Unit,
    onOpen: () -> Unit,
) {
    val uri = LocalUriHandler.current
    val initial = shop.name.trim().firstOrNull()?.toString() ?: "•"

    SntpCard(
        onClick = onOpen,
        contentPadding = 14.dp,
    ) {
        // Top-aligned: with the contact actions the name column is three lines
        // tall, and a centred 46dp tile floated halfway down the left edge with
        // the shop name orphaned above it.
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SntpColors.SandDim),
                contentAlignment = Alignment.Center,
            ) {
                if (shop.imagePath != null) {
                    // Shop photos come from the moderated claim flow: the edge
                    // function re-encodes to WebP, so a merchant's camera JPEG
                    // never reaches the bucket. Falls back to the initial tile.
                    SntpRemoteImage(
                        path = shop.imagePath,
                        contentDescription = shop.name,
                        modifier = Modifier.fillMaxSize(),
                        corner = 14.dp,
                    )
                } else {
                    Text(
                        text = initial,
                        style = MaterialTheme.typography.titleLarge,
                        color = SntpColors.DeepGreen,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = shop.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = SntpColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (shop.isVerified) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = stringResource(R.string.shop_verified),
                            tint = SntpColors.Open,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                val sub = listOfNotNull(
                    shop.category,
                    shop.shopNumber?.let { "#$it" },
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // The dot says what is known, and says how it knows: a
                // confirmed open is the owner's word, "per schedule" is the
                // timetable. The line travels with the dot so colour is never
                // the only channel.
                val presence = MarketTime.shopPresence(
                    presence = shop.presence,
                    presenceUntil = shop.presenceUntil,
                    hours = shop.hours,
                )
                Spacer(Modifier.height(4.dp))
                ShopPresenceTag(presence = presence)

                if (shop.hasPhone) {
                    Spacer(Modifier.height(8.dp))
                    // Wraps instead of pushing the second action off-screen: at
                    // 200% text a phone number and «واتساب» do not fit on one line.
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isPro || unlocked) {
                            SntpMiniAction(
                                text = stringResource(R.string.shop_call),
                                icon = Icons.Filled.Phone,
                                onClick = {
                                    runCatching { uri.openUri("tel:${shop.phone}") }
                                },
                            )
                            shop.whatsapp?.let { wa ->
                                SntpMiniAction(
                                    text = stringResource(R.string.shop_whatsapp),
                                    onClick = {
                                        val digits = wa.replace("+", "").replace(" ", "")
                                        runCatching { uri.openUri("https://wa.me/$digits") }
                                    },
                                )
                            }
                        } else {
                            SntpMiniAction(
                                text = stringResource(R.string.shop_watch_ad),
                                icon = Icons.Filled.Lock,
                                tint = SntpColors.AmberDark,
                                onClick = onUnlock,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = SntpColors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) SntpColors.DeepGreen else MaterialTheme.colorScheme.surface
    val fg = if (selected) SntpColors.TextOnDark else SntpColors.TextPrimary
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50.dp))
            .background(bg)
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}
