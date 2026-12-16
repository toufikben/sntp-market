package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.DaySchedule
import dz.sntp.market.data.model.ForecastSummary
import dz.sntp.market.ui.components.IconTile
import dz.sntp.market.ui.components.SectionHeader
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.components.SntpInfoBanner
import dz.sntp.market.ui.components.SntpMiniAction
import dz.sntp.market.ui.components.StatusPill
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
    /** The trader's current vote today ("open"/"closed"); null = not voted yet. */
    myVoteStatus: String? = null,
    /** Edit deadline label (market close), shown with the current vote. */
    myVoteCutoff: String? = null,
    /**
     * Guests browse read-only: instead of vote buttons that only ever end in
     * a server refusal after the location dance, they get one honest prompt
     * into the trader registration in Settings.
     */
    isTrader: Boolean = true,
    onRegisterTrader: () -> Unit = {},
) {
    SntpCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(
                icon = Icons.Filled.LocationOn,
                tint = SntpColors.DeepGreen,
                background = SntpColors.DeepGreen.copy(alpha = 0.10f),
                size = 42.dp,
                corner = 13.dp,
                iconSize = 21.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.vote_question),
                    style = MaterialTheme.typography.titleLarge,
                    color = SntpColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.vote_question_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        if (!isTrader) {
            SntpButton(
                text = stringResource(R.string.trader_register),
                icon = Icons.Filled.Person,
                onClick = onRegisterTrader,
                style = SntpButtonStyle.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.trader_hint),
                style = MaterialTheme.typography.labelSmall,
                color = SntpColors.TextSecondary,
            )
        }

        if (isTrader) Row(
            modifier = Modifier
                .fillMaxWidth()
                // Both targets take the height of the taller label: at 200% text
                // the French «Je suis au marché — ouvert» needs three lines, and
                // a fixed two-line cap cut the one word that carries the vote.
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            VoteButton(
                text = stringResource(R.string.vote_open),
                icon = Icons.Filled.CheckCircle,
                background = SntpColors.Open,
                enabled = !voting,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                onClick = { onVote("open") },
            )
            VoteButton(
                text = stringResource(R.string.vote_closed),
                icon = Icons.Filled.Close,
                background = SntpColors.Closed,
                enabled = !voting,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                onClick = { onVote("closed") },
            )
        }

        if (voting) {
            Spacer(Modifier.height(12.dp))
            // Dimming both buttons said "something happened"; it did not say the
            // vote was on its way. A trader on a weak network needs to know the tap
            // registered, or he taps again and the second one is refused.
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    color = SntpColors.DeepGreen,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.vote_sending),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
        }

        if (myVoteStatus != null) {
            Spacer(Modifier.height(12.dp))
            SntpInfoBanner(
                text = stringResource(
                    R.string.my_vote_today,
                    stringResource(
                        if (myVoteStatus == "open") R.string.my_vote_open else R.string.my_vote_closed,
                    ),
                    myVoteCutoff ?: "15:00",
                ),
                icon = Icons.Filled.CheckCircle,
                foreground = SntpColors.Open,
                background = SntpColors.OpenBg,
            )
        }

        if (pending > 0) {
            Spacer(Modifier.height(12.dp))
            SntpInfoBanner(
                text = stringResource(R.string.vote_queued_count, pending),
                icon = Icons.Filled.Info,
                foreground = SntpColors.Unknown,
                background = SntpColors.UnknownBg,
            )
        }
    }
}

