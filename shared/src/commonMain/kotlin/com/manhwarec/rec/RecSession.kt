package com.manhwarec.rec

import com.manhwarec.catalog.LoadedCatalog
import com.manhwarec.currentTimeMillis
import com.manhwarec.db.UserDatabase
import com.manhwarec.library.RecFeedback
import com.manhwarec.library.TriedMarks
import com.manhwarec.library.excludedAnilistIds
import com.manhwarec.library.libraryItems
import com.manhwarec.model.SeriesKind
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A loaded catalogue and its recommender. Building both is the slow part (seconds on a phone), so
 * one is kept per downloaded catalogue; each list after that only re-reads your library.
 */
class RecSession(val catalog: LoadedCatalog, private val cfg: RecConfig = RecConfig()) {
    /** The manhwa recommender: built straight away, and the one tuning and Worth another try use. */
    val recommender = Recommender.forKind(catalog.series.values, cfg, SeriesKind.MANHWA)
    private var manga: Recommender? = null
    private val mangaLock = Mutex()

    /** Whether [recommender] would have to be built first (seconds on a phone). */
    fun isBuilt(kind: SeriesKind): Boolean = kind == SeriesKind.MANHWA || manga != null

    /** The manga recommender is only built the first time manga is asked for. */
    suspend fun recommender(kind: SeriesKind): Recommender = when (kind) {
        SeriesKind.MANHWA -> recommender
        SeriesKind.MANGA -> mangaLock.withLock {
            manga ?: Recommender.forKind(catalog.series.values, cfg, SeriesKind.MANGA).also { manga = it }
        }
    }

    /** Same as `mr recommend`: your library, minus removed and "Not interested" series. */
    suspend fun recommend(
        db: UserDatabase, filter: RecFilter = RecFilter(), limit: Int = 20, kind: SeriesKind = SeriesKind.MANHWA,
    ): RecResult = recommender(kind).recommend(db.libraryItems(catalog), db.excludedAnilistIds(), filter, limit)

    /** Main AniList genres, most of your history first (same as `mr genres`). */
    suspend fun genreOrder(db: UserDatabase, kind: SeriesKind = SeriesKind.MANHWA): List<GenreShare> =
        recommender(kind).genreOrder(db.libraryItems(catalog))

    /** First and last start year of that kind's series, for the year pickers. */
    suspend fun yearRange(kind: SeriesKind = SeriesKind.MANHWA): IntRange? = recommender(kind).yearRange()

    /**
     * "Worth another try" (same as `mr retry`). First makes sure every Tried series has its Tried date and
     * baseline numbers (written to [db]), then applies "Not now" and "Don't suggest again".
     */
    suspend fun retry(db: UserDatabase, limit: Int = 20, now: Long = currentTimeMillis()): RetryResult {
        val marks = TriedMarks(db) { now }.sync(catalog.series)
        val feedback = RecFeedback(db) { now }
        return RetryFinder(recommender).find(
            db.libraryItems(catalog), marks, db.excludedAnilistIds(), feedback.retrySnoozedAt(),
            feedback.retryNeverIds().toSet(), now, limit,
        )
    }
}
