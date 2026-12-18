package dz.sntp.market.util

import dz.sntp.market.data.model.DaySchedule
import dz.sntp.market.data.model.ShopPresence
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.OffsetDateTime

/**
 * The dot's rules, tested where they are decided rather than where they are
 * drawn. Every case here exists because getting it wrong would tell a customer
 * a shop is open when nobody confirmed it.
 */
class ShopPresenceTest {

    private fun iso(plusMinutes: Long): String =
        OffsetDateTime.now().plusMinutes(plusMinutes).toString()

    private val openWeek = (1..7).map { DaySchedule(day = it, open = "00:00", close = "23:59") }
    private val closedWeek = (1..7).map { DaySchedule(day = it) }

    @Test
    fun `live open confirmation wins over the timetable`() {
        val p = MarketTime.shopPresence(
            presence = "open",
            presenceUntil = iso(60),
            hours = closedWeek,
            nowMin = 10 * 60,
            day = 1,
        )
        assertEquals(ShopPresence.OPEN, p)
    }

    @Test
    fun `live closed confirmation wins even inside declared hours`() {
        // The owner closed early. The timetable says open, the owner says shut.
        val p = MarketTime.shopPresence(
            presence = "closed",
            presenceUntil = iso(60),
            hours = openWeek,
            nowMin = 10 * 60,
            day = 1,
        )
        assertEquals(ShopPresence.CLOSED, p)
    }

    @Test
    fun `expired open confirmation falls back to the timetable, never to open`() {
        val p = MarketTime.shopPresence(
            presence = "open",
            presenceUntil = iso(-60),
            hours = openWeek,
            nowMin = 10 * 60,
            day = 1,
        )
        assertEquals(ShopPresence.SCHEDULED, p)
    }

    @Test
    fun `expired closed confirmation falls back to the timetable`() {
        val p = MarketTime.shopPresence(
            presence = "closed",
            presenceUntil = iso(-60),
            hours = openWeek,
            nowMin = 10 * 60,
            day = 1,
        )
        assertEquals(ShopPresence.SCHEDULED, p)
    }

    @Test
    fun `no confirmation and no hours means unknown, not closed`() {
        val p = MarketTime.shopPresence(
            presence = null,
            presenceUntil = null,
            hours = emptyList(),
            nowMin = 10 * 60,
            day = 1,
        )
        assertEquals(ShopPresence.UNKNOWN, p)
    }

    @Test
    fun `declared closed day reports closed`() {
        val p = MarketTime.shopPresence(
            presence = null,
            presenceUntil = null,
            hours = listOf(DaySchedule(day = 1)),
            nowMin = 10 * 60,
            day = 1,
        )
        assertEquals(ShopPresence.CLOSED, p)
    }

    @Test
    fun `outside today's window reports closed`() {
        val p = MarketTime.shopPresence(
            presence = null,
            presenceUntil = null,
            hours = listOf(DaySchedule(day = 1, open = "08:00", close = "12:00")),
            nowMin = 18 * 60,
            day = 1,
        )
        assertEquals(ShopPresence.CLOSED, p)
    }

    @Test
    fun `inside today's window reports scheduled, never open`() {
        val p = MarketTime.shopPresence(
            presence = null,
            presenceUntil = null,
            hours = listOf(DaySchedule(day = 1, open = "08:00", close = "17:00")),
            nowMin = 9 * 60,
            day = 1,
        )
        assertEquals(ShopPresence.SCHEDULED, p)
    }

    @Test
    fun `garbage expiry is treated as no confirmation`() {
        val p = MarketTime.shopPresence(
            presence = "open",
            presenceUntil = "not-a-date",
            hours = emptyList(),
            nowMin = 10 * 60,
            day = 1,
        )
        assertEquals(ShopPresence.UNKNOWN, p)
    }
}
