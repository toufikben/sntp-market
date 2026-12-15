package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.Caveat
import dz.sntp.market.data.model.MarketState
import dz.sntp.market.data.model.MarketStatus
import dz.sntp.market.data.model.Source
import dz.sntp.market.ui.components.IconTile
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SectionHeader
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.components.SntpDivider
import dz.sntp.market.ui.components.SntpInfoBanner
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpShape
import dz.sntp.market.util.MarketTime
import kotlin.math.roundToInt

/**
 * The single panel the whole product exists for. Colour, word and time, so it
 * reads in one glance at arm's length.
 *
 * The hero is a dark green board in both themes. A pastel card tinted by status
 * was legible but flat — it made the most important answer in the app look like
 * every other block. The status is carried by a bright icon, the word, and the
 * confidence bar; the board itself stays constant, so a glance at the shape is
 * enough to find it.
 */
@Composable
fun StatusCard(ui: UiState, onProRequired: (() -> Unit)? = null) {
    val s = ui.state
    val icon: ImageVector = when (s.status) {
        MarketStatus.OPEN -> Icons.Filled.CheckCircle
        MarketStatus.CLOSED -> Icons.Filled.Lock
        MarketStatus.UNKNOWN -> Icons.Filled.Warning
    }
    // Fixed bright tints: the light palette's open/closed colours are dark and
    // vanish on the dark board. These stay readable in both themes.
    val accent = when (s.status) {
        MarketStatus.OPEN -> Color(0xFF7BE3A4)
        MarketStatus.CLOSED -> Color(0xFFFFA294)
        MarketStatus.UNKNOWN -> SntpColors.Amber
    }
    val rawConfidence = when {
        s.source == Source.ADMIN -> 1f
        else -> s.confidence.toFloat().coerceIn(0f, 1f)
    }
    // The verdict (open/closed/unconfirmed + its time) is free forever; the
    // exact confidence figure is a Pro detail. A free bar bucketed to thirds
    // still says "weak / leaning / strong" without printing the precise
    // number behind the paywall - and without pretending there is none.
    val confidence = if (ui.isPro) rawConfidence
        else (rawConfidence * 3f).roundToInt() / 3f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SntpShape.hero))
            .background(
                Brush.linearGradient(
                    listOf(
                        SntpColors.DeepGreenDark,
                        SntpColors.BrandBar,
                        SntpColors.DeepGreenDark,
                    )
                )
            )
            // A hairline keeps the board a distinct object on the near-black
            // background, where the gradient alone almost disappears.
            .border(
                1.dp,
                SntpColors.TextOnDark.copy(alpha = 0.10f),
                RoundedCornerShape(SntpShape.hero),
            ),
    ) {
        // Two hairline rings, clipped by the card. Depth without an image asset
        // and without a drop shadow that would read as dirt on cream.
        Box(
            Modifier
                .size(190.dp)
                .align(Alignment.TopEnd)
                .offset(x = 70.dp, y = (-84).dp)
                .border(1.dp, SntpColors.TextOnDark.copy(alpha = 0.08f), CircleShape),
        )
        Box(
            Modifier
                .size(130.dp)
                .align(Alignment.BottomStart)
                .offset(x = (-52).dp, y = 62.dp)
                .border(1.dp, SntpColors.TextOnDark.copy(alpha = 0.07f), CircleShape),
        )

        Column(Modifier.padding(horizontal = 22.dp, vertical = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = icon,
                    tint = accent,
                    background = accent.copy(alpha = 0.16f),
                    size = 56.dp,
                    corner = 18.dp,
                    iconSize = 28.dp,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = statusText(s),
                        style = MaterialTheme.typography.displaySmall,
                        color = SntpColors.TextOnDark,
                        fontWeight = FontWeight.Black,
                        maxLines = 2,
                    )
                    primaryTimeLine(s)?.let {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = it,
                            style = MaterialTheme.typography.titleMedium,
                            color = SntpColors.TextOnDark.copy(alpha = 0.82f),
                        )
                    }
                    if (ui.isPro) {
                        countdownLine(s)?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = it,
                                style = MaterialTheme.typography.labelLarge,
                                color = SntpColors.Amber,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    } else if (liveCountdownTarget(s) != null && liveCountdownMinutes(s) > 0) {
                        // The live countdown is Pro; the static confirmed time
                        // above it stays free. A lock affordance, not a tease:
                        // it appears only where a countdown would actually run.
                        Spacer(Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .then(
                                    if (onProRequired != null) {
                                        Modifier.clickable(role = Role.Button) { onProRequired() }
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                tint = SntpColors.Amber,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.pro_countdown_locked),
                                style = MaterialTheme.typography.labelLarge,
                                color = SntpColors.Amber,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.confidence_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextOnDark.copy(alpha = 0.7f),
                    modifier = Modifier.weight(1f),
                )
                if (ui.isPro) {
                    Text(
                        text = confidenceText(s),
                        style = MaterialTheme.typography.labelLarge,
                        color = SntpColors.Amber,
                        fontWeight = FontWeight.Black,
                    )
                } else {
                    // Exact percentage is the Pro detail; the bucketed bar
                    // below still carries the coarse reading for free.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .then(
                                if (onProRequired != null) {
                                    Modifier.clickable(role = Role.Button) { onProRequired() }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = SntpColors.Amber,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Pro",
                            style = MaterialTheme.typography.labelLarge,
                            color = SntpColors.Amber,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            // Drawn by hand rather than with LinearProgressIndicator: a rounded
            // stroke cap paints a dot even at 0 %, so an unconfirmed market with
            // no votes showed a stray amber dot on an otherwise empty bar — a
            // reading of "some confidence" from a bar that means none.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(SntpColors.TextOnDark.copy(alpha = 0.14f)),
            ) {
                if (confidence > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(confidence)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(SntpColors.Amber),
                    )
                }
            }
        }
    }
}

