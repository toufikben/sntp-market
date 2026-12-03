package dz.sntp.market.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import dz.sntp.market.BuildConfig
import dz.sntp.market.ui.theme.SntpColors

/**
 * Where a stored photo lives. `shops.image_path` and `ad_items.image_path` hold a
 * path inside the public `shop-images` bucket (uploads are re-encoded to WebP by
 * the `submit-shop` function), not a URL. A merchant may also hand us a full
 * https link, so both forms are accepted.
 *
 * Returns null when the path is empty or the build has no Supabase URL: the
 * caller then renders no image at all instead of a broken frame.
 */
fun storageImageUrl(path: String?): String? {
    val raw = path?.trim().orEmpty()
    if (raw.isEmpty()) return null
    if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
        return raw
    }
    val base = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
    if (base.isEmpty()) return null
    // Paths are folder/style.webp; only spaces need escaping in practice, and
    // Uri.encode would also escape the slashes that are part of the key.
    val key = raw.trimStart('/').replace(" ", "%20")
    return "$base/storage/v1/object/public/shop-images/$key"
}

/**
 * A remote photo with a sand placeholder while it loads and on failure. The
 * placeholder is deliberately quiet: an offer without a working photo must still
 * read as an offer, not as a broken app.
 */
@Composable
fun SntpRemoteImage(
    path: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    corner: Dp = 18.dp,
) {
    val url = storageImageUrl(path)
    val shape = RoundedCornerShape(corner)
    SubcomposeAsyncImage(
        model = ImageRequest.Builder(LocalContext.current)
            .data(url)
            .crossfade(180)
            .build(),
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier.clip(shape),
        loading = { Placeholder() },
        error = { Placeholder() },
    )
}

@Composable
private fun Placeholder() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SntpColors.SandDim),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Star,
            contentDescription = null,
            tint = SntpColors.TextSecondary.copy(alpha = 0.35f),
            modifier = Modifier.fillMaxSize(0.22f),
        )
    }
}
