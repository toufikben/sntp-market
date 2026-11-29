package dz.sntp.market.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One row of `markets`. Everything the app needs to scope a market lives here:
 * the name pair, the coordinates used for the vote radius, and the two radii.
 */
@Serializable
data class MarketInfo(
    @SerialName("slug") val slug: String,
    @SerialName("name_ar") val nameAr: String,
    @SerialName("name_fr") val nameFr: String,
    @SerialName("area_ar") val areaAr: String? = null,
    @SerialName("area_fr") val areaFr: String? = null,
    @SerialName("lat") val lat: Double,
    @SerialName("lng") val lng: Double,
    @SerialName("vote_radius_m") val voteRadiusM: Double = 1200.0,
    @SerialName("far_radius_m") val farRadiusM: Double = 5000.0,
) {
    fun name(language: String): String = if (language == "fr") nameFr else nameAr
    fun area(language: String): String? = if (language == "fr") areaFr else areaAr
}
