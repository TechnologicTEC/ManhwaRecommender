package com.manhwarec.rec

import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.model.Tag
import kotlin.test.Test
import kotlin.test.assertTrue

class EvaluatorTest {
    @Test fun tasteBeatsPopularityWhenHistoryIsCoherent() {
        // 30 murim series (unpopular) the user likes, 60 popular romance series they don't read.
        val murim = (1..30).map { mk(it, "Action", "Murim", popularity = 100 + it) }
        val romance = (100..159).map { mk(it, "Romance", "Workplace", popularity = 10_000 + it) }
        val catalog = murim + romance
        val library = murim.take(20).map {
            LibraryItem("al:${it.anilistId}", it.anilistId, it.record.displayTitle, LibraryStatus.READING, null, 0, it.record)
        }
        val r = evaluate(Recommender(catalog), library, catalog.map { it.anilistId }.toSet(),
            catalog.associate { it.anilistId to (it.record.popularity ?: 0) })
        assertTrue(r.hitRate20 > r.baselineHitRate20, r.toString())
    }

    private fun mk(id: Int, genre: String, tag: String, popularity: Int) = CatalogSeries(
        SeriesRecord(id, titles = SeriesTitles(english = "S$id"), country = "KR", format = "MANGA", genres = listOf(genre),
            tags = listOf(Tag(tag, 90)), popularity = popularity, status = "RELEASING"),
        null, null,
    )
}
