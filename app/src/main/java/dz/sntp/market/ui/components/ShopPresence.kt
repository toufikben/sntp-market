package dz.sntp.market.ui.components

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dz.sntp.market.R
import dz.sntp.market.data.model.ShopPresence
import dz.sntp.market.ui.theme.SntpColors

/**
 * The shop's state, as a dot plus the words that say the same thing.
 *
 * Two rules this component exists to enforce:
 *
 * 1. Colour is never the only channel (WCAG 1.4.1). Every dot carries its own
 *    text, so a person who cannot separate green from red reads the same
 *    fact. The text also names WHICH claim it is: "open now" is the owner's
 *    word, "per schedule" is the timetable - they are not the same promise.
 *
 * 2. No permanent animation on an unknown fact. Only the confirmed OPEN
 *    breathes, and only while the platform says animators are enabled
 *    (Developer options / accessibility "remove animations" turns it off). A
 *    closed or scheduled shop that pulsed would look more confident than it
 *    is, and a permanent pulse on an always-visible dot is a battery and WCAG
 *    2.2.2 cost with no information behind it.
 *
 * Shape carries the second axis - how much is KNOWN. Filled means the owner
 * spoke; outlined means the timetable is all there is. That survives a
 * greyscale screenshot and a colour-blind reader, which colour alone does not.
 */
@Composable
fun ShopPresenceTag(
    presence: ShopPresence,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colour = when (presence) {
        ShopPresence.OPEN -> SntpColors.Open
        ShopPresence.SCHEDULED -> SntpColors.Open
        ShopPresence.CLOSED -> SntpColors.Closed
        ShopPresence.UNKNOWN -> SntpColors.Unknown
    }
    val labelRes = when (presence) {
        ShopPresence.OPEN -> R.string.shop_state_open
        ShopPresence.SCHEDULED -> R.string.shop_state_scheduled
        ShopPresence.CLOSED -> R.string.shop_state_closed
        ShopPresence.UNKNOWN -> R.string.shop_state_unknown
    }
    // Filled = confirmed by the owner. Outlined = inferred from the declared
    // week. A faded fill = nothing at all.
    val filled = presence == ShopPresence.OPEN || presence == ShopPresence.CLOSED
    val dotAlpha = if (presence == ShopPresence.UNKNOWN) 0.35f else 1f
    val label = stringResource(labelRes)

    val breath: Float = if (presence == ShopPresence.OPEN) {
        val transition = rememberInfiniteTransition(label = "shop-open")
        val v by transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "shop-open-alpha",
        )
        v
    } else {
        1f
    }
    // Motion is a courtesy, never the only signal: with animators disabled the
    // dot simply sits at full alpha and the words still say "open".
    val breathe = if (animatorsEnabled()) breath else 1f
    val dot = if (compact) 8.dp else 9.dp

    Row(
        modifier = modifier.semantics { stateDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = CircleShape
        Box(
            Modifier
                .size(dot)
                .alpha(dotAlpha * breathe)
                .then(
                    if (filled) {
                        Modifier.background(colour, shape)
                    } else {
                        Modifier.border(1.5.dp, colour, shape)
                    }
                )
        )
        if (!compact) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = colour,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/**
 * The one-line explanation that keeps two numbers on the same screen from
 * contradicting each other: the board above says "market closed" (a community
 * forecast for the whole souk) while a shop row says "open now" (that owner's
 * word). Both are true. Naming the difference costs one sentence and prevents
 * the reader from concluding the app is broken.
 */
@Composable
fun ShopPresenceNote(modifier: Modifier = Modifier, colour: Color = SntpColors.TextSecondary) {
    Text(
        text = stringResource(R.string.shop_state_note),
        style = MaterialTheme.typography.labelSmall,
        color = colour,
        modifier = modifier,
    )
}

/**
 * `ValueAnimator.areAnimatorsEnabled()` is API 26; minSdk here is 24, and the
 * 24/25 branch must not crash. Older devices get the animation - they had no
 * system-wide "remove animations" switch to respect.
 */
private fun animatorsEnabled(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        ValueAnimator.areAnimatorsEnabled()
    } else {
        true
    }
