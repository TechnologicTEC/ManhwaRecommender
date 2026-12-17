package com.manhwarec.library

import com.manhwarec.db.DatabaseFactory
import com.manhwarec.db.LibraryEntryEntity
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryEditorTest {
    private val file = File.createTempFile("user", ".db").also { it.delete() }
    private val db = DatabaseFactory.user(file)
    @AfterTest fun close() { db.close(); file.delete() }

    private var clock = 1_000L
    private val editor = LibraryEditor(db) { clock }
    private fun rec(id: Int, title: String) = SeriesRecord(id, titles = SeriesTitles(english = title), country = "KR")
    private fun entry(key: String, status: String, ch: Int, rating: Int? = null, updated: Long = 1) =
        LibraryEntryEntity(key, key.drop(3).toInt(), null, status, ch, rating, "import", "import", 1, updated)

    @Test fun editsAreMarkedAsYoursAndMayLowerChapters() = runTest {
        editor.add(rec(1, "Alpha"), null, LibraryStatus.READING, 50)
        clock = 2_000
        editor.update("al:1", LibraryStatus.COMPLETED, 10, 9)
        val e = db.library().get("al:1")!!
        assertEquals("COMPLETED", e.status)
        assertEquals(10, e.chaptersRead)
        assertEquals(9, e.rating)
        assertEquals("user", e.statusSource)
        assertEquals(2_000, e.ratingUpdatedAt)
        assertEquals(2_000, e.updatedAt)
    }

    @Test fun unchangedSaveDoesNotBumpUpdatedAt() = runTest {
        db.library().upsert(entry("al:1", "READING", 5))
        clock = 9_999
        editor.update("al:1", LibraryStatus.READING, 5, null)
        assertEquals(1, db.library().get("al:1")!!.updatedAt)
        assertEquals("import", db.library().get("al:1")!!.statusSource)
    }

    @Test fun ratingMustBeOneToTen() = runTest {
        db.library().upsert(entry("al:1", "READING", 5))
        assertFailsWith<IllegalArgumentException> { editor.update("al:1", LibraryStatus.READING, 5, 11) }
        assertFailsWith<IllegalArgumentException> { editor.update("al:1", LibraryStatus.READING, 5, 0) }
        editor.setRating("al:1", 10)
        editor.setRating("al:1", null)
        assertNull(db.library().get("al:1")!!.rating)
    }

    @Test fun removeLeavesATombstoneThatReimportRespects() = runTest {
        editor.add(rec(1, "Alpha"), null, LibraryStatus.READING)
        editor.remove("al:1")
        assertNull(db.library().get("al:1"))
        assertEquals(listOf("al:1"), editor.removed().map { it.seriesKey })
        val outcome = LibraryMerger.merge(null, true, "al:1", 1, null, LibraryStatus.READING, 3, 0)
        assertEquals(MergeOutcome.SkippedRemoved, outcome)
    }

    @Test fun addingYourselfLiftsARemovalAndStoresTitles() = runTest {
        editor.add(rec(1, "Alpha"), 77L, LibraryStatus.READING)
        editor.remove("al:1")
        assertIs<AddOutcome.Added>(editor.add(rec(1, "Alpha"), 77L, LibraryStatus.PLAN_TO_READ))
        assertTrue(editor.removed().isEmpty())
        assertIs<AddOutcome.AlreadyInLibrary>(editor.add(rec(1, "Alpha"), 77L, LibraryStatus.READING))
        val row = db.libraryRows().single()
        assertEquals("Alpha", row.title)
        assertEquals(LibraryStatus.PLAN_TO_READ, row.status)
        assertEquals(77L, db.library().ids("al:1")!!.muSeriesId)
    }

    @Test fun filterAndSort() = runTest {
        val lib = db.library()
        lib.upsert(entry("al:1", "READING", 1, rating = 7, updated = 30))
        lib.upsert(entry("al:2", "COMPLETED", 1, rating = null, updated = 20))
        lib.upsert(entry("al:3", "COMPLETED", 1, rating = 9, updated = 10))
        val rows = listOf("al:1" to "Charlie", "al:2" to "alpha", "al:3" to "Bravo").map { (k, t) -> LibraryRow(lib.get(k)!!, t, null) }

        assertEquals(listOf("Charlie", "alpha", "Bravo"), rows.query(LibraryQuery()).map { it.title })
        assertEquals(listOf("alpha", "Bravo", "Charlie"), rows.query(LibraryQuery(sort = LibrarySort.TITLE)).map { it.title })
        assertEquals(listOf("Bravo", "Charlie", "alpha"), rows.query(LibraryQuery(sort = LibrarySort.RATING)).map { it.title })
        assertEquals(listOf("alpha", "Bravo"), rows.query(LibraryQuery(status = LibraryStatus.COMPLETED)).map { it.title })
        assertEquals(listOf("alpha"), rows.query(LibraryQuery(rating = RatingFilter.UNRATED)).map { it.title })
        assertEquals(listOf("Bravo"), rows.query(LibraryQuery(text = "brav")).map { it.title })
        assertEquals(listOf("alpha"), rows.toRate().map { it.title })
    }
}
