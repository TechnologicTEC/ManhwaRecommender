package com.manhwarec.app.data

import com.manhwarec.db.LibraryEntryEntity
import com.manhwarec.db.UserDatabase
import com.manhwarec.library.AddOutcome
import com.manhwarec.library.LibraryBackupService
import com.manhwarec.library.LibraryEditor
import com.manhwarec.library.LibraryRow
import com.manhwarec.library.RecFeedback
import com.manhwarec.library.RestoreReport
import com.manhwarec.library.excludedAnilistIds
import com.manhwarec.library.libraryRows
import com.manhwarec.library.upgradeMangaUpdatesOnly
import com.manhwarec.library.describeUpgrades
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Removed series, with the title they had, so one can be allowed back. */
data class RemovedSeries(val key: String, val title: String, val removedAt: Long)

/** Your library as the screens see it. Reloaded after every change, so all screens stay in step. */
class LibraryRepository(private val db: UserDatabase, scope: CoroutineScope) {
    private val editor = LibraryEditor(db)
    private val backup = LibraryBackupService(db)
    private val feedback = RecFeedback(db)

    private val _rows = MutableStateFlow<List<LibraryRow>?>(null)
    /** Null until first loaded. */
    val rows: StateFlow<List<LibraryRow>?> = _rows

    private val _excluded = MutableStateFlow<Set<Int>?>(null)
    /** AniList IDs never recommended besides the library: removed or "Not interested". Null until loaded. */
    val excluded: StateFlow<Set<Int>?> = _excluded

    private val _notInterested = MutableStateFlow<List<Int>>(emptyList())
    /** Series you said you're not interested in, newest first. */
    val notInterested: StateFlow<List<Int>> = _notInterested

    private val _retryNever = MutableStateFlow<List<Int>>(emptyList())
    /** Series you said not to suggest again in Worth another try, newest first. */
    val retryNever: StateFlow<List<Int>> = _retryNever

    private val _retryFeedback = MutableStateFlow(0)
    /** Goes up whenever "Not now" or "Don't suggest again" changes, so Worth another try is worked out again. */
    val retryFeedback: StateFlow<Int> = _retryFeedback

    init { scope.launch { refresh() } }

    suspend fun refresh() {
        val rows = db.libraryRows()
        val excluded = db.excludedAnilistIds()
        _notInterested.value = feedback.notInterestedIds()
        _retryNever.value = feedback.retryNeverIds()
        _rows.value = rows
        _excluded.value = excluded
    }

    /** Hides a recommended series from now on. */
    suspend fun notInterested(anilistId: Int) { feedback.notInterested(anilistId); refresh() }

    /** Lets a "Not interested" series be recommended again. */
    suspend fun allowAgain(anilistId: Int) { feedback.allowAgain(anilistId); refresh() }

    /** Adds a recommended series with the status you picked. */
    suspend fun addFromRecommendation(record: SeriesRecord, muSeriesId: Long?, status: LibraryStatus): AddOutcome =
        feedback.addFromRecommendation(record, muSeriesId, status).also { refresh() }

    /** "Not now" on Worth another try. */
    suspend fun snoozeRetry(anilistId: Int) { feedback.snoozeRetry(anilistId); retryChanged() }

    suspend fun undoSnooze(anilistId: Int) { feedback.undoSnooze(anilistId); retryChanged() }

    /** "Don't suggest again" on Worth another try. */
    suspend fun neverRetry(anilistId: Int) { feedback.neverRetry(anilistId); retryChanged() }

    /** Lets a series back into Worth another try (Settings, or Undo). */
    suspend fun allowRetryAgain(anilistId: Int) { feedback.allowRetryAgain(anilistId); retryChanged() }

    private suspend fun retryChanged() {
        _retryNever.value = feedback.retryNeverIds()
        _retryFeedback.value++
    }

    suspend fun update(key: String, status: LibraryStatus, chapters: Int, rating: Int?) {
        editor.update(key, status, chapters, rating); refresh()
    }

    suspend fun setRating(key: String, rating: Int?) { editor.setRating(key, rating); refresh() }

    /** Sets just the status, as your edit. Returns the entry as it was, for Undo (null if it's gone). */
    suspend fun setStatus(key: String, status: LibraryStatus): LibraryEntryEntity? = editor.setStatus(key, status).also { refresh() }

    /** Undo: puts an entry back exactly as it was. */
    suspend fun putBack(entry: LibraryEntryEntity) { editor.putBack(entry); refresh() }

    suspend fun remove(key: String) { editor.remove(key); refresh() }

    suspend fun add(record: SeriesRecord, muSeriesId: Long?, status: LibraryStatus): AddOutcome =
        editor.add(record, muSeriesId, status).also { refresh() }

    suspend fun removed(): List<RemovedSeries> {
        val titles = db.library().allTitles().filter { it.isDisplay }.associate { it.seriesKey to it.title }
        return editor.removed().map { RemovedSeries(it.seriesKey, titles[it.seriesKey] ?: it.seriesKey, it.removedAt) }
    }

    suspend fun allowBack(key: String) { editor.forgetRemoval(key); refresh() }

    /**
     * Moves series you kept as MangaUpdates-only to their AniList entry once the catalogue links them
     * (see MuUpgrader). Returns a line saying what moved, or null.
     */
    suspend fun upgradeMangaUpdatesOnly(catalog: CatalogStore): String? {
        val done = catalog.read { db.upgradeMangaUpdatesOnly(it) }.orEmpty()
        if (done.isNotEmpty()) refresh()
        return describeUpgrades(done)
    }

    suspend fun exportJson(): String = backup.export()

    suspend fun restoreJson(text: String): RestoreReport = backup.restore(backup.parse(text)).also { refresh(); _retryFeedback.value++ }
}
