package dz.sntp.market

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.model.Shop
import dz.sntp.market.ui.AddShopDialog
import dz.sntp.market.ui.AdvertiseDialog
import dz.sntp.market.ui.FeedbackDialog
import dz.sntp.market.ui.ForecastDialog
import dz.sntp.market.ui.RewardedDialog
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The four modal forms plus the two ad surfaces, none of which had a UI test:
 * a dialog that silently stops submitting (or submits the wrong kind) is
 * invisible until a trader reports it. Every callback is asserted with the
 * exact arguments the form was holding when its button was tapped.
 */
@RunWith(AndroidJUnit4::class)
class DialogsUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val shop = Shop(
        id = "shop-1",
        name = "محل النور",
        category = "أحذية",
        phone = "0550123456",
        whatsapp = null,
        isVerified = true,
        shopNumber = "12",
        lat = 36.7246,
        lng = 3.222,
        ownerDevice = "dev-1",
    )

    // ------------------------------------------------------------ Add shop

    @Test
    fun addShopSubmitsTypedFieldsAndFiresPhotoAndLocation() {
        var submitted: Triple<String, String?, String?>? = null
        var dismissals = 0
        var photos = 0
        var locations = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AddShopDialog(
                    visible = true,
                    result = null,
                    onSubmit = { n, c, p -> submitted = Triple(n, c, p) },
                    onDismiss = { dismissals++ },
                    onPickPhoto = { photos++ },
                    onUseLocation = { locations++ },
                )
            }
        }
        compose.onNodeWithText("إضافة محل").assertIsDisplayed()
        compose.onNodeWithText("استخدم موقعي الحالي").performClick()
        compose.onNodeWithText("أضف صورة للمحل").performClick()
        assertEquals(1, locations)
        assertEquals(1, photos)

        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("محل البركة")
        fields[1].performTextInput("ملابس")
        fields[2].performTextInput("0661234567")
        compose.onNodeWithText("إرسال للمراجعة").performClick()
        assertEquals(Triple("محل البركة", "ملابس", "0661234567"), submitted)

        compose.onNodeWithText("إلغاء").performClick()
        assertEquals(1, dismissals)
    }

    @Test
    fun addShopBlankOptionalFieldsSubmitAsNull() {
        var submitted: Triple<String, String?, String?>? = null
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AddShopDialog(
                    visible = true,
                    result = null,
                    onSubmit = { n, c, p -> submitted = Triple(n, c, p) },
                    onDismiss = {},
                )
            }
        }
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("محل وحيد")
        compose.onNodeWithText("إرسال للمراجعة").performClick()
        assertEquals(Triple("محل وحيد", null, null), submitted)
    }

    @Test
    fun addShopSubmittedStateReplacesFormWithConfirmation() {
        var dismissals = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AddShopDialog(
                    visible = true,
                    result = "pending",
                    onSubmit = { _, _, _ -> },
                    onDismiss = { dismissals++ },
                )
            }
        }
        compose.onNodeWithText("قيد المراجعة").assertIsDisplayed()
        compose.onNodeWithText("اسم المحل").assertDoesNotExist()
        compose.onNodeWithText("تم").performClick()
        assertEquals(1, dismissals)
    }

    @Test
    fun claimModeNamesTheShopBeingClaimed() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AddShopDialog(
                    visible = true,
                    result = null,
                    claiming = "محل النور",
                    onSubmit = { _, _, _ -> },
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("ادّعِ ملكية المحل").assertIsDisplayed()
        compose.onNodeWithText("محل النور").assertIsDisplayed()
    }

    @Test
    fun invisibleAddShopRendersNothing() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AddShopDialog(
                    visible = false,
                    result = null,
                    onSubmit = { _, _, _ -> },
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("اسم المحل").assertDoesNotExist()
    }

    // ------------------------------------------------------------ Forecast

    @Test
    fun forecastSubmitsOpenWithTypedTimes() {
        var submitted: Triple<String, String?, String?>? = null
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ForecastDialog(
                    day = "2026-12-20",
                    result = null,
                    onSubmit = { s, o, c -> submitted = Triple(s, o, c) },
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("2026-12-20", substring = true).assertIsDisplayed()
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("07:00")
        fields[1].performTextInput("13:00")
        compose.onNodeWithText("إرسال التوقع").performClick()
        assertEquals(Triple("open", "07:00", "13:00"), submitted)
    }

    @Test
    fun forecastClosedDayHidesTimesAndSubmitsClosed() {
        var submitted: Triple<String, String?, String?>? = null
        var dismissals = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ForecastDialog(
                    day = "2026-12-21",
                    result = null,
                    onSubmit = { s, o, c -> submitted = Triple(s, o, c) },
                    onDismiss = { dismissals++ },
                )
            }
        }
        compose.onNodeWithText("مغلق").performClick()
        compose.onNodeWithText("يفتح عند (HH:mm)").assertDoesNotExist()
        compose.onNodeWithText("إرسال التوقع").performClick()
        assertEquals(Triple("closed", null, null), submitted)
        compose.onNodeWithText("إلغاء").performClick()
        assertEquals(1, dismissals)
    }

    @Test
    fun forecastSavedStateAndSendingState() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ForecastDialog(
                    day = "2026-12-22",
                    result = "saved",
                    onSubmit = { _, _, _ -> },
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("حُفظ التوقع").assertIsDisplayed()
        compose.onNodeWithText("يفتح عند (HH:mm)").assertDoesNotExist()
    }

    @Test
    fun forecastSendingDisablesSubmit() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                ForecastDialog(
                    day = "2026-12-22",
                    result = null,
                    sending = true,
                    onSubmit = { _, _, _ -> },
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("جارٍ الإرسال…").assertIsNotEnabled()
    }

    // ------------------------------------------------------------ Feedback

    @Test
    fun feedbackSubmitsSelectedKindAndTypedText() {
        var submitted: Pair<String, String>? = null
        var dismissals = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                FeedbackDialog(
                    result = null,
                    onSubmit = { k, t -> submitted = k to t },
                    onDismiss = { dismissals++ },
                )
            }
        }
        compose.onNodeWithText("إعلان مخالف").performClick()
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("رقم الهاتف خاطئ")
        compose.onNodeWithText("إرسال البلاغ").performClick()
        assertEquals("ad" to "رقم الهاتف خاطئ", submitted)
        compose.onNodeWithText("إلغاء").performClick()
        assertEquals(1, dismissals)
    }

    @Test
    fun feedbackSentStateShowsConfirmation() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                FeedbackDialog(
                    result = "sent",
                    onSubmit = { _, _ -> },
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("أُرسل البلاغ وسيُراجعه المشرف").assertIsDisplayed()
        compose.onNodeWithText("اكتب البلاغ").assertDoesNotExist()
    }

    // ------------------------------------------------- Rewarded + advertise

    @Test
    fun rewardedDialogContinueAndCancelFireSeparately() {
        var continued = 0
        var dismissed = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                RewardedDialog(
                    shop = shop,
                    sponsor = null,
                    onContinue = { continued++ },
                    onDismiss = { dismissed++ },
                )
            }
        }
        compose.onNodeWithText("راعٍ هذه المساحة").assertIsDisplayed()
        compose.onNodeWithText("محل النور").assertIsDisplayed()
        compose.onNodeWithText("متابعة").performClick()
        assertEquals(1, continued)
        assertEquals(0, dismissed)
        compose.onNodeWithText("إلغاء").performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun advertiseDialogOffersBothChannelsAndCancelDismisses() {
        var dismissed = 0
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AdvertiseDialog(onDismiss = { dismissed++ })
            }
        }
        compose.onNodeWithText("أعلن لمحلك هنا").assertIsDisplayed()
        // Both owner contacts are configured, so both channels must be offered.
        compose.onNodeWithText("واتساب").assertIsDisplayed()
        compose.onNodeWithText("بريد إلكتروني").assertIsDisplayed()
        compose.onNodeWithText("إلغاء").performClick()
        assertEquals(1, dismissed)
        assertTrue(true)
    }
}