@Composable
private fun VoteButton(
    text: String,
    icon: ImageVector,
    background: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 78.dp),
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = background,
            contentColor = SntpColors.OnAccent,
            disabledContainerColor = background.copy(alpha = 0.4f),
            disabledContentColor = SntpColors.OnAccent.copy(alpha = 0.7f),
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(4.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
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
    /**
     * Exact voter counts and agreement % are the Pro trust detail here too,
     * exactly as on today's hero: the forecast's existence and label stay
     * free, its numbers surface only for subscribers.
     */
    isPro: Boolean = false,
    /** Guests get a lock into Settings instead of a forecast form the
     * server always refuses (confirmed-trader role required). */
    isTrader: Boolean = true,
    onTraderRequired: () -> Unit = {},
) {
    SectionHeader(
        title = stringResource(R.string.week_title),
        subtitle = stringResource(R.string.week_note),
    )
    val today = MarketTime.today()
    if (dz.sntp.market.util.HijriCalendar.isRamadan(today)) {
        Spacer(Modifier.height(10.dp))
        SntpInfoBanner(
            text = stringResource(R.string.ramadan_advisory),
            icon = Icons.Filled.Info,
            foreground = SntpColors.Unknown,
            background = SntpColors.UnknownBg,
        )
    }
    Spacer(Modifier.height(14.dp))

    val todayIso = MarketTime.isoDayNumber()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        week.forEach { day ->
            val isToday = day.day == todayIso
            // The seed records that Monday and Friday are "usually closed, some shops
            // open in the morning", and the note was being thrown away: the row printed
            // a flat "مغلق" over the one qualification that makes it true. The note is
            // part of the schedule, so it is printed under the day it belongs to.
            val note = when (displayLocale().language) {
                "fr" -> day.noteFr?.takeIf { it.isNotBlank() } ?: day.noteAr?.takeIf { it.isNotBlank() }
                else -> day.noteAr?.takeIf { it.isNotBlank() } ?: day.noteFr?.takeIf { it.isNotBlank() }
            }
            SntpCard(
                containerColor = if (isToday) {
                    SntpColors.DeepGreen.copy(alpha = 0.05f)
                } else {
                    MaterialTheme.colorScheme.surface
                },
                borderColor = if (isToday) {
                    SntpColors.DeepGreen.copy(alpha = 0.45f)
                } else {
                    SntpColors.Divider
                },
                contentPadding = 16.dp,
            ) {
                val largeText = LocalDensity.current.fontScale >= 1.3f
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = dayName(day.day),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = SntpColors.TextPrimary,
                            )
                            if (isToday) {
                                Spacer(Modifier.width(8.dp))
                                StatusPill(
                                    text = stringResource(R.string.today),
                                    foreground = SntpColors.OnAccent,
                                    background = SntpColors.DeepGreen,
                                )
                            }
                        }
                        if (note != null) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelSmall,
                                color = SntpColors.TextSecondary,
                            )
                        }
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
                        // At 200% the hours are as wide as the day name and the
                        // two collided inside one row; below the name they both
                        // keep their size and the card just grows.
                        if (largeText) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = hours,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (day.open == null && note == null) {
                                    SntpColors.Closed
                                } else {
                                    SntpColors.TextPrimary
                                },
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    if (!largeText) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = when {
                                day.open == null && note != null -> stringResource(R.string.unknown_day)
                                day.open == null -> stringResource(R.string.closed_day)
                                day.close != null -> "\u2066${day.open} — ${day.close}\u2069"
                                else -> stringResource(R.string.unknown_day)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (day.open == null && note == null) SntpColors.Closed else SntpColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.End,
                        )
                    }
                }

                val date = forecastDateFor(day.day, today)
                val summary = forecasts[date.toString()]
                if (summary != null && summary.status != null) {
                    Spacer(Modifier.height(10.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                SntpColors.SandDim,
                                RoundedCornerShape(14.dp),
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        if (!isPro) {
                            // Free tier: the forecast exists and is traders'
                            // (label below), but its voters/%/hours are the
                            // same trust details the hero locks on Today.
                            Text(
                                text = stringResource(R.string.pro_trust_locked),
                                style = MaterialTheme.typography.bodySmall,
                                color = SntpColors.TextSecondary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(
                                    if (summary.fromAdmin) R.string.forecast_admin_label
                                    else R.string.forecast_label,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = SntpColors.TextSecondary,
                            )
                        } else Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Person,
                                contentDescription = null,
                                tint = if (summary.fromAdmin) SntpColors.DeepGreen else SntpColors.TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (summary.status == "open") R.string.forecast_open else R.string.forecast_closed,
                                    summary.voters,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = SntpColors.TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            if (summary.percent > 0) {
                                Text(
                                    text = "\u2066${summary.percent}%\u2069",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SntpColors.DeepGreen,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        if (isPro && (summary.opensAt != null || summary.closesAt != null)) {
                            val hours = listOfNotNull(summary.opensAt, summary.closesAt)
                                .joinToString("\u2013")
                            Text(
                                text = "\u2066$hours\u2069",
                                style = MaterialTheme.typography.labelSmall,
                                color = SntpColors.TextPrimary,
                            )
                        }
                        if (isPro) {
                            Text(
                                text = stringResource(
                                    if (summary.fromAdmin) R.string.forecast_admin_label else R.string.forecast_label,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = SntpColors.TextSecondary,
                            )
                        }
                    }
                }

                if (!date.isBefore(today)) {
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if (isTrader) {
                            SntpMiniAction(
                                text = stringResource(
                                    if (summary?.status != null) R.string.forecast_edit else R.string.forecast_add,
                                ),
                                icon = if (summary?.status != null) Icons.Filled.Edit else Icons.Filled.Add,
                                onClick = { onForecast(date.toString()) },
                            )
                        } else {
                            SntpMiniAction(
                                text = stringResource(
                                    if (summary?.status != null) R.string.forecast_edit else R.string.forecast_add,
                                ),
                                icon = Icons.Filled.Lock,
                                tint = SntpColors.AmberDark,
                                onClick = onTraderRequired,
                            )
                        }
                    }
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
