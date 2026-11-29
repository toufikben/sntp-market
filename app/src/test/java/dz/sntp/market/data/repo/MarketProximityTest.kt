package dz.sntp.market.data.repo

import dz.sntp.market.data.model.MarketInfo
import dz.sntp.market.data.model.Proximity
import org.junit.Assert.assertEquals
import org.junit.Test

class MarketProximityTest {
    private val sntp = MarketInfo(
        slug = "sntp-el-hamiz",
        nameAr = "سوق SNTP",
        nameFr = "Marché SNTP",
        lat = 36.724663,
        lng = 3.222052,
    )
    private val babEzzouar = MarketInfo(
        slug = "bab-ezzouar-chinese-shoes",
        nameAr = "الشينوة",
        nameFr = "Chinoua",
        lat = 36.7240,
        lng = 3.1750,
    )

    @Test
    fun `a trader at Bab Ezzouar is outside SNTP radius but inside the new market`() {
        // The two markets are ~4.2 km apart: outside SNTP's 1200 m vote radius
        // but inside its 5000 m "far" band.
        assertEquals(Proximity.NEAR, proximityTo(36.7240, 3.1750, 10f, sntp))
        assertEquals(Proximity.INSIDE, proximityTo(36.7240, 3.1750, 10f, babEzzouar))
    }

    @Test
    fun `a trader at SNTP is outside Bab Ezzouar radius`() {
        assertEquals(Proximity.NEAR, proximityTo(36.724663, 3.222052, 10f, babEzzouar))
        assertEquals(Proximity.INSIDE, proximityTo(36.724663, 3.222052, 10f, sntp))
    }

    @Test
    fun `accuracy is added to the distance so a vague fix cannot pass`() {
        assertEquals(Proximity.NEAR, proximityTo(36.7240, 3.1750, 3000f, babEzzouar))
    }

    @Test
    fun `no location is unknown`() {
        assertEquals(Proximity.UNKNOWN, proximityTo(null, null, 0f, sntp))
    }
}
