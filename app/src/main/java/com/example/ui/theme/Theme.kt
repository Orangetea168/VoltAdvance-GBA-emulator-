package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

val LocalConsolePalette = staticCompositionLocalOf { ConsolePalettes.AtomicIndigoTheme }

@Composable
fun VoltAdvanceTheme(
    palette: ConsolePalette = ConsolePalettes.AtomicIndigoTheme,
    content: @Composable () -> Unit
) {
    val colorScheme = darkColorScheme(
        primary = palette.primary,
        onPrimary = ChalkText,
        primaryContainer = palette.primaryContainer,
        onPrimaryContainer = palette.primaryLight,
        secondary = palette.accent,
        onSecondary = palette.shellMid,
        tertiary = PowerEmerald,
        onTertiary = palette.shellMid,
        background = palette.shellMid,
        onBackground = ChalkText,
        surface = palette.surface,
        onSurface = ChalkText,
        surfaceVariant = palette.surfaceVariant,
        onSurfaceVariant = MutedSlate,
        outline = palette.border,
        error = CoralAlert,
        onError = ChalkText
    )

    CompositionLocalProvider(LocalConsolePalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VoltTypography,
            content = content
        )
    }
}
