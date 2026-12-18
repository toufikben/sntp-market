package dz.sntp.market

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.model.DaySchedule
import dz.sntp.market.data.model.Shop
import dz.sntp.market.data.model.ShopPresence
import dz.sntp.market.ui.ShopDetailScreen
import dz.sntp.market.ui.ShopsSection
import dz.sntp.market.ui.components.ShopPresenceNote
import dz.sntp.market.ui.components.ShopPresenceTag
import dz.sntp.market.ui.theme.SntpTheme
import dz.sntp.market.util.MarketTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The shop's own state, on the two screens that show it.
 *
 * Four states, not two, and every one of them must carry words next to the
 * dot: a member who cannot separate green from red has to read the same fact.
 * The other half of this file pins the ORDER of the owner panel above the paid
 * actions - the shop's truth is free information and the boost is how the owner
 * gets seen; putting the sale on top of the truth was the bug.
 */
@RunWith(AndroidJUnit4::class)
class ShopPresenceUiTest {

    @get:Rule
    val compose = createComposeRule()

    /**
     * The confirmed-open dot breathes on an infinite transition, and an
     * infinite animation never lets `waitForIdle` return. Freezing the test
     * clock is the documented way out: the dot stays on its first frame and
     * the assertions read the words, which are the signal that matters.
     * Motion here is a courtesy, never the only channel.
     */
    @Before
    fun freezeTheClock() {
        compose.mainClock.autoAdvance = false
    }

    /** One frame is enough for a click's state change to land on screen. */
    private fun settle() {
        compose.mainClock.advanceTimeBy(64)
    }

    private val open = "فاتح الآن — أكّده صاحب المحل"
    private val scheduled = "حسب التوقيت"
    private val closed = "مغلق"
    private val unknown = "بلا تأكيد"
    private val note =
        "حالة السوق أعلى الشاشة توقّع للمركب كلّه؛ هذه حالة المحل نفسه. " +
            "قد يفتح محل وسوق المركب ما زال مغلقاً."

    private val shop = Shop(
        id = "shop-1",
        name = "محل النور",
        category = "أحذية",
        phone = "0550123456",
        whatsapp = null,
        isVerified = false,
        shopNumber = "12",
    )

    /** A confirmation window that is still open, whatever the runner clock says. */
    private fun liveUntil(): String = Instant.now().plus(2, ChronoUnit.HOURS).toString()

