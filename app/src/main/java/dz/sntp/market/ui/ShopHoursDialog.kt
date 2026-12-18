package dz.sntp.market.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.DaySchedule
import dz.sntp.market.data.model.ShopPresence
import dz.sntp.market.ui.components.ShopPresenceTag
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.components.SntpDivider
import dz.sntp.market.ui.theme.SntpColors

/**
 * The owner's own controls: two presence buttons and the declared week.
 *
 * Presence is deliberately ONE tap with no follow-up prompt. The server keeps
 * the word alive until the declared close (see shop_heartbeat), so the owner
 * confirms once in the morning instead of answering a reminder every three
 * hours - the original nagging design was rejected (owner decision, 18 Dec
 * 2026). The button pair reads as a state selector, not as a form: the side
 * matching the live state is filled, the other is outlined.
 *
 * Everything here is Pro-gated on the server. On the free tier the same card
 * is shown as a lock that opens the upgrade sheet, because a shop owner who
 * cannot tell whether a feature exists cannot decide to buy it.
 */
@Composable
fun OwnerShopPanel(
    presence: ShopPresence,
    isPro: Boolean,
    isTrader: Boolean,
    busy: Boolean,
    onTogglePresence: (Boolean) -> Unit,
    onEditHours: () -> Unit,
    onUpgrade: () -> Unit,
    onTraderRequired: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    SntpCard(modifier = modifier) {
        Text(
            text = stringResource(R.string.shop_presence_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = SntpColors.TextPrimary,
        )
        Spacer(Modifier.height(6.dp))
        ShopPresenceTag(presence = presence)
        Spacer(Modifier.height(10.dp))

        if (!isPro) {
            // Pro hint: the server refuses a free write, so the buttons must
            // not pretend otherwise.
            SntpButton(
                text = stringResource(R.string.shop_presence_pro_locked),
                icon = Icons.Filled.Lock,
                onClick = onUpgrade,
                style = SntpButtonStyle.Ghost,
                modifier = Modifier.fillMaxWidth(),
            )
            return@SntpCard
        }

        if (!isTrader) {
            // Guest owner: the device owns the shop but there is no account
            // that could confirm an email, and the server checks exactly that.
            SntpButton(
                text = stringResource(R.string.shop_presence_trader_locked),
                icon = Icons.Filled.Lock,
                onClick = onTraderRequired ?: {},
                style = SntpButtonStyle.Ghost,
                modifier = Modifier.fillMaxWidth(),
            )
            return@SntpCard
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SntpButton(
                text = stringResource(R.string.shop_presence_open),
                onClick = { onTogglePresence(true) },
                enabled = !busy && presence != ShopPresence.OPEN,
                style = if (presence == ShopPresence.OPEN) {
                    SntpButtonStyle.Primary
                } else {
                    SntpButtonStyle.Secondary
                },
                modifier = Modifier.weight(1f),
            )
            SntpButton(
                text = stringResource(R.string.shop_presence_closed),
                onClick = { onTogglePresence(false) },
                enabled = !busy && presence != ShopPresence.CLOSED,
                style = SntpButtonStyle.Secondary,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(12.dp))
        SntpDivider()
        Spacer(Modifier.height(10.dp))
        SntpButton(
            text = stringResource(R.string.shop_hours_edit),
            icon = Icons.Filled.DateRange,
            onClick = onEditHours,
            style = SntpButtonStyle.Ghost,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * The week editor. One row per ISO day, sorted Monday first, because that is
 * how the market's own timetable is written and reading two different week
 * orders on two screens is how a Sunday becomes a Saturday.
 *
 * A day is either a full window or closed - the same rule the server enforces
 * (half a window is refused). Clearing both times is how a day is closed, so
 * there is no separate switch to fall out of sync with the times.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShopHoursDialog(
    initial: List<DaySchedule>,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (List<DaySchedule>) -> Unit,
) {
    // Local copy: dismissing must not leave half-edited hours behind.
    var hours by remember {
        mutableStateOf(
            (1..7).map { day ->
                initial.firstOrNull { it.day == day } ?: DaySchedule(day = day)
            }
        )
    }
    // Which slot the time picker is editing: day + "open" | "close".
    var editing by remember { mutableStateOf<Pair<Int, String>?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shop_hours_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.shop_hours_body),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
                Spacer(Modifier.height(12.dp))
                hours.forEachIndexed { index, day ->
                    DayHoursRow(
                        day = day,
                        onPickOpen = { editing = day.day to "open" },
                        onPickClose = { editing = day.day to "close" },
                        onClear = {
                            hours = hours.toMutableList().also {
                                it[index] = day.copy(open = null, close = null)
                            }
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = { onSave(hours) },
            ) {
                Text(stringResource(R.string.ok), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )

    editing?.let { (day, slot) ->
        val current = hours.firstOrNull { it.day == day }
        val raw = if (slot == "open") current?.open else current?.close
        val parsed = raw?.split(":")?.takeIf { it.size == 2 }
        val h = parsed?.getOrNull(0)?.toIntOrNull() ?: if (slot == "open") 8 else 17
        val m = parsed?.getOrNull(1)?.toIntOrNull() ?: 0
        val state = rememberTimePickerState(
            initialHour = h.coerceIn(0, 23),
            initialMinute = m.coerceIn(0, 59),
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { editing = null },
            title = {
                Text(
                    stringResource(
                        if (slot == "open") R.string.shop_hours_pick_open
                        else R.string.shop_hours_pick_close,
                    )
                )
            },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    val value = String.format(
                        java.util.Locale.US, "%02d:%02d", state.hour, state.minute,
                    )
                    hours = hours.map { d ->
                        if (d.day != day) return@map d
                        // Setting one end of a window sets both: a lone open
                        // time is refused by the server, so the UI must never
                        // produce it in the first place.
                        val isOpen = slot == "open"
                        val other = if (isOpen) d.close else d.open
                        val seeded = other ?: if (isOpen) "17:00" else "08:00"
                        if (isOpen) d.copy(open = value, close = seeded)
                        else d.copy(open = seeded, close = value)
                    }
                    editing = null
                }) {
                    Text(stringResource(R.string.ok), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun DayHoursRow(
    day: DaySchedule,
    onPickOpen: () -> Unit,
    onPickClose: () -> Unit,
    onClear: () -> Unit,
) {
    val closed = day.open == null || day.close == null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = weekdayName(day.day),
            style = MaterialTheme.typography.bodyMedium,
            color = SntpColors.TextPrimary,
            modifier = Modifier.width(76.dp),
        )
        if (closed) {
            TextButton(onClick = onPickOpen) {
                Text(
                    text = stringResource(R.string.shop_hours_closed_day),
                    style = MaterialTheme.typography.bodySmall,
                    color = SntpColors.TextSecondary,
                )
            }
        } else {
            TextButton(onClick = onPickOpen) {
                Text(day.open.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                text = "–",
                style = MaterialTheme.typography.bodyMedium,
                color = SntpColors.TextSecondary,
            )
            TextButton(onClick = onPickClose) {
                Text(day.close.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.weight(1f))
        if (!closed) {
            IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.shop_hours_closed_day),
                    tint = SntpColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun weekdayName(iso: Int): String = when (iso) {
    1 -> stringResource(R.string.day_mon)
    2 -> stringResource(R.string.day_tue)
    3 -> stringResource(R.string.day_wed)
    4 -> stringResource(R.string.day_thu)
    5 -> stringResource(R.string.day_fri)
    6 -> stringResource(R.string.day_sat)
    else -> stringResource(R.string.day_sun)
}