@Composable
private fun statusText(s: MarketState): String = when (s.status) {
    MarketStatus.OPEN -> stringResource(R.string.status_open)
    MarketStatus.CLOSED -> stringResource(R.string.status_closed)
    MarketStatus.UNKNOWN -> if (s.hasNoDataToday) {
        stringResource(R.string.status_no_data)
    } else {
        stringResource(R.string.status_unknown)
    }
}

/**
 * "Closes in 2 h 15 min" under the confirmed closing time, ticking once a minute.
 * Only for a confirmed OPEN/CLOSED: an unconfirmed row has no countdown to give,
 * and inventing one from the usual timetable would dress a guess as a deadline.
 * A target already past today yields nothing rather than wrapping to tomorrow -
 * a stale "open" must not promise hours that are not there.
 */
/** The confirmed time a live countdown would tick toward, or null. Pure: no clock. */
private fun liveCountdownTarget(s: MarketState): String? = when (s.status) {
    MarketStatus.OPEN -> s.closesAtLocal
    MarketStatus.CLOSED -> s.opensAtLocal
    MarketStatus.UNKNOWN -> null
}

/** Minutes from now (Africa/Algiers) to the countdown target; <= 0 when it is not live. */
private fun liveCountdownMinutes(s: MarketState): Int {
    val target = liveCountdownTarget(s) ?: return Int.MIN_VALUE
    val t = MarketTime.parseTime(target) ?: return Int.MIN_VALUE
    return MarketTime.minutesOfDay(t) - MarketTime.nowMinutes()
}

@Composable
private fun countdownLine(s: MarketState): String? {
    val target = liveCountdownTarget(s) ?: return null
    // Keyed on target ONLY: including updatedAtEpochMs minted a fresh state
    // on every refresh while LaunchedEffect(target) kept writing the captured
    // old one — the countdown froze after the first same-target refresh.
    val tick = remember(target) { mutableLongStateOf(0L) }
    LaunchedEffect(target) {
        while (true) {
            tick.longValue = System.currentTimeMillis()
            kotlinx.coroutines.delay(30_000L)
        }
    }
    // Read on every composition so the 30-second tick above recomposes this
    // line; the value itself comes from the clock below.
    @Suppress("UNUSED_EXPRESSION") tick.longValue
    val t = MarketTime.parseTime(target) ?: return null
    val delta = MarketTime.minutesOfDay(t) - MarketTime.nowMinutes()
    if (delta <= 0) return null
    val h = delta / 60
    val m = delta % 60
    val duration = when {
        h > 0 && m > 0 -> stringResource(R.string.duration_hours_minutes, h, m)
        h > 0 -> stringResource(R.string.duration_hours, h)
        else -> stringResource(R.string.duration_minutes, m)
    }
    return if (s.status == MarketStatus.OPEN) {
        stringResource(R.string.closes_in, duration)
    } else {
        stringResource(R.string.opens_in, duration)
    }
}

