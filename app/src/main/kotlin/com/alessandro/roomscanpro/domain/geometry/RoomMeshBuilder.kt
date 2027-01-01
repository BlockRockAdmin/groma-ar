package com.alessandro.roomscanpro.domain.geometry

import com.alessandro.roomscanpro.domain.model.HouseProject
import com.alessandro.roomscanpro.domain.model.Opening
import com.alessandro.roomscanpro.domain.model.OpeningType
import com.alessandro.roomscanpro.domain.model.Point2D
import com.alessandro.roomscanpro.domain.model.Point3D
import com.alessandro.roomscanpro.domain.model.RoomModel
import com.alessandro.roomscanpro.domain.model.UnitSystem
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class FaceKind {
    FLOOR,
    CEILING,
    WALL,
    GLASS_WINDOW,
    DOOR_PANEL,
    FURNITURE
}

data class Face3D(
    val vertices: List<Point3D>,
    val kind: FaceKind,
    val roomAccentHex: Long,
    val normal: Point3D
) {
    val centroid: Point3D
        get() {
            var x = 0f
            var y = 0f
            var z = 0f
            for (v in vertices) {
                x += v.x
                y += v.y
                z += v.z
            }
            val inv = 1f / vertices.size.coerceAtLeast(1)
            return Point3D(x * inv, y * inv, z * inv)
        }
}

data class Scene3D(
    val faces: List<Face3D>,
    val center: Point3D,
    val boundingRadius: Float
)

object RoomMeshBuilder {

