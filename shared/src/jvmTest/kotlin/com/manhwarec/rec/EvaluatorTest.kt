package com.manhwarec.rec

import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.model.Tag
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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

    @Test fun topFiftyCountMatchesAFullSortIncludingTies() {
        val rnd = Random(7)
        repeat(200) {
            val rows = rnd.nextInt(1, 400)
            // Coarse values so ties are common, as with percentiles.
            val matrix = Array(rows) { DoubleArray(6) { rnd.nextInt(0, 5) / 4.0 } }
            val hidden = BooleanArray(rows) { rnd.nextInt(10) == 0 }
            val w = DoubleArray(6) { rnd.nextInt(0, 3) / 2.0 }
            val order = matrix.indices.sortedByDescending { i -> var s = 0.0; for (k in w.indices) s += w[k] * matrix[i][k]; s }
            val expected = order.take(20).count { hidden[it] } to order.take(50).count { hidden[it] }
            assertEquals(expected, hiddenInTop(matrix, hidden, w))
        }
    }

    @Test fun triedIsNeitherAHiddenPositiveNorDropped() {
        val catalog = (1..30).map { mk(it, "Action", "Murim", popularity = 100 + it) }
        fun at(i: Int, s: LibraryStatus) = catalog[i].let { LibraryItem("al:${it.anilistId}", it.anilistId, it.record.displayTitle, s, null, 0, it.record) }
        val library = (0 until 10).map { at(it, LibraryStatus.READING) } + at(10, LibraryStatus.TRIED) + at(11, LibraryStatus.TRIED) + at(12, LibraryStatus.DROPPED)
        val ids = catalog.map { it.anilistId }.toSet()
        val pop = catalog.associate { it.anilistId to (it.record.popularity ?: 0) }
        val plain = evaluate(Recommender(catalog), library, ids, pop, folds = 2)
        assertEquals(10, plain.eligiblePositives)
        assertEquals(1, plain.droppedCount)
        assertNull(plain.triedMeanPercentile)
        val withTried = evaluate(Recommender(catalog), library, ids, pop, folds = 2, rankTried = true)
        assertEquals(2, withTried.triedCount)
        assertNotNull(withTried.triedMeanPercentile)
    }

    @Test fun anEmptyLibraryGivesZerosNotNaN() {
        val catalog = (1..30).map { mk(it, "Action", "Murim", popularity = 100 + it) }
        val r = evaluate(Recommender(catalog), emptyList(), catalog.map { it.anilistId }.toSet(),
            catalog.associate { it.anilistId to (it.record.popularity ?: 0) }, folds = 2)
        assertEquals(0, r.eligiblePositives)
        listOf(r.hitRate20, r.hitRate50, r.baselineHitRate20, r.baselineHitRate50).forEach { assertEquals(0.0, it, r.toString()) }
    }

    @Test fun tuningNeedsEnoughSeriesYouLiked() {
        val murim = (1..40).map { mk(it, "Action", "Murim", popularity = 100 + it) }
        val romance = (100..159).map { mk(it, "Romance", "Workplace", popularity = 10_000 + it) }
        fun lib(n: Int) = murim.take(n).map {
            LibraryItem("al:${it.anilistId}", it.anilistId, it.record.displayTitle, LibraryStatus.READING, null, 0, it.record)
        }
        assertNull(tuneAndCheck(murim + romance, lib(MIN_POSITIVES_TO_TUNE - 1), RecConfig(), folds = 3))
        val s = assertNotNull(tuneAndCheck(murim + romance, lib(30), RecConfig(), folds = 3))
        assertEquals(30, s.positives)
        assertTrue(s.tuned.hitRate50 >= s.tuned.baselineHitRate50, s.toString())
    }

    private fun mk(id: Int, genre: String, tag: String, popularity: Int) = CatalogSeries(
        SeriesRecord(id, titles = SeriesTitles(english = "S$id"), country = "KR", format = "MANGA", genres = listOf(genre),
            tags = listOf(Tag(tag, 90)), popularity = popularity, status = "RELEASING"),
        null, null,
    )
}
