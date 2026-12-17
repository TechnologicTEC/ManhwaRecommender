package com.manhwarec.app.data

import com.manhwarec.db.UserDatabase
import com.manhwarec.library.AddOutcome
import com.manhwarec.library.LibraryBackupService
import com.manhwarec.library.LibraryEditor
import com.manhwarec.library.LibraryRow
import com.manhwarec.library.RestoreReport
import com.manhwarec.library.libraryRows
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

    private val _rows = MutableStateFlow<List<LibraryRow>?>(null)
    /** Null until first loaded. */
    val rows: StateFlow<List<LibraryRow>?> = _rows

    init { scope.launch { refresh() } }

    suspend fun refresh() { _rows.value = db.libraryRows() }

    suspend fun update(key: String, status: LibraryStatus, chapters: Int, rating: Int?) {
        editor.update(key, status, chapters, rating); refresh()
    }

    suspend fun setRating(key: String, rating: Int?) { editor.setRating(key, rating); refresh() }

    suspend fun remove(key: String) { editor.remove(key); refresh() }

    suspend fun add(record: SeriesRecord, muSeriesId: Long?, status: LibraryStatus): AddOutcome =
        editor.add(record, muSeriesId, status).also { refresh() }

    suspend fun removed(): List<RemovedSeries> {
        val titles = db.library().allTitles().filter { it.isDisplay }.associate { it.seriesKey to it.title }
        return editor.removed().map { RemovedSeries(it.seriesKey, titles[it.seriesKey] ?: it.seriesKey, it.removedAt) }
    }

    suspend fun allowBack(key: String) = editor.forgetRemoval(key)

    suspend fun exportJson(): String = backup.export()

    suspend fun restoreJson(text: String): RestoreReport = backup.restore(backup.parse(text)).also { refresh() }
}