    /**
     * Builds a complete 3D architectural scene (floor, cutout walls, translucent windows, doors,
     * optional ceiling, and 3D furniture blocks) centered around the origin for smooth orbit controls.
     */
    fun buildScene(
        rooms: List<RoomModel>,
        includeCeiling: Boolean = false,
        includeFurniture: Boolean = true,
        cutawayWallHeightRatio: Float = 1.0f
    ): Scene3D {
        if (rooms.isEmpty()) {
            return Scene3D(emptyList(), Point3D(0f, 0f, 0f), 2f)
        }

        val bounds = RoomGeometryEngine.computeHouseBounds(rooms)
        val cx = bounds.centerX
        val cz = bounds.centerY
        val faces = mutableListOf<Face3D>()
        var maxHeight = 2.7f

        for (room in rooms) {
            if (room.corners.size < 3) continue
            val h = room.ceilingHeightMeters * cutawayWallHeightRatio.coerceIn(0.35f, 1.0f)
            maxHeight = max(maxHeight, h)

            // Convert local room corners to house-centered 3D coordinates (X right, Y up, Z depth)
            val world2D = RoomGeometryEngine.worldCorners(room).map {
                Point2D(it.x - cx, it.y - cz)
            }
            val (ccwPts, floorTriangles) = RoomGeometryEngine.triangulatePolygon(world2D)

            // Floor faces
            for ((i0, i1, i2) in floorTriangles) {
                val p0 = ccwPts[i0]
                val p1 = ccwPts[i1]
                val p2 = ccwPts[i2]
                faces.add(
                    Face3D(
                        vertices = listOf(
                            Point3D(p0.x, 0f, p0.y),
                            Point3D(p1.x, 0f, p1.y),
                            Point3D(p2.x, 0f, p2.y)
                        ),
                        kind = FaceKind.FLOOR,
                        roomAccentHex = room.category.accentColorHex,
                        normal = Point3D(0f, 1f, 0f)
                    )
                )
                if (includeCeiling) {
                    faces.add(
                        Face3D(
                            vertices = listOf(
                                Point3D(p0.x, h, p0.y),
                                Point3D(p2.x, h, p2.y),
                                Point3D(p1.x, h, p1.y)
                            ),
                            kind = FaceKind.CEILING,
                            roomAccentHex = room.category.accentColorHex,
                            normal = Point3D(0f, -1f, 0f)
                        )
                    )
                }
            }

            // Wall segments with exact rectangular cutouts for doors/windows/archways
            val rawWorld = world2D
            val n = rawWorld.size
            for (wallIdx in 0 until n) {
                val a = rawWorld[wallIdx]
                val b = rawWorld[(wallIdx + 1) % n]
                val wallLen = RoomGeometryEngine.distance(a, b)
                if (wallLen < 0.05f) continue

                val ux = (b.x - a.x) / wallLen
                val uz = (b.y - a.y) / wallLen
                // Outward-ish horizontal normal for Lambertian shading
                val nx = uz
                val nz = -ux
                val normal = Point3D(nx, 0f, nz)

                val wallOpenings = room.openings
                    .filter { it.wallIndex == wallIdx }
                    .sortedBy { it.offsetFromStartMeters }

                fun wallQuad(t0: Float, t1: Float, y0: Float, y1: Float, kind: FaceKind) {
                    if (t1 - t0 < 0.02f || y1 - y0 < 0.02f) return
                    val x0 = a.x + ux * t0
                    val z0 = a.y + uz * t0
                    val x1 = a.x + ux * t1
                    val z1 = a.y + uz * t1
                    faces.add(
                        Face3D(
                            vertices = listOf(
                                Point3D(x0, y0, z0),
                                Point3D(x1, y0, z1),
                                Point3D(x1, y1, z1),
                                Point3D(x0, y1, z0)
                            ),
                            kind = kind,
                            roomAccentHex = room.category.accentColorHex,
                            normal = normal
                        )
                    )
                }

                var cursor = 0f
                for (op in wallOpenings) {
                    val startT = op.offsetFromStartMeters.coerceIn(cursor, wallLen)
                    val endT = (startT + op.widthMeters).coerceIn(startT, wallLen)
                    if (startT > cursor) {
                        wallQuad(cursor, startT, 0f, h, FaceKind.WALL)
                    }
                    val sillY = op.sillHeightMeters.coerceIn(0f, h)
                    val topY = (op.sillHeightMeters + op.heightMeters).coerceIn(sillY, h)
                    // Sill below window
                    if (sillY > 0.02f) {
                        wallQuad(startT, endT, 0f, sillY, FaceKind.WALL)
                    }
                    // Header / lintel above door or window
                    if (topY < h - 0.02f) {
                        wallQuad(startT, endT, topY, h, FaceKind.WALL)
                    }
                    // Translucent glass or door leaf panel
                    when (op.type) {
                        OpeningType.WINDOW -> wallQuad(startT, endT, sillY, topY, FaceKind.GLASS_WINDOW)
                        OpeningType.DOOR -> wallQuad(startT, endT, sillY, topY, FaceKind.DOOR_PANEL)
                        OpeningType.ARCHWAY -> Unit
                    }
                    cursor = endT
                }
                if (cursor < wallLen) {
                    wallQuad(cursor, wallLen, 0f, h, FaceKind.WALL)
                }
            }

            // 3D Furniture boxes (miniature architectural blocks)
            if (includeFurniture) {
                for (item in room.furniture) {
                    val fx = item.centerX + room.offsetX - cx
                    val fz = item.centerY + room.offsetY - cz
                    val hw = item.widthMeters * 0.5f
                    val hd = item.depthMeters * 0.5f
                    val fh = min(item.heightMeters, h - 0.05f).coerceAtLeast(0.15f)
                    val rad = item.rotationDeg * PI / 180.0
                    val cosR = cos(rad).toFloat()
                    val sinR = sin(rad).toFloat()

                    fun rot(lx: Float, lz: Float): Pair<Float, Float> =
                        (fx + lx * cosR - lz * sinR) to (fz + lx * sinR + lz * cosR)

                    val (x0, z0) = rot(-hw, -hd)
                    val (x1, z1) = rot(hw, -hd)
                    val (x2, z2) = rot(hw, hd)
                    val (x3, z3) = rot(-hw, hd)

                    val b0 = Point3D(x0, 0.02f, z0)
                    val b1 = Point3D(x1, 0.02f, z1)
                    val b2 = Point3D(x2, 0.02f, z2)
                    val b3 = Point3D(x3, 0.02f, z3)
                    val t0 = Point3D(x0, fh, z0)
                    val t1 = Point3D(x1, fh, z1)
                    val t2 = Point3D(x2, fh, z2)
                    val t3 = Point3D(x3, fh, z3)

                    // Top face
                    faces.add(Face3D(listOf(t0, t1, t2, t3), FaceKind.FURNITURE, room.category.accentColorHex, Point3D(0f, 1f, 0f)))
                    // 4 side faces
                    faces.add(Face3D(listOf(b0, b1, t1, t0), FaceKind.FURNITURE, room.category.accentColorHex, Point3D(0f, 0f, -1f)))
                    faces.add(Face3D(listOf(b1, b2, t2, t1), FaceKind.FURNITURE, room.category.accentColorHex, Point3D(1f, 0f, 0f)))
                    faces.add(Face3D(listOf(b2, b3, t3, t2), FaceKind.FURNITURE, room.category.accentColorHex, Point3D(0f, 0f, 1f)))
                    faces.add(Face3D(listOf(b3, b0, t0, t3), FaceKind.FURNITURE, room.category.accentColorHex, Point3D(-1f, 0f, 0f)))
                }
            }
        }

        val radius = hypot(bounds.width * 0.5f, bounds.height * 0.5f).coerceAtLeast(2.0f)
        return Scene3D(
            faces = faces,
            center = Point3D(0f, maxHeight * 0.42f, 0f),
            boundingRadius = radius
        )
    }