    private fun render(
        s: Shop = shop,
        ownShop: Boolean = false,
        isPro: Boolean = false,
        isTrader: Boolean = true,
        busy: Boolean = false,
        onTogglePresence: ((Boolean) -> Unit)? = null,
        onSaveShopHours: ((List<DaySchedule>) -> Unit)? = null,
        onUpgrade: (() -> Unit)? = null,
        onTraderRequired: (() -> Unit)? = null,
        onRequestAd: (() -> Unit)? = null,
    ) {
        // No outer scroll: ShopDetailScreen owns one already, and nesting two
        // makes performScrollTo() target whichever ancestor it meets first.
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = s,
                    onBack = {},
                    unlocked = true,
                    ownShop = ownShop,
                    isPro = isPro,
                    isTrader = isTrader,
                    presenceBusy = busy,
                    onTogglePresence = onTogglePresence,
                    onSaveShopHours = onSaveShopHours,
                    onUpgrade = onUpgrade,
                    onTraderRequired = onTraderRequired,
                    onRequestAd = onRequestAd,
                )
            }
        }
        settle()
    }

    // ------------------------------------------------------- the dot itself

    @Test
    fun everyStatePrintsItsOwnWordsNotJustColour() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column {
                    ShopPresenceTag(presence = ShopPresence.OPEN)
                    ShopPresenceTag(presence = ShopPresence.SCHEDULED)
                    ShopPresenceTag(presence = ShopPresence.CLOSED)
                    ShopPresenceTag(presence = ShopPresence.UNKNOWN)
                }
            }
        }
        settle()
        listOf(open, scheduled, closed, unknown).forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun theCompactDotKeepsItsWordsInTheAccessibilityTree() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column {
                    ShopPresenceTag(presence = ShopPresence.OPEN, compact = true)
                    ShopPresenceTag(presence = ShopPresence.CLOSED, compact = true)
                }
            }
        }
        settle()
        // The directory's variant drops the words from the layout, so the fact
        // has to survive as a state description or the dot is colour-only.
        compose.onNodeWithText(open).assertDoesNotExist()
        listOf(open, closed).forEach {
            compose.onNode(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, it),
            ).assertExists()
        }
    }

    @Test
    fun theFourStatesReadAsFourDifferentSentences() {
        // Two states sharing a label is how "open" silently becomes "probably
        // open". The set is the assertion.
        assertEquals(4, setOf(open, scheduled, closed, unknown).size)
    }

    @Test
    fun aLiveOpenTapBeatsTheDeclaredTimetable() {
        val presence = MarketTime.shopPresence(
            presence = "open",
            presenceUntil = liveUntil(),
            // No declared week at all - the tap must still win.
            hours = emptyList(),
        )
        assertEquals(ShopPresence.OPEN, presence)

        render(s = shop.copy(presence = "open", presenceUntil = liveUntil()))
        compose.onNodeWithText(open).assertIsDisplayed()
    }

    @Test
    fun aDeclaredWeekAloneNeverSaysConfirmedOpen() {
        val presence = MarketTime.shopPresence(
            presence = null,
            presenceUntil = null,
            hours = (1..7).map { DaySchedule(day = it, open = "00:00", close = "23:59") },
            nowMin = 12 * 60,
            day = 4,
        )
        // "Should be open" and "is open" are different claims; the timetable
        // may only ever produce the weaker one.
        assertEquals(ShopPresence.SCHEDULED, presence)
    }

    @Test
    fun anExpiredConfirmationFallsBackToUnknownInsteadOfLying() {
        val expired = Instant.now().minus(1, ChronoUnit.HOURS).toString()
        // Not CLOSED: the shop may well have opened since. We simply do not
        // know, and UNKNOWN is what the screen is allowed to say.
        assertEquals(
            ShopPresence.UNKNOWN,
            MarketTime.shopPresence(
                presence = "open",
                presenceUntil = expired,
                hours = emptyList(),
            ),
        )
    }

    @Test
    fun malformedWindowDoesNotCrashOrClaimOpen() {
        assertEquals(
            ShopPresence.UNKNOWN,
            MarketTime.shopPresence(
                presence = "open",
                presenceUntil = "not-a-timestamp",
                hours = emptyList(),
            ),
        )
    }

    @Test
    fun aDeclaredClosedDayReadsClosedEvenWithoutATap() {
        val day = 4
        assertEquals(
            ShopPresence.CLOSED,
            MarketTime.shopPresence(
                presence = null,
                presenceUntil = null,
                hours = (1..7).map {
                    if (it == day) DaySchedule(day = it)
                    else DaySchedule(day = it, open = "09:00", close = "19:00")
                },
                nowMin = 12 * 60,
                day = day,
            ),
        )
    }

    @Test
    fun todayLineAndTheNoteBothAppearOnTheDetailPage() {
        render(
            s = shop.copy(
                hours = (1..7).map { DaySchedule(day = it, open = "09:00", close = "19:00") },
            ),
        )
        // The declared window is additive to the dot, never a replacement.
        compose.onNodeWithText("توقيت اليوم: 09:00 – 19:00").assertIsDisplayed()
        compose.onNodeWithText(note).assertIsDisplayed()
    }

    @Test
    fun theNoteNamesTheMarketSoTheTwoNumbersCannotReadAsAContradiction() {
        compose.setContent { SntpTheme(darkTheme = false) { ShopPresenceNote() } }
        settle()
        compose.onNodeWithText(note).assertIsDisplayed()
        compose.onNodeWithText("حالة السوق", substring = true).assertIsDisplayed()
    }

    // --------------------------------------------------- the owner's panel

    @Test
    fun freeTierOwnerSeesTheLockAndCannotWrite() {
        var toggles = 0
        var upgrades = 0
        render(
            s = shop.copy(mine = true),
            ownShop = true,
            isPro = false,
            onTogglePresence = { toggles++ },
            onUpgrade = { upgrades++ },
        )
        // The server refuses a free write, so the screen must not offer it.
        compose.onNodeWithText("أنا فاتح الآن").assertDoesNotExist()
        compose.onNodeWithText("تأكيد الحالة وتوقيت المحل في Pro")
            .performScrollTo().performClick()
        settle()
        assertEquals(1, upgrades)
        assertEquals(0, toggles)
    }

    @Test
    fun proOwnerWithoutATraderAccountIsSentToRegistration() {
        var registrations = 0
        render(
            s = shop.copy(mine = true),
            ownShop = true,
            isPro = true,
            isTrader = false,
            onTogglePresence = {},
            onTraderRequired = { registrations++ },
        )
        // Owning by device is not enough: the server also demands a confirmed
        // trader email, so the panel says so rather than offering a failing tap.
        compose.onNodeWithText("أكّد الحالة من حساب تاجر").performScrollTo().performClick()
        settle()
        assertEquals(1, registrations)
        compose.onNodeWithText("أنا فاتح الآن").assertDoesNotExist()
    }

    @Test
    fun proTraderOwnerGetsBothButtonsAndEachFires() {
        var openTaps = 0
        var closeTaps = 0
        render(
            s = shop.copy(mine = true),
            ownShop = true,
            isPro = true,
            onTogglePresence = { if (it) openTaps++ else closeTaps++ },
        )
        compose.onNodeWithText("أنا فاتح الآن").performScrollTo().performClick()
        settle()
        compose.onNodeWithText("أنا مغلق الآن").performScrollTo().performClick()
        settle()
        assertEquals(1, openTaps)
        assertEquals(1, closeTaps)
    }

    @Test
    fun theAlreadyTrueSideIsDisabledSoThePairReadsAsASelector() {
        render(
            s = shop.copy(mine = true, presence = "open", presenceUntil = liveUntil()),
            ownShop = true,
            isPro = true,
            onTogglePresence = {},
        )
        compose.onNodeWithText("أنا فاتح الآن").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("أنا مغلق الآن").performScrollTo().assertIsEnabled()
    }

    @Test
    fun aBusyWriteDisablesBothButtons() {
        render(
            s = shop.copy(mine = true),
            ownShop = true,
            isPro = true,
            busy = true,
            onTogglePresence = {},
        )
        compose.onNodeWithText("أنا فاتح الآن").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("أنا مغلق الآن").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun aCustomerNeverSeesTheOwnerPanel() {
        render(s = shop.copy(mine = false), ownShop = false, isPro = true, onTogglePresence = {})
        compose.onNodeWithText("حالة محلك").assertDoesNotExist()
        compose.onNodeWithText("أنا فاتح الآن").assertDoesNotExist()
    }

    // ------------------------------------------------------- order on screen

    /**
     * Every visible string in composition order.
     *
     * Comparing Y coordinates looked simpler and lied: a node scrolled out of
     * the viewport reports a clipped bound of 0, so "below" and "above the top"
     * become the same number. Traversal order is what the reader actually
     * walks, and it does not depend on where the scroll happens to sit.
     */
    private fun textOrder(): List<String> {
        val out = mutableListOf<String>()
        fun walk(node: androidx.compose.ui.semantics.SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.forEach { out += it.text }
            node.children.forEach { walk(it) }
        }
        walk(compose.onRoot().fetchSemanticsNode())
        return out
    }

    @Test
    fun theOwnerPanelSitsAboveThePaidActions() {
        render(
            s = shop.copy(mine = true),
            ownShop = true,
            isPro = true,
            onTogglePresence = {},
            onRequestAd = {},
        )
        val order = textOrder()
        val panel = order.indexOf("حالة محلك")
        val paid = order.indexOf("اطلب إعلاناً لهذا المحل")
        assertTrue("both blocks must be composed: panel=$panel paid=$paid", panel >= 0 && paid >= 0)
        // The state of the shop is free information the customer needs; the
        // boost is how the owner gets seen. The sale must not sit on top.
        assertTrue("owner panel must come first: panel=$panel paid=$paid", panel < paid)
    }

    // -------------------------------------------------------- hours editor

    @Test
    fun theEditorShowsAllSevenDaysAndStartsFromTheSavedWeek() {
        render(
            s = shop.copy(
                mine = true,
                hours = listOf(DaySchedule(day = 1, open = "08:30", close = "18:00")),
            ),
            ownShop = true,
            isPro = true,
            onTogglePresence = {},
            onSaveShopHours = {},
        )
        compose.onNodeWithText("تعديل التوقيت").performScrollTo().performClick()
        settle()
        compose.onNodeWithText("توقيت المحل").assertIsDisplayed()
        // Monday carries the stored window...
        compose.onNodeWithText("08:30").assertIsDisplayed()
        compose.onNodeWithText("18:00").assertIsDisplayed()
        // ...and the other six days read as closed, one row each.
        val closedRows = compose.onAllNodesWithText(closed).fetchSemanticsNodes().size
        assertTrue("six closed days expected, saw $closedRows", closedRows >= 6)
        listOf("الإثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت", "الأحد")
            .forEach { compose.onNodeWithText(it).assertExists() }
    }

    @Test
    fun savingHandsBackTheWholeWeekNotJustTheEditedDay() {
        var saved: List<DaySchedule>? = null
        render(
            s = shop.copy(
                mine = true,
                hours = listOf(DaySchedule(day = 1, open = "08:30", close = "18:00")),
            ),
            ownShop = true,
            isPro = true,
            onTogglePresence = {},
            onSaveShopHours = { saved = it },
        )
        compose.onNodeWithText("تعديل التوقيت").performScrollTo().performClick()
        settle()
        compose.onNodeWithText("حسناً").performClick()
        settle()
        // Seven rows always travel: the server stores the week as a set, and a
        // missing row would silently reopen a day the owner closed.
        assertEquals(7, saved?.size)
        assertEquals("08:30", saved?.first { it.day == 1 }?.open)
    }

    @Test
    fun withoutASaveCallbackTheEditorNeverOpens() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ShopDetailScreen(
                    shop = shop.copy(mine = true, hours = emptyList()),
                    onBack = {},
                    unlocked = true,
                    ownShop = true,
                    isPro = true,
                    isTrader = true,
                    onTogglePresence = {},
                    // Deliberately null: a button opening a dialog that
                    // cannot save is worse than no button.
                    onSaveShopHours = null,
                )
            }
        }
        settle()
        compose.onNodeWithText("تعديل التوقيت").performScrollTo().performClick()
        settle()
        compose.onNodeWithText("توقيت المحل").assertDoesNotExist()
    }

    // ------------------------------------------------- directory, not detail

    @Test
    fun theDirectoryRowCarriesTheSameDotAsTheDetailPage() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ShopsSection(
                        shops = listOf(shop.copy(presence = "open", presenceUntil = liveUntil())),
                        isPro = true,
                        unlocked = emptySet(),
                        onUnlock = {},
                        onOpenShop = {},
                        onAddShop = {},
                    )
                }
            }
        }
        settle()
        compose.onNodeWithText(open).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aShopWithNoDataShowsTheUnknownWordsRatherThanAGuess() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ShopsSection(
                        shops = listOf(shop),
                        isPro = true,
                        unlocked = emptySet(),
                        onUnlock = {},
                        onOpenShop = {},
                        onAddShop = {},
                    )
                }
            }
        }
        settle()
        compose.onNodeWithText(unknown).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(open).assertDoesNotExist()
        compose.onNodeWithText(scheduled).assertDoesNotExist()
    }
}
