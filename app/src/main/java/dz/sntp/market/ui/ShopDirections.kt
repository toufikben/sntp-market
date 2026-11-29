package dz.sntp.market.ui

import dz.sntp.market.data.model.Shop
import java.net.URLEncoder

/** `geo:` works with Google Maps, OsmAnd, and most map apps; no SDK required. */
fun geoUri(shop: Shop): String? {
    val lat = shop.lat ?: return null
    val lng = shop.lng ?: return null
    val label = URLEncoder.encode(shop.name, "UTF-8").replace("+", "%20")
    return "geo:$lat,$lng?q=$lat,$lng($label)"
}

/**
 * Used when no map app handles `geo:`. OpenStreetMap on the web needs no install
 * and shows the same coordinates, with attribution.
 */
fun osmUri(shop: Shop): String? {
    val lat = shop.lat ?: return null
    val lng = shop.lng ?: return null
    return "https://www.openstreetmap.org/?mlat=$lat&mlon=$lng#map=17/$lat/$lng"
}
