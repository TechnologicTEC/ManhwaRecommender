package com.manhwarec.catalog

import com.manhwarec.db.CatalogDatabase
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.sources.AniListApi
import com.manhwarec.sources.MdLinkSource
import com.manhwarec.sources.MdXref
import com.manhwarec.sources.SourceFailedException
import com.manhwarec.sources.SourceStats
import com.manhwarec.sources.StatsSource
import com.manhwarec.sources.StatsTarget
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

fun rec(id: Int, title: String, country: String = "KR", popularity: Int = 100, genres: List<String> = listOf("Action")) =
    SeriesRecord(anilistId = id, titles = SeriesTitles(english = title), country = country, format = "MANGA",
        popularity = popularity, genres = genres)

class FakeAniList(private val popular: List<SeriesRecord>, private val newest: List<SeriesRecord>, private val byId: List<SeriesRecord> = emptyList()) : AniListApi {
    override suspend fun byIds(ids: Collection<Int>) = (popular + newest + byId).filter { it.anilistId in ids }.distinctBy { it.anilistId }
    override suspend fun byMalIds(malIds: Collection<Int>) = (popular + newest + byId).filter { it.idMal in malIds }
    override suspend fun search(query: String, limit: Int) = (popular + newest + byId).filter { it.displayTitle.contains(query, true) }
    override suspend fun krByPopularity(maxEntries: Int, progress: (Int) -> Unit) = popular
    override suspend fun krNewest(maxEntries: Int, progress: (Int) -> Unit) = newest
}

class CatalogueBuilderTest {
    private val file = File.createTempFile("catalog", ".db").also { it.delete() }
    private val db: CatalogDatabase = DatabaseFactory.catalog(file)

    @AfterTest fun close() { db.close(); file.delete() }

    @Test fun brokenStatsSourceDoesNotStopTheBuild() = runTest {
        val anilist = FakeAniList(listOf(rec(1, "A"), rec(2, "B")), listOf(rec(2, "B"), rec(3, "C")), listOf(rec(9, "Lib", country = "CN")))
        val links = object : MdLinkSource {
            override suspend fun crawlKorean(progress: (Int, Int?) -> Unit) = listOf(MdXref("u1", 1, 11, 111L, "A", ""))
        }
        val broken = object : StatsSource {
            override val id = "mangaupdates"
            override suspend fun fetchStats(targets: List<StatsTarget>, progress: (Int, Int) -> Unit): Map<Int, SourceStats> =
                throw IllegalStateException("MangaUpdates is down")
        }
        val working = object : StatsSource {
            override val id = "mangadex"
            override suspend fun fetchStats(targets: List<StatsTarget>, progress: (Int, Int) -> Unit) =
                targets.filter { it.mangadexUuid != null }.associate { it.anilistId to SourceStats(mdFollows = 500) }
        }
        val report = CatalogueBuilder(anilist, links, listOf(broken, working), db)
            .build(BuildOptions(libraryAnilistIds = setOf(9)))

        assertEquals(4, report.seriesCount)          // 1,2,3 deduplicated + library series 9
        assertEquals(3, report.koreanCount)
        assertFalse(report.sourceHealth.getValue("mangaupdates"))
        assertTrue(report.sourceHealth.getValue("mangadex"))
        val loaded = db.load()
        assertEquals(500, loaded.series.getValue(1).stats?.mdFollows)
        assertEquals(111L, loaded.series.getValue(1).muSeriesId)
        assertEquals(setOf(1), loaded.md.alByMu.getValue(111L))
    }

    @Test fun aSourceThatStopsPartwayKeepsWhatItFetchedAndIsMarkedFailed() = runTest {
        val anilist = FakeAniList(listOf(rec(1, "A"), rec(2, "B")), emptyList())
        val links = object : MdLinkSource {
            override suspend fun crawlKorean(progress: (Int, Int?) -> Unit) =
                listOf(MdXref("u1", 1, null, 111L, "A", ""), MdXref("u2", 2, null, 222L, "B", ""))
        }
        val stopped = object : StatsSource {
            override val id = "mangaupdates"
            override suspend fun fetchStats(targets: List<StatsTarget>, progress: (Int, Int) -> Unit): Map<Int, SourceStats> =
                throw SourceFailedException("MangaUpdates stopped answering", mapOf(1 to SourceStats(muBayesian = 8.1)))
        }
        val report = CatalogueBuilder(anilist, links, listOf(stopped), db).build()

        assertFalse(report.sourceHealth.getValue("mangaupdates"))
        val run = report.runs.single { it.source == "mangaupdates" }
        assertFalse(run.ok)
        assertEquals(1, run.items)
        val loaded = db.load()
        assertEquals(8.1, loaded.series.getValue(1).stats?.muBayesian)
        assertEquals(null, loaded.series.getValue(2).stats?.muBayesian)
    }

    @Test fun rebuildReplacesEverything() = runTest {
        CatalogueBuilder(FakeAniList(listOf(rec(1, "A")), emptyList()), null, emptyList(), db).build()
        CatalogueBuilder(FakeAniList(listOf(rec(2, "B")), emptyList()), null, emptyList(), db).build()
        assertEquals(setOf(2), db.load().series.keys)
    }
}
