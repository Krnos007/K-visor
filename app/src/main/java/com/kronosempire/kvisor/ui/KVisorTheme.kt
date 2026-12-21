package com.kronosempire.kvisor.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal enum class KVisorThemeMode(val label: String) {
    SYSTEM("Seguir el sistema"),
    LIGHT("Claro"),
    DARK("Oscuro")
}

private val KVisorLightColors = lightColorScheme(
    primary = Color(0xFF4657A5),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE1E6FF),
    onPrimaryContainer = Color(0xFF17265F),
    secondary = Color(0xFF58658A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE2E7F7),
    onSecondaryContainer = Color(0xFF202B4A),
    tertiary = Color(0xFF526B86),
    background = Color(0xFFF5F6FA),
    onBackground = Color(0xFF191C27),
    surface = Color(0xFFFCFCFF),
    onSurface = Color(0xFF191C27),
    surfaceVariant = Color(0xFFE8EAF2),
    onSurfaceVariant = Color(0xFF454957),
    outline = Color(0xFF777D91),
    outlineVariant = Color(0xFFD0D4E0)
)

private val KVisorDarkColors = darkColorScheme(
    primary = Color(0xFFB6C2FF),
    onPrimary = Color(0xFF202D70),
    primaryContainer = Color(0xFF354582),
    onPrimaryContainer = Color(0xFFE0E5FF),
    secondary = Color(0xFFBEC6E8),
    onSecondary = Color(0xFF29314D),
    secondaryContainer = Color(0xFF3B4564),
    onSecondaryContainer = Color(0xFFE0E5FF),
    tertiary = Color(0xFFB7CBE5),
    background = Color(0xFF151821),
    onBackground = Color(0xFFE3E5F0),
    surface = Color(0xFF1D222D),
    onSurface = Color(0xFFE3E5F0),
    surfaceVariant = Color(0xFF303644),
    onSurfaceVariant = Color(0xFFC1C6D5),
    outline = Color(0xFF8991A5),
    outlineVariant = Color(0xFF414858)
)

private val KVisorShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
internal fun KVisorTheme(
    mode: KVisorThemeMode,
    content: @Composable () -> Unit
) {
    val dark = when (mode) {
        KVisorThemeMode.SYSTEM -> isSystemInDarkTheme()
        KVisorThemeMode.LIGHT -> false
        KVisorThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (dark) KVisorDarkColors else KVisorLightColors,
        shapes = KVisorShapes,
        content = content
    )
}
