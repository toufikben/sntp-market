package dz.sntp.market

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.model.AdRequest
import dz.sntp.market.ui.AdsScreen
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Admin-flavor only: the owner's review queue. Activate must fire with that
 * request's id - activating the wrong advertiser's ad is the one tap this
 * screen cannot afford to misroute. The public build carries none of this
 * (see PublicAdminAbsenceUiTest in androidTestPublic).
 */
@RunWith(AndroidJUnit4::class)
class AdminQueueUiTest {

    @get:Rule
    val compose = createComposeRule()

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
    fun changePinActionIsOffered() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AdsScreen(items = emptyList(), adminRequests = emptyList())
                }
            }
        }
        compose.onNodeWithText("تغيير رمز الدخول").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("طلبات إعلانات بانتظار موافقتك").assertDoesNotExist()
    }
}
