package com.yucheb.shutterrelay.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Typography

private val NikonYellow = Color(0xFFFDE804)
private val Ink = Color(0xFF0E0E0F)
private val Surface = Color(0xFF171718)
private val SurfaceVariant = Color(0xFF232326)
private val TextPrimary = Color(0xFFEDEDED)
private val Muted = Color(0xFF9A9A9F)
private val Danger = Color(0xFFFF6B6B)

private val Colors = darkColorScheme(
    primary = NikonYellow,
    onPrimary = Color(0xFF1A1A00),
    primaryContainer = Color(0xFF3A3600),
    onPrimaryContainer = NikonYellow,
    secondary = Muted,
    onSecondary = Ink,
    background = Ink,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceVariant,
    onSurfaceVariant = Muted,
    outline = Color(0xFF3A3A3E),
    error = Danger,
    onError = Ink,
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp),
    bodyMedium = TextStyle(fontSize = 13.sp),
    bodySmall = TextStyle(fontSize = 11.sp),
    labelSmall = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun ShutterRelayTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = AppTypography, content = content)
}
