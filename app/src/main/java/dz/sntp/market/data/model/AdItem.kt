package dz.sntp.market.data.model

import dz.sntp.market.util.IsoTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AdCampaignRef(
    @SerialName("active") val active: Boolean = false,
    @SerialName("starts_at") val startsAt: String = "",
    @SerialName("ends_at") val endsAt: String = "",
    /** Which market the campaign was published under. */
    @SerialName("market_slug") val marketSlug: String? = null,
    /**
     * VIP campaigns paid for national reach: shown in every market, not only
     * the one they were created under. Defaults to false so an older server
     * that has no such column keeps working unchanged.
     */
    @SerialName("nationwide") val nationwide: Boolean = false,
)

@Serializable
data class AdItem(
    @SerialName("id") val id: Long = 0,
    @SerialName("campaign_id") val campaignId: Long = 0,
    @SerialName("shop_id") val shopId: String? = null,
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String? = null,
    @SerialName("image_path") val imagePath: String? = null,
    @SerialName("phone") val phone: String? = null,
    @SerialName("whatsapp") val whatsapp: String? = null,
    @SerialName("url") val url: String? = null,
    @SerialName("lat") val lat: Double? = null,
    @SerialName("lng") val lng: Double? = null,
    @SerialName("campaigns") val campaign: AdCampaignRef? = null,
)

/**
 * One advertiser's pending ad request, as the admin-ads `list` action returns
 * it. Only ever fetched when the caller is an admin: RLS on ad_requests is
 * admin-only, so a normal user's identical request comes back empty.
 */
@Serializable
data class AdRequest(
    @SerialName("id") val id: Long = 0,
    @SerialName("shop_id") val shopId: String = "",
    @SerialName("advertiser_name") val advertiserName: String = "",
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String? = null,
    @SerialName("image_path") val imagePath: String? = null,
    @SerialName("phone") val phone: String? = null,
    @SerialName("whatsapp") val whatsapp: String? = null,
    @SerialName("days") val days: Int = 10,
    @SerialName("nationwide") val nationwide: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
)

/**
 * Defense in depth: even if RLS is broken or the server returns a stale cache,
 * an item without a live campaign window never reaches the UI.
 *
 * Compared as instants, not as strings. PostgREST emits `timestamptz` as
 * `2026-12-01T05:42:32.794778+00:00`, so the old lexicographic comparison against
 * an `...Z` string compared two different formats: `+` sorts above `Z`, so a
 * campaign that had already ended could still compare as live, and one starting
 * in a later second could compare as already started.
 */
fun filterLiveAds(
    items: List<AdItem>,
    nowUtc: String,
    marketSlug: String? = null,
): List<AdItem> {
    val now = IsoTime.toEpochMs(nowUtc)
    if (now <= 0L) return emptyList()
    return items.filter { item ->
        val c = item.campaign ?: return@filter false
        if (!c.active) return@filter false
        // A national campaign belongs to no single market; every screen shows it.
        val inScope = marketSlug == null || c.nationwide || c.marketSlug == marketSlug
        if (!inScope) return@filter false
        val from = IsoTime.toEpochMs(c.startsAt)
        val to = IsoTime.toEpochMs(c.endsAt)
        from > 0L && to > 0L && from <= now && to > now
    }.take(10)
}
