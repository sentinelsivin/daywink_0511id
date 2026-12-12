package com.dayclip.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class ThemeMode(val label: Int) { LIGHT(R.string.theme_light), DARK(R.string.theme_dark), SYSTEM(R.string.theme_system) }

object ThemeState {
    var mode by mutableStateOf(ThemeMode.SYSTEM)
}

/** Вся цветовая схема задаётся здесь: чтобы сменить её, меняйте только эти значения. */
data class Palette(
    val isDark: Boolean,
    val background: Color,
    val surface1: Color,
    val surface2: Color,
    val hairline: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val accentSoft: Color,
    val violet: Color,
    val floater: Color,
) {
    /** Голографический перелив: заголовки, символы и шкала кусочков. */
    val holo: List<Color> get() = if (isDark) listOf(text, Color(0xFFB8C5D6), accent, violet, text)
    else listOf(text, accent, violet, accent, text)
}

val DarkPalette = Palette(
    isDark = true,
    background = Color(0xFF0A0A0A),
    surface1 = Color(0xFF111111),
    surface2 = Color(0xFF1C1C1E),
    hairline = Color(0xFF2A2A2C),
    text = Color(0xFFF0EDE5),
    muted = Color(0xFF8A8A8A),
    accent = Color(0xFF3171C6),
    accentSoft = Color(0xFF6C9FE0),
    violet = Color(0xFFA78BFA),
    floater = Color(0xFF3171C6),
)

val LightPalette = Palette(
    isDark = false,
    background = Color(0xFFFFFFFF),
    surface1 = Color(0xFFF6F5F1),
    surface2 = Color(0xFFECEAE4),
    hairline = Color(0xFFE0DED7),
    text = Color(0xFF16161A),
    muted = Color(0xFF74747C),
    accent = Color(0xFF2A5FA8),
    accentSoft = Color(0xFF2A5FA8),
    violet = Color(0xFF7C5CE0),
    floater = Color(0xFF8FB2E3),
)

val LocalPalette = compositionLocalOf { DarkPalette }

val Ui: Palette
    @Composable get() = LocalPalette.current

val Sexsmith = FontFamily(Font(R.font.sexsmith))

/** Мелкие надписи капсом с разрядкой. */
val TagStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 11.sp,
    lineHeight = 15.sp,
    letterSpacing = 1.4.sp,
)

private val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = Sexsmith, fontSize = 56.sp, lineHeight = 60.sp),
    headlineLarge = TextStyle(fontFamily = Sexsmith, fontSize = 40.sp, lineHeight = 44.sp),
    headlineMedium = TextStyle(fontFamily = Sexsmith, fontSize = 28.sp, lineHeight = 34.sp),
    titleLarge = TextStyle(fontFamily = Sexsmith, fontSize = 24.sp, lineHeight = 29.sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Light),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Light),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Light),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
)

val Sharp = RoundedCornerShape(4.dp)

private val AppShapes = Shapes(
    extraSmall = Sharp,
    small = Sharp,
    medium = Sharp,
    large = Sharp,
    extraLarge = RoundedCornerShape(8.dp),
)

@Composable
private fun fade(color: Color): Color = animateColorAsState(color, tween(350), label = "theme").value

/** Цвета плавно перетекают при смене темы. Анимация идёт только в момент переключения. */
@Composable
fun DayclipTheme(content: @Composable () -> Unit) {
    val dark = when (ThemeState.mode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val t = if (dark) DarkPalette else LightPalette
    val palette = t.copy(
        background = fade(t.background), surface1 = fade(t.surface1), surface2 = fade(t.surface2),
        hairline = fade(t.hairline), text = fade(t.text), muted = fade(t.muted),
        accent = fade(t.accent), accentSoft = fade(t.accentSoft), violet = fade(t.violet), floater = fade(t.floater),
    )
    ThemedBy(palette, content)
}

@Composable
private fun ThemedBy(p: Palette, content: @Composable () -> Unit) {
    val scheme = remember(p) {
        if (p.isDark) {
            darkColorScheme(
                primary = p.accent, onPrimary = Color.White, background = p.background, onBackground = p.text,
                surface = p.background, onSurface = p.text, surfaceVariant = p.surface2, onSurfaceVariant = p.muted,
                surfaceContainer = p.surface1, surfaceContainerLow = p.surface1, surfaceContainerHigh = p.surface2,
                surfaceContainerHighest = p.surface2, outline = p.hairline, outlineVariant = p.hairline,
            )
        } else {
            lightColorScheme(
                primary = p.accent, onPrimary = Color.White, background = p.background, onBackground = p.text,
                surface = p.background, onSurface = p.text, surfaceVariant = p.surface2, onSurfaceVariant = p.muted,
                surfaceContainer = p.surface1, surfaceContainerLow = p.surface1, surfaceContainerHigh = p.surface2,
                surfaceContainerHighest = p.surface2, outline = p.hairline, outlineVariant = p.hairline,
            )
        }
    }
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes) {
            Surface(color = Color.Transparent, contentColor = p.text, content = content)
        }
    }
}
