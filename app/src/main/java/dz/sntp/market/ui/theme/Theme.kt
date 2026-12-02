package dz.sntp.market.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * The Material colour scheme is derived from the semantic palette, not typed in
 * twice. Surfaces are deliberately *not* the background colour: a card painted
 * the same cream as the page is invisible, which is why every screen looked like
 * one long text dump.
 */
private fun schemeFor(p: SntpPalette, dark: Boolean) = if (dark) {
    darkColorScheme(
        primary = p.brand,
        onPrimary = p.onAccent,
        primaryContainer = p.brandBar,
        onPrimaryContainer = p.textOnDark,
        secondary = p.amber,
        onSecondary = p.onAccent,
        background = p.bg,
        onBackground = p.textPrimary,
        surface = p.surface,
        onSurface = p.textPrimary,
        surfaceVariant = p.surfaceDim,
        onSurfaceVariant = p.textSecondary,
        surfaceContainerLowest = Color(0xFF0E1416),
        surfaceContainerLow = Color(0xFF161E20),
        surfaceContainer = Color(0xFF1B2426),
        surfaceContainerHigh = Color(0xFF222C2F),
        surfaceContainerHighest = Color(0xFF2A3538),
        error = p.closed,
        onError = p.onAccent,
        outline = p.divider,
        outlineVariant = p.divider.copy(alpha = 0.6f),
    )
} else {
    lightColorScheme(
        primary = p.brand,
        onPrimary = p.textOnDark,
        primaryContainer = p.brand,
        onPrimaryContainer = p.textOnDark,
        secondary = p.amber,
        onSecondary = p.textPrimary,
        background = p.bg,
        onBackground = p.textPrimary,
        surface = p.surface,
        onSurface = p.textPrimary,
        surfaceVariant = p.surfaceDim,
        onSurfaceVariant = p.textSecondary,
        surfaceContainerLowest = Color(0xFFFFFDF8),
        surfaceContainerLow = Color(0xFFFBF6EC),
        surfaceContainer = Color(0xFFF3ECDF),
        surfaceContainerHigh = Color(0xFFEDE5D6),
        surfaceContainerHighest = Color(0xFFE7DECD),
        error = p.closed,
        onError = p.textOnDark,
        outline = p.divider,
        outlineVariant = p.divider.copy(alpha = 0.6f),
    )
}

/**
 * Base type is intentionally large: the primary users are shopkeepers reading a
 * phone outdoors, often in bright sun, often not young. The scale now has every
 * step the screens need, so no screen invents a size with `fontSize = 13.sp`.
 */
private val typography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Black,
        fontSize = 44.sp,
        lineHeight = 54.sp,
        letterSpacing = (-0.5).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Black,
        fontSize = 34.sp,
        lineHeight = 44.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 36.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 32.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 30.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 25.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 17.sp,
        lineHeight = 27.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 23.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 20.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 19.sp,
    ),
)

/**
 * @param darkTheme system-following by default; the settings screen can force
 * either mode, which is why this is a parameter and not `isSystemInDarkTheme()`
 * read deep in the tree.
 */
@Composable
fun SntpTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkPalette else LightPalette
    val scheme = schemeFor(palette, darkTheme)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            // Icon colour must follow *our* theme, not the system one: a user who
            // forces dark on a light phone would otherwise get dark icons on a
            // dark status bar.
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalSntpPalette provides palette,
        LocalTextSelectionColors provides TextSelectionColors(
            handleColor = palette.amber,
            backgroundColor = palette.amber.copy(alpha = 0.3f),
        ),
        LocalContentColor provides palette.textPrimary,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = SntpShapes,
            content = content,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
