package dz.sntp.market

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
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
    fun rejectFiresItsOwnIdNotTheNeighbours() {
        var rejectedId: Long? = null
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
                            AdRequest(
                                id = 9,
                                shopId = "shop-2",
                                advertiserName = "محل الأمين",
                                title = "محل الأمين",
                                phone = null,
                                days = 7,
                            ),
                        ),
                        onActivateAd = { activatedId = it },
                        onRejectAd = { rejectedId = it },
                    )
                }
            }
        }
        // Reject targets the second card: scroll it into view, tap its رفض.
        compose.onNodeWithText("محل الأمين").performScrollTo().assertIsDisplayed()
        val rejects = compose.onAllNodesWithText("رفض")
        rejects[1].performScrollTo().performClick()
        assertEquals(9L, rejectedId)
        assertEquals(null, activatedId)
    }

    @Test
    fun changePinDialogRejectsMismatchAndShortPins() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AdsScreen(items = emptyList(), adminRequests = emptyList())
                }
            }
        }
        compose.onNodeWithText("تغيير رمز الدخول").performScrollTo().performClick()
        compose.onNodeWithText("رمز دخول جديد").assertIsDisplayed()

        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("12")
        fields[1].performTextInput("12")
        compose.onNodeWithText("حفظ").performClick()
        compose.onNodeWithText("الرمز قصير — ٤ أرقام على الأقل").assertIsDisplayed()

        fields[0].performTextClearance()
        fields[1].performTextClearance()
        fields[0].performTextInput("1234")
        fields[1].performTextInput("9999")
        compose.onNodeWithText("حفظ").performClick()
        compose.onNodeWithText("الرمزان غير متطابقين").assertIsDisplayed()
        // Dialog stays open on error: the owner fixes the typo, not restarts.
        compose.onNodeWithText("رمز دخول جديد").assertIsDisplayed()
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
