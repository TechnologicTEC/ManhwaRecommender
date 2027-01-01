package com.manhwarec.app.data

import android.content.Context
import com.manhwarec.model.SeriesKind
import com.manhwarec.rec.RecFilter
import com.manhwarec.rec.SeriesStatusFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class LastCheck(val at: Long, val message: String, val ok: Boolean)

/**
 * The By Genre choice: which main genres, whether a series needs all of them or any, and the years it
 * may have first come out in (either end open).
 */
data class GenrePick(
    val genres: Set<String> = emptySet(), val matchAll: Boolean = true,
    val fromYear: Int? = null, val toYear: Int? = null,
) {
    val hasYears: Boolean get() = fromYear != null || toYear != null
}

/** Small settings and status values. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _lastCheck = MutableStateFlow(readLastCheck())
    val lastCheck: StateFlow<LastCheck?> = _lastCheck

    private val _recFilter = MutableStateFlow(readRecFilter())
    /** Ongoing/completed and minimum chapters, shared by For You and By Genre. Never holds genres. */
    val recFilter: StateFlow<RecFilter> = _recFilter

    private val _genrePicks = MutableStateFlow(SeriesKind.entries.associateWith(::readGenrePick))
    /** The By Genre choice, kept separately for manhwa and manga. */
    val genrePicks: StateFlow<Map<SeriesKind, GenrePick>> = _genrePicks

    private val _kind = MutableStateFlow(SeriesKind.MANHWA)
    /**
     * Manhwa or manga, shared by For You and By Genre. Not saved on purpose: the app always opens on manhwa.
     */
    val kind: StateFlow<SeriesKind> = _kind

    fun setKind(kind: SeriesKind) { _kind.value = kind }

    private val _libraryGrid = MutableStateFlow(sp.getBoolean("library_grid", true))
    /** My Library as a 3-column cover grid (true) or v1's list of rows. */
    val libraryGrid: StateFlow<Boolean> = _libraryGrid

    fun setLibraryGrid(grid: Boolean) {
        sp.edit().putBoolean("library_grid", grid).apply()
        _libraryGrid.value = grid
    }

    fun recordCheck(at: Long, message: String, ok: Boolean) {
        sp.edit().putLong("check_at", at).putString("check_message", message).putBoolean("check_ok", ok).apply()
        _lastCheck.value = LastCheck(at, message, ok)
    }

    fun setRecFilter(status: SeriesStatusFilter?, minChapters: Int?) {
        sp.edit().putString("rec_status", status?.name).putInt("rec_min_chapters", minChapters ?: 0).apply()
        _recFilter.value = RecFilter(status = status, minChapters = minChapters)
    }

    fun setGenrePick(kind: SeriesKind, pick: GenrePick) {
        val k = suffix(kind)
        sp.edit().putStringSet("genre_pick$k", pick.genres).putBoolean("genre_match_all$k", pick.matchAll)
            .putInt("genre_from_year$k", pick.fromYear ?: 0).putInt("genre_to_year$k", pick.toYear ?: 0).apply()
        _genrePicks.value = _genrePicks.value + (kind to pick)
    }

    /** Manhwa keeps the keys it always had. */
    private fun suffix(kind: SeriesKind) = if (kind == SeriesKind.MANHWA) "" else "_${kind.name.lowercase()}"

    private fun readLastCheck(): LastCheck? {
        val at = sp.getLong("check_at", 0)
        if (at == 0L) return null
        return LastCheck(at, sp.getString("check_message", "") ?: "", sp.getBoolean("check_ok", true))
    }

    private fun readRecFilter() = RecFilter(
        status = sp.getString("rec_status", null)?.let { s -> SeriesStatusFilter.entries.firstOrNull { it.name == s } },
        minChapters = sp.getInt("rec_min_chapters", 0).takeIf { it > 0 },
    )

    private fun readGenrePick(kind: SeriesKind): GenrePick {
        val k = suffix(kind)
        return GenrePick(
            sp.getStringSet("genre_pick$k", emptySet()).orEmpty().toSet(), sp.getBoolean("genre_match_all$k", true),
            sp.getInt("genre_from_year$k", 0).takeIf { it > 0 }, sp.getInt("genre_to_year$k", 0).takeIf { it > 0 },
        )
    }
}
