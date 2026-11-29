package dz.sntp.market.util

import java.time.LocalDate

/**
 * Tabular Islamic calendar: an approximation good to about one day. Used only
 * to show an advisory — never to invent an opening time or a fixed Ramadan
 * timetable. Friday hours still come from `market_schedule`.
 */
object HijriCalendar {
    private val EPOCH = LocalDate.of(1948, 1, 1).toEpochDay()

    fun isRamadan(date: LocalDate): Boolean {
        val days = date.toEpochDay() - EPOCH
        if (days < 0) return false
        val year = 1367 + (days * 30 / 10631).toInt()
        val dayOfYear = (days - (year - 1367) * 10631L / 30L).toInt() + 1
        val month = (dayOfYear * 30) / 354 + 1
        return month == 9
    }
}