    /**
     * Generates an industry-standard Wavefront .OBJ 3D mesh file ready for Blender, SketchUp, AutoCAD, MeshLab.
     */
    fun exportToObj(project: HouseProject, onlyRoomId: String? = null): String {
        val rooms = if (onlyRoomId != null) project.rooms.filter { it.id == onlyRoomId } else project.rooms
        val sb = StringBuilder()
        sb.appendLine("# RoomScan Pro - Wavefront 3D Architectural Mesh (.OBJ)")
        sb.appendLine("# Project: ${project.name}")
        sb.appendLine("# Units: Meters (Right-Handed Y-Up)")
        sb.appendLine()

        var vertexOffset = 1
        for (room in rooms) {
            val safeName = room.name.replace(Regex("[^A-Za-z0-9_]"), "_")
            sb.appendLine("o Room_$safeName")
            val scene = buildScene(listOf(room), includeCeiling = false, includeFurniture = true)
            for (face in scene.faces) {
                if (face.kind == FaceKind.GLASS_WINDOW) continue
                val startIdx = vertexOffset
                for (v in face.vertices) {
                    sb.appendLine(String.format(Locale.US, "v %.4f %.4f %.4f", v.x, v.y, v.z))
                    vertexOffset++
                }
                val indices = (startIdx until vertexOffset).joinToString(" ")
                sb.appendLine("f $indices")
            }
            sb.appendLine()
        }
        return sb.toString()
    }

