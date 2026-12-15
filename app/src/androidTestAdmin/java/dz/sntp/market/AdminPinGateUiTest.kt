package dz.sntp.market

import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.ui.AdminPinGate
import dz.sntp.market.ui.AdminPinStore
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The admin flavor's PIN gate: first launch sets the code (twice), later
 * launches ask. A wrong code must say so and keep the content locked; the
 * right one opens. The store flavor has no gate at all (passthrough stub).
 */
@RunWith(AndroidJUnit4::class)
class AdminPinGateUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun clearGate() {
        context.getSharedPreferences("admin_gate", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun fields() = compose.onAllNodes(hasSetTextAction())

    @Test
    fun firstLaunchSetsPinAndUnlocks() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AdminPinGate { Text("المحتوى المحمي") }
            }
        }
        compose.onNodeWithText("عيّن رمز دخول لنسخة المدير").assertIsDisplayed()
        compose.onNodeWithText("المحتوى المحمي").assertDoesNotExist()
        fields()[0].performTextInput("1234")
        fields()[1].performTextInput("1234")
        compose.onNodeWithText("حفظ").performClick()
        compose.onNodeWithText("المحتوى المحمي").assertIsDisplayed()
    }

    @Test
    fun wrongPinStaysLockedRightPinOpens() {
        AdminPinStore.setPin(context, "1234")
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AdminPinGate { Text("المحتوى المحمي") }
            }
        }
        compose.onNodeWithText("أدخل رمز الدخول").assertIsDisplayed()
        fields()[0].performTextInput("9999")
        compose.onNodeWithText("فتح").performClick()
        compose.onNodeWithText("رمز خاطئ").assertIsDisplayed()
        compose.onNodeWithText("المحتوى المحمي").assertDoesNotExist()
        fields()[0].performTextClearance()
        fields()[0].performTextInput("1234")
        compose.onNodeWithText("فتح").performClick()
        compose.onNodeWithText("المحتوى المحمي").assertIsDisplayed()
    }

    @Test
    fun setupRejectsShortAndMismatchedPins() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                AdminPinGate { Text("المحتوى المحمي") }
            }
        }
        fields()[0].performTextInput("12")
        fields()[1].performTextInput("12")
        compose.onNodeWithText("حفظ").performClick()
        compose.onNodeWithText("الرمز قصير — ٤ أرقام على الأقل").assertIsDisplayed()
        compose.onNodeWithText("المحتوى المحمي").assertDoesNotExist()

        fields()[0].performTextClearance()
        fields()[1].performTextClearance()
        fields()[0].performTextInput("1234")
        fields()[1].performTextInput("9999")
        compose.onNodeWithText("حفظ").performClick()
        compose.onNodeWithText("الرمزان غير متطابقين").assertIsDisplayed()
        compose.onNodeWithText("المحتوى المحمي").assertDoesNotExist()
    }

    @Test
    fun storeKeepsSaltedHashNotThePin() {
        AdminPinStore.setPin(context, "1234")
        val raw = context.getSharedPreferences("admin_gate", Context.MODE_PRIVATE)
            .getString("hash", "")!!
        assertEquals(false, raw.contains("1234"))
        assertEquals(true, AdminPinStore.verify(context, "1234"))
        assertEquals(false, AdminPinStore.verify(context, "1235"))
    }
}
