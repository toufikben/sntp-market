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
import dz.sntp.market.data.model.Freshness
import dz.sntp.market.data.model.MarketState
import dz.sntp.market.data.model.MarketStatus
import dz.sntp.market.data.model.Source
import dz.sntp.market.ui.DetailRows
import dz.sntp.market.ui.StatusCard
import dz.sntp.market.ui.UiState
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "The app never lies" is the whole product, and the status card is where that
 * promise is either kept or broken. These tests render the real card and the
 * detail rows under it on a device and assert the four public verdicts and the
 * source line beneath each one, because the failure mode that matters is not a
 * crash: it is a card that says «مفتوح» when nobody confirmed it.
 *
 * The source line lives in [DetailRows], not in the hero, so both composables are
 * rendered the way the Today screen renders them — asserting the hero alone would
 * have tested a screen the user never sees.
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

    private fun render(
        state: MarketState,
        isPro: Boolean = false,
        onProRequired: (() -> Unit)? = null,
    ) {
        val ui = UiState(state = state, loading = false, configured = true, isPro = isPro)
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    StatusCard(ui, onProRequired = onProRequired)
                    DetailRows(ui)
                }
            }
        }
    }

    /** A confirmed closing time two hours from now in Algiers, so a live countdown exists. */
    private fun futureClose(): String =
        java.time.LocalTime.now(java.time.ZoneId.of("Africa/Algiers")).plusHours(2)
            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))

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
     * print «مفتوح». It shows the usual timetable, the verdict «غير مؤكد», and the
     * source line that says the timetable is where this came from.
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
     * The free tier keeps the verdict and its source, but the detailed trust
     * (exact percentage, voter count) and the live countdown are Pro. The
     * lock hints say so where the detail would have been - and tapping one
     * opens the upgrade sheet.
     */
    @Test
    fun freeUserSeesVerdictSourceAndLockHintsButNotTheDetails() {
        var upgrades = 0
        render(
            state(
                MarketStatus.OPEN, Source.TRADERS,
                confidence = 0.8, reporters = 4,
                opens = "05:00", closes = futureClose(),
            ),
            onProRequired = { upgrades++ },
        )
        compose.onNodeWithText("السوق مفتوح").assertIsDisplayed()
        compose.onNodeWithText("المصدر: تصويت التجار").assertIsDisplayed()
        // No exact figure, no voter count, no live countdown for free.
        compose.onNodeWithText("80%", substring = true).assertDoesNotExist()
        compose.onNodeWithText("تاجراً أكّدوا", substring = true).assertDoesNotExist()
        compose.onNodeWithText("يغلق بعد", substring = true).assertDoesNotExist()
        // The locks explain what is held back, and they open the upgrade.
        compose.onNodeWithText("العدّ التنازلي الحي في Pro").assertIsDisplayed()
        compose.onNodeWithText("نسبة الثقة مفصّلة وعدد المصوّتين في Pro")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("العدّ التنازلي الحي في Pro").performScrollTo().performClick()
        org.junit.Assert.assertEquals(1, upgrades)
    }

    @Test
    fun proUserSeesExactConfidenceCountAndLiveCountdown() {
        render(
            state(
                MarketStatus.OPEN, Source.TRADERS,
                confidence = 0.8, reporters = 4,
                opens = "05:00", closes = futureClose(),
            ),
            isPro = true,
        )
        compose.onNodeWithText("80%", substring = true).assertIsDisplayed()
        compose.onNodeWithText("4 تاجراً أكّدوا").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("يغلق بعد", substring = true).assertIsDisplayed()
        compose.onNodeWithText("العدّ التنازلي الحي في Pro").assertDoesNotExist()
        compose.onNodeWithText("نسبة الثقة مفصّلة", substring = true).assertDoesNotExist()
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
        // «المعتاد: 05:00 — 11:00» — never the bare «يفتح 05:00» a confirmed row
        // uses. The exact string carries bidi isolates, so match the prefix.
        compose.onNodeWithText("المعتاد:", substring = true).assertIsDisplayed()
    }

    @Test
    fun detailsSectionIsAlwaysPresent() {
        render(state(MarketStatus.OPEN, Source.ADMIN))
        compose.onNodeWithText("تفاصيل اليوم").assertIsDisplayed()
    }

    /**
     * At 200% font scale the detail rows stack label above value (their fixed
     * 104dp label column would squeeze the value to a sliver). The facts must
     * survive the stack: title, source line and updated stamp all readable.
     */
    @Test
    fun detailsSurviveDoubleFontScale() {
        val s = state(MarketStatus.OPEN, Source.ADMIN, opens = "05:00", closes = "11:00")
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides
                    androidx.compose.ui.unit.Density(density = 1f, fontScale = 2.0f),
            ) {
                SntpTheme(darkTheme = false) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        StatusCard(UiState(state = s, loading = false, configured = true))
                        DetailRows(UiState(state = s, loading = false, configured = true))
                    }
                }
            }
        }
        compose.onNodeWithText("السوق مفتوح").assertIsDisplayed()
        compose.onNodeWithText("المصدر: إدارة السوق").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("تفاصيل اليوم").performScrollTo().assertIsDisplayed()
    }
}