    /**
     * Generates a scaled CAD architectural blueprint in SVG format with grid, walls,
     * door swing arcs, window glazing, dimension lines, room names, and m² labels.
     */
    fun exportToSvg(
        project: HouseProject,
        onlyRoomId: String? = null,
        unitSystem: UnitSystem = UnitSystem.METRIC
    ): String {
        val rooms = if (onlyRoomId != null) project.rooms.filter { it.id == onlyRoomId } else project.rooms
        if (rooms.isEmpty()) return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"800\" height=\"600\"></svg>"

        val bounds = RoomGeometryEngine.computeHouseBounds(rooms)
        val scale = 80f // 80 px per meter
        val padding = 90f
        val svgW = (bounds.width * scale + padding * 2).toInt().coerceAtLeast(640)
        val svgH = (bounds.height * scale + padding * 2 + 60).toInt().coerceAtLeast(480)

        fun sx(x: Float) = (x - bounds.minX) * scale + padding
        fun sy(y: Float) = (y - bounds.minY) * scale + padding

        val metrics = RoomGeometryEngine.computeHouseMetrics(project.copy(rooms = rooms))
        val sb = StringBuilder()
        sb.appendLine("""<svg xmlns="http://www.w3.org/2000/svg" width="$svgW" height="$svgH" viewBox="0 0 $svgW $svgH">""")
        sb.appendLine("""  <rect width="100%" height="100%" fill="#0B0F17" />""")

        // Subtle 1m CAD grid
        sb.appendLine("""  <g stroke="#182235" stroke-width="1">""")
        var gx = kotlin.math.floor(bounds.minX.toDouble()).toFloat()
        while (gx <= bounds.maxX + 1f) {
            val px = sx(gx)
            sb.appendLine(String.format(Locale.US, """    <line x1="%.1f" y1="%.1f" x2="%.1f" y2="%.1f" />""", px, 20f, px, svgH - 60f))
            gx += 1f
        }
        var gy = kotlin.math.floor(bounds.minY.toDouble()).toFloat()
        while (gy <= bounds.maxY + 1f) {
            val py = sy(gy)
            sb.appendLine(String.format(Locale.US, """    <line x1="%.1f" y1="%.1f" x2="%.1f" y2="%.1f" />""", 20f, py, svgW - 20f, py))
            gy += 1f
        }
        sb.appendLine("  </g>")

        // Rooms
        for (room in rooms) {
            val wc = RoomGeometryEngine.worldCorners(room)
            if (wc.size < 3) continue
            val rm = RoomGeometryEngine.computeRoomMetrics(room)
            val colorHex = String.format("#%06X", room.category.accentColorHex and 0xFFFFFF)

            val polyPts = wc.joinToString(" ") { String.format(Locale.US, "%.1f,%.1f", sx(it.x), sy(it.y)) }
            sb.appendLine("""  <polygon points="$polyPts" fill="$colorHex" fill-opacity="0.12" stroke="#E2E8F0" stroke-width="4.5" stroke-linejoin="round" />""")

            // Openings (doors with arc, windows with cyan glazing)
            for (op in room.openings) {
                if (op.wallIndex !in wc.indices) continue
                val a = wc[op.wallIndex]
                val b = wc[(op.wallIndex + 1) % wc.size]
                val len = RoomGeometryEngine.distance(a, b)
                if (len < 0.05f) continue
                val ux = (b.x - a.x) / len
                val uy = (b.y - a.y) / len
                val x1 = sx(a.x + ux * op.offsetFromStartMeters)
                val y1 = sy(a.y + uy * op.offsetFromStartMeters)
                val x2 = sx(a.x + ux * (op.offsetFromStartMeters + op.widthMeters))
                val y2 = sy(a.y + uy * (op.offsetFromStartMeters + op.widthMeters))
                val stroke = when (op.type) {
                    OpeningType.DOOR -> "#F59E0B"
                    OpeningType.WINDOW -> "#00E5FF"
                    OpeningType.ARCHWAY -> "#10B981"
                }
                sb.appendLine(String.format(Locale.US, """  <line x1="%.1f" y1="%.1f" x2="%.1f" y2="%.1f" stroke="%s" stroke-width="6" />""", x1, y1, x2, y2, stroke))
            }

            // Wall dimension labels
            for (i in wc.indices) {
                val a = wc[i]
                val b = wc[(i + 1) % wc.size]
                val len = RoomGeometryEngine.distance(a, b)
                val mx = sx((a.x + b.x) * 0.5f)
                val my = sy((a.y + b.y) * 0.5f)
                val label = RoomGeometryEngine.formatLength(len, unitSystem)
                sb.appendLine(
                    String.format(
                        Locale.US,
                        """  <text x="%.1f" y="%.1f" fill="#94A3B8" font-family="sans-serif" font-size="11" text-anchor="middle" dy="-6">%s</text>""",
                        mx, my, label
                    )
                )
            }

            // Room label + area at centroid
            val centroid = RoomGeometryEngine.polygonCentroid(wc)
            val cx = sx(centroid.x)
            val cy = sy(centroid.y)
            sb.appendLine(
                String.format(
                    Locale.US,
                    """  <text x="%.1f" y="%.1f" fill="#F8FAFC" font-family="sans-serif" font-size="14" font-weight="bold" text-anchor="middle">%s</text>""",
                    cx, cy - 4f, escapeXml(room.name)
                )
            )
            sb.appendLine(
                String.format(
                    Locale.US,
                    """  <text x="%.1f" y="%.1f" fill="%s" font-family="sans-serif" font-size="12" text-anchor="middle">%s</text>""",
                    cx, cy + 14f, colorHex, RoomGeometryEngine.formatArea(rm.floorAreaSqm, unitSystem)
                )
            )
        }

        // Title block at bottom
        val footerY = svgH - 22
        sb.appendLine("""  <text x="24" y="$footerY" fill="#E2E8F0" font-family="sans-serif" font-size="14" font-weight="bold">${escapeXml(project.name)} — ${RoomGeometryEngine.formatArea(metrics.totalFloorAreaSqm, unitSystem)} (${metrics.roomCount} stanze)</text>""")
        sb.appendLine("""  <text x="${svgW - 24}" y="$footerY" fill="#64748B" font-family="sans-serif" font-size="11" text-anchor="end">RoomScan Pro CAD Blueprint</text>""")
        sb.appendLine("</svg>")
        return sb.toString()
    }

