package com.linkvibes.groma.domain.geometry

import com.linkvibes.groma.domain.model.FurnitureItem
import com.linkvibes.groma.domain.model.FurnitureType
import com.linkvibes.groma.domain.model.HouseProject
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.Point3D
import com.linkvibes.groma.domain.model.RoomModel
import com.linkvibes.groma.domain.model.UnitSystem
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
    WALL_TOP,
    GLASS_WINDOW,
    DOOR_PANEL,
    FURNITURE_WOOD,
    FURNITURE_FABRIC,
    FURNITURE_ACCENT
}

data class Face3D(
    val vertices: List<Point3D>,
    val kind: FaceKind,
    val roomAccentHex: Long,
    val normal: Point3D
)

data class FloorLine3D(
    val start: Point3D,
    val end: Point3D,
    val roomAccentHex: Long
)

data class Scene3D(
    val faces: List<Face3D>,
    val floorLines: List<FloorLine3D>,
    val center: Point3D,
    val boundingRadius: Float
)

object RoomMeshBuilder {

    /**
     * Builds an architectural 3D maquette with solid thick walls, crisp wall top caps,
     * true door/window openings, subtle floor parquet/tile seams, and multi-part 3D furniture.
     */
    fun buildScene(
        rooms: List<RoomModel>,
        includeCeiling: Boolean = false,
        includeFurniture: Boolean = true,
        cutawayWallHeightRatio: Float = 1.0f
    ): Scene3D {
        if (rooms.isEmpty()) {
            return Scene3D(emptyList(), emptyList(), Point3D(0f, 0f, 0f), 2f)
        }

        val bounds = RoomGeometryEngine.computeHouseBounds(rooms)
        val cx = bounds.centerX
        val cz = bounds.centerY
        val faces = mutableListOf<Face3D>()
        val floorLines = mutableListOf<FloorLine3D>()
        var maxHeight = 2.7f

        for (room in rooms) {
            if (room.corners.size < 3) continue
            val h = room.ceilingHeightMeters * cutawayWallHeightRatio.coerceIn(0.35f, 1.0f)
            maxHeight = max(maxHeight, h)
            val accent = room.category.accentColorHex
            val halfT = (room.wallThicknessMeters * 0.42f).coerceIn(0.045f, 0.075f)

            val world2D = RoomGeometryEngine.worldCorners(room).map {
                Point2D(it.x - cx, it.y - cz)
            }
            val (ccwPts, floorTriangles) = RoomGeometryEngine.triangulatePolygon(world2D)

            // Floor triangles + optional ceiling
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
                        roomAccentHex = accent,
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
                            roomAccentHex = accent,
                            normal = Point3D(0f, -1f, 0f)
                        )
                    )
                }
            }

            // Subtle architectural parquet / tile seam lines inside rectangular room bounds
            val rb = RoomGeometryEngine.computeBounds(world2D)
            val plankStep = 0.68f
            var px = rb.minX + plankStep
            while (px < rb.maxX - 0.12f) {
                if (isPointInsidePolygon(Point2D(px, rb.centerY), ccwPts)) {
                    floorLines.add(
                        FloorLine3D(
                            start = Point3D(px, 0.004f, rb.minY + 0.08f),
                            end = Point3D(px, 0.004f, rb.maxY - 0.08f),
                            roomAccentHex = accent
                        )
                    )
                }
                px += plankStep
            }

            // Thick Solid Extruded Walls with Top Caps & Cutout Reveals
            val n = world2D.size
            for (wallIdx in 0 until n) {
                val a = world2D[wallIdx]
                val b = world2D[(wallIdx + 1) % n]
                val wallLen = RoomGeometryEngine.distance(a, b)
                if (wallLen < 0.05f) continue

                val ux = (b.x - a.x) / wallLen
                val uz = (b.y - a.y) / wallLen
                val nx = uz
                val nz = -ux
                val normalPos = Point3D(nx, 0f, nz)
                val normalNeg = Point3D(-nx, 0f, -nz)

                fun addSolidWallSection(t0: Float, t1: Float, y0: Float, y1: Float, addTopCap: Boolean) {
                    if (t1 - t0 < 0.02f || y1 - y0 < 0.02f) return
                    val ax = a.x + ux * t0
                    val az = a.y + uz * t0
                    val bx = a.x + ux * t1
                    val bz = a.y + uz * t1

                    val pA0 = Point3D(ax + nx * halfT, y0, az + nz * halfT)
                    val pB0 = Point3D(bx + nx * halfT, y0, bz + nz * halfT)
                    val pB1 = Point3D(bx + nx * halfT, y1, bz + nz * halfT)
                    val pA1 = Point3D(ax + nx * halfT, y1, az + nz * halfT)

                    val mA0 = Point3D(ax - nx * halfT, y0, az - nz * halfT)
                    val mB0 = Point3D(bx - nx * halfT, y0, bz - nz * halfT)
                    val mB1 = Point3D(bx - nx * halfT, y1, bz - nz * halfT)
                    val mA1 = Point3D(ax - nx * halfT, y1, az - nz * halfT)

                    // Outer & inner wall faces
                    faces.add(Face3D(listOf(pA0, pB0, pB1, pA1), FaceKind.WALL, accent, normalPos))
                    faces.add(Face3D(listOf(mB0, mA0, mA1, mB1), FaceKind.WALL, accent, normalNeg))

                    // Crisp Architectural Top Wall Cap (foam-core maquette rim!)
                    if (addTopCap) {
                        faces.add(Face3D(listOf(pA1, pB1, mB1, mA1), FaceKind.WALL_TOP, accent, Point3D(0f, 1f, 0f)))
                    }
                }

                fun addOpeningQuad(t0: Float, t1: Float, y0: Float, y1: Float, kind: FaceKind) {
                    if (t1 - t0 < 0.02f || y1 - y0 < 0.02f) return
                    val ax = a.x + ux * t0
                    val az = a.y + uz * t0
                    val bx = a.x + ux * t1
                    val bz = a.y + uz * t1
                    faces.add(
                        Face3D(
                            vertices = listOf(
                                Point3D(ax, y0, az),
                                Point3D(bx, y0, bz),
                                Point3D(bx, y1, bz),
                                Point3D(ax, y1, az)
                            ),
                            kind = kind,
                            roomAccentHex = accent,
                            normal = normalPos
                        )
                    )
                }

                val wallOpenings = room.openings
                    .filter { it.wallIndex == wallIdx }
                    .sortedBy { it.offsetFromStartMeters }

                var cursor = 0f
                for (op in wallOpenings) {
                    val startT = op.offsetFromStartMeters.coerceIn(cursor, wallLen)
                    val endT = (startT + op.widthMeters).coerceIn(startT, wallLen)
                    if (startT > cursor) {
                        addSolidWallSection(cursor, startT, 0f, h, addTopCap = true)
                    }
                    val sillY = op.sillHeightMeters.coerceIn(0f, h)
                    val topY = (op.sillHeightMeters + op.heightMeters).coerceIn(sillY, h)
                    // Window sill wall
                    if (sillY > 0.02f) {
                        addSolidWallSection(startT, endT, 0f, sillY, addTopCap = true)
                    }
                    // Header lintel above door/window
                    if (topY < h - 0.02f) {
                        addSolidWallSection(startT, endT, topY, h, addTopCap = true)
                    }
                    when (op.type) {
                        OpeningType.WINDOW -> addOpeningQuad(startT, endT, sillY, topY, FaceKind.GLASS_WINDOW)
                        OpeningType.DOOR -> addOpeningQuad(startT, endT, sillY, topY, FaceKind.DOOR_PANEL)
                        OpeningType.ARCHWAY -> Unit
                    }
                    cursor = endT
                }
                if (cursor < wallLen) {
                    addSolidWallSection(cursor, wallLen, 0f, h, addTopCap = true)
                }
            }

            // Detailed Multi-Part Architectural Miniature 3D Furniture
            if (includeFurniture) {
                for (item in room.furniture) {
                    buildDetailedFurniture(
                        faces = faces,
                        item = item,
                        originX = item.centerX + room.offsetX - cx,
                        originZ = item.centerY + room.offsetY - cz,
                        maxRoomH = h,
                        accent = accent
                    )
                }
            }
        }

        val radius = hypot(bounds.width * 0.5f, bounds.height * 0.5f).coerceAtLeast(2.0f)
        return Scene3D(
            faces = faces,
            floorLines = floorLines,
            center = Point3D(0f, maxHeight * 0.42f, 0f),
            boundingRadius = radius
        )
    }

    private fun buildDetailedFurniture(
        faces: MutableList<Face3D>,
        item: FurnitureItem,
        originX: Float,
        originZ: Float,
        maxRoomH: Float,
        accent: Long
    ) {
        val rad = item.rotationDeg * PI / 180.0
        val cosR = cos(rad).toFloat()
        val sinR = sin(rad).toFloat()
        val w = item.widthMeters
        val d = item.depthMeters
        val h = min(item.heightMeters, maxRoomH - 0.08f).coerceAtLeast(0.25f)

        fun addBox(
            localCx: Float,
            localCz: Float,
            bw: Float,
            bd: Float,
            y0: Float,
            y1: Float,
            kind: FaceKind
        ) {
            val hw = bw * 0.5f
            val hd = bd * 0.5f
            fun rot(lx: Float, lz: Float): Pair<Float, Float> {
                val x = localCx + lx
                val z = localCz + lz
                return (originX + x * cosR - z * sinR) to (originZ + x * sinR + z * cosR)
            }
            val (x0, z0) = rot(-hw, -hd)
            val (x1, z1) = rot(hw, -hd)
            val (x2, z2) = rot(hw, hd)
            val (x3, z3) = rot(-hw, hd)

            val b0 = Point3D(x0, y0, z0)
            val b1 = Point3D(x1, y0, z1)
            val b2 = Point3D(x2, y0, z2)
            val b3 = Point3D(x3, y0, z3)
            val t0 = Point3D(x0, y1, z0)
            val t1 = Point3D(x1, y1, z1)
            val t2 = Point3D(x2, y1, z2)
            val t3 = Point3D(x3, y1, z3)

            faces.add(Face3D(listOf(t0, t1, t2, t3), kind, accent, Point3D(0f, 1f, 0f)))
            faces.add(Face3D(listOf(b0, b1, t1, t0), kind, accent, Point3D(0f, 0f, -1f)))
            faces.add(Face3D(listOf(b1, b2, t2, t1), kind, accent, Point3D(1f, 0f, 0f)))
            faces.add(Face3D(listOf(b2, b3, t3, t2), kind, accent, Point3D(0f, 0f, 1f)))
            faces.add(Face3D(listOf(b3, b0, t0, t3), kind, accent, Point3D(-1f, 0f, 0f)))
        }

        when (item.type) {
            FurnitureType.SOFA -> {
                val seatH = h * 0.50f
                val armW = (w * 0.12f).coerceIn(0.14f, 0.24f)
                val backD = (d * 0.24f).coerceIn(0.16f, 0.26f)
                // Seat base
                addBox(0f, 0f, w, d, 0.06f, seatH, FaceKind.FURNITURE_FABRIC)
                // Backrest
                addBox(0f, -d * 0.5f + backD * 0.5f, w, backD, seatH, h, FaceKind.FURNITURE_FABRIC)
                // Left & Right armrests
                addBox(-w * 0.5f + armW * 0.5f, 0.04f, armW, d * 0.88f, seatH, h * 0.78f, FaceKind.FURNITURE_FABRIC)
                addBox(w * 0.5f - armW * 0.5f, 0.04f, armW, d * 0.88f, seatH, h * 0.78f, FaceKind.FURNITURE_FABRIC)
                // Accent throw cushions
                val cushW = (w - armW * 2) * 0.34f
                addBox(-cushW * 0.7f, -d * 0.16f, cushW, 0.18f, seatH, seatH + 0.22f, FaceKind.FURNITURE_ACCENT)
                addBox(cushW * 0.7f, -d * 0.16f, cushW, 0.18f, seatH, seatH + 0.22f, FaceKind.FURNITURE_ACCENT)
            }

            FurnitureType.BED -> {
                // Warm oak bed base + tall headboard
                addBox(0f, 0f, w, d, 0.04f, 0.26f, FaceKind.FURNITURE_WOOD)
                addBox(0f, -d * 0.5f + 0.06f, w + 0.04f, 0.12f, 0.26f, 1.05f, FaceKind.FURNITURE_WOOD)
                // Crisp light mattress + folded duvet blanket
                addBox(0f, 0.04f, w * 0.94f, d * 0.90f, 0.26f, 0.52f, FaceKind.FURNITURE_FABRIC)
                addBox(0f, d * 0.16f, w * 0.96f, d * 0.56f, 0.52f, 0.58f, FaceKind.FURNITURE_ACCENT)
                // Two soft pillows near headboard
                addBox(-w * 0.24f, -d * 0.30f, w * 0.36f, 0.38f, 0.52f, 0.65f, FaceKind.FURNITURE_FABRIC)
                addBox(w * 0.24f, -d * 0.30f, w * 0.36f, 0.38f, 0.52f, 0.65f, FaceKind.FURNITURE_FABRIC)
            }

            FurnitureType.TABLE -> {
                // Tabletop + 4 slim legs + 2 tucked chairs
                addBox(0f, 0f, w, d, h - 0.07f, h, FaceKind.FURNITURE_WOOD)
                val lx = w * 0.42f
                val lz = d * 0.40f
                addBox(-lx, -lz, 0.08f, 0.08f, 0.02f, h - 0.07f, FaceKind.FURNITURE_WOOD)
                addBox(lx, -lz, 0.08f, 0.08f, 0.02f, h - 0.07f, FaceKind.FURNITURE_WOOD)
                addBox(-lx, lz, 0.08f, 0.08f, 0.02f, h - 0.07f, FaceKind.FURNITURE_WOOD)
                addBox(lx, lz, 0.08f, 0.08f, 0.02f, h - 0.07f, FaceKind.FURNITURE_WOOD)
                // Minimalist chairs on both sides
                addBox(0f, -d * 0.58f, 0.44f, 0.42f, 0.04f, 0.46f, FaceKind.FURNITURE_FABRIC)
                addBox(0f, d * 0.58f, 0.44f, 0.42f, 0.04f, 0.46f, FaceKind.FURNITURE_FABRIC)
            }

            FurnitureType.KITCHEN_COUNTER -> {
                // Cabinet base + stone countertop + sink + induction cooktop
                addBox(0f, 0f, w, d, 0.02f, h - 0.06f, FaceKind.FURNITURE_WOOD)
                addBox(0f, 0f, w + 0.03f, d + 0.03f, h - 0.06f, h, FaceKind.FURNITURE_FABRIC)
                // Sink & induction plate along longest dimension
                if (d >= w) {
                    addBox(0f, -d * 0.24f, w * 0.62f, 0.58f, h, h + 0.025f, FaceKind.GLASS_WINDOW)
                    addBox(0f, d * 0.24f, w * 0.64f, 0.62f, h, h + 0.025f, FaceKind.FURNITURE_ACCENT)
                } else {
                    addBox(-w * 0.24f, 0f, 0.58f, d * 0.62f, h, h + 0.025f, FaceKind.GLASS_WINDOW)
                    addBox(w * 0.24f, 0f, 0.62f, d * 0.64f, h, h + 0.025f, FaceKind.FURNITURE_ACCENT)
                }
            }

            FurnitureType.DESK -> {
                addBox(0f, 0f, w, d, h - 0.06f, h, FaceKind.FURNITURE_WOOD)
                addBox(-w * 0.44f, 0f, 0.06f, d * 0.88f, 0.02f, h - 0.06f, FaceKind.FURNITURE_WOOD)
                addBox(w * 0.44f, 0f, 0.06f, d * 0.88f, 0.02f, h - 0.06f, FaceKind.FURNITURE_WOOD)
                // Studio Display monitor on desk + ergonomic chair
                addBox(0f, -d * 0.22f, 0.56f, 0.05f, h + 0.08f, h + 0.42f, FaceKind.FURNITURE_ACCENT)
                addBox(0f, d * 0.58f, 0.48f, 0.46f, 0.04f, 0.46f, FaceKind.FURNITURE_FABRIC)
            }

            FurnitureType.BATHTUB -> {
                // Ceramic rim + recessed spa aqua water basin
                addBox(0f, 0f, w, d, 0.02f, h, FaceKind.FURNITURE_FABRIC)
                addBox(0f, 0f, w * 0.84f, d * 0.76f, h, h + 0.02f, FaceKind.GLASS_WINDOW)
            }

            FurnitureType.WARDROBE -> {
                addBox(0f, 0f, w, d, 0.02f, h, FaceKind.FURNITURE_WOOD)
                addBox(0f, 0f, w * 0.90f, d * 0.92f, h, h + 0.02f, FaceKind.FURNITURE_FABRIC)
            }
        }
    }

    private fun isPointInsidePolygon(p: Point2D, poly: List<Point2D>): Boolean {
        var inside = false
        var j = poly.lastIndex
        for (i in poly.indices) {
            val pi = poly[i]
            val pj = poly[j]
            val intersect = ((pi.y > p.y) != (pj.y > p.y)) &&
                (p.x < (pj.x - pi.x) * (p.y - pi.y) / ((pj.y - pi.y).takeIf { kotlin.math.abs(it) > 1e-6f } ?: 1e-6f) + pi.x)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    /**
     * Generates an industry-standard Wavefront .OBJ 3D mesh file ready for Blender, SketchUp, AutoCAD, MeshLab.
     */
    fun exportToObj(project: HouseProject, onlyRoomId: String? = null): String {
        val rooms = if (onlyRoomId != null) project.rooms.filter { it.id == onlyRoomId } else project.rooms
        val sb = StringBuilder()
        sb.appendLine("# Groma - Wavefront 3D Architectural Mesh (.OBJ)")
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
     * Generates a scaled CAD architectural blueprint in SVG format (clean light architectural paper).
     */
    fun exportToSvg(
        project: HouseProject,
        onlyRoomId: String? = null,
        unitSystem: UnitSystem = UnitSystem.METRIC
    ): String {
        val rooms = if (onlyRoomId != null) project.rooms.filter { it.id == onlyRoomId } else project.rooms
        if (rooms.isEmpty()) return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"800\" height=\"600\"></svg>"

        val bounds = RoomGeometryEngine.computeHouseBounds(rooms)
        val scale = 80f
        val padding = 90f
        val svgW = (bounds.width * scale + padding * 2).toInt().coerceAtLeast(640)
        val svgH = (bounds.height * scale + padding * 2 + 60).toInt().coerceAtLeast(480)

        fun sx(x: Float) = (x - bounds.minX) * scale + padding
        fun sy(y: Float) = (y - bounds.minY) * scale + padding

        val metrics = RoomGeometryEngine.computeHouseMetrics(project.copy(rooms = rooms))
        val sb = StringBuilder()
        sb.appendLine("""<svg xmlns="http://www.w3.org/2000/svg" width="$svgW" height="$svgH" viewBox="0 0 $svgW $svgH">""")
        sb.appendLine("""  <rect width="100%" height="100%" fill="#FFFFFF" />""")

        sb.appendLine("""  <g stroke="#ECEEF2" stroke-width="1">""")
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

        val drawnLabelCenters = mutableListOf<Point2D>()

        for (room in rooms) {
            val wc = RoomGeometryEngine.worldCorners(room)
            if (wc.size < 3) continue
            val rm = RoomGeometryEngine.computeRoomMetrics(room)
            val colorHex = String.format("#%06X", room.category.accentColorHex and 0xFFFFFF)

            val polyPts = wc.joinToString(" ") { String.format(Locale.US, "%.1f,%.1f", sx(it.x), sy(it.y)) }
            sb.appendLine("""  <polygon points="$polyPts" fill="$colorHex" fill-opacity="0.10" stroke="#1D1D1F" stroke-width="4.5" stroke-linejoin="round" />""")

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
                    OpeningType.DOOR -> "#C68642"
                    OpeningType.WINDOW -> "#3A9BDC"
                    OpeningType.ARCHWAY -> "#28A745"
                }
                sb.appendLine(String.format(Locale.US, """  <line x1="%.1f" y1="%.1f" x2="%.1f" y2="%.1f" stroke="%s" stroke-width="6" />""", x1, y1, x2, y2, stroke))
            }

            // Wall length dimension pills along each wall
            for (i in wc.indices) {
                val a = wc[i]
                val b = wc[(i + 1) % wc.size]
                val len = RoomGeometryEngine.distance(a, b)
                val mx = sx((a.x + b.x) * 0.5f)
                val my = sy((a.y + b.y) * 0.5f)
                val candidate = Point2D(mx, my)
                if (drawnLabelCenters.any { RoomGeometryEngine.distance(it, candidate) < 52f }) continue
                drawnLabelCenters.add(candidate)

                val label = RoomGeometryEngine.formatLength(len, unitSystem)
                val boxW = 54f
                val boxH = 20f
                sb.appendLine(
                    String.format(
                        Locale.US,
                        """  <rect x="%.1f" y="%.1f" width="%.1f" height="%.1f" rx="10" fill="#FFFFFF" stroke="#D9DCE3" stroke-width="1.2" />""",
                        mx - boxW * 0.5f, my - boxH * 0.5f, boxW, boxH
                    )
                )
                sb.appendLine(
                    String.format(
                        Locale.US,
                        """  <text x="%.1f" y="%.1f" fill="#1D1D1F" font-family="sans-serif" font-size="11" font-weight="bold" text-anchor="middle" dy="4">%s</text>""",
                        mx, my, label
                    )
                )
            }

            val centroid = RoomGeometryEngine.polygonCentroid(wc)
            val cx = sx(centroid.x)
            val cy = sy(centroid.y)
            sb.appendLine(
                String.format(
                    Locale.US,
                    """  <text x="%.1f" y="%.1f" fill="#1D1D1F" font-family="sans-serif" font-size="14" font-weight="bold" text-anchor="middle">%s</text>""",
                    cx, cy - 4f, escapeXml(room.name)
                )
            )
            sb.appendLine(
                String.format(
                    Locale.US,
                    """  <text x="%.1f" y="%.1f" fill="%s" font-family="sans-serif" font-size="12" font-weight="bold" text-anchor="middle">%s</text>""",
                    cx, cy + 14f, colorHex, RoomGeometryEngine.formatArea(rm.floorAreaSqm, unitSystem)
                )
            )
        }

        val footerY = svgH - 22
        sb.appendLine("""  <text x="24" y="$footerY" fill="#1D1D1F" font-family="sans-serif" font-size="14" font-weight="bold">${escapeXml(project.name)} — ${RoomGeometryEngine.formatArea(metrics.totalFloorAreaSqm, unitSystem)} (${metrics.roomCount} stanze)</text>""")
        sb.appendLine("""  <text x="${svgW - 24}" y="$footerY" fill="#6E6E73" font-family="sans-serif" font-size="11" text-anchor="end">Groma Architectural Blueprint</text>""")
        sb.appendLine("</svg>")
        return sb.toString()
    }

    fun exportTechnicalReport(project: HouseProject, unitSystem: UnitSystem): String {
        val house = RoomGeometryEngine.computeHouseMetrics(project)
        val sb = StringBuilder()
        sb.appendLine("==================================================")
        sb.appendLine("GROMA — RILIEVO PLANIMETRICO & COMPUTO")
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
            if (room.fromPlanCornerIndices.isNotEmpty()) {
                val labels = room.fromPlanCornerIndices.sorted().joinToString(", ") { "A${it + 1}" }
                sb.appendLine("   - Angoli da pianta (stimati): $labels")
            }
            sb.appendLine()
        }
        return sb.toString()
    }

    private fun escapeXml(input: String): String =
        input.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
