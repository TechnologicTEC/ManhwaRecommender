package com.manhwarec.rec

import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.db.StatsDeltaEntity
import com.manhwarec.db.TriedMarkEntity
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.model.Tag
import com.manhwarec.sources.SourceStats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which Tried series come back in "Worth another try", and why. */
class RetryFinderTest {
    private val day = 86_400_000L
    private val now = 1_000 * day

    private val favTags = listOf("Murim", "Regression", "Revenge", "Martial Arts", "Sword", "Sect")

    private fun s(
        id: Int, tags: List<String>, genres: List<String> = listOf("Action"), mean: Int? = 70, pop: Int = 2000,
        mu: Double? = 7.0, votes: Int? = 100, follows: Int? = 500, chapters: Int? = null, trending: Int? = null,
        delta: StatsDeltaEntity? = null, country: String = "KR",
    ) = CatalogSeries(
        SeriesRecord(id, titles = SeriesTitles(english = "S$id"), country = country, format = "MANGA", genres = genres,
            tags = tags.map { Tag(it, 90) }, popularity = pop, meanScore = mean, chapters = chapters, status = "RELEASING", trending = trending),
        SourceStats(muBayesian = mu, muVotes = votes, mdFollows = follows), muSeriesId = null, delta = delta,
    )

    // Filler so percentiles have a pool to rank in.
    private val filler = (100 until 120).map { s(it, listOf("Office", "Workplace", "Comedy"), listOf("Romance"), delta = StatsDeltaEntity(it, pop30d = 1.0, pop30dPct = 0.05)) }
    private val fav = s(1, favTags)
    private val meh = s(2, listOf("Idol", "School"), listOf("Drama"))

    private fun item(c: CatalogSeries, status: LibraryStatus, rating: Int? = null, chaptersRead: Int = 0) =
        LibraryItem("al:${c.anilistId}", c.anilistId, c.record.displayTitle, status, rating, chaptersRead, c.record)

    private fun mark(c: CatalogSeries, daysAgo: Long, mu: Double? = c.stats?.muBayesian, mean: Int? = c.record.meanScore,
                     pop: Int? = c.record.popularity, chapters: Int? = c.record.chapters, baseline: Boolean = true) =
        TriedMarkEntity("al:${c.anilistId}", now - daysAgo * day, if (baseline) now - daysAgo * day else null,
            alMean = if (baseline) mean else null, alPopularity = if (baseline) pop else null,
            muBayesian = if (baseline) mu else null, muVotes = if (baseline) c.stats?.muVotes else null,
            mdFollows = if (baseline) c.stats?.mdFollows else null, chapters = if (baseline) chapters else null)

    private fun find(
        tried: List<Pair<CatalogSeries, TriedMarkEntity>>, extraLibrary: List<LibraryItem> = listOf(item(fav, LibraryStatus.READING, rating = 9)),
        catalog: List<CatalogSeries> = filler + fav + meh + tried.map { it.first }, snoozed: Map<Int, Long> = emptyMap(),
        never: Set<Int> = emptySet(), extraTried: List<LibraryItem> = emptyList(),
    ): RetryResult {
        val rec = Recommender(catalog.distinctBy { it.anilistId })
        val library = extraLibrary + tried.map { item(it.first, LibraryStatus.TRIED) } + extraTried
        return RetryFinder(rec).find(library, tried.associate { it.second.seriesKey to it.second }, emptySet(), snoozed, never, now, 20)
    }

    private fun RetryResult.ids() = items.map { it.series.anilistId }

    @Test fun ratedTriedSeriesComesBackAfterCoolOff() {
        val t = s(10, listOf("Idol"), mu = 8.4, votes = 60)
        val r = find(listOf(t to mark(t, daysAgo = 100)))
        val pick = r.items.single()
        assertEquals(setOf(RetrySignal.RATED), pick.signals)
        assertFalse(pick.changed)
        assertTrue(pick.reasons.any { it.startsWith("Rated 8.4 on MangaUpdates") }, "${pick.reasons}")
    }

