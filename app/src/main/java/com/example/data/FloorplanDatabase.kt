package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.domain.FloorplanProject
import com.example.domain.Room as FloorplanRoom
import com.example.domain.SyncLogEntry
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "floorplan_projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val floorLevel: String,
    val roomsJson: String,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * Normalized Room entity storing user-assigned room labels (e.g., "Kitchen", "Bedroom")
 * linked to their scanned room ID and parent project ID.
 */
@Entity(
    tableName = "room_labels",
    indices = [
        Index(value = ["projectId"]),
        Index(value = ["updatedAt"])
    ]
)
data class RoomLabelEntity(
    @PrimaryKey val roomId: String,
    val projectId: String,
    val label: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "sync_logs")
data class SyncLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: String,
    val projectName: String,
    val targetUrl: String,
    val statusCode: Int,
    val success: Boolean,
    val message: String,
    val latencyMs: Long,
    val timestamp: Long
)

@Dao
interface FloorplanDao {
    @Query("SELECT * FROM floorplan_projects ORDER BY updatedAt DESC")
    fun observeAllProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM floorplan_projects WHERE id = :id LIMIT 1")
    suspend fun getProjectById(id: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(entity: ProjectEntity)

    @Query("DELETE FROM floorplan_projects WHERE id = :id")
    suspend fun deleteProjectById(id: String)

    // ---- Room Label Persistence ----

    @Query("SELECT * FROM room_labels ORDER BY updatedAt DESC")
    fun observeAllRoomLabels(): Flow<List<RoomLabelEntity>>

    @Query("SELECT * FROM room_labels WHERE projectId = :projectId ORDER BY updatedAt DESC")
    fun observeRoomLabelsForProject(projectId: String): Flow<List<RoomLabelEntity>>

    @Query("SELECT label FROM room_labels GROUP BY label ORDER BY MAX(updatedAt) DESC LIMIT 12")
    fun observeRecentLabels(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRoomLabel(entity: RoomLabelEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRoomLabels(entities: List<RoomLabelEntity>)

    @Query("DELETE FROM room_labels WHERE roomId = :roomId")
    suspend fun deleteRoomLabel(roomId: String)

    @Query("DELETE FROM room_labels WHERE projectId = :projectId")
    suspend fun deleteRoomLabelsForProject(projectId: String)

    @Query("DELETE FROM room_labels WHERE projectId = :projectId AND roomId NOT IN (:activeRoomIds)")
    suspend fun deleteOrphanedRoomLabels(projectId: String, activeRoomIds: List<String>)

    // ---- Desktop REST Sync Logs ----

    @Query("SELECT * FROM sync_logs ORDER BY timestamp DESC LIMIT 30")
    fun observeSyncLogs(): Flow<List<SyncLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSyncLog(entry: SyncLogEntity)

    @Query("DELETE FROM sync_logs")
    suspend fun clearSyncLogs()
}

@Database(
    entities = [ProjectEntity::class, RoomLabelEntity::class, SyncLogEntity::class],
    version = 2,
    exportSchema = false
)
abstract class FloorplanDatabase : RoomDatabase() {
    abstract fun floorplanDao(): FloorplanDao

    companion object {
        @Volatile
        private var INSTANCE: FloorplanDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `room_labels` (
                        `roomId` TEXT NOT NULL,
                        `projectId` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`roomId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_room_labels_projectId` ON `room_labels` (`projectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_room_labels_updatedAt` ON `room_labels` (`updatedAt`)")
            }
        }

        fun getInstance(context: Context): FloorplanDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FloorplanDatabase::class.java,
                    "draftar_floorplans.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

object RoomLabelValidator {
    const val MAX_LABEL_LENGTH = 48

    fun normalizeLabel(raw: String, fallback: String): String {
        val collapsed = raw.trim().replace(Regex("\\s+"), " ")
        return if (collapsed.isEmpty()) {
            fallback.trim().take(MAX_LABEL_LENGTH)
        } else {
            collapsed.take(MAX_LABEL_LENGTH)
        }
    }
}

object FloorplanJsonMapper {
    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val roomListType = Types.newParameterizedType(List::class.java, FloorplanRoom::class.java)
    private val roomListAdapter = moshi.adapter<List<FloorplanRoom>>(roomListType)

    fun toEntity(project: FloorplanProject): ProjectEntity = ProjectEntity(
        id = project.id,
        name = project.name,
        description = project.description,
        floorLevel = project.floorLevel,
        roomsJson = roomListAdapter.toJson(project.rooms),
        createdAt = project.createdAt,
        updatedAt = project.updatedAt
    )

    fun fromEntity(entity: ProjectEntity): FloorplanProject {
        val rooms = runCatching { roomListAdapter.fromJson(entity.roomsJson) }.getOrNull().orEmpty()
        return FloorplanProject(
            id = entity.id,
            name = entity.name,
            description = entity.description,
            floorLevel = entity.floorLevel,
            rooms = rooms,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt
        )
    }

    /**
     * Merges persisted [RoomLabelEntity] records from Room onto a deserialized [FloorplanProject]
     * so the `room_labels` table serves as the authoritative store for room names.
     */
    fun applyStoredRoomLabels(
        project: FloorplanProject,
        labels: List<RoomLabelEntity>
    ): FloorplanProject {
        if (labels.isEmpty() || project.rooms.isEmpty()) return project
        val labelsByRoomId = labels
            .asSequence()
            .filter { it.projectId == project.id && it.label.isNotBlank() }
            .associateBy({ it.roomId }, { it.label.trim() })
        if (labelsByRoomId.isEmpty()) return project

        var changed = false
        val mergedRooms = project.rooms.map { room ->
            val stored = labelsByRoomId[room.id]
            if (stored != null && stored != room.name) {
                changed = true
                room.copy(name = stored)
            } else {
                room
            }
        }
        return if (changed) project.copy(rooms = mergedRooms) else project
    }

    fun toSyncLogEntry(entity: SyncLogEntity): SyncLogEntry = SyncLogEntry(
        id = entity.id,
        projectId = entity.projectId,
        projectName = entity.projectName,
        targetUrl = entity.targetUrl,
        statusCode = entity.statusCode,
        success = entity.success,
        message = entity.message,
        latencyMs = entity.latencyMs,
        timestamp = entity.timestamp
    )

    fun toSyncLogEntity(entry: SyncLogEntry): SyncLogEntity = SyncLogEntity(
        id = entry.id,
        projectId = entry.projectId,
        projectName = entry.projectName,
        targetUrl = entry.targetUrl,
        statusCode = entry.statusCode,
        success = entry.success,
        message = entry.message,
        latencyMs = entry.latencyMs,
        timestamp = entry.timestamp
    )
}
