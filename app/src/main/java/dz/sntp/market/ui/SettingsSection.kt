package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.Tier
import dz.sntp.market.ui.components.IconTile
import dz.sntp.market.ui.components.SegmentedChoice
import dz.sntp.market.ui.components.SntpCard
import dz.sntp.market.ui.components.SntpDivider
import dz.sntp.market.ui.components.SntpButton
import dz.sntp.market.ui.components.SntpButtonStyle
import dz.sntp.market.ui.components.SntpMiniAction
import dz.sntp.market.ui.components.StatusPill
import dz.sntp.market.ui.theme.SntpColors

@Composable
fun SettingsSection(
    notifyEnabled: Boolean,
    notifyHour: Int,
    themeMode: Int,
    notifyMinute: Int = 0,
    reputation: Int,
    versionName: String,
    tier: Tier,
    onNotifyToggle: (Boolean) -> Unit,
    /** New minute-of-day anchor for the morning notification (hour 0-23, minute 0-59). */
    onNotifyTime: (Int, Int) -> Unit = { _, _ -> },
    onThemeMode: (Int) -> Unit,
    onOpenBattery: () -> Unit,
    onPrivacy: () -> Unit,
    onUpgrade: () -> Unit,
    onFeedback: () -> Unit,
    onDeleteAccount: () -> Unit,
    onClose: () -> Unit,
    /** Trader email account. Null callback hides the whole block (tests, previews). */
    traderEmail: String? = null,
    traderConfirmed: Boolean = false,
    traderPendingEmail: String? = null,
    traderBusy: Boolean = false,
    traderResult: String? = null,
    /**
     * Whether the account card exists at all. Sign-in happens on
     * [TraderAuthScreen]; this card only says who you are and offers the door.
     */
    showTraderAccount: Boolean = false,
    onLogoutTrader: () -> Unit = {},
    onResendConfirmation: () -> Unit = {},
    /** Opens [TraderAuthScreen] from inside Settings. */
    onOpenAccount: () -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.back),
                tint = SntpColors.DeepGreen,
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineMedium,
            color = SntpColors.TextPrimary,
            fontWeight = FontWeight.Black,
        )
    }
    Spacer(Modifier.height(14.dp))

    SettingsGroup(title = stringResource(R.string.settings_group_alerts)) {
        // The hour is editable, not decoration. It used to be printed as text only,
        // so «05:00» was a value the app chose and the user could not change — the
        // one setting a trader actually cares about (his alarm) was read-only.
        var pickTime by remember { mutableStateOf(false) }
        SettingRow(
            icon = Icons.Filled.Notifications,
            title = stringResource(R.string.settings_notify),
            subtitle = stringResource(R.string.settings_notify_desc) + " · " +
                // Latin digits, like every other hour on screen: `format` follows the
                // device locale and printed «٠٥:٠٠» on an Arabic phone, next to hours
                // that came from the server as Latin text.
                isolate(String.format(java.util.Locale.US, "%02d:%02d", notifyHour, notifyMinute)),
            onClick = { pickTime = true },
            trailing = {
                Switch(
                    checked = notifyEnabled,
                    onCheckedChange = onNotifyToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = SntpColors.TextOnDark,
                        checkedTrackColor = SntpColors.DeepGreen,
                        uncheckedTrackColor = SntpColors.Divider,
                    ),
                )
            },
        )
        if (pickTime) {
            NotifyTimeDialog(
                hour = notifyHour,
                minute = notifyMinute,
                onDismiss = { pickTime = false },
                onConfirm = { h, m ->
                    pickTime = false
                    onNotifyTime(h, m)
                },
            )
        }
    }

    SettingsGroup(title = stringResource(R.string.settings_theme)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                text = stringResource(R.string.settings_theme_desc),
                style = MaterialTheme.typography.labelSmall,
                color = SntpColors.TextSecondary,
            )
            Spacer(Modifier.height(12.dp))
            SegmentedChoice(
                options = listOf(
                    stringResource(R.string.theme_system),
                    stringResource(R.string.theme_light),
                    stringResource(R.string.theme_dark),
                ),
                selectedIndex = themeMode.coerceIn(0, 2),
                onSelect = onThemeMode,
            )
        }
    }

    SettingsGroup(title = stringResource(R.string.settings_group_device)) {
        SettingRow(
            icon = Icons.Filled.Warning,
            title = stringResource(R.string.settings_oem),
            subtitle = stringResource(R.string.settings_oem_desc),
        )
        SntpDivider(Modifier.padding(horizontal = 16.dp))
        SettingRow(
            icon = Icons.Filled.Info,
            title = stringResource(R.string.settings_battery),
            subtitle = stringResource(R.string.settings_battery_desc),
            trailing = {
                SntpMiniAction(
                    text = stringResource(R.string.settings_open),
                    onClick = onOpenBattery,
                )
            },
        )
    }

    SettingsGroup(
        title = stringResource(R.string.settings_group_account),
    ) {
        // Identity first: who you are signed in as decides what the rows below
        // (reputation, plan) actually belong to.
        if (showTraderAccount) {
            TraderAccountBlock(
                email = traderEmail,
                confirmed = traderConfirmed,
                pendingEmail = traderPendingEmail,
                busy = traderBusy,
                result = traderResult,
                onLogout = onLogoutTrader,
                onResend = onResendConfirmation,
                onOpenAccount = onOpenAccount,
            )
            SntpDivider(Modifier.padding(horizontal = 16.dp))
        }
        ReputationRow(reputation)
        SntpDivider(Modifier.padding(horizontal = 16.dp))
        PlanRow(tier = tier, onUpgrade = onUpgrade)
    }

    StoreLinkCard()
    Spacer(Modifier.height(16.dp))

    SettingsGroup(title = stringResource(R.string.settings_group_support)) {
        SettingRow(
            icon = Icons.Filled.Info,
            title = stringResource(R.string.settings_privacy),
            subtitle = stringResource(R.string.settings_privacy_desc),
            trailing = {
                SntpMiniAction(
                    text = stringResource(R.string.settings_open),
                    onClick = onPrivacy,
                )
            },
        )
        SntpDivider(Modifier.padding(horizontal = 16.dp))
        SettingRow(
            icon = Icons.Filled.Info,
            title = stringResource(R.string.feedback_title),
            onClick = onFeedback,
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = SntpColors.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            },
        )
        SntpDivider(Modifier.padding(horizontal = 16.dp))
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                text = stringResource(R.string.settings_about),
                style = MaterialTheme.typography.bodyLarge,
                color = SntpColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.settings_disclaimer),
                style = MaterialTheme.typography.labelSmall,
                color = SntpColors.TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_version, isolate(versionName)),
                style = MaterialTheme.typography.labelSmall,
                color = SntpColors.TextSecondary,
            )
        }
    }

    SntpCard(contentPadding = 0.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onDeleteAccount)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(
                icon = Icons.Filled.Delete,
                tint = SntpColors.Closed,
                background = SntpColors.ClosedBg,
                size = 40.dp,
                corner = 12.dp,
                iconSize = 20.dp,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.settings_delete_account),
                style = MaterialTheme.typography.bodyLarge,
                color = SntpColors.Closed,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
    }

    Spacer(Modifier.height(28.dp))
}

