package com.linkvibes.groma

import com.google.ar.core.ArCoreApk
import com.linkvibes.groma.ar.ArCoreSupportStatus
import com.linkvibes.groma.ar.ArHardwareProbe
import com.linkvibes.groma.ar.ArScanSessionGuard
import com.linkvibes.groma.ar.AutoMergeResult
import com.linkvibes.groma.ar.FloorElevationCheck
import com.linkvibes.groma.ar.FloorPlanePolicy
import com.linkvibes.groma.ar.MergedCornerSlot
import com.linkvibes.groma.ar.mergeManualAndAutoCorners
import com.linkvibes.groma.ar.rebuildCornersFromAnchors
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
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
}
