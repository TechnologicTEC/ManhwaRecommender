package com.manhwarec.library

import com.manhwarec.currentTimeMillis
import com.manhwarec.db.FeedbackEntity
import com.manhwarec.db.UserDatabase
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesKey
import com.manhwarec.model.SeriesRecord

/** What you did with a recommendation. Stored as text in the `feedback` table. */
enum class FeedbackKind { NOT_INTERESTED, ADDED_FROM_REC }

/**
 * Your answers to recommendations. "Not interested" hides a series from every list from then on
 * (until you allow it again); adding one records where it came from, for tuning later.
 */
class RecFeedback(private val db: UserDatabase, private val now: () -> Long = ::currentTimeMillis) {
    private val editor = LibraryEditor(db, now)

    /** Hides a series from recommendations. Saying it twice keeps one record. */
    suspend fun notInterested(anilistId: Int) {
        val key = SeriesKey.anilist(anilistId)
        val lib = db.library()
        if (lib.feedback().any { it.seriesKey == key && it.kind == FeedbackKind.NOT_INTERESTED.name }) return
        lib.addFeedback(FeedbackEntity(seriesKey = key, kind = FeedbackKind.NOT_INTERESTED.name, createdAt = now()))
    }

    /** Lets a series you marked "Not interested" be recommended again. */
    suspend fun allowAgain(anilistId: Int) = db.library().deleteFeedback(SeriesKey.anilist(anilistId), FeedbackKind.NOT_INTERESTED.name)

    /** Series you marked "Not interested", newest first. */
    suspend fun notInterestedIds(): List<Int> = db.library().feedback()
        .filter { it.kind == FeedbackKind.NOT_INTERESTED.name }
        .sortedByDescending { it.createdAt }
        .mapNotNull { SeriesKey.anilistIdOf(it.seriesKey) }
        .distinct()

    /** Adds a recommended series to your library with the status you picked, and notes that it came from a recommendation. */
    suspend fun addFromRecommendation(record: SeriesRecord, muSeriesId: Long?, status: LibraryStatus): AddOutcome {
        val outcome = editor.add(record, muSeriesId, status)
        if (outcome is AddOutcome.Added) {
            db.library().addFeedback(FeedbackEntity(seriesKey = outcome.key, kind = FeedbackKind.ADDED_FROM_REC.name, createdAt = now()))
        }
        return outcome
    }
}
