package com.tribalchief.offlinearena.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.tribalchief.offlinearena.domain.GameType

/** Night-arena palette: slate floor, emerald floodlight, brass for anything won. */
object Arena {
    val Ink = Color(0xFF0A0F12)
    val Floor = Color(0xFF10181C)
    val Panel = Color(0xFF172227)
    val PanelHigh = Color(0xFF203036)
    val Line = Color(0xFF2C3E45)
    val Emerald = Color(0xFF2FE0A0)
    val EmeraldDeep = Color(0xFF0E8F66)
    val Brass = Color(0xFFF2C66D)
    val Coral = Color(0xFFFF6B62)
    val Text = Color(0xFFEFF6F4)
    val Muted = Color(0xFF93A8AE)
    val OnAccent = Color(0xFF04231A)
}

/** Each game keeps its own light in the arena. */
data class GameTone(val accent: Color, val deep: Color, val glow: Color)

val GameType.tone: GameTone
    get() = when (this) {
        GameType.CHESS -> GameTone(Color(0xFFE9B872), Color(0xFF3A2416), Color(0xFF9A5F2C))
        GameType.LUDO -> GameTone(Color(0xFFFF7D8B), Color(0xFF3B1630), Color(0xFFB93A73))
        GameType.CARROM -> GameTone(Color(0xFFF4CF7E), Color(0xFF402210), Color(0xFFB4692A))
        GameType.POOL -> GameTone(Color(0xFF3FE0B0), Color(0xFF06302C), Color(0xFF0F8E74))
        GameType.TICTACTOE -> GameTone(Color(0xFF8FA8FF), Color(0xFF1B1F4C), Color(0xFF4D5BD6))
    }

class ArenaFonts(val display: FontFamily, val text: FontFamily)

val LocalFonts = staticCompositionLocalOf { ArenaFonts(FontFamily.Default, FontFamily.Default) }

@Composable
fun ArenaTheme(fonts: ArenaFonts, content: @Composable () -> Unit) {
    val d = TextStyle(fontFamily = fonts.display, fontWeight = FontWeight.Black, letterSpacing = (-0.02).em)
    val t = TextStyle(fontFamily = fonts.text)
    val type = Typography(
        displaySmall = d.copy(fontSize = 34.sp, lineHeight = 36.sp),
        headlineMedium = d.copy(fontSize = 26.sp, lineHeight = 30.sp),
        headlineSmall = d.copy(fontSize = 21.sp, lineHeight = 25.sp),
        titleLarge = d.copy(fontSize = 18.sp, lineHeight = 22.sp, letterSpacing = (-0.01).em),
        titleMedium = d.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 19.sp, letterSpacing = 0.em),
        titleSmall = d.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.em),
        bodyLarge = t.copy(fontSize = 15.sp, lineHeight = 22.sp),
        bodyMedium = t.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
        bodySmall = t.copy(fontSize = 12.sp, lineHeight = 16.sp),
        labelLarge = d.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 18.sp, letterSpacing = 0.em),
        labelMedium = t.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 15.sp),
        labelSmall = t.copy(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp),
    )
    val colors = darkColorScheme(
        primary = Arena.Emerald, onPrimary = Arena.OnAccent, primaryContainer = Arena.EmeraldDeep, onPrimaryContainer = Arena.Text,
        secondary = Arena.Brass, onSecondary = Color(0xFF2B1D00), background = Arena.Ink, onBackground = Arena.Text,
        surface = Arena.Floor, onSurface = Arena.Text, surfaceVariant = Arena.Panel, onSurfaceVariant = Arena.Muted,
        surfaceContainer = Arena.Panel, surfaceContainerHigh = Arena.PanelHigh, outline = Arena.Line, error = Arena.Coral, onError = Color(0xFF2B0503),
    )
    CompositionLocalProvider(LocalFonts provides fonts) { MaterialTheme(colors, typography = type) { CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Arena.Text, content = content) } }
}
