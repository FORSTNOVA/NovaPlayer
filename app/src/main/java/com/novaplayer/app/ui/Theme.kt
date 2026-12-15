package com.novaplayer.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Accent = Color(0xFF006562)
private val AccentDim = Color(0xFF71F1DC)

private val DarkColors = darkColorScheme(
    primary = AccentDim,
    onPrimary = Color(0xFF103A33),
    secondary = AccentDim,
    background = Color(0xFF081325),
    onBackground = Color(0xFFE6EEEA),
    surface = Color(0xFF101E34),
    onSurface = Color(0xFFE6EEEA),
    surfaceVariant = Color(0xFF29332F),
    onSurfaceVariant = Color(0xFFC0D5E6),
    primaryContainer = Color(0xFF234B41),
    onPrimaryContainer = Color(0xFFB8EDDD),
    outline = Color(0xFF53665D),
    outlineVariant = Color(0xFF303D36),
    error = Color(0xFFFF6B6B),
)

private val LightColors = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    secondary = Color(0xFF5D746B),
    background = Color(0xFFEEF7FF),
    onBackground = Color(0xFF0B2540),
    surface = Color.White,
    onSurface = Color(0xFF0B2540),
    surfaceVariant = Color(0xFFEBF0ED),
    onSurfaceVariant = Color(0xFF40556A),
    primaryContainer = Color(0xFFE0F0E9),
    onPrimaryContainer = Color(0xFF205B50),
    outline = Color(0xFF84958B),
    outlineVariant = Color(0xFFDDE5DF),
)

@Composable
fun NovaPlayerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = { GlassScene(darkTheme, content) }
    )
}
