package com.manhwarec.history

import com.manhwarec.catalog.BuildOptions
import com.manhwarec.catalog.CatalogueBuilder
import com.manhwarec.catalog.FakeAniList
import com.manhwarec.catalog.MuScheduleOptions
import com.manhwarec.catalog.load
import com.manhwarec.catalog.rec
import com.manhwarec.db.CatalogDatabase
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.db.HistoryDatabase
import com.manhwarec.db.SnapshotEntity
import com.manhwarec.sources.MdLinkSource
import com.manhwarec.sources.MdXref
import com.manhwarec.sources.SourceStats
import com.manhwarec.sources.StatsSource
import com.manhwarec.sources.StatsTarget
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SnapshotsTest {
    private val today = Day.parse("2026-12-17")
    private fun prev(daysAgo: Int, bayes: Double?, follows: Int?) = SnapshotEntity(
        Day.iso(today - 1), 1, 70, 1000, 10, 5, bayes, 100, null, 50, null, null, 60, null, 300, 120, follows, 8.1,
        muObserved = bayes?.let { Day.iso(today - daysAgo) }, mdObserved = follows?.let { Day.iso(today - daysAgo) },
    )

    @Test fun freshNumbersWin() {
        val row = Snapshots.build(today, listOf(rec(1, "A", popularity = 1200)),
            mapOf(1 to SourceStats(muBayesian = 7.7, muRankMonth = 40)), mapOf(1 to SourceStats(mdFollows = 999)),
            mapOf(1 to prev(1, 8.0, 500))).single()
        assertEquals(1200, row.alPopularity)
        assertEquals(7.7, row.muBayesian)
        assertEquals(40, row.muRankMonth)
        assertNull(row.muOldRankMonth) // fresh MangaUpdates said nothing: not mixed with yesterday's
        assertEquals(999, row.mdFollows)
        assertEquals(Day.iso(today), row.muObserved)
        assertEquals(Day.iso(today), row.mdObserved)
    }

    @Test fun failedOrSkippedSourceIsCarriedForwardNotZeroed() {
        val row = Snapshots.build(today, listOf(rec(1, "A")), emptyMap(), emptyMap(), mapOf(1 to prev(3, 8.0, 500))).single()
        assertEquals(8.0, row.muBayesian)
        assertEquals(50, row.muRankMonth)
        assertEquals(60, row.muOldRankMonth)
        assertEquals(120, row.muLatestChapter)
        assertEquals(500, row.mdFollows)
        assertEquals(8.1, row.mdBayesian)
        // The day they were really seen is kept, so trends don't count them as new readings.
        assertEquals(Day.iso(today - 3), row.muObserved)
        assertEquals(Day.iso(today - 3), row.mdObserved)
    }

    @Test fun veryOldNumbersAreDropped() {
        val row = Snapshots.build(today, listOf(rec(1, "A")), emptyMap(), emptyMap(), mapOf(1 to prev(30, 8.0, 500))).single()
        assertNull(row.muBayesian)
        assertNull(row.mdFollows)
        assertNull(row.muObserved)
    }
}

/** The whole nightly path over several fake days: snapshots, carry-forward, changes and trends. */
class HistoryBuildTest {
    private val catalogFile = File.createTempFile("catalog", ".db").also { it.delete() }
    private val historyFile = File.createTempFile("history", ".db").also { it.delete() }
    private val catalog: CatalogDatabase = DatabaseFactory.catalog(catalogFile)
    private val history: HistoryDatabase = DatabaseFactory.history(historyFile)

    @AfterTest fun close() { catalog.close(); history.close(); catalogFile.delete(); historyFile.delete() }

    private val links = object : MdLinkSource {
        override suspend fun crawl(language: String, progress: (Int, Int?) -> Unit) = if (language != "ko") emptyList() else
            listOf(MdXref("u1", 1, null, 101L, "A", ""), MdXref("u2", 2, null, 102L, "B", ""))
    }

    private class Md(var follows: Int) : StatsSource {
        override val id = "mangadex"
        override suspend fun fetchStats(targets: List<StatsTarget>, progress: (Int, Int) -> Unit) =
            targets.filter { it.mangadexUuid != null }.associate { it.anilistId to SourceStats(mdFollows = follows, mdBayesian = 8.0) }
    }

