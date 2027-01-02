package com.linkvibes.groma.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.linkvibes.groma.ar.ArCoreLiveFrameState
import com.linkvibes.groma.ar.ArCoreSupportStatus
import com.linkvibes.groma.ar.ArHardwareProbe
import com.linkvibes.groma.ar.ArScanSessionGuard
import com.linkvibes.groma.ar.DeviceArCapabilities
import com.linkvibes.groma.ar.GuideMode
import com.linkvibes.groma.ar.rebuildCornersFromAnchors
import com.linkvibes.groma.data.ExportFormat
import com.linkvibes.groma.data.ExportManager
import com.linkvibes.groma.data.ExportResult
import com.linkvibes.groma.data.FloorPlanStorage
import com.linkvibes.groma.data.ProjectRepository
import com.linkvibes.groma.domain.geometry.PlanGuideAligner
import com.linkvibes.groma.domain.geometry.PlanWallComparisonRow
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.geometry.RoomMeshBuilder
import com.linkvibes.groma.domain.geometry.WallDiscrepancyAlert
import com.linkvibes.groma.domain.model.FloorPlanReference
import com.linkvibes.groma.domain.model.HouseProject
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.Render3DMode
import com.linkvibes.groma.domain.model.RoomCategory
import com.linkvibes.groma.domain.model.RoomModel
import com.linkvibes.groma.domain.model.SnapResult
import com.linkvibes.groma.domain.model.UnitSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab(val labelIt: String) {
    PROJECTS("Progetti"),
    SCANNER("Rilievo"),
    FLOORPLAN("Planimetria"),
    VIEWER_3D("Modello 3D")
}

enum class ScannerMode(val labelIt: String) {
    ARCORE("ARCore"),
    MANUAL("Disegno Manuale")
}

data class ScannerModeResolution(
    val mode: ScannerMode,
    val snap90Enabled: Boolean,
    val resolvedInitialMode: Boolean
)

/**
 * Pure policy for updating scanner mode on ARCore capability probe / ON_RESUME refresh:
 * - Never overrides a mode explicitly chosen by the user (`userSelectedMode == true`), e.g. when
 *   returning from Photo Picker / OpenDocument in Manual Drawing with 0 corners placed.
 * - Auto-selects initial mode (ARCORE if READY, else MANUAL) ONLY once on initial startup probe
 *   (`!hasResolvedInitialMode && !userSelectedMode && !hasCorners`).
 * - Falls back from ARCORE to MANUAL if ARCore is no longer READY.
 */
fun resolveScannerModeOnCapabilitiesRefresh(
    currentMode: ScannerMode,
    currentSnap90: Boolean,
    hasCorners: Boolean,
    userSelectedMode: Boolean,
    hasResolvedInitialMode: Boolean,
    arCoreStatus: ArCoreSupportStatus
): ScannerModeResolution {
    if (arCoreStatus == ArCoreSupportStatus.CHECKING) {
        return ScannerModeResolution(currentMode, currentSnap90, hasResolvedInitialMode)
    }
    if (currentMode == ScannerMode.ARCORE && arCoreStatus != ArCoreSupportStatus.READY) {
        return ScannerModeResolution(
            mode = ScannerMode.MANUAL,
            snap90Enabled = if (hasCorners) currentSnap90 else true,
            resolvedInitialMode = true
        )
    }
    if (!hasResolvedInitialMode && !userSelectedMode && !hasCorners) {
        val initialMode = if (arCoreStatus == ArCoreSupportStatus.READY) ScannerMode.ARCORE else ScannerMode.MANUAL
        return ScannerModeResolution(
            mode = initialMode,
            snap90Enabled = initialMode == ScannerMode.MANUAL,
            resolvedInitialMode = true
        )
    }
    return ScannerModeResolution(
        mode = currentMode,
        snap90Enabled = currentSnap90,
        resolvedInitialMode = true
    )
}

data class FloorPlanOverlayState(
    val reference: FloorPlanReference,
    val visible: Boolean = true,
    val opacity: Float = reference.opacity
)

data class ActivePlanGuideState(
    val sourceRoomId: String,
    val sourceRoomName: String,
    val orderedPlanCorners: List<Point2D>
)

data class PlanComparisonSummary(
    val roomName: String,
    val sourcePlanName: String,
    val rows: List<PlanWallComparisonRow>,
    val measuredCornersCount: Int = rows.size,
    val planCornersCount: Int = rows.size
) {
    val partialHeaderIt: String?
        get() = if (planCornersCount >= 3 && measuredCornersCount < planCornersCount) {
            "Rilievo parziale: $measuredCornersCount angoli su $planCornersCount"
        } else {
            null
        }
}

/**
 * Pure reducer for AR session interruption (session closed, recreated, or tab exit):
 * clears ARCore coordinates from the previous session while preserving user-selected
 * [ActiveScanState.guideMode] (e.g. Libero) and active [ActiveScanState.planGuide].
 */
fun resetScanAfterArInterruption(
    current: ActiveScanState,
    nextRoomName: String,
    newSessionId: Long?
): ActiveScanState = ActiveScanState(
    roomName = nextRoomName,
    mode = current.mode,
    snap90Enabled = current.snap90Enabled,
    guideMode = current.guideMode,
    ceilingHeightMeters = current.ceilingHeightMeters,
    arSessionId = newSessionId,
    floorPlanOverlay = current.floorPlanOverlay,
    planGuide = current.planGuide
)

/**
 * Pure reducer for switching scanner mode (ARCore <-> Manual) while preserving [ActiveScanState.guideMode],
 * ceiling height, loaded floor plan overlay, and active plan guide.
 */
fun applySelectScannerMode(
    current: ActiveScanState,
    nextRoomName: String,
    mode: ScannerMode
): ActiveScanState = ActiveScanState(
    roomName = nextRoomName,
    mode = mode,
    snap90Enabled = mode == ScannerMode.MANUAL,
    guideMode = current.guideMode,
    ceilingHeightMeters = current.ceilingHeightMeters,
    floorPlanOverlay = current.floorPlanOverlay,
    planGuide = current.planGuide
)

/**
 * Pure reducer for starting a plan guide on [current]:
 * - Returns null without altering [current] if [startCornerIdx] and [secondCornerIdx] are not adjacent.
 * - When [keepExistingCorners] is true, keeps all already-placed corners, anchors, openings, and flags
 *   so alignment matches them by index 0..k-1.
 * - When [keepExistingCorners] is false, resets corners/anchors cleanly to start from corner 1.
 */
fun applyStartPlanGuide(
    current: ActiveScanState,
    room: RoomModel,
    startCornerIdx: Int,
    secondCornerIdx: Int,
    keepExistingCorners: Boolean
): ActiveScanState? {
    val ordered = PlanGuideAligner.orderPlanCorners(room.corners, startCornerIdx, secondCornerIdx)
        ?: return null
    val guide = ActivePlanGuideState(
        sourceRoomId = room.id,
        sourceRoomName = room.name,
        orderedPlanCorners = ordered
    )
    return if (keepExistingCorners) {
        val initialAlert = PlanGuideAligner.findFirstDiscrepancyInExistingCorners(
            orderedPlanCorners = ordered,
            existingCorners = current.corners,
            isClosed = current.isClosed,
            fromPlanCornerIndices = current.fromPlanCornerIndices
        )
        current.copy(
            planGuide = guide,
            pendingWallDiscrepancy = initialAlert
        )
    } else {
        current.copy(
            corners = emptyList(),
            rawAnchorCorners = emptyList(),
            openings = emptyList(),
            isClosed = false,
            arCornerCount = 0,
            hasAutoDetectedCorners = false,
            planGuide = guide,
            fromPlanCornerIndices = emptySet(),
            pendingWallDiscrepancy = null
        )
    }
}

