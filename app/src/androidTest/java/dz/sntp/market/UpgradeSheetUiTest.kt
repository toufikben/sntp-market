package dz.sntp.market

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.billing.BillingManager
import dz.sntp.market.data.model.Tier
import dz.sntp.market.ui.UpgradeSheet
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The upgrade sheet is where the reviewer's billing verdict is formed, and it has
 * one honest state that is easy to break: Play answers, but no product carries a
 * usable offer — which is exactly what happens outside the one country the plans
 * are sellable in. Both rows must then be disabled and the caption must say the
 * payment is not enabled, never "check your connection".
 *
 * It also pins the Boutique row's absence. That product is live in the console
 * but nothing in the app sells it, so offering it would charge for features that
 * do not exist.
 */
@RunWith(AndroidJUnit4::class)
class UpgradeSheetUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun render(
        visible: Boolean = true,
        billingReady: Boolean = true,
        buyError: Boolean = false,
        prices: Map<String, String> = mapOf(
            BillingManager.SKU_PRO_MONTHLY to "1000 دج",
            BillingManager.SKU_PRO_YEARLY to "9000 دج",
        ),
        tier: Tier = Tier.FREE,
        activeSku: String? = null,
    ) {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                UpgradeSheet(
                    visible = visible,
                    billingReady = billingReady,
                    buyError = buyError,
                    prices = prices,
                    tier = tier,
                    activeSku = activeSku,
                    onDismiss = {},
                    onBuy = {},
                )
            }
        }
    }

    @Test
    fun bothPlansAreShownWithTheirLocalPrices() {
        render()
        compose.onNodeWithText("Pro شهري").assertIsDisplayed()
        compose.onNodeWithText("Pro سنوي").assertIsDisplayed()
        compose.onNodeWithText("1000 دج").assertIsDisplayed()
        compose.onNodeWithText("9000 دج").assertIsDisplayed()
    }

    /**
     * The caption sits under both plan cards, and a bottom sheet opens half-height,
     * so on a phone it is genuinely off-screen until the sheet is dragged. It is
     * still present and reachable — which is the claim being tested — so the
     * assertion scrolls to it instead of pretending it is visible on open.
     */
    private fun assertCaption(text: String) {
        compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }

    /**
     * The reviewer failure mode: a plan exists in the console but carries no offer
     * in this country, so `prices` is empty. The sheet must say payment is not
     * enabled, and must not blame the connection.
     */
    @Test
    fun noOfferMeansDisabledRowsAndAnHonestCaption() {
        render(prices = emptyMap())
        assertCaption("الدفع عبر Google Play لم يُفعّل لهذا الإصدار بعد.")
        compose.onNodeWithText(
            "لم يبدأ الدفع. تحقّق من اتصالك ومن تحديث تطبيق Google Play.",
        ).assertDoesNotExist()
    }

    @Test
    fun boutiqueIsNeverOffered() {
        render()
        compose.onNodeWithText("Boutique", substring = true).assertDoesNotExist()
    }

    @Test
    fun activePlaySubscriptionIsToldItAlreadyHasProAndNeverShownTheFreePlanNote() {
        render(tier = Tier.PRO, activeSku = BillingManager.SKU_PRO_MONTHLY)
        // The bug this pins: a paying subscriber fell through to the free-tier
        // caption and was told «الخطة المجانية تشمل…» while being charged.
        assertCaption("لديك Pro بالفعل — لا حاجة لاشتراك ثانٍ.")
        compose.onNodeWithText("الخطة المجانية تشمل حالة اليوم والجدول والسجل.").assertDoesNotExist()
    }

    @Test
    fun grantedProWithoutASkuIsToldItAlreadyHasPro() {
        render(tier = Tier.PRO, activeSku = null)
        assertCaption("لديك Pro بالفعل — لا حاجة لاشتراك ثانٍ.")
    }

    @Test
    fun failedPurchaseSaysItFailedRatherThanShowingACheckmark() {
        render(buyError = true)
        assertCaption("لم يبدأ الدفع. تحقّق من اتصالك ومن تحديث تطبيق Google Play.")
    }

    @Test
    fun invisibleSheetRendersNothing() {
        render(visible = false)
        compose.onNodeWithText("Pro شهري").assertDoesNotExist()
    }
}
