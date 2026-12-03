package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dz.sntp.market.R
import dz.sntp.market.data.repo.MarketRepository
import dz.sntp.market.ui.components.SectionHeader
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.components.SntpDivider
import dz.sntp.market.ui.components.SntpInfoBanner
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.util.MarketTime
import java.time.LocalDate
import java.time.YearMonth

/**
 * Month grid so a trader can look back and see "this is how often I wasted a
 * trip". Data comes from state_history; empty days stay blank rather than being
 * invented.
 */
@Composable
fun HistorySection(history: Map<String, String>, fromCache: Boolean, configured: Boolean) {
    val today = MarketTime.today()
    val currentMonth = YearMonth.from(today)

    // The repository fetches HISTORY_DAYS, and the grid drew only the current month —
    // three quarters of the archive was downloaded, cached, and unreachable. On
    // the 2nd of a month the whole "history" tab was two squares over a real
    // record. The oldest month the server still answers for is the floor, and it
    // comes from the same constant the query uses: the two used to be separate
    // dates, so the oldest month was openable while its early days had never been
    // fetched and drew as "no record".
    val oldestMonth = remember { YearMonth.from(today.minusDays(MarketRepository.HISTORY_DAYS)) }
    var shownMonth by remember { mutableIntStateOf(0) }
    val month = currentMonth.minusMonths(shownMonth.toLong())
    val canGoOlder = month > oldestMonth
    val canGoNewer = shownMonth > 0
    val olderLabel = stringResource(R.string.history_prev_month)
    val newerLabel = stringResource(R.string.history_next_month)

    SntpCard {
        SectionHeader(title = stringResource(R.string.history_title))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LegendDot(SntpColors.Open, stringResource(R.string.status_open), Modifier.weight(1f))
            LegendDot(SntpColors.Closed, stringResource(R.string.status_closed), Modifier.weight(1f))
            LegendDot(SntpColors.Unknown, stringResource(R.string.status_unknown), Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        SntpDivider()
        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The glyph is chosen by layout direction, not hardcoded: in an RTL
            // layout "older" is to the right, and a fixed "‹" pointed the Arabic
            // user at the wrong month. The description carries the meaning for a
            // screen reader, because a bare chevron has none.
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            IconButton(onClick = { shownMonth++ }, enabled = canGoOlder) {
                Icon(
                    imageVector = if (rtl) Icons.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowLeft,
                    contentDescription = olderLabel,
                    tint = if (canGoOlder) SntpColors.DeepGreen else SntpColors.Divider,
                )
            }
            Text(
                text = MarketTime.monthLabel(month, displayLocale()),
                style = MaterialTheme.typography.titleLarge,
                color = SntpColors.DeepGreen,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { shownMonth-- }, enabled = canGoNewer) {
                Icon(
                    imageVector = if (rtl) Icons.Filled.KeyboardArrowLeft else Icons.Filled.KeyboardArrowRight,
                    contentDescription = newerLabel,
                    tint = if (canGoNewer) SntpColors.DeepGreen else SntpColors.Divider,
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        val firstDay = month.atDay(1)
        // Sunday-first, because that is the first working day of the week here
        // and the grid had no header at all: a month of bare numbers with no
        // column meaning. It also used to start on Monday, so every date sat
        // under the wrong weekday for anyone reading it as a calendar.
        val leading = firstDay.dayOfWeek.value % 7             // Sunday = 0
        val days = month.lengthOfMonth()
        val cells = leading + days
        val rows = (cells + 6) / 7

        // Real abbreviations, not the first two characters: «الأحد» and «الإثنين»
        // both start with «الأ», so a `take(2)` header would have printed the same
        // word six times.
        val weekdays = listOf(
            R.string.dow_sun,
            R.string.dow_mon,
            R.string.dow_tue,
            R.string.dow_wed,
            R.string.dow_thu,
            R.string.dow_fri,
            R.string.dow_sat,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            weekdays.forEach { key ->
                WeekdayHeaderLabel(text = stringResource(key))
            }
        }
        Spacer(Modifier.height(6.dp))

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(rows) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    repeat(7) { col ->
                        val index = row * 7 + col
                        val dayNum = index - leading + 1
                        Box(Modifier.weight(1f)) {
                            if (dayNum in 1..days) {
                                DayCell(
                                    date = month.atDay(dayNum),
                                    status = history[month.atDay(dayNum).toString()],
                                    isToday = month.atDay(dayNum) == today,
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        // The grid draws one month, so the message must answer for that month. It used
        // to test the whole 120-day map: with rows from last month and none this month,
        // the grid was blank and *neither* message appeared — a month of empty squares
        // with nothing saying why.
        val monthKey = month.toString()          // "2026-11"
        val monthHasRows = history.keys.any { it.startsWith(monthKey) }
        // Offline, the only thing this screen knows is what the last copy held. Saying
        // «تعذّر تحميل السجل» over a month the copy simply has no rows for claimed a
        // failed request that did not fail — the read succeeded and the archive is
        // what is thin. The caveat line is the same one drawn under a populated grid,
        // because it is the only claim that is true either way.
        when {
            !configured -> {
                // A build without a server is not offline. It used to print «لا يوجد اتصال»
                // over a working 4G connection, blaming the network for a missing URL and
                // telling the trader to wait for something that would never change.
                SntpInfoBanner(
                    text = stringResource(R.string.history_not_configured),
                    icon = Icons.Filled.Info,
                    foreground = SntpColors.Closed,
                    background = SntpColors.ClosedBg,
                )
            }

            fromCache -> {
                SntpInfoBanner(
                    text = stringResource(
                        if (history.isEmpty()) R.string.history_offline else R.string.history_cached
                    ),
                    icon = Icons.Filled.Info,
                    foreground = SntpColors.Unknown,
                    background = SntpColors.UnknownBg,
                )
            }

            !monthHasRows -> {
                Text(
                    // "No record yet" is a claim about the *market*, and it is only true for
                    // the month we are still in: the archive starts now. Any earlier month
                    // came back empty because nothing was recorded then, which is a
                    // different sentence.
                    text = stringResource(
                        if (month == currentMonth) R.string.history_empty
                        else R.string.history_month_empty
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SntpColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * One weekday heading. «ثلاث» is four letters and does not fit a seventh of
 * the width at 200 %, where it was clipped to «لا» and left the column
 * unlabelled. It is measured and shrunk only until it fits, with a floor so it
 * stays readable.
 */
@Composable
private fun RowScope.WeekdayHeaderLabel(text: String) {
    val measurer = rememberTextMeasurer()
    val base = MaterialTheme.typography.labelSmall
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.weight(1f)) {
        val widthPx = constraints.maxWidth
        val size = remember(text, widthPx, base, fontScale) {
            var candidate = base.fontSize.value
            while (candidate > 5.5f) {
                val measured = measurer.measure(
                    text = AnnotatedString(text),
                    style = base.copy(fontSize = candidate.sp),
                    maxLines = 1,
                    softWrap = false,
                )
                if (measured.size.width <= widthPx) break
                candidate -= 0.5f
            }
            candidate
        }
        Text(
            text = text,
            style = base.copy(fontSize = size.sp),
            color = SntpColors.TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SntpColors.TextSecondary,
            maxLines = 2,
        )
    }
}

@Composable
private fun DayCell(date: LocalDate, status: String?, isToday: Boolean) {
    val bg = when (status) {
        "open" -> SntpColors.OpenBg
        "closed" -> SntpColors.ClosedBg
        "unknown" -> SntpColors.UnknownBg
        else -> SntpColors.SandDim.copy(alpha = 0.45f)
    }
    val fg = when (status) {
        "open" -> SntpColors.Open
        "closed" -> SntpColors.Closed
        "unknown" -> SntpColors.Unknown
        else -> SntpColors.TextSecondary
    }
    // The grid is the only screen in the app made of nothing but bare numbers, so a
    // screen reader walked through it announcing "14", "15", "16" with no month and
    // no state — the calendar conveyed nothing at all. Each cell now carries the
    // date and what happened on it; an empty cell says it has no record, which is a
    // fact about the market and not the same as "closed".
    val stateLabel = when (status) {
        "open" -> stringResource(R.string.status_open)
        "closed" -> stringResource(R.string.status_closed)
        "unknown" -> stringResource(R.string.status_unknown)
        else -> stringResource(R.string.history_cell_no_record)
    }
    val label = stringResource(
        R.string.history_cell_label,
        MarketTime.dateLabel(date, displayLocale()),
        stateLabel,
    )

    val shape = RoundedCornerShape(10.dp)
    // A square cell at 200% text is about 41dp tall while the number needs 38dp
    // of line box plus padding, so on a narrow phone the digit was clipped by
    // the shape. Past 130% the cell keeps its width but takes a minimum height
    // instead of a fixed ratio.
    val largeText = LocalDensity.current.fontScale >= 1.3f
    val base = Modifier
        .fillMaxWidth()
        .then(
            if (largeText) Modifier.heightIn(min = 48.dp) else Modifier.aspectRatio(1f)
        )
        .clip(shape)
        .background(bg)
    val framed = if (isToday) base.border(2.dp, SntpColors.DeepGreen, shape) else base

    Box(
        modifier = framed.semantics(mergeDescendants = true) { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = date.dayOfMonth.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = if (isToday) FontWeight.Black else FontWeight.Medium,
        )
    }
}