data class PostSavePlanResolution(
    val comparisonSummary: PlanComparisonSummary?,
    val remainingPlanGuide: ActivePlanGuideState?
)

/**
 * Pure post-save policy for [ActiveScanState.planGuide] and [PlanComparisonSummary]:
 * - In [ScannerMode.MANUAL]: NEVER creates a comparison summary, and ALWAYS preserves [planGuide]
 *   so it remains available when returning to ARCore.
 * - In [ScannerMode.ARCORE]: builds the wall-by-wall comparison summary when [planGuide] is active,
 *   and preserves [planGuide] if the saved room has fewer corners than the guide plan (partial save).
 */
fun resolvePostSavePlanGuideAndComparison(
    mode: ScannerMode,
    planGuide: ActivePlanGuideState?,
    savedRoomName: String,
    savedCorners: List<Point2D>,
    savedFromPlanCornerIndices: Set<Int>
): PostSavePlanResolution {
    if (planGuide == null) {
        return PostSavePlanResolution(comparisonSummary = null, remainingPlanGuide = null)
    }
    if (mode != ScannerMode.ARCORE) {
        return PostSavePlanResolution(
            comparisonSummary = null,
            remainingPlanGuide = planGuide
        )
    }
    val summary = PlanComparisonSummary(
        roomName = savedRoomName,
        sourcePlanName = planGuide.sourceRoomName,
        rows = PlanGuideAligner.buildWallComparisonTable(
            orderedPlanCorners = planGuide.orderedPlanCorners,
            measuredCorners = savedCorners,
            fromPlanCornerIndices = savedFromPlanCornerIndices,
            isMeasuredClosed = savedCorners.size >= planGuide.orderedPlanCorners.size
        ),
        measuredCornersCount = savedCorners.size,
        planCornersCount = planGuide.orderedPlanCorners.size
    )
    val keepGuide = savedCorners.size < planGuide.orderedPlanCorners.size
    return PostSavePlanResolution(
        comparisonSummary = summary,
        remainingPlanGuide = if (keepGuide) planGuide else null
    )
}

/**
 * Pure reducer for placing a corner in Manual Drawing mode (including snap-to-close on corner #1).
 */
fun applyPlaceCornerManual(
    current: ActiveScanState,
    worldPoint: Point2D
): Pair<ActiveScanState, String?> {
    if (current.mode != ScannerMode.MANUAL || current.isClosed) return current to null
    val snap = RoomGeometryEngine.snapCorner(worldPoint, current.corners, current.snap90Enabled)
    if (snap.snappedToClose && current.corners.size >= 3) {
        if (RoomGeometryEngine.hasSelfIntersection(current.corners, closed = true)) {
            return current to "Perimetro incrociato: impossibile chiudere la stanza. Usa Annulla per correggere."
        }
        return current.copy(isClosed = true) to "Perimetro chiuso. Salva la stanza o aggiungi infissi."
    }
    return current.copy(
        corners = current.corners + snap.point,
        arCornerCount = 0,
        realDepthSamplesCount = 0
    ) to null
}

/**
 * Pure reducer for adding a door/window on the last scanned wall without overlapping any existing
 * openings on that wall. Finds the first free span or returns an Italian warning if no space exists.
 */
fun applyAddOpeningOnLastScannedWall(
    current: ActiveScanState,
    type: OpeningType
): Pair<ActiveScanState, String> {
    if (current.corners.size < 2) {
        return current to "Posiziona almeno 2 angoli prima di aggiungere un infisso."
    }
    val wallIdx = if (current.isClosed) current.corners.lastIndex else (current.corners.size - 2)
    val lengths = RoomGeometryEngine.wallLengths(current.corners, closed = current.isClosed)
    val wallLen = lengths.getOrNull(wallIdx) ?: 0f
    return when (
        val placement = RoomGeometryEngine.placeOpeningWithoutOverlap(
            wallIndex = wallIdx,
            wallLengthMeters = wallLen,
            ceilingHeightMeters = current.ceilingHeightMeters,
            existingOpenings = current.openings,
            type = type
        )
    ) {
        is RoomGeometryEngine.OpeningPlacementResult.Placed -> {
            current.copy(openings = current.openings + placement.opening) to
                "${type.displayNameIt} aggiunta alla parete ${wallIdx + 1}"
        }
        is RoomGeometryEngine.OpeningPlacementResult.NoSpace -> {
            current to placement.reasonIt
        }
    }
}

/**
 * Pure reducer for «Rifai l'angolo» in the wall discrepancy dialog:
 * ALWAYS uncloses the perimeter AND drops the last corner (even when the room had just closed
 * on the closing wall), keeping `rawAnchorCorners`, `corners`, `openings`, and `fromPlanCornerIndices`
 * strictly synchronized with a single `requestUndoLastAnchor()` on the GL thread.
 */
fun applyRedoLastCornerForDiscrepancy(current: ActiveScanState): ActiveScanState {
    if (current.corners.isEmpty()) {
        return current.copy(isClosed = false, pendingWallDiscrepancy = null)
    }
    val trimmedRaw = if (current.mode == ScannerMode.ARCORE) {
        current.rawAnchorCorners.dropLast(1)
    } else {
        current.rawAnchorCorners
    }
    val trimmedCorners = if (current.mode == ScannerMode.ARCORE) {
        rebuildCornersFromAnchors(trimmedRaw, current.snap90Enabled)
    } else {
        current.corners.dropLast(1)
    }
    val trimmedOpenings = current.openings.filter { it.wallIndex < (trimmedCorners.size - 1).coerceAtLeast(0) }
    val trimmedFromPlan = current.fromPlanCornerIndices.filter { it < trimmedCorners.size }.toSet()
    return current.copy(
        corners = trimmedCorners,
        rawAnchorCorners = trimmedRaw,
        openings = trimmedOpenings,
        isClosed = false,
        arCornerCount = trimmedRaw.size,
        fromPlanCornerIndices = trimmedFromPlan,
        pendingWallDiscrepancy = null
    )
}

data class ActiveScanState(
    val roomName: String = "Nuova Stanza",
    val category: RoomCategory = RoomCategory.LIVING,
    val ceilingHeightMeters: Float = 2.70f,
    val corners: List<Point2D> = emptyList(),
    val rawAnchorCorners: List<Point2D> = emptyList(),
    val openings: List<Opening> = emptyList(),
    val isClosed: Boolean = false,
    val snap90Enabled: Boolean = false,
    val guideMode: GuideMode = GuideMode.ORTHO_90,
    val mode: ScannerMode = ScannerMode.MANUAL,
    val arSessionId: Long? = null,
    val arFloorElevationY: Float = 0f,
    val arLive: ArCoreLiveFrameState = ArCoreLiveFrameState(),
    val arPreviewSnap: SnapResult? = null,
    val arCornerCount: Int = 0,
    val realDepthSamplesCount: Int = 0,
    val hasAutoDetectedCorners: Boolean = false,
    val floorPlanOverlay: FloorPlanOverlayState? = null,
    val planGuide: ActivePlanGuideState? = null,
    val fromPlanCornerIndices: Set<Int> = emptySet(),
    val pendingWallDiscrepancy: WallDiscrepancyAlert? = null
)

