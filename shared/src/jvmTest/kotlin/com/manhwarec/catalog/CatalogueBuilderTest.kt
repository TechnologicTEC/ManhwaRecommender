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
    /** The list requests in the order they were made, e.g. "popular KR". */
    val calls = mutableListOf<String>()
    /** Countries whose list requests fail. */
    var failing: Set<String> = emptySet()
    override suspend fun byPopularity(country: String, maxEntries: Int, comicsOnly: Boolean, progress: (Int) -> Unit): List<SeriesRecord> {
        calls += "popular $country"
        check(country !in failing) { "AniList is down for $country" }
        return if (maxEntries <= 0) emptyList() else popular.filter { it.country == country && (!comicsOnly || it.format == "MANGA") }
    }
    override suspend fun newest(country: String, maxEntries: Int, comicsOnly: Boolean, progress: (Int) -> Unit): List<SeriesRecord> {
        calls += "newest $country"
        check(country !in failing) { "AniList is down for $country" }
        return if (maxEntries <= 0) emptyList() else newest.filter { it.country == country && (!comicsOnly || it.format == "MANGA") }
    }
}

class CatalogueBuilderTest {
    private val file = File.createTempFile("catalog", ".db").also { it.delete() }
    private val db: CatalogDatabase = DatabaseFactory.catalog(file)

    @AfterTest fun close() { db.close(); file.delete() }

