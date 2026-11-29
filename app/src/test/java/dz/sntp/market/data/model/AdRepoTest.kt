package dz.sntp.market.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class AdRepoTest {
    @Test
    fun `expired or inactive campaign items are filtered client side`() {
        val now = "2026-11-29T10:00:00Z"
        val items = listOf(
            ad(1, "live", active = true, "2026-11-29T00:00:00Z", "2026-11-30T00:00:00Z"),
            ad(2, "expired", active = true, "2026-11-01T00:00:00Z", "2026-11-28T00:00:00Z"),
            ad(3, "inactive", active = false, "2026-11-29T00:00:00Z", "2026-11-30T00:00:00Z"),
            ad(4, "not-started", active = true, "2026-11-30T00:00:00Z", "2026-12-01T00:00:00Z"),
        )
        assertEquals(listOf(1L), filterLiveAds(items, now).map { it.id })
    }

    @Test
    fun `client keeps at most ten items even if server returns more`() {
        val now = "2026-11-29T10:00:00Z"
        val items = (1..15).map {
            ad(it.toLong(), "x", true, "2026-11-01T00:00:00Z", "2026-11-30T00:00:00Z")
        }
        assertEquals(10, filterLiveAds(items, now).size)
    }

    private fun ad(
        id: Long,
        title: String,
        active: Boolean,
        starts: String,
        ends: String,
    ) = AdItem(
        id = id,
        title = title,
        campaign = AdCampaignRef(active = active, startsAt = starts, endsAt = ends),
    )
}
