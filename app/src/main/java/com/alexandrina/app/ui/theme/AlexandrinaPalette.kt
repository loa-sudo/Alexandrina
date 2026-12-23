package com.alexandrina.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class AlexandrinaPalette(
    val id: String,
    val name: String,
    val description: String,
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val outline: Color,
    val accent: Color,
    val onAccent: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val navIndicator: Color,
    val playBadgeBg: Color,
    val playBadgeIcon: Color,
    val progressBadgeBg: Color,
    val progressBadgeText: Color,
) {
    fun toColorScheme(): ColorScheme {
        return if (isDark) {
            darkColorScheme(
                primary = accent,
                onPrimary = onAccent,
                primaryContainer = accentContainer,
                onPrimaryContainer = onAccentContainer,
                secondary = accent,
                onSecondary = onAccent,
                secondaryContainer = navIndicator,
                onSecondaryContainer = textPrimary,
                background = background,
                onBackground = textPrimary,
                surface = surface,
                onSurface = textPrimary,
                surfaceVariant = surfaceVariant,
                onSurfaceVariant = textSecondary,
                outline = outline,
                outlineVariant = outline.copy(alpha = 0.6f),
                error = danger,
                onError = Color.White
            )
        } else {
            lightColorScheme(
                primary = accent,
                onPrimary = onAccent,
                primaryContainer = accentContainer,
                onPrimaryContainer = onAccentContainer,
                secondary = accent,
                onSecondary = onAccent,
                secondaryContainer = navIndicator,
                onSecondaryContainer = textPrimary,
                background = background,
                onBackground = textPrimary,
                surface = surface,
                onSurface = textPrimary,
                surfaceVariant = surfaceVariant,
                onSurfaceVariant = textSecondary,
                outline = outline,
                outlineVariant = outline.copy(alpha = 0.6f),
                error = danger,
                onError = Color.White
            )
        }
    }
}

object AlexandrinaPalettes {
    const val DEFAULT_ID = "editorial_wine_light"

