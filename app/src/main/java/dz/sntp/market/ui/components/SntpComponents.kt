package dz.sntp.market.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dz.sntp.market.ui.theme.MinTouchTarget
import dz.sntp.market.ui.theme.SntpColors
import dz.sntp.market.ui.theme.SntpDimens
import dz.sntp.market.ui.theme.SntpShape

/**
 * The one card used everywhere. Replaces the mix of raw `Box` + `clip` +
 * `background` that each screen had hand-rolled with its own radius and — more
 * often than not — no border at all, which is why every surface sat flat on the
 * background.
 *
 * The card is defined by a 1dp hairline of the divider colour plus a surface
 * that is lighter than the page. On the cream background a grey shadow is
 * invisible; in dark mode it is dirt. The border is what separates the surface.
 */
@Composable
fun SntpCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = SntpColors.Divider,
    radius: Dp = SntpShape.card,
    contentPadding: Dp = SntpDimens.lg,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(radius))
            .background(containerColor)
            .border(BorderStroke(1.dp, borderColor), RoundedCornerShape(radius))
            // Click is applied after the clip, so the ripple is cut to the card's
            // corners instead of drawing a square over a rounded surface.
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(contentPadding),
        content = content,
    )
}

/**
 * Section heading with an optional eyebrow and a trailing action. Having this as
 * one component is what stops two adjacent tabs from rendering their titles at
 * different sizes.
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    subtitle: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            if (eyebrow != null) {
                Text(
                    text = eyebrow,
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(SntpDimens.xxs))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = SntpColors.TextPrimary,
                fontWeight = FontWeight.Black,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = SntpColors.TextSecondary,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(SntpDimens.sm))
            Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
        }
    }
}

/**
 * A small status pill — «مؤكّد», «توقع تجار», «إعلان مدفوع». The colour pair is
 * passed in so the same shape serves open/closed/unknown without a second
 * component drifting out of sync.
 */
@Composable
fun StatusPill(
    text: String,
    foreground: Color,
    background: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(SntpShape.pill))
            .background(background)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = foreground,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/**
 * Empty state. Every tab had its own "nothing here" sentence with no shape and
 * no next step; a trader who saw one could not tell whether the app was broken.
 */
@Composable
fun EmptyState(
    title: String,
    body: String? = null,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = SntpDimens.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(SntpColors.SandDim),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = SntpColors.TextSecondary,
                    modifier = Modifier.size(28.dp),
                )
            } else {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(SntpColors.TextSecondary),
                )
            }
        }
        Spacer(Modifier.height(SntpDimens.md))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = SntpColors.TextPrimary,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        if (body != null) {
            Spacer(Modifier.height(SntpDimens.xs))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = SntpColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
        if (action != null) {
            Spacer(Modifier.height(SntpDimens.md))
            action()
        }
    }
}

/**
 * Label-over-value block, used for the confidence/reporters/source triple that
 * used to be three bare lines of body text with no hierarchy at all.
 *
 * Value first in visual weight, label second — the anti-pattern the design skill
 * warns about ("emphasizing labels over values") is exactly what the old rows did.
 */
@Composable
fun MetricBlock(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    valueColor: Color = SntpColors.TextPrimary,
    alignment: Alignment.Horizontal = Alignment.Start,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = alignment,
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = valueColor,
            fontWeight = FontWeight.Black,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SntpColors.TextSecondary,
            maxLines = 2,
        )
    }
}

/** Button hierarchy. Three weights, one shape, one minimum touch target. */
enum class SntpButtonStyle { Primary, Secondary, Ghost, Danger }

