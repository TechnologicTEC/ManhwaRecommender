package com.manhwarec.library

import com.manhwarec.currentTimeMillis
import com.manhwarec.db.FeedbackEntity
import com.manhwarec.db.UserDatabase
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesKey
import com.manhwarec.model.SeriesRecord

/** What you did with a recommendation. Stored as text in the `feedback` table. */
enum class FeedbackKind {
    NOT_INTERESTED, ADDED_FROM_REC,
    /** "Not now" on Worth another try: hidden there for a while (counted from createdAt). Tried series only. */
    RETRY_SNOOZED,
    /** "Don't suggest again" on Worth another try. The series stays Tried in your library. */
    RETRY_NEVER,
}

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

    /** "Not now": hides a Tried series from Worth another try for a while, from now (replaces an earlier snooze). */
    suspend fun snoozeRetry(anilistId: Int) {
        val key = SeriesKey.anilist(anilistId)
        db.library().deleteFeedback(key, FeedbackKind.RETRY_SNOOZED.name)
        db.library().addFeedback(FeedbackEntity(seriesKey = key, kind = FeedbackKind.RETRY_SNOOZED.name, createdAt = now()))
    }

    /** Undo for "Not now". */
    suspend fun undoSnooze(anilistId: Int) = db.library().deleteFeedback(SeriesKey.anilist(anilistId), FeedbackKind.RETRY_SNOOZED.name)

    /** "Don't suggest again": never in Worth another try (until allowed again). Saying it twice keeps one record. */
    suspend fun neverRetry(anilistId: Int) {
        val key = SeriesKey.anilist(anilistId)
        val lib = db.library()
        if (lib.feedback().any { it.seriesKey == key && it.kind == FeedbackKind.RETRY_NEVER.name }) return
        lib.addFeedback(FeedbackEntity(seriesKey = key, kind = FeedbackKind.RETRY_NEVER.name, createdAt = now()))
    }

    /** Lets a series back into Worth another try (also the Undo for "Don't suggest again"). */
    suspend fun allowRetryAgain(anilistId: Int) = db.library().deleteFeedback(SeriesKey.anilist(anilistId), FeedbackKind.RETRY_NEVER.name)

    /** Series you said not to suggest again, newest first. */
    suspend fun retryNeverIds(): List<Int> = db.library().feedback()
        .filter { it.kind == FeedbackKind.RETRY_NEVER.name }
        .sortedByDescending { it.createdAt }
        .mapNotNull { SeriesKey.anilistIdOf(it.seriesKey) }
        .distinct()

    /** When each snoozed series was last snoozed. */
    suspend fun retrySnoozedAt(): Map<Int, Long> = db.library().feedback()
        .filter { it.kind == FeedbackKind.RETRY_SNOOZED.name }
        .mapNotNull { f -> SeriesKey.anilistIdOf(f.seriesKey)?.let { it to f.createdAt } }
        .groupBy({ it.first }, { it.second }).mapValues { it.value.max() }

    /** Adds a recommended series to your library with the status you picked, and notes that it came from a recommendation. */
    suspend fun addFromRecommendation(record: SeriesRecord, muSeriesId: Long?, status: LibraryStatus): AddOutcome {
        val outcome = editor.add(record, muSeriesId, status)
        if (outcome is AddOutcome.Added) {
            db.library().addFeedback(FeedbackEntity(seriesKey = outcome.key, kind = FeedbackKind.ADDED_FROM_REC.name, createdAt = now()))
        }
        return outcome
    }
}
