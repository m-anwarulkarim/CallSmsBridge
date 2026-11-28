package com.bridge.callcontrol.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgObsidian = Color(0xFF070B14)
val CardDark = Color(0xFF0F172A)
val CardElevated = Color(0xFF162033)
val BorderSubtle = Color(0xFF1E293B)
val BorderGlass = Color(0xFF2B3B55)
val EmeraldGlow = Color(0xFF10B981)
val EmeraldBright = Color(0xFF34D399)
val EmeraldDeep = Color(0xFF052E24)
val TextPrimary = Color(0xFFF8FAFC)
val TextSecondary = Color(0xFF94A3B8)
val AmberWarning = Color(0xFFF59E0B)
val RedOffline = Color(0xFFEF4444)
val CyanAccent = Color(0xFF38BDF8)

private val DarkBridgeColors = darkColorScheme(
    primary = EmeraldGlow,
    onPrimary = Color(0xFF022C22),
    background = BgObsidian,
    surface = CardDark,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    outline = BorderSubtle
)

@Composable
fun CallSmsBridgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkBridgeColors,
        content = content
    )
}
