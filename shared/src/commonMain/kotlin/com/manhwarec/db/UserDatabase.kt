package com.manhwarec.db

import androidx.room.AutoMigration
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
import androidx.room.Upsert

/** Your library: the master copy after the first import. */
@Entity(tableName = "library_entry", indices = [Index("anilistId", unique = true)])
data class LibraryEntryEntity(
    @PrimaryKey val seriesKey: String,
    val anilistId: Int?,
    val muSeriesId: Long?,
    val status: String,
    val chaptersRead: Int,
    val rating: Int?,
    /** "import" or "user": who last set the status. */
    val statusSource: String,
    val chaptersSource: String,
    val addedAt: Long,
    val updatedAt: Long,
    val ratingUpdatedAt: Long? = null,
    val notes: String? = null,
)

/** A series you removed; re-imports never add it back. */
@Entity(tableName = "library_tombstone")
data class LibraryTombstoneEntity(@PrimaryKey val seriesKey: String, val removedAt: Long)

@Entity(tableName = "series_ids")
data class SeriesIdsEntity(
    @PrimaryKey val seriesKey: String,
    val anilistId: Int?,
    val malId: Int?,
    val muSeriesId: Long?,
    val muSlug: String?,
    val mangadexUuid: String?,
    /** link / via_mal / via_mangadex / fuzzy / manual */
    val resolvedBy: String,
    val confidence: Double,
)

@Entity(
    tableName = "series_title",
    indices = [Index("seriesKey"), Index("normalised"), Index(value = ["seriesKey", "title", "source"], unique = true)],
)
data class SeriesTitleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val seriesKey: String,
    val title: String,
    val normalised: String,
    /** anilist_english / anilist_romaji / anilist_native / anilist_synonym / mu_title / mu_associated / mangafire */
    val source: String,
    val isDisplay: Boolean,
)

/** AniList metadata for library series (also for non-Korean ones the catalogue doesn't hold). */
@Entity(tableName = "series_meta_cache")
data class SeriesMetaCacheEntity(@PrimaryKey val seriesKey: String, val recordJson: String, val fetchedAt: Long)

@Entity(tableName = "import_run")
data class ImportRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val fileHash: String,
    val importedAt: Long,
    val totalRows: Int = 0,
    val added: Int = 0,
    val raised: Int = 0,
    val unchanged: Int = 0,
    val skippedRemoved: Int = 0,
    val review: Int = 0,
)

@Entity(tableName = "import_row", indices = [Index("runId")])
data class ImportRowEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val runId: Long,
    val line: Int,
    val rawJson: String,
    val outcome: String,
    val seriesKey: String?,
    val message: String?,
)

@Entity(tableName = "review_item", indices = [Index("runId")])
data class ReviewItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val runId: Long,
    val line: Int,
    val rawJson: String,
    val rawTitle: String,
    /** NO_LINKS / CONFLICT / LOW_CONFIDENCE / UNKNOWN_STATUS / NOT_ON_ANILIST / DUPLICATE */
    val reason: String,
    val detail: String,
    val candidatesJson: String,
    val resolvedSeriesKey: String? = null,
    val resolvedAt: Long? = null,
    val dismissed: Boolean = false,
)

@Entity(tableName = "feedback", indices = [Index("seriesKey")])
data class FeedbackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val seriesKey: String,
    /** NOT_INTERESTED / ADDED_FROM_REC */
    val kind: String,
    val createdAt: Long,
)

/**
 * When a series became Tried, and its public numbers at that moment (the baseline), so "Worth another try"
 * can tell what changed since. The baseline is filled from the catalogue the next time the list is worked
 * out ([baselineAt] stays null until then). Chapters is the catalogue's total, never your own count.
 */