    @Test fun ratedButRecentAndUnchangedStaysHidden() {
        val t = s(10, listOf("Idol"), mu = 8.4, votes = 60)
        assertEquals(emptyList(), find(listOf(t to mark(t, daysAgo = 10))).ids())
    }

    @Test fun recentButChangedComesBack() {
        val t = s(10, listOf("Idol"), mu = 8.3, votes = 60)
        val pick = find(listOf(t to mark(t, daysAgo = 10, mu = 7.9))).items.single()
        assertTrue(pick.changed)
        assertEquals("Now rated 8.3 on MangaUpdates (was 7.9)", pick.reasons.first())
    }

    @Test fun aniListScoreCountsAsRated() {
        val t = s(10, listOf("Idol"), mean = 84, mu = null)
        val pick = find(listOf(t to mark(t, daysAgo = 100))).items.single()
        assertEquals(setOf(RetrySignal.RATED), pick.signals)
        assertTrue("AniList score 84%" in pick.reasons, "${pick.reasons}")
    }

    @Test fun tooFewVotesIsNotRated() {
        val t = s(10, listOf("Idol"), mu = 9.0, votes = 49)
        assertEquals(emptyList(), find(listOf(t to mark(t, daysAgo = 100))).ids())
    }

    @Test fun newChaptersUseCatalogueNotUserCount() {
        val t = s(10, listOf("Idol"), chapters = 75)
        val pick = find(listOf(t to mark(t, daysAgo = 10, chapters = 50))).items.single()
        assertEquals(setOf(RetrySignal.NEW_CHAPTERS), pick.signals)
        assertTrue(pick.changed)
        assertTrue("25 new chapters since you tried it" in pick.reasons, "${pick.reasons}")
        val fewer = s(10, listOf("Idol"), chapters = 60)
        assertEquals(emptyList(), find(listOf(fewer to mark(fewer, daysAgo = 10, chapters = 50))).ids())
    }

    @Test fun ownChapterCountPlaysNoPart() {
        // You read 300 chapters by your (unreliable) count; nothing changes.
        val t = s(10, listOf("Idol"), chapters = 60)
        val rec = Recommender(filler + fav + meh + t)
        val lib = listOf(item(fav, LibraryStatus.READING, 9), item(t, LibraryStatus.TRIED, chaptersRead = 300))
        val r = RetryFinder(rec).find(lib, mapOf("al:10" to mark(t, 10, chapters = 50)), emptySet(), emptyMap(), emptySet(), now, 20)
        assertEquals(emptyList(), r.ids())
    }

    @Test fun closeToFavourite() {
        val t = s(10, favTags)
        val pick = find(listOf(t to mark(t, daysAgo = 100))).items.single()
        assertTrue(RetrySignal.CLOSE in pick.signals)
        assertTrue("Very close to S1 you rated 9" in pick.reasons, "${pick.reasons}")
    }

    @Test fun completedUnratedIsAFavourite() {
        val t = s(10, favTags)
        val pick = find(listOf(t to mark(t, 100)), extraLibrary = listOf(item(fav, LibraryStatus.COMPLETED))).items.single()
        assertTrue("Very close to S1 you finished" in pick.reasons, "${pick.reasons}")
    }

    @Test fun lowRatedIsNotAFavourite() {
        val t = s(10, favTags)
        assertEquals(emptyList(), find(listOf(t to mark(t, 100)), extraLibrary = listOf(item(fav, LibraryStatus.COMPLETED, rating = 6))).ids())
    }

    @Test fun trendingNeedsTopTenPercent() {
        val t = s(10, listOf("Idol"), pop = 5000, delta = StatsDeltaEntity(10, pop30d = 1500.0, pop30dPct = 30.0))
        val pick = find(listOf(t to mark(t, 100))).items.single()
        assertEquals(setOf(RetrySignal.TRENDING), pick.signals)
        assertTrue("AniList popularity up 30% this month" in pick.reasons, "${pick.reasons}")
    }

