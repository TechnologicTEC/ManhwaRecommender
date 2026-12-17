package com.manhwarec.app.data

import android.content.Context
import com.manhwarec.rec.RecFilter
import com.manhwarec.rec.SeriesStatusFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class LastCheck(val at: Long, val message: String, val ok: Boolean)

/** The By Genre choice: which main genres, and whether a series needs all of them or any. */
data class GenrePick(val genres: Set<String> = emptySet(), val matchAll: Boolean = true)

/** Small settings and status values. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _lastCheck = MutableStateFlow(readLastCheck())
    val lastCheck: StateFlow<LastCheck?> = _lastCheck

    private val _recFilter = MutableStateFlow(readRecFilter())
    /** Ongoing/completed and minimum chapters, shared by For You and By Genre. Never holds genres. */
    val recFilter: StateFlow<RecFilter> = _recFilter

    private val _genrePick = MutableStateFlow(readGenrePick())
    val genrePick: StateFlow<GenrePick> = _genrePick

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

    fun setGenrePick(pick: GenrePick) {
        sp.edit().putStringSet("genre_pick", pick.genres).putBoolean("genre_match_all", pick.matchAll).apply()
        _genrePick.value = pick
    }

    private fun readLastCheck(): LastCheck? {
        val at = sp.getLong("check_at", 0)
        if (at == 0L) return null
        return LastCheck(at, sp.getString("check_message", "") ?: "", sp.getBoolean("check_ok", true))
    }

    private fun readRecFilter() = RecFilter(
        status = sp.getString("rec_status", null)?.let { s -> SeriesStatusFilter.entries.firstOrNull { it.name == s } },
        minChapters = sp.getInt("rec_min_chapters", 0).takeIf { it > 0 },
    )

    private fun readGenrePick() = GenrePick(sp.getStringSet("genre_pick", emptySet()).orEmpty().toSet(), sp.getBoolean("genre_match_all", true))
}