@Composable
private fun primaryTimeLine(s: MarketState): String? = when (s.status) {
    MarketStatus.OPEN -> s.closesAtLocal?.let { stringResource(R.string.closes_at, it) }
    MarketStatus.CLOSED -> s.opensAtLocal?.let { stringResource(R.string.opens_at, it) }
    // Nothing is confirmed, so the honest line is the usual window, labelled as usual.
    // The pair is an LTR run inside an Arabic sentence: without the isolate the dash
    // and the two times land in the wrong order, on the one line the product is read for.
    MarketStatus.UNKNOWN -> {
        val open = s.opensAtLocal
        val close = s.closesAtLocal
        if (open != null && close != null) {
            // One LTR run around the whole range, not one per time: with two
            // isolates the range broke across lines as «— 07:00» / «12:00»,
            // putting the dash on the wrong side of the pair. The spaces inside
            // are non-breaking, so the pair wraps as a unit or not at all.
            stringResource(R.string.usual_hours, "\u2066$open\u00A0—\u00A0$close\u2069")
        } else if (open != null) {
            // «المعتاد», not the bare «يفتح 07:00» used for a confirmed open: this
            // hour is the usual timetable, which is the whole reason the state is
            // unconfirmed. The two-value branch was labelled and this one was not.
            stringResource(R.string.usual_opens_at, "\u2066$open\u2069")
        } else {
            null
        }
    }
}

/**
 * The supporting facts under the hero: the day, why, who reported, where the row
 * came from and when it was last written. Confidence lives in the hero bar, so
 * it is not repeated here.
 */
@Composable
fun DetailRows(ui: UiState) {
    val s = ui.state

    SntpCard {
        SectionHeader(
            title = stringResource(R.string.section_details),
            subtitle = todayLabel(),
        )
        Spacer(Modifier.height(12.dp))
        SntpDivider()

        // The reason, if a trader gave one. A seed row carries the *timetable's* remark
        // ("إغلاق شبه كامل"), and printing it under «السبب» — "the reason" — claimed
        // someone had reported why, on a row where nobody reported anything. Same
        // words, a different claim, and this screen exists to keep those apart.
        reasonText(s)?.let {
            DetailRow(
                icon = Icons.Filled.Info,
                label = stringResource(
                    if (s.source == Source.SEED) R.string.usual_note_label else R.string.reason_label
                ),
                value = it,
            )
        }

        if (s.reportersCount > 0 && !ui.isPro) {
            // The exact voter count is part of the Pro trust detail, with the
            // exact percentage in the hero. The source line below stays free:
            // knowing *who* answered is the honest minimum, counting them is
            // the detail. Nothing here changes the verdict itself.
            DetailRow(
                icon = Icons.Filled.Lock,
                label = "",
                value = stringResource(R.string.pro_trust_locked),
                dim = true,
            )
        } else if (s.reportersCount > 0) {
            // «أكّدوا» only when the row actually carries a verdict. `reporters_count`
            // is every counted voter — dissenters included — and it is printed whenever
            // it is above zero, so an «غير مؤكد» row (below the 60% threshold, or fewer
            // than three devices) read «3 تاجراً أكّدوا» two lines under the word
            // "unconfirmed": the app confirming itself out of its own doubt. The number
            // is the same fact; the verb has to follow the verdict.
            val confirmed = s.status != MarketStatus.UNKNOWN
            DetailRow(
                icon = Icons.Filled.Person,
                label = "",
                value = stringResource(
                    if (confirmed) R.string.confirmers_count else R.string.reporters_count,
                    s.reportersCount,
                ),
            )
        }

        DetailRow(
            icon = Icons.Filled.CheckCircle,
            label = "",
            value = sourceText(s),
            dim = true,
        )

        MarketTime.stampWithDay(s.updatedAtEpochMs, displayLocale())?.let {
            DetailRow(
                icon = Icons.Filled.DateRange,
                label = "",
                value = stringResource(R.string.updated_at, it),
                dim = true,
            )
        }

        // Any answer that was not verified against the server in this launch carries the
        // caveat. It used to cover only STALE and OFFLINE, and CACHED — a row read from
        // disk that the server could not be asked about — drew nothing at all.
        //
        // Which caveat is decided by [MarketState.caveat], not here: the widget and the
        // notification answer the same question, and three copies of the rule is how
        // they came to disagree. A seed row is the case that was wrong — it is the
        // usual timetable, not a report that has aged, so «آخر معلومة معروفة — غير
        // مؤكدة الآن» claimed a confirmation had existed and lapsed, printed directly
        // under «لا بيانات اليوم»: two lines that cannot both be true.
        val caveat = when {
            // A build with no server behind it is not "offline". Offline is a temporary
            // condition the user can wait out by moving to signal; this one never
            // clears, and the difference decides whether he keeps checking the screen
            // for an answer that is not coming. The vote buttons are equally dead —
            // every tap is refused — so the banner says the votes are not counted
            // rather than letting him report the market into a queue that never drains.
            !ui.configured -> R.string.not_configured
            s.caveat == Caveat.OFFLINE -> R.string.offline_warning
            s.caveat == Caveat.STALE -> R.string.stale_warning
            else -> 0
        }
        if (caveat != 0) {
            Spacer(Modifier.height(12.dp))
            SntpInfoBanner(
                text = stringResource(caveat),
                icon = Icons.Filled.Warning,
                foreground = if (!ui.configured) SntpColors.Closed else SntpColors.Unknown,
                background = if (!ui.configured) SntpColors.ClosedBg else SntpColors.UnknownBg,
            )
        }

        // Traders forward the day's verdict to each other on WhatsApp more than
        // they open an app twice. The share text carries the same source-qualified
        // sentence the card shows - never a bare "open".
        val shareContext = LocalContext.current
        val statusLine = statusText(s)
        val timeLine = primaryTimeLine(s).orEmpty()
        Spacer(Modifier.height(14.dp))
        SntpButton(
            text = stringResource(R.string.share_today),
            icon = Icons.Filled.Share,
            style = SntpButtonStyle.Secondary,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val text = shareContext.getString(R.string.share_today_text, statusLine, timeLine)
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, text)
                }
                runCatching {
                    shareContext.startActivity(
                        android.content.Intent.createChooser(send, null)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        )
    }
}

