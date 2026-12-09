package dz.sntp.market

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.model.Tier
import dz.sntp.market.ui.SettingsSection
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings is where the promises live: the morning alert, the battery-killer
 * escape hatch, privacy, and account deletion. This renders the real section
 * and asserts its groups are present, because a settings screen that silently
 * drops the deletion row is a policy failure, not a layout bug.
 */
@RunWith(AndroidJUnit4::class)
class SettingsUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun render() {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SettingsSection(
                        notifyEnabled = true,
                        notifyHour = 5,
                        themeMode = 0,
                        reputation = 100,
                        versionName = "0.1.2",
                        tier = Tier.FREE,
                        onNotifyToggle = {},
                        onThemeMode = {},
                        onOpenBattery = {},
                        onPrivacy = {},
                        onUpgrade = {},
                        onFeedback = {},
                        onDeleteAccount = {},
                        onClose = {},
                    )
                }
            }
        }
    }

    @Test
    fun groupsAndPrivacyRowArePresent() {
        render()
        compose.onNodeWithText("الإعدادات").assertIsDisplayed()
        compose.onNodeWithText("التنبيهات").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("الحساب").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("سياسة الخصوصية").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun morningNotificationRowIsPresent() {
        render()
        compose.onNodeWithText("إشعار الصباح").performScrollTo().assertIsDisplayed()
    }
}
