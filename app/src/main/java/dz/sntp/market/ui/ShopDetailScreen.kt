package dz.sntp.market.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.Shop
import dz.sntp.market.ui.theme.SntpColors

/** Full shop card: description, phone and a directions button only when pinned. */
@Composable
fun ShopDetailScreen(
    shop: Shop,
    onBack: () -> Unit,
    /** Opens the ownership-claim dialog. Every claim is reviewed; nothing publishes. */
    onClaim: () -> Unit = {},
) {
    val handler = LocalUriHandler.current
    // The app ships `values/` (Arabic) and `values-fr/` only, so a phone set to
    // English shows Arabic. Reading the raw device locale picked the French
    // description on a phone whose every other word is Arabic.
    val language = dz.sntp.market.util.appLanguage(androidx.compose.ui.platform.LocalContext.current)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        TextButton(onClick = onBack) {
            Text(stringResource(R.string.back), color = SntpColors.DeepGreen)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = shop.name,
            style = MaterialTheme.typography.headlineSmall,
            color = SntpColors.TextPrimary,
            fontWeight = FontWeight.Bold,
        )
        val description = if (language == "ar") shop.descriptionAr else shop.descriptionFr
        if (!description.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(description, color = SntpColors.TextPrimary)
        }
        val sub = listOfNotNull(
            shop.category,
            shop.shopNumber?.let { "#$it" },
        ).joinToString(" · ")
        if (sub.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(sub, color = SntpColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
        }
        if (shop.hasPhone) {
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = { runCatching { handler.openUri("tel:${shop.phone}") } }) {
                Text(stringResource(R.string.shop_call), color = SntpColors.DeepGreen)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.shop_claim_hint),
            style = MaterialTheme.typography.labelSmall,
            color = SntpColors.TextSecondary,
        )
        TextButton(onClick = onClaim) {
            Text(stringResource(R.string.shop_claim), color = SntpColors.DeepGreen)
        }
        if (shop.hasLocation) {
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = {
                val geo = geoUri(shop)
                val target = geo ?: osmUri(shop)
                if (target != null) {
                    runCatching { handler.openUri(target) }.onFailure {
                        osmUri(shop)?.let { osm -> runCatching { handler.openUri(osm) } }
                    }
                }
            }) {
                Text(stringResource(R.string.shop_directions), color = SntpColors.DeepGreen)
            }
            // Required OSM attribution whenever an OSM link is presented.
            Text(
                stringResource(R.string.map_attribution),
                style = MaterialTheme.typography.labelSmall,
                color = SntpColors.TextSecondary,
            )
        }
    }
}
