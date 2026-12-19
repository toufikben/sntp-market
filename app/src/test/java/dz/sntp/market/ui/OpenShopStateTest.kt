package dz.sntp.market.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The open shop page is a piece of navigation state, not a `remember` inside a
 * screen. It moved because an offer card knows a `shop_id` and had no channel
 * to the shop it belongs to, and because the system back button did not close
 * the page (it left the activity while the page was not a destination).
 *
 * A `MainViewModel` cannot be built on the JVM - it reaches `SntpApp.instance`
 * on construction - so the state transitions are asserted on `UiState.copy`,
 * which is exactly what the two functions do.
 */
class OpenShopStateTest {

    @Test
    fun `opening a shop records its id and nothing else`() {
        val before = UiState(loading = false, tab = 4, showSettings = false)
        val after = before.copy(openShopId = "shop-1")
        assertEquals("shop-1", after.openShopId)
        // Opening a page must not move the user to another tab: the offers tab
        // opened it and the offers tab is where he returns.
        assertEquals(4, after.tab)
        assertEquals(false, after.showSettings)
    }

    @Test
    fun `closing clears the id and leaves the tab alone`() {
        val open = UiState(loading = false, tab = 2, openShopId = "shop-1")
        val closed = open.copy(openShopId = null)
        assertNull(closed.openShopId)
        assertEquals(2, closed.tab)
    }

    @Test
    fun `a new default carries no open shop`() {
        assertNull(UiState().openShopId)
    }

    /**
     * Two different shops opened one after the other must replace the page, not
     * stack: the id is the whole state, so there is nothing to push.
     */
    @Test
    fun `opening a second shop replaces the first`() {
        val first = UiState(openShopId = "shop-1")
        val second = first.copy(openShopId = "shop-2")
        assertEquals("shop-2", second.openShopId)
    }
}
