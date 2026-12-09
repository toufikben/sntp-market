package dz.sntp.market

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.model.AdCampaignRef
import dz.sntp.market.data.model.AdItem
import dz.sntp.market.data.model.AdRequest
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
    fun genuinelyEmptySaysSoAndOffersAWayToBuy() {
        compose.setContent {
            SntpTheme(darkTheme = false) { AdsScreen(items = emptyList(), unreachable = false) }
        }
        compose.onNodeWithText("لا توجد عروض حالياً").assertIsDisplayed()
        compose.onNodeWithText("اطلب عرضاً").assertIsDisplayed()
        compose.onNodeWithText("لا يوجد اتصال").assertDoesNotExist()
    }

    /**
     * The owner's review queue: present only when the server handed pending
     * requests to an admin caller. Activate must fire with that request's id -
     * activating the wrong advertiser's ad is the one tap this screen cannot
     * afford to misroute.
     */
    @Test
    fun adminQueueShowsPendingRequestAndActivateFiresItsId() {
        var activatedId: Long? = null
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AdsScreen(
                        items = emptyList(),
                        adminRequests = listOf(
                            AdRequest(
                                id = 5,
                                shopId = "shop-1",
                                advertiserName = "محل النور",
                                title = "محل النور",
                                phone = "0550123456",
                                days = 10,
                            ),
                        ),
                        onActivateAd = { activatedId = it },
                        onRejectAd = {},
                    )
                }
            }
        }
        compose.onNodeWithText("طلبات إعلانات بانتظار موافقتك").assertIsDisplayed()
        compose.onNodeWithText("محل النور").assertIsDisplayed()
        compose.onNodeWithText("تفعيل").performScrollTo().performClick()
        assertEquals(5L, activatedId)
    }

    @Test
    fun noAdminQueueForOrdinaryUsers() {
        compose.setContent {
            SntpTheme(darkTheme = false) { AdsScreen(items = emptyList(), unreachable = false) }
        }
        compose.onNodeWithText("طلبات إعلانات بانتظار موافقتك").assertDoesNotExist()
        compose.onNodeWithText("تفعيل").assertDoesNotExist()
    }
}
