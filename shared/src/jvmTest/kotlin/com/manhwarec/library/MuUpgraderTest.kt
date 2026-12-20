package com.manhwarec.library

import com.manhwarec.catalog.FakeAniList
import com.manhwarec.catalog.MdIndex
import com.manhwarec.catalog.catalogJson
import com.manhwarec.db.CatalogSeriesEntity
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.db.LibraryEntryEntity
import com.manhwarec.db.MdLinkEntity
import com.manhwarec.db.SeriesXrefEntity
import com.manhwarec.importer.CsvRow
import com.manhwarec.matching.TitleIndex
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.resolve.IdResolver
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MuUpgraderTest {
    private val file = File.createTempFile("user", ".db").also { it.delete() }
    private val db = DatabaseFactory.user(file)
    private val catFile = File.createTempFile("catalog", ".db").also { it.delete() }
    private val catalog by lazy { DatabaseFactory.catalog(catFile) }
    @AfterTest fun close() { db.close(); file.delete(); runCatching { catalog.close() }; catFile.delete() }

    /** The import itself uses the real time; your later edits happen after it. */
    private val base = System.currentTimeMillis() + 60_000
    private var clock = base
    private val hunter = SeriesRecord(7, titles = SeriesTitles(english = "Lonely Hunter", romaji = "Godokhan Sanyangkkun"), country = "KR", idMal = 70)
    private val other = SeriesRecord(8, titles = SeriesTitles(english = "Something Else Entirely"), country = "KR")

    /** The AniList the import sees; [withHunter] = false is AniList before it added the series (or while unreachable). */
    private fun anilist(withHunter: Boolean) = FakeAniList(emptyList(), emptyList(), if (withHunter) listOf(hunter) else emptyList())
    private suspend fun import(row: CsvRow, withHunter: Boolean) =
        ImportService(db).import(listOf(row), "a.csv", "h", IdResolver(anilist(withHunter), { null }, MdIndex(emptyList()), TitleIndex(emptyMap()), db.manualChoices()))
    private val row = CsvRow(2, "Lonely Hunter", 4, "Reading", "", "", "")

    /** Imports the row while AniList doesn't have it, keeps it as MangaUpdates-only, then you rate and edit it. */
    private suspend fun keptAsMangaUpdatesOnly() {
        assertEquals(1, import(row, withHunter = false).review)
        val reviews = ReviewService(db, { null }, { null })
        reviews.apply(reviews.open().single(), ReviewChoice.KeepMangaUpdatesOnly(555))
        clock = base + 2_000
        LibraryEditor(db) { clock }.update("mu:555", LibraryStatus.COMPLETED, 40, 9)
    }

    private val upgrader get() = MuUpgrader(db) { clock }

    @Test fun movesTheEntryToItsAniListKeyKeepingWhatYouSet() = runTest {
        keptAsMangaUpdatesOnly()
        val before = db.library().get("mu:555")!!
        clock = base + 3_000

        val done = upgrader.upgrade(mapOf(555L to listOf(hunter)))

        assertEquals(listOf(MuUpgrade("mu:555", "al:7", "Lonely Hunter", merged = false)), done)
        val lib = db.library()
        assertNull(lib.get("mu:555"))
        val e = lib.get("al:7")!!
        assertEquals(before.copy(seriesKey = "al:7", anilistId = 7, muSeriesId = 555), e)
        assertEquals(LibraryStatus.COMPLETED.name, e.status)
        assertEquals(9, e.rating)
        assertEquals(40, e.chaptersRead)
        // IDs, titles (including MangaFire's) and AniList metadata now belong to the AniList key.
        assertNull(lib.ids("mu:555"))
        assertEquals("manual", lib.ids("al:7")!!.resolvedBy)
        assertEquals(555L, lib.ids("al:7")!!.muSeriesId)
        assertEquals(70, lib.ids("al:7")!!.malId)
        assertTrue(lib.allTitles().none { it.seriesKey == "mu:555" })
        val titles = lib.allTitles().filter { it.seriesKey == "al:7" }
        assertTrue(titles.any { it.source == "mangafire" && it.title == "Lonely Hunter" })
        assertEquals(listOf("Lonely Hunter"), titles.filter { it.isDisplay }.map { it.title }.distinct())
        assertTrue(lib.allMeta().any { it.seriesKey == "al:7" })
        // Nothing left to do the second time.
        assertEquals(emptyList(), upgrader.upgrade(mapOf(555L to listOf(hunter))))
    }

    @Test fun movesTheTriedDateToo() = runTest {
        keptAsMangaUpdatesOnly()
        clock = base + 2_500
        LibraryEditor(db) { clock }.setStatus("mu:555", LibraryStatus.TRIED)
        clock = base + 3_000
        upgrader.upgrade(mapOf(555L to listOf(hunter)))
        val marks = db.library().triedMarks()
        assertEquals(listOf("al:7"), marks.map { it.seriesKey })
        assertEquals(base + 2_500, marks.single().triedAt)
    }

    @Test fun aReimportLandsOnTheAniListEntryAndNeverRecreatesTheOldOne() = runTest {
        keptAsMangaUpdatesOnly()
        upgrader.upgrade(mapOf(555L to listOf(hunter)))

        // AniList knows the series: your earlier answer now points at it.
        val same = import(row.copy(chapters = 50), withHunter = true)
        assertEquals(0, same.review)
        assertEquals(1, same.raised)
        // AniList unreachable this time: the row still merges into the AniList entry.
        val offline = import(row.copy(chapters = 60), withHunter = false)
        assertEquals(0, offline.review)
        assertEquals(1, offline.raised)

        val lib = db.library()
        assertEquals(listOf("al:7"), lib.all().map { it.seriesKey })
        assertEquals(60, lib.get("al:7")!!.chaptersRead)
        assertEquals(LibraryStatus.COMPLETED.name, lib.get("al:7")!!.status)
        assertEquals(9, lib.get("al:7")!!.rating)
    }

    @Test fun combinesWithTheAniListCopyWhenBothAreInTheLibrary() = runTest {
        keptAsMangaUpdatesOnly()
        val keptSince = db.library().get("mu:555")!!.addedAt
        clock = base + 5_000
        // Later you added the AniList copy from a recommendation, not noticing it was the same series.
        RecFeedback(db) { clock }.addFromRecommendation(hunter, null, LibraryStatus.PLAN_TO_READ)

        val done = upgrader.upgrade(mapOf(555L to listOf(hunter)))

        assertEquals(true, done.single().merged)
        val lib = db.library()
        assertEquals(listOf("al:7"), lib.all().map { it.seriesKey })
        val e = lib.get("al:7")!!
        assertEquals(LibraryStatus.COMPLETED.name, e.status) // Plan to Read doesn't replace what you read
        assertEquals(9, e.rating)
        assertEquals(40, e.chaptersRead)
        assertEquals(keptSince, e.addedAt)
        assertEquals(base + 5_000, e.updatedAt)
        assertTrue(lib.feedback().any { it.seriesKey == "al:7" && it.kind == FeedbackKind.ADDED_FROM_REC.name })
    }

    @Test fun aRemovedSeriesStaysRemovedUnderItsAniListKey() = runTest {
        keptAsMangaUpdatesOnly()
        LibraryEditor(db) { clock }.remove("mu:555")

        val done = upgrader.upgrade(mapOf(555L to listOf(hunter)))

        assertEquals(true, done.single().removedOnly)
        assertEquals(setOf("al:7"), db.library().tombstones().map { it.seriesKey }.toSet())
        assertEquals(setOf(7), db.excludedAnilistIds())
        assertEquals(emptyList(), db.library().all())
    }

    @Test fun doubtfulLinksAreLeftAlone() = runTest {
        keptAsMangaUpdatesOnly()
        // Titles don't agree, or the MangaUpdates ID is linked to two AniList series.
        assertEquals(emptyList(), upgrader.upgrade(mapOf(555L to listOf(other))))
        assertEquals(emptyList(), upgrader.upgrade(mapOf(555L to listOf(hunter, other))))
        assertEquals(emptyList(), upgrader.upgrade(emptyMap()))
        assertEquals(listOf("mu:555"), db.library().all().map { it.seriesKey })
    }

    @Test fun findsTheLinkInTheCatalogue() = runTest {
        keptAsMangaUpdatesOnly()
        fun row(r: SeriesRecord) = CatalogSeriesEntity(r.anilistId, r.displayTitle, "KR", null, null,
            catalogJson.encodeToString(SeriesRecord.serializer(), r), 0)
        catalog.catalog().replaceAll(
            series = listOf(row(hunter), row(other)), titles = emptyList(),
            xrefs = listOf(SeriesXrefEntity(8, null, 999, null)),
            mdLinks = listOf(MdLinkEntity("uuid-1", 7, null, 555, "Lonely Hunter")),
            stats = emptyList(), meta = emptyList(),
        )
        assertEquals(mapOf(555L to listOf(hunter)), catalog.anilistForMangaUpdates(setOf(555L, 123L)))

        val done = db.upgradeMangaUpdatesOnly(catalog)
        assertEquals(listOf("al:7"), done.map { it.alKey })
        assertEquals(listOf("al:7"), db.library().all().map { it.seriesKey })
    }

    @Test fun combineKeepsTheMostRecentRatingAndTheHigherChapterCount() {
        fun e(status: String, ch: Int, rating: Int?, ratedAt: Long?, updated: Long, added: Long) =
            LibraryEntryEntity("al:1", 1, null, status, ch, rating, "user", "user", added, updated, ratedAt)
        val a = e("READING", 10, 6, 100, updated = 300, added = 50)
        val b = e("DROPPED", 25, 3, 200, updated = 250, added = 20)
        val c = MuUpgrader.combine(a, b)
        assertEquals("READING", c.status)
        assertEquals(25, c.chaptersRead)
        assertEquals(3, c.rating)
        assertEquals(20, c.addedAt)
        assertEquals(300, c.updatedAt)
        assertEquals(6, MuUpgrader.combine(a, b.copy(rating = null, ratingUpdatedAt = null)).rating)
    }
}
