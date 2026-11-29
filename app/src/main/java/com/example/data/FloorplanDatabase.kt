package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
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

    @Query("SELECT * FROM sync_logs ORDER BY timestamp DESC LIMIT 30")
    fun observeSyncLogs(): Flow<List<SyncLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSyncLog(entry: SyncLogEntity)

    @Query("DELETE FROM sync_logs")
    suspend fun clearSyncLogs()
}

@Database(
    entities = [ProjectEntity::class, SyncLogEntity::class],
    version = 1,
    exportSchema = false
)
abstract class FloorplanDatabase : RoomDatabase() {
    abstract fun floorplanDao(): FloorplanDao

    companion object {
        @Volatile
        private var INSTANCE: FloorplanDatabase? = null

        fun getInstance(context: Context): FloorplanDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FloorplanDatabase::class.java,
                    "draftar_floorplans.db"
                ).build().also { INSTANCE = it }
            }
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
