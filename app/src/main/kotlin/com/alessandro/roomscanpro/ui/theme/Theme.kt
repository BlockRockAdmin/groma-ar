package com.alessandro.roomscanpro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * GROMA Dark Architectural Palette (matched to linkvibes.netlify.app/groma/):
 * Deep obsidian canvas (#07080B), elevated slate surfaces (#0E1017 / #141822),
 * acid-yellow primary accent (#E8FF2A), technical CAD cyan (#38BDF8),
 * crisp off-white typography (#F3F5F8) and architectural hairline borders.
 */
object SpatialColors {
    val CanvasBg = Color(0xFF07080B)           // GROMA Obsidian Background
    val SurfacePure = Color(0xFF0E1017)        // GROMA Elevated Card Surface
    val SurfaceSoft = Color(0xFF141822)        // GROMA Grouped Inset Surface
    val SurfaceTinted = Color(0x22E8FF2A)      // Acid-Yellow Subtle Glow Tint
    val Hairline = Color(0x1EFFFFFF)           // Architectural Translucent Hairline
    val ShadowTint = Color(0x66000000)         // Deep Studio Ambient Shadow

    val InkPrimary = Color(0xFFF3F5F8)         // Crisp Architectural Off-White
    val InkSecondary = Color(0xFF98A2B3)       // Technical Slate Gray
    val InkTertiary = Color(0xFF667085)        // Muted Captions
    val OnPrimaryAccent = Color(0xFF07080B)    // High-contrast Dark Ink on Acid-Yellow

    val SpatialBlue = Color(0xFFE8FF2A)        // GROMA Signature Acid-Yellow Primary Accent
    val SpatialBlueSoft = Color(0xFF38BDF8)    // GROMA Technical CAD Cyan
    val SageGreen = Color(0xFF22C55E)          // Confirmed / Active Emerald
    val WarmOak = Color(0xFFF59E0B)            // Doors / Warm Architectural Amber
    val SoftIris = Color(0xFF818CF8)           // Secondary Accent
    val SoftCoral = Color(0xFFEF4444)          // Destructive Red

    // Scanner Dark Frosted Spatial HUD accents (optical contrast over camera/AR)
    val ScannerBgTop = Color(0xFF0B0E16)
    val ScannerBgMid = Color(0xFF101522)
    val ScannerBgBot = Color(0xFF07080B)
    val GlassWhite = Color(0xE80E1017)         // Frosted Obsidian HUD Surface
    val GlassDark = Color(0xCC07080B)
}

private val GromaDarkScheme = darkColorScheme(
    primary = SpatialColors.SpatialBlue,
    onPrimary = SpatialColors.OnPrimaryAccent,
    primaryContainer = SpatialColors.SurfaceTinted,
    onPrimaryContainer = SpatialColors.SpatialBlue,
    secondary = SpatialColors.SpatialBlueSoft,
    onSecondary = SpatialColors.OnPrimaryAccent,
    secondaryContainer = Color(0x2238BDF8),
    onSecondaryContainer = SpatialColors.SpatialBlueSoft,
    tertiary = SpatialColors.WarmOak,
    onTertiary = SpatialColors.OnPrimaryAccent,
    background = SpatialColors.CanvasBg,
    onBackground = SpatialColors.InkPrimary,
    surface = SpatialColors.SurfacePure,
    onSurface = SpatialColors.InkPrimary,
    surfaceVariant = SpatialColors.SurfaceSoft,
    onSurfaceVariant = SpatialColors.InkSecondary,
    outline = SpatialColors.Hairline,
    error = SpatialColors.SoftCoral
)

private val GromaTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 36.sp,
        letterSpacing = 1.2.sp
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
        letterSpacing = 0.1.sp
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.25.sp
    )
)

@Composable
fun RoomScanProTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GromaDarkScheme,
        typography = GromaTypography,
        content = content
    )
}