    private class Mu(var down: Boolean = false) : StatsSource {
        override val id = "mangaupdates"
        val asked = mutableListOf<List<Int>>()
        override suspend fun fetchStats(targets: List<StatsTarget>, progress: (Int, Int) -> Unit): Map<Int, SourceStats> {
            asked += targets.map { it.anilistId }
            if (down) throw IllegalStateException("MangaUpdates is down")
            return targets.associate { it.anilistId to SourceStats(muBayesian = 7.5, muRankMonth = 10, muOldRankMonth = 25, altTitles = listOf("Alias ${it.anilistId}")) }
        }
    }

    @Test fun nightlyRunsBuildHistoryAndChanges() = runTest {
        val start = Day.parse("2026-11-01")
        val md = Md(1000)
        val mu = Mu()
        var lastReport = CatalogueBuilder(FakeAniList(emptyList(), emptyList()), links, emptyList(), catalog, history = history)
            .build(BuildOptions(today = start - 1, muSchedule = MuScheduleOptions()))
        assertEquals(0, lastReport.seriesCount)

        for (n in 0..35) {
            val day = start + n
            md.follows = 1000 + 10 * n
            mu.down = n == 35
            // Series 1 is ongoing (MangaUpdates daily); series 2 finished (weekly rotation).
            val al = FakeAniList(listOf(
                rec(1, "A", popularity = 10_000 + 100 * n).copy(status = "RELEASING"),
                rec(2, "B", popularity = 5_000).copy(status = "FINISHED"),
            ), emptyList())
            if (n == 20) continue // the job didn't run that day: a gap in history
            lastReport = CatalogueBuilder(al, links, listOf(md, mu), catalog, history = history)
                .build(BuildOptions(today = day, muSchedule = MuScheduleOptions(topN = 0)))
        }
        val today = start + 35
        assertFalse(lastReport.sourceHealth.getValue("mangaupdates"))
        assertEquals(35, lastReport.historyDays) // 36 days minus the gap

        // MangaUpdates failed today: its numbers were carried forward, not zeroed.
        val snap = history.history().snapshotsOn(Day.iso(today)).associateBy { it.anilistId }
        assertEquals(7.5, snap.getValue(1).muBayesian)
        assertEquals(Day.iso(today - 1), snap.getValue(1).muObserved)
        val run = history.history().runsOn(Day.iso(today)).single { it.source == "mangaupdates" }
        assertFalse(run.ok)
        assertTrue(run.errors!!.contains("down"))

        // Series 2 was only asked on first sight and on its rotation days.
        assertTrue(mu.asked.count { 2 in it } in 5..7, "asked ${mu.asked.count { 2 in it }} times")
        assertTrue(mu.asked.all { 1 in it })

        val loaded = catalog.load()
        val a = assertNotNull(loaded.series.getValue(1).delta)
        assertEquals(700.0, a.pop7d!!, 1e-9)
        assertEquals(3000.0, a.pop30d!!, 1e-9)
        assertEquals(3000.0 / (10_000 + 100 * 5) * 100, a.pop30dPct!!, 1e-9)
        assertEquals(70.0, a.follows7d!!, 1e-9)
        assertEquals(15, a.muRankMonthChange)
        val b = assertNotNull(loaded.series.getValue(2).delta)
        assertEquals(0.0, b.pop30d!!, 1e-9)
        // Rotated series keep MangaUpdates numbers and aliases between their lookups.
        assertEquals(7.5, loaded.series.getValue(2).stats?.muBayesian)
        assertTrue("Alias 2" in loaded.titles.getValue(2))

        val trends = catalog.catalog().trends(1).associateBy { it.metric }
        val pop = trends.getValue("popularity")
        assertEquals(Day.iso(start), pop.startDate)
        assertEquals(36, pop.pointsJson.split(',').size)
        assertTrue(pop.pointsJson.contains("null")) // the gap day
        assertTrue(trends.containsKey("follows"))
        assertTrue(trends.containsKey("mu_rank_month"))

        val meta = loaded.meta
        assertEquals("2", meta["schema_version"])
        assertEquals(Day.iso(today), meta["snapshot_date"])
    }

    @Test fun withoutHistoryThereAreNoChanges() = runTest {
        CatalogueBuilder(FakeAniList(listOf(rec(1, "A")), emptyList()), null, emptyList(), catalog).build()
        val loaded = catalog.load()
        assertNull(loaded.series.getValue(1).delta)
        assertEquals("0", loaded.meta["history_days"])
    }
}
