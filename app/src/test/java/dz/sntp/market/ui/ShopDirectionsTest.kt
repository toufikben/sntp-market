package dz.sntp.market.ui

import dz.sntp.market.data.model.Shop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShopDirectionsTest {
    private fun shop(lat: Double?, lng: Double?) = Shop(
        id = "1", name = "محل SNTP", category = null, phone = null,
        whatsapp = null, isVerified = false, shopNumber = null,
        lat = lat, lng = lng,
    )

    @Test
    fun `geo uri uses latin digits and encoded label`() {
        val s = shop(36.724663, 3.222052)
        assertEquals(
            "geo:36.724663,3.222052?q=36.724663,3.222052(%D9%85%D8%AD%D9%84%20SNTP)",
            geoUri(s),
        )
    }

    @Test
    fun `no coordinates means no directions`() {
        assertNull(geoUri(shop(null, 3.2)))
        assertNull(geoUri(shop(36.7, null)))
    }

    @Test
    fun `OSM fallback URL keeps the same coordinates`() {
        assertEquals(
            "https://www.openstreetmap.org/?mlat=36.724663&mlon=3.222052#map=17/36.724663/3.222052",
            osmUri(shop(36.724663, 3.222052)),
        )
    }

    // Offers carry coordinates with no Shop behind them; the shop overload alone
    // left AdsScreen building its own geo string by hand.
    @Test
    fun `offer coordinates produce the same geo uri shape`() {
        assertEquals(
            "geo:36.7,3.2?q=36.7,3.2",
            geoUri(36.7, 3.2),
        )
    }

    @Test
    fun `offer label is encoded like a shop name`() {
        assertEquals(
            "geo:36.7,3.2?q=36.7,3.2(%D8%AA%D8%AE%D9%81%D9%8A%D8%B6)",
            geoUri(36.7, 3.2, "تخفيض"),
        )
    }

    @Test
    fun `blank label is dropped instead of producing empty parentheses`() {
        assertEquals("geo:36.7,3.2?q=36.7,3.2", geoUri(36.7, 3.2, "  "))
    }

    @Test
    fun `offer without coordinates has no map and no copy text`() {
        assertNull(geoUri(null, null))
        assertNull(osmUri(null, null))
        assertNull(coordsText(null, 3.2))
        assertNull(coordsText(36.7, null))
    }

    @Test
    fun `copied text is plain coordinates a chat can read`() {
        assertEquals("36.724663, 3.222052", coordsText(36.724663, 3.222052))
    }

    // Ad links are typed by hand in the admin app and stored verbatim, so the
    // launch rule is the only thing standing between a typo and the launcher.
    @Test
    fun `web urls launch only over http or https`() {
        assertEquals("https://example.dz", normalizeWebUrl("example.dz"))
        assertEquals("https://example.dz", normalizeWebUrl("  https://example.dz "))
        assertEquals("http://example.dz/x", normalizeWebUrl("http://example.dz/x"))
        assertEquals("HTTPS://EXAMPLE.DZ", normalizeWebUrl("HTTPS://EXAMPLE.DZ"))
    }

    @Test
    fun `other schemes and blanks are refused`() {
        assertNull(normalizeWebUrl(null))
        assertNull(normalizeWebUrl("   "))
        assertNull(normalizeWebUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertNull(normalizeWebUrl("market://details?id=dz.sntp.market"))
        assertNull(normalizeWebUrl("javascript:alert(1)"))
        assertNull(normalizeWebUrl("mailto:someone@example.dz"))
    }
}