    @Test fun brokenStatsSourceDoesNotStopTheBuild() = runTest {
        val anilist = FakeAniList(listOf(rec(1, "A"), rec(2, "B")), listOf(rec(2, "B"), rec(3, "C")), listOf(rec(9, "Lib", country = "CN")))
        val links = object : MdLinkSource {
            override suspend fun crawl(language: String, progress: (Int, Int?) -> Unit) = if (language != "ko") emptyList() else listOf(MdXref("u1", 1, 11, 111L, "A", ""))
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
            override suspend fun crawl(language: String, progress: (Int, Int?) -> Unit) = if (language != "ko") emptyList() else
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

    private fun mdStats() = object : StatsSource {
        override val id = "mangadex"
        override suspend fun fetchStats(targets: List<StatsTarget>, progress: (Int, Int) -> Unit) =
            targets.filter { it.mangadexUuid != null }.associate { it.anilistId to SourceStats(mdFollows = 500) }
    }

    @Test fun mangaIsFetchedAfterManhwaAndCounted() = runTest {
        val anilist = FakeAniList(
            listOf(rec(1, "Manhwa A"), rec(20, "Manga A", country = "JP")),
            listOf(rec(2, "Manhwa B"), rec(21, "Manga B", country = "JP")),
        )
        val links = object : MdLinkSource {
            override suspend fun crawl(language: String, progress: (Int, Int?) -> Unit) = when (language) {
                "ko" -> listOf(MdXref("k1", 1, null, 111L, "Manhwa A", ""))
                // Only links for manga in this catalogue are kept: not an unlinked entry, not a manga it doesn't hold.
                else -> listOf(MdXref("j1", 20, null, 222L, "Manga A", ""), MdXref("j2", null, null, null, "Unlinked", ""),
                    MdXref("j3", 777, null, 333L, "Manga the catalogue doesn't hold", ""))
            }
        }
        val report = CatalogueBuilder(anilist, links, listOf(mdStats()), db).build()

        assertEquals(listOf("popular KR", "newest KR", "popular JP", "newest JP"), anilist.calls)
        assertEquals(4, report.seriesCount)
        assertEquals(2, report.koreanCount)
        assertEquals(2, report.mangaCount)
        assertTrue(report.sourceHealth.getValue("mangadex-links-manga"))
        val loaded = db.load()
        assertEquals("JP", loaded.series.getValue(20).record.country)
        assertEquals(222L, loaded.series.getValue(20).muSeriesId)
        assertEquals(500, loaded.series.getValue(20).stats?.mdFollows)
        assertEquals(setOf(1), loaded.md.alByMu.getValue(111L))
        assertEquals(2, db.catalog().mdLinks().size)
    }

    @Test fun failingMangaListsStillBuildTheManhwaCatalogue() = runTest {
        val anilist = FakeAniList(listOf(rec(1, "Manhwa A"), rec(20, "Manga A", country = "JP")), emptyList()).apply { failing = setOf("JP") }
        val crawled = mutableListOf<String>()
        val links = object : MdLinkSource {
            override suspend fun crawl(language: String, progress: (Int, Int?) -> Unit): List<MdXref> {
                crawled += language
                return if (language == "ko") listOf(MdXref("k1", 1, null, 111L, "Manhwa A", "")) else emptyList()
            }
        }
        val report = CatalogueBuilder(anilist, links, emptyList(), db).build()
        assertTrue(report.sourceHealth.getValue("anilist"))
        assertFalse(report.sourceHealth.getValue("anilist-manga"))
        assertEquals(setOf(1), db.load().series.keys)
        assertEquals(0, report.mangaCount)
        // No manga tonight, so nothing Japanese is crawled either.
        assertEquals(listOf("ko"), crawled)
        assertEquals(111L, db.load().series.getValue(1).muSeriesId)
    }

    @Test fun aFailingManhwaListStillStopsTheBuild() = runTest {
        val anilist = FakeAniList(listOf(rec(1, "Manhwa A")), emptyList()).apply { failing = setOf("KR") }
        var failed = false
        try { CatalogueBuilder(anilist, null, emptyList(), db).build() } catch (e: IllegalStateException) { failed = true }
        assertTrue(failed)
    }

    @Test fun aManhwaRecordIsNeverReplacedByAMangaOne() = runTest {
        // AniList would never list one ID under two countries; if it did, the manhwa record is the one kept.
        val anilist = FakeAniList(listOf(rec(1, "Manhwa A"), rec(1, "Manga with the same ID", country = "JP")), emptyList())
        CatalogueBuilder(anilist, null, emptyList(), db).build()
        assertEquals("KR", db.load().series.getValue(1).record.country)
    }

    @Test fun japaneseNovelsAreLeftOutButKoreanOnesStayAsBefore() = runTest {
        val krNovel = rec(3, "Manhwa Novel").copy(format = "NOVEL")
        val jpNovel = rec(22, "Light Novel", country = "JP").copy(format = "NOVEL")
        val anilist = FakeAniList(listOf(rec(1, "Manhwa A"), krNovel, rec(20, "Manga A", country = "JP"), jpNovel), emptyList())
        CatalogueBuilder(anilist, null, emptyList(), db).build()
        assertEquals(setOf(1, 3, 20), db.load().series.keys)
    }

    @Test fun noMangaWhenBothMangaCountsAreZero() = runTest {
        val anilist = FakeAniList(listOf(rec(1, "Manhwa A"), rec(20, "Manga A", country = "JP")), emptyList())
        val crawled = mutableListOf<String>()
        val links = object : MdLinkSource {
            override suspend fun crawl(language: String, progress: (Int, Int?) -> Unit): List<MdXref> { crawled += language; return emptyList() }
        }
        val report = CatalogueBuilder(anilist, links, emptyList(), db).build(BuildOptions(mangaPopular = 0, mangaNewest = 0))
        assertEquals(setOf(1), db.load().series.keys)
        assertEquals(0, report.mangaCount)
        assertEquals(listOf("ko"), crawled)
    }

    @Test fun failedMangaLinksKeepTheKoreanOnes() = runTest {
        val anilist = FakeAniList(listOf(rec(1, "Manhwa A"), rec(20, "Manga A", country = "JP")), emptyList())
        val links = object : MdLinkSource {
            override suspend fun crawl(language: String, progress: (Int, Int?) -> Unit) =
                if (language == "ko") listOf(MdXref("k1", 1, null, 111L, "Manhwa A", "")) else throw IllegalStateException("MangaDex stopped")
        }
        val report = CatalogueBuilder(anilist, links, emptyList(), db).build()
        assertTrue(report.sourceHealth.getValue("mangadex-links"))
        assertFalse(report.sourceHealth.getValue("mangadex-links-manga"))
        assertEquals(111L, db.load().series.getValue(1).muSeriesId)
        assertEquals(2, report.seriesCount)
    }

    @Test fun aJapaneseCrawlThatStopsShortIsAFailure() = runTest {
        val anilist = FakeAniList(listOf(rec(1, "Manhwa A"), rec(20, "Manga A", country = "JP")), emptyList())
        val links = object : MdLinkSource {
            override suspend fun crawl(language: String, progress: (Int, Int?) -> Unit): List<MdXref> {
                if (language == "ko") return listOf(MdXref("k1", 1, null, 111L, "Manhwa A", ""))
                progress(1, 500) // MangaDex says 500, the crawl ends with 1
                return listOf(MdXref("j1", 20, null, 222L, "Manga A", ""))
            }
        }
        val report = CatalogueBuilder(anilist, links, emptyList(), db).build()
        assertFalse(report.sourceHealth.getValue("mangadex-links-manga"))
        assertTrue(report.sourceHealth.getValue("mangadex-links"))
        assertEquals(listOf("k1"), db.catalog().mdLinks().map { it.mangadexUuid })
    }

    @Test fun failedKoreanLinksPublishAnEmptyTableAsBefore() = runTest {
        // An empty table is what makes the app and the CLI fetch the Korean links themselves for an import.
        val anilist = FakeAniList(listOf(rec(1, "Manhwa A"), rec(20, "Manga A", country = "JP")), emptyList())
        val crawled = mutableListOf<String>()
        val links = object : MdLinkSource {
            override suspend fun crawl(language: String, progress: (Int, Int?) -> Unit): List<MdXref> {
                crawled += language
                if (language == "ko") throw IllegalStateException("MangaDex stopped")
                return listOf(MdXref("j1", 20, null, 222L, "Manga A", ""))
            }
        }
        val report = CatalogueBuilder(anilist, links, emptyList(), db).build()
        assertFalse(report.sourceHealth.getValue("mangadex-links"))
        assertEquals(listOf("ko"), crawled)
        assertTrue(db.catalog().mdLinks().isEmpty())
    }

    @Test fun aManhwaIsMappedFromTheKoreanLinksOnly() = runTest {
        // A Japanese MangaDex entry that also points at the manhwa must not make its MangaUpdates ID ambiguous.
        val anilist = FakeAniList(listOf(rec(1, "Manhwa A"), rec(20, "Manga A", country = "JP")), emptyList())
        val links = object : MdLinkSource {
            override suspend fun crawl(language: String, progress: (Int, Int?) -> Unit) = when (language) {
                "ko" -> listOf(MdXref("k1", 1, 11, 111L, "Manhwa A", ""))
                else -> listOf(MdXref("j9", 1, 99, 999L, "Manhwa A (JP edition)", ""), MdXref("j1", 20, null, 222L, "Manga A", ""))
            }
        }
        CatalogueBuilder(anilist, links, emptyList(), db).build()
        val loaded = db.load()
        assertEquals(111L, loaded.series.getValue(1).muSeriesId)
        assertEquals(222L, loaded.series.getValue(20).muSeriesId)
        val x = db.catalog().xrefs().single { it.anilistId == 1 }
        assertEquals(11, x.malId)
        assertEquals("k1", x.mangadexUuid)
    }

    @Test fun mangaUpdatesBudgetGoesToManhwaFirst() = runTest {
        // Five of each, all never fetched, and only six requests tonight: all five manhwa, one manga.
        val manhwa = (1..5).map { rec(it, "Manhwa $it") }
        val manga = (21..25).map { rec(it, "Manga $it", country = "JP", popularity = 9_999) }
        val links = object : MdLinkSource {
            override suspend fun crawl(language: String, progress: (Int, Int?) -> Unit) =
                (if (language == "ko") manhwa else manga).map { MdXref("u${it.anilistId}", it.anilistId, null, 1000L + it.anilistId, it.displayTitle, "") }
        }
        var asked = emptyList<Int>()
        val mu = object : StatsSource {
            override val id = "mangaupdates"
            override suspend fun fetchStats(targets: List<StatsTarget>, progress: (Int, Int) -> Unit): Map<Int, SourceStats> {
                asked = targets.map { it.anilistId }
                return emptyMap()
            }
        }
        val report = CatalogueBuilder(FakeAniList(manhwa + manga, emptyList()), links, listOf(mu), db)
            .build(BuildOptions(muSchedule = MuScheduleOptions(topN = 0, maxPerRun = 6)))

        assertEquals(setOf(1, 2, 3, 4, 5), asked.filter { it < 20 }.toSet())
        assertEquals(1, asked.count { it > 20 })
        assertEquals(0, report.muPlan?.dropped)
        assertEquals(4, report.muPlanManga?.dropped)
    }

    @Test fun rebuildReplacesEverything() = runTest {
        CatalogueBuilder(FakeAniList(listOf(rec(1, "A")), emptyList()), null, emptyList(), db).build()
        CatalogueBuilder(FakeAniList(listOf(rec(2, "B")), emptyList()), null, emptyList(), db).build()
        assertEquals(setOf(2), db.load().series.keys)
    }
}
