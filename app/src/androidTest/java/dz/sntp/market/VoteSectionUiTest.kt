package dz.sntp.market

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.ui.VoteSection
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The vote card is the whole input side of the product: two large targets, no
 * dialog, no login. What must hold on a real device is that both verdicts are
 * tappable, that a tap already in flight locks them (a second tap is refused
 * by the server and reads as an error to the trader who just helped), and that
 * queued votes say so in words instead of silence.
 */
@RunWith(AndroidJUnit4::class)
class VoteSectionUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun render(voting: Boolean = false, pending: Int = 0) {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    VoteSection(voting = voting, pending = pending, onVote = {})
                }
            }
        }
    }

    @Test
    fun bothVerdictsAreOffered() {
        render()
        compose.onNodeWithText("أنا في السوق — مفتوح").assertIsDisplayed()
        compose.onNodeWithText("السوق مغلق").assertIsDisplayed()
        compose.onNodeWithText("هل السوق مفتوح الآن؟").assertIsDisplayed()
    }

    @Test
    fun queuedVotesSayTheyAreWaitingForTheNetwork() {
        render(pending = 2)
        compose.onNodeWithText("2 تصويت في الانتظار سيُرسل عند عودة الشبكة")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun noQueueNoBanner() {
        render(pending = 0)
        compose.onNodeWithText("في الانتظار سيُرسل", substring = true).assertDoesNotExist()
    }

    @Test
    fun tradersOwnVoteIsShownWithItsDeadline() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    VoteSection(
                        voting = false,
                        pending = 0,
                        onVote = {},
                        myVoteStatus = "open",
                        myVoteCutoff = "12:00",
                    )
                }
            }
        }
        compose.onNodeWithText("صوتك اليوم: مفتوح — عدّله قبل 12:00")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun inFlightVoteLocksBothButtons() {
        render(voting = true)
        compose.onNodeWithText("أنا في السوق — مفتوح").assertIsNotEnabled()
        compose.onNodeWithText("السوق مغلق").assertIsNotEnabled()
    }

    @Test
    fun guestSeesRegisterPromptInsteadOfDeadVoteButtons() {
        var registrations = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    VoteSection(
                        voting = false,
                        pending = 0,
                        onVote = {},
                        isTrader = false,
                        onRegisterTrader = { registrations++ },
                    )
                }
            }
        }
        // No buttons that can only end in a server refusal after the
        // location dance: one prompt into trader registration instead.
        compose.onNodeWithText("أنا في السوق — مفتوح").assertDoesNotExist()
        compose.onNodeWithText("السوق مغلق").assertDoesNotExist()
        compose.onNodeWithText("سجّل كتاجر بالإيميل").performScrollTo().performClick()
        org.junit.Assert.assertEquals(1, registrations)
    }
}
