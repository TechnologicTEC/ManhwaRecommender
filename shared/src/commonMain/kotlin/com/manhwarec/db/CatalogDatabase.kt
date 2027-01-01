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
 * Version of the catalogue file format. A phone or CLI only installs a downloaded catalogue with
 * the same version. The file is rebuilt wholesale, so an older local copy is simply dropped.
 * 1: Phase 1. 2: adds stats_delta and stats_trend.
 */
const val CATALOG_SCHEMA_VERSION = 2

/**
 * Public series data. Rebuilt wholesale by the nightly job (or `fetch`) and read-only on the phone.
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

/**
 * How a series' numbers moved, from our own daily history (empty until enough days exist).
 * Changes are scaled to exactly 7 / 30 days; percentages are null when the start value was 0.
 */
@Entity(tableName = "stats_delta")
data class StatsDeltaEntity(
    @PrimaryKey val anilistId: Int,
    /** AniList members gained over 7 days. */
    val pop7d: Double? = null,
    val pop7dPct: Double? = null,
    val pop30d: Double? = null,
    val pop30dPct: Double? = null,
    /** MangaDex follows gained. */
    val follows7d: Double? = null,
    val follows7dPct: Double? = null,
    val follows30d: Double? = null,
    val follows30dPct: Double? = null,
    /** Places climbed on MangaUpdates' monthly chart (positive = up), from MangaUpdates itself. */
    val muRankMonthChange: Int? = null,
    /** Days of history this series has in the last 90. */
    val historyDays: Int = 0,
) {
    /** A real 7- or 30-day change from our own history (not only MangaUpdates' chart movement). */
    val hasChange: Boolean get() = pop7d != null || pop30d != null || follows7d != null || follows30d != null
}

/** Last 90 daily values of one number, for the detail-screen chart. */
@Entity(tableName = "stats_trend", primaryKeys = ["anilistId", "metric"])
data class StatsTrendEntity(
    val anilistId: Int,
    /** "popularity" (AniList members), "follows" (MangaDex) or "mu_rank_month" (lower is better). */
    val metric: String,
    /** ISO date of the first value. */
    val startDate: String,
    /** JSON array, one value per day from [startDate] to the build day; null = no reading that day. */
    val pointsJson: String,
)

@Entity(tableName = "catalog_meta")
data class CatalogMetaEntity(@PrimaryKey val key: String, val value: String)

/** Just enough of a catalogue series for search lists, without decoding its full record. */
data class CatalogSeriesCountry(val anilistId: Int, val country: String)

data class CatalogSeriesHead(val anilistId: Int, val displayTitle: String, val popularity: Int?)

@Dao
abstract class CatalogDao {
    @Query("SELECT * FROM series") abstract suspend fun series(): List<CatalogSeriesEntity>
    @Query("SELECT * FROM series_title") abstract suspend fun titles(): List<CatalogTitleEntity>
    @Query("SELECT * FROM series_xref") abstract suspend fun xrefs(): List<SeriesXrefEntity>
    @Query("SELECT * FROM md_link") abstract suspend fun mdLinks(): List<MdLinkEntity>
    @Query("SELECT * FROM stats_latest") abstract suspend fun stats(): List<StatsLatestEntity>
    @Query("SELECT * FROM catalog_meta") abstract suspend fun meta(): List<CatalogMetaEntity>
    @Query("SELECT * FROM stats_delta") abstract suspend fun deltas(): List<StatsDeltaEntity>
    @Query("SELECT * FROM stats_trend WHERE anilistId = :anilistId") abstract suspend fun trends(anilistId: Int): List<StatsTrendEntity>
    @Query("SELECT COUNT(*) FROM stats_trend") abstract suspend fun trendCount(): Int
    @Query("SELECT COUNT(*) FROM series") abstract suspend fun seriesCount(): Int
    @Query("SELECT COUNT(*) FROM series WHERE country = :country") abstract suspend fun countOfCountry(country: String): Int
    @Query("SELECT anilistId FROM series WHERE country = :country") abstract suspend fun idsOfCountry(country: String): List<Int>
    /** Country of every comic in the catalogue: novels and one-shots are left out (see IdResolver's tie-break). */
    @Query("SELECT anilistId, country FROM series WHERE country IS NOT NULL AND (format IS NULL OR format NOT IN ('NOVEL', 'ONE_SHOT'))")
    abstract suspend fun comicCountries(): List<CatalogSeriesCountry>
    @Query("SELECT anilistId, displayTitle, popularity FROM series") abstract suspend fun heads(): List<CatalogSeriesHead>
    @Query("SELECT * FROM series WHERE anilistId IN (:ids)") abstract suspend fun seriesByIds(ids: List<Int>): List<CatalogSeriesEntity>
    @Query("SELECT * FROM series_xref WHERE anilistId IN (:ids)") abstract suspend fun xrefsByIds(ids: List<Int>): List<SeriesXrefEntity>
    @Query("SELECT * FROM series_xref WHERE muSeriesId IN (:muIds)") abstract suspend fun xrefsByMu(muIds: List<Long>): List<SeriesXrefEntity>
    @Query("SELECT * FROM md_link WHERE muSeriesId IN (:muIds)") abstract suspend fun mdLinksByMu(muIds: List<Long>): List<MdLinkEntity>
    @Query("SELECT * FROM stats_latest WHERE anilistId = :anilistId") abstract suspend fun statsFor(anilistId: Int): StatsLatestEntity?
    @Query("SELECT * FROM stats_delta WHERE anilistId = :anilistId") abstract suspend fun deltaFor(anilistId: Int): StatsDeltaEntity?
    @Query("SELECT title FROM series_title WHERE anilistId = :anilistId") abstract suspend fun titlesFor(anilistId: Int): List<String>

