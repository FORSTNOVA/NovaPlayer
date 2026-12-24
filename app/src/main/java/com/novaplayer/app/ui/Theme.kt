package com.novaplayer.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Day = lightColorScheme(
    primary = Color(0xFF006B59),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFBEF3DE),
    onPrimaryContainer = Color(0xFF00483C),
    secondary = Color(0xFF40645E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5F3E9),
    onSecondaryContainer = Color(0xFF005544),
    tertiary = Color(0xFF995315),
    background = Color(0xFFFAFCFB),
    onBackground = Color(0xFF122923),
    surface = Color(0xFFFAFCFB),
    onSurface = Color(0xFF122923),
    surfaceVariant = Color(0xFFEBF1EF),
    onSurfaceVariant = Color(0xFF526560),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF1F6F4),
    surfaceContainer = Color(0xFFEBF2EF),
    surfaceContainerHigh = Color(0xFFE5EEEB),
    surfaceContainerHighest = Color(0xFFDDE8E4),
    outline = Color(0xFF738881),
    outlineVariant = Color(0xFFD9E4DF),
    inverseSurface = Color(0xFF153A34),
    inverseOnSurface = Color.White,
    inversePrimary = Color(0xFF9DEAD4),
)

private val Night = darkColorScheme(
    primary = Color(0xFF80E5C3),
    onPrimary = Color(0xFF00382C),
    primaryContainer = Color(0xFF115546),
    onPrimaryContainer = Color(0xFFBBFAE4),
    secondary = Color(0xFFADD1C6),
    onSecondary = Color(0xFF163830),
    secondaryContainer = Color(0xFF204C42),
    onSecondaryContainer = Color(0xFFA9F5D8),
    tertiary = Color(0xFFFFBE82),
    background = Color(0xFF0D1615),
    onBackground = Color(0xFFEBF4F0),
    surface = Color(0xFF0D1615),
    onSurface = Color(0xFFEBF4F0),
    surfaceVariant = Color(0xFF243430),
    onSurfaceVariant = Color(0xFFB2C5BE),
    surfaceContainerLowest = Color(0xFF091211),
    surfaceContainerLow = Color(0xFF14211F),
    surfaceContainer = Color(0xFF192925),
    surfaceContainerHigh = Color(0xFF213530),
    surfaceContainerHighest = Color(0xFF30443E),
    outline = Color(0xFF8DACA0),
    outlineVariant = Color(0xFF30403C),
    inverseSurface = Color(0xFFC8F4E4),
    inverseOnSurface = Color(0xFF0E332A),
    inversePrimary = Color(0xFF006450),
)

@Composable
fun NovaPlayerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = if (darkTheme) Night else Day, content = content)
}
