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
import com.example.domain.SavingsGrid
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

/**
 * Read-only local Room cache of server-synced grids so the user can view their
 * grid offline while recording deposits remains disabled (Spec Section 3 & 4.3).
 */
@Entity(tableName = "cached_grids")
data class CachedGridEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val n: Long,
    val status: String,
    val startDate: String,
    val completedAtEpochMs: Long?,
    val struckJson: String,
    val lastStrikeDate: String?,
    val awaitingRestart: Boolean,
    val savedPngExported: Boolean,
    val updatedAtEpochMs: Long,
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
            // Keep empty map on corrupt local cache
        }
        return SavingsGrid(
            id = id,
            n = n,
            status = status,
            startDate = startDate,
            completedAt = completedAtEpochMs?.let { Timestamp(it / 1000L, ((it % 1000L) * 1_000_000L).toInt()) },
            struck = struckMap,
            lastStrikeDate = lastStrikeDate,
            awaitingRestart = awaitingRestart,
            savedPngExported = savedPngExported,
        )
    }

    companion object {
        fun fromDomain(userId: String, grid: SavingsGrid): CachedGridEntity {
            val json = JSONObject()
            grid.struck.forEach { (cell, date) -> json.put(cell, date) }
            val completedMs = grid.completedAt?.toDate()?.time
            val updatedMs = grid.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
            return CachedGridEntity(
                id = grid.id,
                userId = userId,
                n = grid.n,
                status = grid.status,
                startDate = grid.startDate,
                completedAtEpochMs = completedMs,
                struckJson = json.toString(),
                lastStrikeDate = grid.lastStrikeDate,
                awaitingRestart = grid.awaitingRestart,
                savedPngExported = grid.savedPngExported,
                updatedAtEpochMs = updatedMs,
            )
        }
    }
}

@Dao
interface CachedGridDao {
    @Query("SELECT * FROM cached_grids WHERE userId = :userId ORDER BY updatedAtEpochMs DESC")
    fun observeGrids(userId: String): Flow<List<CachedGridEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(grids: List<CachedGridEntity>)

    @Query("DELETE FROM cached_grids WHERE userId = :userId")
    suspend fun clearForUser(userId: String)
}

@Database(entities = [CachedGridEntity::class], version = 1, exportSchema = false)
abstract class AppCacheDatabase : RoomDatabase() {
    abstract fun cachedGridDao(): CachedGridDao

    companion object {
        @Volatile
        private var INSTANCE: AppCacheDatabase? = null

        fun getInstance(context: Context): AppCacheDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppCacheDatabase::class.java,
                    "fintracker_readonly_cache.db",
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { INSTANCE = it }
            }
        }
    }
}