    fun exportTechnicalReport(project: HouseProject, unitSystem: UnitSystem): String {
        val house = RoomGeometryEngine.computeHouseMetrics(project)
        val sb = StringBuilder()
        sb.appendLine("==================================================")
        sb.appendLine("ROOMSCAN PRO — RILIEVO PLANIMETRICO & COMPUTO")
        sb.appendLine("==================================================")
        sb.appendLine("Progetto: ${project.name}")
        sb.appendLine("Note: ${project.subtitle}")
        sb.appendLine("Stanze totali: ${house.roomCount}")
        sb.appendLine("Superficie calpestabile totale: ${RoomGeometryEngine.formatArea(house.totalFloorAreaSqm, unitSystem)}")
        sb.appendLine("Perimetro complessivo: ${RoomGeometryEngine.formatLength(house.totalPerimeterMeters, unitSystem)}")
        sb.appendLine("Cubatura totale: ${RoomGeometryEngine.formatVolume(house.totalVolumeCubicMeters, unitSystem)}")
        sb.appendLine("Pareti nette tinteggiabili: ${RoomGeometryEngine.formatArea(house.totalNetWallAreaSqm, unitSystem)}")
        sb.appendLine(String.format(Locale.US, "Stima pittura (2 mani): %.1f L", house.totalPaintLitersTwoCoats))
        sb.appendLine("Infissi: ${house.totalDoors} porte, ${house.totalWindows} finestre")
        sb.appendLine()
        for ((idx, room) in project.rooms.withIndex()) {
            val rm = RoomGeometryEngine.computeRoomMetrics(room)
            sb.appendLine("${idx + 1}. ${room.name} (${room.category.displayNameIt})")
            sb.appendLine("   - Area pavimento: ${RoomGeometryEngine.formatArea(rm.floorAreaSqm, unitSystem)}")
            sb.appendLine("   - Perimetro: ${RoomGeometryEngine.formatLength(rm.perimeterMeters, unitSystem)} | Altezza soffitto: ${RoomGeometryEngine.formatLength(room.ceilingHeightMeters, unitSystem)}")
            sb.appendLine("   - Pareti lorde / nette: ${RoomGeometryEngine.formatArea(rm.grossWallAreaSqm, unitSystem)} / ${RoomGeometryEngine.formatArea(rm.netWallAreaSqm, unitSystem)}")
            sb.appendLine(String.format(Locale.US, "   - Pittura stimata (2 mani): %.1f L", rm.paintLitersTwoCoats))
            sb.appendLine("   - Lati: ${rm.wallLengths.joinToString(" × ") { RoomGeometryEngine.formatLength(it, unitSystem) }}")
            sb.appendLine("   - Aperture: ${rm.doorCount} porte, ${rm.windowCount} finestre")
            sb.appendLine()
        }
        return sb.toString()
    }

    private fun escapeXml(input: String): String =
        input.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
