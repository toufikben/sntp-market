package dz.sntp.market

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.model.DaySchedule
import dz.sntp.market.data.model.ForecastSummary
import dz.sntp.market.data.model.Shop
import dz.sntp.market.ui.HistorySection
import dz.sntp.market.ui.ShopsSection
import dz.sntp.market.ui.WeekSection
import dz.sntp.market.ui.theme.SntpTheme
import dz.sntp.market.util.MarketTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The directory, the week sheet and the history grid - the three tabs that
 * had presence-only coverage. A search that filters the wrong list, a month
 * arrow that walks past the archive floor, or a forecast button that opens
 * the dialog for the wrong day are all silent until a trader trusts them.
 */
@RunWith(AndroidJUnit4::class)
class ShopsWeekHistoryUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun shop(
        id: String,
        name: String,
        category: String,
        phone: String? = "0550123456",
    ) = Shop(
        id = id,
        name = name,
        category = category,
        phone = phone,
        whatsapp = null,
        isVerified = false,
        shopNumber = null,
        lat = null,
        lng = null,
        mine = false,
    )

    private val nour = shop("shop-1", "محل النور", "أحذية")
    private val amin = shop("shop-2", "محل الأمين", "ملابس", phone = null)

    // ------------------------------------------------------------- Shops

    @Test
    fun searchFiltersTheDirectoryAndClearRestoresIt() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ShopsSection(
                        shops = listOf(nour, amin),
                        isPro = false,
                        unlocked = emptySet(),
                        onUnlock = {},
                        onOpenShop = {},
                        onAddShop = {},
                    )
                }
            }
        }
        compose.onNodeWithText("محل النور").assertIsDisplayed()
        compose.onNodeWithText("محل الأمين").assertIsDisplayed()

        compose.onAllNodes(hasSetTextAction())[0].performTextInput("نور")
        compose.onNodeWithText("محل النور").assertIsDisplayed()
        compose.onNodeWithText("محل الأمين").assertDoesNotExist()

        compose.onNodeWithContentDescription("إغلاق").performClick()
        compose.onNodeWithText("محل الأمين").assertIsDisplayed()
    }

    @Test
    fun categoryChipFiltersAndTogglesOff() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ShopsSection(
                        shops = listOf(nour, amin),
                        isPro = false,
                        unlocked = emptySet(),
                        onUnlock = {},
                        onOpenShop = {},
                        onAddShop = {},
                    )
                }
            }
        }
        // «ملابس» is the chip label AND the category printed under the shop
        // name; the chip comes first in composition order.
        compose.onAllNodesWithText("ملابس")[0].performClick()
        compose.onNodeWithText("محل النور").assertDoesNotExist()
        compose.onNodeWithText("محل الأمين").assertIsDisplayed()

        compose.onAllNodesWithText("ملابس")[0].performClick()
        compose.onNodeWithText("محل النور").assertIsDisplayed()
    }

    @Test
    fun rowTapOpensShopLockedTapAsksUnlock() {
        var opened: String? = null
        var unlocked: String? = null
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ShopsSection(
                        shops = listOf(nour, amin),
                        isPro = false,
                        unlocked = emptySet(),
                        onUnlock = { unlocked = it.id },
                        onOpenShop = { opened = it.id },
                        onAddShop = {},
                    )
                }
            }
        }
        // The locked number affordance must not also open the detail page:
        // the detail honours the same lock, and the tap target is the mini
        // action inside the card, not the card itself.
        compose.onNodeWithText("أظهر الرقم").performClick()
        assertEquals("shop-1", unlocked)
        assertEquals(null, opened)

        compose.onNodeWithText("محل الأمين").performClick()
        assertEquals("shop-2", opened)
    }

    @Test
    fun addShopActionFiresFromHeaderAndEmptyState() {
        var adds = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ShopsSection(
                        shops = listOf(nour),
                        isPro = false,
                        unlocked = emptySet(),
                        onUnlock = {},
                        onOpenShop = {},
                        onAddShop = { adds++ },
                    )
                }
            }
        }
        compose.onNodeWithText("إضافة محل").performClick()
        assertEquals(1, adds)
    }

    @Test
    fun emptyDirectorySaysSoAndOffersAdd() {
        var adds = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ShopsSection(
                        shops = emptyList(),
                        isPro = false,
                        unlocked = emptySet(),
                        onUnlock = {},
                        onOpenShop = {},
                        onAddShop = { adds++ },
                    )
                }
            }
        }
        compose.onNodeWithText("لا توجد محلات محفوظة بعد").assertIsDisplayed()
        // Header mini-action first, empty-state button second: tap the
        // empty-state one, that is the offer being tested.
        compose.onAllNodesWithText("إضافة محل")[1].performClick()
        assertEquals(1, adds)
    }

    @Test
    fun guestAddShopIsLockedAndRoutesToRegistration() {
        var registrations = 0
        var adds = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ShopsSection(
                        shops = listOf(nour),
                        isPro = false,
                        unlocked = emptySet(),
                        onUnlock = {},
                        onOpenShop = {},
                        onAddShop = { adds++ },
                        isTrader = false,
                        onTraderRequired = { registrations++ },
                    )
                }
            }
        }
        compose.onNodeWithText("إضافة محل").performClick()
        assertEquals(1, registrations)
        assertEquals(0, adds)
    }

    @Test
    fun proRowShowsCallInsteadOfTheLock() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ShopsSection(
                        shops = listOf(nour),
                        isPro = true,
                        unlocked = emptySet(),
                        onUnlock = {},
                        onOpenShop = {},
                        onAddShop = {},
                    )
                }
            }
        }
        compose.onNodeWithText("اتصال").assertIsDisplayed()
        compose.onNodeWithText("أظهر الرقم").assertDoesNotExist()
    }

    // -------------------------------------------------------------- Week

    private val week = (1..7).map {
        DaySchedule(day = it, open = "05:00", close = "13:00")
    }

    @Test
    fun weekRendersUsualHoursAndForecastAddFiresWithARealDate() {
        var forecastDay: String? = null
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    WeekSection(
                        week = week,
                        forecasts = emptyMap(),
                        onForecast = { forecastDay = it },
                    )
                }
            }
        }
        compose.onNodeWithText("جدول الأسبوع المعتاد").assertIsDisplayed()
        compose.onAllNodesWithText("أضف توقعاً")[0].performScrollTo().performClick()
        val day = forecastDay!!
        assertTrue("expected ISO date, got $day", day.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        assertTrue(
            "forecast for a past day: $day before ${MarketTime.today()}",
            day >= MarketTime.today().toString(),
        )
    }

    @Test
    fun weekShowsTraderConsensusAndTurnsAddIntoEdit() {
        val today = MarketTime.today().toString()
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    WeekSection(
                        week = week,
                        forecasts = mapOf(
                            today to ForecastSummary(
                                voters = 3,
                                status = "open",
                                percent = 80,
                                opensAt = "05:00",
                                closesAt = "13:00",
                            ),
                        ),
                        onForecast = {},
                        isPro = true,
                    )
                }
            }
        }
        compose.onNodeWithText("متوقع مفتوح — 3 مشاركين").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("80%", substring = true).assertIsDisplayed()
        assertEquals(1, compose.onAllNodesWithText("عدّل توقعك").fetchSemanticsNodes().size)
    }

    @Test
    fun weekFreeTierSeesTheLockNotVotersOrPercent() {
        val today = MarketTime.today().toString()
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    WeekSection(
                        week = week,
                        forecasts = mapOf(
                            today to ForecastSummary(
                                voters = 3,
                                status = "open",
                                percent = 80,
                                opensAt = "05:00",
                                closesAt = "13:00",
                            ),
                        ),
                        onForecast = {},
                        isPro = false,
                    )
                }
            }
        }
        compose.onNodeWithText("نسبة الثقة مفصّلة وعدد المصوّتين في Pro")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("متوقع مفتوح — 3 مشاركين").assertDoesNotExist()
        compose.onNodeWithText("80%", substring = true).assertDoesNotExist()
    }

    // ----------------------------------------------------------- History

    @Test
    fun historyArrowsRespectTheArchiveFloor() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HistorySection(emptyMap(), fromCache = false, configured = true)
                }
            }
        }
        compose.onNodeWithText("سجل الحالات").assertIsDisplayed()
        compose.onNodeWithContentDescription("الشهر التالي").assertIsNotEnabled()
        compose.onNodeWithContentDescription("الشهر السابق").assertIsEnabled()

        // The archive floor is exactly one month back (HISTORY_DAYS = 31, so
        // today minus 31 days always lands in the previous month): one tap
        // older reaches it and the arrow must stop there.
        compose.onNodeWithContentDescription("الشهر السابق").performClick()
        compose.onNodeWithContentDescription("الشهر السابق").assertIsNotEnabled()
        compose.onNodeWithContentDescription("الشهر التالي").assertIsEnabled()

        compose.onNodeWithContentDescription("الشهر التالي").performClick()
        compose.onNodeWithContentDescription("الشهر التالي").assertIsNotEnabled()
    }

    @Test
    fun historyUnconfiguredAndOfflineStatesSaySo() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HistorySection(emptyMap(), fromCache = false, configured = false)
                }
            }
        }
        compose.onNodeWithText("غير مرتبطة بالخادم", substring = true)
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun historyCachedBannerShowsWhenRowsComeFromDisk() {
        val today = MarketTime.today().toString()
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HistorySection(
                        history = mapOf(today to "open"),
                        fromCache = true,
                        configured = true,
                    )
                }
            }
        }
        compose.onNodeWithText("آخر سجل محفوظ على هذا الهاتف")
            .performScrollTo().assertIsDisplayed()
    }
}
