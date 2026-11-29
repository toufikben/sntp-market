package dz.sntp.market.ui

/**
 * Settings moved out of the bottom bar into a gear that opens an overlay from
 * any tab. Tab selection and overlay visibility are deliberately independent:
 * changing one must never reset the other.
 */
data class NavState(
    val tab: Int = 0,
    val showSettings: Boolean = false,
) {
    fun selectTab(index: Int): NavState = copy(tab = index)
    fun openSettings(): NavState = copy(showSettings = true)
    fun closeSettings(): NavState = copy(showSettings = false)
}
