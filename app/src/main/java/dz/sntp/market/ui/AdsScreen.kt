package dz.sntp.market.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.AdItem
import dz.sntp.market.ui.theme.SntpColors

/**
 * The offers tab is visible to free and Pro users alike. Every card carries the
 * mandatory "إعلان مدفوع / Publicité payante" badge; a card without it is a bug,
 * so the badge is emitted unconditionally at the top of the card body.
 */
@Composable
fun AdsScreen(items: List<AdItem>) {
    val handler = LocalUriHandler.current
    if (items.isEmpty()) {
        Text(
            stringResource(R.string.ads_empty),
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            color = SntpColors.TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        TextButton(
            onClick = { runCatching { handler.openUri(ADS_CONTACT_URL) } },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.ads_book), color = SntpColors.DeepGreen)
        }
        return
    }
    LazyColumn {
        items(items) { ad -> AdCard(ad) }
    }
}

@Composable
private fun AdCard(ad: AdItem) {
    val handler = LocalUriHandler.current
    Card(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.ad_paid_label),
                color = SntpColors.AmberDark,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(ad.title, style = MaterialTheme.typography.titleLarge, color = SntpColors.TextPrimary)
            ad.description?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = SntpColors.TextPrimary, maxLines = 2)
            }
            if (ad.lat != null && ad.lng != null) {
                TextButton(onClick = {
                    val geo = "geo:${ad.lat},${ad.lng}?q=${ad.lat},${ad.lng}"
                    runCatching { handler.openUri(geo) }.onFailure {
                        runCatching {
                            handler.openUri(
                                "https://www.openstreetmap.org/?mlat=${ad.lat}&mlon=${ad.lng}" +
                                    "#map=17/${ad.lat}/${ad.lng}",
                            )
                        }
                    }
                }) {
                    Text(stringResource(R.string.shop_directions), color = SntpColors.DeepGreen)
                }
                Text(
                    stringResource(R.string.map_attribution),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
            ad.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                TextButton(onClick = { runCatching { handler.openUri("tel:$phone") } }) {
                    Text(phone, color = SntpColors.DeepGreen)
                }
            }
            ad.whatsapp?.takeIf { it.isNotBlank() }?.let { wa ->
                TextButton(onClick = { runCatching { handler.openUri("https://wa.me/$wa") } }) {
                    Text(stringResource(R.string.shop_whatsapp), color = SntpColors.DeepGreen)
                }
            }
            ad.url?.takeIf { it.isNotBlank() }?.let { url ->
                TextButton(onClick = { runCatching { handler.openUri(url) } }) {
                    Text(stringResource(R.string.shop_website), color = SntpColors.DeepGreen)
                }
            }
        }
    }
}

private const val ADS_CONTACT_URL =
    "https://github.com/toufikben/sntp-market/issues"
