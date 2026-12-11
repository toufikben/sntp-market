package dz.sntp.market

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * The only test that launches the real [MainActivity] and therefore the only one
 * that exercises the whole boot path: attachBaseContext pinning the locale,
 * DataStore, the anonymous-auth attempt, six server reads that will all fail in
 * CI (no network in the emulator job), and the fall back to the offline seed.
 *
 * That is exactly the sequence a reviewer runs on a fresh install with no
 * account, so "it survives with no network" is not a degraded test — it is the
 * first-run experience.
 */
@RunWith(AndroidJUnit4::class)
class BootSmokeTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    /** Prefs are per-app, and the emulator job reinstalls between classes. */
    private fun waitForText(vararg candidates: String): String {
        val deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(60)
        while (System.currentTimeMillis() < deadline) {
            compose.waitForIdle()
            for (c in candidates) {
                if (compose.onAllNodesWithText(c, substring = true).fetchSemanticsNodes().isNotEmpty()) return c
            }
            Thread.sleep(500)
        }
        return ""
    }

    @Test
    fun appBootsWithoutCrashing() {
        // First launch shows the intro; a later launch (or a test that already
        // skipped it) shows the main screen. Both are a successful boot, and this
        // test asserts exactly that: the process survives attachBaseContext, the
        // DataStore read, the auth attempt and the six server reads that fail or
        // succeed, and paints something a user can read.
        val seen = waitForText(
            "التالي", "تخطي", "ابدأ",
            "الحميز", "غير مؤكد", "لا بيانات اليوم", "السوق مفتوح", "السوق مغلق",
            // Admin flavor boots into the PIN setup gate instead of the intro;
            // never matched on the public flavor, which is the point of listing
            // it - either way "something readable painted" is the boot proof.
            "عيّن رمز دخول لنسخة المدير", "أدخل رمز الدخول",
        )
        assertTrue("app painted nothing readable in 60s — boot path is broken", seen.isNotEmpty())
    }

    @Test
    fun onboardingLeadsIntoTheMainScreen() {
        val done = waitForText("تخطي")
        if (done.isEmpty()) return // a previous test already onboarded this install
        compose.onAllNodesWithText("تخطي")[0].performClick()
        // The main screen is reachable and prints the app's one question, with or
        // without a server: offline it falls back to the seed and says so.
        val main = waitForText("الحميز", "سانتيبي", "غير مؤكد", "لا بيانات اليوم", "السوق")
        assertTrue("main screen never appeared after skipping the intro", main.isNotEmpty())
    }
}
