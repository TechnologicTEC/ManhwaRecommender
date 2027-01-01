package com.manhwarec.app.data

import com.manhwarec.app.AppGraph
import com.manhwarec.catalog.catalogJson
import com.manhwarec.matching.TitleIndex
import com.manhwarec.model.SeriesKey
import com.manhwarec.model.SeriesKind
import com.manhwarec.model.SeriesRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A series found by search, ready to add. */
data class SearchHit(val record: SeriesRecord, val muSeriesId: Long?, val fromCatalogue: Boolean)

/**
 * Search on any title: every alias in the catalogue (AniList and MangaUpdates names), then AniList's
 * own search for anything the catalogue doesn't hold (non-Korean series, very new ones).
 */
class SeriesSearch(private val graph: AppGraph) {
    private var index: TitleIndex? = null
    private var indexVersion = -1
    private val indexLock = Mutex()

    /** Builds the title index ahead of the first search (a few seconds on a phone, once per catalogue). */
    suspend fun warmUp() { withContext(Dispatchers.Default) { safely { index() } } }

    suspend fun catalogue(query: String, limit: Int = 20): List<SearchHit> = withContext(Dispatchers.Default) {
        safely { search(query, limit) }.orEmpty()
    }

    /** An unreadable catalogue means no catalogue results, not a crash; Refresh data now replaces it. */
    private suspend fun <T> safely(block: suspend () -> T): T? =
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    private suspend fun search(query: String, limit: Int): List<SearchHit> {
        val idx = index() ?: return emptyList()
        val ids = idx.search(query, limit).mapNotNull(SeriesKey::anilistIdOf)
        if (ids.isEmpty()) return emptyList()
        return graph.catalog.read { db ->
            val dao = db.catalog()
            val records = dao.seriesByIds(ids).associate { it.anilistId to catalogJson.decodeFromString(SeriesRecord.serializer(), it.recordJson) }
            val mu = dao.xrefsByIds(ids).associate { it.anilistId to it.muSeriesId }
            ids.mapNotNull { id -> records[id]?.let { SearchHit(it, mu[id], fromCatalogue = true) } }
        }.orEmpty()
    }

    suspend fun anilist(query: String, limit: Int = 15): List<SearchHit> =
        graph.anilist.search(query, limit).filter { it.format != "NOVEL" }.map { SearchHit(it, null, fromCatalogue = false) }

    private suspend fun index(): TitleIndex? = indexLock.withLock {
        val v = graph.catalog.version.value
        index?.takeIf { indexVersion == v }?.let { return it }
        val built = graph.catalog.read { db ->
            val dao = db.catalog()
            val titles = dao.titles().groupBy({ it.anilistId }, { it.title })
            // Manhwa first when two series match a search equally well.
            val manhwa = dao.idsOfCountry(SeriesKind.MANHWA.country).map(SeriesKey::anilist).toSet()
            TitleIndex(dao.heads().associate { h -> SeriesKey.anilist(h.anilistId) to listOf(h.displayTitle) + titles[h.anilistId].orEmpty() }, manhwa)
        }
        built?.warmUp()
        index = built; indexVersion = v
        built
    }
}
