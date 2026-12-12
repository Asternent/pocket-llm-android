package com.pocketllm.chat.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketllm.chat.R
import com.pocketllm.chat.data.model.AppLanguage
import com.pocketllm.chat.data.model.ThemeMode
import com.pocketllm.chat.i18n.AppStrings
import com.pocketllm.chat.i18n.Strings

/**
 * Terminal palette.
 *
 * Dark  — "Ink & Phosphor": deep ink-blue screen, amber phosphor accent.
 * Light — "Paper tape": cool blue-grey paper, burnt-amber ink.
 *
 * Amber is the only accent; red / green appear only for error / success states.
 */
@Immutable
data class TermColors(
    val isDark: Boolean,
    val bg: Color,
    val bar: Color,
    val raised: Color,
    val line: Color,
    val text: Color,
    val dim: Color,
    val faint: Color,
    val accent: Color,
    val onAccent: Color,
    val danger: Color,
    val ok: Color,
    val codeBg: Color
)

val DarkTerm = TermColors(
    isDark = true,
    bg = Color(0xFF0B1422),
    bar = Color(0xFF0F1B2D),
    raised = Color(0xFF16263D),
    line = Color(0xFF22364F),
    text = Color(0xFFD3DCE8),
    dim = Color(0xFF7A8CA8),
    faint = Color(0xFF5A6D8C),
    accent = Color(0xFFFFB547),
    onAccent = Color(0xFF1B1204),
    danger = Color(0xFFFF7A7A),
    ok = Color(0xFF8AD8A0),
    codeBg = Color(0xFF08101C)
)

val LightTerm = TermColors(
    isDark = false,
    bg = Color(0xFFEEF2F7),
    bar = Color(0xFFE3E9F1),
    raised = Color(0xFFD7DFEA),
    line = Color(0xFFC3CEDC),
    text = Color(0xFF13213A),
    dim = Color(0xFF52637F),
    faint = Color(0xFF8391A8),
    accent = Color(0xFF9A5A00),
    onAccent = Color(0xFFFFFFFF),
    danger = Color(0xFFB83232),
    ok = Color(0xFF24724A),
    codeBg = Color(0xFFE6ECF3)
)

val LocalTermColors = staticCompositionLocalOf { DarkTerm }
val LocalStrings = staticCompositionLocalOf { Strings.En }

object Term {
    val colors: TermColors
        @Composable
        @ReadOnlyComposable
        get() = LocalTermColors.current

    val strings: AppStrings
        @Composable
        @ReadOnlyComposable
        get() = LocalStrings.current
}

val MonoFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold)
)

private fun mono(size: Float, line: Float, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = MonoFamily,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp
)

/** One family, four sizes. Hierarchy comes from weight and colour, not size jumps. */
object TermType {
    val title = mono(15f, 22f, FontWeight.Bold)
    val body = mono(14f, 22f)
    val bodyStrong = mono(14f, 22f, FontWeight.Medium)
    val small = mono(12.5f, 19f)
    val smallStrong = mono(12.5f, 19f, FontWeight.Medium)
    val tiny = mono(11.5f, 16f)
}

private val TermTypography = Typography(
    displayLarge = mono(28f, 36f, FontWeight.Bold),
    displayMedium = mono(24f, 32f, FontWeight.Bold),
    displaySmall = mono(20f, 28f, FontWeight.Bold),
    headlineLarge = mono(20f, 28f, FontWeight.Bold),
    headlineMedium = mono(18f, 26f, FontWeight.Bold),
    headlineSmall = mono(16f, 24f, FontWeight.Bold),
    titleLarge = mono(16f, 24f, FontWeight.Bold),
    titleMedium = mono(15f, 22f, FontWeight.Bold),
    titleSmall = mono(14f, 20f, FontWeight.Medium),
    bodyLarge = mono(14f, 22f),
    bodyMedium = mono(13.5f, 21f),
    bodySmall = mono(12.5f, 19f),
    labelLarge = mono(13.5f, 20f, FontWeight.Medium),
    labelMedium = mono(12f, 16f, FontWeight.Medium),
    labelSmall = mono(11f, 16f, FontWeight.Medium)
)

private val TermShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(3.dp),
    medium = RoundedCornerShape(4.dp),
    large = RoundedCornerShape(6.dp),
    extraLarge = RoundedCornerShape(6.dp)
)

private fun TermColors.toDarkScheme() = darkColorScheme(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = raised,
    onPrimaryContainer = accent,
    secondary = dim,
    onSecondary = bg,
    secondaryContainer = raised,
    onSecondaryContainer = text,
    tertiary = ok,
    onTertiary = bg,
    background = bg,
    onBackground = text,
    surface = bg,
    onSurface = text,
    surfaceVariant = raised,
    onSurfaceVariant = dim,
    surfaceTint = bg,
    outline = line,
    outlineVariant = line,
    error = danger,
    onError = bg,
    errorContainer = raised,
    onErrorContainer = danger,
    surfaceBright = raised,
    surfaceDim = bg,
    surfaceContainerLowest = bg,
    surfaceContainerLow = bar,
    surfaceContainer = bar,
    surfaceContainerHigh = bar,
    surfaceContainerHighest = raised
)

private fun TermColors.toLightScheme() = lightColorScheme(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = raised,
    onPrimaryContainer = accent,
    secondary = dim,
    onSecondary = bg,
    secondaryContainer = raised,
    onSecondaryContainer = text,
    tertiary = ok,
    onTertiary = bg,
    background = bg,
    onBackground = text,
    surface = bg,
    onSurface = text,
    surfaceVariant = raised,
    onSurfaceVariant = dim,
    surfaceTint = bg,
    outline = line,
    outlineVariant = line,
    error = danger,
    onError = bg,
    errorContainer = raised,
    onErrorContainer = danger,
    surfaceBright = bg,
    surfaceDim = raised,
    surfaceContainerLowest = bg,
    surfaceContainerLow = bar,
    surfaceContainer = bar,
    surfaceContainerHigh = bar,
    surfaceContainerHighest = raised
)

@Composable
fun PocketLlmTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    language: AppLanguage = AppLanguage.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val term = if (dark) DarkTerm else LightTerm
    val scheme = if (dark) term.toDarkScheme() else term.toLightScheme()
    val selection = TextSelectionColors(
        handleColor = term.accent,
        backgroundColor = term.accent.copy(alpha = 0.32f)
    )
    val resolvedStrings = Strings.resolve(language)

    CompositionLocalProvider(
        LocalTermColors provides term,
        LocalStrings provides resolvedStrings,
        LocalTextSelectionColors provides selection
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = TermTypography,
            shapes = TermShapes,
            content = content
        )
    }
}
