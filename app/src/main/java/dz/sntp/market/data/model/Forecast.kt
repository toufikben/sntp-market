package dz.sntp.market.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ForecastRow(
    @SerialName("user_id") val userId: String,
    @SerialName("status") val status: String,
    @SerialName("opens_at") val opensAt: String? = null,
    @SerialName("closes_at") val closesAt: String? = null,
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class AnnouncementRow(
    @SerialName("status") val status: String,
    @SerialName("opens_at") val opensAt: String? = null,
    @SerialName("closes_at") val closesAt: String? = null,
    @SerialName("reason_ar") val reasonAr: String? = null,
    @SerialName("reason_fr") val reasonFr: String? = null,
)

/** What the week screen may claim about a future day. Null status = no claim. */
data class ForecastSummary(
    val voters: Int = 0,
    val status: String? = null,
    val percent: Int = 0,
    val opensAt: String? = null,
    val closesAt: String? = null,
    val fromAdmin: Boolean = false,
    val reasonAr: String? = null,
    val reasonFr: String? = null,
)

/**
 * Trader consensus for one day.
 *
 * Same bar as the live status: at least three distinct people and at least 60%
 * agreement. Rows are counted per user, not per row, so an edited forecast can
 * never inflate the crowd. Times come from the most recent voter among those
 * agreeing with the winning side.
 */
fun summarizeForecast(rows: List<ForecastRow>): ForecastSummary {
    if (rows.isEmpty()) return ForecastSummary()
    val distinct = rows.distinctBy { it.userId }
    val voters = distinct.size
    val open = distinct.count { it.status == "open" }
    val closed = distinct.count { it.status == "closed" }
    val total = open + closed
    if (total == 0) return ForecastSummary(voters = voters)

    val winning = if (open >= closed) "open" else "closed"
    val agreeing = if (winning == "open") open else closed
    val percent = Math.round(agreeing * 100.0 / total).toInt()
    val reached = voters >= 3 && percent >= 60

    val winner = distinct
        .filter { it.status == winning }
        .maxByOrNull { it.updatedAt }

    return ForecastSummary(
        voters = voters,
        status = if (reached) winning else null,
        percent = percent,
        opensAt = winner?.opensAt,
        closesAt = winner?.closesAt,
    )
}

/**
 * An admin announcement is authoritative for the days it covers. It is never
 * merged with trader rows: if it says closed, the day is closed regardless of
 * what the crowd believes.
 */
fun applyAnnouncement(summary: ForecastSummary, announcement: AnnouncementRow?): ForecastSummary {
    if (announcement == null) return summary
    return summary.copy(
        status = announcement.status,
        opensAt = announcement.opensAt,
        closesAt = announcement.closesAt,
        fromAdmin = true,
        reasonAr = announcement.reasonAr,
        reasonFr = announcement.reasonFr,
    )
}
