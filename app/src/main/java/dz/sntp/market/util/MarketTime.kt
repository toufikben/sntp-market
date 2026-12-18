package dz.sntp.market.util

import dz.sntp.market.data.model.DaySchedule
import dz.sntp.market.data.model.ShopPresence
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * All market logic runs on Africa/Algiers. The device may be set to anything,
 * so nothing here trusts the phone's zone.
 */
object MarketTime {

    val ZONE: ZoneId = ZoneId.of("Africa/Algiers")

    private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun now(): Instant = Instant.now()

    fun today(): LocalDate = LocalDate.now(ZONE)

    fun isoDay(d: LocalDate = today()): String = d.toString()

    /** ISO day number: Monday = 1 … Sunday = 7. */
    fun isoDayNumber(d: LocalDate = today()): Int = d.dayOfWeek.value

    fun parseTime(raw: String?): LocalTime? = runCatching {
        val cleaned = raw?.trim()?.replace("H", ":").orEmpty()
        if (cleaned.length < 4) return@runCatching null
        LocalTime.parse(cleaned.padStart(5, '0'), HHMM)
    }.getOrNull()

    fun format(time: LocalTime?): String? = time?.format(HHMM)

    fun minutesOfDay(t: LocalTime): Int = t.hour * 60 + t.minute

    fun nowMinutes(): Int {
        val n = LocalTime.now(ZONE)
        return n.hour * 60 + n.minute
    }

    /** Minutes from now until [target], wrapping to the next day when needed. */
    fun minutesUntil(target: String?): Int? {
        val t = parseTime(target) ?: return null
        val delta = minutesOfDay(t) - nowMinutes()
        return if (delta < 0) delta + 24 * 60 else delta
    }

    /** True when "now" sits inside [open, close). Handles windows that cross midnight. */
    fun isWithin(open: String?, close: String?, nowMin: Int = nowMinutes()): Boolean {
        val o = parseTime(open) ?: return false
        val c = parseTime(close) ?: return false
        val start = minutesOfDay(o)
        val end = minutesOfDay(c)
        return if (end > start) {
            nowMin in start until end
        } else {
            nowMin >= start || nowMin < end
        }
    }

    /** "05:12" style stamp for the trust strip. */
    fun stamp(epochMs: Long?): String? {
        if (epochMs == null || epochMs <= 0) return null
        val t = Instant.ofEpochMilli(epochMs).atZone(ZONE)
        return hhmm(t)
    }

    /**
     * Always Latin digits, never the phone's numbering system.
     *
     * `"%02d:%02d".format(...)` is locale-sensitive, and on a device whose locale
     * asks for the Arabic-Indic system it renders «٠٥:١٢». That stamp sits directly
     * under hours that came from the server as text ("07:00" — "13:00"), so the
     * same line carried two digit systems, and the one number this screen exists to
     * convey stopped being scannable at a glance.
     */
    private fun hhmm(t: java.time.ZonedDateTime): String =
        String.format(Locale.US, "%02d:%02d", t.hour, t.minute)

    /**
     * The stamp the card and the widget print: an hour alone when the evidence is
     * from today, the day as well when it is not.
     *
     * The card draws "آخر تحديث 05:30" directly under today's date, so a bare hour
     * on a row the server last touched two days ago read as "updated at 05:30 this
     * morning" — the most misleading thing this screen can say, and it survived the
     * stale banner because the banner is a caveat and the hour looks like a fact.
     * Naming the day is the difference between "old" and "wrong".
     */
    fun stampWithDay(epochMs: Long?, locale: Locale): String? {
        if (epochMs == null || epochMs <= 0) return null
        val t = Instant.ofEpochMilli(epochMs).atZone(ZONE)
        val hm = hhmm(t)
        if (t.toLocalDate() == today()) return hm
        val day = t.toLocalDate().format(DateTimeFormatter.ofPattern("d MMMM", locale))
        return "$day · $hm"
    }

    /**
     * Day + month + year in the user's locale. Hand-built strings such as
     * "$day $dayOfMonth $year" come out mangled in RTL, because the bidi
     * algorithm reorders the run: the month simply disappears.
     */
    fun dateLabel(d: LocalDate, locale: Locale): String =
        d.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", locale))

    /** True when [epochMs] falls on today in Africa/Algiers, whatever the phone's zone. */
    fun isToday(epochMs: Long?): Boolean {
        if (epochMs == null || epochMs <= 0) return false
        return Instant.ofEpochMilli(epochMs).atZone(ZONE).toLocalDate() == today()
    }

    /** "نوفمبر 2026" / "novembre 2026" — spelled out, because "11 / 2026" reads badly in RTL. */
    fun monthLabel(ym: java.time.YearMonth, locale: Locale): String =
        ym.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale))

    // ------------------------------------------------------- shop presence

    /**
     * What a shop's dot says, decided from the two server facts only.
     *
     * Order matters. A live confirmation always beats the timetable: the owner
     * is standing in the shop and the schedule is what he wrote last week. The
     * timetable is then consulted and reported as SCHEDULED - never as OPEN -
     * because "should be open" and "is open" are different claims and this
     * screen is not allowed to blur them.
     */
    fun shopPresence(
        presence: String?,
        presenceUntil: String?,
        hours: List<DaySchedule>,
        nowMin: Int = nowMinutes(),
        day: Int = isoDayNumber(),
    ): ShopPresence {
        val untilMs = parseInstant(presenceUntil)
        val live = untilMs != null && untilMs > now().toEpochMilli()
        if (live) {
            when (presence) {
                "open" -> return ShopPresence.OPEN
                "closed" -> return ShopPresence.CLOSED
            }
        }
        // An expired "closed" is not information: the shop may have opened
        // since. Fall through to the declared week like any other silence.
        val today = hours.firstOrNull { it.day == day } ?: return ShopPresence.UNKNOWN
        if (today.open == null || today.close == null) return ShopPresence.CLOSED
        return if (isWithin(today.open, today.close, nowMin)) {
            ShopPresence.SCHEDULED
        } else {
            ShopPresence.CLOSED
        }
    }

    private fun parseInstant(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        return runCatching { java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
            .recoverCatching { java.time.Instant.parse(raw).toEpochMilli() }
            .getOrNull()
    }

    /** Today's declared window for a shop, or null when it declared none. */
    fun shopHoursToday(hours: List<DaySchedule>, day: Int = isoDayNumber()): DaySchedule? =
        hours.firstOrNull { it.day == day }
}
