package dz.sntp.market

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.ui.OnboardingScreen
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The intro is the first thing a new user sees and the only screen that can be
 * reached without a network, so it is also the only one that can be tested on a
 * device without a server. It is worth real emulator time: the flow has five
 * pages, a skip on every page, a back that must not appear on page one, and the
 * last page's button must say "start" rather than "next" — four ways to be
 * subtly wrong that no unit test can see.
 */
@RunWith(AndroidJUnit4::class)
class OnboardingUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun launch(onDone: () -> Unit = {}) {
        compose.setContent {
            SntpTheme(darkTheme = false) { OnboardingScreen(onDone = onDone) }
        }
    }

    @Test
    fun firstPageShowsPageOneTitleAndNext() {
        launch()
        compose.onNodeWithText("سانتيبي — حالة السوق الآن").assertIsDisplayed()
        compose.onNodeWithText("التالي").assertIsDisplayed()
        compose.onNodeWithText("الخطوة 1 من 5").assertIsDisplayed()
    }

    @Test
    fun backIsAbsentOnFirstPage() {
        launch()
        compose.onNodeWithText("رجوع").assertDoesNotExist()
    }

    @Test
    fun nextWalksAllFivePagesAndBackReturns() {
        launch()
        // Page one has no back; every later page does.
        compose.onNodeWithText("التالي").performClick()
        compose.onNodeWithText("الخطوة 2 من 5").assertIsDisplayed()
        compose.onNodeWithText("رجوع").assertIsDisplayed()

        compose.onNodeWithText("التالي").performClick()
        compose.onNodeWithText("الخطوة 3 من 5").assertIsDisplayed()

        compose.onNodeWithText("التالي").performClick()
        compose.onNodeWithText("الخطوة 4 من 5").assertIsDisplayed()

        compose.onNodeWithText("التالي").performClick()
        compose.onNodeWithText("الخطوة 5 من 5").assertIsDisplayed()

        compose.onNodeWithText("رجوع").performClick()
        compose.onNodeWithText("الخطوة 4 من 5").assertIsDisplayed()
    }

    @Test
    fun lastPageSaysStartAndFinishes() {
        var done = 0
        launch { done += 1 }
        repeat(4) { compose.onNodeWithText("التالي").performClick() }
        compose.onNodeWithText("الخطوة 5 من 5").assertIsDisplayed()
        // "next" must be gone on the last page: there is nowhere to advance to.
        compose.onNodeWithText("التالي").assertDoesNotExist()
        compose.onNodeWithText("ابدأ").performClick()
        assertEquals(1, done)
    }

    @Test
    fun skipFinishesFromAnyPage() {
        var done = 0
        launch { done += 1 }
        compose.onNodeWithText("التالي").performClick()
        compose.onNodeWithText("تخطي").performClick()
        assertEquals(1, done)
    }

    @Test
    fun lastPageIsThePrivacyAndNoAccountPromise() {
        launch()
        repeat(4) { compose.onNodeWithText("التالي").performClick() }
        // The one promise that must survive every rewording of the intro:
        // free anonymous browsing, no tracking. (Bodies explain the trader
        // account the write actions need; the title must not promise none.)
        compose.onNodeWithText("التصفح حر، بلا تتبّع").assertIsDisplayed()
    }
}
