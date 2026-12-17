package com.manhwarec.db

import androidx.room.ConstructedBy
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.Upsert

/** Raw API responses, so re-runs don't hit the APIs again. */
@Entity(tableName = "http_cache")
data class HttpCacheEntity(@PrimaryKey val key: String, val body: String, val fetchedAt: Long)

@Dao
interface HttpCacheDao {
    @Query("SELECT * FROM http_cache WHERE `key` = :key") suspend fun get(key: String): HttpCacheEntity?
    @Upsert suspend fun put(entry: HttpCacheEntity)
}

@Database(entities = [HttpCacheEntity::class], version = 1)
@ConstructedBy(CacheDatabaseConstructor::class)
abstract class CacheDatabase : RoomDatabase() {
    abstract fun cache(): HttpCacheDao
}

@Suppress("KotlinNoActualForExpect")
expect object CacheDatabaseConstructor : RoomDatabaseConstructor<CacheDatabase> {
    override fun initialize(): CacheDatabase
}
