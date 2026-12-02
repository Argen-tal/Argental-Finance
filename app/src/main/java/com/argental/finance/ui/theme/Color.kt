package com.argental.finance.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Light Palette — Minimalist Institutional Neutral & Forest Slate
val LightBackground = Color(0xFFF7F8FA)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFEEF1F5)
val LightPrimary = Color(0xFF0F5132)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFFD8EFE2)
val LightOnPrimaryContainer = Color(0xFF082E1C)
val LightSecondary = Color(0xFF475569)
val LightOnSecondary = Color(0xFFFFFFFF)
val LightSecondaryContainer = Color(0xFFE2E8F0)
val LightOnSecondaryContainer = Color(0xFF1E293B)
val LightOnBackground = Color(0xFF111827)
val LightOnSurface = Color(0xFF111827)
val LightOnSurfaceVariant = Color(0xFF5B6472)
val LightOutline = Color(0xFFD0D7DE)
val LightOutlineVariant = Color(0xFFE5E9F0)
val LightError = Color(0xFFB42318)
val LightOnError = Color(0xFFFFFFFF)

// Dark Palette — Deep Obsidian & Muted Sage
val DarkBackground = Color(0xFF0D1117)
val DarkSurface = Color(0xFF161B22)
val DarkSurfaceVariant = Color(0xFF21262D)
val DarkPrimary = Color(0xFF52B788)
val DarkOnPrimary = Color(0xFF052E1B)
val DarkPrimaryContainer = Color(0xFF14452F)
val DarkOnPrimaryContainer = Color(0xFFD0F0DF)
val DarkSecondary = Color(0xFF94A3B8)
val DarkOnSecondary = Color(0xFF0F172A)
val DarkSecondaryContainer = Color(0xFF28313D)
val DarkOnSecondaryContainer = Color(0xFFE2E8F0)
val DarkOnBackground = Color(0xFFF0F3F6)
val DarkOnSurface = Color(0xFFF0F3F6)
val DarkOnSurfaceVariant = Color(0xFF8B949E)
val DarkOutline = Color(0xFF30363D)
val DarkOutlineVariant = Color(0xFF242A32)
val DarkError = Color(0xFFF07167)
val DarkOnError = Color(0xFF3B0906)

val ArgentalLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = LightError,
    onError = LightOnError
)

val ArgentalDarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = DarkError,
    onError = DarkOnError
)

data class FinancialSemanticColors(
    val positive: Color,
    val negative: Color,
    val caution: Color,
    val neutralMuted: Color
)

val LightFinancialSemanticColors = FinancialSemanticColors(
    positive = Color(0xFF0F6A42),
    negative = Color(0xFFB42318),
    caution = Color(0xFFB45309),
    neutralMuted = Color(0xFF64748B)
)

val DarkFinancialSemanticColors = FinancialSemanticColors(
    positive = Color(0xFF52B788),
    negative = Color(0xFFF07167),
    caution = Color(0xFFE09F3E),
    neutralMuted = Color(0xFF94A3B8)
)
