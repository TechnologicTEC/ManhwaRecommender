package com.manhwarec.rec

import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.db.StatsDeltaEntity
import com.manhwarec.model.CommunityRec
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.model.Tag
import com.manhwarec.sources.SourceStats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RecommenderTest {
    private fun s(
        id: Int, title: String, genres: List<String>, tags: List<String> = emptyList(), country: String = "KR",
        format: String = "MANGA", adult: Boolean = false, popularity: Int = 1000, chapters: Int? = null,
        status: String = "RELEASING", recs: List<CommunityRec> = emptyList(),
    ) = CatalogSeries(
        SeriesRecord(id, titles = SeriesTitles(english = title), country = country, format = format, isAdult = adult,
            genres = genres, tags = tags.map { Tag(it, 90) }, popularity = popularity, chapters = chapters, status = status,
            meanScore = 75, recommendations = recs),
        stats = null, muSeriesId = null,
    )

    private val murimA = s(1, "Murim A", listOf("Action"), listOf("Martial Arts", "Murim"))
    private val murimB = s(2, "Murim B", listOf("Action"), listOf("Martial Arts", "Murim"), status = "FINISHED", chapters = 150)
    private val office = s(3, "Office Romance", listOf("Romance"), listOf("Workplace"))
    private val murimC = s(10, "Murim C", listOf("Action"), listOf("Martial Arts", "Murim"), chapters = 40, recs = listOf(CommunityRec(1, 50)))
    private val office2 = s(11, "Office Romance 2", listOf("Romance"), listOf("Workplace"), popularity = 5000)
    private val fantasy = s(12, "Fantasy Quest", listOf("Action", "Fantasy"), listOf("Magic"), chapters = 200)
    private val manhua = s(13, "Murim Manhua", listOf("Action"), listOf("Martial Arts", "Murim"), country = "CN")
    private val novel = s(14, "Murim Novel", listOf("Action"), listOf("Martial Arts", "Murim"), format = "NOVEL")
    private val adult = s(15, "Murim Adult", listOf("Action"), listOf("Martial Arts", "Murim"), adult = true)
    private val catalog = listOf(murimA, murimB, office, murimC, office2, fantasy, manhua, novel, adult)

    private fun item(c: CatalogSeries, status: LibraryStatus, rating: Int? = null, chapters: Int = 0) =
        LibraryItem("al:${c.anilistId}", c.anilistId, c.record.displayTitle, status, rating, chapters, c.record)

    private val library = listOf(
        item(murimA, LibraryStatus.READING), item(murimB, LibraryStatus.COMPLETED), item(office, LibraryStatus.DROPPED),
    )
    private val rec = Recommender(catalog)

    @Test fun neverRecommendsLibraryOrIneligibleSeries() {
        val ids = rec.recommend(library, emptySet()).items.map { it.series.anilistId }.toSet()
        assertEquals(setOf(10, 11, 12), ids)
    }

    @Test fun excludedIdsAreRespected() {
        val ids = rec.recommend(library, setOf(10)).items.map { it.series.anilistId }
        assertTrue(10 !in ids)
    }

    @Test fun likedNeighbourRanksAboveDroppedNeighbour() {
        val order = rec.recommend(library, emptySet()).items.map { it.series.anilistId }
        assertTrue(order.indexOf(10) < order.indexOf(11), "order was $order")
    }

    @Test fun everyRecommendationHasAReason() {
        val items = rec.recommend(library, emptySet()).items
        assertTrue(items.all { it.reasons.isNotEmpty() })
        val top = items.first { it.series.anilistId == 10 }
        assertTrue(top.reasons.any { "Similar to" in it }, top.reasons.toString())
    }

    @Test fun genreFilterAllVersusAny() {
        val all = rec.recommend(library, emptySet(), RecFilter(setOf("Action", "Fantasy"), matchAll = true)).items
        assertEquals(listOf(12), all.map { it.series.anilistId })
        val any = rec.recommend(library, emptySet(), RecFilter(setOf("Fantasy", "Romance"), matchAll = false)).items
        assertEquals(setOf(11, 12), any.map { it.series.anilistId }.toSet())
    }

    @Test fun fewMatchesReturnWhatExists() {
        val r = rec.recommend(library, emptySet(), RecFilter(setOf("Fantasy")), limit = 20)
        assertEquals(1, r.items.size)
    }

    @Test fun statusAndMinChapterFilters() {
        val ongoing = rec.recommend(library, emptySet(), RecFilter(status = SeriesStatusFilter.ONGOING)).items
        assertEquals(setOf(10, 11, 12), ongoing.map { it.series.anilistId }.toSet())
        val long = rec.recommend(library, emptySet(), RecFilter(minChapters = 100))
        assertEquals(listOf(12), long.items.map { it.series.anilistId })
        assertEquals(1, long.skippedUnknownChapters) // office2 has no chapter count
    }

    @Test fun genreOrderFollowsHistory() {
        assertEquals("Action", rec.genreOrder(library).first().genre)
    }

    @Test fun weightsIgnoreChapterCounts() {
        assertEquals(1.0, libraryWeight(item(murimB, LibraryStatus.COMPLETED, chapters = 0)))
        assertEquals(libraryWeight(item(murimA, LibraryStatus.READING, chapters = 0)), libraryWeight(item(murimA, LibraryStatus.READING, chapters = 500)))
        assertEquals(0.1, libraryWeight(item(murimA, LibraryStatus.ON_HOLD)))
        assertEquals(0.0, libraryWeight(item(murimA, LibraryStatus.PLAN_TO_READ)))
    }

    @Test fun droppedStaysNegativeAndDepthOnlyNudges() {
        val unknownDepth = libraryWeight(item(murimB, LibraryStatus.DROPPED, chapters = 0))
        val deep = libraryWeight(item(murimB, LibraryStatus.DROPPED, chapters = 150))
        assertEquals(-0.8, unknownDepth)
        assertTrue(deep < 0 && deep - unknownDepth <= 0.1 + 1e-9)
    }

    @Test fun triedIsMildlyNegativeAndIgnoresChapters() {
        assertEquals(-0.3, libraryWeight(item(murimB, LibraryStatus.TRIED)))
        // No drop-depth softening: that's for Dropped only.
        assertEquals(-0.3, libraryWeight(item(murimB, LibraryStatus.TRIED, chapters = 150)))
        val tried = libraryWeight(item(murimA, LibraryStatus.TRIED))
        assertTrue(libraryWeight(item(murimA, LibraryStatus.DROPPED)) < tried && tried < libraryWeight(item(murimA, LibraryStatus.ON_HOLD)))
    }

    @Test fun aRatingDominatesTriedToo() {
        // (9 − 5.5) / 4.5 × 2 − 0.1 nudge for a negative status
        assertEquals(1.4556, libraryWeight(item(murimA, LibraryStatus.TRIED, rating = 9)), 1e-4)
        assertTrue(libraryWeight(item(murimA, LibraryStatus.TRIED, rating = 2)) < -0.3)
    }

    @Test fun triedWeightIsConfigurableAndOldConfigsGetTheDefault() {
        val cfg = RecConfig(statusWeights = DEFAULT_STATUS_WEIGHTS + (LibraryStatus.TRIED to -0.5))
        assertEquals(-0.5, libraryWeight(item(murimA, LibraryStatus.TRIED), cfg))
        // A rec-config.json saved before Tried existed has no TRIED entry: it falls back to −0.3, not 0.
        val old = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(RecConfig.serializer(),
            """{"statusWeights":{"COMPLETED":1.0,"READING":0.8,"ON_HOLD":0.1,"PLAN_TO_READ":0.0,"DROPPED":-0.8}}""")
        assertEquals(-0.3, libraryWeight(item(murimA, LibraryStatus.TRIED), old))
    }

    @Test fun triedSeriesAreNeverRecommendedAndDontCountForGenres() {
        val lib = listOf(item(murimA, LibraryStatus.READING), item(office, LibraryStatus.TRIED), item(office2, LibraryStatus.TRIED))
        val ids = rec.recommend(lib, emptySet()).items.map { it.series.anilistId }.toSet()
        assertTrue(3 !in ids && 11 !in ids, ids.toString())
        val romance = rec.genreOrder(lib).first { it.genre == "Romance" }
        assertEquals(0.0, romance.share)
    }

    @Test fun ratingDominates() {
        assertEquals(2.1, libraryWeight(item(murimA, LibraryStatus.READING, rating = 10)), 1e-9)
        assertTrue(libraryWeight(item(murimA, LibraryStatus.COMPLETED, rating = 2)) < 0)
        assertTrue(libraryWeight(item(murimA, LibraryStatus.DROPPED, rating = 9)) > 0)
    }

    @Test fun percentilesHandleTiesAndMissing() {
        assertEquals(listOf(0.0, 0.75, 0.75, 0.5), Recommender.percentiles(listOf(1.0, 3.0, 3.0, null)))
    }

    @Test fun momentumPrefersOwnHistoryAndExplainsIt() {
        val onlyMomentum = RecConfig(weights = ComponentWeights(0.0, 0.0, 0.0, 0.0, 0.0, 1.0))
        // Trending on AniList today, but no history.
        val hot = s(20, "Hot Today", listOf("Drama"), popularity = 20_000).let {
            it.copy(record = it.record.copy(trending = 500))
        }
        // Not trending today, but our history shows it growing fast.
        val rising = s(21, "Rising", listOf("Drama"), popularity = 20_000).copy(
            delta = StatsDeltaEntity(21, pop30d = 3_000.0, pop30dPct = 17.6),
        )
        val flat = s(22, "Flat", listOf("Drama"), popularity = 20_000).copy(delta = StatsDeltaEntity(22, pop30d = 50.0, pop30dPct = 0.3))
        val items = Recommender(listOf(hot, rising, flat), onlyMomentum).recommend(emptyList(), emptySet()).items
        assertEquals(21, items.first().series.anilistId)
        assertTrue(items.first().reasons.any { it == "AniList popularity up 18% this month" }, items.first().reasons.toString())
        val f = items.first { it.series.anilistId == 22 }
        assertTrue(f.reasons.none { "popularity up" in it })
    }

    @Test fun sevenDayChangeIsUsedBeforeThirtyDaysExist() {
        assertEquals(700.0 * 30 / 7 / 11_000, Recommender.growth(null, 700.0, 10_000, 1000.0)!!, 1e-12)
        assertEquals(3000.0 / 11_000, Recommender.growth(3000.0, 700.0, 10_000, 1000.0)!!, 1e-12)
        assertEquals(null, Recommender.growth(null, null, 10_000, 1000.0))
    }

    @Test fun followsGrowthCanBeTheReason() {
        val onlyMomentum = RecConfig(weights = ComponentWeights(0.0, 0.0, 0.0, 0.0, 0.0, 1.0))
        val a = s(30, "Followed", listOf("Drama"), popularity = 500).copy(
            stats = SourceStats(mdFollows = 4_000), delta = StatsDeltaEntity(30, follows7d = 400.0, follows7dPct = 11.1),
        )
        val b = s(31, "Other", listOf("Drama"), popularity = 500).copy(
            stats = SourceStats(mdFollows = 4_000), delta = StatsDeltaEntity(31, follows7d = 4.0, follows7dPct = 0.1),
        )
        val top = Recommender(listOf(a, b), onlyMomentum).recommend(emptyList(), emptySet()).items.first()
        assertEquals(30, top.series.anilistId)
        assertTrue(top.reasons.contains("MangaDex follows up 11% this week"), top.reasons.toString())
    }
}
