package dz.sntp.market.data.repo

import dz.sntp.market.data.model.MarketInfo
import dz.sntp.market.data.model.Proximity
import dz.sntp.market.util.Geo

/**
 * Distance plus the fix's own uncertainty. The server weights a vote by the
 * same figure, so a vague fix must never pass the client check only to be
 * dropped as uncounted there — the trader would be told his vote was accepted
 * when nothing was recorded.
 */
fun proximityTo(
    lat: Double?,
    lng: Double?,
    accuracyM: Float,
    market: MarketInfo,
): Proximity {
    if (lat == null || lng == null) return Proximity.UNKNOWN
    val d = Geo.distanceMeters(lat, lng, market.lat, market.lng) + accuracyM.toDouble()
    return when {
        d <= market.voteRadiusM -> Proximity.INSIDE
        d <= market.farRadiusM -> Proximity.NEAR
        else -> Proximity.FAR
    }
}
