package dz.sntp.market

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.model.AdRequest
import dz.sntp.market.ui.AdsScreen
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Public-flavor only: even if a caller passes pending requests in, the store
 * build renders no queue and no activation controls - the admin surface is
 * not compiled in, which is the whole point of the flavor split.
 */
@RunWith(AndroidJUnit4::class)
class PublicAdminAbsenceUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun queueIsAbsentEvenWhenRequestsArePassed() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AdsScreen(
                    items = emptyList(),
                    adminRequests = listOf(
                        AdRequest(id = 5, shopId = "shop-1", title = "محل النور", days = 10),
                    ),
                    onActivateAd = {},
                    onRejectAd = {},
                )
            }
        }
        compose.onNodeWithText("طلبات إعلانات بانتظار موافقتك").assertDoesNotExist()
        compose.onNodeWithText("تفعيل").assertDoesNotExist()
        compose.onNodeWithText("تغيير رمز الدخول").assertDoesNotExist()
    }
}
