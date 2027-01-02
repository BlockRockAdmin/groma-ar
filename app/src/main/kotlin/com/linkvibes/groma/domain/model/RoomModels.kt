package com.linkvibes.groma.domain.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class Point2D(
    val x: Float,
    val y: Float
)

@Serializable
data class Point3D(
    val x: Float,
    val y: Float,
    val z: Float
)

@Serializable
enum class OpeningType(
    val displayNameIt: String,
    val defaultWidthMeters: Float,
    val defaultHeightMeters: Float,
    val defaultSillMeters: Float
) {
    DOOR("Porta", 0.85f, 2.10f, 0.0f),
    WINDOW("Finestra", 1.30f, 1.40f, 0.90f),
    ARCHWAY("Arco / Passaggio", 1.40f, 2.25f, 0.0f)
}

@Serializable
data class Opening(
    val id: String = UUID.randomUUID().toString(),
    val wallIndex: Int,
    val type: OpeningType,
    val offsetFromStartMeters: Float,
    val widthMeters: Float = type.defaultWidthMeters,
    val heightMeters: Float = type.defaultHeightMeters,
    val sillHeightMeters: Float = type.defaultSillMeters
)

@Serializable
enum class FurnitureType(
    val displayNameIt: String,
    val defaultWidth: Float,
    val defaultDepth: Float,
    val defaultHeight: Float
) {
    SOFA("Divano", 2.10f, 0.92f, 0.82f),
    BED("Letto", 1.75f, 2.05f, 0.58f),
    TABLE("Tavolo", 1.50f, 0.90f, 0.76f),
    KITCHEN_COUNTER("Cucina", 2.40f, 0.65f, 0.90f),
    DESK("Scrivania", 1.35f, 0.70f, 0.75f),
    BATHTUB("Vasca / Doccia", 1.65f, 0.75f, 0.55f),
    WARDROBE("Armadio", 1.80f, 0.60f, 2.20f)
}

@Serializable
data class FurnitureItem(
    val id: String = UUID.randomUUID().toString(),
    val type: FurnitureType,
    val label: String = type.displayNameIt,
    val centerX: Float,
    val centerY: Float,
    val widthMeters: Float = type.defaultWidth,
    val depthMeters: Float = type.defaultDepth,
    val heightMeters: Float = type.defaultHeight,
    val rotationDeg: Float = 0f
)

/**
 * Harmonious, desaturated Apple-inspired architectural tints for rooms.
 */
@Serializable
enum class RoomCategory(
    val displayNameIt: String,
    val accentColorHex: Long
) {
    LIVING("Soggiorno", 0xFF0071E3),       // Spatial Blue
    KITCHEN("Cucina", 0xFF34A853),         // Soft Sage Green
    BEDROOM("Camera", 0xFF6E6BE8),         // Soft Iris Lavender
    BATHROOM("Bagno", 0xFF32ADE6),         // Soft Sky Aqua
    HALLWAY("Ingresso / Corridoio", 0xFFC88A4B), // Warm Oak Sand
    OFFICE("Studio", 0xFF8E7CC3),          // Muted Periwinkle
    BALCONY("Balcone / Terrazzo", 0xFF47B384),   // Soft Botanical
    CUSTOM("Altra Stanza", 0xFF7B8794)     // Architectural Slate
}

@Serializable
data class FloorPlanReference(
    val imageFileName: String,
    val imageWidthPx: Int,
    val imageHeightPx: Int,
    val metersPerPixel: Float = 0f,
    val metersPerPixelX: Float = metersPerPixel,
    val metersPerPixelY: Float = metersPerPixel,
    val opacity: Float = 0.55f,
    val rotationDeg: Float = 0f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f
) {
    val effectiveMetersPerPixelX: Float
        get() = if (metersPerPixelX > 0f) metersPerPixelX else metersPerPixel

    val effectiveMetersPerPixelY: Float
        get() = if (metersPerPixelY > 0f) metersPerPixelY else metersPerPixel
}

@Serializable
data class RoomModel(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val category: RoomCategory = RoomCategory.LIVING,
    val corners: List<Point2D>,
    val ceilingHeightMeters: Float = 2.70f,
    val wallThicknessMeters: Float = 0.14f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val openings: List<Opening> = emptyList(),
    val furniture: List<FurnitureItem> = emptyList(),
    val scannedWithArCore: Boolean = false,
    val depthSamplesCount: Int = 0,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val backgroundPlan: FloorPlanReference? = null,
    val fromPlanCornerIndices: Set<Int> = emptySet()
)

@Serializable
data class HouseProject(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val subtitle: String = "Rilievo residenziale",
    val rooms: List<RoomModel> = emptyList(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

enum class UnitSystem(
    val lengthSuffix: String,
    val areaSuffix: String,
    val volumeSuffix: String
) {
    METRIC("m", "m²", "m³"),
    IMPERIAL("ft", "ft²", "ft³")
}

data class RoomMetrics(
    val floorAreaSqm: Float,
    val perimeterMeters: Float,
    val volumeCubicMeters: Float,
    val grossWallAreaSqm: Float,
    val openingsAreaSqm: Float,
    val netWallAreaSqm: Float,
    val paintLitersTwoCoats: Float,
    val wallLengths: List<Float>,
    val cornerAnglesDeg: List<Float>,
    val doorCount: Int,
    val windowCount: Int
)

data class HouseMetrics(
    val totalFloorAreaSqm: Float,
    val totalPerimeterMeters: Float,
    val totalVolumeCubicMeters: Float,
    val totalNetWallAreaSqm: Float,
    val totalPaintLitersTwoCoats: Float,
    val totalDoors: Int,
    val totalWindows: Int,
    val roomCount: Int
)

data class Bounds2D(
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float
) {
    val width: Float get() = (maxX - minX).coerceAtLeast(0.1f)
    val height: Float get() = (maxY - minY).coerceAtLeast(0.1f)
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerY: Float get() = (minY + maxY) * 0.5f
}

data class SnapResult(
    val point: Point2D,
    val snappedToClose: Boolean = false,
    val snappedAngleDeg: Int? = null,
    val alignedToFirstAxis: Boolean = false
)

enum class Render3DMode(val labelIt: String) {
    DOLLHOUSE("Maquette"),
    SPATIAL_GLASS("Vetro Spatial"),
    WIREFRAME("Schizzo CAD")
}
