package dz.sntp.market.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ForecastDayTest {
    @Test
    fun `today maps to itself`() {
        val today = LocalDate.of(2026, 11, 29) // Sunday, ISO 7
        assertEquals(today, forecastDateFor(7, today))
    }

    @Test
    fun `tomorrow maps to the next day`() {
        val today = LocalDate.of(2026, 11, 29) // Sunday
        assertEquals(LocalDate.of(2026, 11, 30), forecastDateFor(1, today))
    }

    @Test
    fun `a day earlier in the week wraps forward, never into the past`() {
        val today = LocalDate.of(2026, 11, 25) // Wednesday, ISO 3
        val friday = forecastDateFor(5, today)
        assertEquals(LocalDate.of(2026, 11, 27), friday)
        assertEquals(true, friday.isAfter(today))
    }
}