    @Query("DELETE FROM series") protected abstract suspend fun clearSeries()
    @Query("DELETE FROM series_title") protected abstract suspend fun clearTitles()
    @Query("DELETE FROM series_xref") protected abstract suspend fun clearXrefs()
    @Query("DELETE FROM md_link") protected abstract suspend fun clearMdLinks()
    @Query("DELETE FROM stats_latest") protected abstract suspend fun clearStats()
    @Query("DELETE FROM catalog_meta") protected abstract suspend fun clearMeta()
    @Query("DELETE FROM stats_delta") protected abstract suspend fun clearDeltas()
    @Query("DELETE FROM stats_trend") protected abstract suspend fun clearTrends()

    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertSeries(rows: List<CatalogSeriesEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) protected abstract suspend fun insertTitles(rows: List<CatalogTitleEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertXrefs(rows: List<SeriesXrefEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertMdLinks(rows: List<MdLinkEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertStats(rows: List<StatsLatestEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertMeta(rows: List<CatalogMetaEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertDeltas(rows: List<StatsDeltaEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertTrends(rows: List<StatsTrendEntity>)

    /** Replaces the whole catalogue in one transaction, so a reader never sees half a refresh. */
    @Transaction
    open suspend fun replaceAll(
        series: List<CatalogSeriesEntity>,
        titles: List<CatalogTitleEntity>,
        xrefs: List<SeriesXrefEntity>,
        mdLinks: List<MdLinkEntity>,
        stats: List<StatsLatestEntity>,
        meta: List<CatalogMetaEntity>,
        deltas: List<StatsDeltaEntity> = emptyList(),
        trends: List<StatsTrendEntity> = emptyList(),
    ) {
        clearSeries(); clearTitles(); clearXrefs(); clearMdLinks(); clearStats(); clearMeta(); clearDeltas(); clearTrends()
        insertSeries(series); insertTitles(titles); insertXrefs(xrefs); insertMdLinks(mdLinks)
        insertStats(stats); insertMeta(meta); insertDeltas(deltas); insertTrends(trends)
    }
}

@Database(
    entities = [
        CatalogSeriesEntity::class, CatalogTitleEntity::class, SeriesXrefEntity::class, MdLinkEntity::class,
        StatsLatestEntity::class, CatalogMetaEntity::class, StatsDeltaEntity::class, StatsTrendEntity::class,
    ],
    version = CATALOG_SCHEMA_VERSION,
)
@ConstructedBy(CatalogDatabaseConstructor::class)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalog(): CatalogDao
}

@Suppress("KotlinNoActualForExpect")
expect object CatalogDatabaseConstructor : RoomDatabaseConstructor<CatalogDatabase> {
    override fun initialize(): CatalogDatabase
}
