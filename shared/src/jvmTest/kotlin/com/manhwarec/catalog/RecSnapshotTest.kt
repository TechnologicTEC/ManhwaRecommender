package com.manhwarec.catalog

import com.manhwarec.db.StatsDeltaEntity
import com.manhwarec.model.CommunityRec
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.model.Tag
import com.manhwarec.rec.Recommender
import com.manhwarec.sources.SourceStats
import kotlinx.io.Buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RecSnapshotTest {
    private val full = CatalogSeries(
        SeriesRecord(
            anilistId = 1, idMal = 11, titles = SeriesTitles("Solo Climb", "Na Honjaman", "나 혼자만", listOf("SC", "Solo")),
            country = "KR", format = "MANGA", status = "RELEASING", chapters = null, startYear = 2020, startMonth = 3, startDay = 4,
            isAdult = false, coverUrl = "https://img/1.jpg", description = "A long synopsis the lists never show.",
            genres = listOf("Action", "Fantasy"), tags = listOf(Tag("Murim", 90), Tag("Twist", 70, spoiler = true)),
            meanScore = 81, popularity = 12345, favourites = 67, trending = 8, recommendations = listOf(CommunityRec(2, 40)),
        ),
        stats = SourceStats(muBayesian = 8.25, muVotes = 300, muRankMonth = 12, muOldRankMonth = 40, mdFollows = 9000, muLatestChapter = 150),
        muSeriesId = 98765432101L,
        delta = StatsDeltaEntity(1, pop7d = 120.0, pop7dPct = 1.5, follows30d = -3.0, muRankMonthChange = 28, historyDays = 9),
    )
    private val bare = CatalogSeries(SeriesRecord(2, titles = SeriesTitles(romaji = "Bare"), genres = listOf("Action")), null, null)
    private val catalog = LoadedCatalog(mapOf(1 to full, 2 to bare), emptyMap(), MdIndex(emptyList()), mapOf("built_at" to "1765900000000", "schema_version" to "2"))

    private fun roundTrip(expected: String? = null): LoadedCatalog? = RecSnapshot.read(RecSnapshot.write(catalog), expected)

    @Test fun keepsEverythingRecommendationsUse() {
        val back = roundTrip("1765900000000")!!
        assertEquals(catalog.meta, back.meta)
        // Synopsis and start month/day are left out on purpose; everything else comes back the same.
        assertEquals(full.copy(record = full.record.copy(description = null, startMonth = null, startDay = null)), back.series[1])
        assertEquals(bare, back.series[2])
    }

    @Test fun recommendationsAreTheSameFromTheSnapshot() {
        val back = roundTrip()!!
        val a = Recommender(catalog.series.values).recommend(emptyList(), emptySet()).items.map { it.series.anilistId to it.reasons }
        val b = Recommender(back.series.values).recommend(emptyList(), emptySet()).items.map { it.series.anilistId to it.reasons }
        assertEquals(a, b)
    }

    @Test fun aSnapshotOfAnotherCatalogueBuildIsNotUsed() {
        assertNull(roundTrip("1765999999999"))
    }

    @Test fun somethingElseIsNotMistakenForASnapshot() {
        assertNull(RecSnapshot.read(Buffer()))
        assertNull(RecSnapshot.read(Buffer().apply { writeInt(12345); writeInt(1) }))
    }
}
