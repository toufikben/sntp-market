package dz.sntp.market

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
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
        mine = true,
    )

    @Test
    fun ownShopOffersTheAdRequest() {
        var taps = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = shop,
                    unlocked = true,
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
                    unlocked = true,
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
                    unlocked = true,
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
                    unlocked = true,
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
    fun proFreeBoostClaimFiresOnceUsable() {
        var claims = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = shop,
                    unlocked = true,
                    onBack = {},
                    ownShop = true,
                    onRequestAd = {},
                    isPro = true,
                    onClaimFreeBoost = { claims++ },
                    onFreeBoostProRequired = {},
                )
            }
        }
        compose.onNodeWithText("فعّل إعلان السوق المجاني لهذا الشهر")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("فعّل إعلان السوق المجاني لهذا الشهر").performClick()
        assertEquals(1, claims)
    }

    @Test
    fun spentFreeBoostShowsUsedAndCannotRefire() {
        var claims = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = shop,
                    unlocked = true,
                    onBack = {},
                    ownShop = true,
                    onRequestAd = {},
                    isPro = true,
                    freeBoostClaimed = true,
                    onClaimFreeBoost = { claims++ },
                )
            }
        }
        compose.onNodeWithText("استُخدم إعلان هذا الشهر المجاني")
            .performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("فعّل إعلان السوق المجاني", substring = true).assertDoesNotExist()
        assertEquals(0, claims)
    }

    @Test
    fun freeUserSeesTheProHintNotTheClaimButton() {
        var claims = 0
        var upgrades = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = shop,
                    unlocked = true,
                    onBack = {},
                    ownShop = true,
                    onRequestAd = {},
                    isPro = false,
                    onClaimFreeBoost = { claims++ },
                    onFreeBoostProRequired = { upgrades++ },
                )
            }
        }
        compose.onNodeWithText("إعلان سوق مجاني كل شهر مع Pro")
            .performScrollTo().performClick()
        assertEquals(1, upgrades)
        assertEquals(0, claims)
        compose.onNodeWithText("فعّل إعلان السوق المجاني", substring = true).assertDoesNotExist()
    }

    @Test
    fun someoneElsesShopNeverOffersTheFreeBoostEither() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = shop,
                    unlocked = true,
                    onBack = {},
                    ownShop = false,
                    onRequestAd = {},
                    isPro = true,
                    onClaimFreeBoost = {},
                )
            }
        }
        compose.onNodeWithText("فعّل إعلان السوق المجاني", substring = true).assertDoesNotExist()
    }

    @Test
    fun backButtonFiresOnBack() {
        var backs = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(shop = shop, onBack = { backs++ }, unlocked = true)
            }
        }
        compose.onNodeWithContentDescription("رجوع").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun claimButtonFiresOnClaim() {
        var claims = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(shop = shop, onBack = {}, onClaim = { claims++ }, unlocked = true)
            }
        }
        compose.onNodeWithText("ادّعِ ملكية المحل").performScrollTo().performClick()
        assertEquals(1, claims)
    }

    @Test
    fun lockedDetailHidesTheNumberAndUnlockFires() {
        var unlocks = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = shop,
                    onBack = {},
                    unlocked = false,
                    onUnlock = { unlocks++ },
                )
            }
        }
        // The number must not be reachable from the detail page when locked:
        // opening the card is not a way around the rewarded unlock.
        compose.onNodeWithText("0550123456", substring = true).assertDoesNotExist()
        compose.onNodeWithText("أظهر الرقم").performScrollTo().performClick()
        assertEquals(1, unlocks)
    }

    @Test
    fun unlockedDetailShowsNumberWhatsAppDirectionsAndCopy() {
        val withWa = shop.copy(whatsapp = "+213550123456")
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(shop = withWa, onBack = {}, unlocked = true)
            }
        }
        compose.onNodeWithText("0550123456", substring = true)
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("واتساب").performScrollTo().assertIsDisplayed()
        // «الاتجاهات» is both the section header and the button under it;
        // the button is the second match in composition order.
        compose.onAllNodesWithText("الاتجاهات")[1].performScrollTo().assertIsDisplayed()
        // Copy-to-clipboard is the one action button safe to tap in a test:
        // it writes the clipboard and (pre-API33) toasts, nothing external.
        compose.onNodeWithText("نسخ الموقع").performScrollTo().performClick()
        compose.onNodeWithText("نسخ الموقع").assertIsDisplayed()
    }

    @Test
    fun guestClaimIsLockedAndRoutesToRegistration() {
        var claims = 0
        var registrations = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = shop,
                    onBack = {},
                    ownShop = false,
                    onClaim = { claims++ },
                    unlocked = true,
                    isTrader = false,
                    onTraderRequired = { registrations++ },
                )
            }
        }
        compose.onNodeWithText("ادّعِ ملكية المحل").performScrollTo().performClick()
        assertEquals(1, registrations)
        assertEquals(0, claims)
    }

    @Test
    fun someoneElsesShopNeverOffersIt() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(shop = shop, onBack = {}, ownShop = false, onRequestAd = {}, unlocked = true)
            }
        }
        compose.onNodeWithText("اطلب إعلاناً لهذا المحل").assertDoesNotExist()
    }
}
