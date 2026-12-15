package com.hebigat.radio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val HebigatDarkColorScheme = darkColorScheme(
    primary = SignalTeal,
    onPrimary = Obsidian,
    secondary = WarmAmber,
    onSecondary = Obsidian,
    tertiary = BitPerfectGreen,
    background = Obsidian,
    onBackground = MistWhite,
    surface = CharcoalSurface,
    onSurface = MistWhite,
    surfaceVariant = SlateVariant,
    onSurfaceVariant = MutedSlate
)

@Composable
fun HebigatTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = HebigatDarkColorScheme,
        typography = HebigatTypography,
        content = content
    )
}