    // 1. Default exact user palette: Rojo Vino #9F1239 / Crema Hueso #FAF9F6 / Tinta Oscura #1C1917
    val EditorialWineLight = AlexandrinaPalette(
        id = "editorial_wine_light",
        name = "Editorial Vino",
        description = "Crema hueso, tinta oscura y rojo vino (predeterminada)",
        isDark = false,
        background = Color(0xFFFAF9F6),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFF2EFE9),
        textPrimary = Color(0xFF1C1917),
        textSecondary = Color(0xFF57534E),
        outline = Color(0xFFDDD8CE),
        accent = Color(0xFF9F1239),
        onAccent = Color(0xFFFFFFFF),
        accentContainer = Color(0xFFFCE7EE),
        onAccentContainer = Color(0xFF5F0A22),
        success = Color(0xFF166534),
        warning = Color(0xFF92400E),
        danger = Color(0xFFB91C1C),
        navIndicator = Color(0xFFF8DCE5),
        playBadgeBg = Color(0xF59F1239),
        playBadgeIcon = Color(0xFFFFFFFF),
        progressBadgeBg = Color(0xF2FAF9F6),
        progressBadgeText = Color(0xFF1C1917),
    )

    val WineNight = AlexandrinaPalette(
        id = "wine_night",
        name = "Vino Nocturno",
        description = "Oscuro cálido con acento rojo vino luminoso",
        isDark = true,
        background = Color(0xFF121010),
        surface = Color(0xFF1C1918),
        surfaceVariant = Color(0xFF282322),
        textPrimary = Color(0xFFF5F3EF),
        textSecondary = Color(0xFFB0AAA4),
        outline = Color(0xFF3A3432),
        accent = Color(0xFFFB7185),
        onAccent = Color(0xFF3A0716),
        accentContainer = Color(0xFF4C1022),
        onAccentContainer = Color(0xFFFFE4E6),
        success = Color(0xFF4ADE80),
        warning = Color(0xFFFBBF24),
        danger = Color(0xFFF87171),
        navIndicator = Color(0xFF4C1022),
        playBadgeBg = Color(0xF0FB7185),
        playBadgeIcon = Color(0xFF1C1917),
        progressBadgeBg = Color(0xEBFAF9F6),
        progressBadgeText = Color(0xFF1C1917),
    )

    // Matches user's reference reading app screenshot
    val OledLavender = AlexandrinaPalette(
        id = "oled_lavender",
        name = "Noche Lavanda",
        description = "Negro puro OLED estilo tu captura de lectura",
        isDark = true,
        background = Color(0xFF09090B),
        surface = Color(0xFF16161A),
        surfaceVariant = Color(0xFF222228),
        textPrimary = Color(0xFFF4F4F5),
        textSecondary = Color(0xFFA1A1AA),
        outline = Color(0xFF2E2E36),
        accent = Color(0xFFD8B4FE),
        onAccent = Color(0xFF1E102B),
        accentContainer = Color(0xFF352447),
        onAccentContainer = Color(0xFFF3E8FF),
        success = Color(0xFF6EE7B7),
        warning = Color(0xFFFCD34D),
        danger = Color(0xFFFCA5A5),
        navIndicator = Color(0xFFE9D5FF),
        playBadgeBg = Color(0xF0E9D5FF),
        playBadgeIcon = Color(0xFF18181B),
        progressBadgeBg = Color(0xF2FFFFFF),
        progressBadgeText = Color(0xFF18181B),
    )

    val SepiaLibrary = AlexandrinaPalette(
        id = "sepia_library",
        name = "Sepia Alejandría",
        description = "Pergamino cálido ideal para sesiones largas",
        isDark = false,
        background = Color(0xFFF4EAD5),
        surface = Color(0xFFFAF2E2),
        surfaceVariant = Color(0xFFEADBC0),
        textPrimary = Color(0xFF291F16),
        textSecondary = Color(0xFF5D4B3A),
        outline = Color(0xFFD2BE9C),
        accent = Color(0xFF8C2D19),
        onAccent = Color(0xFFFFF8F2),
        accentContainer = Color(0xFFF2D6CE),
        onAccentContainer = Color(0xFF4F170B),
        success = Color(0xFF275D44),
        warning = Color(0xFF854D0E),
        danger = Color(0xFF991B1B),
        navIndicator = Color(0xFFEACBC1),
        playBadgeBg = Color(0xF28C2D19),
        playBadgeIcon = Color(0xFFFFF8F2),
        progressBadgeBg = Color(0xF2FAF2E2),
        progressBadgeText = Color(0xFF291F16),
    )

    val PapyrusForest = AlexandrinaPalette(
        id = "papyrus_forest",
        name = "Bosque Papiro",
        description = "Verde suave sereno de bajo cansancio visual",
        isDark = false,
        background = Color(0xFFF4F7F4),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFE7EFE8),
        textPrimary = Color(0xFF18221D),
        textSecondary = Color(0xFF495B52),
        outline = Color(0xFFCEDAD0),
        accent = Color(0xFF1F5E4B),
        onAccent = Color(0xFFFFFFFF),
        accentContainer = Color(0xFFD4EAE2),
        onAccentContainer = Color(0xFF0E3529),
        success = Color(0xFF15803D),
        warning = Color(0xFF92400E),
        danger = Color(0xFFB91C1C),
        navIndicator = Color(0xFFCDE5DC),
        playBadgeBg = Color(0xF21F5E4B),
        playBadgeIcon = Color(0xFFFFFFFF),
        progressBadgeBg = Color(0xF2F4F7F4),
        progressBadgeText = Color(0xFF18221D),
    )

    val InkIndigo = AlexandrinaPalette(
        id = "ink_indigo",
        name = "Tinta & Índigo",
        description = "Blanco frío limpio con azul tinta clásico",
        isDark = false,
        background = Color(0xFFF6F8FB),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFEAEFF6),
        textPrimary = Color(0xFF171C26),
        textSecondary = Color(0xFF4E5768),
        outline = Color(0xFFD1D9E6),
        accent = Color(0xFF284B7E),
        onAccent = Color(0xFFFFFFFF),
        accentContainer = Color(0xFFDCE6F4),
        onAccentContainer = Color(0xFF142A4A),
        success = Color(0xFF166534),
        warning = Color(0xFF92400E),
        danger = Color(0xFFB91C1C),
        navIndicator = Color(0xFFD3E0F2),
        playBadgeBg = Color(0xF2284B7E),
        playBadgeIcon = Color(0xFFFFFFFF),
        progressBadgeBg = Color(0xF2F6F8FB),
        progressBadgeText = Color(0xFF171C26),
    )

    val CharcoalAmber = AlexandrinaPalette(
        id = "charcoal_amber",
        name = "Carbón & Ámbar",
        description = "Oscuro de lectura nocturna con tonos cálidos",
        isDark = true,
        background = Color(0xFF161412),
        surface = Color(0xFF211D1A),
        surfaceVariant = Color(0xFF2E2824),
        textPrimary = Color(0xFFF0EAE1),
        textSecondary = Color(0xFFB5ABA0),
        outline = Color(0xFF433B34),
        accent = Color(0xFFF59E0B),
        onAccent = Color(0xFF291803),
        accentContainer = Color(0xFF452C07),
        onAccentContainer = Color(0xFFFEF3C7),
        success = Color(0xFF4ADE80),
        warning = Color(0xFFFBBF24),
        danger = Color(0xFFF87171),
        navIndicator = Color(0xFF4A310B),
        playBadgeBg = Color(0xF2F59E0B),
        playBadgeIcon = Color(0xFF1C1917),
        progressBadgeBg = Color(0xF2F0EAE1),
        progressBadgeText = Color(0xFF1C1917),
    )

    val all: List<AlexandrinaPalette> = listOf(
        EditorialWineLight,
        WineNight,
        OledLavender,
        SepiaLibrary,
        PapyrusForest,
        InkIndigo,
        CharcoalAmber
    )

    fun byId(id: String): AlexandrinaPalette {
        return all.firstOrNull { it.id == id } ?: EditorialWineLight
    }
}