@Entity(tableName = "tried_mark")
data class TriedMarkEntity(
    @PrimaryKey val seriesKey: String,
    val triedAt: Long,
    val baselineAt: Long? = null,
    val alMean: Int? = null,
    val alPopularity: Int? = null,
    val muBayesian: Double? = null,
    val muVotes: Int? = null,
    val mdFollows: Int? = null,
    val chapters: Int? = null,
)

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library_entry") suspend fun all(): List<LibraryEntryEntity>
    @Query("SELECT * FROM library_entry WHERE seriesKey = :key") suspend fun get(key: String): LibraryEntryEntity?
    @Upsert suspend fun upsert(entry: LibraryEntryEntity)
    @Query("DELETE FROM library_entry WHERE seriesKey = :key") suspend fun delete(key: String)

    @Query("SELECT * FROM library_tombstone") suspend fun tombstones(): List<LibraryTombstoneEntity>
    @Upsert suspend fun addTombstone(t: LibraryTombstoneEntity)
    @Query("DELETE FROM library_tombstone WHERE seriesKey = :key") suspend fun removeTombstone(key: String)

    @Query("SELECT * FROM series_ids") suspend fun allIds(): List<SeriesIdsEntity>
    @Query("SELECT * FROM series_ids WHERE seriesKey = :key") suspend fun ids(key: String): SeriesIdsEntity?
    @Upsert suspend fun upsertIds(ids: SeriesIdsEntity)

    @Query("SELECT * FROM series_title") suspend fun allTitles(): List<SeriesTitleEntity>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertTitles(titles: List<SeriesTitleEntity>)

    @Query("SELECT * FROM series_meta_cache") suspend fun allMeta(): List<SeriesMetaCacheEntity>
    @Upsert suspend fun upsertMeta(meta: SeriesMetaCacheEntity)

    @Query("DELETE FROM series_ids WHERE seriesKey = :key") suspend fun deleteIds(key: String)
    @Query("DELETE FROM series_title WHERE seriesKey = :key") suspend fun deleteTitles(key: String)
    @Query("DELETE FROM series_meta_cache WHERE seriesKey = :key") suspend fun deleteMeta(key: String)
    @Query("UPDATE feedback SET seriesKey = :to WHERE seriesKey = :from") suspend fun moveFeedback(from: String, to: String)

    @Query("SELECT * FROM feedback") suspend fun feedback(): List<FeedbackEntity>
    @Insert suspend fun addFeedback(f: FeedbackEntity)
    @Query("DELETE FROM feedback WHERE seriesKey = :key AND kind = :kind") suspend fun deleteFeedback(key: String, kind: String)

    @Query("SELECT * FROM tried_mark") suspend fun triedMarks(): List<TriedMarkEntity>
    @Upsert suspend fun upsertTriedMark(mark: TriedMarkEntity)
    @Query("DELETE FROM tried_mark WHERE seriesKey = :key") suspend fun deleteTriedMark(key: String)
}

@Dao
interface ImportDao {
    @Insert suspend fun insertRun(run: ImportRunEntity): Long
    @Upsert suspend fun updateRun(run: ImportRunEntity)
    @Query("SELECT * FROM import_run ORDER BY id DESC") suspend fun runs(): List<ImportRunEntity>
    @Insert suspend fun insertRows(rows: List<ImportRowEntity>)
    @Insert suspend fun insertReview(item: ReviewItemEntity): Long
    @Upsert suspend fun updateReview(item: ReviewItemEntity)
    @Query("SELECT * FROM review_item WHERE resolvedAt IS NULL AND dismissed = 0 ORDER BY id")
    suspend fun openReview(): List<ReviewItemEntity>
    /**
     * Items you answered: picked a series (resolvedSeriesKey set) or chose "Leave out" (dismissed).
     * A newer item replacing an older one also sets dismissed, but not resolvedAt, so it isn't included.
     */
    @Query("SELECT * FROM review_item WHERE resolvedAt IS NOT NULL ORDER BY id")
    suspend fun answered(): List<ReviewItemEntity>
}

@Database(
    entities = [
        LibraryEntryEntity::class, LibraryTombstoneEntity::class, SeriesIdsEntity::class, SeriesTitleEntity::class,
        SeriesMetaCacheEntity::class, ImportRunEntity::class, ImportRowEntity::class, ReviewItemEntity::class,
        FeedbackEntity::class, TriedMarkEntity::class,
    ],
    // 2 (version 2.2): adds tried_mark. Adding a table only; nothing existing changes.
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
@ConstructedBy(UserDatabaseConstructor::class)
abstract class UserDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
    abstract fun imports(): ImportDao
}

@Suppress("KotlinNoActualForExpect")
expect object UserDatabaseConstructor : RoomDatabaseConstructor<UserDatabase> {
    override fun initialize(): UserDatabase
}
