package com.manhwarec.rec

import com.manhwarec.catalog.LoadedCatalog
import com.manhwarec.currentTimeMillis
import com.manhwarec.db.UserDatabase
import com.manhwarec.library.RecFeedback
import com.manhwarec.library.TriedMarks
import com.manhwarec.library.excludedAnilistIds
import com.manhwarec.library.libraryItems

/**
 * A loaded catalogue and its recommender. Building both is the slow part (seconds on a phone), so
 * one is kept per downloaded catalogue; each list after that only re-reads your library.
 */
class RecSession(val catalog: LoadedCatalog, cfg: RecConfig = RecConfig()) {
    val recommender = Recommender(catalog.series.values, cfg)

    /** Same as `mr recommend`: your library, minus removed and "Not interested" series. */
    suspend fun recommend(db: UserDatabase, filter: RecFilter = RecFilter(), limit: Int = 20): RecResult =
        recommender.recommend(db.libraryItems(catalog), db.excludedAnilistIds(), filter, limit)

    /** Main AniList genres, most of your history first (same as `mr genres`). */
    suspend fun genreOrder(db: UserDatabase): List<GenreShare> = recommender.genreOrder(db.libraryItems(catalog))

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
