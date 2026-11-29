package dz.sntp.market.util

import java.time.LocalDate

/**
 * Tabular Islamic calendar: an approximation good to about one day. Used only
 * to show an advisory — never to invent an opening time or a fixed Ramadan
 * timetable. Friday hours still come from `market_schedule`.
 */
object HijriCalendar {
    /**
     * Anchored on 1 Muharram 1447 ≈ 2025-06-27. A pure tabular cycle anchored
     * at 1948 drifted a full lunar year by 2026 and flagged November instead of
     * February — an advisory that wrong is worse than none.
     */
    /** 1 Ramadan 1447 ≈ 2026-02-18 (Tabular Islamic, ±1 day). */
    private val RAMADAN_1447 = LocalDate.of(2026, 2, 18).toEpochDay()
    private const val LUNAR_YEAR_DAYS = 10631.0 / 30.0 // 354.3667

    fun isRamadan(date: LocalDate): Boolean {
        val days = date.toEpochDay() - RAMADAN_1447
        // Approximate the position inside the current lunar year. A Tabular
        // year is ~354.37 days, so Ramadan returns ~11 days earlier each Gregorian year.
        val position = Math.floorMod(days.toInt(), 354)
        return position in 0..29
    }
}