@Composable
private fun DetailRow(
    icon: ImageVector,
    label: String,
    value: String,
    dim: Boolean = false,
) {
    // At 200% text the fixed 104dp label column leaves the value a sliver and
    // wraps every fact into four lines. Stacking the label above its value keeps
    // both readable and loses nothing: the icon still anchors the row.
    val largeText = LocalDensity.current.fontScale >= 1.3f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = SntpColors.TextSecondary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        if (largeText) {
            Column(Modifier.weight(1f)) {
                if (label.isNotBlank()) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.TextSecondary,
                    )
                }
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (dim) SntpColors.TextSecondary else SntpColors.TextPrimary,
                )
            }
        } else {
            if (label.isNotBlank()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SntpColors.TextSecondary,
                    modifier = Modifier.width(104.dp),
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = if (dim) SntpColors.TextSecondary else SntpColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun reasonText(s: MarketState): String? = when (displayLocale().language) {
    "fr" -> s.reasonFr?.takeIf { it.isNotBlank() } ?: s.reasonAr?.takeIf { it.isNotBlank() }
    else -> s.reasonAr?.takeIf { it.isNotBlank() } ?: s.reasonFr?.takeIf { it.isNotBlank() }
}

@Composable
private fun confidenceText(s: MarketState): String = when {
    s.source == Source.ADMIN -> "100%"
    // No votes is zero confidence, and it has a number like every other state.
    // A lone dash read as a broken field: it was the only value in the hero with
    // no unit, no number and no meaning, and at the start of an RTL row it sat
    // against the left edge like a stray mark.
    s.confidence <= 0.0 -> "\u20660%\u2069"
    // A bare "85%" flips to "%85" next to Arabic text; the isolate keeps the
    // number and its sign in reading order.
    else -> "\u2066${(s.confidence * 100).toInt()}%\u2069"
}

@Composable
private fun sourceText(s: MarketState): String = when (s.source) {
    Source.ADMIN -> stringResource(R.string.trust_admin)
    Source.TRADERS -> stringResource(R.string.trust_traders)
    Source.SEED -> stringResource(R.string.trust_seed)
}

@Composable
private fun todayLabel(): String {
    val d = MarketTime.today()
    return MarketTime.dateLabel(d, displayLocale())
}

/**
 * The locale the visible strings are actually in, not the phone's locale.
 *
 * This app ships two string sets: `values/` (Arabic, the default) and
 * `values-fr/`. A phone set to English therefore shows Arabic while its locale
 * is "en" — and formatting the date with "en" printed an English date inside an
 * Arabic screen. Anything that is not French resolves to Arabic, which is
 * exactly how the resources resolve.
 */
@Composable
internal fun displayLocale(): java.util.Locale {
    val device = androidx.core.os.ConfigurationCompat.getLocales(LocalConfiguration.current)[0]
    return if (device?.language == "fr") java.util.Locale.FRENCH else ARABIC
}

internal val ARABIC: java.util.Locale = java.util.Locale.forLanguageTag("ar-DZ")
