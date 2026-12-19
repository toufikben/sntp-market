package dz.sntp.market.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One row of the usual weekly schedule. Times are "HH:mm" local, null = closed. */
@Serializable
data class DaySchedule(
    @SerialName("day") val day: Int,            // 1 = Monday … 7 = Sunday (ISO)
    @SerialName("open") val open: String? = null,
    @SerialName("close") val close: String? = null,
    @SerialName("note_ar") val noteAr: String? = null,
    @SerialName("note_fr") val noteFr: String? = null,
)

@Serializable
data class ShopDto(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("category") val category: String? = null,
    @SerialName("phone") val phone: String? = null,
    @SerialName("whatsapp") val whatsapp: String? = null,
    @SerialName("is_verified") val isVerified: Boolean = false,
    @SerialName("verified_owner") val verifiedOwner: Boolean = false,
    @SerialName("shop_number") val shopNumber: String? = null,
    @SerialName("keyboard") val keyboard: String? = null,
    @SerialName("lat") val lat: Double? = null,
    @SerialName("lng") val lng: Double? = null,
    @SerialName("description_ar") val descriptionAr: String? = null,
    @SerialName("description_fr") val descriptionFr: String? = null,
    @SerialName("image_path") val imagePath: String? = null,
    @SerialName("tags") val tags: List<String> = emptyList(),
    /**
     * The owner's confirmed state, or null. Computed on the server as
     * `presence` + `presence_until` so the window is enforced in one place:
     * a client clock that is an hour off cannot keep a shut shop green.
     */
    @SerialName("presence") val presence: String? = null,
    @SerialName("presence_until") val presenceUntil: String? = null,
    /** The owner's declared week, or an empty list when he never set one. */
    @SerialName("hours") val hours: List<DaySchedule> = emptyList(),
    /**
     * Server-computed on the `shops_public` view: this caller owns the shop
     * (by account or by linked device). The raw owner_device string is never
     * shipped to clients any more — it was an anon-readable device-link theft
     * key (see migration 0011).
     */
    @SerialName("mine") val mine: Boolean = false,
    /**
     * The owner holds an active Pro subscription. Used only for the directory
     * tiebreak (Pro first, then alphabetical) — never to hide a free shop.
     */
    @SerialName("is_pro_shop") val isProShop: Boolean = false,
)

/** What the dot on a shop says, and how much it actually knows. */
enum class ShopPresence {
    /** The owner tapped "open" and the window has not expired. */
    OPEN,
    /** The owner tapped "closed", or the last word was "closed" and still stands. */
    CLOSED,
    /** No confirmation, but right now falls inside the declared week. */
    SCHEDULED,
    /** Nothing known: no confirmation and no declared hours for today. */
    UNKNOWN,
}

data class Shop(
    val id: String,
    val name: String,
    val category: String?,
    val phone: String?,
    val whatsapp: String?,
    val isVerified: Boolean,
    val shopNumber: String?,
    val lat: Double? = null,
    val lng: Double? = null,
    val descriptionAr: String? = null,
    val descriptionFr: String? = null,
    val imagePath: String? = null,
    val tags: List<String> = emptyList(),
    /** Server-computed ownership for this caller (shops_public.mine). */
    val mine: Boolean = false,
    /** Owner is an active Pro subscriber (directory tiebreak only). */
    val isProShop: Boolean = false,
    /** Raw confirmed word from the server, still subject to its window. */
    val presence: String? = null,
    val presenceUntil: String? = null,
    /** The owner's declared week (empty = never declared). */
    val hours: List<DaySchedule> = emptyList(),
) {
    val hasPhone: Boolean get() = !phone.isNullOrBlank()
    /** No pin means no directions button; a fake map is worse than none. */
    val hasLocation: Boolean get() = lat != null && lng != null
}

/** A single community report, either fresh from the server or still queued on device. */
@Serializable
data class ReportDto(
    @SerialName("id") val id: String? = null,
    @SerialName("market_id") val marketId: String,
    @SerialName("status") val status: String,
    @SerialName("opens_at") val opensAt: String? = null,
    @SerialName("closes_at") val closesAt: String? = null,
    @SerialName("reason") val reason: String? = null,
    @SerialName("device_id") val deviceId: String,
    @SerialName("lat") val lat: Double? = null,
    @SerialName("lng") val lng: Double? = null,
    @SerialName("client_time") val clientTime: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

/** Where the user stands relative to the market, used to weight their vote. */
enum class Proximity { INSIDE, NEAR, FAR, UNKNOWN }

data class VoteOutcome(
    val accepted: Boolean,
    val queued: Boolean,
    val messageKind: VoteMessage,
)

enum class VoteMessage {
    SENT,
    QUEUED,
    NEED_LOCATION,
    TOO_FAR,
    ALREADY_VOTED,
    RATE_LIMITED,
    FAILED,
    AD_REQUESTED,
    AD_REQUEST_PENDING,
    AD_REQUEST_FAILED,
    FREE_BOOST_GRANTED,
    FREE_BOOST_ALREADY,
    FREE_BOOST_PRO_REQUIRED,
    FREE_BOOST_FAILED,
    BILLING_FAILED,
    BILLING_PENDING,
    VOTE_CLOSED,
    DAY_SETTLED,
    TRADER_REQUIRED,
    /**
     * A lock was tapped and Settings was opened on the trader form. Distinct
     * from [TRADER_REQUIRED] because that one is a refused vote, and telling a
     * shop owner his reputation vote failed when he asked to claim a shop
     * names the wrong action.
     */
    TRADER_SIGN_IN,
    SHOP_DELETED,
    SHOP_DELETE_FAILED,
    /** The owner's "we are open" tap was accepted. */
    SHOP_OPEN_CONFIRMED,
    /** The owner's "we are closed" tap was accepted. */
    SHOP_CLOSED_CONFIRMED,
    /** Same word again inside the 15-minute cooldown. */
    SHOP_PRESENCE_TOO_SOON,
    /** The presence write failed; the dot keeps whatever it said before. */
    SHOP_PRESENCE_FAILED,
    /** The declared week was stored. */
    SHOP_HOURS_SAVED,
    /** The week was refused (bad time, not your shop, Pro required). */
    SHOP_HOURS_FAILED,
}