@Composable
fun SntpButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: SntpButtonStyle = SntpButtonStyle.Primary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(SntpShape.field)
    val padding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            textAlign = TextAlign.Center,
        )
    }

    when (style) {
        SntpButtonStyle.Primary -> Button(
            onClick = onClick,
            modifier = modifier.heightIn(min = MinTouchTarget),
            enabled = enabled,
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = SntpColors.DeepGreen,
                contentColor = SntpColors.OnAccent,
                disabledContainerColor = SntpColors.DeepGreen.copy(alpha = 0.35f),
                disabledContentColor = SntpColors.OnAccent.copy(alpha = 0.7f),
            ),
            contentPadding = padding,
            content = content,
        )

        SntpButtonStyle.Secondary -> OutlinedButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = MinTouchTarget),
            enabled = enabled,
            shape = shape,
            border = BorderStroke(1.dp, SntpColors.Divider),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = SntpColors.DeepGreen,
                disabledContentColor = SntpColors.TextSecondary,
            ),
            contentPadding = padding,
            content = content,
        )

        SntpButtonStyle.Ghost -> TextButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = MinTouchTarget),
            enabled = enabled,
            shape = shape,
            colors = ButtonDefaults.textButtonColors(
                contentColor = SntpColors.DeepGreen,
                disabledContentColor = SntpColors.TextSecondary,
            ),
            contentPadding = padding,
            content = content,
        )

        SntpButtonStyle.Danger -> Button(
            onClick = onClick,
            modifier = modifier.heightIn(min = MinTouchTarget),
            enabled = enabled,
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = SntpColors.Closed,
                contentColor = SntpColors.OnAccent,
                disabledContainerColor = SntpColors.Closed.copy(alpha = 0.35f),
                disabledContentColor = SntpColors.OnAccent.copy(alpha = 0.7f),
            ),
            contentPadding = padding,
            content = content,
        )
    }
}

/**
 * A compact inline action — "اتصال", "أظهر الرقم", "إضافة محل". It keeps the
 * pill shape and the tinted fill that make a row of actions read as controls
 * instead of a row of underlined words.
 */
@Composable
fun SntpMiniAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tint: Color = SntpColors.DeepGreen,
) {
    Row(
        modifier = modifier
            .heightIn(min = MinTouchTarget)
            .clip(RoundedCornerShape(SntpShape.pill))
            .background(tint.copy(alpha = 0.12f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Icon in a rounded tile. The single source of the "coloured square" motif. */
@Composable
fun IconTile(
    icon: ImageVector,
    tint: Color,
    background: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    corner: Dp = 14.dp,
    iconSize: Dp = 22.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/**
 * The mark in the header. A letter, a green field and one amber dot — enough to
 * look like a product instead of a screen title, with no image asset to ship.
 */
@Composable
fun BrandMark(modifier: Modifier = Modifier, size: Dp = 44.dp) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(
                Brush.linearGradient(
                    listOf(SntpColors.DeepGreenDark, SntpColors.BrandBar),
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "س",
            color = SntpColors.TextOnDark,
            fontWeight = FontWeight.Black,
            fontSize = (size.value * 0.44f).sp,
        )
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(size * 0.13f)
                .size(size * 0.15f)
                .clip(CircleShape)
                .background(SntpColors.Amber),
        )
    }
}

/** Semantic message strip. Used for caveats, pending votes and form results. */
@Composable
fun SntpInfoBanner(
    text: String,
    icon: ImageVector,
    foreground: Color,
    background: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SntpShape.field))
            .background(background)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = foreground,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = foreground,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun SntpDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier = modifier, color = SntpColors.Divider, thickness = 1.dp)
}

/**
 * Segmented control. Replaces the row of TextButtons that made "light / dark /
 * system" look like three unrelated links and made "open / closed" in the
 * forecast sheet look like a menu.
 */
@Composable
fun SegmentedChoice(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SntpShape.field))
            .background(SntpColors.SandDim)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MinTouchTarget)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (selected) SntpColors.DeepGreen else Color.Transparent)
                    .selectable(
                        selected = selected,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) SntpColors.OnAccent else SntpColors.TextSecondary,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}

/** A selectable chip, used for the feedback kinds. */
@Composable
fun ChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = MinTouchTarget)
            .clip(RoundedCornerShape(SntpShape.pill))
            .background(if (selected) SntpColors.DeepGreen else Color.Transparent)
            .border(
                1.dp,
                if (selected) SntpColors.DeepGreen else SntpColors.Divider,
                RoundedCornerShape(SntpShape.pill),
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) SntpColors.OnAccent else SntpColors.TextPrimary,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}
