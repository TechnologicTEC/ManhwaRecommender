package com.manhwarec.db

import androidx.room.ConstructedBy
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.Transaction

/**
 * Public series data. Rebuilt wholesale by `fetch` (later: the nightly job) and read-only on the phone.
 * Genres, tags and AniList community recommendations live inside [CatalogSeriesEntity.recordJson].
 */
@Entity(tableName = "series", indices = [Index("country")])
data class CatalogSeriesEntity(
    @PrimaryKey val anilistId: Int,
    val displayTitle: String,
    val country: String?,
    val format: String?,
    val popularity: Int?,
    val recordJson: String,
    val updatedAt: Long,
)

@Entity(
    tableName = "series_title",
    primaryKeys = ["anilistId", "title", "source"],
    indices = [Index("normalised")],
)
data class CatalogTitleEntity(val anilistId: Int, val title: String, val normalised: String, val source: String)

@Entity(tableName = "series_xref")
data class SeriesXrefEntity(
    @PrimaryKey val anilistId: Int,
    val malId: Int?,
    val muSeriesId: Long?,
    val mangadexUuid: String?,
)

/** Every Korean MangaDex entry's cross-site links. Used to map and cross-check AniList/MAL/MangaUpdates IDs. */
@Entity(tableName = "md_link", indices = [Index("anilistId"), Index("muSeriesId")])
data class MdLinkEntity(
    @PrimaryKey val mangadexUuid: String,
    val anilistId: Int?,
    val malId: Int?,
    val muSeriesId: Long?,
    val title: String,
)

@Entity(tableName = "stats_latest")
data class StatsLatestEntity(
    @PrimaryKey val anilistId: Int,
    val alMeanScore: Int?,
    val alPopularity: Int?,
    val alFavourites: Int?,
    val alTrending: Int?,
    val muBayesian: Double?,
    val muVotes: Int?,
    val muRankWeek: Int?,
    val muRankMonth: Int?,
    val muRankYear: Int?,
    val muOldRankWeek: Int?,
    val muOldRankMonth: Int?,
    val muOldRankYear: Int?,
    val muListReading: Int?,
    val muLatestChapter: Int?,
    val mdFollows: Int?,
    val mdBayesian: Double?,
    val asOf: Long,
)

@Entity(tableName = "catalog_meta")
data class CatalogMetaEntity(@PrimaryKey val key: String, val value: String)

@Dao
abstract class CatalogDao {
    @Query("SELECT * FROM series") abstract suspend fun series(): List<CatalogSeriesEntity>
    @Query("SELECT * FROM series_title") abstract suspend fun titles(): List<CatalogTitleEntity>
    @Query("SELECT * FROM series_xref") abstract suspend fun xrefs(): List<SeriesXrefEntity>
    @Query("SELECT * FROM md_link") abstract suspend fun mdLinks(): List<MdLinkEntity>
    @Query("SELECT * FROM stats_latest") abstract suspend fun stats(): List<StatsLatestEntity>
    @Query("SELECT * FROM catalog_meta") abstract suspend fun meta(): List<CatalogMetaEntity>
    @Query("SELECT COUNT(*) FROM series") abstract suspend fun seriesCount(): Int

    @Query("DELETE FROM series") protected abstract suspend fun clearSeries()
    @Query("DELETE FROM series_title") protected abstract suspend fun clearTitles()
    @Query("DELETE FROM series_xref") protected abstract suspend fun clearXrefs()
    @Query("DELETE FROM md_link") protected abstract suspend fun clearMdLinks()
    @Query("DELETE FROM stats_latest") protected abstract suspend fun clearStats()
    @Query("DELETE FROM catalog_meta") protected abstract suspend fun clearMeta()

    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertSeries(rows: List<CatalogSeriesEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) protected abstract suspend fun insertTitles(rows: List<CatalogTitleEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertXrefs(rows: List<SeriesXrefEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertMdLinks(rows: List<MdLinkEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertStats(rows: List<StatsLatestEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertMeta(rows: List<CatalogMetaEntity>)

    /** Replaces the whole catalogue in one transaction, so a reader never sees half a refresh. */
    @Transaction
    open suspend fun replaceAll(
        series: List<CatalogSeriesEntity>,
        titles: List<CatalogTitleEntity>,
        xrefs: List<SeriesXrefEntity>,
        mdLinks: List<MdLinkEntity>,
        stats: List<StatsLatestEntity>,
        meta: List<CatalogMetaEntity>,
    ) {
        clearSeries(); clearTitles(); clearXrefs(); clearMdLinks(); clearStats(); clearMeta()
        insertSeries(series); insertTitles(titles); insertXrefs(xrefs); insertMdLinks(mdLinks)
        insertStats(stats); insertMeta(meta)
    }
}

@Database(
    entities = [
        CatalogSeriesEntity::class, CatalogTitleEntity::class, SeriesXrefEntity::class, MdLinkEntity::class,
        StatsLatestEntity::class, CatalogMetaEntity::class,
    ],
    version = 1,
)
@ConstructedBy(CatalogDatabaseConstructor::class)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalog(): CatalogDao
}

@Suppress("KotlinNoActualForExpect")
expect object CatalogDatabaseConstructor : RoomDatabaseConstructor<CatalogDatabase> {
    override fun initialize(): CatalogDatabase
}
