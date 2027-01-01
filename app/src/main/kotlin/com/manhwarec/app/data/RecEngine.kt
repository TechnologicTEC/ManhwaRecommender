package com.manhwarec.app.data

import android.util.Log
import com.manhwarec.app.AppGraph
import com.manhwarec.catalog.LoadedCatalog
import com.manhwarec.catalog.RecSnapshot
import com.manhwarec.catalog.SeriesDetail
import com.manhwarec.catalog.catalogJson
import com.manhwarec.catalog.loadForRecommendations
import com.manhwarec.catalog.seriesDetail
import com.manhwarec.library.LibraryRow
import com.manhwarec.model.SeriesKind
import com.manhwarec.model.SeriesRecord
import com.manhwarec.rec.GenreShare
import com.manhwarec.rec.RecConfig
import com.manhwarec.rec.RecFilter
import com.manhwarec.rec.RecResult
import com.manhwarec.rec.RecSession
import com.manhwarec.rec.RetryFinder
import com.manhwarec.rec.RetryResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.asSource
import kotlinx.io.buffered
import kotlinx.io.readTo
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** What a recommendation list shows. */
sealed interface RecUi {
    /** No catalogue downloaded yet. */
    data object NoCatalogue : RecUi
    /** The catalogue file is there but can't be read (damaged): it needs downloading again. */
    data object Broken : RecUi
    data class Failed(val message: String) : RecUi
    data class Ready(val result: RecResult, val libraryEmpty: Boolean) : RecUi
}

/** What the Worth another try list shows. */
sealed interface RetryUi {
    data object NoCatalogue : RetryUi
    data object Broken : RetryUi
    data class Failed(val message: String) : RetryUi
    /** [now] is when it was worked out ("tried 4 months ago" is counted from it). */
    data class Ready(val result: RetryResult, val now: Long) : RetryUi
}

/** What the first list is waiting for, so the screen can say so. */
enum class RecStage(val step: Int, val text: String) {
    READING(1, "Reading the series catalogue"),
    BUILDING(2, "Setting up the recommender"),
    SCORING(3, "Scoring series against your library"),
    ;
    companion object { const val STEPS = 3 }
}

/**
 * Recommendations on the phone. The catalogue is read once per download and kept; each list after
 * that only re-scores against your library, off the main thread. Results are kept per filter until the
 * library or catalogue changes.
 *
 * Reading the full catalogue means decoding ~6,000 JSON records (seconds on a phone), so the first
 * time after a download it is read once and saved as a small [RecSnapshot] file; every later start
 * reads that instead. A download prepares the snapshot straight away (see [CatalogWorker]).
 */
class RecEngine(private val graph: AppGraph) {
    private val sessionLock = Mutex()
    private val scoreLock = Mutex()
    private var session: RecSession? = null
    /** Catalogue version and settings the session was built with. */
    private var sessionKey: Pair<Int, RecConfig>? = null
    private var loaded: LoadedCatalog? = null
    private var loadedVersion = -1

    private val _stage = MutableStateFlow<RecStage?>(null)
    /** What's being worked on right now, or null when idle. */
    val stage: StateFlow<RecStage?> = _stage

    /** What a result was computed from; a different library, exclusion list or catalogue means recompute. */
    private data class Inputs(val rows: List<LibraryRow>?, val excluded: Set<Int>?, val version: Int, val cfg: RecConfig)

    /** Which list: manhwa or manga, and its filter. */
    private data class ListKey(val kind: SeriesKind, val filter: RecFilter)

    private val results = ConcurrentHashMap<ListKey, Pair<Inputs, RecUi>>()
    private val genres = ConcurrentHashMap<SeriesKind, Pair<Inputs, List<GenreShare>>>()
    /** Keyed by catalogue version and settings: the range covers only what can be suggested (adult, formats). */
    private val years = ConcurrentHashMap<SeriesKind, Pair<Pair<Int, RecConfig>, IntRange?>>()
    private val reasons = ConcurrentHashMap<Int, List<String>>()

