package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.DaySchedule
import dz.sntp.market.data.model.ForecastSummary
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.util.MarketTime

/**
 * Two large targets, no dialogs, no login. A trader standing in a crowd taps one
 * of these and walks on.
 */
@Composable
fun VoteSection(
    voting: Boolean,
    pending: Int,
    onVote: (String) -> Unit,
) {
    Text(
        text = stringResource(R.string.vote_question),
        style = MaterialTheme.typography.titleLarge,
        color = SntpColors.TextPrimary,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(4.dp))
    Text(
        text = stringResource(R.string.vote_question_hint),
        style = MaterialTheme.typography.labelSmall,
        color = SntpColors.TextSecondary,
    )
    Spacer(Modifier.height(14.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        VoteButton(
            text = stringResource(R.string.vote_open),
            background = SntpColors.Open,
            enabled = !voting,
            modifier = Modifier.weight(1f),
            onClick = { onVote("open") },
        )
        VoteButton(
            text = stringResource(R.string.vote_closed),
            background = SntpColors.Closed,
            enabled = !voting,
            modifier = Modifier.weight(1f),
            onClick = { onVote("closed") },
        )
    }

    if (pending > 0) {
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(SntpColors.UnknownBg)
                .padding(10.dp),
        ) {
            Text(
                text = stringResource(R.string.vote_queued_count, pending),
                style = MaterialTheme.typography.labelSmall,
                color = SntpColors.Unknown,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun VoteButton(
    text: String,
    background: androidx.compose.ui.graphics.Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(76.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (enabled) background else background.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center,
    ) {
        TextButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().height(76.dp),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = SntpColors.OnAccent,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
    }
}

/** The usual week, clearly labelled as usual and not as today. */
@Composable
fun WeekSection(
    week: List<DaySchedule>,
    forecasts: Map<String, ForecastSummary> = emptyMap(),
    onForecast: (String) -> Unit = {},
) {
    Text(
        text = stringResource(R.string.week_title),
        style = MaterialTheme.typography.titleLarge,
        color = SntpColors.TextPrimary,
        fontWeight = FontWeight.Bold,
    )
    Text(
        text = stringResource(R.string.week_note),
        style = MaterialTheme.typography.labelSmall,
        color = SntpColors.TextSecondary,
    )
    if (dz.sntp.market.util.HijriCalendar.isRamadan(today)) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.ramadan_advisory),
            style = MaterialTheme.typography.labelSmall,
            color = SntpColors.DeepGreen,
        )
    }
    Spacer(Modifier.height(12.dp))

    val today = MarketTime.today()
    val todayIso = MarketTime.isoDayNumber()
    week.forEach { day ->
        val isToday = day.day == todayIso
        val rowBg = if (isToday) SntpColors.SandDim else androidx.compose.ui.graphics.Color.Transparent
        // The seed records that Monday and Friday are "usually closed, some shops
        // open in the morning", and the note was being thrown away: the row printed
        // a flat "مغلق" over the one qualification that makes it true. The note is
        // part of the schedule, so it is printed under the day it belongs to.
        val note = when (displayLocale().language) {
            "fr" -> day.noteFr?.takeIf { it.isNotBlank() } ?: day.noteAr?.takeIf { it.isNotBlank() }
            else -> day.noteAr?.takeIf { it.isNotBlank() } ?: day.noteFr?.takeIf { it.isNotBlank() }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(rowBg)
                .padding(horizontal = 10.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = dayName(day.day),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    color = SntpColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                val hours = when {
                    // No hours plus a note is not "closed" — the note may say the day
                    // is partly open, which a flat "مغلق" would deny.
                    day.open == null && note != null -> stringResource(R.string.unknown_day)
                    day.open == null -> stringResource(R.string.closed_day)
                    day.close != null -> {
                        // The time pair is a single LTR run inside an Arabic row; without
                        // the isolate the dash lands between the wrong numbers.
                        "\u2066${day.open} — ${day.close}\u2069"
                    }
                    else -> stringResource(R.string.unknown_day)
                }
                Text(
                    text = hours,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (day.open == null && note == null) SntpColors.Closed else SntpColors.TextPrimary,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                )
            }
            if (note != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
            val date = forecastDateFor(day.day, today)
            val summary = forecasts[date.toString()]
            if (summary != null && summary.status != null) {
                Spacer(Modifier.height(4.dp))
                val percent = if (summary.percent > 0) " \u00b7 ${summary.percent}%" else ""
                val hours = if (summary.opensAt != null || summary.closesAt != null) {
                    " \u00b7 " + listOfNotNull(summary.opensAt, summary.closesAt).joinToString("\u2013")
                } else {
                    ""
                }
                Text(
                    text = stringResource(
                        if (summary.status == "open") R.string.forecast_open else R.string.forecast_closed,
                        summary.voters,
                    ) + percent + hours,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (summary.fromAdmin) SntpColors.DeepGreen else SntpColors.TextPrimary,
                )
                Text(
                    text = stringResource(
                        if (summary.fromAdmin) R.string.forecast_admin_label else R.string.forecast_label,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
            if (date.isAfter(today) || date == today) {
                TextButton(onClick = { onForecast(date.toString()) }) {
                    Text(
                        stringResource(
                            if (summary?.status != null) R.string.forecast_edit else R.string.forecast_add,
                        ),
                        color = SntpColors.DeepGreen,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun dayName(iso: Int): String = when (iso) {
    1 -> stringResource(R.string.day_mon)
    2 -> stringResource(R.string.day_tue)
    3 -> stringResource(R.string.day_wed)
    4 -> stringResource(R.string.day_thu)
    5 -> stringResource(R.string.day_fri)
    6 -> stringResource(R.string.day_sat)
    else -> stringResource(R.string.day_sun)
}
