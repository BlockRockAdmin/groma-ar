package com.linkvibes.groma

import com.linkvibes.groma.data.FloorPlanStorage
import com.linkvibes.groma.data.ProjectFileStore
import com.linkvibes.groma.data.ProjectLoadOutcome
import com.linkvibes.groma.data.ProjectRepository
import com.linkvibes.groma.domain.geometry.FloorPlanOverlayMath
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.geometry.ScaleCalibrationResult
import com.linkvibes.groma.domain.model.FloorPlanReference
import com.linkvibes.groma.domain.model.HouseProject
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.RoomModel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class FloorPlanOverlayTest {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun legacySavedProjectJson_withoutBackgroundPlanField_andSingleScaleField_deserializeCleanly() {
        val legacyJson = """
            [
              {
                "id": "proj-legacy-1",
                "name": "Casa Vecchia",
                "subtitle": "Piano 2",
                "rooms": [
                  {
                    "id": "room-legacy-1",
                    "name": "Soggiorno",
                    "category": "LIVING",
                    "corners": [
                      { "x": 0.0, "y": 0.0 },
                      { "x": 4.5, "y": 0.0 },
                      { "x": 4.5, "y": 3.2 },
                      { "x": 0.0, "y": 3.2 }
                    ],
                    "ceilingHeightMeters": 2.8,
                    "wallThicknessMeters": 0.14,
                    "offsetX": 0.0,
                    "offsetY": 0.0,
                    "openings": [
                      {
                        "id": "op-1",
                        "wallIndex": 0,
                        "type": "DOOR",
                        "offsetFromStartMeters": 1.2,
                        "widthMeters": 0.9,
                        "heightMeters": 2.1,
                        "sillHeightMeters": 0.0
                      }
                    ],
                    "furniture": [],
                    "scannedWithArCore": true,
                    "depthSamplesCount": 0,
                    "createdAtMillis": 1700000000000
                  },
                  {
                    "id": "room-v1-plan",
                    "name": "Cucina v1",
                    "corners": [
                      { "x": 0.0, "y": 0.0 },
                      { "x": 4.0, "y": 0.0 },
                      { "x": 4.0, "y": 3.0 },
                      { "x": 0.0, "y": 3.0 }
                    ],
                    "backgroundPlan": {
                      "imageFileName": "plan_old.jpg",
                      "imageWidthPx": 1600,
                      "imageHeightPx": 1200,
                      "metersPerPixel": 0.01,
                      "opacity": 0.5
                    }
                  }
                ],
                "updatedAtMillis": 1700000000000
              }
            ]
        """.trimIndent()

        val decoded = json.decodeFromString<List<HouseProject>>(legacyJson)
        assertEquals(1, decoded.size)
        val project = decoded[0]
        assertEquals(2, project.rooms.size)
        assertNull("Legacy saved room must default backgroundPlan to null", project.rooms[0].backgroundPlan)

        val v1Plan = project.rooms[1].backgroundPlan
        assertNotNull(v1Plan)
        assertEquals(0.01f, v1Plan!!.effectiveMetersPerPixelX, 1e-6f)
        assertEquals(0.01f, v1Plan.effectiveMetersPerPixelY, 1e-6f)
    }

    @Test
    fun exportProjectJson_stripsLocalBackgroundPlanReference() {
        val roomWithPlan = RoomModel(
            name = "Cucina",
            corners = listOf(Point2D(0f, 0f), Point2D(4f, 0f), Point2D(4f, 3f), Point2D(0f, 3f)),
            openings = listOf(
                Opening(
                    wallIndex = 0,
                    type = OpeningType.WINDOW,
                    offsetFromStartMeters = 1.0f,
                    widthMeters = 1.2f,
                    heightMeters = 1.4f,
                    sillHeightMeters = 0.9f
                )
            ),
            backgroundPlan = FloorPlanReference(
                imageFileName = "plan_private_local_1234.jpg",
                imageWidthPx = 1800,
                imageHeightPx = 1200,
                metersPerPixel = 0.008f,
                metersPerPixelX = 0.0075f,
                metersPerPixelY = 0.0085f,
                opacity = 0.6f
            )
        )
        val project = HouseProject(
            name = "Appartamento Test",
            rooms = listOf(roomWithPlan)
        )

        val exported = ProjectRepository.serializeProjectForExport(project, json)
        assertFalse(
            "Exported JSON must never reference local background plan files",
            exported.contains("plan_private_local_1234.jpg")
        )
        val reparsed = json.decodeFromString<HouseProject>(exported)
        assertEquals(1, reparsed.rooms.size)
        assertNull(reparsed.rooms[0].backgroundPlan)
        assertEquals(4, reparsed.rooms[0].corners.size)
        assertEquals(1, reparsed.rooms[0].openings.size)
    }

    @Test
    fun downsampleAndInSampleSize_capsLongestSideAt2048px() {
        val (w1, h1) = FloorPlanOverlayMath.computeDownsampleDimensions(4032, 3024)
        assertEquals(2048, w1)
        assertEquals(1536, h1)

        val (w2, h2) = FloorPlanOverlayMath.computeDownsampleDimensions(3000, 6000)
        assertEquals(1024, w2)
        assertEquals(2048, h2)

        val (w3, h3) = FloorPlanOverlayMath.computeDownsampleDimensions(1200, 900)
        assertEquals(1200, w3)
        assertEquals(900, h3)

        assertTrue(FloorPlanOverlayMath.computeInSampleSize(8192, 6144) >= 4)
        assertEquals(1, FloorPlanOverlayMath.computeInSampleSize(1600, 1200))
    }

    @Test
    fun quadCornerOrderingAndRectifiedSize_handlesArbitraryTapOrderAndRejectsNonConvex() {
        val tl = Point2D(120f, 100f)
        val tr = Point2D(1080f, 140f)
        val br = Point2D(1120f, 820f)
        val bl = Point2D(90f, 790f)

        val ordered = FloorPlanOverlayMath.orderQuadCornersClockwise(listOf(br, tl, bl, tr))
        assertNotNull(ordered)
        assertEquals(listOf(tl, tr, br, bl), ordered)

        val outSize = FloorPlanOverlayMath.computeRectifiedOutputSize(ordered!!)
        assertNotNull(outSize)
        assertTrue(outSize!!.first in 950..2048)
        assertTrue(outSize.second in 650..2048)

        val concave = listOf(
            Point2D(100f, 100f),
            Point2D(900f, 100f),
            Point2D(500f, 900f),
            Point2D(500f, 350f)
        )
        assertNull(FloorPlanOverlayMath.orderQuadCornersClockwise(concave))
    }

    /**
     * Exact 3D pinhole projection of an A4 architectural sheet photographed at 20° and 30° tilt,
     * followed by exact 4-point projective rectification (mirroring Android's Matrix.setPolyToPoly)
     * into `computeRectifiedOutputSize` (which foreshortens the tilted axis by ~15% at 20° and ~27%
     * at 30°). Verifies that 2-wall anisotropic scale calibration recovers both perpendicular and
     * oblique control walls well within 5 cm!
     */
    @Test
    fun perspectiveRectifiedA4At20And30Deg_twoWallAnisotropicScale_controlWallWithin5cm() {
        // Real sheet represents 11.88 m x 8.40 m (exact A4 landscape ratio 297:210)
        val sheetW = 11.88
        val sheetH = 8.40

        // Sheet corners in local sheet meters (centered at origin)
        val sheetCorners = listOf(
            -sheetW * 0.5 to -sheetH * 0.5, // TL
            sheetW * 0.5 to -sheetH * 0.5,  // TR
            sheetW * 0.5 to sheetH * 0.5,   // BR
            -sheetW * 0.5 to sheetH * 0.5   // BL
        )

        // Two calibration walls drawn on the sheet (perpendicular, even slightly rotated by 7° on sheet!)
        val wall1Start = -4.0 to -2.2
        val wall1End = 1.6 to -1.5      // true length = hypot(5.6, 0.7) = 5.6436 m
        val wall1Len = hypot(wall1End.first - wall1Start.first, wall1End.second - wall1Start.second).toFloat()

        // Wall 2 perpendicular to wall 1
        val wall2Start = -3.2 to -2.5
        val wall2End = -3.2 - 0.5 to -2.5 + 4.0 // true length = hypot(-0.5, 4.0) = 4.0311 m
        val wall2Len = hypot(wall2End.first - wall2Start.first, wall2End.second - wall2Start.second).toFloat()

        // Independent control walls (1 vertical wall + 1 oblique diagonal wall)
        val ctrlVertStart = 2.8 to -3.0
        val ctrlVertEnd = 2.8 to 2.4    // true length = 5.40 m
        val ctrlVertTrue = 5.40f

        val ctrlDiagStart = -3.5 to 2.8
        val ctrlDiagEnd = 2.5 to -1.7   // true length = hypot(6.0, -4.5) = 7.50 m
        val ctrlDiagTrue = 7.50f

        for (tiltDeg in listOf(20.0, 30.0)) {
            val tiltRad = tiltDeg * PI / 180.0
            val cosT = cos(tiltRad)
            val sinT = sin(tiltRad)
            val camDist = 18.0
            val focalPx = 1800.0
            val imgCx = 1000.0
            val imgCy = 800.0

            // Project sheet point (X, Y, 0) tilted around X axis by tiltDeg onto pinhole camera
            fun projectPhoto(pt: Pair<Double, Double>): Point2D {
                val x = pt.first
                val y = pt.second
                val yc = y * cosT
                val zc = camDist + y * sinT
                val u = imgCx + focalPx * (x / zc)
                val v = imgCy + focalPx * (yc / zc)
                return Point2D(u.toFloat(), v.toFloat())
            }

            val photoQuad = sheetCorners.map { projectPhoto(it) }
            val ordered = FloorPlanOverlayMath.orderQuadCornersClockwise(photoQuad)!!
            val (outW, outH) = FloorPlanOverlayMath.computeRectifiedOutputSize(ordered)!!

            // Solve exact 3x3 homography H mapping ordered[0..3] -> (0,0),(outW,0),(outW,outH),(0,outH)
            val dstQuad = listOf(
                Point2D(0f, 0f),
                Point2D(outW.toFloat(), 0f),
                Point2D(outW.toFloat(), outH.toFloat()),
                Point2D(0f, outH.toFloat())
            )
            val hMat = solveHomography(ordered, dstQuad)

            fun rectifyPoint(pt: Pair<Double, Double>): Point2D = applyHomography(hMat, projectPhoto(pt))

            val r1a = rectifyPoint(wall1Start)
            val r1b = rectifyPoint(wall1End)
            val r2a = rectifyPoint(wall2Start)
            val r2b = rectifyPoint(wall2End)

            val scaleRes = FloorPlanOverlayMath.solveAnisotropicScale(
                p1a = r1a,
                p1b = r1b,
                realLength1Meters = wall1Len,
                p2a = r2a,
                p2b = r2b,
                realLength2Meters = wall2Len
            )
            assertTrue("Tilt $tiltDeg° must produce valid anisotropic scale, got $scaleRes", scaleRes is ScaleCalibrationResult.Valid)
            val valid = scaleRes as ScaleCalibrationResult.Valid

            // Measure vertical control wall (5.40 m) with calibrated (sx, sy) -> must be within 5 cm!
            val cvA = rectifyPoint(ctrlVertStart)
            val cvB = rectifyPoint(ctrlVertEnd)
            val measuredVert = hypot(
                (cvB.x - cvA.x) * valid.metersPerPixelX,
                (cvB.y - cvA.y) * valid.metersPerPixelY
            )
            assertEquals(
                "Vertical control wall at $tiltDeg° tilt must be within 5 cm",
                ctrlVertTrue,
                measuredVert,
                0.05f
            )

            // Measure oblique diagonal control wall (7.50 m) with calibrated (sx, sy) -> must be within 5 cm!
            val cdA = rectifyPoint(ctrlDiagStart)
            val cdB = rectifyPoint(ctrlDiagEnd)
            val measuredDiag = hypot(
                (cdB.x - cdA.x) * valid.metersPerPixelX,
                (cdB.y - cdA.y) * valid.metersPerPixelY
            )
            assertEquals(
                "Diagonal control wall at $tiltDeg° tilt must be within 5 cm",
                ctrlDiagTrue,
                measuredDiag,
                0.05f
            )

            // Confirm single-scale naive calibration would have been severely off at 20° and 30°!
            val naiveIso = FloorPlanOverlayMath.computeMetersPerPixel(r1a, r1b, wall1Len)!!
            val naiveVert = hypot(cvB.x - cvA.x, cvB.y - cvA.y) * naiveIso
            assertTrue(
                "Naive single scale at $tiltDeg° should exhibit strong foreshortening error (> 25 cm), was ${abs(naiveVert - ctrlVertTrue)}",
                abs(naiveVert - ctrlVertTrue) > 0.25f
            )
        }
    }

    @Test
    fun anisotropicScale_rejectsParallelOrSingularWallsAndWarnsOver3Percent() {
        // Nearly parallel walls -> MUST reject with «Scegli due pareti perpendicolari»
        val parallel = FloorPlanOverlayMath.solveAnisotropicScale(
            p1a = Point2D(0f, 0f), p1b = Point2D(500f, 0f), realLength1Meters = 5.0f,
            p2a = Point2D(0f, 100f), p2b = Point2D(400f, 20f), realLength2Meters = 4.0f
        )
        assertTrue(parallel is ScaleCalibrationResult.Invalid)
        assertEquals("Scegli due pareti perpendicolari", (parallel as ScaleCalibrationResult.Invalid).reasonIt)

        // 45° and 135° walls (singular for pure X/Y scaling) -> MUST reject
        val diagSingular = FloorPlanOverlayMath.solveAnisotropicScale(
            p1a = Point2D(0f, 0f), p1b = Point2D(300f, 300f), realLength1Meters = 4.24f,
            p2a = Point2D(300f, 0f), p2b = Point2D(0f, 300f), realLength2Meters = 4.24f
        )
        assertTrue(diagSingular is ScaleCalibrationResult.Invalid)
        assertEquals("Scegli due pareti perpendicolari", (diagSingular as ScaleCalibrationResult.Invalid).reasonIt)

        // Two flat perpendicular walls whose scales differ by 5% -> valid, but exceedsThreePercentWarning == true
        val mismatch = FloorPlanOverlayMath.solveAnisotropicScale(
            p1a = Point2D(0f, 0f), p1b = Point2D(500f, 0f), realLength1Meters = 5.00f, // sx = 0.0100
            p2a = Point2D(0f, 0f), p2b = Point2D(0f, 400f), realLength2Meters = 4.20f  // sy = 0.0105 (4.76% diff)
        )
        assertTrue(mismatch is ScaleCalibrationResult.Valid)
        val ok = mismatch as ScaleCalibrationResult.Valid
        assertTrue("4.76% difference must trigger > 3% warning", ok.exceedsThreePercentWarning)
        assertEquals(0.0100f, ok.metersPerPixelX, 1e-5f)
        assertEquals(0.0105f, ok.metersPerPixelY, 1e-5f)
    }

    @Test
    fun exifOrientationPointTransform_correctlyMapsAll8TagsIncluding5And7() {
        val p = Point2D(3f, 7f)

        // 1: NORMAL -> (3, 7)
        assertPointEquals(Point2D(3f, 7f), FloorPlanOverlayMath.applyExifTransformToPoint(p, 1))
        // 2: FLIP_HORIZONTAL -> (-3, 7)
        assertPointEquals(Point2D(-3f, 7f), FloorPlanOverlayMath.applyExifTransformToPoint(p, 2))
        // 3: ROTATE_180 -> (-3, -7)
        assertPointEquals(Point2D(-3f, -7f), FloorPlanOverlayMath.applyExifTransformToPoint(p, 3))
        // 4: FLIP_VERTICAL -> (3, -7)
        assertPointEquals(Point2D(3f, -7f), FloorPlanOverlayMath.applyExifTransformToPoint(p, 4))
        // 5: TRANSPOSE (reflect across main diagonal x <-> y) -> (7, 3)
        assertPointEquals(Point2D(7f, 3f), FloorPlanOverlayMath.applyExifTransformToPoint(p, 5))
        // 6: ROTATE_90 CW -> (-7, 3)
        assertPointEquals(Point2D(-7f, 3f), FloorPlanOverlayMath.applyExifTransformToPoint(p, 6))
        // 7: TRANSVERSE (reflect across anti-diagonal) -> (-7, -3)
        assertPointEquals(Point2D(-7f, -3f), FloorPlanOverlayMath.applyExifTransformToPoint(p, 7))
        // 8: ROTATE_270 CW -> (7, -3)
        assertPointEquals(Point2D(7f, -3f), FloorPlanOverlayMath.applyExifTransformToPoint(p, 8))
    }

    @Test
    fun orphanFloorPlanCleanup_deletesUnreferencedFilesAndKeepsActiveOnes() {
        val tmpDir = Files.createTempDirectory("groma_floorplans_test").toFile()
        try {
            val keepFile = File(tmpDir, "plan_room_saved.jpg").apply { writeText("img1") }
            val orphan1 = File(tmpDir, "plan_orphan_crash.jpg").apply { writeText("img2") }
            val orphan2 = File(tmpDir, "plan_orphan_demo.jpg").apply { writeText("img3") }

            val removedCount = FloorPlanStorage.deleteOrphanFilesInDir(
                dir = tmpDir,
                referencedFileNames = setOf("plan_room_saved.jpg")
            )
            assertEquals(2, removedCount)
            assertTrue("Referenced floor plan must be preserved", keepFile.exists())
            assertFalse("Orphan 1 must be deleted", orphan1.exists())
            assertFalse("Orphan 2 must be deleted", orphan2.exists())
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun truncatedProjectsFile_createsBakBackup_doesNotOverwrite_andPreservesFloorPlans() = runTest {
        val tmpDir = Files.createTempDirectory("groma_repo_corrupt_test").toFile()
        try {
            val storageFile = File(tmpDir, "groma_projects_v1.json")
            val floorPlansDir = File(tmpDir, "floorplans").apply { mkdirs() }
            val truncatedPayload = """[{"id":"p1","name":"Casa mia","rooms":[{"id":"r1","name":"Cuc"""
            storageFile.writeText(truncatedPayload, Charsets.UTF_8)
            val preciousPlan = File(floorPlansDir, "plan_user_important.jpg").apply {
                writeText("precious-floorplan-bytes")
            }

            val store = ProjectFileStore(
                storageFile = storageFile,
                floorPlansDir = floorPlansDir,
                json = json,
                readBytesOrNull = { f -> if (f.exists()) f.readBytes() else null },
                writeBytesAtomic = { f, bytes ->
                    val tmp = File(f.parentFile, "${f.name}.tmp")
                    tmp.writeBytes(bytes)
                    Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            )

            val outcome = store.loadOrSeed { ProjectRepository.createDemoApartment() }
            assertTrue("Truncated JSON must yield Corrupted outcome, got $outcome", outcome is ProjectLoadOutcome.Corrupted)
            val corrupted = outcome as ProjectLoadOutcome.Corrupted
            assertTrue(corrupted.backupSucceeded)
            assertTrue("Warning message must be non-blank", corrupted.warningMessageIt.isNotBlank())
            assertTrue("Backup groma_projects_v1.bak must exist", store.primaryBackupFile.exists())
            assertEquals("Backup must keep exact truncated bytes", truncatedPayload, store.primaryBackupFile.readText(Charsets.UTF_8))
            assertEquals("Original file must NOT be overwritten with demo", truncatedPayload, storageFile.readText(Charsets.UTF_8))
            assertTrue("Floor plan JPEG must NOT be deleted when archive is corrupted", preciousPlan.exists())

            // Also verify persist() returns an error string (never silently swallows) when write fails
            val failingStore = ProjectFileStore(
                storageFile = File(tmpDir, "unwritable_dir").apply { mkdirs() },
                floorPlansDir = floorPlansDir,
                json = json,
                readBytesOrNull = { null },
                writeBytesAtomic = { _, _ -> throw java.io.IOException("Disk full") }
            )
            val persistErr = failingStore.persist(listOf(ProjectRepository.createDemoApartment()))
            assertNotNull("Persist failure must surface an error message", persistErr)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun corruptedArchive_thenNewProject_thenRestart_preservesFloorPlansAndNeverOverwritesBak() = runTest {
        val tmpDir = Files.createTempDirectory("groma_repo_bak_lifecycle_test").toFile()
        try {
            val storageFile = File(tmpDir, "groma_projects_v1.json")
            val floorPlansDir = File(tmpDir, "floorplans").apply { mkdirs() }
            val truncated1 = """[{"id":"p1","name":"Casa vecchia","rooms":[{"id":"r1"""
            storageFile.writeText(truncated1, Charsets.UTF_8)
            val planOnlyInBak = File(floorPlansDir, "plan_in_bak_only.jpg").apply {
                writeText("important-plan-image")
            }

            fun newStore(clockMs: Long = 1798840000000L) = ProjectFileStore(
                storageFile = storageFile,
                floorPlansDir = floorPlansDir,
                json = json,
                readBytesOrNull = { f -> if (f.exists()) f.readBytes() else null },
                writeBytesAtomic = { f, bytes ->
                    val tmp = File(f.parentFile, "${f.name}.tmp")
                    tmp.writeBytes(bytes)
                    Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
                },
                clockMillis = { clockMs }
            )

            // 1. Corrupted archive on startup -> creates groma_projects_v1.bak, preserves floor plan
            val store1 = newStore()
            val out1 = store1.loadOrSeed { ProjectRepository.createDemoApartment() }
            assertTrue(out1 is ProjectLoadOutcome.Corrupted)
            assertTrue(store1.primaryBackupFile.exists())
            assertTrue(planOnlyInBak.exists())

            // 2. User creates a new project -> groma_projects_v1.json becomes valid again
            val newProj = HouseProject(name = "Nuovo Progetto", rooms = emptyList())
            assertNull(store1.persist(listOf(newProj)))

            // 3. App restarts -> loads valid new project, but MUST NOT delete floorplans while .bak exists!
            val store2 = newStore()
            val out2 = store2.loadOrSeed { ProjectRepository.createDemoApartment() }
            assertTrue("Restart must load the new valid project", out2 is ProjectLoadOutcome.Loaded)
            assertEquals("Nuovo Progetto", (out2 as ProjectLoadOutcome.Loaded).projects[0].name)
            assertTrue(
                "Floor plan referenced only in .bak must still exist after restart",
                planOnlyInBak.exists()
            )

            // 4. Second corruption later -> MUST NOT overwrite existing groma_projects_v1.bak, must add timestamp!
            val truncated2 = """[{"id":"p2","broken":"""
            storageFile.writeText(truncated2, Charsets.UTF_8)
            val store3 = newStore(clockMs = 1798844400000L)
            val out3 = store3.loadOrSeed { ProjectRepository.createDemoApartment() }
            assertTrue(out3 is ProjectLoadOutcome.Corrupted)
            val bak2 = (out3 as ProjectLoadOutcome.Corrupted).backupFile
            assertNotNull(bak2)
            assertTrue("Second backup must have timestamp in name", bak2!!.name.startsWith("groma_projects_v1-") && bak2.name.endsWith(".bak"))
            assertEquals("First .bak must NEVER be overwritten", truncated1, store3.primaryBackupFile.readText(Charsets.UTF_8))
            assertEquals("Timestamped .bak must keep second corrupted bytes", truncated2, bak2.readText(Charsets.UTF_8))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun failedBackupCopy_locksAllSavesAndProtectsOriginalFile() = runTest {
        val tmpDir = Files.createTempDirectory("groma_repo_bak_fail_test").toFile()
        try {
            val storageFile = File(tmpDir, "groma_projects_v1.json")
            val floorPlansDir = File(tmpDir, "floorplans").apply { mkdirs() }
            val originalDamaged = """[{"id":"only-copy","rooms":["""
            storageFile.writeText(originalDamaged, Charsets.UTF_8)
            val planFile = File(floorPlansDir, "plan_protected.jpg").apply { writeText("img") }

            val store = ProjectFileStore(
                storageFile = storageFile,
                floorPlansDir = floorPlansDir,
                json = json,
                readBytesOrNull = { f -> if (f.exists()) f.readBytes() else null },
                writeBytesAtomic = { f, bytes -> f.writeBytes(bytes) },
                writeBackupFile = { _, _ -> throw java.io.IOException("No space left for .bak") }
            )

            val outcome = store.loadOrSeed { ProjectRepository.createDemoApartment() }
            assertTrue(outcome is ProjectLoadOutcome.Corrupted)
            val corrupted = outcome as ProjectLoadOutcome.Corrupted
            assertFalse(corrupted.backupSucceeded)
            assertNull(corrupted.backupFile)
            assertTrue(store.writesLockedBecauseBackupFailed)
            assertTrue("Warning must mention salvataggi bloccati / unica copia", corrupted.warningMessageIt.contains("unica copia"))

            // Any subsequent save attempt MUST be blocked so the sole remaining original file is untouched
            val saveErr = store.persist(listOf(HouseProject(name = "Should Not Overwrite", rooms = emptyList())))
            assertNotNull("Save must be blocked when .bak creation failed", saveErr)
            assertEquals("Original file must stay untouched", originalDamaged, storageFile.readText(Charsets.UTF_8))
            assertTrue("Floor plan must stay untouched", planFile.exists())
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun missingProjectsFile_seedsDemoOnce_andValidLoadPreservesUserData() = runTest {
        val tmpDir = Files.createTempDirectory("groma_repo_seed_test").toFile()
        try {
            val storageFile = File(tmpDir, "groma_projects_v1.json")
            val floorPlansDir = File(tmpDir, "floorplans").apply { mkdirs() }
            val strayOrphan = File(floorPlansDir, "plan_stray.jpg").apply { writeText("old") }

            val store = ProjectFileStore(
                storageFile = storageFile,
                floorPlansDir = floorPlansDir,
                json = json,
                readBytesOrNull = { f -> if (f.exists()) f.readBytes() else null },
                writeBytesAtomic = { f, bytes ->
                    val tmp = File(f.parentFile, "${f.name}.tmp")
                    tmp.writeBytes(bytes)
                    Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            )

            // File does not exist -> seeds demo and cleans stray orphan
            val seeded = store.loadOrSeed { ProjectRepository.createDemoApartment() }
            assertTrue(seeded is ProjectLoadOutcome.SeededDemo)
            assertTrue(storageFile.exists())
            assertFalse("Stray orphan should be cleaned on clean seed", strayOrphan.exists())
            assertFalse("No .bak file on healthy seed", store.primaryBackupFile.exists())
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun savedRoomAlignment_keepsFloorPlanAlignedToEveryRoomCorner() {
        // Anisotropic floor plan image (1600x1200 px, sx=0.009 m/px, sy=0.011 m/px)
        val initialRef = FloorPlanReference(
            imageFileName = "plan_test.jpg",
            imageWidthPx = 1600,
            imageHeightPx = 1200,
            metersPerPixel = 0.010f,
            metersPerPixelX = 0.009f,
            metersPerPixelY = 0.011f,
            opacity = 0.6f
        )

        // User traces an L-shape tilted by 23° directly over specific pixels of the floor plan
        val rad23 = 23.0 * PI / 180.0
        val c = cos(rad23).toFloat()
        val s = sin(rad23).toFloat()
        val baseL = listOf(
            Point2D(0f, 0f), Point2D(5f, 0f), Point2D(5f, 2f),
            Point2D(3f, 2f), Point2D(3f, 4f), Point2D(0f, 4f)
        )
        // Place tilted room at an arbitrary non-zero offset on the floor plan sheet
        val tracedWorldCorners = baseL.map { p ->
            RoomGeometryEngine.roundToCm(
                Point2D(
                    x = (p.x * c - p.y * s) - 1.85f,
                    y = (p.x * s + p.y * c) - 1.40f
                )
            )
        }
        // Record the exact pixel on the floor plan image lying under each traced corner before save
        val tracedPixelsOnPlan = tracedWorldCorners.map { corner ->
            FloorPlanOverlayMath.roomMetersToPlanPixel(corner, initialRef)!!
        }

        // Save room -> rotates & translates corners so wall 0 aligns with X/Y axes
        val aligned = RoomGeometryEngine.alignRoomToFirstWallAxesWithTransform(tracedWorldCorners)
        val savedRef = initialRef.copy(
            rotationDeg = aligned.rotationDeg,
            offsetX = aligned.translationX,
            offsetY = aligned.translationY
        )

        // Verify EVERY corner of the saved room still lands on the EXACT same pixel of the floor plan!
        assertEquals(tracedWorldCorners.size, aligned.corners.size)
        for (i in aligned.corners.indices) {
            val savedCorner = aligned.corners[i]
            val mappedRoomPt = FloorPlanOverlayMath.planPixelToRoomMeters(tracedPixelsOnPlan[i], savedRef)
            assertEquals("Corner $i X must match floor plan point", savedCorner.x, mappedRoomPt.x, 0.015f)
            assertEquals("Corner $i Y must match floor plan point", savedCorner.y, mappedRoomPt.y, 0.015f)

            val mappedPixelBack = FloorPlanOverlayMath.roomMetersToPlanPixel(savedCorner, savedRef)!!
            // 1 cm rounding corresponds to <= 1.2 px at 0.009 m/px
            assertEquals("Corner $i pixel U round-trip", tracedPixelsOnPlan[i].x, mappedPixelBack.x, 1.5f)
            assertEquals("Corner $i pixel V round-trip", tracedPixelsOnPlan[i].y, mappedPixelBack.y, 1.5f)
        }

        // Verify default values (0f) when decoding a JSON without rotationDeg/offsetX/offsetY
        val oldPlanJson = """{"imageFileName":"p.jpg","imageWidthPx":1000,"imageHeightPx":800,"metersPerPixel":0.01}"""
        val decodedRef = json.decodeFromString<FloorPlanReference>(oldPlanJson)
        assertEquals(0f, decodedRef.rotationDeg, 1e-6f)
        assertEquals(0f, decodedRef.offsetX, 1e-6f)
        assertEquals(0f, decodedRef.offsetY, 1e-6f)
    }

    @Test
    fun scaleCalibrationAndManualGridRounding_uses1cmWithPlanAndAnisotropicScreenRect() {
        assertEquals(2.35f, FloorPlanOverlayMath.snapManualGridCoordinate(2.347f, hasBackgroundPlan = true), 1e-4f)
        assertEquals(2.30f, FloorPlanOverlayMath.snapManualGridCoordinate(2.347f, hasBackgroundPlan = false), 1e-4f)
        assertEquals(-1.28f, FloorPlanOverlayMath.snapManualGridCoordinate(-1.284f, hasBackgroundPlan = true), 1e-4f)
        assertEquals(-1.30f, FloorPlanOverlayMath.snapManualGridCoordinate(-1.284f, hasBackgroundPlan = false), 1e-4f)

        // Anisotropic overlay screen rect uses independent sx, sy and locks to 96 px/m * zoom + pan
        val zoom = 2.5f
        val pxPerMeter = FloorPlanOverlayMath.BASE_MANUAL_PX_PER_METER * zoom // 240 px/m
        val rect = FloorPlanOverlayMath.computeOverlayScreenRect(
            imageWidthPx = 1000, // 10.00 m at sx = 0.010
            imageHeightPx = 600, // 7.20 m at sy = 0.012
            metersPerPixelX = 0.010f,
            metersPerPixelY = 0.012f,
            pxPerMeter = pxPerMeter,
            originX = 500f,
            originY = 400f
        )
        assertEquals(2400f, rect.width, 0.01f)
        assertEquals(1728f, rect.height, 0.01f)
        assertEquals(500f - 1200f, rect.left, 0.01f)
        assertEquals(400f - 864f, rect.top, 0.01f)
    }

    private fun assertPointEquals(expected: Point2D, actual: Point2D) {
        assertEquals(expected.x, actual.x, 1e-4f)
        assertEquals(expected.y, actual.y, 1e-4f)
    }

    // Standard 8-DOF Direct Linear Transform solver matching Android Matrix.setPolyToPoly for 4 points
    private fun solveHomography(src: List<Point2D>, dst: List<Point2D>): DoubleArray {
        val a = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val sx = src[i].x.toDouble()
            val sy = src[i].y.toDouble()
            val dx = dst[i].x.toDouble()
            val dy = dst[i].y.toDouble()
            val r1 = 2 * i
            a[r1][0] = sx; a[r1][1] = sy; a[r1][2] = 1.0
            a[r1][6] = -dx * sx; a[r1][7] = -dx * sy; a[r1][8] = dx
            val r2 = 2 * i + 1
            a[r2][3] = sx; a[r2][4] = sy; a[r2][5] = 1.0
            a[r2][6] = -dy * sx; a[r2][7] = -dy * sy; a[r2][8] = dy
        }
        // Gaussian elimination with partial pivoting
        for (col in 0 until 8) {
            var pivot = col
            for (r in col + 1 until 8) {
                if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
            }
            val tmp = a[col]; a[col] = a[pivot]; a[pivot] = tmp
            val div = a[col][col]
            for (c in col until 9) a[col][c] /= div
            for (r in 0 until 8) {
                if (r == col) continue
                val f = a[r][col]
                for (c in col until 9) a[r][c] -= f * a[col][c]
            }
        }
        return doubleArrayOf(
            a[0][8], a[1][8], a[2][8],
            a[3][8], a[4][8], a[5][8],
            a[6][8], a[7][8], 1.0
        )
    }

    private fun applyHomography(h: DoubleArray, p: Point2D): Point2D {
        val x = p.x.toDouble()
        val y = p.y.toDouble()
        val w = h[6] * x + h[7] * y + h[8]
        val nx = (h[0] * x + h[1] * y + h[2]) / w
        val ny = (h[3] * x + h[4] * y + h[5]) / w
        return Point2D(nx.toFloat(), ny.toFloat())
    }
}
