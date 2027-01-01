package com.linkvibes.groma.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class SpatialPalette(
    val isDark: Boolean,
    val canvasBg: Color,
    val surfacePure: Color,
    val surfaceSoft: Color,
    val surfaceTinted: Color,
    val hairline: Color,
    val shadowTint: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkTertiary: Color,
    val onPrimaryAccent: Color,
    val spatialBlue: Color,
    val spatialBlueSoft: Color,
    val sageGreen: Color,
    val warmOak: Color,
    val softIris: Color,
    val softCoral: Color,
    val dockGlassBg: Color,
    val dockBorder: Color,
    val glassSpecularTop: Color,
    val blueprintPaper: Color,
    val blueprintGridMajor: Color,
    val blueprintGridMinor: Color,
    val blueprintWall: Color,
    val heroGradientEnd: Color
)

/**
 * Light Porcelain Palette — unchanged clean Apple Spatial daylight aesthetic.
 */
val PorcelainLightPalette = SpatialPalette(
    isDark = false,
    canvasBg = Color(0xFFF5F5F7),
    surfacePure = Color(0xFFFFFFFF),
    surfaceSoft = Color(0xFFEEEFF2),
    surfaceTinted = Color(0xFFEAF3FF),
    hairline = Color(0xFFE2E4E9),
    shadowTint = Color(0x141D1D1F),
    inkPrimary = Color(0xFF1D1D1F),
    inkSecondary = Color(0xFF6E6E73),
    inkTertiary = Color(0xFF9A9AA1),
    onPrimaryAccent = Color.White,
    spatialBlue = Color(0xFF0071E3),
    spatialBlueSoft = Color(0xFF3A9BDC),
    sageGreen = Color(0xFF28A745),
    warmOak = Color(0xFFC68642),
    softIris = Color(0xFF6E6BE8),
    softCoral = Color(0xFFD94A4A),
    dockGlassBg = Color(0xF2FFFFFF),
    dockBorder = Color(0xFFE5E7EC),
    glassSpecularTop = Color(0xCCFFFFFF),
    blueprintPaper = Color(0xFFFFFFFF),
    blueprintGridMajor = Color(0xFFE7E9EF),
    blueprintGridMinor = Color(0xFFF3F4F7),
    blueprintWall = Color(0xFF1D1D1F),
    heroGradientEnd = Color(0xFFF5F9FF)
)

/**
 * GROMA Dark Palette (aligned to /groma/):
 * Obsidian canvas (#07080B), Acid-Yellow primary accent (#E8FF2A), Technical CAD Cyan (#38BDF8).
 */
val MidnightDarkPalette = SpatialPalette(
    isDark = true,
    canvasBg = Color(0xFF07080B),
    surfacePure = Color(0xFF0E1017),
    surfaceSoft = Color(0xFF141822),
    surfaceTinted = Color(0x24E8FF2A),
    hairline = Color(0x22FFFFFF),
    shadowTint = Color(0x66000000),
    inkPrimary = Color(0xFFF3F5F8),
    inkSecondary = Color(0xFF98A2B3),
    inkTertiary = Color(0xFF667085),
    onPrimaryAccent = Color(0xFF07080B),
    spatialBlue = Color(0xFFE8FF2A),
    spatialBlueSoft = Color(0xFF38BDF8),
    sageGreen = Color(0xFF22C55E),
    warmOak = Color(0xFFF59E0B),
    softIris = Color(0xFF818CF8),
    softCoral = Color(0xFFEF4444),
    dockGlassBg = Color(0xEC0E1017),
    dockBorder = Color(0x24FFFFFF),
    glassSpecularTop = Color(0x24FFFFFF),
    blueprintPaper = Color(0xFF0A0D14),
    blueprintGridMajor = Color(0xFF1D2433),
    blueprintGridMinor = Color(0xFF121722),
    blueprintWall = Color(0xFFF3F5F8),
    heroGradientEnd = Color(0xFF121724)
)

