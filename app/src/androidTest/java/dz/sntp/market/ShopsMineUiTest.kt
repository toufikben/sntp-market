package dz.sntp.market

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dz.sntp.market.data.model.Shop
import dz.sntp.market.ui.ShopsSection
import dz.sntp.market.ui.theme.SntpTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * «محلاتي» chip: a trader filtering the directory to shops recorded against
 * this device. The chip exists only when the device actually owns a listed
 * shop - showing it to everyone else would be an empty promise.
 */
@RunWith(AndroidJUnit4::class)
class ShopsMineUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun shop(id: String, name: String, owner: String?) = Shop(
        id = id,
        name = name,
        category = "أحذية",
        phone = null,
        whatsapp = null,
        isVerified = false,
        shopNumber = null,
        ownerDevice = owner,
    )

    private fun render(shops: List<Shop>, myDeviceId: String?) {
        compose.setContent {
            SntpTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ShopsSection(
                        shops = shops,
                        isPro = true,
                        unlocked = emptySet(),
                        onUnlock = {},
                        onOpenShop = {},
                        onAddShop = {},
                        myDeviceId = myDeviceId,
                    )
                }
            }
        }
    }

    @Test
    fun mineChipFiltersToOwnShops() {
        render(
            shops = listOf(
                shop("1", "محل النور", "dev-1"),
                shop("2", "محل الأمل", "dev-2"),
            ),
            myDeviceId = "dev-1",
        )
        compose.onNodeWithText("محلاتي").performScrollTo().performClick()
        compose.onNodeWithText("محل النور").assertExists()
        compose.onNodeWithText("محل الأمل").assertDoesNotExist()
    }

    @Test
    fun noMineChipWhenDeviceOwnsNothing() {
        render(
            shops = listOf(shop("2", "محل الأمل", "dev-2")),
            myDeviceId = "dev-1",
        )
        compose.onNodeWithText("محلاتي").assertDoesNotExist()
    }
}
