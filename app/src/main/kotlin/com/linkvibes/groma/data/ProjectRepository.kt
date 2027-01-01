package com.linkvibes.groma.data

import android.content.Context
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.FurnitureItem
import com.linkvibes.groma.domain.model.FurnitureType
import com.linkvibes.groma.domain.model.HouseProject
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.RoomCategory
import com.linkvibes.groma.domain.model.RoomModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class ProjectRepository(context: Context) {

    private val appContext = context.applicationContext
    private val storageFile = File(appContext.filesDir, "groma_projects_v1.json")
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _projects = MutableStateFlow<List<HouseProject>>(emptyList())
    val projects: StateFlow<List<HouseProject>> = _projects.asStateFlow()

    suspend fun loadOrSeed() = withContext(Dispatchers.IO) {
        val loaded = runCatching {
            if (storageFile.exists()) {
                json.decodeFromString<List<HouseProject>>(storageFile.readText())
            } else {
                null
            }
        }.getOrNull()

        val initial = if (loaded.isNullOrEmpty()) {
            listOf(createDemoApartment())
        } else {
            loaded
        }
        _projects.value = initial
        persist(initial)
        // Remove any orphan floorplan JPEGs not referenced by any loaded room (e.g. after a crash)
        cleanupOrphanFloorPlanFiles(extraKeepFileNames = emptySet())
    }

    suspend fun cleanupOrphanFloorPlanFiles(extraKeepFileNames: Set<String> = emptySet()) =
        withContext(Dispatchers.IO) {
            val referenced = _projects.value
                .flatMap { proj -> proj.rooms.mapNotNull { it.backgroundPlan?.imageFileName } }
                .toSet() + extraKeepFileNames
            FloorPlanStorage.deleteOrphanFloorPlanFiles(appContext, referenced)
        }

    suspend fun upsertProject(project: HouseProject) {
        val updated = _projects.value.toMutableList()
        val idx = updated.indexOfFirst { it.id == project.id }
        val stamped = project.copy(updatedAtMillis = System.currentTimeMillis())
        if (idx >= 0) {
            updated[idx] = stamped
        } else {
            updated.add(0, stamped)
        }
        _projects.value = updated
        persist(updated)
    }

    suspend fun deleteProject(projectId: String) {
        val removed = _projects.value.firstOrNull { it.id == projectId }
        removed?.rooms?.forEach { room ->
            FloorPlanStorage.deleteFloorPlanFile(appContext, room.backgroundPlan?.imageFileName)
        }
        val updated = _projects.value.filterNot { it.id == projectId }
        val safe = if (updated.isEmpty()) listOf(createDemoApartment()) else updated
        _projects.value = safe
        persist(safe)
    }

    suspend fun addRoomToProject(projectId: String, room: RoomModel): HouseProject? {
        val project = _projects.value.firstOrNull { it.id == projectId } ?: return null
        val placedRoom = if (room.offsetX == 0f && room.offsetY == 0f && project.rooms.isNotEmpty()) {
            val bounds = RoomGeometryEngine.computeHouseBounds(project.rooms)
            val roomBounds = RoomGeometryEngine.computeBounds(room.corners)
            room.copy(
                offsetX = RoomGeometryEngine.roundToCm(Point2D(bounds.maxX - roomBounds.minX, 0f)).x,
                offsetY = RoomGeometryEngine.roundToCm(Point2D(0f, bounds.minY - roomBounds.minY)).y
            )
        } else {
            room
        }
        val updatedProject = project.copy(
            rooms = project.rooms + placedRoom,
            updatedAtMillis = System.currentTimeMillis()
        )
        upsertProject(updatedProject)
        return updatedProject
    }

    suspend fun updateRoomInProject(projectId: String, updatedRoom: RoomModel) {
        val project = _projects.value.firstOrNull { it.id == projectId } ?: return
        val updatedProject = project.copy(
            rooms = project.rooms.map { if (it.id == updatedRoom.id) updatedRoom else it },
            updatedAtMillis = System.currentTimeMillis()
        )
        upsertProject(updatedProject)
    }

    suspend fun deleteRoomFromProject(projectId: String, roomId: String) {
        val project = _projects.value.firstOrNull { it.id == projectId } ?: return
        val target = project.rooms.firstOrNull { it.id == roomId }
        FloorPlanStorage.deleteFloorPlanFile(appContext, target?.backgroundPlan?.imageFileName)
        val updatedProject = project.copy(
            rooms = project.rooms.filterNot { it.id == roomId },
            updatedAtMillis = System.currentTimeMillis()
        )
        upsertProject(updatedProject)
    }

    /**
     * Serializes [project] for JSON export, stripping any local background floor plan file
     * references so private local image files are never embedded or referenced in exported JSON.
     */
    fun exportProjectJson(project: HouseProject): String =
        serializeProjectForExport(project, json)

    private suspend fun persist(list: List<HouseProject>) = withContext(Dispatchers.IO) {
        runCatching {
            storageFile.writeText(json.encodeToString(list))
        }
    }

    companion object {
        fun serializeProjectForExport(
            project: HouseProject,
            formatter: Json = Json {
                prettyPrint = true
                ignoreUnknownKeys = true
                encodeDefaults = true
            }
        ): String {
            val sanitized = project.copy(
                rooms = project.rooms.map { it.copy(backgroundPlan = null) }
            )
            return formatter.encodeToString(sanitized)
        }
        /**
         * Realistic, architecturally aligned 5-room Italian apartment (73.8 m², 9.0m x 8.2m footprint)
         * so 2D CAD Blueprint, 3D Dollhouse, and OBJ/SVG exports shine immediately on first launch.
         */
        fun createDemoApartment(): HouseProject {
            val living = RoomModel(
                id = "room-living",
                name = "Soggiorno Living",
                category = RoomCategory.LIVING,
                corners = listOf(
                    Point2D(0f, 0f),
                    Point2D(5.60f, 0f),
                    Point2D(5.60f, 4.40f),
                    Point2D(0f, 4.40f)
                ),
                ceilingHeightMeters = 2.80f,
                offsetX = 0f,
                offsetY = 0f,
                openings = listOf(
                    Opening(wallIndex = 0, type = OpeningType.WINDOW, offsetFromStartMeters = 1.00f, widthMeters = 1.80f, heightMeters = 1.50f, sillHeightMeters = 0.85f),
                    Opening(wallIndex = 0, type = OpeningType.WINDOW, offsetFromStartMeters = 3.50f, widthMeters = 1.30f, heightMeters = 1.50f, sillHeightMeters = 0.85f),
                    Opening(wallIndex = 1, type = OpeningType.ARCHWAY, offsetFromStartMeters = 1.40f, widthMeters = 1.60f, heightMeters = 2.30f, sillHeightMeters = 0f),
                    Opening(wallIndex = 2, type = OpeningType.DOOR, offsetFromStartMeters = 0.65f, widthMeters = 0.90f, heightMeters = 2.10f, sillHeightMeters = 0f),
                    Opening(wallIndex = 3, type = OpeningType.DOOR, offsetFromStartMeters = 1.80f, widthMeters = 0.95f, heightMeters = 2.15f, sillHeightMeters = 0f)
                ),
                furniture = listOf(
                    FurnitureItem(type = FurnitureType.SOFA, label = "Divano", centerX = 1.60f, centerY = 1.30f, widthMeters = 2.20f, depthMeters = 0.95f),
                    FurnitureItem(type = FurnitureType.TABLE, label = "Tavolo", centerX = 4.10f, centerY = 2.60f, widthMeters = 1.60f, depthMeters = 0.95f)
                ),
                scannedWithArCore = false,
                depthSamplesCount = 0
            )

            val kitchen = RoomModel(
                id = "room-kitchen",
                name = "Cucina Abitabile",
                category = RoomCategory.KITCHEN,
                corners = listOf(
                    Point2D(0f, 0f),
                    Point2D(3.40f, 0f),
                    Point2D(3.40f, 4.40f),
                    Point2D(0f, 4.40f)
                ),
                ceilingHeightMeters = 2.80f,
                offsetX = 5.60f,
                offsetY = 0f,
                openings = listOf(
                    Opening(wallIndex = 0, type = OpeningType.WINDOW, offsetFromStartMeters = 0.95f, widthMeters = 1.40f, heightMeters = 1.35f, sillHeightMeters = 0.95f),
                    Opening(wallIndex = 3, type = OpeningType.ARCHWAY, offsetFromStartMeters = 1.40f, widthMeters = 1.60f, heightMeters = 2.30f, sillHeightMeters = 0f)
                ),
                furniture = listOf(
                    FurnitureItem(type = FurnitureType.KITCHEN_COUNTER, label = "Piano Cucina", centerX = 2.85f, centerY = 2.20f, widthMeters = 0.65f, depthMeters = 2.80f, heightMeters = 0.90f),
                    FurnitureItem(type = FurnitureType.TABLE, label = "Isola", centerX = 1.35f, centerY = 2.30f, widthMeters = 1.10f, depthMeters = 0.80f, heightMeters = 0.85f)
                ),
                scannedWithArCore = false,
                depthSamplesCount = 0
            )

            val bedroom = RoomModel(
                id = "room-bedroom",
                name = "Camera Matrimoniale",
                category = RoomCategory.BEDROOM,
                corners = listOf(
                    Point2D(0f, 0f),
                    Point2D(4.20f, 0f),
                    Point2D(4.20f, 3.80f),
                    Point2D(0f, 3.80f)
                ),
                ceilingHeightMeters = 2.80f,
                offsetX = 0f,
                offsetY = 4.40f,
                openings = listOf(
                    Opening(wallIndex = 0, type = OpeningType.DOOR, offsetFromStartMeters = 2.85f, widthMeters = 0.85f, heightMeters = 2.10f, sillHeightMeters = 0f),
                    Opening(wallIndex = 2, type = OpeningType.WINDOW, offsetFromStartMeters = 1.25f, widthMeters = 1.50f, heightMeters = 1.45f, sillHeightMeters = 0.85f)
                ),
                furniture = listOf(
                    FurnitureItem(type = FurnitureType.BED, label = "Letto", centerX = 1.45f, centerY = 1.95f, widthMeters = 1.75f, depthMeters = 2.05f),
                    FurnitureItem(type = FurnitureType.WARDROBE, label = "Armadio", centerX = 3.70f, centerY = 2.10f, widthMeters = 0.60f, depthMeters = 2.10f, heightMeters = 2.25f)
                ),
                scannedWithArCore = false,
                depthSamplesCount = 0
            )

            val bathroom = RoomModel(
                id = "room-bathroom",
                name = "Bagno Padronale",
                category = RoomCategory.BATHROOM,
                corners = listOf(
                    Point2D(0f, 0f),
                    Point2D(2.40f, 0f),
                    Point2D(2.40f, 3.80f),
                    Point2D(0f, 3.80f)
                ),
                ceilingHeightMeters = 2.70f,
                offsetX = 4.20f,
                offsetY = 4.40f,
                openings = listOf(
                    Opening(wallIndex = 0, type = OpeningType.DOOR, offsetFromStartMeters = 0.80f, widthMeters = 0.80f, heightMeters = 2.10f, sillHeightMeters = 0f),
                    Opening(wallIndex = 2, type = OpeningType.WINDOW, offsetFromStartMeters = 0.75f, widthMeters = 0.90f, heightMeters = 1.15f, sillHeightMeters = 1.15f)
                ),
                furniture = listOf(
                    FurnitureItem(type = FurnitureType.BATHTUB, label = "Vasca", centerX = 1.20f, centerY = 3.15f, widthMeters = 1.70f, depthMeters = 0.75f, heightMeters = 0.55f)
                ),
                scannedWithArCore = false,
                depthSamplesCount = 0
            )

            val office = RoomModel(
                id = "room-office",
                name = "Studio / Camera 2",
                category = RoomCategory.OFFICE,
                corners = listOf(
                    Point2D(0f, 0f),
                    Point2D(2.40f, 0f),
                    Point2D(2.40f, 3.80f),
                    Point2D(0f, 3.80f)
                ),
                ceilingHeightMeters = 2.80f,
                offsetX = 6.60f,
                offsetY = 4.40f,
                openings = listOf(
                    Opening(wallIndex = 0, type = OpeningType.DOOR, offsetFromStartMeters = 0.45f, widthMeters = 0.80f, heightMeters = 2.10f, sillHeightMeters = 0f),
                    Opening(wallIndex = 2, type = OpeningType.WINDOW, offsetFromStartMeters = 0.65f, widthMeters = 1.10f, heightMeters = 1.40f, sillHeightMeters = 0.90f)
                ),
                furniture = listOf(
                    FurnitureItem(type = FurnitureType.DESK, label = "Scrivania", centerX = 1.20f, centerY = 2.60f, widthMeters = 1.40f, depthMeters = 0.72f, heightMeters = 0.75f)
                ),
                scannedWithArCore = false,
                depthSamplesCount = 0
            )

            return HouseProject(
                id = "project-demo-roma",
                name = "Appartamento Via Roma 14",
                subtitle = "Planimetria di esempio • Piano 3",
                rooms = listOf(living, kitchen, bedroom, bathroom, office)
            )
        }
    }
}
