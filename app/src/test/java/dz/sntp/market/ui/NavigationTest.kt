package dz.sntp.market.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationTest {
    @Test
    fun `settings gear overlay survives tab selection`() {
        val nav = NavState(tab = 0).openSettings().selectTab(2)
        assertTrue(nav.showSettings)
        assertEquals(2, nav.tab)
    }

    @Test
    fun `closing settings keeps the selected tab`() {
        val nav = NavState(tab = 3).openSettings().closeSettings()
        assertFalse(nav.showSettings)
        assertEquals(3, nav.tab)
    }
}
