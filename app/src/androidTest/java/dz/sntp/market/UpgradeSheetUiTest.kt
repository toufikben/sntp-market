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
 * What a device can prove about the upgrade sheet: it opens, it prints both plans
 * with the prices Play returned, and it never sells the Boutique plan that is live
 * in the console but maps to nothing in the app.
 *
 * Which caption appears under the plans is not asserted here. The sheet opens at
 * half height, so the caption is below the fold until it is dragged, and
 * `assertIsDisplayed` on a clipped node only ever proves the sheet's height —
 * `UpgradeCaptionTest` proves the wording itself, on the JVM, where it is cheap
 * and where the paying-subscriber regression belongs.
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
        compose.onNodeWithText("1000 دج").assertIsDisplayed()
        // The sheet opens half-height and the content scrolls: the yearly
        // card can sit below the fold. Scroll to it - that is also what a
        // user does - instead of asserting the sheet's initial height.
        compose.onNodeWithText("Pro سنوي").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("9000 دج").performScrollTo().assertIsDisplayed()
    }

    /** The prices are Play's, so the sheet must read them rather than the strings. */
    @Test
    fun thePriceOnTheCardIsTheOnePlayReturned() {
        render(
            prices = mapOf(
                BillingManager.SKU_PRO_MONTHLY to "1 234,00 دج",
                BillingManager.SKU_PRO_YEARLY to "9 999,00 دج",
            ),
        )
        compose.onNodeWithText("1 234,00 دج").assertIsDisplayed()
        compose.onNodeWithText("9 999,00 دج").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun boutiqueIsNeverOffered() {
        render()
        compose.onNodeWithText("Boutique", substring = true).assertDoesNotExist()
    }

    @Test
    fun invisibleSheetRendersNothing() {
        render(visible = false)
        compose.onNodeWithText("Pro شهري").assertDoesNotExist()
    }
}
