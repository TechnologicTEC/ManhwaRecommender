package com.manhwarec.library

import com.manhwarec.catalog.FakeAniList
import com.manhwarec.catalog.MdIndex
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.db.LibraryTombstoneEntity
import com.manhwarec.importer.CsvRow
import com.manhwarec.matching.TitleIndex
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
    ))
    private fun resolver() = IdResolver(anilist, { null }, MdIndex(emptyList()), TitleIndex(emptyMap()))
    private fun row(line: Int, title: String, al: Int, chapters: Int, folder: String = "Reading") =
        CsvRow(line, title, chapters, folder, "", "https://anilist.co/manga/$al", "")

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
}
