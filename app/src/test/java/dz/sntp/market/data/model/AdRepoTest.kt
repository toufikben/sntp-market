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

    /**
     * PostgREST emits timestamptz as `...+00:00`, while the client used to pass a
     * `...Z` string and compare the two lexicographically. `+` sorts below `Z`,
     * so a campaign already over compared as still live. Instants fix it.
     */
    @Test
    fun `offset formatted timestamps are compared as instants not strings`() {
        val now = "2026-11-29T10:00:00.000000+00:00"
        val items = listOf(
            ad(1, "live", true, "2026-11-29T00:00:00.123456+00:00", "2026-11-30T00:00:00+00:00"),
            ad(2, "ended", true, "2026-11-01T00:00:00+00:00", "2026-11-28T09:00:00+00:00"),
            ad(3, "future", true, "2026-11-29T10:00:01+00:00", "2026-11-30T00:00:00+00:00"),
        )
        assertEquals(listOf(1L), filterLiveAds(items, now).map { it.id })
    }

    @Test
    fun `unparseable window is dropped rather than shown`() {
        val now = "2026-11-29T10:00:00Z"
        val items = listOf(ad(1, "bad", true, "", "2026-11-30T00:00:00Z"))
        assertEquals(emptyList<Long>(), filterLiveAds(items, now).map { it.id })
    }

    /**
     * VIP: a campaign paid for national reach must appear on every market's Ads
     * tab, while an ordinary campaign stays inside the market it was sold for.
     */
    @Test
    fun `nationwide campaign is shown in every market, local one only at home`() {
        val now = "2026-11-29T10:00:00Z"
        val items = listOf(
            ad(1, "national", true, "2026-11-29T00:00:00Z", "2026-11-30T00:00:00Z",
                market = "sntp-el-hamiz", nationwide = true),
            ad(2, "local-sntp", true, "2026-11-29T00:00:00Z", "2026-11-30T00:00:00Z",
                market = "sntp-el-hamiz"),
            ad(3, "local-bab", true, "2026-11-29T00:00:00Z", "2026-11-30T00:00:00Z",
                market = "bab-ezzouar-chinese-shoes"),
        )
        assertEquals(
            listOf(1L, 2L),
            filterLiveAds(items, now, "sntp-el-hamiz").map { it.id },
        )
        assertEquals(
            listOf(1L, 3L),
            filterLiveAds(items, now, "bab-ezzouar-chinese-shoes").map { it.id },
        )
    }

    private fun ad(
        id: Long,
        title: String,
        active: Boolean,
        starts: String,
        ends: String,
        market: String? = null,
        nationwide: Boolean = false,
    ) = AdItem(
        id = id,
        title = title,
        campaign = AdCampaignRef(
            active = active,
            startsAt = starts,
            endsAt = ends,
            marketSlug = market,
            nationwide = nationwide,
        ),
    )
}
