package com.manhwarec.library

import com.manhwarec.catalog.FakeAniList
import com.manhwarec.catalog.MdIndex
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.db.LibraryTombstoneEntity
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

class ImportServiceTest {
    private val file = File.createTempFile("user", ".db").also { it.delete() }
    private val db = DatabaseFactory.user(file)
    @AfterTest fun close() { db.close(); file.delete() }

    private val anilist = FakeAniList(emptyList(), emptyList(), listOf(
        SeriesRecord(1, titles = SeriesTitles(english = "Alpha Knight"), country = "KR"),
        SeriesRecord(2, titles = SeriesTitles(english = "Beta Mage"), country = "KR"),
        // An original and its remake: same title, different series.
        SeriesRecord(3, titles = SeriesTitles(english = "Gamma Rogue"), country = "KR"),
        SeriesRecord(4, titles = SeriesTitles(english = "Gamma Rogue"), country = "KR"),
    ))
    /** Built fresh before each import, with earlier manual choices, as the app and CLI do. */
    private suspend fun resolver() = IdResolver(anilist, { null }, MdIndex(emptyList()), TitleIndex(emptyMap()), db.manualChoices())
    private val reviews = ReviewService(db, { id -> anilist.byIds(listOf(id)).firstOrNull() }, { null })
    private fun row(line: Int, title: String, al: Int?, chapters: Int, folder: String = "Reading") =
        CsvRow(line, title, chapters, folder, "", al?.let { "https://anilist.co/manga/$it" } ?: "", "")
    private suspend fun import(vararg rows: CsvRow) = ImportService(db).import(rows.toList(), "a.csv", "h", resolver())

    @Test fun reimportingTheSameFileChangesNothing() = runTest {
        val rows = listOf(row(2, "Alpha Knight", 1, 10), row(3, "Beta Mage", 2, 0, "Completed"))
        val first = ImportService(db).import(rows, "a.csv", "h", resolver())
        assertEquals(2, first.added)
        val second = ImportService(db).import(rows, "a.csv", "h", resolver())
        assertEquals(0, second.added)
        assertEquals(0, second.raised)
        assertEquals(2, second.unchanged)
    }

    @Test fun reimportKeepsAppEditsRaisesChaptersAndRespectsRemovals() = runTest {
        ImportService(db).import(listOf(row(2, "Alpha Knight", 1, 10), row(3, "Beta Mage", 2, 5)), "a.csv", "h", resolver())
        val lib = db.library()
        lib.upsert(lib.get("al:1")!!.copy(status = "DROPPED", rating = 4, statusSource = "user"))
        lib.delete("al:2"); lib.addTombstone(LibraryTombstoneEntity("al:2", 0))

        val report = ImportService(db).import(listOf(row(2, "Alpha Knight", 1, 30, "Completed"), row(3, "Beta Mage", 2, 9)), "b.csv", "h2", resolver())
        assertEquals(1, report.raised)
        assertEquals(1, report.skippedRemoved)
        val alpha = lib.get("al:1")!!
        assertEquals("DROPPED", alpha.status)
        assertEquals(4, alpha.rating)
        assertEquals(30, alpha.chaptersRead)
        assertEquals(null, lib.get("al:2"))
        // every known title is stored, including MangaFire's
        assertEquals(setOf("anilist_english", "mangafire"), lib.allTitles().filter { it.seriesKey == "al:1" }.map { it.source }.toSet())
    }

    @Test fun aRowYouLeftOutIsNotAskedAboutAgain() = runTest {
        val mystery = row(2, "Mystery Comic", null, 5)
        assertEquals(1, import(mystery).review)
        reviews.apply(reviews.open().single(), ReviewChoice.Dismiss)

        val again = import(mystery.copy(chapters = 9))
        assertEquals(0, again.review)
        assertEquals(1, again.leftOut)
        assertEquals(emptyList(), reviews.open())
        assertEquals(emptyList(), db.library().all())
    }

    @Test fun aRowYouLeftOutIsAskedAboutAgainOnceItGainsLinks() = runTest {
        import(row(2, "Mystery Comic", null, 5))
        reviews.apply(reviews.open().single(), ReviewChoice.Dismiss)

        val withLink = import(row(2, "Mystery Comic", 1, 5))
        assertEquals(0, withLink.leftOut)
        assertEquals(1, withLink.added)
    }

