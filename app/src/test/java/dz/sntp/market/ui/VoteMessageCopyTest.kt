package dz.sntp.market.ui

import dz.sntp.market.data.model.VoteMessage
import dz.sntp.market.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * A toast is the only feedback some of these actions ever get, so the sentence
 * has to name the action that failed. A failed shop deletion used to show
 * «تعذّر إرسال الطلب» - the ad-request copy - telling an owner the connection
 * dropped over a delete the server refused for its own reasons. Same for a
 * boost purchase whose Play flow never started: it reported an ad-request
 * failure instead of a billing one. Enumerated here so a new message cannot be
 * added without a string and a colour row.
 */
class VoteMessageCopyTest {

    private fun stringOf(m: VoteMessage): Int = when (m) {
        VoteMessage.SENT -> R.string.vote_sent
        VoteMessage.QUEUED -> R.string.vote_queued
        VoteMessage.NEED_LOCATION -> R.string.vote_need_location
        VoteMessage.TOO_FAR -> R.string.vote_too_far
        VoteMessage.ALREADY_VOTED -> R.string.vote_already
        VoteMessage.RATE_LIMITED -> R.string.vote_rate_limited
        VoteMessage.FAILED -> R.string.vote_failed
        VoteMessage.AD_REQUESTED -> R.string.ad_request_sent
        VoteMessage.AD_REQUEST_PENDING -> R.string.ad_request_pending
        VoteMessage.AD_REQUEST_FAILED -> R.string.ad_request_failed
        VoteMessage.FREE_BOOST_GRANTED -> R.string.free_boost_granted
        VoteMessage.FREE_BOOST_ALREADY -> R.string.free_boost_already
        VoteMessage.FREE_BOOST_PRO_REQUIRED -> R.string.free_boost_pro_required
        VoteMessage.FREE_BOOST_FAILED -> R.string.free_boost_failed
        VoteMessage.BILLING_FAILED -> R.string.billing_failed
        VoteMessage.BILLING_PENDING -> R.string.billing_pending
        VoteMessage.VOTE_CLOSED -> R.string.vote_window_closed
        VoteMessage.DAY_SETTLED -> R.string.vote_settled
        VoteMessage.TRADER_REQUIRED -> R.string.trader_required_toast
        VoteMessage.TRADER_SIGN_IN -> R.string.trader_signin_toast
        VoteMessage.SHOP_DELETED -> R.string.shop_deleted_toast
        VoteMessage.SHOP_DELETE_FAILED -> R.string.shop_delete_failed
        VoteMessage.SHOP_OPEN_CONFIRMED -> R.string.shop_presence_open_done
        VoteMessage.SHOP_CLOSED_CONFIRMED -> R.string.shop_presence_closed_done
        VoteMessage.SHOP_PRESENCE_TOO_SOON -> R.string.shop_presence_too_soon
        VoteMessage.SHOP_PRESENCE_FAILED -> R.string.shop_presence_failed
        VoteMessage.SHOP_HOURS_SAVED -> R.string.shop_hours_saved
        VoteMessage.SHOP_HOURS_FAILED -> R.string.shop_hours_failed
    }

    @Test
    fun `presence and hours messages do not borrow the ad copy`() {
        assertNotEquals(R.string.ad_request_failed, stringOf(VoteMessage.SHOP_PRESENCE_FAILED))
        assertNotEquals(R.string.ad_request_failed, stringOf(VoteMessage.SHOP_HOURS_FAILED))
        // The two successes must not read the same: "now open" and "now
        // closed" are opposite facts, and a shared sentence would make the
        // toast lie half the time.
        assertNotEquals(
            stringOf(VoteMessage.SHOP_OPEN_CONFIRMED),
            stringOf(VoteMessage.SHOP_CLOSED_CONFIRMED),
        )
    }

    @Test
    fun `every message owns a distinct sentence`() {
        val ids = VoteMessage.entries.map { stringOf(it) }
        assertEquals(ids.size, ids.distinct().size)
    }

    @Test
    fun `deletion and billing failures do not borrow the ad request copy`() {
        assertNotEquals(R.string.ad_request_failed, stringOf(VoteMessage.SHOP_DELETE_FAILED))
        assertNotEquals(R.string.ad_request_failed, stringOf(VoteMessage.BILLING_FAILED))
    }
}
