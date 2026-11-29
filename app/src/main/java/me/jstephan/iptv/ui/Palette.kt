package me.jstephan.iptv.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The icon's colours: very dark indigo backgrounds, violet for actions, progress and selection. */
object Palette {
    val Background = Color(0xFF0E0B1F)
    val Surface = Color(0xFF1A1533)
    val SurfaceHigh = Color(0xFF261F47)
    val Accent = Color(0xFF8B5CF6)
    val AccentSoft = Color(0xFFC4B5FD)
    val Text = Color(0xFFF4F2FF)
    val TextDim = Color(0xFFA9A3C7)
}

private val colors = darkColorScheme(
    primary = Palette.Accent,
    onPrimary = Color.White,
    secondary = Palette.AccentSoft,
    onSecondary = Palette.Background,
    background = Palette.Background,
    onBackground = Palette.Text,
    surface = Palette.Surface,
    onSurface = Palette.Text,
    surfaceVariant = Palette.SurfaceHigh,
    onSurfaceVariant = Palette.TextDim,
    secondaryContainer = Palette.SurfaceHigh,
    onSecondaryContainer = Palette.Text,
)

@Composable
fun IptvTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}
