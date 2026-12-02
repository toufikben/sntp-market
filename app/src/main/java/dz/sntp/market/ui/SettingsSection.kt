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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import dz.sntp.market.ui.components.SntpMiniAction
import dz.sntp.market.ui.components.StatusPill
import dz.sntp.market.ui.theme.SntpColors

@Composable
fun SettingsSection(
    notifyEnabled: Boolean,
    notifyHour: Int,
    themeMode: Int,
    reputation: Int,
    versionName: String,
    tier: Tier,
    onNotifyToggle: (Boolean) -> Unit,
    onThemeMode: (Int) -> Unit,
    onOpenBattery: () -> Unit,
    onPrivacy: () -> Unit,
    onUpgrade: () -> Unit,
    onFeedback: () -> Unit,
    onDeleteAccount: () -> Unit,
    onClose: () -> Unit,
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
        SettingRow(
            icon = Icons.Filled.Notifications,
            title = stringResource(R.string.settings_notify),
            subtitle = stringResource(R.string.settings_notify_desc) + " · " +
                // Latin digits, like every other hour on screen: `format` follows the
                // device locale and printed «٠٥:٠٠» on an Arabic phone, next to hours
                // that came from the server as Latin text.
                isolate(String.format(java.util.Locale.US, "%02d:%02d", notifyHour, 0)),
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

    SettingsGroup(title = stringResource(R.string.settings_group_account)) {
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
    content: @Composable ColumnScope.() -> Unit,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = SntpColors.TextSecondary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
    )
    SntpCard(contentPadding = 0.dp) {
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
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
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
