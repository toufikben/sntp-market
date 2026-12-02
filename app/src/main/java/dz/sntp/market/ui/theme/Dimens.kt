package dz.sntp.market.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One spacing scale for the whole app.
 *
 * Before this existed every screen picked its own numbers — 4, 6, 10, 14, 18,
 * 20, 26, 28 — so two cards that were meant to be siblings carried different
 * gutter widths and the layout read as accidental. Everything is a multiple of
 * 4 on a single ramp, and screens are only allowed to use these values.
 */
@Immutable
data class SntpSpacing(
    /** 4dp — hairline gap inside a single text block. */
    val xxs: Dp = 4.dp,
    /** 8dp — between a label and the value it labels. */
    val xs: Dp = 8.dp,
    /** 12dp — between rows of the same card. */
    val sm: Dp = 12.dp,
    /** 16dp — card internal padding, list item padding. */
    val md: Dp = 16.dp,
    /** 20dp — screen horizontal gutter. */
    val lg: Dp = 20.dp,
    /** 24dp — between a card and the next block. */
    val xl: Dp = 24.dp,
    /** 32dp — between two distinct sections. */
    val xxl: Dp = 32.dp,
    /** 48dp — bottom breathing room above the nav bar. */
    val huge: Dp = 48.dp,
)

val SntpDimens = SntpSpacing()

/**
 * Radii. Cards are generous (24dp) because they are large surfaces; the smallest
 * interactive element never drops below 12dp, which is what keeps a pill from
 * reading as a rectangle at 200% font scale.
 */
@Immutable
data class SntpRadii(
    val chip: Dp = 10.dp,
    val field: Dp = 14.dp,
    val card: Dp = 24.dp,
    val hero: Dp = 32.dp,
    val sheet: Dp = 28.dp,
    val pill: Dp = 100.dp,
)

val SntpShape = SntpRadii()

/** Minimum touch target. Apple says 44, Material says 48; 48 wins out of doors. */
val MinTouchTarget: Dp = 48.dp

/**
 * Material 3 shape slots, wired to the radii above so that any stock component
 * (`Button`, `Card`, `Dialog`, `TextField`) picks up the same corners as the
 * hand-written ones without being overridden at each call site.
 */
val SntpShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(SntpShape.chip),
    medium = RoundedCornerShape(SntpShape.field),
    large = RoundedCornerShape(SntpShape.card),
    extraLarge = RoundedCornerShape(SntpShape.hero),
)

/**
 * Elevation is expressed as a *tint* rather than a grey drop shadow: on a cream
 * or a deep-teal background a neutral shadow reads as dirt. These are the alpha
 * values handed to the tinted-shadow modifier in `SntpCard`.
 */
@Immutable
data class SntpElevation(
    val flat: Float = 0f,
    val raised: Float = 0.055f,
    val floating: Float = 0.10f,
)

val SntpElev = SntpElevation()
