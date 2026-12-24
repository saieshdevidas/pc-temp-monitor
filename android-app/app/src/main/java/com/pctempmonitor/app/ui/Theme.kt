package com.pctempmonitor.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4CE0B3),
    secondary = Color(0xFF6BB2FF),
    tertiary = Color(0xFFFFB443),
    background = Color(0xFF0A0C10),
    surface = Color(0xFF141821),
    surfaceVariant = Color(0xFF1E2433),
    onPrimary = Color(0xFF042117),
    onBackground = Color(0xFFF1F5FB),
    onSurface = Color(0xFFF1F5FB),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF252D3F),
    error = Color(0xFFFF5C5C),
    errorContainer = Color(0xFF3A181B),
    onErrorContainer = Color(0xFFFFB4B4)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F766E),
    secondary = Color(0xFF1D4ED8),
    tertiary = Color(0xFFB45309),
    background = Color(0xFFF2F5FA),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE6ECF5),
    onPrimary = Color.White,
    onBackground = Color(0xFF0F172A),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFD6DEEB),
    error = Color(0xFFDC2626)
)

private val ExpressiveShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun PcTempTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, shapes = ExpressiveShapes, content = content)
}
