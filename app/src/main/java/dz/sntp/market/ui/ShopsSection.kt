package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.Shop
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.util.ArabicText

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
) {
    var query by remember { mutableStateOf("") }
    // Folded on both sides. The directory is Arabic, and a trader types «شلبي»
    // or «السعيد» with whichever hamza and final letter the keyboard offers: the
    // raw `contains` treated every variant as a different word, so a correct
    // search over seven shop names came back empty and the screen said there was
    // no match.
    val filtered = remember(query, shops) {
        if (query.isBlank()) shops
        else shops.filter {
            ArabicText.matches(it.name, query) ||
                it.category?.let { c -> ArabicText.matches(c, query) } == true
        }
    }

    Text(
        text = stringResource(R.string.shops_title),
        style = MaterialTheme.typography.titleLarge,
        color = SntpColors.TextPrimary,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(10.dp))

    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        label = { Text(stringResource(R.string.shops_search)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = SntpColors.DeepGreen,
            unfocusedBorderColor = SntpColors.Divider,
            focusedLabelColor = SntpColors.DeepGreen,
        ),
        modifier = Modifier.fillMaxWidth(),
    )

    Spacer(Modifier.height(8.dp))
    TextButton(onClick = onAddShop) {
        Text(stringResource(R.string.shop_add), color = SntpColors.DeepGreen)
    }

    Spacer(Modifier.height(12.dp))

    if (filtered.isEmpty()) {
        // An empty directory and a search that matched nothing are two different
        // facts. The tab printed "لا توجد محلات محفوظة بعد" — no shops saved yet —
        // over a full directory whenever a typo missed, telling the trader the
        // market has no shops instead of that the word was wrong.
        Text(
            text = if (query.isBlank()) {
                stringResource(R.string.shops_empty)
            } else {
                stringResource(R.string.shops_no_match, query.trim())
            },
            style = MaterialTheme.typography.bodyMedium,
            color = SntpColors.TextSecondary,
        )
        return
    }

    Column {
        filtered.forEach { shop ->
            ShopRow(
                shop = shop,
                isPro = isPro,
                unlocked = unlocked.contains(shop.id),
                onUnlock = { onUnlock(shop) },
                onOpen = { onOpenShop(shop) },
            )
            HorizontalDivider(color = SntpColors.Divider.copy(alpha = 0.5f))
        }
    }
}

@Composable
private fun ShopRow(
    shop: Shop,
    isPro: Boolean,
    unlocked: Boolean,
    onUnlock: () -> Unit,
    onOpen: () -> Unit,
) {
    val uri = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier
                    .weight(1f)
                    .clickable(onClick = onOpen),
            ) {
                Text(
                    text = shop.name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = SntpColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                val sub = listOfNotNull(
                    shop.category,
                    shop.shopNumber?.let { "#$it" },
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.TextSecondary,
                    )
                }
            }
            if (shop.isVerified) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(SntpColors.OpenBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        stringResource(R.string.shop_verified),
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.Open,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!shop.hasPhone) {
                Text(
                    text = "—",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SntpColors.TextSecondary,
                )
            } else if (isPro || unlocked) {
                TextButton(onClick = {
                    runCatching { uri.openUri("tel:${shop.phone}") }
                }) { Text(stringResource(R.string.shop_call), color = SntpColors.DeepGreen) }

                shop.whatsapp?.let { wa ->
                    TextButton(onClick = {
                        val digits = wa.replace("+", "").replace(" ", "")
                        runCatching { uri.openUri("https://wa.me/$digits") }
                    }) { Text(stringResource(R.string.shop_whatsapp), color = SntpColors.DeepGreen) }
                }
            } else {
                TextButton(onClick = onUnlock) {
                    Text(
                        stringResource(R.string.shop_watch_ad),
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.AmberDark,
                    )
                }
            }
        }
    }
}