    @Test fun aniListTrendingAloneIsNotEnough() {
        // Top of AniList's trending number (mostly a measure of size), but not growing by our own history or MangaUpdates.
        val trendy = filler.map { it.copy(record = it.record.copy(trending = 1)) }
        val t = s(10, listOf("Idol"), trending = 500)
        assertEquals(emptyList(), find(listOf(t to mark(t, 100)), catalog = trendy + fav + meh + t).ids())
    }

    @Test fun mangaUpdatesChartClimbCountsAsTrending() {
        val t = s(10, listOf("Idol")).let { it.copy(stats = it.stats!!.copy(muRankMonth = 80, muOldRankMonth = 130)) }
        // Steady on the chart, so the climb ranks in the top of the pool.
        val climbers = filler.map { it.copy(delta = null, stats = it.stats!!.copy(muRankMonth = 300, muOldRankMonth = 300)) }
        val pick = find(listOf(t to mark(t, 100)), catalog = climbers + fav + meh + t).items.single()
        assertEquals(setOf(RetrySignal.TRENDING), pick.signals)
        assertTrue("Climbing MangaUpdates' monthly chart: #130 -> #80" in pick.reasons, "${pick.reasons}")
    }

    @Test fun growthSinceTriedIsAChange() {
        val t = s(10, listOf("Idol"), mu = 8.5, votes = 60, pop = 2500)
        val pick = find(listOf(t to mark(t, daysAgo = 10, pop = 2000))).items.single()
        assertTrue(pick.changed)
        assertEquals("AniList popularity up 25% since you tried it", pick.reasons.first())
    }

    @Test fun growthOnATinyBaseDoesntCount() {
        val t = s(10, listOf("Idol"), mu = 8.5, votes = 60, pop = 900)
        assertEquals(emptyList(), find(listOf(t to mark(t, daysAgo = 10, pop = 400))).ids())
    }

    @Test fun belowEveryBar() {
        val t = s(10, listOf("Idol"), mu = 7.0)
        assertEquals(emptyList(), find(listOf(t to mark(t, daysAgo = 400))).ids())
    }

    @Test fun snoozedHidden() {
        val t = s(10, listOf("Idol"), mu = 8.4)
        assertEquals(emptyList(), find(listOf(t to mark(t, 100)), snoozed = mapOf(10 to now - 59 * day)).ids())
    }

    @Test fun snoozeExpires() {
        val t = s(10, listOf("Idol"), mu = 8.4)
        assertEquals(listOf(10), find(listOf(t to mark(t, 100)), snoozed = mapOf(10 to now - 61 * day)).ids())
    }

    @Test fun neverHidden() {
        val t = s(10, listOf("Idol"), mu = 8.4)
        assertEquals(emptyList(), find(listOf(t to mark(t, 100)), never = setOf(10)).ids())
    }

    @Test fun nullBaselineIsNotAChange() {
        val t = s(10, listOf("Idol"), mu = 8.5)
        assertEquals(emptyList(), find(listOf(t to mark(t, daysAgo = 10, baseline = false))).ids())
    }

    @Test fun missingMangaUpdatesBaselineIsNotAChange() {
        // Baseline taken on a night MangaUpdates had no score for it; it has one now. Unknown before is not "improved".
        val t = s(10, listOf("Idol"), mu = 8.5, votes = 100)
        assertEquals(emptyList(), find(listOf(t to mark(t, daysAgo = 10, mu = null))).ids())
    }

    @Test fun missingAniListBaselineIsNotAChange() {
        val t = s(10, listOf("Idol"), mean = 84, mu = null)
        assertEquals(emptyList(), find(listOf(t to mark(t, daysAgo = 10, mean = null))).ids())
    }

    @Test fun newlyClearingTheBarIsAChange() {
        val t = s(10, listOf("Idol"), mu = 8.05)
        val pick = find(listOf(t to mark(t, daysAgo = 10, mu = 7.95))).items.single()
        assertTrue(pick.changed)
    }

