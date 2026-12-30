package com.netprobe.usb.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Slate950 = Color(0xFF090E1A)
val Slate900 = Color(0xFF111827)
val Slate800 = Color(0xFF1E293B)
val Slate700 = Color(0xFF334155)
val Slate400 = Color(0xFF94A3B8)
val Slate200 = Color(0xFFE2E8F0)

val Sky400 = Color(0xFF38BDF8)
val Sky500 = Color(0xFF0EA5E9)
val Emerald400 = Color(0xFF34D399)
val Emerald500 = Color(0xFF10B981)
val Amber400 = Color(0xFFFBBF24)
val Rose400 = Color(0xFFFB7185)
val Violet400 = Color(0xFFA78BFA)

private val NetOpsDarkColorScheme = darkColorScheme(
    primary = Sky400,
    onPrimary = Color(0xFF062030),
    primaryContainer = Color(0xFF0C3650),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = Emerald400,
    onSecondary = Color(0xFF052E1E),
    secondaryContainer = Color(0xFF064E3B),
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = Violet400,
    background = Slate950,
    onBackground = Slate200,
    surface = Slate900,
    onSurface = Slate200,
    surfaceVariant = Slate800,
    onSurfaceVariant = Slate400,
    outline = Slate700,
    error = Rose400,
    onError = Color(0xFF3B0A14)
)

@Composable
fun NetProbeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NetOpsDarkColorScheme,
        content = content
    )
}
