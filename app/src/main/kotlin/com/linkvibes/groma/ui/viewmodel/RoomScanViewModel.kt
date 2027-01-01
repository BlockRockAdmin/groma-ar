package com.linkvibes.groma.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.linkvibes.groma.ar.ArHardwareProbe
import com.linkvibes.groma.ar.DeviceArCapabilities
import com.linkvibes.groma.ar.HybridRaycaster
import com.linkvibes.groma.ar.RaycastHitResult
import com.linkvibes.groma.data.ExportFormat
import com.linkvibes.groma.data.ExportManager
import com.linkvibes.groma.data.ExportResult
import com.linkvibes.groma.data.ProjectRepository
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.geometry.RoomMeshBuilder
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab(val labelIt: String) {
    PROJECTS("Progetti"),
    SCANNER("Scanner AR"),
    FLOORPLAN("Planimetria"),
    VIEWER_3D("Modello 3D")
}

enum class ScannerBackgroundMode(val labelIt: String) {
    VIRTUAL_LIDAR("LiDAR 3D"),
    LIVE_CAMERA("Fotocamera")
}

data class ActiveScanState(
    val roomName: String = "Nuova Stanza",
    val category: RoomCategory = RoomCategory.LIVING,
    val ceilingHeightMeters: Float = 2.75f,
    val corners: List<Point2D> = emptyList(),
    val openings: List<Opening> = emptyList(),
    val isClosed: Boolean = false,
    val snap90Enabled: Boolean = true,
    val backgroundMode: ScannerBackgroundMode = ScannerBackgroundMode.VIRTUAL_LIDAR,
    val cameraYawDeg: Float = 28f,
    val cameraPitchDownDeg: Float = 32f,
    val observerX: Float = 0f,
    val observerY: Float = 0f,
    val currentHit: RaycastHitResult = HybridRaycaster.raycastFloorPlane(0f, 0f, 28f, 32f),
    val currentSnap: SnapResult = SnapResult(Point2D(1.17f, -2.19f)),
    val depthPointsCollected: Int = 2480,
    val isAutoScanning: Boolean = false,
    val autoScanProgress: Float = 0f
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
    val statusBanner: String? = null
) {
    val activeProject: HouseProject?
        get() = projects.firstOrNull { it.id == activeProjectId } ?: projects.firstOrNull()

    val selectedRoom: RoomModel?
        get() = activeProject?.rooms?.firstOrNull { it.id == selectedRoomId }
            ?: activeProject?.rooms?.firstOrNull()
}

class RoomScanViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ProjectRepository(application)
    private val _uiState = MutableStateFlow(RoomScanUiState())
    val uiState: StateFlow<RoomScanUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.loadOrSeed()
        }
        viewModelScope.launch(Dispatchers.Default) {
            val caps = ArHardwareProbe.inspect(getApplication())
            _uiState.update { it.copy(capabilities = caps) }
        }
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

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(selectedTab = tab, statusBanner = null) }
    }

    fun selectProject(projectId: String) {
        _uiState.update { state ->
            val proj = state.projects.firstOrNull { it.id == projectId }
            state.copy(
                activeProjectId = projectId,
                selectedRoomId = proj?.rooms?.firstOrNull()?.id
            )
        }
    }

    fun createNewProject(name: String, subtitle: String) {
        val clean = name.trim().ifBlank { "Nuova Casa" }
        val proj = HouseProject(
            name = clean,
            subtitle = subtitle.trim().ifBlank { "Rilievo AR personalizzato" },
            rooms = emptyList()
        )
        viewModelScope.launch {
            repository.upsertProject(proj)
            _uiState.update {
                it.copy(
                    activeProjectId = proj.id,
                    selectedRoomId = null,
                    selectedTab = AppTab.SCANNER,
                    statusBanner = "Progetto \"$clean\" creato — pronto per la scansione!"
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
            _uiState.update {
                it.copy(
                    activeProjectId = demo.id,
                    selectedRoomId = demo.rooms.firstOrNull()?.id,
                    statusBanner = "Appartamento demo caricato (5 stanze · 73.8 m²)"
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

    fun updateWallLength(roomId: String, wallIndex: Int, newLengthMeters: Float) {
        val project = _uiState.value.activeProject ?: return
        val room = project.rooms.firstOrNull { it.id == roomId } ?: return
        val updated = RoomGeometryEngine.updateWallLength(room, wallIndex, newLengthMeters)
        viewModelScope.launch {
            repository.updateRoomInProject(project.id, updated)
            _uiState.update {
                it.copy(statusBanner = "Parete ${wallIndex + 1} calibrata a ${RoomGeometryEngine.formatLength(newLengthMeters, it.unitSystem)}")
            }
        }
    }

    fun addOpeningToWall(roomId: String, wallIndex: Int, type: OpeningType) {
        val project = _uiState.value.activeProject ?: return
        val room = project.rooms.firstOrNull { it.id == roomId } ?: return
        val lengths = RoomGeometryEngine.wallLengths(room.corners, closed = true)
        val wallLen = lengths.getOrNull(wallIndex) ?: return
        val width = type.defaultWidthMeters.coerceAtMost((wallLen - 0.25f).coerceAtLeast(0.45f))
        val offset = ((wallLen - width) * 0.5f).coerceAtLeast(0.10f)
        val newOpening = Opening(
            wallIndex = wallIndex,
            type = type,
            offsetFromStartMeters = offset,
            widthMeters = width,
            heightMeters = type.defaultHeightMeters.coerceAtMost(room.ceilingHeightMeters - 0.15f),
            sillHeightMeters = type.defaultSillMeters
        )
        val updated = room.copy(openings = room.openings + newOpening)
        viewModelScope.launch {
            repository.updateRoomInProject(project.id, updated)
            _uiState.update { it.copy(statusBanner = "${type.displayNameIt} aggiunta alla parete ${wallIndex + 1}") }
        }
    }

    fun nudgeRoomOffset(roomId: String, deltaX: Float, deltaY: Float) {
        val project = _uiState.value.activeProject ?: return
        val room = project.rooms.firstOrNull { it.id == roomId } ?: return
        val updated = room.copy(
            offsetX = RoomGeometryEngine.roundToCm(Point2D(room.offsetX + deltaX, 0f)).x,
            offsetY = RoomGeometryEngine.roundToCm(Point2D(0f, room.offsetY + deltaY)).y
        )
        viewModelScope.launch { repository.updateRoomInProject(project.id, updated) }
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

    // --- Hybrid AR / Virtual LiDAR Scanner Controls ---

    fun updateScanAim(deltaYawDeg: Float, deltaPitchDeg: Float) {
        _uiState.update { state ->
            val s = state.scan
            val yaw = ((s.cameraYawDeg + deltaYawDeg) % 360f + 360f) % 360f
            val pitch = (s.cameraPitchDownDeg + deltaPitchDeg).coerceIn(12f, 70f)
            val hit = HybridRaycaster.raycastFloorPlane(s.observerX, s.observerY, yaw, pitch)
            val snap = RoomGeometryEngine.snapCorner(hit.floorPoint, s.corners, s.snap90Enabled)
            state.copy(
                scan = s.copy(
                    cameraYawDeg = yaw,
                    cameraPitchDownDeg = pitch,
                    currentHit = hit,
                    currentSnap = snap,
                    depthPointsCollected = (s.depthPointsCollected + 18).coerceAtMost(99_900)
                )
            )
        }
    }

    fun toggleSnap90() {
        _uiState.update { state ->
            val s = state.scan
            val nextSnapEnabled = !s.snap90Enabled
            val snap = RoomGeometryEngine.snapCorner(s.currentHit.floorPoint, s.corners, nextSnapEnabled)
            state.copy(scan = s.copy(snap90Enabled = nextSnapEnabled, currentSnap = snap))
        }
    }

    fun setScannerBackgroundMode(mode: ScannerBackgroundMode) {
        _uiState.update { it.copy(scan = it.scan.copy(backgroundMode = mode)) }
    }

    fun setScanCeilingHeight(heightMeters: Float) {
        _uiState.update {
            it.copy(scan = it.scan.copy(ceilingHeightMeters = heightMeters.coerceIn(2.10f, 4.50f)))
        }
    }

    fun setScanRoomMeta(name: String, category: RoomCategory) {
        _uiState.update {
            it.copy(scan = it.scan.copy(roomName = name, category = category))
        }
    }

    fun placeCornerAtReticle() {
        _uiState.update { state ->
            val s = state.scan
            if (s.isClosed) return@update state
            val snap = RoomGeometryEngine.snapCorner(s.currentHit.floorPoint, s.corners, s.snap90Enabled)
            if (snap.snappedToClose && s.corners.size >= 3) {
                return@update state.copy(
                    scan = s.copy(isClosed = true),
                    statusBanner = "Perimetro chiuso! Salva la stanza o aggiungi porte e finestre."
                )
            }
            val newCorners = s.corners + snap.point
            // Advance virtual camera slightly so consecutive taps naturally trace a room
            val nextYaw = (s.cameraYawDeg + 78f) % 360f
            val nextHit = HybridRaycaster.raycastFloorPlane(s.observerX, s.observerY, nextYaw, s.cameraPitchDownDeg)
            val nextSnap = RoomGeometryEngine.snapCorner(nextHit.floorPoint, newCorners, s.snap90Enabled)
            state.copy(
                scan = s.copy(
                    corners = newCorners,
                    cameraYawDeg = nextYaw,
                    currentHit = nextHit,
                    currentSnap = nextSnap,
                    depthPointsCollected = s.depthPointsCollected + 420
                )
            )
        }
    }

    fun addOpeningOnLastScannedWall(type: OpeningType) {
        _uiState.update { state ->
            val s = state.scan
            if (s.corners.size < 2) {
                return@update state.copy(statusBanner = "Posiziona almeno 2 angoli prima di aggiungere un infisso.")
            }
            val wallIdx = if (s.isClosed) s.corners.lastIndex else (s.corners.size - 2)
            val lengths = RoomGeometryEngine.wallLengths(s.corners, closed = s.isClosed)
            val wallLen = lengths.getOrNull(wallIdx) ?: 2.0f
            val width = type.defaultWidthMeters.coerceAtMost((wallLen - 0.20f).coerceAtLeast(0.45f))
            val opening = Opening(
                wallIndex = wallIdx,
                type = type,
                offsetFromStartMeters = ((wallLen - width) * 0.5f).coerceAtLeast(0.10f),
                widthMeters = width,
                heightMeters = type.defaultHeightMeters.coerceAtMost(s.ceilingHeightMeters - 0.15f),
                sillHeightMeters = type.defaultSillMeters
            )
            state.copy(
                scan = s.copy(openings = s.openings + opening),
                statusBanner = "${type.displayNameIt} rilevata sulla parete ${wallIdx + 1}"
            )
        }
    }

    fun undoLastCorner() {
        _uiState.update { state ->
            val s = state.scan
            when {
                s.isClosed -> state.copy(scan = s.copy(isClosed = false))
                s.corners.isNotEmpty() -> {
                    val trimmed = s.corners.dropLast(1)
                    val trimmedOpenings = s.openings.filter { it.wallIndex < (trimmed.size - 1).coerceAtLeast(0) }
                    state.copy(scan = s.copy(corners = trimmed, openings = trimmedOpenings))
                }
                else -> state
            }
        }
    }

    fun resetScan() {
        _uiState.update { state ->
            val nextIdx = (state.activeProject?.rooms?.size ?: 0) + 1
            state.copy(
                scan = ActiveScanState(
                    roomName = "Stanza $nextIdx",
                    backgroundMode = state.scan.backgroundMode,
                    snap90Enabled = state.scan.snap90Enabled
                )
            )
        }
    }

    /**
     * Simulates an Apple RoomPlan-style 360° LiDAR sweep that detects an L-shaped or rectangular room,
     * corners, door, and window in real time so users can test end-to-end scanning instantaneously.
     */
    fun runQuickAutoScan() {
        if (_uiState.value.scan.isAutoScanning) return
        viewModelScope.launch {
            val roomNum = (_uiState.value.activeProject?.rooms?.size ?: 0) + 1
            val templateCorners = listOf(
                Point2D(0f, 0f),
                Point2D(4.60f, 0f),
                Point2D(4.60f, 2.20f),
                Point2D(3.10f, 2.20f),
                Point2D(3.10f, 3.80f),
                Point2D(0f, 3.80f)
            )
            _uiState.update {
                it.copy(
                    scan = it.scan.copy(
                        roomName = "Stanza LiDAR $roomNum",
                        category = RoomCategory.entries[roomNum % RoomCategory.entries.size],
                        corners = emptyList(),
                        openings = emptyList(),
                        isClosed = false,
                        isAutoScanning = true,
                        autoScanProgress = 0.05f,
                        depthPointsCollected = 1200
                    ),
                    statusBanner = "Scansione LiDAR 360° in corso..."
                )
            }

            val accumulated = mutableListOf<Point2D>()
            for ((index, corner) in templateCorners.withIndex()) {
                delay(280)
                accumulated.add(corner)
                val progress = (index + 1).toFloat() / (templateCorners.size + 1)
                val yaw = (index * 60f + 25f) % 360f
                val hit = HybridRaycaster.raycastFloorPlane(0f, 0f, yaw, 30f)
                _uiState.update {
                    it.copy(
                        scan = it.scan.copy(
                            corners = accumulated.toList(),
                            cameraYawDeg = yaw,
                            currentHit = hit,
                            autoScanProgress = progress,
                            depthPointsCollected = it.scan.depthPointsCollected + 1850
                        )
                    )
                }
            }
            delay(300)
            val detectedOpenings = listOf(
                Opening(wallIndex = 0, type = OpeningType.WINDOW, offsetFromStartMeters = 1.40f, widthMeters = 1.60f, heightMeters = 1.45f, sillHeightMeters = 0.85f),
                Opening(wallIndex = 4, type = OpeningType.DOOR, offsetFromStartMeters = 1.05f, widthMeters = 0.85f, heightMeters = 2.10f, sillHeightMeters = 0f)
            )
            val detectedArea = RoomGeometryEngine.polygonArea(templateCorners)
            _uiState.update {
                it.copy(
                    scan = it.scan.copy(
                        openings = detectedOpenings,
                        isClosed = true,
                        isAutoScanning = false,
                        autoScanProgress = 1f,
                        depthPointsCollected = it.scan.depthPointsCollected + 2400
                    ),
                    statusBanner = "Scansione LiDAR completata: stanza ad L (${RoomGeometryEngine.formatArea(detectedArea, it.unitSystem)}), 1 finestra, 1 porta!"
                )
            }
        }
    }

    fun saveScannedRoom() {
        val state = _uiState.value
        val s = state.scan
        val projectId = state.activeProject?.id ?: return
        if (s.corners.size < 3) {
            _uiState.update { it.copy(statusBanner = "Servono almeno 3 angoli per salvare la stanza.") }
            return
        }
        // Normalize corners so minX = 0, minY = 0
        val bounds = RoomGeometryEngine.computeBounds(s.corners)
        val normalized = s.corners.map {
            RoomGeometryEngine.roundToCm(Point2D(it.x - bounds.minX, it.y - bounds.minY))
        }
        val newRoom = RoomModel(
            name = s.roomName.trim().ifBlank { "Stanza Scansionata" },
            category = s.category,
            corners = normalized,
            ceilingHeightMeters = s.ceilingHeightMeters,
            openings = s.openings,
            scannedWithArCore = state.capabilities.arCoreStatus.name == "READY",
            depthSamplesCount = s.depthPointsCollected
        )
        viewModelScope.launch {
            repository.addRoomToProject(projectId, newRoom)
            _uiState.update {
                it.copy(
                    selectedRoomId = newRoom.id,
                    selectedTab = AppTab.VIEWER_3D,
                    showWholeHouseIn3D = false,
                    scan = ActiveScanState(
                        roomName = "Stanza ${(it.activeProject?.rooms?.size ?: 0) + 2}",
                        backgroundMode = s.backgroundMode,
                        snap90Enabled = s.snap90Enabled
                    ),
                    statusBanner = "\"${newRoom.name}\" salvata e renderizzata in 3D!"
                )
            }
        }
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
