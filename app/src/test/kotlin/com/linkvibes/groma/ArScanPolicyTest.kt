package com.linkvibes.groma

import com.google.ar.core.ArCoreApk
import com.linkvibes.groma.ar.ArCoreSupportStatus
import com.linkvibes.groma.ar.ArHardwareProbe
import com.linkvibes.groma.ar.ArScanSessionGuard
import com.linkvibes.groma.ar.AutoMergeResult
import com.linkvibes.groma.ar.CloseAt90Result
import com.linkvibes.groma.ar.FloorElevationCheck
import com.linkvibes.groma.ar.FloorPlanePolicy
import com.linkvibes.groma.ar.Guide90Solver
import com.linkvibes.groma.ar.GuideMode
import com.linkvibes.groma.ar.GuideRayResult
import com.linkvibes.groma.ar.MergedCornerSlot
import com.linkvibes.groma.ar.OpenRoomSavePrompt
import com.linkvibes.groma.ar.evaluateClosingWall90Deviation
import com.linkvibes.groma.ar.evaluateNearlyOrthoSaveCheck
import com.linkvibes.groma.ar.evaluateOpenRoomSavePrompt
import com.linkvibes.groma.ar.mergeManualAndAutoCorners
import com.linkvibes.groma.ar.rebuildCornersFromAnchors
import com.linkvibes.groma.ar.shiftCornersForRealignment
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.ui.viewmodel.ActiveScanState
import com.linkvibes.groma.ui.viewmodel.ScannerMode
import com.linkvibes.groma.ui.viewmodel.applyAddOpeningOnLastScannedWall
import com.linkvibes.groma.ui.viewmodel.applyPlaceCornerManual
import com.linkvibes.groma.ui.viewmodel.resolveScannerModeOnCapabilitiesRefresh
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class ArScanPolicyTest {

    // --- Floor Elevation Policy (Tables / Beds Rejection) ---

    @Test
    fun firstCorner_acceptsLowestTrackedFloorPlaneWithinTolerance() {
        val result = FloorPlanePolicy.evaluate(
            hitY = -1.19f,
            lockedFloorY = null,
            lowestTrackedPlaneY = -1.20f
        )
        assertTrue(result is FloorElevationCheck.Accepted)
        assertEquals(-1.20f, (result as FloorElevationCheck.Accepted).referenceFloorY, 0.001f)
    }

    @Test
    fun firstCorner_rejectsElevatedTableAndBedPlanes() {
        val tableCheck = FloorPlanePolicy.evaluate(
            hitY = -0.45f, // +75 cm table above -1.20 m floor
            lockedFloorY = null,
            lowestTrackedPlaneY = -1.20f
        )
        assertTrue(tableCheck is FloorElevationCheck.RejectedTooHighOrOffPlane)
        val tableReject = tableCheck as FloorElevationCheck.RejectedTooHighOrOffPlane
        assertEquals(0.75f, tableReject.deltaMeters, 0.005f)
        assertTrue(tableReject.reasonIt.contains("Piano rialzato"))

        val bedCheck = FloorPlanePolicy.evaluate(
            hitY = -0.70f, // +50 cm bed above -1.20 m floor
            lockedFloorY = null,
            lowestTrackedPlaneY = -1.20f
        )
        assertTrue(bedCheck is FloorElevationCheck.RejectedTooHighOrOffPlane)
        assertEquals(0.50f, (bedCheck as FloorElevationCheck.RejectedTooHighOrOffPlane).deltaMeters, 0.005f)
    }

    @Test
    fun subsequentCorners_acceptWithinFiveCmOfLockedFloor() {
        val slightlyHigher = FloorPlanePolicy.evaluate(
            hitY = -1.155f, // +4.5 cm
            lockedFloorY = -1.20f,
            lowestTrackedPlaneY = -1.22f
        )
        assertTrue(slightlyHigher is FloorElevationCheck.Accepted)

        val slightlyLower = FloorPlanePolicy.evaluate(
            hitY = -1.248f, // -4.8 cm
            lockedFloorY = -1.20f,
            lowestTrackedPlaneY = -1.25f
        )
        assertTrue(slightlyLower is FloorElevationCheck.Accepted)
    }

    @Test
    fun subsequentCorners_rejectOffFloorHitsBeyondFiveCm() {
        val slightlyTooHigh = FloorPlanePolicy.evaluate(
            hitY = -1.12f, // +8 cm above locked floor
            lockedFloorY = -1.20f,
            lowestTrackedPlaneY = -1.20f
        )
        assertTrue(slightlyTooHigh is FloorElevationCheck.RejectedTooHighOrOffPlane)
        val rejectHigh = slightlyTooHigh as FloorElevationCheck.RejectedTooHighOrOffPlane
        assertEquals(0.08f, rejectHigh.deltaMeters, 0.005f)
        assertTrue(rejectHigh.reasonIt.contains("Quota diversa dal pavimento"))

        val belowFloor = FloorPlanePolicy.evaluate(
            hitY = -1.35f, // -15 cm below locked floor
            lockedFloorY = -1.20f,
            lowestTrackedPlaneY = -1.35f
        )
        assertTrue(belowFloor is FloorElevationCheck.RejectedTooHighOrOffPlane)
        assertEquals(-0.15f, (belowFloor as FloorElevationCheck.RejectedTooHighOrOffPlane).deltaMeters, 0.005f)
    }

    // --- Interrupted AR Scan Guard (Tab Switch & Activity Recreation) ---

    @Test
    fun tabSwitchOrSessionClose_resetsUnsavedArCoreScanAndWarnsUser() {
        val corners = listOf(Point2D(0f, 0f), Point2D(3.2f, 0f))
        val eval = ArScanSessionGuard.onArSessionClosed(
            isArCoreMode = true,
            placedCorners = corners
        )
        assertTrue(eval.shouldResetArScan)
        assertEquals(ArScanSessionGuard.INTERRUPTED_TAB_WARNING_IT, eval.warningMessageIt)
    }

    @Test
    fun tabSwitchOrSessionClose_preservesManualDrawingCornersWithoutWarning() {
        val corners = listOf(Point2D(0f, 0f), Point2D(4.0f, 0f), Point2D(4.0f, 3.0f))
        val eval = ArScanSessionGuard.onArSessionClosed(
            isArCoreMode = false,
            placedCorners = corners
        )
        assertFalse(eval.shouldResetArScan)
        assertNull(eval.warningMessageIt)
    }

    @Test
    fun tabSwitchOrSessionClose_doesNotWarnWhenNoArCornersPlaced() {
        val eval = ArScanSessionGuard.onArSessionClosed(
            isArCoreMode = true,
            placedCorners = emptyList()
        )
        assertFalse(eval.shouldResetArScan)
        assertNull(eval.warningMessageIt)
    }

    @Test
    fun newArSessionStarted_resetsCornersWhenSessionIdDiffersAfterRecreation() {
        val corners = listOf(Point2D(0f, 0f), Point2D(2.5f, 0.1f))
        val eval = ArScanSessionGuard.onNewArSessionStarted(
            isArCoreMode = true,
            previousSessionId = 1L,
            newSessionId = 2L,
            placedCorners = corners
        )
        assertTrue(eval.shouldResetArScan)
        assertEquals(ArScanSessionGuard.RECREATED_SESSION_WARNING_IT, eval.warningMessageIt)
    }

    @Test
    fun newArSessionStarted_keepsCornersForSameSessionOrInitialSessionStart() {
        val corners = listOf(Point2D(0f, 0f), Point2D(2.5f, 0f))
        val sameSession = ArScanSessionGuard.onNewArSessionStarted(
            isArCoreMode = true,
            previousSessionId = 7L,
            newSessionId = 7L,
            placedCorners = corners
        )
        assertFalse(sameSession.shouldResetArScan)
        assertNull(sameSession.warningMessageIt)

        val firstStart = ArScanSessionGuard.onNewArSessionStarted(
            isArCoreMode = true,
            previousSessionId = null,
            newSessionId = 1L,
            placedCorners = corners
        )
        assertFalse(firstStart.shouldResetArScan)
        assertNull(firstStart.warningMessageIt)
    }

    // --- Live ARCore Anchor Pose Updates ---

    @Test
    fun rebuildCornersFromAnchors_reflectsLiveArCoreDriftCorrection() {
        val initialAnchors = listOf(
            Point2D(0.00f, 0.00f),
            Point2D(3.92f, 0.00f),
            Point2D(3.92f, 3.00f)
        )
        val initialCorners = rebuildCornersFromAnchors(initialAnchors, snap90Enabled = false)
        assertEquals(3.92f, RoomGeometryEngine.distance(initialCorners[0], initialCorners[1]), 0.01f)

        // Simulate ARCore updating anchor poses after relocalization / loop closure
        val refinedAnchors = listOf(
            Point2D(0.00f, 0.00f),
            Point2D(4.05f, 0.00f),
            Point2D(4.05f, 3.02f)
        )
        val refinedCorners = rebuildCornersFromAnchors(refinedAnchors, snap90Enabled = false)
        assertEquals(3, refinedCorners.size)
        assertEquals(4.05f, RoomGeometryEngine.distance(refinedCorners[0], refinedCorners[1]), 0.01f)
        assertEquals(3.02f, RoomGeometryEngine.distance(refinedCorners[1], refinedCorners[2]), 0.01f)
    }

    @Test
    fun rebuildCornersFromAnchors_withSnap90_neverCollapsesDistinctAnchors() {
        val anchors = listOf(
            Point2D(0.00f, 0.00f),
            Point2D(4.00f, 0.08f),
            Point2D(3.95f, 3.00f),
            Point2D(0.05f, 2.96f)
        )
        val snapped = rebuildCornersFromAnchors(anchors, snap90Enabled = true)
        assertEquals(4, snapped.size)
        // First wall direction is preserved (not forced onto ARCore world X axis)
        assertEquals(Point2D(4.00f, 0.08f), snapped[1])
        val angles = RoomGeometryEngine.cornerAnglesDeg(snapped)
        angles.forEach { angle ->
            assertEquals(90.0f, angle, 1.0f)
        }
    }

    @Test
    fun arSnap90RelativeToFirstWall_preservesDimensionsOnRotatedRoom_5_10_12Degrees() {
        // 4.0 m x 3.0 m room rotated by 5, 10, and 12 degrees relative to ARCore world axes,
        // with realistic 2 cm measurement noise on every corner.
        val baseRoom = listOf(
            Point2D(0.0f, 0.0f),
            Point2D(4.0f, 0.0f),
            Point2D(4.0f, 3.0f),
            Point2D(0.0f, 3.0f)
        )
        val noise = listOf(
            Point2D(0.015f, -0.012f),
            Point2D(-0.014f, 0.014f),
            Point2D(0.016f, 0.012f),
            Point2D(-0.012f, -0.015f)
        )

        for (deg in listOf(5.0, 10.0, 12.0)) {
            val rad = deg * PI / 180.0
            val c = cos(rad)
            val s = sin(rad)
            val rotatedAnchors = baseRoom.mapIndexed { idx, p ->
                val rx = (p.x * c - p.y * s).toFloat() + noise[idx].x
                val ry = (p.x * s + p.y * c).toFloat() + noise[idx].y
                Point2D(rx, ry)
            }

            val snapped = rebuildCornersFromAnchors(rotatedAnchors, snap90Enabled = true)
            assertEquals("Rotation $deg° must preserve all 4 corners", 4, snapped.size)

            val lengths = RoomGeometryEngine.wallLengths(snapped, closed = true)
            assertEquals("Rotation $deg° wall 1 (4 m)", 4.0f, lengths[0], 0.08f)
            assertEquals("Rotation $deg° wall 2 (3 m)", 3.0f, lengths[1], 0.08f)
            assertEquals("Rotation $deg° wall 3 (4 m)", 4.0f, lengths[2], 0.08f)
            assertEquals("Rotation $deg° wall 4 (3 m)", 3.0f, lengths[3], 0.08f)

            val area = RoomGeometryEngine.polygonArea(snapped)
            assertEquals("Rotation $deg° area (12 m²)", 12.0f, area, 0.45f)

            val angles = RoomGeometryEngine.cornerAnglesDeg(snapped)
            angles.forEachIndexed { idx, angle ->
                assertEquals("Rotation $deg° corner $idx angle", 90.0f, angle, 1.0f)
            }
        }
    }

    // --- ARCore Availability Mapping ---

    @Test
    fun arCoreAvailabilityMapping_preservesUnknownCheckingAndMapsInstallStates() {
        assertEquals(
            ArCoreSupportStatus.CHECKING,
            ArHardwareProbe.mapAvailability(ArCoreApk.Availability.UNKNOWN_CHECKING)
        )
        assertEquals(
            ArCoreSupportStatus.READY,
            ArHardwareProbe.mapAvailability(ArCoreApk.Availability.SUPPORTED_INSTALLED)
        )
        assertEquals(
            ArCoreSupportStatus.NEEDS_INSTALL,
            ArHardwareProbe.mapAvailability(ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED)
        )
        assertEquals(
            ArCoreSupportStatus.NEEDS_INSTALL,
            ArHardwareProbe.mapAvailability(ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD)
        )
        assertEquals(
            ArCoreSupportStatus.UNSUPPORTED,
            ArHardwareProbe.mapAvailability(ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE)
        )
        assertEquals(
            ArCoreSupportStatus.UNSUPPORTED,
            ArHardwareProbe.mapAvailability(null)
        )
        assertNotNull(ArCoreSupportStatus.CHECKING.labelIt)
    }

    // --- Perimeter-Preserving Merge & Self-Intersection Guards ---

    @Test
    fun mergeBugRepro_rectangle4x3_preservesExactArea12InsteadOfCrossedZero() {
        // Exact PR #3 reproduction: manual (0,0),(4,0) + auto (0,3),(0,0),(4,0),(4,3)
        val manual = listOf(Point2D(0f, 0f), Point2D(4f, 0f))
        val autoLoop = listOf(Point2D(0f, 3f), Point2D(0f, 0f), Point2D(4f, 0f), Point2D(4f, 3f))
        val opening = Opening(
            wallIndex = 0,
            type = OpeningType.DOOR,
            offsetFromStartMeters = 1.2f,
            widthMeters = 0.9f,
            heightMeters = 2.1f,
            sillHeightMeters = 0f
        )

        val result = mergeManualAndAutoCorners(
            manualCorners = manual,
            manualOpenings = listOf(opening),
            autoCorners = autoLoop,
            autoLoopClosed = true
        )
        assertTrue("Merge must succeed", result is AutoMergeResult.Success)
        val merged = result as AutoMergeResult.Success
        assertEquals(4, merged.mergedRawCorners.size)
        assertFalse(RoomGeometryEngine.hasSelfIntersection(merged.mergedRawCorners, closed = true))
        assertEquals(12.0f, RoomGeometryEngine.polygonArea(merged.mergedRawCorners), 0.01f)
        assertEquals(1, merged.remappedOpenings.size)
        assertEquals(0, merged.remappedOpenings.first().wallIndex)
    }

    @Test
    fun mergeExhaustive_rectangle4x3_allCountsDirectionsAndStarts_closedAndOpenAuto() {
        val rect = listOf(
            Point2D(0f, 0f),
            Point2D(4f, 0f),
            Point2D(4f, 3f),
            Point2D(0f, 3f)
        )
        assertExhaustivePolygonMerge(poly = rect, expectedAreaSqm = 12.0f, label = "Rectangle 4x3")
    }

    @Test
    fun mergeExhaustive_concaveLShape_allCountsDirectionsAndStarts_closedAndOpenAuto() {
        val lShape = listOf(
            Point2D(0f, 0f),
            Point2D(4f, 0f),
            Point2D(4f, 2f),
            Point2D(2f, 2f),
            Point2D(2f, 4f),
            Point2D(0f, 4f)
        )
        assertExhaustivePolygonMerge(poly = lShape, expectedAreaSqm = 12.0f, label = "L-Shape 6v")
    }

    private fun assertExhaustivePolygonMerge(
        poly: List<Point2D>,
        expectedAreaSqm: Float,
        label: String
    ) {
        val n = poly.size
        val windings = listOf(poly, poly.reversed())

        for ((wIdx, orderedPoly) in windings.withIndex()) {
            for (start in 0 until n) {
                for (k in 1 until n) {
                    // K consecutive manual corners starting at `start` (with small 2 cm real noise)
                    val manual = List(k) { offset ->
                        val p = orderedPoly[(start + offset) % n]
                        Point2D(p.x + 0.01f, p.y - 0.01f)
                    }
                    val manualOpenings = if (k >= 2) {
                        listOf(
                            Opening(
                                wallIndex = k - 2,
                                type = OpeningType.WINDOW,
                                offsetFromStartMeters = 0.4f,
                                widthMeters = 0.8f,
                                heightMeters = 1.2f,
                                sillHeightMeters = 0.9f
                            )
                        )
                    } else {
                        emptyList()
                    }

                    // Case A: Closed auto loop tested in BOTH windings and EVERY cyclic rotation
                    for (autoWinding in windings) {
                        for (autoShift in 0 until n) {
                            val rotatedAuto = List(n) { i -> autoWinding[(autoShift + i) % n] }
                            val res = mergeManualAndAutoCorners(
                                manualCorners = manual,
                                manualOpenings = manualOpenings,
                                autoCorners = rotatedAuto,
                                autoLoopClosed = true
                            )
                            assertTrue(
                                "$label closed auto failed (w=$wIdx start=$start k=$k shift=$autoShift): $res",
                                res is AutoMergeResult.Success
                            )
                            val ok = res as AutoMergeResult.Success
                            assertEquals(n, ok.mergedRawCorners.size)
                            assertEquals(k, ok.slots.count { it is MergedCornerSlot.ExistingManual })
                            assertFalse(RoomGeometryEngine.hasSelfIntersection(ok.mergedRawCorners, closed = true))
                            assertEquals(
                                "$label closed area mismatch (w=$wIdx start=$start k=$k shift=$autoShift)",
                                expectedAreaSqm,
                                RoomGeometryEngine.polygonArea(ok.mergedRawCorners),
                                0.30f
                            )
                            assertEquals(manualOpenings.size, ok.remappedOpenings.size)
                            if (manualOpenings.isNotEmpty()) {
                                val remappedWall = ok.remappedOpenings.first().wallIndex
                                assertTrue(remappedWall in 0 until n)
                                // Verify remapped wall connects the exact same two manual endpoints
                                val a = ok.mergedRawCorners[remappedWall]
                                val b = ok.mergedRawCorners[(remappedWall + 1) % n]
                                val origA = manual[k - 2]
                                val origB = manual[k - 1]
                                val sameForward = RoomGeometryEngine.distance(a, origA) < 0.02f &&
                                    RoomGeometryEngine.distance(b, origB) < 0.02f
                                val sameReverse = RoomGeometryEngine.distance(a, origB) < 0.02f &&
                                    RoomGeometryEngine.distance(b, origA) < 0.02f
                                assertTrue("Remapped opening must stay on original manual wall", sameForward || sameReverse)
                            }
                        }
                    }

                    // Case B: Open auto chain (remaining corners, both forward and reversed)
                    val remaining = List(n - k) { offset ->
                        orderedPoly[(start + k + offset) % n]
                    }
                    for (openChain in listOf(remaining, remaining.reversed())) {
                        val res = mergeManualAndAutoCorners(
                            manualCorners = manual,
                            manualOpenings = manualOpenings,
                            autoCorners = openChain,
                            autoLoopClosed = false
                        )
                        assertTrue(
                            "$label open disjoint chain failed (w=$wIdx start=$start k=$k): $res",
                            res is AutoMergeResult.Success
                        )
                        val ok = res as AutoMergeResult.Success
                        assertEquals(n, ok.mergedRawCorners.size)
                        assertEquals(k, ok.slots.count { it is MergedCornerSlot.ExistingManual })
                        assertFalse(RoomGeometryEngine.hasSelfIntersection(ok.mergedRawCorners, closed = true))
                        assertEquals(
                            "$label open disjoint area mismatch (w=$wIdx start=$start k=$k)",
                            expectedAreaSqm,
                            RoomGeometryEngine.polygonArea(ok.mergedRawCorners),
                            0.30f
                        )
                        assertEquals(manualOpenings.size, ok.remappedOpenings.size)
                    }

                    // Case C: Open auto chain overlapping 1 corner at the end of manual (both directions)
                    val overlappingOpen = List(n - k + 1) { offset ->
                        orderedPoly[(start + k - 1 + offset) % n]
                    }
                    for (openChain in listOf(overlappingOpen, overlappingOpen.reversed())) {
                        val res = mergeManualAndAutoCorners(
                            manualCorners = manual,
                            manualOpenings = manualOpenings,
                            autoCorners = openChain,
                            autoLoopClosed = false
                        )
                        assertTrue(
                            "$label open overlapping chain failed (w=$wIdx start=$start k=$k): $res",
                            res is AutoMergeResult.Success
                        )
                        val ok = res as AutoMergeResult.Success
                        assertEquals(n, ok.mergedRawCorners.size)
                        assertFalse(RoomGeometryEngine.hasSelfIntersection(ok.mergedRawCorners, closed = true))
                        assertEquals(
                            "$label open overlapping area mismatch (w=$wIdx start=$start k=$k)",
                            expectedAreaSqm,
                            RoomGeometryEngine.polygonArea(ok.mergedRawCorners),
                            0.30f
                        )
                    }
                }
            }
        }
    }

    @Test
    fun mergeInvalidOrder_rejectsWithoutCorruptingAndSelfIntersectionBlocksBowtie() {
        // Bowtie self-intersection check
        val bowtie = listOf(Point2D(0f, 0f), Point2D(4f, 0f), Point2D(0f, 3f), Point2D(4f, 3f))
        assertTrue(RoomGeometryEngine.hasSelfIntersection(bowtie, closed = true))

        // 180-degree fold-back check
        val foldBack = listOf(Point2D(0f, 0f), Point2D(4f, 0f), Point2D(2f, 0f), Point2D(2f, 3f))
        assertTrue(RoomGeometryEngine.hasSelfIntersection(foldBack, closed = true))

        // Manual corner completely incompatible with closed auto loop -> Rejected with Italian reason
        val manualOutlier = listOf(Point2D(0f, 0f), Point2D(2.0f, 1.5f))
        val rectAuto = listOf(Point2D(0f, 0f), Point2D(4f, 0f), Point2D(4f, 3f), Point2D(0f, 3f))
        val rejected = mergeManualAndAutoCorners(
            manualCorners = manualOutlier,
            manualOpenings = emptyList(),
            autoCorners = rectAuto,
            autoLoopClosed = true
        )
        assertTrue(rejected is AutoMergeResult.Rejected)
        assertTrue((rejected as AutoMergeResult.Rejected).reasonIt.isNotBlank())

        // Manual opening placed across an invalid diagonal (0,0)->(4,3) cannot be preserved in rectangle loop
        val manualDiag = listOf(Point2D(0f, 0f), Point2D(4f, 3f))
        val diagOpening = listOf(
            Opening(
                wallIndex = 0,
                type = OpeningType.DOOR,
                offsetFromStartMeters = 1.0f,
                widthMeters = 0.9f,
                heightMeters = 2.1f,
                sillHeightMeters = 0f
            )
        )
        val rejectedOpening = mergeManualAndAutoCorners(
            manualCorners = manualDiag,
            manualOpenings = diagOpening,
            autoCorners = rectAuto,
            autoLoopClosed = true
        )
        assertTrue(rejectedOpening is AutoMergeResult.Rejected)
    }

    // --- Point #1, #2, #3, #4, #8: Guide 90°, Scrivi Misura, Chiudi a 90°, Riallinea, Open-Chain Merge ---

    @Test
    fun guide90Solver_occludedCornerAboveFurniture_computesExactPointOnRectLAndU() {
        fun rotate(p: Point2D, deg: Double): Point2D {
            val rad = deg * PI / 180.0
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            return Point2D(p.x * c - p.y * s, p.x * s + p.y * c)
        }

        // 1. Rectangle (4 x 3 m) rotated by 15° (verifies 1st-wall reference frame!)
        val rect = listOf(
            Point2D(0f, 0f),
            Point2D(4f, 0f),
            Point2D(4f, 3f),
            Point2D(0f, 3f)
        ).map { rotate(it, 15.0) }

        // 2. L-shape (6 corners, area = 16 m²)
        val lShape = listOf(
            Point2D(0f, 0f),
            Point2D(5f, 0f),
            Point2D(5f, 2f),
            Point2D(3f, 2f),
            Point2D(3f, 4f),
            Point2D(0f, 4f)
        )

        // 3. U-shape (8 corners, area = 20 m²)
        val uShape = listOf(
            Point2D(0f, 0f),
            Point2D(6f, 0f),
            Point2D(6f, 4f),
            Point2D(4f, 4f),
            Point2D(4f, 2f),
            Point2D(2f, 2f),
            Point2D(2f, 4f),
            Point2D(0f, 4f)
        )

        data class RoomCase(val name: String, val poly: List<Point2D>, val camPos: Point2D, val area: Float)
        val cases = listOf(
            RoomCase("Rectangle 15deg", rect, rotate(Point2D(1.8f, 1.4f), 15.0), 12f),
            RoomCase("L-shape", lShape, Point2D(1.6f, 1.2f), 16f),
            RoomCase("U-shape", uShape, Point2D(3.0f, 1.0f), 20f)
        )

        for (tc in cases) {
            // Corners 0 and 1 placed on visible floor; corners 2..n-1 are occluded behind furniture
            // and computed strictly in plan (x, z) by aiming horizontally at the visible upper corner!
            val scanned = mutableListOf(tc.poly[0], tc.poly[1])
            for (idx in 2 until tc.poly.size) {
                val guide = Guide90Solver.computeGuideLine(scanned, GuideMode.ORTHO_90)
                assertNotNull("${tc.name}: guide null at corner $idx", guide)
                val target = tc.poly[idx]
                // Pick a realistic standing position off the guide line (> 20° crossing angle)
                val g = guide!!
                val nx = -g.dirZ
                val nz = g.dirX
                val candidateCam = tc.camPos
                val aimX = target.x - candidateCam.x
                val aimZ = target.y - candidateCam.y
                val aimLen = kotlin.math.hypot(aimX, aimZ)
                val sinCross = if (aimLen > 0.5f) kotlin.math.abs((aimX / aimLen) * g.dirZ - (aimZ / aimLen) * g.dirX) else 0f
                val cam = if (sinCross >= 0.45f) {
                    candidateCam
                } else {
                    // User steps aside perpendicularly from the guide line so the sightline crosses cleanly
                    Point2D(target.x + nx * 1.8f - g.dirX * 1.2f, target.y + nz * 1.8f - g.dirZ * 1.2f)
                }
                val hit = Guide90Solver.intersectAimWithGuide(
                    camX = cam.x,
                    camZ = cam.y,
                    aimDirX = target.x - cam.x,
                    aimDirZ = target.y - cam.y,
                    guide = g
                )
                assertTrue("${tc.name} corner $idx expected Hit, got $hit", hit is GuideRayResult.Hit)
                val ok = hit as GuideRayResult.Hit
                assertEquals("${tc.name} corner $idx X", target.x, ok.cornerPoint.x, 0.03f)
                assertEquals("${tc.name} corner $idx Z", target.y, ok.cornerPoint.y, 0.03f)
                val expectedWallLen = RoomGeometryEngine.distance(tc.poly[idx - 1], target)
                assertEquals(
                    "${tc.name} corner $idx live length",
                    expectedWallLen,
                    kotlin.math.abs(ok.signedLengthMeters),
                    0.03f
                )
                assertTrue(ok.cameraDistanceMeters > 0f)
                scanned.add(ok.cornerPoint)
            }
            assertFalse("${tc.name} self-intersects", RoomGeometryEngine.hasSelfIntersection(scanned, closed = true))
            assertEquals("${tc.name} area", tc.area, RoomGeometryEngine.polygonArea(scanned), 0.15f)
        }

        // Also test GuideMode.STRAIGHT ("Dritto") extending a wall straight past a pillar/obstacle
        val straightGuide = Guide90Solver.computeGuideLine(
            listOf(Point2D(0f, 0f), Point2D(2f, 0f)),
            GuideMode.STRAIGHT
        )
        assertNotNull(straightGuide)
        val straightHit = Guide90Solver.intersectAimWithGuide(
            camX = 2.0f,
            camZ = 2.0f,
            aimDirX = 2.5f, // aiming toward (4.5, 0) from (2, 2)
            aimDirZ = -2.0f,
            guide = straightGuide!!
        )
        assertTrue(straightHit is GuideRayResult.Hit)
        val sOk = straightHit as GuideRayResult.Hit
        assertEquals(4.5f, sOk.cornerPoint.x, 0.02f)
        assertEquals(0.0f, sOk.cornerPoint.y, 0.02f)
        assertEquals(2.5f, sOk.signedLengthMeters, 0.02f)
    }

    @Test
    fun guide90Solver_nearParallelAimBelow20Deg_rejectsWithSpostatiMessage() {
        // Wall 0: (0,0) -> (4,0), so 90° guide through (4,0) runs along +Z (dir = (0, 1))
        val guide = Guide90Solver.computeGuideLine(
            listOf(Point2D(0f, 0f), Point2D(4f, 0f)),
            GuideMode.ORTHO_90
        )!!

        // Angles strictly below 20° relative to guide direction (0, 1) MUST be rejected
        for (deg in listOf(0.0, 5.0, 12.0, 19.5)) {
            val rad = deg * PI / 180.0
            val res = Guide90Solver.intersectAimWithGuide(
                camX = 3.5f,
                camZ = 0.2f,
                aimDirX = sin(rad).toFloat(),
                aimDirZ = cos(rad).toFloat(),
                guide = guide
            )
            assertTrue("Aim at $deg deg should be TooParallel, got $res", res is GuideRayResult.TooParallel)
            assertTrue(
                "Message must instruct user to step aside",
                (res as GuideRayResult.TooParallel).reasonIt.lowercase().contains("spostati")
            )
        }

        // Aim at 25° (> 20°) from (2, 0.5) toward guide x = 4 MUST succeed cleanly
        val okRad = 25.0 * PI / 180.0
        val okRes = Guide90Solver.intersectAimWithGuide(
            camX = 2.0f,
            camZ = 0.5f,
            aimDirX = sin(okRad).toFloat(),
            aimDirZ = cos(okRad).toFloat(),
            guide = guide
        )
        assertTrue("Aim at 25 deg should succeed, got $okRes", okRes is GuideRayResult.Hit)

        // Aim pointing away from the guide line (s <= 0) MUST return BehindCamera
        val behind = Guide90Solver.intersectAimWithGuide(
            camX = 2.0f,
            camZ = 0.5f,
            aimDirX = -1.0f,
            aimDirZ = 0.5f,
            guide = guide
        )
        assertTrue("Ray pointing away from guide must return BehindCamera", behind is GuideRayResult.BehindCamera)
    }

    @Test
    fun guide90Solver_scriviMisuraAndChiudiA90_worksOnRectangleLAndU() {
        // 1. Rectangle: 2 corners + Scrivi misura (3.00 m) -> 3rd corner -> Chiudi a 90° computes 4th corner!
        val rectStart = listOf(Point2D(0f, 0f), Point2D(4f, 0f))
        val rectGuide = Guide90Solver.computeGuideLine(rectStart, GuideMode.ORTHO_90)!!
        val c2 = Guide90Solver.pointAtMeasuredLength(rectGuide, lengthMeters = 3.0f, directionSign = 1f)
        assertNotNull(c2)
        assertEquals(Point2D(4f, 3f), c2)

        val rect3 = rectStart + c2!!
        val closeRect = Guide90Solver.computeCloseAt90(rect3)
        assertTrue("Rectangle should auto-close with 4th corner", closeRect is CloseAt90Result.AddCornerAndClose)
        val rectClosed = rect3 + (closeRect as CloseAt90Result.AddCornerAndClose).missingCorner
        assertEquals(Point2D(0f, 3f), closeRect.missingCorner)
        assertEquals(12.0f, RoomGeometryEngine.polygonArea(rectClosed), 0.05f)
        assertFalse(RoomGeometryEngine.hasSelfIntersection(rectClosed, closed = true))

        // Direct close when all 4 corners are already placed
        val directRect = Guide90Solver.computeCloseAt90(rectClosed)
        assertTrue("Already-complete rectangle should DirectClose", directRect is CloseAt90Result.DirectClose)

        // 2. L-shape (5 corners placed, last wall perpendicular to first wall -> auto-computes 6th corner (0, 4))
        val l5 = listOf(
            Point2D(0f, 0f),
            Point2D(5f, 0f),
            Point2D(5f, 2f),
            Point2D(3f, 2f),
            Point2D(3f, 4f)
        )
        val closeL = Guide90Solver.computeCloseAt90(l5)
        assertTrue("L-shape should compute 6th closing corner", closeL is CloseAt90Result.AddCornerAndClose)
        val lMissing = (closeL as CloseAt90Result.AddCornerAndClose).missingCorner
        assertEquals(Point2D(0f, 4f), lMissing)
        assertEquals(16.0f, RoomGeometryEngine.polygonArea(l5 + lMissing), 0.05f)

        // 3. U-shape (7 corners placed, last wall perpendicular to first wall -> auto-computes 8th corner (0, 4))
        val u7 = listOf(
            Point2D(0f, 0f),
            Point2D(6f, 0f),
            Point2D(6f, 4f),
            Point2D(4f, 4f),
            Point2D(4f, 2f),
            Point2D(2f, 2f),
            Point2D(2f, 4f)
        )
        val closeU = Guide90Solver.computeCloseAt90(u7)
        assertTrue("U-shape should compute 8th closing corner", closeU is CloseAt90Result.AddCornerAndClose)
        val uMissing = (closeU as CloseAt90Result.AddCornerAndClose).missingCorner
        assertEquals(Point2D(0f, 4f), uMissing)
        assertEquals(20.0f, RoomGeometryEngine.polygonArea(u7 + uMissing), 0.05f)
    }

    @Test
    fun realignAllAnchors_shiftsWholePolygonByDriftDelta() {
        val original = listOf(
            Point2D(0f, 0f),
            Point2D(4f, 0f),
            Point2D(4f, 3f)
        )
        val newPosCorner1 = Point2D(4.28f, -0.19f)
        val (shifted, shiftM) = shiftCornersForRealignment(
            corners = original,
            cornerIndex = 1,
            realignedCornerPos = newPosCorner1
        )
        assertEquals(3, shifted.size)
        assertEquals(0.28f, shifted[0].x, 0.01f)
        assertEquals(-0.19f, shifted[0].y, 0.01f)
        assertEquals(4.28f, shifted[1].x, 0.01f)
        assertEquals(-0.19f, shifted[1].y, 0.01f)
        assertEquals(4.28f, shifted[2].x, 0.01f)
        assertEquals(2.81f, shifted[2].y, 0.01f)
        assertEquals(kotlin.math.hypot(0.28f, -0.19f), shiftM, 0.01f)
        // Wall lengths must stay identical after rigid translation
        assertEquals(4.0f, RoomGeometryEngine.distance(shifted[0], shifted[1]), 0.01f)
        assertEquals(3.0f, RoomGeometryEngine.distance(shifted[1], shifted[2]), 0.01f)
    }

    @Test
    fun openChainMerge_doesNotMapOpeningsAcrossNonExistentClosingEdge() {
        val manual = listOf(Point2D(0f, 0f), Point2D(4f, 0f))
        val doorOnWall0 = listOf(
            Opening(
                wallIndex = 0,
                type = OpeningType.DOOR,
                offsetFromStartMeters = 1.5f,
                widthMeters = 0.9f,
                heightMeters = 2.1f,
                sillHeightMeters = 0f
            )
        )
        // Open auto chain continuing from (4,0) -> (4,3) -> (0,3)
        val openAuto = listOf(Point2D(4f, 0f), Point2D(4f, 3f), Point2D(0f, 3f))
        val merged = mergeManualAndAutoCorners(
            manualCorners = manual,
            manualOpenings = doorOnWall0,
            autoCorners = openAuto,
            autoLoopClosed = false
        )
        assertTrue("Valid open chain should merge cleanly", merged is AutoMergeResult.Success)
        val ok = merged as AutoMergeResult.Success
        assertFalse("Open chain must not force closed perimeter", ok.shouldClosePerimeter)
        assertEquals(4, ok.mergedRawCorners.size)
        assertEquals(1, ok.remappedOpenings.size)
        // Wall 0 in an open 4-corner chain must be within 0..2 (never closing edge 3!)
        assertTrue(ok.remappedOpenings[0].wallIndex in 0 until ok.mergedRawCorners.lastIndex)
    }

    @Test
    fun closingWall90Deviation_warnsOver5DegreesAndAllowsCleanClosure() {
        // Real Fold8-style 7-corner room: corners 2..7 are within 88°–92°, but corner 0 was slightly
        // off so the closing wall (last -> first) skews ~15° from the 1st wall's axes!
        val skewedClosing = listOf(
            Point2D(0.0f, 0.0f),
            Point2D(4.0f, 0.0f),
            Point2D(4.0f, 2.0f),
            Point2D(3.0f, 2.0f),
            Point2D(3.0f, 3.0f),
            Point2D(2.0f, 3.0f),
            Point2D(0.80f, 3.0f) // closing wall (0.80, 3.0) -> (0, 0) deviates atan(0.8/3.0) ≈ 14.9°!
        )
        val devSkewed = evaluateClosingWall90Deviation(skewedClosing, maxDeviationDeg = 5.0f)
        assertNotNull(devSkewed)
        assertTrue("15° closing wall must trigger warning", devSkewed!!.exceedsTolerance)
        assertEquals(14.93f, devSkewed.deviationDeg, 0.5f)

        // Just over threshold (~6°): must warn
        val justOver = listOf(
            Point2D(0f, 0f),
            Point2D(4f, 0f),
            Point2D(4f, 3f),
            Point2D(0.32f, 3f) // atan(0.32/3.0) ≈ 6.09°
        )
        val devOver = evaluateClosingWall90Deviation(justOver, maxDeviationDeg = 5.0f)!!
        assertTrue("6° closing wall must warn", devOver.exceedsTolerance)

        // Within threshold (~3°): must pass cleanly without warning
        val withinTol = listOf(
            Point2D(0f, 0f),
            Point2D(4f, 0f),
            Point2D(4f, 3f),
            Point2D(0.15f, 3f) // atan(0.15/3.0) ≈ 2.86°
        )
        val devOk = evaluateClosingWall90Deviation(withinTol, maxDeviationDeg = 5.0f)!!
        assertFalse("3° closing wall must not warn", devOk.exceedsTolerance)

        // Rotated 12° rectangle with exact 90° closure: 0° deviation
        val rad = 12.0 * PI / 180.0
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val rotRect = listOf(Point2D(0f, 0f), Point2D(4f, 0f), Point2D(4f, 3f), Point2D(0f, 3f))
            .map { Point2D(it.x * c - it.y * s, it.x * s + it.y * c) }
        val devRot = evaluateClosingWall90Deviation(rotRect, maxDeviationDeg = 5.0f)!!
        assertFalse(devRot.exceedsTolerance)
        assertEquals(0f, devRot.deviationDeg, 0.2f)
    }

    @Test
    fun closeAt90Unavailable_reportsSpecificItalianReason() {
        // Fewer than 3 corners
        val twoCorners = Guide90Solver.computeCloseAt90(listOf(Point2D(0f, 0f), Point2D(4f, 0f)))
        assertTrue(twoCorners is CloseAt90Result.Unavailable)
        assertTrue((twoCorners as CloseAt90Result.Unavailable).reasonIt.contains("3 angoli"))

        // Last wall parallel to first wall and NOT aligned with c0 (e.g. L-shape halfway done)
        val parallelLast = Guide90Solver.computeCloseAt90(
            listOf(Point2D(0f, 0f), Point2D(5f, 0f), Point2D(5f, 2f), Point2D(3f, 2f))
        )
        assertTrue(parallelLast is CloseAt90Result.Unavailable)
        assertTrue(
            "Expected parallel reason, got $parallelLast",
            (parallelLast as CloseAt90Result.Unavailable).reasonIt.lowercase().contains("parallela")
        )

        // Oblique last wall (45° to first wall)
        val obliqueLast = Guide90Solver.computeCloseAt90(
            listOf(Point2D(0f, 0f), Point2D(4f, 0f), Point2D(5f, 1f))
        )
        assertTrue(obliqueLast is CloseAt90Result.Unavailable)
        assertTrue((obliqueLast as CloseAt90Result.Unavailable).reasonIt.contains("90°"))
    }

    @Test
    fun refreshCapabilities_manualChosenWithNoCorners_onResumeWithArCoreReady_staysManual() {
        // 1. Initial app launch on Fold8 (ARCore READY) -> selects ARCORE once
        val startup = resolveScannerModeOnCapabilitiesRefresh(
            currentMode = ScannerMode.MANUAL,
            currentSnap90 = false,
            hasCorners = false,
            userSelectedMode = false,
            hasResolvedInitialMode = false,
            arCoreStatus = ArCoreSupportStatus.READY
        )
        assertEquals(ScannerMode.ARCORE, startup.mode)
        assertTrue(startup.resolvedInitialMode)

        // 2. User switches to MANUAL (0 corners), opens Photo Picker / PDF picker, returns (ON_RESUME -> ARCore READY)
        // MUST stay MANUAL so ManualDrawingContent is NOT unmounted and the picked image is NOT lost!
        val afterPhotoPicker = resolveScannerModeOnCapabilitiesRefresh(
            currentMode = ScannerMode.MANUAL,
            currentSnap90 = true,
            hasCorners = false,
            userSelectedMode = true,
            hasResolvedInitialMode = true,
            arCoreStatus = ArCoreSupportStatus.READY
        )
        assertEquals(ScannerMode.MANUAL, afterPhotoPicker.mode)
        assertTrue(afterPhotoPicker.snap90Enabled)

        // 3. Even if user chose MANUAL before initial probe completed -> MUST still stay MANUAL
        val earlyManualPick = resolveScannerModeOnCapabilitiesRefresh(
            currentMode = ScannerMode.MANUAL,
            currentSnap90 = true,
            hasCorners = false,
            userSelectedMode = true,
            hasResolvedInitialMode = false,
            arCoreStatus = ArCoreSupportStatus.READY
        )
        assertEquals(ScannerMode.MANUAL, earlyManualPick.mode)

        // 4. If currently in ARCORE and ARCore stops being READY -> falls back to MANUAL
        val arCoreLost = resolveScannerModeOnCapabilitiesRefresh(
            currentMode = ScannerMode.ARCORE,
            currentSnap90 = false,
            hasCorners = false,
            userSelectedMode = true,
            hasResolvedInitialMode = true,
            arCoreStatus = ArCoreSupportStatus.UNSUPPORTED
        )
        assertEquals(ScannerMode.MANUAL, arCoreLost.mode)
        assertTrue(arCoreLost.snap90Enabled)
    }

    @Test
    fun nearlyOrthoSaveCheck_8Corners15DegClosingInLibero_returnsSquaredAndMaxShiftCm() {
        // Real Fold8 case: 8-corner room captured in «Libero» where walls 0..6 are orthogonal
        // (within a few degrees) and the closing wall 7->0 skews ~15°!
        val eightCornersSkewed = listOf(
            Point2D(0.00f, 0.00f),
            Point2D(5.00f, 0.00f),
            Point2D(5.00f, 2.00f),
            Point2D(4.00f, 2.00f),
            Point2D(4.00f, 3.00f),
            Point2D(2.50f, 3.00f),
            Point2D(2.50f, 4.00f),
            Point2D(1.07f, 4.00f) // closing wall (1.07, 4.00) -> (0, 0): atan(1.07/4.0) ≈ 14.97°
        )

        val check = evaluateNearlyOrthoSaveCheck(eightCornersSkewed)
        assertNotNull("8-corner 15° skewed room must trigger save dialog in Libero too", check)
        assertEquals(14.97f, check!!.maxWallDeviationDeg, 0.5f)
        assertNotNull("Must provide 90°-squared candidate", check.squaredCorners)
        val squared = check.squaredCorners!!
        assertEquals(8, squared.size)
        assertFalse(RoomGeometryEngine.hasSelfIntersection(squared, closed = true))
        // Corner 7 moves from (1.07, 4.00) to (0.00, 4.00) -> max shift = 1.07 m (107 cm)
        assertEquals(1.07f, check.maxCornerShiftMeters, 0.03f)
        assertEquals(0.00f, squared.last().x, 0.02f)
        assertEquals(4.00f, squared.last().y, 0.02f)

        // All walls of squared room must now be within 1° of 90°
        val recheck = evaluateNearlyOrthoSaveCheck(squared)
        assertNull("Squared room must pass cleanly with zero warning", recheck)

        // Intentional non-orthogonal room with a 45° diagonal wall (> 20°) -> must NOT trigger
        val roomWith45Diagonal = listOf(
            Point2D(0f, 0f),
            Point2D(4f, 0f),
            Point2D(4f, 2f),
            Point2D(2f, 4f), // 45° wall!
            Point2D(0f, 4f)
        )
        assertNull("Room with intentional 45° wall must not prompt squaring", evaluateNearlyOrthoSaveCheck(roomWith45Diagonal))

        // Crisp room with all walls <= 5° -> must NOT trigger
        val crispRoom = listOf(
            Point2D(0f, 0f),
            Point2D(4f, 0f),
            Point2D(4f, 3f),
            Point2D(0.10f, 3f) // ~1.9°
        )
        assertNull("Room within 5° must not prompt squaring", evaluateNearlyOrthoSaveCheck(crispRoom))
    }

    @Test
    fun nearlyOrthoSaveCheck_reviewPoint3Example_doesNotOfferSquareUpWhenClosingStaysSkewed() {
        // Exact review example #3: (1,3) (1,1) (4,1.1) (4,4) (0,4) (0,0)
        // After squareUpRoomTo90 the closing wall (0,0)->(1,3) remains 18.43° off!
        // Must still warn, but squaredCorners MUST be null so «Raddrizza a 90°» is NOT offered.
        val example = listOf(
            Point2D(1f, 3f),
            Point2D(1f, 1f),
            Point2D(4f, 1.1f),
            Point2D(4f, 4f),
            Point2D(0f, 4f),
            Point2D(0f, 0f)
        )
        val check = evaluateNearlyOrthoSaveCheck(example)
        assertNotNull("Must still trigger closing-wall warning", check)
        assertEquals(18.43f, check!!.maxWallDeviationDeg, 0.5f)
        assertNull(
            "Must NOT offer «Raddrizza a 90°» when any squared wall (closing included) still exceeds 1°",
            check.squaredCorners
        )
        assertEquals(0f, check.maxCornerShiftMeters, 0.001f)
    }

    @Test
    fun manualDraw_4CornersCloseByTappingFirst_skipsOpenRoomPrompt_andNoLocalFnRefsInArScannerScreen() {
        // 1. Reproduce the 1.0.0 manual flow: place 3 corners (open -> 7.51 m closing wall),
        //    place 4th corner, tap 1st corner to close -> isClosed = true -> NO open-room prompt!
        var scan = ActiveScanState(mode = ScannerMode.MANUAL, snap90Enabled = true)
        scan = applyPlaceCornerManual(scan, Point2D(0.0f, 0.0f)).first
        scan = applyPlaceCornerManual(scan, Point2D(5.0f, 0.0f)).first
        scan = applyPlaceCornerManual(scan, Point2D(5.0f, 5.60f)).first
        assertEquals(3, scan.corners.size)
        assertFalse(scan.isClosed)
        val promptAt3 = evaluateOpenRoomSavePrompt(scan.corners, scan.isClosed, planGuideCornerCount = null)
        assertTrue(promptAt3 is OpenRoomSavePrompt.WithoutPlanGuide)
        assertEquals("La stanza è ancora aperta: la chiudo con una parete di 7,51 m?", promptAt3!!.messageIt)

        // Add 4th corner and close by tapping 1st corner
        scan = applyPlaceCornerManual(scan, Point2D(0.0f, 5.60f)).first
        assertEquals(4, scan.corners.size)
        assertFalse(scan.isClosed)
        val (closedScan, closeBanner) = applyPlaceCornerManual(scan, Point2D(0.02f, 0.02f))
        assertTrue("Tapping near corner #1 must close perimeter", closedScan.isClosed)
        assertNotNull(closeBanner)
        assertNull(
            "Closed 4-corner manual room MUST NOT trigger «Stanza non ancora chiusa»",
            evaluateOpenRoomSavePrompt(closedScan.corners, closedScan.isClosed, planGuideCornerCount = null)
        )

        // 2. Regression guard on ArScannerScreen.kt: local function references (::localFun) have
        //    capture-ignoring equality in Kotlin/Compose and freeze captured `scan` state!
        val sourceFile = listOf(
            File("src/main/kotlin/com/linkvibes/groma/ui/screens/ArScannerScreen.kt"),
            File("app/src/main/kotlin/com/linkvibes/groma/ui/screens/ArScannerScreen.kt")
        ).firstOrNull { it.exists() }
        assertNotNull("ArScannerScreen.kt must be locatable for Compose lambda regression test", sourceFile)
        val src = sourceFile!!.readText()
        val bareLocalFnRef = Regex("""(?<![A-Za-z0-9_])::[a-z][A-Za-z0-9_]*""")
        val matches = bareLocalFnRef.findAll(src).map { it.value }.toList()
        assertTrue(
            "ArScannerScreen.kt must NEVER pass local function references (found: $matches); use lambdas instead",
            matches.isEmpty()
        )
        assertTrue(src.contains("onSaveRoom = { requestManualSaveWithOpenGuard() }"))
        assertTrue(src.contains("onPlaceCorner = { requestManualSaveWithOpenGuard() }"))
        assertTrue(src.contains("BackHandler { requestExitAr() }"))
        assertTrue(src.contains("springBounce(onClick = { requestExitAr() })"))
    }

    @Test
    fun addOpeningOnLastScannedWall_placesDoorAndWindowWithoutOverlap_andWarnsWhenFull() {
        // 2.50 m wall: fits Door (0.85 m) + 0.10 m gap + Window (1.30 m) + margins (0.10 m each) = 2.45 m <= 2.50 m
        // Third opening has 0 m remaining -> MUST warn and keep existing openings untouched!
        var scan = ActiveScanState(
            mode = ScannerMode.MANUAL,
            corners = listOf(Point2D(0.0f, 0.0f), Point2D(2.50f, 0.0f)),
            ceilingHeightMeters = 2.70f
        )

        val (afterDoor, doorMsg) = applyAddOpeningOnLastScannedWall(scan, OpeningType.DOOR)
        assertEquals(1, afterDoor.openings.size)
        assertTrue(doorMsg.contains("Porta"))
        val door = afterDoor.openings[0]
        assertEquals(0.10f, door.offsetFromStartMeters, 0.01f)
        assertEquals(0.85f, door.widthMeters, 0.01f)

        val (afterWindow, windowMsg) = applyAddOpeningOnLastScannedWall(afterDoor, OpeningType.WINDOW)
        assertEquals(2, afterWindow.openings.size)
        assertTrue(windowMsg.contains("Finestra"))
        val win = afterWindow.openings[1]
        assertTrue(
            "Window must start strictly after Door + gap (door end=${door.offsetFromStartMeters + door.widthMeters}, win start=${win.offsetFromStartMeters})",
            win.offsetFromStartMeters >= door.offsetFromStartMeters + door.widthMeters + 0.09f
        )
        assertTrue(
            "Window must stay inside wall margin (end=${win.offsetFromStartMeters + win.widthMeters})",
            win.offsetFromStartMeters + win.widthMeters <= 2.41f
        )

        // Third opening: NO free space left -> openings count stays 2 and clear warning is emitted!
        val (afterFull, fullMsg) = applyAddOpeningOnLastScannedWall(afterWindow, OpeningType.DOOR)
        assertEquals("Full wall must reject overlapping opening", 2, afterFull.openings.size)
        assertTrue(
            "Must warn user when no free space remains (got: $fullMsg)",
            fullMsg.lowercase().contains("nessuno spazio")
        )
    }
}
