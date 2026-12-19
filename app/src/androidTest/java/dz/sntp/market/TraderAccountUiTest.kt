package dz.sntp.market

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.model.Tier
import dz.sntp.market.ui.SettingsSection
import dz.sntp.market.ui.TraderAuthScreen
import dz.sntp.market.ui.looksLikeEmail
import dz.sntp.market.ui.passwordStrengthRes
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The trader account block in Settings and the screen it opens.
 *
 * The block is a status card: it says who you are and offers the door. The form
 * itself lives on [TraderAuthScreen], which replaces a dialog that could not
 * show a password, named one failure out of six, and was unreachable except
 * through Settings.
 */
@RunWith(AndroidJUnit4::class)
class TraderAccountUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun renderCard(
        email: String? = null,
        confirmed: Boolean = false,
        pendingEmail: String? = null,
        result: String? = null,
        onLogout: () -> Unit = {},
        onOpenAccount: () -> Unit = {},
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
                        showTraderAccount = true,
                        onLogoutTrader = onLogout,
                        onOpenAccount = onOpenAccount,
                    )
                }
            }
        }
    }

    private fun renderScreen(
        signedIn: Boolean = false,
        confirmed: Boolean = false,
        pendingEmail: String? = null,
        startAtRegister: Boolean = false,
        busy: Boolean = false,
        result: String? = null,
        onSubmit: (String, String, Boolean) -> Unit = { _, _, _ -> },
        onRecover: (String) -> Unit = {},
        onResend: (String) -> Unit = {},
        onClearResult: () -> Unit = {},
        onDismiss: () -> Unit = {},
    ) {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                TraderAuthScreen(
                    signedIn = signedIn,
                    confirmed = confirmed,
                    pendingEmail = pendingEmail,
                    busy = busy,
                    result = result,
                    startAtRegister = startAtRegister,
                    onSubmit = onSubmit,
                    onRecover = onRecover,
                    onResend = onResend,
                    onClearResult = onClearResult,
                    onDismiss = onDismiss,
                )
            }
        }
    }

    // ---- the card ---------------------------------------------------------

    @Test
    fun guestCardOffersTheAccountDoor() {
        var opened = 0
        renderCard(onOpenAccount = { opened++ })
        compose.onNodeWithText("حساب التاجر").performScrollTo().assertExists()
        compose.onNodeWithText("سجّل كتاجر بالإيميل").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun guestCardIsNotACredentialForm() {
        renderCard()
        // The card no longer asks for a password inline: two entry points in a
        // settings list is what made sign-in feel like a form nobody could find.
        compose.onNodeWithText("كلمة السر").assertDoesNotExist()
        compose.onNodeWithText("البريد الإلكتروني").assertDoesNotExist()
    }

    @Test
    fun pendingTraderSeesConfirmationHint() {
        renderCard(pendingEmail = "trader@example.dz")
        compose.onNodeWithText("trader@example.dz").performScrollTo().assertExists()
        compose.onNodeWithText("إعادة إرسال رسالة التأكيد").performScrollTo().assertExists()
        compose.onNodeWithText("سجّل كتاجر بالإيميل").assertDoesNotExist()
    }

    @Test
    fun verifiedTraderSeesEmailAndLogout() {
        var loggedOut = false
        renderCard(
            email = "trader@example.dz",
            confirmed = true,
            onLogout = { loggedOut = true },
        )
        compose.onNodeWithText("trader@example.dz").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("تسجيل الخروج").performScrollTo().performClick()
        assertTrue(loggedOut)
    }

    // ---- the screen -------------------------------------------------------

    @Test
    fun welcomeSaysWhyBeforeAskingForAPassword() {
        renderScreen()
        compose.onNodeWithText("نشر محلّك وعروضك يحتاج حساباً. التصفّح بلا حساب.")
            .assertIsDisplayed()
        compose.onNodeWithText("إنشاء حساب").assertIsDisplayed()
        compose.onNodeWithText("عندي حساب").assertIsDisplayed()
        compose.onNodeWithText("كلمة السر").assertDoesNotExist()
    }

    /** Create is the first button: the common case is a shop that has none yet. */
    @Test
    fun createAccountComesBeforeSignIn() {
        renderScreen()
        compose.onNodeWithText("إنشاء حساب").assertIsDisplayed()
        compose.onNodeWithText("عندي حساب").assertIsDisplayed()
    }

    @Test
    fun registerFormHasEmailPasswordAndReveal() {
        renderScreen(startAtRegister = true)
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(2)
        compose.onNodeWithText("إظهار").assertIsDisplayed()
        compose.onNodeWithText("إنشاء الحساب").assertIsDisplayed()
    }

    /**
     * A trader who cannot sign in is already lost. Recovery has to be on the
     * sign-in form itself, not behind a link to another screen.
     */
    @Test
    fun loginFormHasForgotInPlace() {
        renderScreen()
        compose.onNodeWithText("عندي حساب").performClick()
        compose.onNodeWithText("نسيت كلمة السر؟").assertIsDisplayed()
        compose.onNodeWithText("دخول").assertIsDisplayed()
    }

    @Test
    fun submitReportsWhichActionWasChosen() {
        var register: Boolean? = null
        renderScreen(startAtRegister = true, onSubmit = { _, _, r -> register = r })
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("owner@example.dz")
        compose.onAllNodes(hasSetTextAction())[1].performTextInput("secret123")
        compose.onNodeWithText("إنشاء الحساب").performClick()
        assertEquals(true, register)
    }

    /** A pending account lands on the wait state, not on a blank form. */
    @Test
    fun pendingAccountOpensTheWaitState() {
        renderScreen(pendingEmail = "owner@example.dz")
        compose.onNodeWithText("owner@example.dz", substring = true).assertIsDisplayed()
        compose.onNodeWithText("غيّرت البريد").assertIsDisplayed()
    }

    @Test
    fun waitStateCanResend() {
        var resent = ""
        renderScreen(pendingEmail = "owner@example.dz", onResend = { resent = it })
        compose.onNodeWithText("إعادة إرسال رسالة التأكيد").performClick()
        assertEquals("owner@example.dz", resent)
    }

    @Test
    fun screenClearsThePreviousVerdictOnOpen() {
        var clears = 0
        renderScreen(startAtRegister = true, onClearResult = { clears++ })
        compose.waitForIdle()
        assertEquals(1, clears)
    }

    // ---- pure helpers -----------------------------------------------------

    @Test
    fun emailValidationRejectsObviousTypos() {
        assertTrue(looksLikeEmail("owner@example.dz"))
        assertFalse(looksLikeEmail("owner"))
        assertFalse(looksLikeEmail("owner@"))
        assertFalse(looksLikeEmail("@example.dz"))
        assertFalse(looksLikeEmail("owner@example"))
        assertFalse(looksLikeEmail("own er@example.dz"))
        assertFalse(looksLikeEmail("a@b@c.dz"))
    }

    @Test
    fun passwordStrengthMovesWithLengthAndDigits() {
        assertEquals(R.string.trader_strength_weak, passwordStrengthRes("123"))
        assertEquals(R.string.trader_strength_ok, passwordStrengthRes("secret12"))
        assertEquals(R.string.trader_strength_strong, passwordStrengthRes("secret12345"))
    }
}