    @Test fun leavingOutADuplicateRowStillUpdatesTheOriginal() = runTest {
        val first = import(row(2, "Alpha Knight", 1, 10), row(5, "Alpha Knight", 1, 10))
        assertEquals(1, first.added)
        reviews.apply(reviews.open().single(), ReviewChoice.Dismiss)

        val again = import(row(2, "Alpha Knight", 1, 20), row(5, "Alpha Knight", 1, 20))
        assertEquals(1, again.raised)
        assertEquals(1, again.leftOut)
        assertEquals(0, again.review)
        assertEquals(20, db.library().get("al:1")!!.chaptersRead)
    }

    @Test fun anUnknownStatusRowYouAlreadyAnsweredIsNotAskedAboutAgain() = runTest {
        val favourite = row(2, "Alpha Knight", 1, 10, folder = "Favourite")
        assertEquals(1, import(favourite).review)
        reviews.apply(reviews.open().single(), ReviewChoice.Pick(1, LibraryStatus.READING))

        val same = import(favourite)
        assertEquals(0, same.review)
        assertEquals(1, same.unchanged)
        assertEquals(emptyList(), reviews.open())

        val more = import(favourite.copy(chapters = 15))
        assertEquals(1, more.raised)
        val alpha = db.library().get("al:1")!!
        assertEquals(15, alpha.chaptersRead)
        assertEquals("READING", alpha.status)
    }

    @Test fun anUnknownStatusIsNotAskedForASeriesAlreadyInTheLibrary() = runTest {
        import(row(2, "Alpha Knight", 1, 10, folder = "Completed"))
        val moved = import(row(2, "Alpha Knight", 1, 12, folder = "Favourite"))
        assertEquals(0, moved.review)
        assertEquals(1, moved.raised)
        assertEquals("COMPLETED", db.library().get("al:1")!!.status)
    }

    @Test fun anUnknownStatusIsStillAskedForANewSeries() = runTest {
        val report = import(row(2, "Beta Mage", 2, 3, folder = "Favourite"))
        assertEquals(1, report.review)
        assertEquals("UNKNOWN_STATUS", reviews.open().single().reason)
    }

    @Test fun aRememberedAnswerNeverOverridesAnotherRowsOwnLinks() = runTest {
        // The remake's row has no links and two series share its title, so you pick it yourself.
        val remake = row(2, "Gamma Rogue (2025)", null, 3)
        assertEquals(1, import(remake).review)
        reviews.apply(reviews.open().single(), ReviewChoice.Pick(4))

        // The original's row links to series 3. Its title differs from the remake's only by the year.
        val original = row(3, "Gamma Rogue", 3, 40)
        val report = import(remake, original)
        assertEquals(1, report.added)
        assertEquals(0, report.review)
        assertEquals(40, db.library().get("al:3")!!.chaptersRead)
        assertEquals(3, db.library().get("al:4")!!.chaptersRead)
    }

    @Test fun aRememberedAnswerStillAppliesToItsOwnRow() = runTest {
        val remake = row(2, "Gamma Rogue (2025)", null, 3)
        import(remake)
        reviews.apply(reviews.open().single(), ReviewChoice.Pick(4))

        val again = import(remake.copy(chapters = 7))
        assertEquals(0, again.review)
        assertEquals(1, again.raised)
        assertEquals(7, db.library().get("al:4")!!.chaptersRead)
    }

    @Test fun aRowYouKeptAsMangaUpdatesOnlyIsNotAskedAboutAgain() = runTest {
        val hunter = row(2, "Lonely Hunter", null, 4)
        assertEquals(1, import(hunter).review)
        reviews.apply(reviews.open().single(), ReviewChoice.KeepMangaUpdatesOnly(555))

        val same = import(hunter)
        assertEquals(0, same.review)
        assertEquals(1, same.unchanged)
        assertEquals(emptyList(), reviews.open())

        val more = import(hunter.copy(chapters = 8, folder = "Favourite"))
        assertEquals(0, more.review)
        assertEquals(1, more.raised)
        val entry = db.library().get("mu:555")!!
        assertEquals(8, entry.chaptersRead)
        assertEquals("READING", entry.status)
        assertEquals(1, db.library().all().size)
    }
}
