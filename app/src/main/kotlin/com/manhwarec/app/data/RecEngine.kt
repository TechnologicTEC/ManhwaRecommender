package com.manhwarec.app.data

import android.util.Log
import com.manhwarec.app.AppGraph
import com.manhwarec.catalog.SeriesDetail
import com.manhwarec.catalog.loadForRecommendations
import com.manhwarec.catalog.seriesDetail
import com.manhwarec.library.LibraryRow
import com.manhwarec.rec.GenreShare
import com.manhwarec.rec.RecFilter
import com.manhwarec.rec.RecResult
import com.manhwarec.rec.RecSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** What a recommendation list shows. */
sealed interface RecUi {
    /** No catalogue downloaded yet. */
    data object NoCatalogue : RecUi
    data class Failed(val message: String) : RecUi
    data class Ready(val result: RecResult, val libraryEmpty: Boolean) : RecUi
}

/**
 * Recommendations on the phone. Reading the whole catalogue takes a few seconds, so it's done once
 * per downloaded catalogue and kept; each list after that only re-scores against your library,
 * off the main thread. Results are kept per filter until the library or catalogue changes.
 */
class RecEngine(private val graph: AppGraph) {
    private val sessionLock = Mutex()
    private var session: RecSession? = null
    private var sessionVersion = -1

    private val _preparing = MutableStateFlow(false)
    /** True while the catalogue is being read (the slow part), so screens can say so. */
    val preparing: StateFlow<Boolean> = _preparing

    /** What a result was computed from; a different library, exclusion list or catalogue means recompute. */
    private data class Inputs(val rows: List<LibraryRow>?, val excluded: Set<Int>?, val version: Int)

    private val results = ConcurrentHashMap<RecFilter, Pair<Inputs, RecUi>>()
    private var genres: Pair<Inputs, List<GenreShare>>? = null
    private val reasons = ConcurrentHashMap<Int, List<String>>()

    private fun inputs() = Inputs(graph.library.rows.value, graph.library.excluded.value, graph.catalog.version.value)

    /** The last list for this filter, even if it's about to be recomputed, so a screen never starts blank. */
    fun cached(filter: RecFilter): RecUi? = results[filter]?.second

    /** Why a series was recommended in the most recent list that held it. */
    fun reasonsFor(anilistId: Int): List<String>? = reasons[anilistId]

    suspend fun recommend(filter: RecFilter, limit: Int = 20): RecUi {
        val inputs = inputs()
        results[filter]?.let { (i, ui) -> if (i == inputs) return ui }
        val ui = try {
            val s = session() ?: return RecUi.NoCatalogue
            val t0 = System.currentTimeMillis()
            val result = withContext(Dispatchers.Default) { s.recommend(graph.userDb, filter, limit) }
            Log.i(AppGraph.TAG, "Scored ${result.poolSize} series in ${System.currentTimeMillis() - t0} ms")
            RecUi.Ready(result, libraryEmpty = inputs.rows.isNullOrEmpty())
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Log.w(AppGraph.TAG, "Recommendations failed", e)
            return RecUi.Failed(e.message ?: e.toString())
        }
        if (results.size > 12) results.clear()
        results[filter] = inputs to ui
        ui.result.items.forEach { reasons[it.series.anilistId] = it.reasons }
        return ui
    }

    /** Main genres, most of your history first. Null without a catalogue. */
    suspend fun genreOrder(): List<GenreShare>? {
        val inputs = inputs()
        genres?.let { (i, g) -> if (i == inputs) return g }
        val s = try { session() } catch (e: CancellationException) { throw e } catch (e: Exception) { null } ?: return null
        val g = withContext(Dispatchers.Default) { s.genreOrder(graph.userDb) }
        genres = inputs to g
        return g
    }

    /** One series with its numbers and charts, straight from the file. Null when the catalogue doesn't have it. */
    suspend fun detail(anilistId: Int): SeriesDetail? = try {
        withContext(Dispatchers.IO) { graph.catalog.read { it.seriesDetail(anilistId) } }
    } catch (e: CancellationException) { throw e } catch (e: Exception) {
        Log.w(AppGraph.TAG, "Couldn't read series $anilistId", e); null
    }

    /** Reads the catalogue ahead of the first list (called when the app starts). */
    suspend fun warmUp() {
        try { session() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(AppGraph.TAG, "Warm-up failed", e) }
    }

    /** Display titles for a few series, from the catalogue file. */
    suspend fun titles(ids: List<Int>): Map<Int, String> = if (ids.isEmpty()) emptyMap() else try {
        withContext(Dispatchers.IO) {
            graph.catalog.read { db -> db.catalog().seriesByIds(ids).associate { it.anilistId to it.displayTitle } }.orEmpty()
        }
    } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyMap() }

    /** Reads the catalogue once per download. Null when none has been downloaded. */
    private suspend fun session(): RecSession? = sessionLock.withLock {
        val v = graph.catalog.version.value
        session?.let { if (sessionVersion == v) return it }
        session = null // let the old one go before reading the new one
        _preparing.value = true
        try {
            val t0 = System.currentTimeMillis()
            val loaded = withContext(Dispatchers.IO) { graph.catalog.read { it.loadForRecommendations() } } ?: return null
            val t1 = System.currentTimeMillis()
            val s = withContext(Dispatchers.Default) { RecSession(loaded) }
            Log.i(AppGraph.TAG, "Catalogue read in ${t1 - t0} ms, recommender built in ${System.currentTimeMillis() - t1} ms (${loaded.series.size} series)")
            session = s; sessionVersion = v
            s
        } finally {
            _preparing.value = false
        }
    }
}
