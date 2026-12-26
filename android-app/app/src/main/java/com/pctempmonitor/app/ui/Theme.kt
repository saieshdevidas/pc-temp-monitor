package com.pctempmonitor.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pctempmonitor.app.model.AppThemeMode

// Layer 1: Primitive palette (Anodized Graphite + Alabaster + Thermal Spectrum)
private object Palette {
    val Graphite950 = Color(0xFF0E0F11)
    val Graphite900 = Color(0xFF16181C)
    val Graphite850 = Color(0xFF1E2127)
    val Graphite750 = Color(0xFF2B3038)
    val Graphite400 = Color(0xFF8E95A2)
    val Graphite100 = Color(0xFFF3F4F6)

    val Alabaster50 = Color(0xFFF4F5F7)
    val White = Color(0xFFFFFFFF)
    val Slate100 = Color(0xFFEBEEF2)
    val Slate300 = Color(0xFFD3D8E1)
    val Slate600 = Color(0xFF525866)
    val Ink950 = Color(0xFF111317)

    // Thermal semantics (dark surfaces)
    val CoolDark = Color(0xFF34D399)
    val WarmDark = Color(0xFFF59E0B)
    val HotDark = Color(0xFFF43F5E)
    val SteelDark = Color(0xFF60A5FA)
    val CpuLineDark = Color(0xFFE5E7EB)

    // Thermal semantics (light surfaces, >=4.5:1 contrast)
    val CoolLight = Color(0xFF047857)
    val WarmLight = Color(0xFFB45309)
    val HotLight = Color(0xFFBE123C)
    val SteelLight = Color(0xFF1D4ED8)
    val CpuLineLight = Color(0xFF1F2937)

    val ErrorBgDark = Color(0xFF2D1418)
    val ErrorFgDark = Color(0xFFFCA5A5)
    val ErrorBgLight = Color(0xFFFEE2E2)
    val ErrorFgLight = Color(0xFF991B1B)
}

// Layer 2: Semantic instrument tokens
@Immutable
data class InstrumentColors(
    val cool: Color,
    val warm: Color,
    val hot: Color,
    val gpuLine: Color,
    val cpuLine: Color,
    val loadLine: Color,
    val hairline: Color,
    val well: Color,
    val mutedInk: Color,
    val positiveBg: Color,
    val positiveFg: Color
)

private val DarkInstrument = InstrumentColors(
    cool = Palette.CoolDark,
    warm = Palette.WarmDark,
    hot = Palette.HotDark,
    gpuLine = Palette.SteelDark,
    cpuLine = Palette.CpuLineDark,
    loadLine = Palette.WarmDark,
    hairline = Palette.Graphite750,
    well = Palette.Graphite850,
    mutedInk = Palette.Graphite400,
    positiveBg = Color(0xFF122620),
    positiveFg = Palette.CoolDark
)

private val LightInstrument = InstrumentColors(
    cool = Palette.CoolLight,
    warm = Palette.WarmLight,
    hot = Palette.HotLight,
    gpuLine = Palette.SteelLight,
    cpuLine = Palette.CpuLineLight,
    loadLine = Palette.WarmLight,
    hairline = Palette.Slate300,
    well = Palette.Slate100,
    mutedInk = Palette.Slate600,
    positiveBg = Color(0xFFD1FAE5),
    positiveFg = Palette.CoolLight
)

val LocalInstrumentColors = staticCompositionLocalOf { DarkInstrument }

@Composable
fun thermalColorFor(tempC: Double?): Color {
    val t = LocalInstrumentColors.current
    return when {
        tempC == null -> MaterialTheme.colorScheme.onSurface
        tempC >= 80.0 -> t.hot
        tempC >= 65.0 -> t.warm
        else -> t.cool
    }
}

// Layer 3: Spacing & numeric typography tokens
object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
}

private val DarkColors = darkColorScheme(
    primary = Palette.Graphite100,
    onPrimary = Palette.Graphite950,
    secondary = Palette.SteelDark,
    onSecondary = Palette.Graphite950,
    tertiary = Palette.WarmDark,
    background = Palette.Graphite950,
    onBackground = Palette.Graphite100,
    surface = Palette.Graphite900,
    onSurface = Palette.Graphite100,
    surfaceVariant = Palette.Graphite850,
    onSurfaceVariant = Palette.Graphite400,
    outline = Palette.Graphite750,
    error = Palette.HotDark,
    errorContainer = Palette.ErrorBgDark,
    onErrorContainer = Palette.ErrorFgDark
)

private val LightColors = lightColorScheme(
    primary = Palette.Ink950,
    onPrimary = Palette.White,
    secondary = Palette.SteelLight,
    onSecondary = Palette.White,
    tertiary = Palette.WarmLight,
    background = Palette.Alabaster50,
    onBackground = Palette.Ink950,
    surface = Palette.White,
    onSurface = Palette.Ink950,
    surfaceVariant = Palette.Slate100,
    onSurfaceVariant = Palette.Slate600,
    outline = Palette.Slate300,
    error = Palette.HotLight,
    errorContainer = Palette.ErrorBgLight,
    onErrorContainer = Palette.ErrorFgLight
)

private val InstrumentTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 36.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.8).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum"
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.2).sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum"
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum"
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum"
    )
)

private val InstrumentShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

@Composable
fun PcTempTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    val colors = if (dark) DarkColors else LightColors
    val instrument = if (dark) DarkInstrument else LightInstrument
    CompositionLocalProvider(LocalInstrumentColors provides instrument) {
        MaterialTheme(
            colorScheme = colors,
            typography = InstrumentTypography,
            shapes = InstrumentShapes,
            content = content
        )
    }
}