    @Test fun skipsSeriesNotInCatalogue() {
        val t = s(10, listOf("Idol"), mu = 8.4)
        val muOnly = LibraryItem("mu:77", null, "MU only", LibraryStatus.TRIED, null, 0, null)
        val nonKr = s(11, listOf("Idol"), mu = 9.0, country = "CN")
        val r = find(listOf(t to mark(t, 100), nonKr to mark(nonKr, 100)), extraTried = listOf(muOnly))
        assertEquals(listOf(10), r.ids())
        assertEquals(1, r.triedInCatalogue)
    }

    @Test fun hiddenCountsSnoozedAndNever() {
        val a = s(10, listOf("Idol"), mu = 8.4)
        val b = s(11, listOf("Idol"), mu = 8.4)
        val r = find(listOf(a to mark(a, 100), b to mark(b, 100)), snoozed = mapOf(10 to now - day), never = setOf(11))
        assertEquals(emptyList(), r.ids())
        assertEquals(2, r.hidden)
    }

    @Test fun smallRiseDoesNotLeadACloseCard() {
        // Back because it's very close to a favourite; MangaUpdates went 6.0 -> 6.3 (a change, but not a rating reason).
        val t = s(10, favTags, mu = 6.3)
        val pick = find(listOf(t to mark(t, daysAgo = 10, mu = 6.0))).items.single()
        assertTrue(pick.reasons.first().startsWith("Very close to S1"), "${pick.reasons}")
        assertTrue("Now rated 6.3 on MangaUpdates (was 6.0)" in pick.reasons, "${pick.reasons}")
    }

    @Test fun aniListRatingShownWhenMangaUpdatesRoseBelowTheBar() {
        val t = s(10, listOf("Idol"), mean = 84, mu = 6.3)
        val pick = find(listOf(t to mark(t, daysAgo = 10, mu = 6.0))).items.single()
        assertEquals("AniList score 84%", pick.reasons.first())
        assertTrue("Now rated 6.3 on MangaUpdates (was 6.0)" in pick.reasons, "${pick.reasons}")
    }

    @Test fun waitingCountsCoolingOff() {
        val t = s(10, listOf("Idol"), mu = 8.4)
        val r = find(listOf(t to mark(t, daysAgo = 10)))
        assertEquals(1, r.coolingOff)
    }

    @Test fun orderedByRecommenderScore() {
        val close = s(10, favTags, mu = 8.4)
        val far = s(11, listOf("Idol"), mu = 8.4)
        assertEquals(listOf(10, 11), find(listOf(far to mark(far, 100), close to mark(close, 100))).ids())
    }

    @Test fun forYouStillExcludesTried() {
        val t = s(10, favTags, mu = 9.0)
        val rec = Recommender(filler + fav + meh + t)
        val lib = listOf(item(fav, LibraryStatus.READING, 9), item(t, LibraryStatus.TRIED))
        assertFalse(10 in rec.recommend(lib, emptySet(), limit = 100).items.map { it.series.anilistId })
        assertFalse(10 in rec.recommend(lib, emptySet(), RecFilter(genres = setOf("Action")), limit = 100).items.map { it.series.anilistId })
    }

    @Test fun triedAgoWords() {
        fun ago(days: Long) = RetryFinder.triedAgo(now - days * day, now)
        assertEquals("today", ago(0))
        assertEquals("yesterday", ago(1))
        assertEquals("12 days ago", ago(12))
        assertEquals("6 weeks ago", ago(45))
        assertEquals("4 months ago", ago(125))
        assertEquals("over a year ago", ago(400))
    }

    @Test fun onlyIdsKeepsPercentilesOfFullPool() {
        val rec = Recommender(filler + fav + meh)
        val lib = listOf(item(fav, LibraryStatus.READING, 9))
        val all = rec.recommend(lib, emptySet(), limit = 100).items.first { it.series.anilistId == 2 }
        val only = rec.recommend(lib, emptySet(), limit = 100, onlyIds = setOf(2)).items.single()
        assertEquals(all.components, only.components)
        assertEquals(all.score, only.score)
    }
}
