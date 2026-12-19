package dz.sntp.market

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.model.AdCampaignRef
import dz.sntp.market.data.model.AdItem
import dz.sntp.market.data.model.Shop
import dz.sntp.market.ui.AdsScreen
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The offers tab is the paid surface, so it carries the one rule Play can reject
 * the app over: a promoted card must never read as editorial content. Every card
 * has to print both the «VIP» badge and the «إعلان مدفوع» caption — the badge is
 * the eye-catcher and the caption is the legal disclosure, and dropping either
 * one silently turns an ad into a lie.
 *
 * The other rule this pins is the difference between "nothing for sale" and "no
 * connection". They shared one empty state once, and a trader on a dead network
 * was told the market had no offers.
 */
@RunWith(AndroidJUnit4::class)
class AdsScreenUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun ad(
        id: Long,
        title: String,
        phone: String? = null,
        description: String? = null,
    ) = AdItem(
        id = id,
        campaignId = 1,
        title = title,
        description = description,
        phone = phone,
        campaign = AdCampaignRef(
            active = true,
            startsAt = "2020-01-01T00:00:00Z",
            endsAt = "2099-01-01T00:00:00Z",
            marketSlug = "sntp-el-hamiz",
        ),
    )

    @Test
    fun everyCardCarriesBothTheBadgeAndThePaidCaption() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AdsScreen(
                    items = listOf(
                        ad(1, "تخفيض 20% على الأحذية"),
                        ad(2, "قهوة بالجملة"),
                        ad(3, "ملابس أطفال"),
                    ),
                )
            }
        }
        // Three cards means three badges, not one shared header at the top.
        assertEquals(3, compose.onAllNodesWithText("VIP").fetchSemanticsNodes().size)
        // The caption is four: one per card plus the list header, which repeats
        // the same disclosure on purpose. Anything below four means a card was
        // promoted without saying it was paid.
        assertEquals(4, compose.onAllNodesWithText("إعلان مدفوع").fetchSemanticsNodes().size)
    }

    @Test
    fun cardShowsItsOwnTitleAndPhone() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AdsScreen(items = listOf(ad(1, "تخفيض 20% على الأحذية", phone = "023123456")))
            }
        }
        compose.onNodeWithText("تخفيض 20% على الأحذية").assertIsDisplayed()
        compose.onNodeWithText("023123456").assertIsDisplayed()
    }

    @Test
    fun unreachableIsNotTheSameAsEmpty() {
        compose.setContent {
            SntpTheme(darkTheme = false) { AdsScreen(items = emptyList(), unreachable = true) }
        }
        compose.onNodeWithText("لا يوجد اتصال").assertIsDisplayed()
        // The "nothing on offer" line must NOT appear: that would be a lie about
        // a market the phone simply could not reach.
        compose.onNodeWithText("لا توجد عروض حالياً").assertDoesNotExist()
    }

    @Test
    fun bookButtonOpensTheManualContactDialog() {
        compose.setContent {
            SntpTheme(darkTheme = false) { AdsScreen(items = emptyList(), unreachable = false) }
        }
        compose.onNodeWithText("اطلب عرضاً").performClick()
        compose.onNodeWithText("أعلن لمحلك هنا").assertIsDisplayed()
        compose.onNodeWithText("واتساب").assertIsDisplayed()
        compose.onNodeWithText("بريد إلكتروني").assertIsDisplayed()
    }

    @Test
    fun genuinelyEmptySaysSoAndOffersAWayToBuy() {
        compose.setContent {
            SntpTheme(darkTheme = false) { AdsScreen(items = emptyList(), unreachable = false) }
        }
        compose.onNodeWithText("لا توجد عروض حالياً").assertIsDisplayed()
        compose.onNodeWithText("اطلب عرضاً").assertIsDisplayed()
        compose.onNodeWithText("لا يوجد اتصال").assertDoesNotExist()
    }

    /**
     * An offer that belongs to a shop must lead to that shop. The card knew its
     * `shop_id` and offered no way to reach the shop, so a buyer who liked a
     * paid ad had to leave for the directory and search a name nobody had told
     * him.
     */
    @Test
    fun anOfferShowsItsShopAndTheShopIsTappable() {
        val shop = Shop(
            id = "shop-1",
            name = "محل الأمين",
            category = "shop_cat_shoes",
            phone = null,
            whatsapp = null,
            isVerified = false,
            shopNumber = null,
        )
        var opened: Shop? = null
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AdsScreen(
                    items = listOf(ad(1, "تخفيض 20% على الأحذية").copy(shopId = "shop-1")),
                    shops = listOf(shop),
                    onOpenShop = { opened = it },
                )
            }
        }
        compose.onNodeWithText("محل الأمين").assertIsDisplayed()
        compose.onNodeWithText("محل الأمين").performClick()
        assertEquals("shop-1", opened?.id)
    }

    /**
     * A `shop_id` nothing resolves (shop deleted, or a nationwide campaign from
     * another market) draws no badge: a dead link is worse than no link.
     */
    @Test
    fun anOfferWithAnUnknownShopDrawsNoBadge() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AdsScreen(
                    items = listOf(ad(1, "قهوة بالجملة").copy(shopId = "gone")),
                    shops = emptyList(),
                )
            }
        }
        compose.onNodeWithText("قهوة بالجملة").assertIsDisplayed()
        compose.onNodeWithText("افتح محل", substring = true).assertDoesNotExist()
    }
}