object SpatialColors {
    val ScannerBgTop = Color(0xFF0B0E16)
    val ScannerBgMid = Color(0xFF101522)
    val ScannerBgBot = Color(0xFF07080B)
    val GlassWhite = Color(0xEAFFFFFF)
    val GlassDark = Color(0xCC0E1017)

    val current: SpatialPalette
        @Composable get() = LocalSpatialPalette.current
}

val LocalSpatialPalette = compositionLocalOf { PorcelainLightPalette }

private val AppleSpatialTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.8).sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 25.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.5).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.5.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.15).sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 19.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.5.sp,
        letterSpacing = (-0.1).sp
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.1.sp
    )
)

@Composable
fun RoomScanProTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val target = if (darkTheme) MidnightDarkPalette else PorcelainLightPalette
    val animSpec = tween<Color>(durationMillis = 360)

    val animatedCanvas by animateColorAsState(target.canvasBg, animSpec, label = "t_canvas")
    val animatedSurface by animateColorAsState(target.surfacePure, animSpec, label = "t_surface")
    val animatedSoft by animateColorAsState(target.surfaceSoft, animSpec, label = "t_soft")
    val animatedTinted by animateColorAsState(target.surfaceTinted, animSpec, label = "t_tinted")
    val animatedHairline by animateColorAsState(target.hairline, animSpec, label = "t_hairline")
    val animatedInk by animateColorAsState(target.inkPrimary, animSpec, label = "t_ink")
    val animatedInkSec by animateColorAsState(target.inkSecondary, animSpec, label = "t_ink2")
    val animatedPrimary by animateColorAsState(target.spatialBlue, animSpec, label = "t_primary")
    val animatedOnPrimary by animateColorAsState(target.onPrimaryAccent, animSpec, label = "t_on_primary")
    val animatedDock by animateColorAsState(target.dockGlassBg, animSpec, label = "t_dock")
    val animatedPaper by animateColorAsState(target.blueprintPaper, animSpec, label = "t_paper")

    val palette = target.copy(
        canvasBg = animatedCanvas,
        surfacePure = animatedSurface,
        surfaceSoft = animatedSoft,
        surfaceTinted = animatedTinted,
        hairline = animatedHairline,
        inkPrimary = animatedInk,
        inkSecondary = animatedInkSec,
        onPrimaryAccent = animatedOnPrimary,
        spatialBlue = animatedPrimary,
        dockGlassBg = animatedDock,
        blueprintPaper = animatedPaper
    )

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.spatialBlue,
            onPrimary = palette.onPrimaryAccent,
            primaryContainer = palette.surfaceTinted,
            onPrimaryContainer = palette.spatialBlue,
            secondary = palette.spatialBlueSoft,
            onSecondary = Color(0xFF07080B),
            tertiary = palette.warmOak,
            background = palette.canvasBg,
            onBackground = palette.inkPrimary,
            surface = palette.surfacePure,
            onSurface = palette.inkPrimary,
            surfaceVariant = palette.surfaceSoft,
            onSurfaceVariant = palette.inkSecondary,
            outline = palette.hairline,
            error = palette.softCoral
        )
    } else {
        lightColorScheme(
            primary = palette.spatialBlue,
            onPrimary = palette.onPrimaryAccent,
            primaryContainer = palette.surfaceTinted,
            onPrimaryContainer = Color(0xFF003B78),
            secondary = palette.sageGreen,
            onSecondary = Color.White,
            tertiary = palette.warmOak,
            background = palette.canvasBg,
            onBackground = palette.inkPrimary,
            surface = palette.surfacePure,
            onSurface = palette.inkPrimary,
            surfaceVariant = palette.surfaceSoft,
            onSurfaceVariant = palette.inkSecondary,
            outline = palette.hairline,
            error = palette.softCoral
        )
    }

    CompositionLocalProvider(LocalSpatialPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppleSpatialTypography,
            content = content
        )
    }
}
