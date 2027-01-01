package com.alessandro.roomscanpro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Apple Spatial / Architectural Light Studio Palette:
 * Warm porcelain backgrounds, pure white elevated glass surfaces, soft hairline separators,
 * charcoal ink typography, refined Spatial Blue primary accent, warm oak & soft sage secondaries.
 */
object SpatialColors {
    val CanvasBg = Color(0xFFF5F5F7)          // Apple Signature Warm Porcelain
    val SurfacePure = Color(0xFFFFFFFF)        // Elevated Card White
    val SurfaceSoft = Color(0xFFEEEFF2)        // Subtle Grouped Inset
    val SurfaceTinted = Color(0xFFEAF3FF)      // Soft Spatial Blue Tint
    val Hairline = Color(0xFFE2E4E9)           // Ultra-light Architectural Hairline
    val ShadowTint = Color(0x141D1D1F)         // Soft Diffused Ambient Shadow

    val InkPrimary = Color(0xFF1D1D1F)         // Apple Deep Charcoal Ink
    val InkSecondary = Color(0xFF6E6E73)       // Apple Neutral Secondary Gray
    val InkTertiary = Color(0xFF9A9AA1)        // Subtle Captions

    val SpatialBlue = Color(0xFF0071E3)        // Apple Signature Blue
    val SpatialBlueSoft = Color(0xFF3A9BDC)    // Translucent Glass / Window Sky
    val SageGreen = Color(0xFF28A745)          // Calm Confirmed Measurement
    val WarmOak = Color(0xFFC68642)            // Warm Wood / Doors
    val SoftIris = Color(0xFF6E6BE8)           // Secondary Accent
    val SoftCoral = Color(0xFFD94A4A)          // Destructive Soft Red

    // Scanner Dark Frosted Spatial HUD accents (for optical contrast over camera/AR)
    val ScannerBgTop = Color(0xFF141821)
    val ScannerBgMid = Color(0xFF1C2230)
    val ScannerBgBot = Color(0xFF10131B)
    val GlassWhite = Color(0xE8FFFFFF)
    val GlassDark = Color(0xCC1C1E24)
}

private val AppleSpatialLightScheme = lightColorScheme(
    primary = SpatialColors.SpatialBlue,
    onPrimary = Color.White,
    primaryContainer = SpatialColors.SurfaceTinted,
    onPrimaryContainer = Color(0xFF003B78),
    secondary = SpatialColors.SageGreen,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7F6EC),
    onSecondaryContainer = Color(0xFF14532D),
    tertiary = SpatialColors.WarmOak,
    onTertiary = Color.White,
    background = SpatialColors.CanvasBg,
    onBackground = SpatialColors.InkPrimary,
    surface = SpatialColors.SurfacePure,
    onSurface = SpatialColors.InkPrimary,
    surfaceVariant = SpatialColors.SurfaceSoft,
    onSurfaceVariant = SpatialColors.InkSecondary,
    outline = SpatialColors.Hairline,
    error = SpatialColors.SoftCoral
)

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
fun RoomScanProTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppleSpatialLightScheme,
        typography = AppleSpatialTypography,
        content = content
    )
}
