package dz.sntp.market.ui

import java.time.LocalDate

/**
 * The week screen lists days by ISO weekday. A forecast belongs to a concrete
 * date, so each row is mapped to the next occurrence of that weekday: today
 * stays today, anything else moves forward and never into the past.
 */
fun forecastDateFor(isoWeekday: Int, today: LocalDate): LocalDate {
    val delta = (isoWeekday - today.dayOfWeek.value + 7) % 7
    return today.plusDays(delta.toLong())
}
