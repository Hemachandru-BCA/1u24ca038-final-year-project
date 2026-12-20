package com.studycompanion.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF82B1FF),
    onPrimary = Color(0xFF002D6A),
    primaryContainer = Color(0xFF0D47A1),
    onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFF80CBC4),
    onSecondary = Color(0xFF003731),
    tertiary = Color(0xFFFFD54F),
    background = Color(0xFF0F131A),
    onBackground = Color(0xFFE6E9F0),
    surface = Color(0xFF171C26),
    onSurface = Color(0xFFE6E9F0),
    surfaceVariant = Color(0xFF222938),
    onSurfaceVariant = Color(0xFFB8C2D4),
    error = Color(0xFFFF5252),
    onError = Color(0xFF3E0000),
    errorContainer = Color(0xFFB71C1C),
    onErrorContainer = Color(0xFFFFEBEE)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF1565C0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E3FF),
    onPrimaryContainer = Color(0xFF001B3E),
    secondary = Color(0xFF00695C),
    onSecondary = Color.White,
    tertiary = Color(0xFFEF6C00),
    background = Color(0xFFF6F8FC),
    onBackground = Color(0xFF111827),
    surface = Color.White,
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE8EEF7),
    onSurfaceVariant = Color(0xFF374151),
    error = Color(0xFFD32F2F),
    onError = Color.White,
    errorContainer = Color(0xFFFFCDD2),
    onErrorContainer = Color(0xFF7F0000)
)

/**
 * WCAG AAA High-Contrast palette (#000000 bg, #FFD600 primary) ready for accessibility mode.
 */
private val HighContrastColorScheme = darkColorScheme(
    primary = Color(0xFFFFD600),
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFFFFD600),
    onPrimaryContainer = Color(0xFF000000),
    secondary = Color(0xFF00E5FF),
    onSecondary = Color(0xFF000000),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF1A1A1A),
    onSurfaceVariant = Color(0xFFFFD600),
    error = Color(0xFFFF1744),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFD50000),
    onErrorContainer = Color(0xFFFFFFFF)
)

@Composable
fun StudyCompanionTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    highContrast: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        highContrast -> HighContrastColorScheme
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
