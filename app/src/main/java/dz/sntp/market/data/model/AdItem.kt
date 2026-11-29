package dz.sntp.market.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AdCampaignRef(
    @SerialName("active") val active: Boolean = false,
    @SerialName("starts_at") val startsAt: String = "",
    @SerialName("ends_at") val endsAt: String = "",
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
 * Defense in depth: even if RLS is broken or the server returns a stale cache,
 * an item without a live campaign window never reaches the UI. ISO-8601 strings
 * compare lexicographically when they share the same UTC "Z" format, which is
 * what PostgREST emits for timestamptz.
 */
fun filterLiveAds(items: List<AdItem>, nowUtc: String): List<AdItem> =
    items.filter { item ->
        val c = item.campaign
        c != null && c.active &&
            c.startsAt <= nowUtc && c.endsAt > nowUtc
    }.take(10)
