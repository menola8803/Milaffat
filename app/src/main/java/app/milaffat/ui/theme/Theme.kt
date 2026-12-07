package app.milaffat.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.milaffat.R

@Immutable
data class MilaffatColors(
    val background: Color,
    val surface: Color,      // beige ytor (verktygsrad, flikar)
    val card: Color,         // kort och dialoger
    val text: Color,         // marinblå på dagen, krämvit på natten
    val textMuted: Color,    // skiffergrå
    val gold: Color,
    val goldSoft: Color,     // svag guldton för ikoner i bakgrunden
    val line: Color,
    val selection: Color,
    val isDark: Boolean,
)

val DayColors = MilaffatColors(
    background = Color(0xFFF8F6F2),
    surface = Color(0xFFEFEAE3),
    card = Color(0xFFFDFBF7),
    text = Color(0xFF14233A),
    textMuted = Color(0xFF5B6575),
    gold = Color(0xFFB8892F),
    goldSoft = Color(0xFFE6D6B4),
    line = Color(0xFFE4DED4),
    selection = Color(0xFFF2E6CF),
    isDark = false,
)

val NightColors = MilaffatColors(
    background = Color(0xFF101C2E),
    surface = Color(0xFF16253B),
    card = Color(0xFF1A2A42),
    text = Color(0xFFF4EFE6),
    textMuted = Color(0xFF9AA3B2),
    gold = Color(0xFFC99A3A),
    goldSoft = Color(0xFF3A3A33),
    line = Color(0xFF26364F),
    selection = Color(0xFF2B3550),
    isDark = true,
)

val LocalMilaffatColors = staticCompositionLocalOf { DayColors }

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
)
val Amiri = FontFamily(Font(R.font.amiri, FontWeight.Normal))
val Serif = FontFamily.Serif

object M {
    val colors: MilaffatColors
        @Composable get() = LocalMilaffatColors.current
}

/** Etiketter i VERSALER med extra teckenavstånd. */
val LabelCaps = TextStyle(
    fontFamily = Inter,
    fontWeight = FontWeight.Medium,
    fontSize = 12.sp,
    letterSpacing = 3.sp,
)

@Composable
fun MilaffatTheme(dark: Boolean, content: @Composable () -> Unit) {
    val c = if (dark) NightColors else DayColors
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.gold, onPrimary = c.background,
            secondary = c.gold, onSecondary = c.background,
            background = c.background, onBackground = c.text,
            surface = c.background, onSurface = c.text,
            surfaceVariant = c.surface, onSurfaceVariant = c.textMuted,
            surfaceContainer = c.card, surfaceContainerHigh = c.card,
            surfaceContainerHighest = c.surface, surfaceContainerLow = c.card,
            outline = c.gold, outlineVariant = c.line,
        )
    } else {
        lightColorScheme(
            primary = c.gold, onPrimary = Color.White,
            secondary = c.gold, onSecondary = Color.White,
            background = c.background, onBackground = c.text,
            surface = c.background, onSurface = c.text,
            surfaceVariant = c.surface, onSurfaceVariant = c.textMuted,
            surfaceContainer = c.card, surfaceContainerHigh = c.card,
            surfaceContainerHighest = c.surface, surfaceContainerLow = c.card,
            outline = c.gold, outlineVariant = c.line,
        )
    }
    val base = Typography()
    val typography = Typography(
        displayLarge = base.displayLarge.copy(fontFamily = Serif),
        displayMedium = base.displayMedium.copy(fontFamily = Serif),
        displaySmall = base.displaySmall.copy(fontFamily = Serif),
        headlineLarge = base.headlineLarge.copy(fontFamily = Serif),
        headlineMedium = base.headlineMedium.copy(fontFamily = Serif),
        headlineSmall = base.headlineSmall.copy(fontFamily = Serif),
        titleLarge = base.titleLarge.copy(fontFamily = Serif, fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontFamily = Inter, fontWeight = FontWeight.Medium),
        titleSmall = base.titleSmall.copy(fontFamily = Inter, fontWeight = FontWeight.Medium),
        bodyLarge = base.bodyLarge.copy(fontFamily = Inter),
        bodyMedium = base.bodyMedium.copy(fontFamily = Inter),
        bodySmall = base.bodySmall.copy(fontFamily = Inter),
        labelLarge = base.labelLarge.copy(fontFamily = Inter),
        labelMedium = base.labelMedium.copy(fontFamily = Inter),
        labelSmall = base.labelSmall.copy(fontFamily = Inter),
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val ctl = WindowCompat.getInsetsController(window, view)
            ctl.isAppearanceLightStatusBars = !dark
            ctl.isAppearanceLightNavigationBars = !dark
        }
    }

    CompositionLocalProvider(LocalMilaffatColors provides c) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