    private fun inputs() = Inputs(graph.library.rows.value, graph.library.excluded.value, graph.catalog.version.value, graph.weights.current.value.config)

    /** What a Worth another try list was worked out from: the usual inputs, Not now / Don't suggest again, and the day. */
    private data class RetryKey(val inputs: Inputs, val feedback: Int, val day: Long)
    private var retryCache: Pair<RetryKey, RetryUi>? = null

    /** The last Worth another try list, even if it's about to be recomputed. */
    fun cachedRetry(): RetryUi? = retryCache?.second

    /**
     * Worth another try: your Tried series with a reason for another go (same as `mr retry`). Worked out
     * again when the library, the catalogue, the weights or "Not now" / "Don't suggest again" change.
     */
    suspend fun retry(limit: Int = 20): RetryUi {
        // The day is part of it: "Tried 4 months ago", Not now running out and the 3-month wait move with time.
        val key = RetryKey(inputs(), graph.library.retryFeedback.value, System.currentTimeMillis() / RetryFinder.DAY)
        retryCache?.let { (k, ui) -> if (k == key) return ui }
        // For You's own list first (instant when it's already there), so the top 20 never waits behind this one.
        recommend(graph.prefs.recFilter.value)
        return scoreLock.withLock {
            retryCache?.let { (k, ui) -> if (k == key) return@withLock ui }
            val s = try { session() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w(AppGraph.TAG, "Catalogue unreadable", e)
                return@withLock RetryUi.Broken
            } ?: return@withLock RetryUi.NoCatalogue
            val ui = try {
                val now = System.currentTimeMillis()
                RetryUi.Ready(withContext(Dispatchers.Default) { s.retry(graph.userDb, limit, now) }, now)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w(AppGraph.TAG, "Worth another try failed", e)
                return@withLock RetryUi.Failed(e.message ?: e.toString())
            }
            retryCache = key to ui
            ui
        }
    }

    /** The last list for this filter, even if it's about to be recomputed, so a screen never starts blank. */
    fun cached(filter: RecFilter, kind: SeriesKind = SeriesKind.MANHWA): RecUi? = results[ListKey(kind, filter)]?.second

    /** Why a series was recommended in the most recent list that held it. */
    fun reasonsFor(anilistId: Int): List<String>? = reasons[anilistId]

    suspend fun recommend(filter: RecFilter, kind: SeriesKind = SeriesKind.MANHWA, limit: Int = 20): RecUi {
        val key = ListKey(kind, filter)
        results[key]?.let { (i, ui) -> if (i == inputs()) return ui }
        // One list at a time: a second request for the same list (start-up and the screen) waits and reuses it.
        return scoreLock.withLock { computeLocked(key, limit) }
    }

    /** The manga recommender is only built when manga is first asked for; say so while it is. */
    private suspend fun recommenderFor(s: RecSession, kind: SeriesKind) {
        if (s.isBuilt(kind)) return
        _stage.value = RecStage.BUILDING
        try { withContext(Dispatchers.Default) { s.recommender(kind) } } finally { _stage.compareAndSet(RecStage.BUILDING, null) }
    }

