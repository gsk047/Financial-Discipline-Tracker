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
import com.example.domain.DisciplineEvent
import com.example.domain.MissTemplate
import com.example.domain.SavingsGrid
import com.example.domain.UserProfile
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

@Entity(tableName = "local_profile")
data class LocalProfileEntity(
    @PrimaryKey val id: String = UserProfile.LOCAL_PROFILE_ID,
    val name: String = "Saver",
    val lastStrikeDate: String? = null,
    val lastProcessedRequestId: String? = null,
    val missSubject: String = MissTemplate.DEFAULT_SUBJECT,
    val missBody: String = MissTemplate.DEFAULT_BODY,
    val missPush: String = MissTemplate.DEFAULT_PUSH,
) {
    fun toDomain(): UserProfile = UserProfile(
        id = id,
        name = name,
        lastStrikeDate = lastStrikeDate,
        lastProcessedRequestId = lastProcessedRequestId,
        missTemplate = MissTemplate(
            subject = missSubject,
            body = missBody,
            push = missPush,
        ),
    )

    companion object {
        fun fromDomain(profile: UserProfile): LocalProfileEntity = LocalProfileEntity(
            id = profile.id.ifBlank { UserProfile.LOCAL_PROFILE_ID },
            name = profile.name,
            lastStrikeDate = profile.lastStrikeDate,
            lastProcessedRequestId = profile.lastProcessedRequestId,
            missSubject = profile.missTemplate.subject,
            missBody = profile.missTemplate.body,
            missPush = profile.missTemplate.push,
        )
    }
}

@Entity(tableName = "local_grids")
data class LocalGridEntity(
    @PrimaryKey val id: String,
    val n: Long,
    val status: String,
    val startDate: String,
    val completedAtMillis: Long?,
    val struckJson: String,
    val lastStrikeDate: String?,
    val awaitingRestart: Boolean,
    val savedPngExported: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
) {
    fun toDomain(): SavingsGrid {
        val struckMap = mutableMapOf<String, String>()
        try {
            val obj = JSONObject(struckJson)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                struckMap[k] = obj.optString(k, "")
            }
        } catch (_: Exception) {
            // Leave empty map if malformed
        }
        return SavingsGrid(
            id = id,
            n = n,
            status = status,
            startDate = startDate,
            completedAtMillis = completedAtMillis,
            struck = struckMap,
            lastStrikeDate = lastStrikeDate,
            awaitingRestart = awaitingRestart,
            savedPngExported = savedPngExported,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = updatedAtMillis,
        )
    }

    companion object {
        fun fromDomain(grid: SavingsGrid): LocalGridEntity {
            val json = JSONObject()
            grid.struck.forEach { (cell, date) -> json.put(cell, date) }
            return LocalGridEntity(
                id = grid.id,
                n = grid.n,
                status = grid.status,
                startDate = grid.startDate,
                completedAtMillis = grid.completedAtMillis,
                struckJson = json.toString(),
                lastStrikeDate = grid.lastStrikeDate,
                awaitingRestart = grid.awaitingRestart,
                savedPngExported = grid.savedPngExported,
                createdAtMillis = grid.createdAtMillis,
                updatedAtMillis = grid.updatedAtMillis,
            )
        }
    }
}

@Entity(tableName = "local_events")
data class LocalEventEntity(
    @PrimaryKey val id: String,
    val type: String,
    val amount: Long,
    val detail: String?,
    val requestId: String?,
    val gridId: String?,
    val createdAtMillis: Long,
) {
    fun toDomain(): DisciplineEvent = DisciplineEvent(
        id = id,
        type = type,
        amount = amount,
        detail = detail,
        requestId = requestId,
        gridId = gridId,
        createdAtMillis = createdAtMillis,
    )

    companion object {
        fun fromDomain(event: DisciplineEvent): LocalEventEntity = LocalEventEntity(
            id = event.id,
            type = event.type,
            amount = event.amount,
            detail = event.detail,
            requestId = event.requestId,
            gridId = event.gridId,
            createdAtMillis = event.createdAtMillis,
        )
    }
}

@Dao
interface LocalProfileDao {
    @Query("SELECT * FROM local_profile WHERE id = :id LIMIT 1")
    fun observeProfile(id: String = UserProfile.LOCAL_PROFILE_ID): Flow<LocalProfileEntity?>

    @Query("SELECT * FROM local_profile WHERE id = :id LIMIT 1")
    suspend fun getProfile(id: String = UserProfile.LOCAL_PROFILE_ID): LocalProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: LocalProfileEntity)

    @Query("DELETE FROM local_profile")
    suspend fun clearAll()
}

@Dao
interface LocalGridDao {
    @Query("SELECT * FROM local_grids ORDER BY createdAtMillis DESC")
    fun observeGrids(): Flow<List<LocalGridEntity>>

    @Query("SELECT * FROM local_grids WHERE id = :id LIMIT 1")
    suspend fun getGridById(id: String): LocalGridEntity?

    @Query("SELECT * FROM local_grids WHERE status = 'ACTIVE' LIMIT 1")
    suspend fun getActiveGrid(): LocalGridEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(grid: LocalGridEntity)

    @Query("DELETE FROM local_grids")
    suspend fun clearAll()
}

@Dao
interface LocalEventDao {
    @Query("SELECT * FROM local_events ORDER BY createdAtMillis DESC LIMIT 60")
    fun observeRecentEvents(): Flow<List<LocalEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: LocalEventEntity)

    @Query("DELETE FROM local_events")
    suspend fun clearAll()
}

@Database(
    entities = [
        LocalProfileEntity::class,
        LocalGridEntity::class,
        LocalEventEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class LocalDisciplineDatabase : RoomDatabase() {
    abstract fun profileDao(): LocalProfileDao
    abstract fun gridDao(): LocalGridDao
    abstract fun eventDao(): LocalEventDao

    companion object {
        @Volatile
        private var INSTANCE: LocalDisciplineDatabase? = null

        fun getInstance(context: Context): LocalDisciplineDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalDisciplineDatabase::class.java,
                    "fintracker_local.db",
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { INSTANCE = it }
            }
        }
    }
}