data class RoomScanUiState(
    val selectedTab: AppTab = AppTab.PROJECTS,
    val projects: List<HouseProject> = emptyList(),
    val activeProjectId: String? = null,
    val selectedRoomId: String? = null,
    val showWholeHouseIn2D: Boolean = true,
    val showWholeHouseIn3D: Boolean = true,
    val render3DMode: Render3DMode = Render3DMode.DOLLHOUSE,
    val showCeiling3D: Boolean = false,
    val showFurniture3D: Boolean = true,
    val autoOrbit3D: Boolean = false,
    val isDarkTheme: Boolean = false,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val capabilities: DeviceArCapabilities = DeviceArCapabilities(),
    val scan: ActiveScanState = ActiveScanState(),
    val showExportSheet: Boolean = false,
    val lastExportResult: ExportResult? = null,
    val lastPlanComparison: PlanComparisonSummary? = null,
    val statusBanner: String? = null,
    val roomEditHistory: Map<String, List<RoomModel>> = emptyMap(),
    val hasResolvedInitialMode: Boolean = false,
    val hasUserSelectedMode: Boolean = false
) {
    val activeProject: HouseProject?
        get() = projects.firstOrNull { it.id == activeProjectId } ?: projects.firstOrNull()

    val selectedRoom: RoomModel?
        get() = activeProject?.rooms?.firstOrNull { it.id == selectedRoomId }
            ?: activeProject?.rooms?.firstOrNull()

    fun canUndoRoomEdit(roomId: String?): Boolean =
        roomId != null && !roomEditHistory[roomId].isNullOrEmpty()
}

class RoomScanViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ProjectRepository(application)
    private val _uiState = MutableStateFlow(RoomScanUiState())
    val uiState: StateFlow<RoomScanUiState> = _uiState.asStateFlow()
    private var capabilitiesJob: Job? = null

    init {
        viewModelScope.launch {
            repository.storageErrors.collect { err ->
                _uiState.update { it.copy(statusBanner = err) }
            }
        }
        viewModelScope.launch {
            repository.loadOrSeed()
        }
        refreshCapabilities()
        viewModelScope.launch {
            repository.projects.collect { list ->
                _uiState.update { state ->
                    val activeId = state.activeProjectId
                        ?.takeIf { id -> list.any { it.id == id } }
                        ?: list.firstOrNull()?.id
                    val activeProj = list.firstOrNull { it.id == activeId }
                    val roomId = state.selectedRoomId
                        ?.takeIf { id -> activeProj?.rooms?.any { it.id == id } == true }
                        ?: activeProj?.rooms?.firstOrNull()?.id
                    state.copy(
                        projects = list,
                        activeProjectId = activeId,
                        selectedRoomId = roomId
                    )
                }
            }
        }
    }

    fun refreshCapabilities() {
        capabilitiesJob?.cancel()
        capabilitiesJob = viewModelScope.launch(Dispatchers.Default) {
            val caps = ArHardwareProbe.inspectAsync(getApplication())
            _uiState.update { state ->
                val resolved = resolveScannerModeOnCapabilitiesRefresh(
                    currentMode = state.scan.mode,
                    currentSnap90 = state.scan.snap90Enabled,
                    hasCorners = state.scan.corners.isNotEmpty(),
                    userSelectedMode = state.hasUserSelectedMode,
                    hasResolvedInitialMode = state.hasResolvedInitialMode,
                    arCoreStatus = caps.arCoreStatus
                )
                val mergedCaps = if (caps.arCoreStatus == ArCoreSupportStatus.READY) {
                    caps.copy(
                        depthApiSupported = state.capabilities.depthApiSupported,
                        rawDepthSupported = state.capabilities.rawDepthSupported
                    )
                } else {
                    caps
                }
                state.copy(
                    capabilities = mergedCaps,
                    hasResolvedInitialMode = resolved.resolvedInitialMode,
                    scan = state.scan.copy(
                        mode = resolved.mode,
                        snap90Enabled = resolved.snap90Enabled
                    )
                )
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { state ->
            if (state.selectedTab == AppTab.SCANNER && tab != AppTab.SCANNER) {
                val s = state.scan
                val guard = ArScanSessionGuard.onArSessionClosed(
                    isArCoreMode = s.mode == ScannerMode.ARCORE,
                    placedCorners = s.corners
                )
                if (guard.shouldResetArScan) {
                    val nextIdx = (state.activeProject?.rooms?.size ?: 0) + 1
                    return@update state.copy(
                        selectedTab = tab,
                        scan = resetScanAfterArInterruption(
                            current = s,
                            nextRoomName = "Stanza $nextIdx",
                            newSessionId = null
                        ),
                        statusBanner = guard.warningMessageIt
                    )
                }
            }
            state.copy(selectedTab = tab, statusBanner = null)
        }
    }

    fun selectProject(projectId: String) {
        val currentState = _uiState.value
        val switchingProject = currentState.activeProjectId != null && currentState.activeProjectId != projectId
        if (switchingProject) {
            val unsavedFile = currentState.scan.floorPlanOverlay?.reference?.imageFileName
            FloorPlanStorage.deleteFloorPlanFile(getApplication(), unsavedFile)
        }
        _uiState.update { state ->
            val proj = state.projects.firstOrNull { it.id == projectId }
            val nextScan = if (switchingProject) {
                val nextIdx = (proj?.rooms?.size ?: 0) + 1
                ActiveScanState(
                    roomName = "Stanza $nextIdx",
                    mode = state.scan.mode,
                    snap90Enabled = state.scan.snap90Enabled,
                    guideMode = state.scan.guideMode,
                    ceilingHeightMeters = state.scan.ceilingHeightMeters
                )
            } else {
                state.scan
            }
            state.copy(
                activeProjectId = projectId,
                selectedRoomId = proj?.rooms?.firstOrNull()?.id,
                scan = nextScan
            )
        }
    }

    fun createNewProject(name: String, subtitle: String) {
        val clean = name.trim().ifBlank { "Nuova Casa" }
        val unsavedFile = _uiState.value.scan.floorPlanOverlay?.reference?.imageFileName
        FloorPlanStorage.deleteFloorPlanFile(getApplication(), unsavedFile)
        val proj = HouseProject(
            name = clean,
            subtitle = subtitle.trim().ifBlank { "Rilievo personalizzato" },
            rooms = emptyList()
        )
        viewModelScope.launch {
            repository.upsertProject(proj)
            _uiState.update {
                it.copy(
                    activeProjectId = proj.id,
                    selectedRoomId = null,
                    selectedTab = AppTab.SCANNER,
                    scan = ActiveScanState(
                        roomName = "Stanza 1",
                        mode = it.scan.mode,
                        snap90Enabled = it.scan.snap90Enabled,
                        guideMode = it.scan.guideMode,
                        ceilingHeightMeters = it.scan.ceilingHeightMeters
                    ),
                    statusBanner = "Progetto \"$clean\" creato"
                )
            }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch { repository.deleteProject(projectId) }
    }

    fun selectRoom(roomId: String, openTab: AppTab? = null) {
        _uiState.update { state ->
            state.copy(
                selectedRoomId = roomId,
                selectedTab = openTab ?: state.selectedTab
            )
        }
    }

    fun deleteRoom(roomId: String) {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            repository.deleteRoomFromProject(projectId, roomId)
            _uiState.update { it.copy(statusBanner = "Stanza rimossa dal progetto") }
        }
    }

    fun restoreDemoRooms() {
        val demo = ProjectRepository.createDemoApartment()
        viewModelScope.launch {
            repository.upsertProject(demo)
            val activeOverlayFile = _uiState.value.scan.floorPlanOverlay?.reference?.imageFileName
            repository.cleanupOrphanFloorPlanFiles(
                extraKeepFileNames = setOfNotNull(activeOverlayFile)
            )
            _uiState.update {
                it.copy(
                    activeProjectId = demo.id,
                    selectedRoomId = demo.rooms.firstOrNull()?.id,
                    statusBanner = "Planimetria di esempio caricata (5 stanze · 73.8 m²)"
                )
            }
        }
    }

    fun toggleUnitSystem() {
        _uiState.update {
            val next = if (it.unitSystem == UnitSystem.METRIC) UnitSystem.IMPERIAL else UnitSystem.METRIC
            it.copy(unitSystem = next)
        }
    }

    fun toggleDarkTheme() {
        _uiState.update {
            val next = !it.isDarkTheme
            it.copy(
                isDarkTheme = next,
                statusBanner = if (next) "Tema Scuro GROMA" else "Tema Porcellana Chiara"
            )
        }
    }

    // --- 2D CAD Controls ---

    fun setShowWholeHouseIn2D(wholeHouse: Boolean) {
        _uiState.update { it.copy(showWholeHouseIn2D = wholeHouse) }
    }

    fun pushRoomEditSnapshot(roomId: String) {
        val room = _uiState.value.activeProject?.rooms?.firstOrNull { it.id == roomId } ?: return
        _uiState.update { state ->
            val prev = state.roomEditHistory[roomId].orEmpty()
            if (prev.lastOrNull() == room) return@update state
            val next = (prev + room).takeLast(25)
            state.copy(roomEditHistory = state.roomEditHistory + (roomId to next))
        }
    }

    fun undoLastRoomEdit(roomId: String) {
        val state = _uiState.value
        val projectId = state.activeProject?.id ?: return
        val stack = state.roomEditHistory[roomId].orEmpty()
        if (stack.isEmpty()) return
        val previousRoom = stack.last()
        val remaining = stack.dropLast(1)
        viewModelScope.launch {
            repository.updateRoomInProject(projectId, previousRoom)
            _uiState.update { s ->
                s.copy(
                    roomEditHistory = s.roomEditHistory + (roomId to remaining),
                    statusBanner = "Ultima modifica annullata"
                )
            }
        }
    }

    fun updateWallLength(roomId: String, wallIndex: Int, newLengthMeters: Float) {
        val project = _uiState.value.activeProject ?: return
        val room = project.rooms.firstOrNull { it.id == roomId } ?: return
        val updated = RoomGeometryEngine.updateWallLength(room, wallIndex, newLengthMeters)
        if (updated == room) {
            _uiState.update { it.copy(statusBanner = "Impossibile ridimensionare: il perimetro si incrocerebbe.") }
            return
        }
        pushRoomEditSnapshot(roomId)
        viewModelScope.launch {
            repository.updateRoomInProject(project.id, updated)
            _uiState.update {
                it.copy(statusBanner = "Parete ${wallIndex + 1} calibrata a ${RoomGeometryEngine.formatLength(newLengthMeters, it.unitSystem)}")
            }
        }
    }

    fun moveRoomCorner(
        roomId: String,
        cornerIndex: Int,
        newWorldPos: Point2D,
        snapToNeighbors: Boolean = true
    ): Boolean {
        val project = _uiState.value.activeProject ?: return false
        val room = project.rooms.firstOrNull { it.id == roomId } ?: return false
        val updated = RoomGeometryEngine.moveRoomCorner(room, cornerIndex, newWorldPos, snapToNeighbors)
            ?: return false
        applyRoomUpdateOptimistically(project.id, updated)
        return true
    }

    fun moveRoomWallParallel(
        baseRoom: RoomModel,
        wallIndex: Int,
        totalDeltaWorld: Point2D,
        roundResult: Boolean
    ): Boolean {
        val project = _uiState.value.activeProject ?: return false
        val updated = RoomGeometryEngine.moveWallParallel(
            room = baseRoom,
            wallIndex = wallIndex,
            deltaWorld = totalDeltaWorld,
            roundResult = roundResult
        ) ?: return false
        applyRoomUpdateOptimistically(project.id, updated, persist = roundResult)
        return true
    }

    private fun applyRoomUpdateOptimistically(
        projectId: String,
        updatedRoom: RoomModel,
        persist: Boolean = true
    ) {
        _uiState.update { state ->
            state.copy(
                projects = state.projects.map { proj ->
                    if (proj.id == projectId) {
                        proj.copy(rooms = proj.rooms.map { if (it.id == updatedRoom.id) updatedRoom else it })
                    } else {
                        proj
                    }
                }
            )
        }
        if (persist) {
            viewModelScope.launch {
                repository.updateRoomInProject(projectId, updatedRoom)
            }
        }
    }

    fun removeRoomCorner(roomId: String, cornerIndex: Int) {
        val project = _uiState.value.activeProject ?: return
        val room = project.rooms.firstOrNull { it.id == roomId } ?: return
        val updated = RoomGeometryEngine.removeRoomCorner(room, cornerIndex)
        if (updated == null) {
            _uiState.update {
                it.copy(statusBanner = "Impossibile eliminare l'angolo (servono almeno 3 angoli senza incroci).")
            }
            return
        }
        pushRoomEditSnapshot(roomId)
        viewModelScope.launch {
            repository.updateRoomInProject(project.id, updated)
            _uiState.update { it.copy(statusBanner = "Angolo ${cornerIndex + 1} rimosso") }
        }
    }

    fun insertCornerOnWall(roomId: String, wallIndex: Int) {
        val project = _uiState.value.activeProject ?: return
        val room = project.rooms.firstOrNull { it.id == roomId } ?: return
        pushRoomEditSnapshot(roomId)
        val updated = RoomGeometryEngine.insertCornerOnWall(room, wallIndex)
        viewModelScope.launch {
            repository.updateRoomInProject(project.id, updated)
            _uiState.update { it.copy(statusBanner = "Nuovo angolo aggiunto sulla parete ${wallIndex + 1}") }
        }
    }

    fun squareUpRoomTo90(roomId: String) {
        val project = _uiState.value.activeProject ?: return
        val room = project.rooms.firstOrNull { it.id == roomId } ?: return
        val updated = RoomGeometryEngine.squareUpRoomTo90(room)
        if (updated == room) {
            _uiState.update { it.copy(statusBanner = "Angoli già raddrizzati o non squadrabili senza incroci.") }
            return
        }
        pushRoomEditSnapshot(roomId)
        viewModelScope.launch {
            repository.updateRoomInProject(project.id, updated)
            _uiState.update { it.copy(statusBanner = "Pareti raddrizzate a 90° rispetto alla 1ª parete") }
        }
    }

    fun addOpeningToWall(roomId: String, wallIndex: Int, type: OpeningType) {
        val project = _uiState.value.activeProject ?: return
        val room = project.rooms.firstOrNull { it.id == roomId } ?: return
        val lengths = RoomGeometryEngine.wallLengths(room.corners, closed = true)
        val wallLen = lengths.getOrNull(wallIndex) ?: return
        when (
            val placement = RoomGeometryEngine.placeOpeningWithoutOverlap(
                wallIndex = wallIndex,
                wallLengthMeters = wallLen,
                ceilingHeightMeters = room.ceilingHeightMeters,
                existingOpenings = room.openings,
                type = type
            )
        ) {
            is RoomGeometryEngine.OpeningPlacementResult.Placed -> {
                val updated = room.copy(openings = room.openings + placement.opening)
                viewModelScope.launch {
                    repository.updateRoomInProject(project.id, updated)
                    _uiState.update { it.copy(statusBanner = "${type.displayNameIt} aggiunta alla parete ${wallIndex + 1}") }
                }
            }
            is RoomGeometryEngine.OpeningPlacementResult.NoSpace -> {
                _uiState.update { it.copy(statusBanner = placement.reasonIt) }
            }
        }
    }

    // --- 3D Viewer Controls ---

    fun setShowWholeHouseIn3D(wholeHouse: Boolean) {
        _uiState.update { it.copy(showWholeHouseIn3D = wholeHouse) }
    }

    fun setRender3DMode(mode: Render3DMode) {
        _uiState.update { it.copy(render3DMode = mode) }
    }

    fun toggleCeiling3D() {
        _uiState.update { it.copy(showCeiling3D = !it.showCeiling3D) }
    }

    fun toggleFurniture3D() {
        _uiState.update { it.copy(showFurniture3D = !it.showFurniture3D) }
    }

    fun toggleAutoOrbit3D() {
        _uiState.update { it.copy(autoOrbit3D = !it.autoOrbit3D) }
    }

    // --- Real ARCore Session & Manual Drafting Controls ---

    fun selectScannerMode(mode: ScannerMode) {
        _uiState.update { state ->
            if (mode == ScannerMode.ARCORE && state.capabilities.arCoreStatus != ArCoreSupportStatus.READY) {
                return@update state.copy(
                    statusBanner = "ARCore non disponibile: usa Disegno Manuale"
                )
            }
            val nextIdx = (state.activeProject?.rooms?.size ?: 0) + 1
            state.copy(
                hasResolvedInitialMode = true,
                hasUserSelectedMode = true,
                scan = applySelectScannerMode(
                    current = state.scan,
                    nextRoomName = "Stanza $nextIdx",
                    mode = mode
                )
            )
        }
    }

    fun onArSessionStarted(sessionId: Long, depthApiSupported: Boolean = false, rawDepthSupported: Boolean = false) {
        _uiState.update { state ->
            val s = state.scan
            val updatedCaps = state.capabilities.copy(
                depthApiSupported = depthApiSupported,
                rawDepthSupported = rawDepthSupported
            )
            val guard = ArScanSessionGuard.onNewArSessionStarted(
                isArCoreMode = s.mode == ScannerMode.ARCORE,
                previousSessionId = s.arSessionId,
                newSessionId = sessionId,
                placedCorners = s.corners
            )
            if (guard.shouldResetArScan) {
                val nextIdx = (state.activeProject?.rooms?.size ?: 0) + 1
                state.copy(
                    capabilities = updatedCaps,
                    scan = resetScanAfterArInterruption(
                        current = s,
                        nextRoomName = "Stanza $nextIdx",
                        newSessionId = sessionId
                    ),
                    statusBanner = guard.warningMessageIt
                )
            } else {
                state.copy(
                    capabilities = updatedCaps,
                    scan = s.copy(arSessionId = sessionId)
                )
            }
        }
    }

    fun onArSessionClosed(closedSessionId: Long) {
        _uiState.update { state ->
            val s = state.scan
            if (s.arSessionId != null && s.arSessionId != closedSessionId) {
                return@update state
            }
            val guard = ArScanSessionGuard.onArSessionClosed(
                isArCoreMode = s.mode == ScannerMode.ARCORE,
                placedCorners = s.corners
            )
            if (guard.shouldResetArScan) {
                val nextIdx = (state.activeProject?.rooms?.size ?: 0) + 1
                state.copy(
                    scan = resetScanAfterArInterruption(
                        current = s,
                        nextRoomName = "Stanza $nextIdx",
                        newSessionId = null
                    ),
                    statusBanner = guard.warningMessageIt
                )
            } else {
                state.copy(
                    scan = s.copy(
                        arSessionId = null,
                        arLive = ArCoreLiveFrameState(),
                        arPreviewSnap = null
                    )
                )
            }
        }
    }

    fun onArCoreFrameUpdate(frameState: ArCoreLiveFrameState) {
        _uiState.update { state ->
            val s = state.scan
            if (s.mode != ScannerMode.ARCORE) return@update state
            if (s.arSessionId != null && frameState.sessionId != 0L && frameState.sessionId != s.arSessionId) {
                return@update state
            }

            // Re-read continuously updated ARCore Anchor poses so drift corrections refine
            // every wall length and floor area live.
            val hasSyncedAnchors = frameState.liveAnchorCorners.isNotEmpty() &&
                frameState.liveAnchorCorners.size == s.rawAnchorCorners.size
            val updatedRawAnchors = if (hasSyncedAnchors) frameState.liveAnchorCorners else s.rawAnchorCorners
            val updatedCorners = if (hasSyncedAnchors) {
                rebuildCornersFromAnchors(updatedRawAnchors, s.snap90Enabled)
            } else {
                s.corners
            }

            val hit = frameState.floorHit
            val previewSnap = hit?.let {
                RoomGeometryEngine.snapCorner(
                    candidate = it.floorPoint,
                    existingCorners = updatedCorners,
                    snapEnabled = s.snap90Enabled,
                    relativeToFirstWall = true
                )
            }
            val maxRealDepth = maxOf(s.realDepthSamplesCount, frameState.realDepthSamples)
            state.copy(
                scan = s.copy(
                    corners = updatedCorners,
                    rawAnchorCorners = updatedRawAnchors,
                    arLive = frameState,
                    arPreviewSnap = previewSnap,
                    arFloorElevationY = hit?.floorElevationY ?: s.arFloorElevationY,
                    realDepthSamplesCount = maxRealDepth
                )
            )
        }
    }

    fun selectGuideMode(mode: GuideMode) {
        _uiState.update { state ->
            state.copy(
                scan = state.scan.copy(guideMode = mode),
                statusBanner = when (mode) {
                    GuideMode.ORTHO_90 -> "Guida 90° attiva (riferita alla 1ª parete)"
                    GuideMode.STRAIGHT -> "Guida Dritto attiva (prolunga parete)"
                    GuideMode.FREE -> "Modalità Libera attiva"
                }
            )
        }
    }

    fun toggleSnap90() {
        _uiState.update { state ->
            val s = state.scan
            val nextSnapEnabled = !s.snap90Enabled
            val updatedCorners = if (s.mode == ScannerMode.ARCORE && s.rawAnchorCorners.isNotEmpty()) {
                rebuildCornersFromAnchors(s.rawAnchorCorners, nextSnapEnabled)
            } else {
                s.corners
            }
            val previewSnap = s.arLive.floorHit?.let {
                RoomGeometryEngine.snapCorner(
                    candidate = it.floorPoint,
                    existingCorners = updatedCorners,
                    snapEnabled = nextSnapEnabled,
                    relativeToFirstWall = true
                )
            }
            state.copy(
                scan = s.copy(
                    corners = updatedCorners,
                    snap90Enabled = nextSnapEnabled,
                    arPreviewSnap = previewSnap
                )
            )
        }
    }

    fun setScanCeilingHeight(heightMeters: Float) {
        _uiState.update {
            it.copy(scan = it.scan.copy(ceilingHeightMeters = heightMeters.coerceIn(2.10f, 4.50f)))
        }
    }

    fun startPlanGuide(
        room: RoomModel,
        startCornerIdx: Int,
        secondCornerIdx: Int,
        keepExistingCorners: Boolean = false
    ): Boolean {
        var started = false
        _uiState.update { state ->
            val updated = applyStartPlanGuide(
                current = state.scan,
                room = room,
                startCornerIdx = startCornerIdx,
                secondCornerIdx = secondCornerIdx,
                keepExistingCorners = keepExistingCorners
            )
            if (updated == null) {
                return@update state.copy(
                    statusBanner = "Scegli due angoli adiacenti sulla pianta di riferimento."
                )
            }
            started = true
            val banner = if (keepExistingCorners && updated.corners.isNotEmpty()) {
                "Pianta guida «${room.name}» attivata sui ${updated.corners.size} angoli già fissati"
            } else {
                "Pianta guida «${room.name}» attiva: fissa il 1° e il 2° angolo"
            }
            state.copy(scan = updated, statusBanner = banner)
        }
        return started
    }

    fun clearPlanGuide() {
        _uiState.update { state ->
            state.copy(
                scan = state.scan.copy(
                    planGuide = null,
                    pendingWallDiscrepancy = null
                ),
                statusBanner = "Guida da pianta disattivata"
            )
        }
    }

    fun dismissWallDiscrepancy() {
        _uiState.update { state ->
            state.copy(scan = state.scan.copy(pendingWallDiscrepancy = null))
        }
    }

    fun redoLastCornerForDiscrepancy() {
        _uiState.update { state ->
            state.copy(scan = applyRedoLastCornerForDiscrepancy(state.scan))
        }
    }

    fun dismissPlanComparison() {
        _uiState.update { it.copy(lastPlanComparison = null) }
    }

    /**
     * Records a corner anchored to a real ARCore Anchor on the validated floor plane.
     * Returns true if kept as a new distinct corner anchor, or false if the tap closed the
     * perimeter (or was ignored) so the GL controller can detach the redundant closing anchor.
     */
    fun onAnchorCornerAdded(rawPoint: Point2D, floorElevationY: Float): Boolean {
        var keptAnchor = false
        _uiState.update { state ->
            val s = state.scan
            if (s.mode != ScannerMode.ARCORE || s.isClosed) return@update state
            val snap = RoomGeometryEngine.snapCorner(
                candidate = rawPoint,
                existingCorners = s.corners,
                snapEnabled = s.snap90Enabled,
                relativeToFirstWall = true
            )
            if (snap.snappedToClose && s.corners.size >= 3) {
                if (RoomGeometryEngine.hasSelfIntersection(s.corners, closed = true)) {
                    return@update state.copy(
                        statusBanner = "Perimetro incrociato: impossibile chiudere la stanza. Usa Annulla per correggere gli angoli."
                    )
                }
                val closingAlert = s.planGuide?.let { guide ->
                    PlanGuideAligner.checkClosingWallDiscrepancy(
                        orderedPlanCorners = guide.orderedPlanCorners,
                        measuredCorners = s.corners,
                        fromPlanCornerIndices = s.fromPlanCornerIndices
                    )
                }
                return@update state.copy(
                    scan = s.copy(
                        isClosed = true,
                        pendingWallDiscrepancy = closingAlert
                    ),
                    statusBanner = "Perimetro chiuso su pavimento AR. Salva la stanza."
                )
            }
            keptAnchor = true
            val nextRaw = s.rawAnchorCorners + rawPoint
            val nextCorners = rebuildCornersFromAnchors(nextRaw, s.snap90Enabled)
            // Check latest open wall (wallIdx <= n - 2): length (> 20 cm), signed turn (> 20° from corner #3),
            // or extra corner beyond the plan's corner count («La pianta ha N angoli, questo è in più»).
            val wallAlert = s.planGuide?.let { guide ->
                PlanGuideAligner.checkOpenWallDiscrepancy(guide.orderedPlanCorners, nextCorners)
            }
            state.copy(
                scan = s.copy(
                    corners = nextCorners,
                    rawAnchorCorners = nextRaw,
                    arFloorElevationY = floorElevationY,
                    arCornerCount = nextRaw.size,
                    pendingWallDiscrepancy = wallAlert
                )
            )
        }
        return keptAnchor
    }

    fun onExactCornerAnchored(
        rawPoint: Point2D,
        floorElevationY: Float,
        closeAfter: Boolean,
        markFromPlan: Boolean = false
    ) {
        _uiState.update { state ->
            val s = state.scan
            if (s.mode != ScannerMode.ARCORE || s.isClosed) return@update state
            val newCornerIdx = s.rawAnchorCorners.size
            val nextRaw = s.rawAnchorCorners + rawPoint
            val nextCorners = rebuildCornersFromAnchors(nextRaw, s.snap90Enabled)
            val nextFromPlan = if (markFromPlan) s.fromPlanCornerIndices + newCornerIdx else s.fromPlanCornerIndices

            val wallAlert = if (!markFromPlan) {
                s.planGuide?.let { guide ->
                    val openAlert = PlanGuideAligner.checkOpenWallDiscrepancy(
                        orderedPlanCorners = guide.orderedPlanCorners,
                        measuredCorners = nextCorners
                    )
                    val closingAlert = if (closeAfter) {
                        PlanGuideAligner.checkClosingWallDiscrepancy(
                            orderedPlanCorners = guide.orderedPlanCorners,
                            measuredCorners = nextCorners,
                            fromPlanCornerIndices = nextFromPlan
                        )
                    } else {
                        null
                    }
                    openAlert ?: closingAlert
                }
            } else {
                null
            }

            if (closeAfter && nextCorners.size >= 3) {
                if (RoomGeometryEngine.hasSelfIntersection(nextCorners, closed = true)) {
                    return@update state.copy(
                        statusBanner = "Perimetro incrociato: impossibile chiudere a 90°."
                    )
                }
                return@update state.copy(
                    scan = s.copy(
                        corners = nextCorners,
                        rawAnchorCorners = nextRaw,
                        arFloorElevationY = floorElevationY,
                        arCornerCount = nextRaw.size,
                        isClosed = true,
                        fromPlanCornerIndices = nextFromPlan,
                        pendingWallDiscrepancy = wallAlert
                    ),
                    statusBanner = if (markFromPlan) {
                        "Angolo ${newCornerIdx + 1} fissato da pianta e perimetro chiuso."
                    } else {
                        "Stanza chiusa automaticamente a 90° (${nextCorners.size} angoli)."
                    }
                )
            }
            state.copy(
                scan = s.copy(
                    corners = nextCorners,
                    rawAnchorCorners = nextRaw,
                    arFloorElevationY = floorElevationY,
                    arCornerCount = nextRaw.size,
                    fromPlanCornerIndices = nextFromPlan,
                    pendingWallDiscrepancy = wallAlert
                ),
                statusBanner = if (markFromPlan) {
                    "Angolo ${newCornerIdx + 1} fissato da pianta (segnato come stimato)"
                } else {
                    state.statusBanner
                }
            )
        }
    }

    fun onTruncatedAfterCorner(keepUpToIndex: Int) {
        _uiState.update { state ->
            val s = state.scan
            if (keepUpToIndex !in s.rawAnchorCorners.indices) return@update state
            val trimmedRaw = s.rawAnchorCorners.take(keepUpToIndex + 1)
            val trimmedCorners = rebuildCornersFromAnchors(trimmedRaw, s.snap90Enabled)
            val trimmedOpenings = s.openings.filter { it.wallIndex < (trimmedCorners.size - 1).coerceAtLeast(0) }
            val trimmedFromPlan = s.fromPlanCornerIndices.filter { it <= keepUpToIndex }.toSet()
            state.copy(
                scan = s.copy(
                    corners = trimmedCorners,
                    rawAnchorCorners = trimmedRaw,
                    openings = trimmedOpenings,
                    isClosed = false,
                    arCornerCount = trimmedRaw.size,
                    fromPlanCornerIndices = trimmedFromPlan,
                    pendingWallDiscrepancy = null
                ),
                statusBanner = "Ripartito dall'angolo ${keepUpToIndex + 1}"
            )
        }
    }

    fun onAllAnchorsRealigned(
        shiftedRawCorners: List<Point2D>,
        floorElevationY: Float,
        shiftMeters: Float
    ) {
        _uiState.update { state ->
            val s = state.scan
            if (s.mode != ScannerMode.ARCORE || shiftedRawCorners.isEmpty()) return@update state
            val rebuilt = rebuildCornersFromAnchors(shiftedRawCorners, s.snap90Enabled)
            val cm = (shiftMeters * 100f).toInt()
            state.copy(
                scan = s.copy(
                    corners = rebuilt,
                    rawAnchorCorners = shiftedRawCorners,
                    arFloorElevationY = floorElevationY,
                    arCornerCount = shiftedRawCorners.size
                ),
                statusBanner = "Ancoraggi riallineati (scarto corretto: $cm cm)"
            )
        }
    }

    fun onAutoCornersApplied(
        anchoredCorners: List<Point2D>,
        floorElevationY: Float,
        closePerimeter: Boolean
    ) {
        _uiState.update { state ->
            val s = state.scan
            if (s.mode != ScannerMode.ARCORE || anchoredCorners.isEmpty()) return@update state
            val rebuilt = rebuildCornersFromAnchors(anchoredCorners, s.snap90Enabled)
            val closed = closePerimeter && rebuilt.size >= 3
            val msg = if (closed) {
                "${rebuilt.size} angoli auto applicati. Controlla prima di salvare (armadi alti possono sembrare muri)."
            } else {
                "${rebuilt.size} angoli auto applicati: completa e controlla prima di salvare (attenzione ad armadi alti)."
            }
            state.copy(
                scan = s.copy(
                    corners = rebuilt,
                    rawAnchorCorners = anchoredCorners,
                    openings = emptyList(),
                    isClosed = closed,
                    arFloorElevationY = floorElevationY,
                    arCornerCount = anchoredCorners.size,
                    hasAutoDetectedCorners = true,
                    fromPlanCornerIndices = emptySet(),
                    pendingWallDiscrepancy = null
                ),
                statusBanner = msg
            )
        }
    }

    fun onAutoCornersMerged(
        mergedRawCorners: List<Point2D>,
        remappedOpenings: List<Opening>,
        floorElevationY: Float,
        closePerimeter: Boolean
    ) {
        _uiState.update { state ->
            val s = state.scan
            if (s.mode != ScannerMode.ARCORE || mergedRawCorners.isEmpty()) return@update state
            val candidateRebuilt = rebuildCornersFromAnchors(mergedRawCorners, s.snap90Enabled)
            val willClose = closePerimeter && candidateRebuilt.size >= 3
            val safeCorners = if (RoomGeometryEngine.hasSelfIntersection(candidateRebuilt, closed = willClose)) {
                mergedRawCorners.map { RoomGeometryEngine.roundToCm(it) }
            } else {
                candidateRebuilt
            }
            if (RoomGeometryEngine.hasSelfIntersection(safeCorners, closed = willClose)) {
                return@update state.copy(
                    statusBanner = "Impossibile unire gli angoli: il perimetro risultante si auto-interseca."
                )
            }
            val addedDelta = (mergedRawCorners.size - s.rawAnchorCorners.size).coerceAtLeast(0)
            val msg = if (willClose) {
                "Uniti +$addedDelta angoli auto (perimetro chiuso, punti e infissi conservati). Controlla prima di salvare."
            } else {
                "Uniti +$addedDelta angoli auto nell'ordine del perimetro (punti e infissi conservati). Controlla prima di salvare."
            }
            state.copy(
                scan = s.copy(
                    corners = safeCorners,
                    rawAnchorCorners = mergedRawCorners,
                    openings = remappedOpenings,
                    isClosed = willClose,
                    arFloorElevationY = floorElevationY,
                    arCornerCount = mergedRawCorners.size,
                    hasAutoDetectedCorners = true,
                    fromPlanCornerIndices = emptySet(),
                    pendingWallDiscrepancy = null
                ),
                statusBanner = msg
            )
        }
    }

    fun closeArPerimeter() {
        _uiState.update { state ->
            val s = state.scan
            if (s.mode != ScannerMode.ARCORE || s.isClosed || s.corners.size < 3) return@update state
            if (RoomGeometryEngine.hasSelfIntersection(s.corners, closed = true)) {
                return@update state.copy(
                    statusBanner = "Perimetro incrociato: impossibile chiudere la stanza. Usa Annulla per correggere gli angoli."
                )
            }
            val closingAlert = s.planGuide?.let { guide ->
                PlanGuideAligner.checkClosingWallDiscrepancy(
                    orderedPlanCorners = guide.orderedPlanCorners,
                    measuredCorners = s.corners,
                    fromPlanCornerIndices = s.fromPlanCornerIndices
                )
            }
            state.copy(
                scan = s.copy(
                    isClosed = true,
                    pendingWallDiscrepancy = closingAlert
                ),
                statusBanner = "Perimetro chiuso su pavimento AR. Salva la stanza."
            )
        }
    }

    fun onAnchorPlaceRejected(reasonIt: String) {
        _uiState.update { it.copy(statusBanner = reasonIt) }
    }

    /**
     * Places a room corner on the interactive 2D manual drafting grid (zero fake AR telemetry).
     */
    fun placeCornerManual(worldPoint: Point2D) {
        _uiState.update { state ->
            val (nextScan, banner) = applyPlaceCornerManual(state.scan, worldPoint)
            state.copy(
                scan = nextScan,
                statusBanner = banner ?: state.statusBanner
            )
        }
    }

    fun addOpeningOnLastScannedWall(type: OpeningType) {
        _uiState.update { state ->
            val (nextScan, banner) = applyAddOpeningOnLastScannedWall(state.scan, type)
            state.copy(scan = nextScan, statusBanner = banner)
        }
    }

    fun undoLastCorner() {
        _uiState.update { state ->
            val s = state.scan
            when {
                s.isClosed -> state.copy(scan = s.copy(isClosed = false, pendingWallDiscrepancy = null))
                s.corners.isNotEmpty() -> {
                    val trimmedRaw = if (s.mode == ScannerMode.ARCORE) s.rawAnchorCorners.dropLast(1) else s.rawAnchorCorners
                    val trimmed = if (s.mode == ScannerMode.ARCORE) {
                        rebuildCornersFromAnchors(trimmedRaw, s.snap90Enabled)
                    } else {
                        s.corners.dropLast(1)
                    }
                    val trimmedOpenings = s.openings.filter { it.wallIndex < (trimmed.size - 1).coerceAtLeast(0) }
                    val trimmedFromPlan = s.fromPlanCornerIndices.filter { it < trimmed.size }.toSet()
                    state.copy(
                        scan = s.copy(
                            corners = trimmed,
                            rawAnchorCorners = trimmedRaw,
                            openings = trimmedOpenings,
                            arCornerCount = trimmedRaw.size,
                            fromPlanCornerIndices = trimmedFromPlan,
                            pendingWallDiscrepancy = null
                        )
                    )
                }
                else -> state
            }
        }
    }

    fun setManualFloorPlanOverlay(reference: FloorPlanReference) {
        val oldFile = _uiState.value.scan.floorPlanOverlay?.reference?.imageFileName
        if (oldFile != null && oldFile != reference.imageFileName) {
            FloorPlanStorage.deleteFloorPlanFile(getApplication(), oldFile)
        }
        _uiState.update { state ->
            state.copy(
                scan = state.scan.copy(
                    floorPlanOverlay = FloorPlanOverlayState(
                        reference = reference,
                        visible = true,
                        opacity = reference.opacity
                    )
                ),
                statusBanner = "Pianta caricata: griglia a precisione 1 cm attiva"
            )
        }
    }

    fun toggleFloorPlanOverlayVisibility() {
        _uiState.update { state ->
            val current = state.scan.floorPlanOverlay ?: return@update state
            state.copy(
                scan = state.scan.copy(
                    floorPlanOverlay = current.copy(visible = !current.visible)
                )
            )
        }
    }

    fun setFloorPlanOverlayOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.15f, 0.95f)
        _uiState.update { state ->
            val current = state.scan.floorPlanOverlay ?: return@update state
            state.copy(
                scan = state.scan.copy(
                    floorPlanOverlay = current.copy(opacity = clamped)
                )
            )
        }
    }

    fun removeManualFloorPlanOverlay() {
        val fileToDelete = _uiState.value.scan.floorPlanOverlay?.reference?.imageFileName
        FloorPlanStorage.deleteFloorPlanFile(getApplication(), fileToDelete)
        _uiState.update { state ->
            state.copy(
                scan = state.scan.copy(floorPlanOverlay = null),
                statusBanner = "Pianta di sfondo rimossa"
            )
        }
    }

    fun showTransientMessage(message: String) {
        _uiState.update { it.copy(statusBanner = message) }
    }

    fun resetScan() {
        val currentScan = _uiState.value.scan
        val keepOverlay = if (currentScan.mode == ScannerMode.ARCORE) {
            currentScan.floorPlanOverlay
        } else {
            FloorPlanStorage.deleteFloorPlanFile(
                getApplication(),
                currentScan.floorPlanOverlay?.reference?.imageFileName
            )
            null
        }
        _uiState.update { state ->
            val nextIdx = (state.activeProject?.rooms?.size ?: 0) + 1
            state.copy(
                scan = ActiveScanState(
                    roomName = "Stanza $nextIdx",
                    mode = state.scan.mode,
                    snap90Enabled = state.scan.snap90Enabled,
                    guideMode = state.scan.guideMode,
                    ceilingHeightMeters = state.scan.ceilingHeightMeters,
                    arSessionId = state.scan.arSessionId,
                    floorPlanOverlay = keepOverlay,
                    planGuide = if (state.scan.mode == ScannerMode.ARCORE) state.scan.planGuide else null
                )
            )
        }
    }

    fun saveScannedRoom(overrideCorners: List<Point2D>? = null): Boolean {
        val state = _uiState.value
        val s = state.scan
        val projectId = state.activeProject?.id ?: return false
        val effectiveCorners = overrideCorners ?: s.corners
        if (effectiveCorners.size < 3) {
            _uiState.update { it.copy(statusBanner = "Servono almeno 3 angoli per salvare la stanza.") }
            return false
        }
        if (RoomGeometryEngine.hasSelfIntersection(effectiveCorners, closed = true)) {
            _uiState.update {
                it.copy(
                    statusBanner = "Impossibile salvare: il perimetro si auto-interseca. Usa Annulla o Reset per correggere gli angoli."
                )
            }
            return false
        }
        if (RoomGeometryEngine.polygonArea(effectiveCorners) < 0.10f) {
            _uiState.update {
                it.copy(statusBanner = "Impossibile salvare: superficie nulla o angoli allineati.")
            }
            return false
        }
        // Rotate saved room so wall 0 lies parallel to the X/Y axes (keeps blueprint straight
        // and ensures 2D X/Y 90° corner snapping works seamlessly on ARCore scans too).
        // Also record the exact (rotationDeg, translationX, translationY) in FloorPlanReference so
        // every saved room corner stays aligned to the exact same point on the background floor plan!
        val aligned = RoomGeometryEngine.alignRoomToFirstWallAxesWithTransform(effectiveCorners)
        val normalized = aligned.corners
        val isRealArScan = s.mode == ScannerMode.ARCORE &&
            s.arCornerCount >= 3 &&
            s.arCornerCount == effectiveCorners.size
        val realDepth = if (isRealArScan) s.realDepthSamplesCount else 0

        val defaultName = if (isRealArScan) {
            "Rilievo AR ${(state.activeProject?.rooms?.size ?: 0) + 1}"
        } else {
            "Stanza ${(state.activeProject?.rooms?.size ?: 0) + 1}"
        }
        // Attach manual background plan ONLY when saving a Manual Drawing room;
        // in ARCore mode keep any loaded manual floorPlanOverlay untouched for when returning to Manual.
        val savedPlanRef = if (s.mode == ScannerMode.MANUAL) {
            s.floorPlanOverlay?.let { ov ->
                ov.reference.copy(
                    opacity = ov.opacity,
                    rotationDeg = aligned.rotationDeg,
                    offsetX = aligned.translationX,
                    offsetY = aligned.translationY
                )
            }
        } else {
            null
        }
        val remainingOverlay = if (s.mode == ScannerMode.ARCORE) s.floorPlanOverlay else null
        val savedFromPlan = if (s.mode == ScannerMode.ARCORE) {
            s.fromPlanCornerIndices.filter { it in normalized.indices }.toSet()
        } else {
            emptySet()
        }
        val newRoom = RoomModel(
            name = s.roomName.trim().ifBlank { defaultName },
            category = s.category,
            corners = normalized,
            ceilingHeightMeters = s.ceilingHeightMeters,
            openings = s.openings,
            scannedWithArCore = isRealArScan,
            depthSamplesCount = realDepth,
            backgroundPlan = savedPlanRef,
            fromPlanCornerIndices = savedFromPlan
        )
        val postSavePlan = resolvePostSavePlanGuideAndComparison(
            mode = s.mode,
            planGuide = s.planGuide,
            savedRoomName = newRoom.name,
            savedCorners = normalized,
            savedFromPlanCornerIndices = savedFromPlan
        )
        viewModelScope.launch {
            repository.addRoomToProject(projectId, newRoom)
            _uiState.update {
                it.copy(
                    selectedRoomId = newRoom.id,
                    selectedTab = AppTab.VIEWER_3D,
                    showWholeHouseIn3D = false,
                    lastPlanComparison = postSavePlan.comparisonSummary,
                    scan = ActiveScanState(
                        roomName = "Stanza ${(it.activeProject?.rooms?.size ?: 0) + 2}",
                        mode = s.mode,
                        snap90Enabled = s.snap90Enabled,
                        guideMode = s.guideMode,
                        ceilingHeightMeters = s.ceilingHeightMeters,
                        floorPlanOverlay = remainingOverlay,
                        planGuide = postSavePlan.remainingPlanGuide
                    ),
                    statusBanner = "\"${newRoom.name}\" salvata e renderizzata in 3D!"
                )
            }
        }
        return true
    }

    // --- Export & Share ---

    fun setExportSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showExportSheet = visible) }
    }

    fun exportAndShare(format: ExportFormat, onlySelectedRoom: Boolean) {
        val state = _uiState.value
        val project = state.activeProject ?: return
        val roomId = if (onlySelectedRoom) state.selectedRoom?.id else null
        viewModelScope.launch {
            val content = withContext(Dispatchers.Default) {
                when (format) {
                    ExportFormat.OBJ -> RoomMeshBuilder.exportToObj(project, roomId)
                    ExportFormat.SVG -> RoomMeshBuilder.exportToSvg(project, roomId, state.unitSystem)
                    ExportFormat.REPORT -> RoomMeshBuilder.exportTechnicalReport(
                        if (roomId != null) project.copy(rooms = project.rooms.filter { it.id == roomId }) else project,
                        state.unitSystem
                    )
                    ExportFormat.JSON -> repository.exportProjectJson(project)
                }
            }
            val result = withContext(Dispatchers.IO) {
                ExportManager.writeExportFile(getApplication(), project.name, format, content)
            }
            _uiState.update {
                it.copy(
                    lastExportResult = result,
                    statusBanner = "Esportato ${result.file.name} (${result.sizeBytes / 1024 + 1} KB)"
                )
            }
            runCatching { ExportManager.shareExportFile(getApplication(), result) }
        }
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }
}
