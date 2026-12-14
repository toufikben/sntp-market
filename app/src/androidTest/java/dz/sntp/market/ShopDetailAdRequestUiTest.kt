package dz.sntp.market

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.model.Shop
import dz.sntp.market.ui.ShopDetailScreen
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Request an ad for this shop" is the advertiser's whole flow: one tap on
 * their own shop page, nothing re-typed. It must appear for the shop's owner
 * and for nobody else - and firing it must reach the callback with this shop,
 * because the server copies everything from the shop row it names.
 */
@RunWith(AndroidJUnit4::class)
class ShopDetailAdRequestUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val shop = Shop(
        id = "shop-1",
        name = "محل النور",
        category = "أحذية",
        phone = "0550123456",
        whatsapp = null,
        isVerified = true,
        shopNumber = "12",
        lat = 36.7246,
        lng = 3.222,
        ownerDevice = "dev-1",
    )

    @Test
    fun ownShopOffersTheAdRequest() {
        var taps = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = shop,
                    onBack = {},
                    ownShop = true,
                    onRequestAd = { taps++ },
                )
            }
        }
        compose.onNodeWithText("اطلب إعلاناً لهذا المحل").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("اطلب إعلاناً لهذا المحل").performClick()
        assertEquals(1, taps)
    }

    @Test
    fun instantBoostButtonsAppearWithPlayPrices() {
        var bought: String? = null
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = shop,
                    onBack = {},
                    ownShop = true,
                    onRequestAd = {},
                    boostPrices = mapOf(
                        "ad_market_7d" to "1 000,00 دج",
                        "ad_national_7d" to "2 500,00 دج",
                    ),
                    onBuyBoost = { bought = it },
                )
            }
        }
        compose.onNodeWithText("إعلان في السوق ٧ أيام — 1 000,00 دج")
            .performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithText("إعلان في السوق ٧ أيام — 1 000,00 دج").performClick()
        assertEquals("ad_market_7d", bought)
    }

    @Test
    fun noBoostButtonsWithoutPlayPrices() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = shop,
                    onBack = {},
                    ownShop = true,
                    onRequestAd = {},
                    boostPrices = emptyMap(),
                    onBuyBoost = {},
                )
            }
        }
        compose.onNodeWithText("إعلان في السوق ٧ أيام", substring = true).assertDoesNotExist()
        compose.onNodeWithText("إعلان وطني ٧ أيام", substring = true).assertDoesNotExist()
    }

    @Test
    fun deleteAsksForConfirmationBeforeFiring() {
        var deletes = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = shop,
                    onBack = {},
                    ownShop = true,
                    onRequestAd = {},
                    onDeleteShop = { deletes++ },
                )
            }
        }
        compose.onNodeWithText("حذف المحل نهائياً").performScrollTo().performClick()
        // The dialog is the guard: one tap on the button must not delete.
        compose.onNodeWithText("حذف هذا المحل؟").assertIsDisplayed()
        org.junit.Assert.assertEquals(0, deletes)
        compose.onNodeWithText("حذف نهائي").performClick()
        org.junit.Assert.assertEquals(1, deletes)
    }

    @Test
    fun someoneElsesShopNeverOffersIt() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(shop = shop, onBack = {}, ownShop = false, onRequestAd = {})
            }
        }
        compose.onNodeWithText("اطلب إعلاناً لهذا المحل").assertDoesNotExist()
    }
}
