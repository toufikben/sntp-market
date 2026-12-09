package dz.sntp.market.ui

import dz.sntp.market.R
import dz.sntp.market.data.model.Tier
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The sentence under the two plan cards is the only line in the app that can tell
 * a user something untrue about their own money, so it is a pure function and it
 * is tested here, on the JVM, instead of only through the emulator.
 *
 * The bug that motivated the extraction: the «already Pro» branch was keyed on
 * `activeSku == null`, so a subscriber paying through Google Play fell through to
 * the free-plan caption and was told «الخطة المجانية تشمل…» while being charged.
 */
class UpgradeCaptionTest {

    private fun caption(
        buyError: Boolean = false,
        billingReady: Boolean = true,
        productsKnown: Boolean = true,
        tier: Tier = Tier.FREE,
    ) = upgradeCaptionRes(buyError, billingReady, productsKnown, tier)

    @Test
    fun aPayErrorIsReportedBeforeAnythingElse() {
        assertEquals(R.string.upgrade_failed, caption(buyError = true, tier = Tier.PRO))
    }

    /** The regression: paying through Play must never read as the free plan. */
    @Test
    fun aPayingSubscriberIsToldTheyAlreadyHavePro() {
        assertEquals(R.string.upgrade_already_pro, caption(tier = Tier.PRO))
    }

    /** A promo grant holds the same tier without a Play SKU, and the same sentence. */
    @Test
    fun aGrantedProHearsTheSameThing() {
        assertEquals(R.string.upgrade_already_pro, caption(tier = Tier.PRO, productsKnown = false))
    }

    /**
     * Play answered but no product carries an offer — the state outside the one
     * country the plans are sellable in. «Not enabled» is true; «check your
     * connection» would send the user chasing a working network.
     */
    @Test
    fun noOfferIsNotABlamelessConnectionError() {
        assertEquals(R.string.upgrade_unavailable, caption(productsKnown = false))
    }

    @Test
    fun aFreeUserWithWorkingBillingReadsWhatTheFreePlanIncludes() {
        assertEquals(R.string.upgrade_free_note, caption())
    }

    @Test
    fun billingNotReadyYetAlsoSaysThePaymentIsNotEnabled() {
        assertEquals(R.string.upgrade_unavailable, caption(billingReady = false))
    }
}