/**
 * Wraps a Latin run (a version number, a score) in Unicode isolates so the bidi
 * algorithm keeps it in reading order inside an Arabic sentence. Without this
 * "0.1.0-debug" renders as "debug-0.1.0" and "100 / 180" as "180 / 100".
 */
private fun isolate(value: String): String = "\u2066$value\u2069"

@Composable
private fun SettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = SntpColors.TextSecondary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
    )
    SntpCard(contentPadding = 0.dp, modifier = modifier) {
        Column(Modifier.padding(vertical = 4.dp), content = content)
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val base = Modifier.fillMaxWidth()
    val rowModifier = if (onClick != null) base.clickable(onClick = onClick) else base
    Row(
        modifier = rowModifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(
            icon = icon,
            tint = SntpColors.DeepGreen,
            background = SntpColors.DeepGreen.copy(alpha = 0.10f),
            size = 40.dp,
            corner = 12.dp,
            iconSize = 20.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = SntpColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        }
    }
}

/**
 * The morning-notification time, editable.
 *
 * 24-hour dial on purpose: the row subtitle prints «05:00» with Latin digits, and
 * a 12-hour dial would make the user pick «5» and then read «05:00» or «17:00»
 * with nothing on the dial to say which one he chose.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotifyTimeDialog(
    hour: Int,
    minute: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = hour.coerceIn(0, 23),
        initialMinute = minute.coerceIn(0, 59),
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_notify_time_title)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TimePicker(state = state)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.settings_notify_time_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(state.hour, state.minute) }) {
                Text(stringResource(R.string.ok), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun ReputationRow(reputation: Int) {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(
            icon = Icons.Filled.Person,
            tint = SntpColors.DeepGreen,
            background = SntpColors.DeepGreen.copy(alpha = 0.10f),
            size = 40.dp,
            corner = 12.dp,
            iconSize = 20.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.settings_reputation),
                    style = MaterialTheme.typography.bodyLarge,
                    color = SntpColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = isolate("$reputation / 180"),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { (reputation / 180f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = SntpColors.Amber,
                trackColor = SntpColors.Divider,
                strokeCap = StrokeCap.Round,
            )
            Spacer(Modifier.height(6.dp))
            // «100 / 180» alone is a score with no meaning: 180 is the ceiling
            // where a vote carries 1.8 weight, and nothing on screen said so.
            Text(
                text = stringResource(R.string.settings_reputation_desc),
                style = MaterialTheme.typography.labelSmall,
                color = SntpColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun PlanRow(tier: Tier, onUpgrade: () -> Unit) {
    Row(
        // Clickable in both states. A Pro holder used to get a dead row with a
        // «خطتك الحالية» pill and nothing else: no way to see what Pro includes or
        // what it costs, which read as "I paid and got only a badge".
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onUpgrade)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(
            icon = Icons.Filled.Star,
            tint = SntpColors.AmberDark,
            background = SntpColors.Amber.copy(alpha = 0.18f),
            size = 40.dp,
            corner = 12.dp,
            iconSize = 20.dp,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = when (tier) {
                Tier.FREE -> stringResource(R.string.settings_plan_free)
                Tier.PRO -> stringResource(R.string.settings_plan_pro)
                Tier.BOUTIQUE -> stringResource(R.string.settings_plan_boutique)
            },
            style = MaterialTheme.typography.bodyLarge,
            color = SntpColors.TextPrimary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        if (tier == Tier.FREE) {
            SntpMiniAction(
                text = stringResource(R.string.settings_upgrade),
                onClick = onUpgrade,
            )
        } else {
            StatusPill(
                text = stringResource(R.string.upgrade_current),
                foreground = SntpColors.Open,
                background = SntpColors.OpenBg,
            )
        }
    }
}

/**
 * Who you are, inside Settings. The form lives on [TraderAuthScreen]; this card
 * only reports the account state and offers the door. A dialog could not show a
 * password or name a failure, and it hid the whole sign-in behind a scroll in a
 * settings page nobody opens first.
 */
