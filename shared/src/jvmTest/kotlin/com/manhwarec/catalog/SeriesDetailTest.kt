package com.manhwarec.catalog

import com.manhwarec.db.CatalogSeriesEntity
import com.manhwarec.db.CatalogTitleEntity
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.db.SeriesXrefEntity
import com.manhwarec.db.StatsDeltaEntity
import com.manhwarec.db.StatsLatestEntity
import com.manhwarec.db.StatsTrendEntity
import com.manhwarec.history.Day
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SeriesDetailTest {
    private val file = File.createTempFile("catalog", ".db").also { it.delete() }
    private val db = DatabaseFactory.catalog(file)
    @AfterTest fun close() { db.close(); file.delete() }

    private val record = SeriesRecord(
        7, titles = SeriesTitles(english = "Solo Leveling", romaji = "Na Honjaman Level Up", native = "나 혼자만 레벨업"),
        country = "KR", popularity = 1000,
    )

    private suspend fun fill(trends: List<StatsTrendEntity>) {
        db.catalog().replaceAll(
            series = listOf(CatalogSeriesEntity(7, "Solo Leveling", "KR", "MANGA", 1000, catalogJson.encodeToString(SeriesRecord.serializer(), record), 1)),
            titles = listOf(
                CatalogTitleEntity(7, "Solo Leveling", "solo leveling", "anilist_english"),
                CatalogTitleEntity(7, "I Level Up Alone", "i level up alone", "mu_associated"),
            ),
            xrefs = listOf(SeriesXrefEntity(7, null, 99L, null)),
            mdLinks = emptyList(),
            stats = listOf(StatsLatestEntity(7, 85, 1000, 50, 3, 8.6, 400, null, 12, null, null, 20, null, 900, null, 5000, 8.9, 1)),
            meta = emptyList(),
            deltas = listOf(StatsDeltaEntity(7, pop30d = 120.0, pop30dPct = 13.6, historyDays = 40)),
            trends = trends,
        )
    }

    @Test fun readsOneSeriesWithStatsChangesAndCharts() = runTest {
        fill(listOf(
            StatsTrendEntity(7, "mu_rank_month", "2026-12-01", "[30,null,25]"),
            StatsTrendEntity(7, "popularity", "2026-12-01", "[880,null,null,1000]"),
        ))
        val d = db.seriesDetail(7)!!
        assertEquals(8.6, d.series.stats?.muBayesian)
        assertEquals(5000, d.series.stats?.mdFollows)
        assertEquals(99L, d.series.muSeriesId)
        assertEquals(13.6, d.series.delta?.pop30dPct)
        // Every other known title once, without the one already shown as the heading.
        assertEquals(listOf("Na Honjaman Level Up", "나 혼자만 레벨업", "I Level Up Alone"), d.otherTitles)
        // AniList members first, then the chart position.
        assertEquals(listOf("popularity", "mu_rank_month"), d.trends.map { it.metric })
        val pop = d.trends.first()
        assertEquals(listOf(TrendPoint(Day.parse("2026-12-01"), 880.0), TrendPoint(Day.parse("2026-12-04"), 1000.0)), pop.points)
        assertEquals(120.0, pop.change)
        assertEquals("2026-12-04", pop.lastDate)
        assertTrue(d.trends.last().lowerIsBetter)
    }

    @Test fun recommendationLoadHasNumbersButSkipsTitlesAndLinks() = runTest {
        fill(emptyList())
        val light = db.loadForRecommendations()
        val full = db.load()
        assertEquals(full.series, light.series)
        assertEquals(8.6, light.series.getValue(7).stats?.muBayesian)
        assertEquals(13.6, light.series.getValue(7).delta?.pop30dPct)
        assertEquals(99L, light.series.getValue(7).muSeriesId)
        assertTrue(light.titles.isEmpty())
        assertEquals(listOf("Solo Leveling", "I Level Up Alone"), full.titles.getValue(7))
    }

    @Test fun unknownSeriesGivesNull() = runTest {
        fill(emptyList())
        assertNull(db.seriesDetail(8))
    }

    @Test fun chartsWithFewerThanTwoReadingsOrBrokenRowsAreLeftOut() = runTest {
        fill(listOf(
            StatsTrendEntity(7, "popularity", "2026-12-01", "[null,1000,null]"),
            StatsTrendEntity(7, "follows", "2026-12-01", "not json"),
        ))
        assertEquals(emptyList(), db.seriesDetail(7)!!.trends)
    }

    @Test fun trendGapsStayGaps() {
        val t = SeriesTrend.from(StatsTrendEntity(1, "follows", "2026-01-30", "[1.5,null,null,4]"))!!
        assertEquals(listOf(1.5, null, null, 4.0), t.values)
        assertEquals(listOf(Day.parse("2026-01-30"), Day.parse("2026-02-02")), t.points.map { it.day })
        assertEquals(2.5, t.change)
    }
}
