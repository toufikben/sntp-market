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
}
