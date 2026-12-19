package com.netfusionmax.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgObsidian = Color(0xFF070B14)
val BgSurface = Color(0xFF0E1526)
val BgCard = Color(0xFF131C31)
val BgCardAlt = Color(0xFF18233C)
val BorderSubtle = Color(0xFF23304C)
val NeonCyan = Color(0xFF00F5D4)
val NeonBlue = Color(0xFF00B4FF)
val NeonGreen = Color(0xFF00FF88)
val NeonAmber = Color(0xFFFFBE0B)
val NeonCoral = Color(0xFFF43F5E)
val TextPrimary = Color(0xFFF1F5F9)
val TextMuted = Color(0xFF8B9BB4)

private val NetFusionColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = Color(0xFF03181A),
    secondary = NeonBlue,
    onSecondary = Color.White,
    tertiary = NeonGreen,
    background = BgObsidian,
    onBackground = TextPrimary,
    surface = BgSurface,
    onSurface = TextPrimary,
    surfaceVariant = BgCard,
    onSurfaceVariant = TextMuted,
    outline = BorderSubtle,
    error = NeonCoral
)

@Composable
fun NetFusionMaxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NetFusionColorScheme,
        content = content
    )
}
