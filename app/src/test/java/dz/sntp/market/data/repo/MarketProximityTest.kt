package dz.sntp.market.data.repo

import dz.sntp.market.data.model.MarketInfo
import dz.sntp.market.data.model.Proximity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    /**
     * The server clamps the claimed accuracy to far_radius before adding it.
     * Without the same clamp here a cell-tower fix claiming ±9 km pushed the
     * client figure past 20 km and the vote was refused locally for a distance
     * the server never used.
     */
    @Test
    fun `an inflated accuracy claim is clamped to the far radius, not trusted`() {
        // ~0.93 km from SNTP, claim of 9 km. Clamped: 0.93 + 5 = 5.93 km.
        // Unclamped it would be 9.93 km — still inside 20 km, so assert the
        // number itself rather than only the tier.
        val d = distanceWithAccuracy(36.7330, 3.222052, 9000f, sntp)
        assertTrue("expected the 5 km clamp, got $d", d in 5_000.0..7_000.0)
        // 0.93 km + the clamped 5 km = 5.93 km, past this market's 5 km far
        // radius - but well inside the 20 km gate, which is the point: without
        // the clamp the claim alone would have been 9 km of "distance".
        assertEquals(Proximity.FAR, proximityTo(36.7330, 3.222052, 9000f, sntp))
    }

    /** Raw distance + clamped accuracy is the single figure both gates use. */
    @Test
    fun `the gate distance never exceeds raw plus the clamped accuracy`() {
        val raw = distanceWithAccuracy(36.7330, 3.222052, 0f, sntp)
        // A 60 km claim must land on raw + far_radius (5 km), never on 60 km.
        val claimed = distanceWithAccuracy(36.7330, 3.222052, 60_000f, sntp)
        assertEquals(raw + sntp.farRadiusM, claimed, 0.5)
        assertTrue("claim beyond far radius must clamp", claimed < raw + 6_000.0)
    }

    @Test
    fun `nonsense accuracy is treated as no accuracy`() {
        val raw = distanceWithAccuracy(36.7330, 3.222052, 0f, sntp)
        assertEquals(raw, distanceWithAccuracy(36.7330, 3.222052, -50f, sntp), 0.0001)
        assertEquals(raw, distanceWithAccuracy(36.7330, 3.222052, Float.NaN, sntp), 0.0001)
    }

    /**
     * The shop-pin gate matches `submit-shop`, which compares the RAW fix to
     * far_radius with no accuracy term. Adding accuracy here refused a pin the
     * server would have stored.
     */
    @Test
    fun `a shop pin inside the far radius is accepted regardless of fix noise`() {
        // 4.19 km from SNTP, far radius 5 km: inside on the raw fix.
        assertTrue(withinShopRadius(36.7240, 3.1750, sntp))
        // Same fix with a ±3 km accuracy claim: proximityTo says FAR, but the
        // server keeps this pin - so must we.
        assertEquals(Proximity.FAR, proximityTo(36.7240, 3.1750, 3000f, sntp))
        assertTrue(withinShopRadius(36.7240, 3.1750, sntp))
    }

    @Test
    fun `a shop pin beyond the far radius is refused`() {
        // ~11 km north of SNTP.
        assertFalse(withinShopRadius(36.8240, 3.222052, sntp))
    }
}
