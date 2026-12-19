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
import dz.sntp.market.data.model.Tier
import dz.sntp.market.ui.SettingsSection
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The trader account block in Settings: guests get register/login entry
 * points, a pending trader gets the confirmation hint, a verified trader
 * sees their email and logout. Browsing stays account-free - this block is
 * additive and never gates the rest of the screen.
 */
@RunWith(AndroidJUnit4::class)
class TraderAccountUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun render(
        email: String? = null,
        confirmed: Boolean = false,
        pendingEmail: String? = null,
        result: String? = null,
        onRegister: ((String, String) -> Unit)? = { _, _ -> },
        onLogin: ((String, String) -> Unit)? = { _, _ -> },
        onLogout: () -> Unit = {},
        onClearResult: () -> Unit = {},
        signInRequested: Boolean = false,
        onSignInHandled: () -> Unit = {},
    ) {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SettingsSection(
                        notifyEnabled = true,
                        notifyHour = 5,
                        themeMode = 0,
                        reputation = 100,
                        versionName = "0.1.3",
                        tier = Tier.FREE,
                        onNotifyToggle = {},
                        onThemeMode = {},
                        onOpenBattery = {},
                        onPrivacy = {},
                        onUpgrade = {},
                        onFeedback = {},
                        onDeleteAccount = {},
                        onClose = {},
                        traderEmail = email,
                        traderConfirmed = confirmed,
                        traderPendingEmail = pendingEmail,
                        traderResult = result,
                        onRegisterTrader = onRegister,
                        onLoginTrader = onLogin,
                        onLogoutTrader = onLogout,
                        onClearTraderResult = onClearResult,
                        traderSignInRequested = signInRequested,
                        onTraderSignInHandled = onSignInHandled,
                    )
                }
            }
        }
    }

    @Test
    fun guestSeesRegisterEntryPoint() {
        render()
        compose.onNodeWithText("سجّل كتاجر بالإيميل").performScrollTo().assertExists()
        compose.onNodeWithText("لدي حساب تاجر").performScrollTo().assertExists()
    }

    @Test
    fun registerDialogShowsEmailAndPassword() {
        render()
        compose.onNodeWithText("سجّل كتاجر بالإيميل").performScrollTo().performClick()
        compose.onNodeWithText("البريد الإلكتروني").assertIsDisplayed()
        compose.onNodeWithText("كلمة السر").assertIsDisplayed()
        compose.onNodeWithText("إنشاء الحساب").assertIsDisplayed()
    }

    @Test
    fun pendingTraderSeesConfirmationHint() {
        render(pendingEmail = "trader@example.dz")
        compose.onNodeWithText("trader@example.dz").performScrollTo().assertExists()
        compose.onNodeWithText("إعادة إرسال رسالة التأكيد").performScrollTo().assertExists()
        compose.onNodeWithText("سجّل كتاجر بالإيميل").assertDoesNotExist()
    }

    @Test
    fun verifiedTraderSeesEmailAndLogout() {
        var loggedOut = false
        render(email = "trader@example.dz", confirmed = true, onLogout = { loggedOut = true })
        compose.onNodeWithText("trader@example.dz").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("تسجيل الخروج").performScrollTo().performClick()
        assertEquals(true, loggedOut)
    }

    /**
     * `traderResult` outlives the dialog. Reopening the form after a failed
     * sign-in used to paint «تعذّرت العملية» over a form the user had not
     * submitted yet, and after a recovery request it painted «أُرسل رابط
     * استعادة كلمة السر» as if this dialog had already sent one. Opening the
     * form clears the old verdict; the next submit's verdict is shown instead.
     */
    @Test
    fun reopenedDialogDoesNotInheritPreviousVerdict() {
        var clears = 0
        render(result = "failed", onClearResult = { clears++ })
        compose.onNodeWithText("لدي حساب تاجر").performScrollTo().performClick()
        compose.onNodeWithText("كلمة السر").assertIsDisplayed()
        assertEquals(1, clears)
    }

    /**
     * A lock on the shop page used to open Settings at the top - notification
     * switches and theme - and the owner had no way to tell a lock from a plain
     * Settings visit. A request from outside must land on the trade-account form.
     */
    @Test
    fun externalRequestOpensRegisterForm() {
        render(signInRequested = true)
        compose.onNodeWithText("البريد الإلكتروني").assertIsDisplayed()
        compose.onNodeWithText("إنشاء الحساب").assertIsDisplayed()
    }

    /** The request is one-shot: Settings keeps rendering after it is consumed. */
    @Test
    fun externalRequestIsReportedHandledOnce() {
        var handled = 0
        render(signInRequested = true, onSignInHandled = { handled++ })
        compose.waitForIdle()
        assertEquals(1, handled)
    }
}
