package dz.sntp.market.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure contract tests: no Android framework needed. */
class OnboardingTest {

    @Test
    fun `store link targets this app id`() {
        assertTrue(PLAY_STORE_URL.startsWith("https://play.google.com/store/apps/details?id="))
        assertTrue(PLAY_STORE_URL.endsWith("dz.sntp.market"))
    }

    @Test
    fun `store link has no tracking parameters`() {
        assertTrue(!PLAY_STORE_URL.contains("?") || PLAY_STORE_URL.indexOf("&") == -1)
    }
}
