package com.linkvibes.groma.data

import android.content.Context
import android.util.AtomicFile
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface ProjectLoadOutcome {
    data class Loaded(val projects: List<HouseProject>) : ProjectLoadOutcome
    data class SeededDemo(val projects: List<HouseProject>, val persistErrorIt: String?) : ProjectLoadOutcome
    data class Corrupted(
        val backupFile: File?,
        val backupSucceeded: Boolean,
        val warningMessageIt: String
    ) : ProjectLoadOutcome
}

/**
 * Crash-safe, Mutex-serialized project file store:
 * - Atomic writes (Android AtomicFile in production, atomic replace in JVM tests).
 * - Seeds demo ONLY when the storage file does not exist.
 * - On read/parse failure of an existing file: creates a non-destructive `.bak` copy
 *   (`groma_projects_v1.bak`, or timestamped `groma_projects_v1-yyyyMMdd-HHmmss.bak` if already
 *   present), NEVER overwrites the original file, and NEVER cleans `floorplans/`.
 * - If creating the `.bak` copy fails, locks all writes (`persist` refuses to overwrite) because
 *   the original file is the sole remaining copy.
 * - Never runs floor plan orphan cleanup while any `groma_projects_v1*.bak` file exists.
 */
internal class ProjectFileStore(
    private val storageFile: File,
    private val floorPlansDir: File,
    private val json: Json,
    private val readBytesOrNull: (File) -> ByteArray?,
    private val writeBytesAtomic: (File, ByteArray) -> Unit,
    private val writeBackupFile: (File, ByteArray) -> Unit = { file, bytes ->
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    },
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {
    private val writeMutex = Mutex()

    @Volatile
    var writesLockedBecauseBackupFailed: Boolean = false
        private set

    val primaryBackupFile: File = File(storageFile.parentFile, PRIMARY_BACKUP_NAME)

    fun hasAnyBackupFile(): Boolean {
        val parent = storageFile.parentFile ?: return false
        val files = parent.listFiles() ?: return false
        return files.any { f ->
            f.isFile && (f.name == PRIMARY_BACKUP_NAME ||
                (f.name.startsWith(TIMESTAMPED_BACKUP_PREFIX) && f.name.endsWith(BACKUP_SUFFIX)))
        }
    }

    private fun allocateNextBackupFile(): File {
        if (!primaryBackupFile.exists()) return primaryBackupFile
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(clockMillis()))
        var candidate = File(storageFile.parentFile, "$TIMESTAMPED_BACKUP_PREFIX$stamp$BACKUP_SUFFIX")
        var seq = 1
        while (candidate.exists()) {
            candidate = File(storageFile.parentFile, "$TIMESTAMPED_BACKUP_PREFIX$stamp-$seq$BACKUP_SUFFIX")
            seq++
        }
        return candidate
    }

    private fun tryWriteBackupLocked(rawBytes: ByteArray?): File? {
        if (rawBytes == null) return null
        val target = allocateNextBackupFile()
        return try {
            writeBackupFile(target, rawBytes)
            if (target.exists()) target else null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun loadOrSeed(demoFactory: () -> HouseProject): ProjectLoadOutcome = writeMutex.withLock {
        val rawBytes = try {
            readBytesOrNull(storageFile)
        } catch (_: Exception) {
            val fallbackBytes = runCatching { if (storageFile.exists()) storageFile.readBytes() else null }.getOrNull()
            val backup = tryWriteBackupLocked(fallbackBytes)
            if (backup == null) {
                writesLockedBecauseBackupFailed = true
                return@withLock ProjectLoadOutcome.Corrupted(
                    backupFile = null,
                    backupSucceeded = false,
                    warningMessageIt = "Archivio progetti illeggibile e impossibile creare la copia .bak: salvataggi bloccati perché il file originale è l'unica copia."
                )
            }
            return@withLock ProjectLoadOutcome.Corrupted(
                backupFile = backup,
                backupSucceeded = true,
                warningMessageIt = "Archivio progetti illeggibile: salvata copia in ${backup.name}. Le piante locali non sono state eliminate."
            )
        }

        if (rawBytes == null) {
            val seeded = listOf(demoFactory())
            val saveErr = writeProjectsLocked(seeded)
            if (saveErr == null && !hasAnyBackupFile()) {
                val referenced = seeded
                    .flatMap { p -> p.rooms.mapNotNull { it.backgroundPlan?.imageFileName } }
                    .toSet()
                FloorPlanStorage.deleteOrphanFilesInDir(floorPlansDir, referenced)
            }
            return@withLock ProjectLoadOutcome.SeededDemo(seeded, saveErr)
        }

        return@withLock try {
            val decoded = json.decodeFromString<List<HouseProject>>(rawBytes.toString(Charsets.UTF_8))
            // Never clean floorplans/ while any .bak backup exists (images may still be referenced in .bak)
            if (!hasAnyBackupFile()) {
                val referenced = decoded
                    .flatMap { p -> p.rooms.mapNotNull { it.backgroundPlan?.imageFileName } }
                    .toSet()
                FloorPlanStorage.deleteOrphanFilesInDir(floorPlansDir, referenced)
            }
            ProjectLoadOutcome.Loaded(decoded)
        } catch (_: Exception) {
            val backup = tryWriteBackupLocked(rawBytes)
            if (backup == null) {
                writesLockedBecauseBackupFailed = true
                return@withLock ProjectLoadOutcome.Corrupted(
                    backupFile = null,
                    backupSucceeded = false,
                    warningMessageIt = "Archivio progetti danneggiato e impossibile creare la copia .bak: salvataggi bloccati perché il file originale è l'unica copia."
                )
            }
            ProjectLoadOutcome.Corrupted(
                backupFile = backup,
                backupSucceeded = true,
                warningMessageIt = "Archivio progetti danneggiato: salvata copia in ${backup.name}. Le piante locali non sono state eliminate."
            )
        }
    }

    suspend fun persist(projects: List<HouseProject>): String? = writeMutex.withLock {
        writeProjectsLocked(projects)
    }

    private fun writeProjectsLocked(projects: List<HouseProject>): String? {
        if (writesLockedBecauseBackupFailed) {
            return "Salvataggio bloccato: la copia .bak non è riuscita e il file originale è l'unica copia dei rilievi."
        }
        return try {
            val bytes = json.encodeToString(projects).toByteArray(Charsets.UTF_8)
            writeBytesAtomic(storageFile, bytes)
            null
        } catch (_: Exception) {
            "Errore nel salvataggio locale dei progetti: controlla lo spazio disponibile sul dispositivo."
        }
    }

    companion object {
        const val PRIMARY_BACKUP_NAME = "groma_projects_v1.bak"
        const val TIMESTAMPED_BACKUP_PREFIX = "groma_projects_v1-"
        const val BACKUP_SUFFIX = ".bak"
    }
}

class ProjectRepository(context: Context) {

    private val appContext = context.applicationContext
    private val storageFile = File(appContext.filesDir, "groma_projects_v1.json")
    private val floorPlansDir = File(appContext.filesDir, "floorplans")
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val fileStore = ProjectFileStore(
        storageFile = storageFile,
        floorPlansDir = floorPlansDir,
        json = json,
        readBytesOrNull = { file ->
            val atomic = AtomicFile(file)
            try {
                atomic.readFully()
            } catch (_: FileNotFoundException) {
                null
            }
        },
        writeBytesAtomic = { file, bytes ->
            file.parentFile?.mkdirs()
            val atomic = AtomicFile(file)
            var fos: FileOutputStream? = null
            try {
                fos = atomic.startWrite()
                fos.write(bytes)
                fos.flush()
                atomic.finishWrite(fos)
            } catch (e: Exception) {
                if (fos != null) atomic.failWrite(fos)
                throw e
            }
        }
    )

    @Volatile
    private var archiveCorruptedOnLoad: Boolean = false

    private val _projects = MutableStateFlow<List<HouseProject>>(emptyList())
    val projects: StateFlow<List<HouseProject>> = _projects.asStateFlow()

    private val _storageErrors = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 4)
    val storageErrors: SharedFlow<String> = _storageErrors.asSharedFlow()

    suspend fun loadOrSeed() = withContext(Dispatchers.IO) {
        when (val outcome = fileStore.loadOrSeed { createDemoApartment() }) {
            is ProjectLoadOutcome.Loaded -> {
                archiveCorruptedOnLoad = false
                _projects.value = outcome.projects
            }
            is ProjectLoadOutcome.SeededDemo -> {
                archiveCorruptedOnLoad = false
                _projects.value = outcome.projects
                outcome.persistErrorIt?.let { _storageErrors.tryEmit(it) }
            }
            is ProjectLoadOutcome.Corrupted -> {
                archiveCorruptedOnLoad = true
                // Keep in-memory list empty without overwriting the damaged file or touching floorplans/
                _projects.value = emptyList()
                _storageErrors.tryEmit(outcome.warningMessageIt)
            }
        }
    }

    suspend fun cleanupOrphanFloorPlanFiles(extraKeepFileNames: Set<String> = emptySet()) =
        withContext(Dispatchers.IO) {
            if (archiveCorruptedOnLoad || fileStore.hasAnyBackupFile() || fileStore.writesLockedBecauseBackupFailed) {
                return@withContext
            }
            val referenced = _projects.value
                .flatMap { proj -> proj.rooms.mapNotNull { it.backgroundPlan?.imageFileName } }
                .toSet() + extraKeepFileNames
            FloorPlanStorage.deleteOrphanFloorPlanFiles(appContext, referenced)
        }

    suspend fun upsertProject(project: HouseProject): Boolean {
        val updated = _projects.value.toMutableList()
        val idx = updated.indexOfFirst { it.id == project.id }
        val stamped = project.copy(updatedAtMillis = System.currentTimeMillis())
        if (idx >= 0) {
            updated[idx] = stamped
        } else {
            updated.add(0, stamped)
        }
        _projects.value = updated
        return persist(updated)
    }

    suspend fun deleteProject(projectId: String): Boolean {
        val removed = _projects.value.firstOrNull { it.id == projectId }
        removed?.rooms?.forEach { room ->
            FloorPlanStorage.deleteFloorPlanFile(appContext, room.backgroundPlan?.imageFileName)
        }
        val updated = _projects.value.filterNot { it.id == projectId }
        val safe = if (updated.isEmpty()) listOf(createDemoApartment()) else updated
        _projects.value = safe
        return persist(safe)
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

    private suspend fun persist(list: List<HouseProject>): Boolean = withContext(Dispatchers.IO) {
        val err = fileStore.persist(list)
        if (err != null) {
            _storageErrors.tryEmit(err)
            false
        } else {
            true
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
