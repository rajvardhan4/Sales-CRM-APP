package com.salespipeline.dialer.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The app's own colours: green like a call button, on calm grey-green. */
private val Light = lightColorScheme(
    primary = Color(0xFF0B6B57), onPrimary = Color.White, primaryContainer = Color(0xFFCFEBE2), onPrimaryContainer = Color(0xFF07493B),
    background = Color(0xFFF2F5F2), onBackground = Color(0xFF17201D), surface = Color.White, onSurface = Color(0xFF17201D),
    surfaceVariant = Color(0xFFE4EAE5), onSurfaceVariant = Color(0xFF55605B), outline = Color(0xFF7C8983), outlineVariant = Color(0xFFD6DDD8),
    tertiary = Color(0xFF2F7D32), tertiaryContainer = Color(0xFFDCF1D6), onTertiaryContainer = Color(0xFF215A24),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFFBE3DF), onErrorContainer = Color(0xFF8A1C15),
    secondaryContainer = Color(0xFFFCEBC5), onSecondaryContainer = Color(0xFF6B4600), surfaceContainerHigh = Color.White,
)
private val Dark = darkColorScheme(
    primary = Color(0xFF6FD3BA), onPrimary = Color(0xFF00382C), primaryContainer = Color(0xFF134A3D), onPrimaryContainer = Color(0xFFC5F0E3),
    background = Color(0xFF0E1311), onBackground = Color(0xFFE6ECE8), surface = Color(0xFF1A211E), onSurface = Color(0xFFE6ECE8),
    surfaceVariant = Color(0xFF28312D), onSurfaceVariant = Color(0xFFA3AFA9), outline = Color(0xFF74817B), outlineVariant = Color(0xFF333D38),
    tertiary = Color(0xFF8AD48B), tertiaryContainer = Color(0xFF1C3F1F), onTertiaryContainer = Color(0xFFC6EEC3),
    error = Color(0xFFF2887E), errorContainer = Color(0xFF4C1A16), onErrorContainer = Color(0xFFFCD5D0),
    secondaryContainer = Color(0xFF473306), onSecondaryContainer = Color(0xFFFBE0A4), surfaceContainerHigh = Color(0xFF222A26),
)

val CallGreen = Color(0xFF1FA44A)

@Composable
fun DialerTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
