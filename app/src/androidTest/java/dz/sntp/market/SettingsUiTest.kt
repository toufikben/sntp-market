package dz.sntp.market

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

    // ---------------------------------------------------- every tap target

    private fun renderRecording(events: MutableList<String>) {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SettingsSection(
                        notifyEnabled = true,
                        notifyHour = 5,
                        themeMode = 0,
                        reputation = 100,
                        versionName = "0.1.10",
                        tier = Tier.FREE,
                        onNotifyToggle = { events.add("notify:$it") },
                        onThemeMode = { events.add("theme:$it") },
                        onOpenBattery = { events.add("battery") },
                        onPrivacy = { events.add("privacy") },
                        onUpgrade = { events.add("upgrade") },
                        onFeedback = { events.add("feedback") },
                        onDeleteAccount = { events.add("delete") },
                        onClose = { events.add("close") },
                    )
                }
            }
        }
    }

    @Test
    fun notifySwitchFiresWithTheNewValue() {
        val events = mutableListOf<String>()
        renderRecording(events)
        compose.onAllNodes(isToggleable())[0].performClick()
        org.junit.Assert.assertEquals(listOf("notify:false"), events)
    }

    @Test
    fun themeSegmentFiresItsIndex() {
        val events = mutableListOf<String>()
        renderRecording(events)
        compose.onNodeWithText("داكن").performScrollTo().performClick()
        org.junit.Assert.assertEquals(listOf("theme:2"), events)
    }

    @Test
    fun upgradeMiniActionFiresForFreeTier() {
        val events = mutableListOf<String>()
        renderRecording(events)
        compose.onNodeWithText("ترقية").performScrollTo().performClick()
        org.junit.Assert.assertEquals(listOf("upgrade"), events)
    }

    /**
     * The Pro row used to be dead: a pill and nothing to tap, so a paying user
     * could never open the sheet to see what he bought or what it costs. The row
     * must open the sheet for a Pro holder too.
     */
    @Test
    fun planRowOpensUpgradeSheetForProTier() {
        val events = mutableListOf<String>()
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SettingsSection(
                        notifyEnabled = true,
                        notifyHour = 5,
                        themeMode = 0,
                        reputation = 100,
                        versionName = "0.1.3",
                        tier = Tier.PRO,
                        onNotifyToggle = {},
                        onThemeMode = {},
                        onOpenBattery = {},
                        onPrivacy = {},
                        onUpgrade = { events.add("upgrade") },
                        onFeedback = {},
                        onDeleteAccount = {},
                        onClose = {},
                    )
                }
            }
        }
        compose.onNodeWithText("خطتك الحالية").performScrollTo().performClick()
        org.junit.Assert.assertEquals(listOf("upgrade"), events)
    }

    /**
     * The hour was display-only. Tapping the row must open the picker and the
     * picker's confirm must report hour 0-23 back to the caller.
     */
    @Test
    fun notifyRowOpensTheTimePickerAndConfirms() {
        val events = mutableListOf<String>()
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
                        onNotifyTime = { h, m -> events.add("time:$h:$m") },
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
        compose.onNodeWithText("إشعار الصباح").performScrollTo().performClick()
        compose.onNodeWithText("وقت إشعار الصباح").assertIsDisplayed()
        // Confirming the untouched dial must hand back the value it opened on, not
        // a coerced default: the dialog is a deliberate no-op test of the wiring.
        compose.onNodeWithText("حسناً").performClick()
        org.junit.Assert.assertEquals(listOf("time:5:0"), events)
    }

    @Test
    fun deleteAccountRowFires() {
        val events = mutableListOf<String>()
        renderRecording(events)
        compose.onNodeWithText("حذف حسابي وبياناتي").performScrollTo().performClick()
        org.junit.Assert.assertEquals(listOf("delete"), events)
    }

    @Test
    fun feedbackRowFires() {
        val events = mutableListOf<String>()
        renderRecording(events)
        compose.onNodeWithText("أبلغ عن خطأ").performScrollTo().performClick()
        org.junit.Assert.assertEquals(listOf("feedback"), events)
    }

    @Test
    fun batteryAndPrivacyOpenActionsFireSeparately() {
        val events = mutableListOf<String>()
        renderRecording(events)
        // Two «فتح» mini actions: battery first (device group), privacy second.
        compose.onAllNodesWithText("فتح")[0].performScrollTo().performClick()
        compose.onAllNodesWithText("فتح")[1].performScrollTo().performClick()
        org.junit.Assert.assertEquals(listOf("battery", "privacy"), events)
    }

    @Test
    fun backButtonFiresClose() {
        val events = mutableListOf<String>()
        renderRecording(events)
        compose.onNodeWithContentDescription("رجوع").performClick()
        org.junit.Assert.assertEquals(listOf("close"), events)
    }
}
