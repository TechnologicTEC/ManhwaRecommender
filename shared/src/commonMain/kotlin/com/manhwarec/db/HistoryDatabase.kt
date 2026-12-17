package com.manhwarec.db

import androidx.room.ConstructedBy
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.Transaction

/**
 * One series' numbers on one day. Written once per nightly run; earlier days are never changed
 * (a second run on the same day replaces that day's rows).
 *
 * When a source wasn't asked or failed that day, its last good numbers are carried forward and
 * [muObserved] / [mdObserved] keep the day they were really seen, so trends only use real readings.
 */
@Entity(tableName = "snapshot", primaryKeys = ["date", "anilistId"], indices = [Index("anilistId")])
data class SnapshotEntity(
    /** ISO date, e.g. "2026-12-17". */
    val date: String,
    val anilistId: Int,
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
    /** Day the MangaUpdates numbers were actually fetched (null: never). */
    val muObserved: String?,
    /** Day the MangaDex numbers were actually fetched (null: never). */
    val mdObserved: String?,
)

/** How each source did on each run, so a broken source is visible. */
@Entity(tableName = "source_run", primaryKeys = ["date", "source"])
data class SourceRunEntity(
    val date: String,
    val source: String,
    val ok: Boolean,
    /** Series the source returned numbers for. */
    val items: Int,
    /** What went wrong, if anything (also partial failures). */
    val errors: String?,
    val durationS: Int,
)

/** MangaUpdates' alternative titles, kept so series on the weekly rotation don't lose them in between. */
@Entity(tableName = "mu_alias", primaryKeys = ["anilistId", "title"])
data class MuAliasEntity(val anilistId: Int, val title: String)

/** The few columns trend and change maths need. */
data class SnapshotPoint(
    val date: String,
    val anilistId: Int,
    val alPopularity: Int?,
    val mdFollows: Int?,
    val mdObserved: String?,
    val muRankMonth: Int?,
    val muObserved: String?,
)

@Dao
abstract class HistoryDao {
    /** Each series' most recent snapshot before [before] (ISO date). */
    @Query(
        """SELECT s.* FROM snapshot s
           JOIN (SELECT anilistId AS aid, MAX(date) AS d FROM snapshot WHERE date < :before GROUP BY anilistId) m
           ON s.anilistId = m.aid AND s.date = m.d"""
    )
    abstract suspend fun latestBefore(before: String): List<SnapshotEntity>

    @Query("SELECT date, anilistId, alPopularity, mdFollows, mdObserved, muRankMonth, muObserved FROM snapshot WHERE date >= :from AND date <= :to")
    abstract suspend fun points(from: String, to: String): List<SnapshotPoint>

    @Query("SELECT DISTINCT date FROM snapshot ORDER BY date")
    abstract suspend fun dates(): List<String>

    @Query("SELECT * FROM snapshot WHERE date = :date")
    abstract suspend fun snapshotsOn(date: String): List<SnapshotEntity>

    @Query("SELECT * FROM source_run WHERE date = :date")
    abstract suspend fun runsOn(date: String): List<SourceRunEntity>

    @Query("SELECT * FROM mu_alias")
    abstract suspend fun aliases(): List<MuAliasEntity>

    @Query("DELETE FROM snapshot WHERE date = :date") protected abstract suspend fun clearDay(date: String)
    @Query("DELETE FROM source_run WHERE date = :date") protected abstract suspend fun clearRuns(date: String)
    @Query("DELETE FROM mu_alias WHERE anilistId IN (:ids)") protected abstract suspend fun clearAliases(ids: List<Int>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertSnapshots(rows: List<SnapshotEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insertRuns(rows: List<SourceRunEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) protected abstract suspend fun insertAliases(rows: List<MuAliasEntity>)

    /** Writes one day in a single transaction: its snapshot, how the sources did, and fresh aliases. */
    @Transaction
    open suspend fun writeDay(date: String, rows: List<SnapshotEntity>, runs: List<SourceRunEntity>, freshAliases: Map<Int, List<String>>) {
        clearDay(date); clearRuns(date)
        insertSnapshots(rows); insertRuns(runs)
        freshAliases.keys.toList().chunked(500).forEach { clearAliases(it) }
        insertAliases(freshAliases.flatMap { (id, titles) -> titles.distinct().map { MuAliasEntity(id, it) } })
    }
}

/** Server-only database of daily snapshots (`history.db`). Never shipped to the phone. */
@Database(entities = [SnapshotEntity::class, SourceRunEntity::class, MuAliasEntity::class], version = 1)
@ConstructedBy(HistoryDatabaseConstructor::class)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun history(): HistoryDao
}

@Suppress("KotlinNoActualForExpect")
expect object HistoryDatabaseConstructor : RoomDatabaseConstructor<HistoryDatabase> {
    override fun initialize(): HistoryDatabase
}
