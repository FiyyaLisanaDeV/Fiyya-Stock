package dev.fiyya.stockengine.data.local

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

@Entity(tableName = "api_cache")
data class ApiCacheEntity(
    @PrimaryKey val cacheKey: String,
    val payloadJson: String,
    val fetchedAtEpochMs: Long
)

@Dao
interface ApiCacheDao {
    @Query("SELECT * FROM api_cache WHERE cacheKey = :key LIMIT 1")
    suspend fun get(key: String): ApiCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: ApiCacheEntity)

    @Query("DELETE FROM api_cache")
    suspend fun clearAll()
}

@Database(entities = [ApiCacheEntity::class], version = 1, exportSchema = false)
abstract class ApiCacheDatabase : RoomDatabase() {
    abstract fun apiCacheDao(): ApiCacheDao

    companion object {
        fun build(context: Context): ApiCacheDatabase =
            Room.databaseBuilder(context, ApiCacheDatabase::class.java, "stock_engine_cache.db")
                .fallbackToDestructiveMigration()
                .build()
    }
}