@Composable
private fun TraderAccountBlock(
    email: String?,
    confirmed: Boolean,
    pendingEmail: String?,
    busy: Boolean,
    result: String?,
    onLogout: () -> Unit,
    onResend: () -> Unit,
    onOpenAccount: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(
            text = stringResource(R.string.trader_section_title),
            style = MaterialTheme.typography.bodyLarge,
            color = SntpColors.TextPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        when {
            email != null && confirmed -> {
                Text(
                    text = email,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SntpColors.TextPrimary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.trader_verified),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = onLogout, enabled = !busy) {
                    Text(stringResource(R.string.trader_logout))
                }
            }
            email != null || pendingEmail != null -> {
                Text(
                    text = email ?: pendingEmail.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SntpColors.TextPrimary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.trader_unverified),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
                Spacer(Modifier.height(10.dp))
                Row {
                    TextButton(onClick = onResend, enabled = !busy) {
                        Text(stringResource(R.string.trader_resend))
                    }
                    TextButton(onClick = onLogout, enabled = !busy) {
                        Text(stringResource(R.string.trader_logout))
                    }
                }
                when (result) {
                    "resent" -> Text(
                        stringResource(R.string.trader_resent_done),
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.Open,
                    )
                    "failed", "failed_server" -> Text(
                        stringResource(R.string.auth_server),
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.Closed,
                    )
                    "failed_rate" -> Text(
                        stringResource(R.string.auth_rate),
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.Closed,
                    )
                }
            }
            else -> {
                Text(
                    text = stringResource(R.string.trader_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
                Spacer(Modifier.height(12.dp))
                SntpButton(
                    text = stringResource(R.string.trader_register),
                    style = SntpButtonStyle.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    onClick = onOpenAccount,
                )
            }
        }
    }
}

/**
 * The sentence for one sign-in failure. Written as a map, not a chain of
 * `when` branches inside the dialog, so a unit test can enumerate every code the
 * view model can emit and prove none of them lands on a generic sentence.
 */
internal fun authErrorRes(code: String): Int = when (code) {
    "auth_offline" -> R.string.auth_offline
    "auth_bad_credentials" -> R.string.auth_bad_credentials
    "auth_unconfirmed" -> R.string.auth_unconfirmed
    "auth_exists" -> R.string.auth_exists
    "auth_weak_password" -> R.string.auth_weak_password
    "auth_bad_email" -> R.string.auth_bad_email
    "auth_rate" -> R.string.auth_rate
    "auth_disabled" -> R.string.auth_disabled
    else -> R.string.auth_server
}

/**
 * The resend/recovery path still emits the older `failed*` codes. They describe
 * a *mail* failure rather than a sign-in one, so they keep their own words and
 * still name the cause: the hourly cap is not "check your connection".
 */
internal fun authErrorResForLegacy(code: String?): Int = when (code) {
    "failed_rate" -> R.string.auth_rate
    "failed_server" -> R.string.auth_server
    else -> R.string.trader_failed
}

/*
 * The auth dialog lived here. It is gone, not wrapped: it could not show the
 * password, printed one sentence for six causes, and had no entry point outside
 * Settings. `TraderAuthScreen.kt` is the whole replacement.
 */
