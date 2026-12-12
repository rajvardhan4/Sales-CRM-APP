package com.salespipeline.dialer.ui

import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Indigo for what can be tapped, amber as the spark of the logo, calm cool greys for the rest. */
private val Light = lightColorScheme(
    primary = Color(0xFF4B3BE0), onPrimary = Color.White, primaryContainer = Color(0xFFE6E3FF), onPrimaryContainer = Color(0xFF2B1FA0),
    background = Color(0xFFF4F4FA), onBackground = Color(0xFF14131F), surface = Color.White, onSurface = Color(0xFF14131F),
    surfaceVariant = Color(0xFFE9E9F2), onSurfaceVariant = Color(0xFF5F5E70), outline = Color(0xFF8D8CA0), outlineVariant = Color(0xFFE3E3EE),
    tertiary = Color(0xFF12804A), tertiaryContainer = Color(0xFFD9F4E4), onTertiaryContainer = Color(0xFF0B5C34),
    error = Color(0xFFD12C3F), errorContainer = Color(0xFFFFE3E6), onErrorContainer = Color(0xFF9E1628),
    secondaryContainer = Color(0xFFFFEBCB), onSecondaryContainer = Color(0xFF7A4600), surfaceContainerHigh = Color.White, surfaceContainer = Color.White,
)
private val Dark = darkColorScheme(
    primary = Color(0xFFA79EFF), onPrimary = Color(0xFF1B1170), primaryContainer = Color(0xFF2E2770), onPrimaryContainer = Color(0xFFDFDBFF),
    background = Color(0xFF0C0C13), onBackground = Color(0xFFECEBF5), surface = Color(0xFF181822), onSurface = Color(0xFFECEBF5),
    surfaceVariant = Color(0xFF272734), onSurfaceVariant = Color(0xFFA5A4B8), outline = Color(0xFF75748A), outlineVariant = Color(0xFF2A2A38),
    tertiary = Color(0xFF66D79B), tertiaryContainer = Color(0xFF123D28), onTertiaryContainer = Color(0xFFB4F0CF),
    error = Color(0xFFFF8591), errorContainer = Color(0xFF4C1720), onErrorContainer = Color(0xFFFFD3D7),
    secondaryContainer = Color(0xFF45300D), onSecondaryContainer = Color(0xFFFFDDA3), surfaceContainerHigh = Color(0xFF20202C), surfaceContainer = Color(0xFF20202C),
)

val CallGreen = Color(0xFF17A35B)
val Amber = Color(0xFFFFB454)

enum class ThemeMode(val label: String) { SYSTEM("Automatic"), LIGHT("Light"), DARK("Dark") }

/** Whether the app is dark right now: the user's choice, or the phone's. */
val LocalDark = staticCompositionLocalOf { false }

@Composable
fun isDark(mode: ThemeMode) = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }

@Composable
fun DialerTheme(dark: Boolean, content: @Composable () -> Unit) = CompositionLocalProvider(LocalDark provides dark) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}

/** One colour per stage, the same everywhere: list, pipeline bar, lead page. */
fun stageColor(key: String) = when (key) {
    "new" -> Color(0xFF4B8DF8); "attempted" -> Color(0xFFF0A020); "connected" -> Color(0xFF14B8B0); "qualified" -> Color(0xFF7A6BFF); "meeting_booked" -> Color(0xFFC25BE8)
    "proposal_sent" -> Color(0xFFEE5FA0); "won" -> Color(0xFF1FAF66); "lost" -> Color(0xFFE5495B); else -> Color(0xFF9291A5)
}

val ICON_COLORS = listOf(Color(0xFF6A5CFF), Color(0xFFF0823C), Color(0xFF17A35B), Color(0xFFE64E7B), Color(0xFF2B8CE6), Color(0xFFB058E0), Color(0xFF0FA3A0))
fun colorFor(text: String) = ICON_COLORS[Math.floorMod(text.hashCode(), ICON_COLORS.size)]

/** Height of the see-through tab bar: pages leave this much room at the end so nothing hides under it. */
val LocalBottomSpace = staticCompositionLocalOf { 0.dp }

/** Frosted glass: the soft colours of the background shine through, with a light edge on top. */
@Composable
fun Modifier.glass(shape: Shape = RoundedCornerShape(18.dp), solid: Boolean = false): Modifier {
    val dark = LocalDark.current
    return this.clip(shape)
        .background(if (dark) Color(0xFF1C1C2A).copy(alpha = if (solid) 0.97f else 0.72f) else Color.White.copy(alpha = if (solid) 0.96f else 0.74f))
        .border(1.dp, Brush.verticalGradient(if (dark) listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.03f)) else listOf(Color.White, Color.White.copy(alpha = 0.35f))), shape)
}

/** The app's background: calm, with two soft colour glows behind the glass. */
fun Modifier.glow(dark: Boolean): Modifier = drawBehind {
    drawRect(if (dark) Color(0xFF0C0C13) else Color(0xFFF1F0F9))
    drawCircle(Brush.radialGradient(listOf(Color(0xFF6A5CFF).copy(alpha = if (dark) 0.30f else 0.22f), Color.Transparent), Offset(size.width * 0.1f, size.height * 0.08f), size.width * 0.9f), size.width * 0.9f, Offset(size.width * 0.1f, size.height * 0.08f))
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFF8A65).copy(alpha = if (dark) 0.16f else 0.16f), Color.Transparent), Offset(size.width * 0.95f, size.height * 0.62f), size.width * 0.8f), size.width * 0.8f, Offset(size.width * 0.95f, size.height * 0.62f))
}

private val toLatin by lazy { runCatching { android.icu.text.Transliterator.getInstance("Any-Latin; Latin-ASCII") }.getOrNull() }

/** Text in Roman letters only. Hindi or Urdu script is written in English letters (the CRM's own Hinglish version replaces it later). */
private fun foreign(c: Char) = c.code in 0x0590..0x0DFF || c.code in 0xFB50..0xFEFF

/** Urdu letters that the phone's converter does not know. */
private val URDU = mapOf('ہ' to "h", 'ھ' to "h", 'ۃ' to "h", 'ں' to "n", 'ے' to "e", 'ۓ' to "e", 'ی' to "i", 'ي' to "i", 'ٹ' to "t", 'ڈ' to "d", 'ڑ' to "r", 'ک' to "k", 'گ' to "g", 'پ' to "p", 'چ' to "ch", 'ژ' to "zh", 'ۂ' to "h", 'ؤ' to "o", 'ئ' to "i", '۔' to ".", '،' to ",", '؟' to "?")

fun roman(text: String): String {
    if (text.none(::foreign)) return text
    val pre = text.map { URDU[it] ?: it.toString() }.joinToString("")
    val out = toLatin?.transliterate(pre) ?: pre
    return out.filterNot(::foreign)
}