    private suspend fun computeLocked(key: ListKey, limit: Int): RecUi {
        val (kind, filter) = key
        val inputs = inputs()
        results[key]?.let { (i, ui) -> if (i == inputs) return ui }
        val s = try { session() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Log.w(AppGraph.TAG, "Catalogue unreadable", e)
            return RecUi.Broken
        } ?: return RecUi.NoCatalogue
        val ui = try {
            recommenderFor(s, kind)
            val t0 = System.currentTimeMillis()
            _stage.value = RecStage.SCORING
            val result = try {
                withContext(Dispatchers.Default) { s.recommend(graph.userDb, filter, limit, kind) }
            } finally { _stage.compareAndSet(RecStage.SCORING, null) }
            Log.i(AppGraph.TAG, "Scored ${result.poolSize} series in ${System.currentTimeMillis() - t0} ms")
            RecUi.Ready(result, libraryEmpty = inputs.rows.isNullOrEmpty())
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Log.w(AppGraph.TAG, "Recommendations failed", e)
            return RecUi.Failed(e.message ?: e.toString())
        }
        // By Genre makes a new list per genre and year choice. Trim those, never For You's own lists, which
        // would otherwise be recomputed (with the loading steps) after a few minutes of trying years.
        if (results.size > 24) results.keys.removeAll { it.filter.genres.isNotEmpty() || it.filter.fromYear != null || it.filter.toYear != null }
        if (results.size > 48) results.clear()
        results[key] = inputs to ui
        ui.result.items.forEach { reasons[it.series.anilistId] = it.reasons }
        return ui
    }

