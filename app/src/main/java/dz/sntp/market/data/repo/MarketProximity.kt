package dz.sntp.market.data.repo

import dz.sntp.market.data.model.MarketInfo
import dz.sntp.market.data.model.Proximity
import dz.sntp.market.util.Geo

/** Fallback used when a market row carries a nonsense far radius. */
const val DEFAULT_FAR_RADIUS_M = 5000.0

/**
 * Distance plus the fix's own uncertainty, clamped exactly the way the server
 * clamps it (`trader-vote` / the reports trigger): accuracy is bounded to
 * `[0, far_radius]` before being added.
 *
 * The clamp matters in both directions. Without it a cell-tower fix claiming
 * ±9 km pushed the client figure past 20 km and the vote was refused locally
 * while the server would have accepted it (it clamps the claim to 5 km) — a
 * refusal for a vote that was never actually too far. And a trader whose fix
 * sat just inside the gate passed locally, then got a 403 "too far" from the
 * server. One function, one arithmetic, both sides agree.
 */
fun distanceWithAccuracy(
    lat: Double,
    lng: Double,
    accuracyM: Float,
    market: MarketInfo,
): Double {
    val clampMax = market.farRadiusM.takeIf { it > 0.0 } ?: DEFAULT_FAR_RADIUS_M
    val accuracy = accuracyM.toDouble()
        .takeIf { it.isFinite() }?.coerceIn(0.0, clampMax) ?: 0.0
    return Geo.distanceMeters(lat, lng, market.lat, market.lng) + accuracy
}

/**
 * The shop-pin gate, and it deliberately does NOT add the fix's accuracy.
 *
 * `submit-shop` compares the raw fix against `far_radius_m` — no accuracy term
 * at all. Reusing [proximityTo] here made the dialog refuse a pin the server
 * would have taken (a market-centre fix reported as ±3 km is 3 km of "distance"
 * that the server never counts), and told the trader to move closer for no
 * reason. Same number, both sides.
 */
fun withinShopRadius(
    lat: Double,
    lng: Double,
    market: MarketInfo,
): Boolean {
    val radius = market.farRadiusM.takeIf { it > 0.0 } ?: DEFAULT_FAR_RADIUS_M
    return Geo.distanceMeters(lat, lng, market.lat, market.lng) <= radius
}

/**
 * The tier a fix earns, by the same figure the server weighs. A vague fix must
 * never pass the client check only to be dropped as uncounted there — the
 * trader would be told his vote was accepted when nothing was recorded.
 */
fun proximityTo(
    lat: Double?,
    lng: Double?,
    accuracyM: Float,
    market: MarketInfo,
): Proximity {
    if (lat == null || lng == null) return Proximity.UNKNOWN
    val d = distanceWithAccuracy(lat, lng, accuracyM, market)
    return when {
        d <= market.voteRadiusM -> Proximity.INSIDE
        d <= market.farRadiusM -> Proximity.NEAR
        else -> Proximity.FAR
    }
}
