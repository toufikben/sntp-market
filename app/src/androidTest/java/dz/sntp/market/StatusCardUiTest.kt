package dz.sntp.market

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.model.Freshness
import dz.sntp.market.data.model.MarketState
import dz.sntp.market.data.model.MarketStatus
import dz.sntp.market.data.model.Source
import dz.sntp.market.ui.StatusCard
import dz.sntp.market.ui.UiState
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "The app never lies" is the whole product, and the status card is where that
 * promise is either kept or broken. These tests render the real card on a device
 * and assert the four public verdicts and the source line under each one, because
 * the failure mode that matters is not a crash: it is a card that says "open"
 * when nobody confirmed it.
 */
@RunWith(AndroidJUnit4::class)
class StatusCardUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun state(
        status: MarketStatus,
        source: Source,
        freshness: Freshness = Freshness.LIVE,
        confidence: Double = 1.0,
        reporters: Int = 0,
        opens: String? = null,
        closes: String? = null,
    ) = MarketState(
        status = status,
        opensAtLocal = opens,
        closesAtLocal = closes,
        reasonAr = null,
        reasonFr = null,
        confidence = confidence,
        reportersCount = reporters,
        source = source,
        updatedAtEpochMs = System.currentTimeMillis(),
        freshness = freshness,
    )

    private fun render(state: MarketState) {
        compose.setContent {
            SntpTheme(darkTheme = false) { StatusCard(UiState(state = state, loading = false)) }
        }
    }

    @Test
    fun adminOverrideReadsOpenAndSaysTheMarketOfficeSaidSo() {
        render(state(MarketStatus.OPEN, Source.ADMIN, opens = "05:00", closes = "11:00"))
        compose.onNodeWithText("السوق مفتوح").assertIsDisplayed()
        compose.onNodeWithText("المصدر: إدارة السوق").assertIsDisplayed()
    }

    @Test
    fun closedIsShownAsClosed() {
        render(state(MarketStatus.CLOSED, Source.ADMIN))
        compose.onNodeWithText("السوق مغلق").assertIsDisplayed()
    }

    /**
     * The one that used to be wrong: a seed row with no confirmation must never
     * print "open". It shows the usual timetable, the verdict "unconfirmed", and
     * the source line that says the timetable is where this came from.
     */
    @Test
    fun seedStateIsUnconfirmedAndNeverClaimsOpen() {
        render(state(MarketStatus.UNKNOWN, Source.SEED, freshness = Freshness.OFFLINE))
        compose.onNodeWithText("غير مؤكد").assertIsDisplayed()
        compose.onNodeWithText("السوق مفتوح").assertDoesNotExist()
        compose.onNodeWithText("المصدر: جدول معتاد").assertIsDisplayed()
    }

    @Test
    fun tradersVoteIsCreditedToTradersNotToTheMarket() {
        render(
            state(
                MarketStatus.OPEN,
                Source.TRADERS,
                confidence = 0.8,
                reporters = 4,
                opens = "05:00",
                closes = "11:00",
            ),
        )
        compose.onNodeWithText("السوق مفتوح").assertIsDisplayed()
        compose.onNodeWithText("المصدر: تصويت التجار").assertIsDisplayed()
    }

    /**
     * Confidence below the 60% line must read «غير مؤكد» even when the weighted
     * tally leaned "open": the card's job is to refuse a verdict the evidence
     * does not support.
     */
    @Test
    fun weakConsensusRefusesToSayOpen() {
        render(state(MarketStatus.UNKNOWN, Source.TRADERS, confidence = 0.45, reporters = 2))
        compose.onNodeWithText("غير مؤكد").assertIsDisplayed()
        compose.onNodeWithText("السوق مفتوح").assertDoesNotExist()
    }

    @Test
    fun usualHoursAreLabelledAsUsualNotAsAFact() {
        render(
            state(
                MarketStatus.UNKNOWN,
                Source.SEED,
                freshness = Freshness.STALE,
                opens = "05:00",
                closes = "11:00",
            ),
        )
        // "usual: 05:00 - 11:00" — never the bare "opens 05:00" a confirmed row
        // uses. The exact string carries bidi isolates, so match the prefix.
        compose.onNodeWithText("المعتاد:", substring = true).assertIsDisplayed()
    }

    @Test
    fun detailsSectionIsAlwaysPresent() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                val s = state(MarketStatus.OPEN, Source.ADMIN)
                androidx.compose.foundation.layout.Column {
                    StatusCard(UiState(state = s, loading = false))
                    dz.sntp.market.ui.DetailRows(UiState(state = s, loading = false))
                }
            }
        }
        compose.onNodeWithText("تفاصيل اليوم").assertIsDisplayed()
    }
}