    /** Main genres, most of your history first. Null without a catalogue. */
    suspend fun genreOrder(kind: SeriesKind = SeriesKind.MANHWA): List<GenreShare>? {
        val inputs = inputs()
        genres[kind]?.let { (i, g) -> if (i == inputs) return g }
        val s = try { session() } catch (e: CancellationException) { throw e } catch (e: Exception) { null } ?: return null
        val g = try {
            recommenderFor(s, kind)
            withContext(Dispatchers.Default) { s.genreOrder(graph.userDb, kind) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Log.w(AppGraph.TAG, "Genres failed", e); return null
        }
        genres[kind] = inputs to g
        return g
    }

    /** First and last year a series of that kind came out, for By Genre's year pickers. Null when unknown. */
    suspend fun yearRange(kind: SeriesKind = SeriesKind.MANHWA): IntRange? {
        val version = graph.catalog.version.value to graph.weights.current.value.config
        years[kind]?.let { (v, r) -> if (v == version) return r }
        val s = try { session() } catch (e: CancellationException) { throw e } catch (e: Exception) { null } ?: return null
        val r = try {
            recommenderFor(s, kind)
            withContext(Dispatchers.Default) { s.yearRange(kind) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { return null }
        years[kind] = version to r
        return r
    }

    /** One series with its numbers and charts, straight from the file. Null when the catalogue doesn't have it. */
    suspend fun detail(anilistId: Int): SeriesDetail? = try {
        withContext(Dispatchers.IO) { graph.catalog.read { it.seriesDetail(anilistId) } }
    } catch (e: CancellationException) { throw e } catch (e: Exception) {
        Log.w(AppGraph.TAG, "Couldn't read series $anilistId", e); null
    }

    /**
     * A series' complete record from the catalogue file. Lists hold shortened records (no synopsis),
     * so this is what gets stored when a recommendation is added to the library.
     */
    suspend fun fullRecord(anilistId: Int): SeriesRecord? = try {
        withContext(Dispatchers.IO) {
            graph.catalog.read { db -> db.catalog().seriesByIds(listOf(anilistId)).firstOrNull() }
                ?.let { catalogJson.decodeFromString(SeriesRecord.serializer(), it.recordJson) }
        }
    } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    /** Reads the catalogue ahead of the first list (when the app starts, and right after a download). */
    suspend fun warmUp() {
        try {
            session() ?: return
            // Work out the For You list too, once the library is loaded, so it's ready when the screen asks.
            graph.library.rows.first { it != null }
            graph.library.excluded.first { it != null }
            recommend(graph.prefs.recFilter.value)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(AppGraph.TAG, "Warm-up failed", e) }
    }

    /** Display titles for a few series, from the catalogue file. */
    suspend fun titles(ids: List<Int>): Map<Int, String> = if (ids.isEmpty()) emptyMap() else try {
        withContext(Dispatchers.IO) {
            graph.catalog.read { db -> db.catalog().seriesByIds(ids).associate { it.anilistId to it.displayTitle } }.orEmpty()
        }
    } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyMap() }

    /** Catalogue records for a few series: covers and info lines for the import review. Empty without a catalogue. */
    suspend fun records(ids: List<Int>): Map<Int, SeriesRecord> = if (ids.isEmpty()) emptyMap() else try {
        withContext(Dispatchers.IO) {
            graph.catalog.read { db ->
                db.catalog().seriesByIds(ids).associate { it.anilistId to catalogJson.decodeFromString(SeriesRecord.serializer(), it.recordJson) }
            }.orEmpty()
        }
    } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyMap() }

    /** The catalogue as the recommender sees it (for tuning). Null when none has been downloaded. */
    suspend fun loadedCatalog(): LoadedCatalog? = sessionLock.withLock {
        try { loadedLocked(graph.catalog.version.value) } finally { _stage.value = null }
    }

    /**
     * The recommender for the current catalogue and weights. The catalogue is read once per download;
     * new weights only rebuild the recommender. Null when no catalogue has been downloaded.
     */
    private suspend fun session(): RecSession? = sessionLock.withLock {
        val key = graph.catalog.version.value to graph.weights.current.value.config
        session?.let { if (sessionKey == key) return it }
        session = null // let the old one go before building the new one
        try {
            val cat = loadedLocked(key.first) ?: return null
            val t1 = System.currentTimeMillis()
            _stage.value = RecStage.BUILDING
            val s = withContext(Dispatchers.Default) { RecSession(cat, key.second) }
            Log.i(AppGraph.TAG, "Recommender built in ${System.currentTimeMillis() - t1} ms (${cat.series.size} series)")
            session = s; sessionKey = key
            s
        } finally {
            _stage.value = null
        }
    }

    /** Reads the catalogue (from the snapshot when there is one) once per download. Call with [sessionLock] held. */
    private suspend fun loadedLocked(version: Int): LoadedCatalog? {
        loaded?.let { if (loadedVersion == version) return it }
        loaded = null
        _stage.value = RecStage.READING
        val t0 = System.currentTimeMillis()
        val builtAt = withContext(Dispatchers.IO) {
            graph.catalog.read { db -> db.catalog().meta().firstOrNull { it.key == "built_at" }?.value.orEmpty() }
        } ?: return null
        val snapshot = withContext(Dispatchers.IO) { readSnapshot(builtAt) }
        val cat = snapshot ?: withContext(Dispatchers.IO) { graph.catalog.read { it.loadForRecommendations() } } ?: return null
        Log.i(AppGraph.TAG, "Catalogue read in ${System.currentTimeMillis() - t0} ms (${if (snapshot != null) "snapshot" else "full catalogue"})")
        if (snapshot == null) graph.appScope.launch(Dispatchers.IO) { writeSnapshot(cat) }
        loaded = cat; loadedVersion = version
        return cat
    }

    private val snapshotFile: File get() = graph.catalog.snapshotFile

    /** The snapshot for this catalogue build, or null (missing, damaged, or from another build). */
    private fun readSnapshot(builtAt: String): LoadedCatalog? = try {
        if (!snapshotFile.exists()) null
        else snapshotFile.inputStream().asSource().buffered().use { RecSnapshot.read(it, builtAt) }
    } catch (e: Exception) {
        Log.w(AppGraph.TAG, "Snapshot unreadable; reading the catalogue instead", e); null
    }

    private fun writeSnapshot(loaded: LoadedCatalog) {
        try {
            val t0 = System.currentTimeMillis()
            val buffer = RecSnapshot.write(loaded)
            val tmp = File(snapshotFile.path + ".tmp")
            tmp.outputStream().use { buffer.readTo(it) }
            if (!tmp.renameTo(snapshotFile)) { snapshotFile.delete(); tmp.renameTo(snapshotFile) }
            Log.i(AppGraph.TAG, "Saved recommender snapshot (${snapshotFile.length() / 1024} KB) in ${System.currentTimeMillis() - t0} ms")
        } catch (e: Exception) {
            Log.w(AppGraph.TAG, "Couldn't save the recommender snapshot", e)
        }
    }
}
