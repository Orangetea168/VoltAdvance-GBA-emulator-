package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// VoltAdvance Translucent Atomic-Indigo & Obsidian Hardware Palette
val ObsidianBg = Color(0xFF0A0B11)
val ShellSurface = Color(0xFF131521)
val ShellSurfaceVariant = Color(0xFF1B1E2F)
val ShellBorder = Color(0xFF2B304A)
val BezelBlack = Color(0xFF07080D)

val AtomicIndigo = Color(0xFF6A5BFF)
val AtomicIndigoLight = Color(0xFF9387FF)
val AtomicIndigoContainer = Color(0xFF262052)

val CyberCyan = Color(0xFF39D5FF)
val PowerEmerald = Color(0xFF2EE68B)
val TacticalAmber = Color(0xFFFFB84D)
val CoralAlert = Color(0xFFFF5C77)

val ChalkText = Color(0xFFF3F5FC)
val MutedSlate = Color(0xFF969EB8)
val SubtleLabel = Color(0xFF6B738F)

data class ConsolePalette(
    val id: String,
    val label: String,
    val swatch: Color,
    val shellTop: Color,
    val shellMid: Color,
    val shellBottom: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val border: Color,
    val primary: Color,
    val primaryLight: Color,
    val primaryContainer: Color,
    val accent: Color,
    val dpadBase: Color,
    val dpadWell: Color,
    val dpadGlow: Color,
    val buttonATop: Color,
    val buttonABottom: Color,
    val buttonBTop: Color,
    val buttonBBottom: Color,
    val pillColor: Color
)

object ConsolePalettes {
    val AtomicIndigoTheme = ConsolePalette(
        id = "atomic_indigo",
        label = "Indigo",
        swatch = Color(0xFF6A5BFF),
        shellTop = Color(0xFF16132B),
        shellMid = Color(0xFF0A0B11),
        shellBottom = Color(0xFF090A10),
        surface = Color(0xFF131521),
        surfaceVariant = Color(0xFF1B1E2F),
        border = Color(0xFF2B304A),
        primary = Color(0xFF6A5BFF),
        primaryLight = Color(0xFF9387FF),
        primaryContainer = Color(0xFF262052),
        accent = Color(0xFF39D5FF),
        dpadBase = Color(0xFF252940),
        dpadWell = Color(0xFF0A0B12),
        dpadGlow = Color(0xFF9387FF),
        buttonATop = Color(0xFF4A3FFF),
        buttonABottom = Color(0xFF2B2280),
        buttonBTop = Color(0xFF3A3566),
        buttonBBottom = Color(0xFF211E3D),
        pillColor = Color(0xFF23273D)
    )

    val MidnightObsidianTheme = ConsolePalette(
        id = "midnight_obsidian",
        label = "Obsidian",
        swatch = Color(0xFF7D8AA8),
        shellTop = Color(0xFF181B22),
        shellMid = Color(0xFF0B0C10),
        shellBottom = Color(0xFF07080A),
        surface = Color(0xFF14161D),
        surfaceVariant = Color(0xFF1D202A),
        border = Color(0xFF303645),
        primary = Color(0xFF7D8AA8),
        primaryLight = Color(0xFFB5C1DC),
        primaryContainer = Color(0xFF252B38),
        accent = Color(0xFF2EE68B),
        dpadBase = Color(0xFF282D38),
        dpadWell = Color(0xFF0B0C10),
        dpadGlow = Color(0xFF2EE68B),
        buttonATop = Color(0xFF475063),
        buttonABottom = Color(0xFF252A36),
        buttonBTop = Color(0xFF3A4150),
        buttonBBottom = Color(0xFF1E222B),
        pillColor = Color(0xFF262A34)
    )

