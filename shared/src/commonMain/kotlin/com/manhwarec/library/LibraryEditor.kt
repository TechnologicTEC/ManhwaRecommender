package com.manhwarec.library

import com.manhwarec.catalog.catalogJson
import com.manhwarec.currentTimeMillis
import com.manhwarec.db.LibraryEntryEntity
import com.manhwarec.db.LibraryTombstoneEntity
import com.manhwarec.db.TriedMarkEntity
import com.manhwarec.db.UserDatabase
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesKey
import com.manhwarec.model.SeriesRecord

/** A library entry with what the library screens show. */
data class LibraryRow(val entry: LibraryEntryEntity, val title: String, val record: SeriesRecord?) {
    val key: String get() = entry.seriesKey
    val status: LibraryStatus get() = LibraryStatus.valueOf(entry.status)
}

/** Library entries with their titles and stored AniList metadata (no catalogue needed). */
suspend fun UserDatabase.libraryRows(): List<LibraryRow> {
    val lib = library()
    val meta = lib.allMeta().associate { it.seriesKey to catalogJson.decodeFromString(SeriesRecord.serializer(), it.recordJson) }
    val display = lib.allTitles().filter { it.isDisplay }.associate { it.seriesKey to it.title }
    return lib.all().map { e -> LibraryRow(e, meta[e.seriesKey]?.displayTitle ?: display[e.seriesKey] ?: e.seriesKey, meta[e.seriesKey]) }
}

enum class LibrarySort(val label: String) {
    RECENTLY_UPDATED("Recently updated"),
    TITLE("Title"),
    RATING("Rating"),
}

enum class RatingFilter(val label: String) { ANY("Any rating"), RATED("Rated"), UNRATED("Not rated") }

data class LibraryQuery(
    val status: LibraryStatus? = null,
    val rating: RatingFilter = RatingFilter.ANY,
    val sort: LibrarySort = LibrarySort.RECENTLY_UPDATED,
    val text: String = "",
)

/** Filters and sorts for the My Library screen. Rating sort: highest first, unrated last. */
fun List<LibraryRow>.query(q: LibraryQuery): List<LibraryRow> {
    val needle = q.text.trim().lowercase()
    val filtered = filter { r ->
        (q.status == null || r.status == q.status) &&
            when (q.rating) {
                RatingFilter.ANY -> true
                RatingFilter.RATED -> r.entry.rating != null
                RatingFilter.UNRATED -> r.entry.rating == null
            } &&
            (needle.isEmpty() || r.title.lowercase().contains(needle) || r.record?.titles?.all()?.any { it.lowercase().contains(needle) } == true)
    }
    return when (q.sort) {
        LibrarySort.RECENTLY_UPDATED -> filtered.sortedWith(compareByDescending<LibraryRow> { it.entry.updatedAt }.thenBy { it.title.lowercase() })
        LibrarySort.TITLE -> filtered.sortedBy { it.title.lowercase() }
        LibrarySort.RATING -> filtered.sortedWith(compareBy<LibraryRow> { it.entry.rating == null }
            .thenByDescending { it.entry.rating ?: 0 }.thenBy { it.title.lowercase() })
    }
}

/** Finished series you haven't rated yet, for the Rate Finished flow (most recently updated first). */
fun List<LibraryRow>.toRate(): List<LibraryRow> =
    filter { it.status == LibraryStatus.COMPLETED && it.entry.rating == null }.sortedByDescending { it.entry.updatedAt }

/** The statuses the "Sort dropped & on-hold" flow walks through. */
val SORT_THROUGH_STATUSES: Set<LibraryStatus> = setOf(LibraryStatus.DROPPED, LibraryStatus.ON_HOLD)

/**
 * Dropped and On-hold series, for the "Sort dropped & on-hold" flow, where each can become Tried.
 * Most recently updated first, then by title. Chapter counts play no part in the order or anything else.
 */
fun List<LibraryRow>.toSort(): List<LibraryRow> =
    filter { it.status in SORT_THROUGH_STATUSES }
        .sortedWith(compareByDescending<LibraryRow> { it.entry.updatedAt }.thenBy { it.title.lowercase() })

sealed interface AddOutcome {
    data class Added(val key: String) : AddOutcome
    data class AlreadyInLibrary(val key: String) : AddOutcome
}

