package dz.sntp.market.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForecastConsensusTest {
    private fun row(user: String, status: String, opens: String? = null, closes: String? = null) =
        ForecastRow(
            userId = user,
            status = status,
            opensAt = opens,
            closesAt = closes,
            updatedAt = "2026-11-29T10:00:00Z",
        )

    @Test
    fun `two voters never reach a consensus`() {
        val summary = summarizeForecast(listOf(row("a", "open"), row("b", "open")))
        assertNull(summary.status)
        assertEquals(2, summary.voters)
    }

    @Test
    fun `three voters at sixty percent reach open`() {
        val summary = summarizeForecast(
            listOf(row("a", "open", "06:00", "14:00"), row("b", "open"), row("c", "closed")),
        )
        assertEquals("open", summary.status)
        assertEquals(3, summary.voters)
        assertEquals(67, summary.percent)
        assertEquals("06:00", summary.opensAt)
        assertEquals("14:00", summary.closesAt)
    }

    @Test
    fun `three voters split two closed one open resolve closed`() {
        val summary = summarizeForecast(
            listOf(row("a", "closed"), row("b", "closed"), row("c", "open")),
        )
        assertEquals("closed", summary.status)
    }

    @Test
    fun `three voters split evenly stay unknown`() {
        // 3 voters cannot split evenly; four can. 2/4 = 50% is below the bar.
        val summary = summarizeForecast(
            listOf(row("a", "open"), row("b", "open"), row("c", "closed"), row("d", "closed")),
        )
        assertNull(summary.status)
    }

    @Test
    fun `a repeated user id counts once`() {
        val summary = summarizeForecast(
            listOf(row("a", "open"), row("a", "closed"), row("b", "open"), row("c", "open")),
        )
        assertEquals(3, summary.voters)
        assertEquals("open", summary.status)
    }

    @Test
    fun `an admin announcement always wins over trader consensus`() {
        val trader = summarizeForecast(
            listOf(row("a", "open"), row("b", "open"), row("c", "open")),
        )
        val final = applyAnnouncement(
            trader,
            AnnouncementRow(status = "closed", opensAt = null, closesAt = null, reasonAr = "صيانة"),
        )
        assertEquals("closed", final.status)
        assertEquals(true, final.fromAdmin)
    }

    @Test
    fun `no rows means no forecast at all`() {
        val summary = summarizeForecast(emptyList())
        assertNull(summary.status)
        assertEquals(0, summary.voters)
    }
}