    val GlacierIceTheme = ConsolePalette(
        id = "glacier_ice",
        label = "Glacier",
        swatch = Color(0xFF29B6F6),
        shellTop = Color(0xFF102538),
        shellMid = Color(0xFF08111A),
        shellBottom = Color(0xFF060C14),
        surface = Color(0xFF0F1B29),
        surfaceVariant = Color(0xFF16283B),
        border = Color(0xFF254563),
        primary = Color(0xFF29B6F6),
        primaryLight = Color(0xFF7AD9FF),
        primaryContainer = Color(0xFF123652),
        accent = Color(0xFF69F0AE),
        dpadBase = Color(0xFF1D354D),
        dpadWell = Color(0xFF08111A),
        dpadGlow = Color(0xFF7AD9FF),
        buttonATop = Color(0xFF1E9AD6),
        buttonABottom = Color(0xFF0E5278),
        buttonBTop = Color(0xFF215273),
        buttonBBottom = Color(0xFF122F45),
        pillColor = Color(0xFF193045)
    )

    val CrimsonFlameTheme = ConsolePalette(
        id = "crimson_flame",
        label = "Crimson",
        swatch = Color(0xFFF2445C),
        shellTop = Color(0xFF2B1018),
        shellMid = Color(0xFF11080B),
        shellBottom = Color(0xFF0B0608),
        surface = Color(0xFF1D1015),
        surfaceVariant = Color(0xFF2A161E),
        border = Color(0xFF4D2634),
        primary = Color(0xFFF2445C),
        primaryLight = Color(0xFFFF8294),
        primaryContainer = Color(0xFF4D1623),
        accent = Color(0xFFFFB84D),
        dpadBase = Color(0xFF3A1E28),
        dpadWell = Color(0xFF12080C),
        dpadGlow = Color(0xFFFF8294),
        buttonATop = Color(0xFFD92B45),
        buttonABottom = Color(0xFF7A1426),
        buttonBTop = Color(0xFF6B2838),
        buttonBBottom = Color(0xFF3B131E),
        pillColor = Color(0xFF361C25)
    )

    val EmeraldPulseTheme = ConsolePalette(
        id = "emerald_pulse",
        label = "Emerald",
        swatch = Color(0xFF1FD17A),
        shellTop = Color(0xFF0E291F),
        shellMid = Color(0xFF08120E),
        shellBottom = Color(0xFF060C09),
        surface = Color(0xFF0F1E18),
        surfaceVariant = Color(0xFF162C23),
        border = Color(0xFF244D3C),
        primary = Color(0xFF1FD17A),
        primaryLight = Color(0xFF70F0B0),
        primaryContainer = Color(0xFF12402C),
        accent = Color(0xFF39D5FF),
        dpadBase = Color(0xFF1B3A2D),
        dpadWell = Color(0xFF08120E),
        dpadGlow = Color(0xFF70F0B0),
        buttonATop = Color(0xFF17A862),
        buttonABottom = Color(0xFF0B5C35),
        buttonBTop = Color(0xFF1E523B),
        buttonBBottom = Color(0xFF0F2E20),
        pillColor = Color(0xFF183629)
    )

    val SolarGoldTheme = ConsolePalette(
        id = "solar_gold",
        label = "Solar",
        swatch = Color(0xFFF5A623),
        shellTop = Color(0xFF291E0D),
        shellMid = Color(0xFF110D07),
        shellBottom = Color(0xFF0B0905),
        surface = Color(0xFF1C160E),
        surfaceVariant = Color(0xFF292013),
        border = Color(0xFF4C3A20),
        primary = Color(0xFFF5A623),
        primaryLight = Color(0xFFFFD073),
        primaryContainer = Color(0xFF4A3310),
        accent = Color(0xFF39D5FF),
        dpadBase = Color(0xFF382C1A),
        dpadWell = Color(0xFF120E07),
        dpadGlow = Color(0xFFFFD073),
        buttonATop = Color(0xFFD98E16),
        buttonABottom = Color(0xFF7A4E09),
        buttonBTop = Color(0xFF694B1D),
        buttonBBottom = Color(0xFF3B290E),
        pillColor = Color(0xFF332817)
    )

    val all: List<ConsolePalette> = listOf(
        AtomicIndigoTheme,
        MidnightObsidianTheme,
        GlacierIceTheme,
        CrimsonFlameTheme,
        EmeraldPulseTheme,
        SolarGoldTheme
    )

    fun byId(id: String): ConsolePalette = all.firstOrNull { it.id == id } ?: AtomicIndigoTheme
}
