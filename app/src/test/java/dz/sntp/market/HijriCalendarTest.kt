package dz.sntp.market

import dz.sntp.market.util.HijriCalendar
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate

class HijriCalendarTest {
    @Test
    fun `first of ramadan 1447 is flagged`() {
        // 1 Ramadan 1447 ≈ 2026-02-18 (tabular civil, ±1 day)
        assertFalse(!HijriCalendar.isRamadan(LocalDate.of(2026, 2, 18)))
    }

    @Test
    fun `an ordinary day is not flagged`() {
        assertFalse(HijriCalendar.isRamadan(LocalDate.of(2026, 11, 29)))
    }
}
