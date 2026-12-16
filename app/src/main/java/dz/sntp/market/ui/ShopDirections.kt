package dz.sntp.market.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import dz.sntp.market.data.model.Shop
import java.net.URLEncoder

/** `geo:` works with Google Maps, OsmAnd, and most map apps; no SDK required. */
fun geoUri(shop: Shop): String? = geoUri(shop.lat, shop.lng, shop.name)

/** Same thing for coordinates that do not belong to a [Shop] — offers, for one. */
fun geoUri(lat: Double?, lng: Double?, label: String? = null): String? {
    if (lat == null || lng == null) return null
    if (label.isNullOrBlank()) return "geo:$lat,$lng?q=$lat,$lng"
    val encoded = URLEncoder.encode(label, "UTF-8").replace("+", "%20")
    return "geo:$lat,$lng?q=$lat,$lng($encoded)"
}

/**
 * Used when no map app handles `geo:`. OpenStreetMap on the web needs no install
 * and shows the same coordinates, with attribution.
 */
fun osmUri(shop: Shop): String? = osmUri(shop.lat, shop.lng)

fun osmUri(lat: Double?, lng: Double?): String? {
    if (lat == null || lng == null) return null
    return "https://www.openstreetmap.org/?mlat=$lat&mlon=$lng#map=17/$lat/$lng"
}

/**
 * The coordinates as text, for pasting into whatever map the trader already
 * trusts. A phone whose `geo:` intent resolves to nothing, and that has no
 * browser, still has a notes app and a chat.
 */
fun coordsText(lat: Double?, lng: Double?): String? {
    if (lat == null || lng == null) return null
    return "$lat, $lng"
}

/** API 33+ shows its own clipboard confirmation; callers drop their toast there. */
fun copyToClipboard(context: Context, text: String, label: String = "SNTP") {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText(label, text))
}

/**
 * The launchable form of a stored web address, or null when it is not one.
 *
 * Ad links are typed by the owner into the admin app; the server stores them
 * verbatim (`request-ad` deliberately does not need to be strict about a
 * partner's site). Handing the raw string to `LocalUriHandler` lets a typo like
 * `mailto:` or a pasted `intent://…` reach the launcher, which is a redirect
 * any other app can claim. Only http(s) leaves the app, and a bare domain gets
 * `https://` so `example.dz` opens instead of silently doing nothing.
 */
fun normalizeWebUrl(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val lower = trimmed.lowercase()
    return when {
        lower.startsWith("https://") || lower.startsWith("http://") -> trimmed
        // A scheme we do not launch, but not a bare host either: refuse it.
        lower.contains(":") -> null
        else -> "https://$trimmed"
    }
}