/**
 * Your own edits. Unlike a re-import, these always win: you may lower chapters read, change the status
 * or rating at any time. Each changed field is marked as set by you.
 */
class LibraryEditor(private val db: UserDatabase, private val now: () -> Long = ::currentTimeMillis) {

    /** Saves new values for an entry; only fields that changed are touched. Returns false if it's not in the library. */
    suspend fun update(key: String, status: LibraryStatus, chaptersRead: Int, rating: Int?): Boolean {
        require(rating == null || rating in 1..10) { "Rating must be 1-10" }
        require(chaptersRead >= 0) { "Chapters can't be negative" }
        val lib = db.library()
        val e = lib.get(key) ?: return false
        val t = now()
        var n = e
        if (status.name != e.status) n = n.copy(status = status.name, statusSource = LibraryMerger.SOURCE_USER)
        if (chaptersRead != e.chaptersRead) n = n.copy(chaptersRead = chaptersRead, chaptersSource = LibraryMerger.SOURCE_USER)
        if (rating != e.rating) n = n.copy(rating = rating, ratingUpdatedAt = t)
        if (n != e) lib.upsert(n.copy(updatedAt = t))
        // Becoming Tried (again) starts a fresh mark: the clock for "Worth another try" restarts now.
        if (status == LibraryStatus.TRIED && e.status != LibraryStatus.TRIED.name) lib.upsertTriedMark(TriedMarkEntity(key, triedAt = t))
        return true
    }

    /**
     * Sets just the status, as your own edit (marked "user", so a re-import never changes it back).
     * Returns the entry as it was before, for Undo; null if it's not in the library.
     */
    suspend fun setStatus(key: String, status: LibraryStatus): LibraryEntryEntity? {
        val e = db.library().get(key) ?: return null
        update(key, status, e.chaptersRead, e.rating)
        return e
    }

    /** Undo: puts an entry back exactly as it was (status, where it came from, and when it last changed). */
    suspend fun putBack(entry: LibraryEntryEntity) {
        val lib = db.library()
        if (lib.get(entry.seriesKey) != null) lib.upsert(entry)
    }

    suspend fun setRating(key: String, rating: Int?): Boolean {
        val e = db.library().get(key) ?: return false
        return update(key, LibraryStatus.valueOf(e.status), e.chaptersRead, rating)
    }

    /** Removes a series. A tombstone keeps re-imports from adding it back. */
    suspend fun remove(key: String) {
        val lib = db.library()
        lib.delete(key)
        lib.addTombstone(LibraryTombstoneEntity(key, now()))
        // A series you add back later starts afresh, rather than with an old Tried date.
        lib.deleteTriedMark(key)
    }

    /**
     * Adds a series you picked (from search or a recommendation). Adding it yourself also lifts an
     * earlier removal, so later re-imports treat it as a normal library series.
     */
    suspend fun add(record: SeriesRecord, muSeriesId: Long?, status: LibraryStatus, chaptersRead: Int = 0): AddOutcome {
        val key = SeriesKey.anilist(record.anilistId)
        val lib = db.library()
        if (lib.get(key) != null) return AddOutcome.AlreadyInLibrary(key)
        val t = now()
        lib.removeTombstone(key)
        lib.upsert(LibraryEntryEntity(
            seriesKey = key, anilistId = record.anilistId, muSeriesId = muSeriesId, status = status.name,
            chaptersRead = chaptersRead.coerceAtLeast(0), rating = null, statusSource = LibraryMerger.SOURCE_USER,
            chaptersSource = LibraryMerger.SOURCE_USER, addedAt = t, updatedAt = t,
        ))
        ImportService(db).storeSeries(key, record, null, null, null, muSeriesId, null, "manual", 1.0, t)
        if (status == LibraryStatus.TRIED) lib.upsertTriedMark(TriedMarkEntity(key, triedAt = t))
        return AddOutcome.Added(key)
    }

    /** Series you removed, newest first, so one can be restored (re-added on the next import or by adding it). */
    suspend fun removed(): List<LibraryTombstoneEntity> = db.library().tombstones().sortedByDescending { it.removedAt }

    suspend fun forgetRemoval(key: String) = db.library().removeTombstone(key)
}
