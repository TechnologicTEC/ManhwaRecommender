package com.manhwarec.resolve

import com.manhwarec.catalog.FakeAniList
import com.manhwarec.catalog.MdIndex
import com.manhwarec.db.MdLinkEntity
import com.manhwarec.importer.CsvRow
import com.manhwarec.matching.TitleIndex
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.sources.MuSeries
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class IdResolverTest {
    private fun rec(id: Int, title: String, mal: Int? = null) =
        SeriesRecord(anilistId = id, idMal = mal, titles = SeriesTitles(english = title), country = "KR", format = "MANGA")

    private fun mu(id: Long, title: String, vararg assoc: String) =
        MuSeries(id, title, assoc.toList(), "Manhwa", null, null, null, null, null, null, null, null, null, null, null)

    private fun row(title: String, folder: String = "Reading", al: Int? = null, mal: Int? = null, muSlug: String? = null) =
        CsvRow(2, title, 0, folder,
            mal?.let { "https://myanimelist.net/manga/$it" } ?: "",
            al?.let { "https://anilist.co/manga/$it" } ?: "",
            muSlug?.let { "https://mangaupdates.com/series/$it" } ?: "")

    private val alpha = rec(1, "Alpha Knight", mal = 101)
    private val beta = rec(2, "Beta Mage", mal = 202)
    private val anilist = FakeAniList(emptyList(), emptyList(), listOf(alpha, beta))
    private val muAlpha = mu("aaa".toLong(36), "Alpha Knight", "Alpha no Kishi")

    private fun resolver(md: List<MdLinkEntity> = emptyList(), titles: Map<String, List<String>> = emptyMap()) =
        IdResolver(anilist, { id -> if (id == muAlpha.seriesId) muAlpha else null }, MdIndex(md), TitleIndex(titles))

    @Test fun consistentLinksResolve() = runTest {
        val r = resolver().resolve(listOf(row("Alpha Knight", al = 1, mal = 101, muSlug = "aaa"))).single()
        val res = assertIs<Resolution.Resolved>(r.resolution)
        assertEquals(1, res.record.anilistId)
        assertEquals(ResolvedVia.LINK, res.via)
    }

    @Test fun malDisagreementIsAConflict() = runTest {
        val r = resolver().resolve(listOf(row("Alpha Knight", al = 1, mal = 202))).single()
        assertEquals(ReviewReason.CONFLICT, assertIs<Resolution.NeedsReview>(r.resolution).reason)
    }

    @Test fun mangaDexDisagreementIsAConflict() = runTest {
        val md = listOf(MdLinkEntity("u", 2, 202, muAlpha.seriesId, "Beta Mage"))
        val r = resolver(md).resolve(listOf(row("Alpha Knight", al = 1, muSlug = "aaa"))).single()
        val review = assertIs<Resolution.NeedsReview>(r.resolution)
        assertEquals(ReviewReason.CONFLICT, review.reason)
        assertEquals(setOf(1, 2, null), review.candidates.map { it.anilistId }.toSet())
    }

    @Test fun aTitleMatchIsNotAcceptedWhenTheRowsMalLinkSaysOtherwise() = runTest {
        // MAL 999 isn't on AniList, so the row falls through to a title match: Alpha Knight is MAL 101.
        val r = resolver().resolve(listOf(row("Alpha Knight", mal = 999))).single()
        val review = assertIs<Resolution.NeedsReview>(r.resolution)
        assertEquals(ReviewReason.CONFLICT, review.reason)
        assertEquals(1, review.candidates.first().anilistId)
    }

    @Test fun aMangaDexMappingIsNotAcceptedWhenTheRowsMalLinkSaysOtherwise() = runTest {
        val md = listOf(MdLinkEntity("u", 1, null, muAlpha.seriesId, "Alpha Knight"))
        val r = resolver(md).resolve(listOf(row("Alpha Knight", mal = 999, muSlug = "aaa"))).single()
        assertEquals(ReviewReason.CONFLICT, assertIs<Resolution.NeedsReview>(r.resolution).reason)
    }

    @Test fun aTitleMatchWithoutContradictingLinksIsStillAccepted() = runTest {
        val md = listOf(MdLinkEntity("u", 1, null, muAlpha.seriesId, "Alpha Knight"))
        val r = resolver(md).resolve(listOf(row("Alpha Knight", muSlug = "aaa"))).single()
        assertEquals(ResolvedVia.VIA_MANGADEX, assertIs<Resolution.Resolved>(r.resolution).via)
        val fuzzy = resolver().resolve(listOf(row("Alpha Knight"))).single()
        assertEquals(ResolvedVia.FUZZY, assertIs<Resolution.Resolved>(fuzzy.resolution).via)
    }

    @Test fun mismatchedTitlesAcrossSitesIsAConflict() = runTest {
        val r = resolver().resolve(listOf(row("Beta Mage", al = 2, muSlug = "aaa"))).single()
        assertEquals(ReviewReason.CONFLICT, assertIs<Resolution.NeedsReview>(r.resolution).reason)
    }

    @Test fun malOnlyResolvesViaMal() = runTest {
        val res = assertIs<Resolution.Resolved>(resolver().resolve(listOf(row("whatever", mal = 202))).single().resolution)
        assertEquals(2, res.record.anilistId)
        assertEquals(ResolvedVia.VIA_MAL, res.via)
    }

    @Test fun muOnlyResolvesViaMangaDex() = runTest {
        val md = listOf(MdLinkEntity("u", 1, 101, muAlpha.seriesId, "Alpha Knight"))
        val res = assertIs<Resolution.Resolved>(resolver(md).resolve(listOf(row("Alpha Knight", muSlug = "aaa"))).single().resolution)
        assertEquals(ResolvedVia.VIA_MANGADEX, res.via)
    }

    @Test fun noLinksExactUniqueTitleIsAccepted() = runTest {
        val titles = mapOf("al:1" to listOf("Alpha Knight"), "al:2" to listOf("Beta Mage"))
        val res = assertIs<Resolution.Resolved>(resolver(titles = titles).resolve(listOf(row("Alpha Knight"))).single().resolution)
        assertEquals(ResolvedVia.FUZZY, res.via)
        assertEquals(1, res.record.anilistId)
    }

    @Test fun noLinksAmbiguousTitleGoesToReview() = runTest {
        val titles = mapOf("al:1" to listOf("Alpha Knight"), "al:2" to listOf("The Alpha Knight"))
        val r = resolver(titles = titles).resolve(listOf(row("Alpha Knight"))).single()
        assertEquals(ReviewReason.NO_LINKS, assertIs<Resolution.NeedsReview>(r.resolution).reason)
    }

    // --- manhwa first on a tie ---

    private fun twin(id: Int, country: String?, format: String = "MANGA") =
        SeriesRecord(anilistId = id, titles = SeriesTitles(english = "The Twin Blade"), country = country, format = format)
    private val twinTitles = mapOf("al:51" to listOf("The Twin Blade"), "al:50" to listOf("The Twin Blade"))
    /** Series 50 and 51 share a title; [c50]/[c51] are their countries as AniList reports them. */
    private fun twinResolver(
        c50: String?, c51: String?, titles: Map<String, List<String>> = twinTitles, countries: Map<Int, String> = emptyMap(),
        inLibrary: Set<Int> = emptySet(), format50: String = "MANGA",
    ) = IdResolver(
        FakeAniList(emptyList(), emptyList(), listOf(twin(50, c50, format50), twin(51, c51))), { null }, MdIndex(emptyList()), TitleIndex(titles),
        countries = countries, inLibrary = inLibrary,
    )

    @Test fun aManhwaWinsAnExactTieWithAManga() = runTest {
        val res = assertIs<Resolution.Resolved>(twinResolver("KR", "JP").resolve(listOf(row("The Twin Blade"))).single().resolution)
        assertEquals(50, res.record.anilistId)
        assertEquals(ResolvedVia.FUZZY, res.via)
    }

    @Test fun theCatalogueCountryIsUsedWhenAniListGaveNone() = runTest {
        val res = twinResolver(null, null, countries = mapOf(50 to "KR", 51 to "JP")).resolve(listOf(row("The Twin Blade"))).single().resolution
        assertEquals(50, assertIs<Resolution.Resolved>(res).record.anilistId)
    }

    @Test fun aTieIsStillAQuestionWhenACountryIsUnknownOrNeitherOrBothAreManhwa() = runTest {
        for ((c50, c51) in listOf("KR" to null, "KR" to "KR", "JP" to "JP", "JP" to "CN", null to null)) {
            val r = twinResolver(c50, c51).resolve(listOf(row("The Twin Blade"))).single()
            assertEquals(ReviewReason.NO_LINKS, assertIs<Resolution.NeedsReview>(r.resolution).reason, "countries $c50 / $c51")
        }
    }

    @Test fun aTieIsNotSettledWhenOneOfTheTwoIsAlreadyInTheLibrary() = runTest {
        // The row may well be the manga you already have: ask.
        for (owned in listOf(setOf(51), setOf(50))) {
            val r = twinResolver("KR", "JP", inLibrary = owned).resolve(listOf(row("The Twin Blade"))).single()
            assertIs<Resolution.NeedsReview>(r.resolution, "in library: $owned")
        }
    }

    @Test fun aTieIsNotSettledWhenAnotherRowOfTheSameFileIsTheManhwa() = runTest {
        // A first import: the manhwa row has its AniList link, the link-less row with the same title is the manga.
        for (rows in listOf(
            listOf(row("The Twin Blade", al = 50), row("The Twin Blade", folder = "Dropped")),
            listOf(row("The Twin Blade", folder = "Dropped"), row("The Twin Blade", al = 50)),
        )) {
            val out = twinResolver("KR", "JP").resolve(rows)
            val linked = out.single { it.links.al == 50 }
            val bare = out.single { it.links.al == null }
            assertEquals(50, assertIs<Resolution.Resolved>(linked.resolution).record.anilistId)
            val review = assertIs<Resolution.NeedsReview>(bare.resolution)
            assertEquals(ReviewReason.NO_LINKS, review.reason)
            assertEquals(setOf(50, 51), review.candidates.mapNotNull { it.anilistId }.toSet())
        }
    }

    @Test fun aKoreanOneShotIsNotTheManhwa() = runTest {
        val r = twinResolver("KR", "JP", format50 = "ONE_SHOT").resolve(listOf(row("The Twin Blade"))).single()
        assertIs<Resolution.NeedsReview>(r.resolution)
    }

    @Test fun aRowWithALinkNeverGetsTheTieBreak() = runTest {
        // A MangaUpdates link that neither site pairing can place: the title alone must not decide.
        val r = twinResolver("KR", "JP").resolve(listOf(row("The Twin Blade", muSlug = "zzz"))).single()
        assertIs<Resolution.NeedsReview>(r.resolution)
    }

    @Test fun aManhwaThatOnlyComesCloseDoesNotBeatABetterMangaMatch() = runTest {
        // The manga is the exact title; the manhwa is one letter off, too close to call: ask, as before.
        val long = "The Legendary Twin Blade Master"
        val titles = mapOf("al:51" to listOf(long), "al:50" to listOf(long + "s"))
        val r = twinResolver("KR", "JP", titles).resolve(listOf(row(long))).single()
        assertEquals(ReviewReason.NO_LINKS, assertIs<Resolution.NeedsReview>(r.resolution).reason)
        // And a manga that is clearly the better match is simply the match.
        val clear = mapOf("al:51" to listOf("The Twin Blade"), "al:50" to listOf("The Twin Blades"))
        val res = twinResolver("KR", "JP", clear).resolve(listOf(row("The Twin Blade"))).single().resolution
        assertEquals(51, assertIs<Resolution.Resolved>(res).record.anilistId)
    }

    @Test fun unknownStatusGoesToReview() = runTest {
        val r = resolver().resolve(listOf(row("Alpha Knight", folder = "Favourite", al = 1))).single()
        val review = assertIs<Resolution.NeedsReview>(r.resolution)
        assertEquals(ReviewReason.UNKNOWN_STATUS, review.reason)
        // the series itself was found, so a re-import can merge it without asking when it's already in the library
        assertEquals(1, review.statusOnly?.record?.anilistId)
    }

    @Test fun duplicateRowGoesToReview() = runTest {
        val rows = listOf(row("Alpha Knight", al = 1), row("Alpha Knight again", al = 1).copy(line = 3))
        val out = resolver().resolve(rows)
        assertIs<Resolution.Resolved>(out[0].resolution)
        assertEquals(ReviewReason.DUPLICATE, assertIs<Resolution.NeedsReview>(out[1].resolution).reason)
    }

    @Test fun sameTitleDifferentYearIsNotAutoAccepted() = runTest {
        val old = SeriesRecord(anilistId = 5, titles = SeriesTitles(english = "Old Saga"), country = "CN", format = "MANGA", startYear = 2019)
        val r = IdResolver(FakeAniList(emptyList(), emptyList(), listOf(old)), { null }, MdIndex(emptyList()), TitleIndex(emptyMap()))
            .resolve(listOf(row("Old Saga (2025)"))).single()
        val review = assertIs<Resolution.NeedsReview>(r.resolution)
        assertEquals(5, review.candidates.first().anilistId)
    }

    @Test fun mangaUpdatesOnlyMatchesAreOffered() = runTest {
        val hit = com.manhwarec.sources.MuSearchHit(777L, "Lonely Hunter", "Manhwa", 2023)
        val r = IdResolver(anilist, { null }, MdIndex(emptyList()), TitleIndex(emptyMap()), muSearch = { listOf(hit) })
            .resolve(listOf(row("Lonely Hunter"))).single()
        val review = assertIs<Resolution.NeedsReview>(r.resolution)
        assertEquals(ReviewReason.NOT_ON_ANILIST, review.reason)
        assertEquals(777L, review.candidates.single().muSeriesId)
    }
}
