package dz.sntp.market.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
    /** Trader email account. Null callbacks hide the whole block (tests, previews). */
    traderEmail: String? = null,
    traderConfirmed: Boolean = false,
    traderPendingEmail: String? = null,
    traderBusy: Boolean = false,
    traderResult: String? = null,
    onRegisterTrader: ((String, String) -> Unit)? = null,
    onLoginTrader: ((String, String) -> Unit)? = null,
    onLogoutTrader: () -> Unit = {},
    onResendConfirmation: () -> Unit = {},
    onRecoverPassword: (String) -> Unit = {},
    /** Drops a previous attempt's outcome so a reopened auth dialog starts clean. */
    onClearTraderResult: () -> Unit = {},
    /**
     * A lock somewhere else asked for an account. The screen answers by
     * bringing the trade-account card into view and opening its form - an
     * owner who tapped a lock on the shop page must not land on the
     * notification switches and wonder what happened.
     */
    traderSignInRequested: Boolean = false,
    onTraderSignInHandled: () -> Unit = {},
) {
    // A lock elsewhere asked for an account. Bring the trade-account card into
    // view; the card itself opens its form. The requester is the standard
    // scrolling API - no manual offsets that break when a group above changes
    // height. Clearing the request is the card's job, not this effect's: doing
    // it here reset the flag before the child's effect had a chance to open the
    // dialog, which is exactly the "nothing happened" the fix is about.
    val accountRequester = remember { BringIntoViewRequester() }
    LaunchedEffect(traderSignInRequested) {
        if (!traderSignInRequested) return@LaunchedEffect
        // Let the first layout settle so the target exists before the scroll.
        withFrameNanos { }
        accountRequester.bringIntoView()
    }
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
        modifier = Modifier.bringIntoViewRequester(accountRequester),
    ) {
        // Identity first: who you are signed in as decides what the rows below
        // (reputation, plan) actually belong to.
        if (onRegisterTrader != null) {
            TraderAccountBlock(
                email = traderEmail,
                confirmed = traderConfirmed,
                pendingEmail = traderPendingEmail,
                busy = traderBusy,
                result = traderResult,
                onRegister = onRegisterTrader,
                onLogin = onLoginTrader,
                onLogout = onLogoutTrader,
                onResend = onResendConfirmation,
                onRecover = onRecoverPassword,
                onClearResult = onClearTraderResult,
                // The card owns the request: it opens the form and reports it
                // consumed. One owner for one flag - two effects clearing it
                // raced and the form never opened.
                openRegister = traderSignInRequested,
                onRegisterOpened = onTraderSignInHandled,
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
 * Trader email account block inside the account group. Guests get the
 * register/login entry points (browsing never demands an account); traders
 * get their confirmed state or the pending-confirmation hint with resend.
 */
@Composable
private fun TraderAccountBlock(
    email: String?,
    confirmed: Boolean,
    pendingEmail: String?,
    busy: Boolean,
    result: String?,
    onRegister: (String, String) -> Unit,
    onLogin: ((String, String) -> Unit)?,
    onLogout: () -> Unit,
    onResend: () -> Unit,
    onRecover: (String) -> Unit,
    onClearResult: () -> Unit,
    /** A lock elsewhere in the app asked for this form; open it on arrival. */
    openRegister: Boolean = false,
    /** The form is open; the request that carried it has been answered. */
    onRegisterOpened: () -> Unit = {},
) {
    var dialogMode by remember { mutableStateOf<String?>(null) }
    // A guest who tapped a lock is already convinced: opening the form is the
    // answer. `dialogMode` is keyed on the request so a second tap after a
    // dismissal reopens it instead of being ignored.
    LaunchedEffect(openRegister) {
        if (openRegister && email == null && pendingEmail == null) {
            onClearResult()
            dialogMode = "register"
        }
        // Reported either way: an already-signed-in owner has no form to open,
        // and a flag left standing would reopen a dialog he dismissed.
        if (openRegister) onRegisterOpened()
    }
    // A signed-in result closes the auth dialog: leaving it open showed a
    // blank form again over the now-signed-in account block.
    androidx.compose.runtime.LaunchedEffect(result) {
        if (result == "signed") dialogMode = null
    }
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
                    "failed" -> Text(
                        stringResource(R.string.trader_failed),
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.Closed,
                    )
                    "failed_rate" -> Text(
                        stringResource(R.string.trader_failed_rate),
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.Closed,
                    )
                    "failed_server" -> Text(
                        stringResource(R.string.trader_failed_server),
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
                    onClick = { dialogMode = "register" },
                )
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = { dialogMode = "login" },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.trader_login))
                }
                if (result == "failed") {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.trader_failed),
                        style = MaterialTheme.typography.labelSmall,
                        color = SntpColors.Closed,
                    )
                }
            }
        }
    }

    dialogMode?.let { mode ->
        TraderAuthDialog(
            registerMode = mode == "register",
            busy = busy,
            result = result,
            onSubmit = { e, p ->
                if (mode == "register") onRegister(e, p) else onLogin?.invoke(e, p)
            },
            onRecover = onRecover,
            onClearResult = onClearResult,
            onDismiss = { dialogMode = null },
            onResend = { onResend() },
        )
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

@Composable
private fun TraderAuthDialog(
    registerMode: Boolean,
    busy: Boolean,
    result: String?,
    onSubmit: (String, String) -> Unit,
    onRecover: (String) -> Unit,
    onClearResult: () -> Unit,
    onDismiss: () -> Unit,
    onResend: (String) -> Unit = {},
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    // A previous attempt's outcome is NOT this attempt's. `traderResult` lives in
    // the ViewModel and outlives the dialog, so opening the form again after a
    // failed sign-in printed «تعذّر الاتصال» over a form the user had not
    // submitted yet — and after a recovery request it printed «تم إرسال الرابط»
    // as if the fresh dialog had already sent one. Cleared once, on open; the
    // outcome of the submit that follows arrives afterwards and is shown.
    androidx.compose.runtime.LaunchedEffect(Unit) { onClearResult() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (registerMode) R.string.trader_register else R.string.trader_login,
                ),
            )
        },
        text = {
            // The dialog is short, but the keyboard eats more than half of a
            // small screen: without a scroll the password field ends up under
            // the keyboard and the user types blind. `imePadding` pushes the
            // content above it, the scroll keeps the focused field reachable.
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
            ) {
                if (result == "pending") {
                    Text(stringResource(R.string.trader_pending_hint))
                } else {
                    if (result == "recovered") {
                        Text(
                            stringResource(R.string.trader_recover_done),
                            style = MaterialTheme.typography.bodyMedium,
                            color = SntpColors.Open,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text(stringResource(R.string.trader_email_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(R.string.trader_password_label)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (result == "auth_unconfirmed") {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.auth_unconfirmed),
                            color = SntpColors.Closed,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(
                            enabled = !busy && email.contains("@"),
                            onClick = { onResend(email) },
                        ) {
                            Text(stringResource(R.string.trader_resend))
                        }
                    } else if (result != null && result.startsWith("auth_")) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(authErrorRes(result)),
                            color = SntpColors.Closed,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else if (result == "failed" || result.startsWith("failed_")) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(authErrorResForLegacy(result)),
                            color = SntpColors.Closed,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (result != "pending") {
                TextButton(
                    enabled = !busy && email.contains("@") && password.length >= 6,
                    onClick = { onSubmit(email, password) },
                ) {
                    Text(
                        stringResource(
                            if (registerMode) R.string.trader_register_submit
                            else R.string.trader_login_submit,
                        ),
                    )
                }
            }
        },
        dismissButton = {
            Row {
                if (!registerMode && result != "pending") {
                    TextButton(
                        enabled = !busy && email.contains("@"),
                        onClick = { onRecover(email) },
                    ) {
                        Text(stringResource(R.string.trader_forgot))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
            }
        },
    )
}
