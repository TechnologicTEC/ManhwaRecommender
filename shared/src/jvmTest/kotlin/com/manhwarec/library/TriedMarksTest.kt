package com.manhwarec.library

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.db.LibraryEntryEntity
import com.manhwarec.db.TriedMarkEntity
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.sources.SourceStats
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** When a series became Tried, and what it looked like then: kept on edits, filled by sync, carried by backups. */
class TriedMarksTest {
    private val files = mutableListOf<File>()
    private fun newFile() = File.createTempFile("user", ".db").also { it.delete(); files += it }
    private fun newDb() = DatabaseFactory.user(newFile())
    private val db = newDb()
    private val other = newDb()
    @AfterTest fun close() { db.close(); other.close(); files.forEach { it.delete() } }

    private var clock = 1_000L
    private val editor = LibraryEditor(db) { clock }

    private fun entry(key: String, status: String, updated: Long = 1) =
        LibraryEntryEntity(key, key.drop(3).toInt(), null, status, 5, null, "import", "import", 1, updated)

    private fun series(id: Int, mean: Int? = 75, pop: Int? = 5000, mu: Double? = 7.9, votes: Int? = 80, follows: Int? = 900, chapters: Int? = 50) =
        CatalogSeries(
            SeriesRecord(id, titles = SeriesTitles(english = "S$id"), country = "KR", meanScore = mean, popularity = pop, chapters = chapters),
            SourceStats(muBayesian = mu, muVotes = votes, mdFollows = follows), muSeriesId = null,
        )

    private suspend fun mark(key: String) = db.library().triedMarks().firstOrNull { it.seriesKey == key }

    @Test fun setStatusToTriedCreatesMark() = runTest {
        db.library().upsert(entry("al:1", "READING"))
        editor.setStatus("al:1", LibraryStatus.TRIED)
        val m = assertNotNull(mark("al:1"))
        assertEquals(1_000L, m.triedAt)
        assertNull(m.baselineAt)
    }

    @Test fun addingAsTriedCreatesMark() = runTest {
        editor.add(series(7).record, null, LibraryStatus.TRIED)
        assertEquals(1_000L, mark("al:7")?.triedAt)
    }

    @Test fun sameStatusKeepsMark() = runTest {
        db.library().upsert(entry("al:1", "TRIED"))
        db.library().upsertTriedMark(TriedMarkEntity("al:1", triedAt = 5))
        editor.update("al:1", LibraryStatus.TRIED, 5, rating = 4)
        assertEquals(5L, mark("al:1")?.triedAt)
    }

    @Test fun retryingResetsMark() = runTest {
        db.library().upsert(entry("al:1", "TRIED"))
        db.library().upsertTriedMark(TriedMarkEntity("al:1", triedAt = 5, baselineAt = 5, muBayesian = 7.0))
        editor.setStatus("al:1", LibraryStatus.READING)
        clock = 9
        editor.setStatus("al:1", LibraryStatus.TRIED)
        val m = assertNotNull(mark("al:1"))
        assertEquals(9L, m.triedAt)
        assertNull(m.baselineAt)
        assertNull(m.muBayesian)
    }

    @Test fun putBackKeepsMark() = runTest {
        db.library().upsert(entry("al:1", "TRIED"))
        val original = TriedMarkEntity("al:1", triedAt = 5, baselineAt = 5, muBayesian = 7.0)
        db.library().upsertTriedMark(original)
        val old = assertNotNull(editor.setStatus("al:1", LibraryStatus.READING))
        editor.putBack(old)
        assertEquals("TRIED", db.library().get("al:1")?.status)
        assertEquals(original, mark("al:1"))
    }

    @Test fun syncBackfillsOldTried() = runTest {
        db.library().upsert(entry("al:1", "TRIED", updated = 777))
        db.library().upsert(entry("al:2", "READING"))
        val marks = TriedMarks(db) { 2_000L }.sync(mapOf(1 to series(1), 2 to series(2)))
        assertEquals(setOf("al:1"), marks.keys)
        val m = assertNotNull(mark("al:1"))
        assertEquals(TriedMarkEntity("al:1", 777, 2_000, alMean = 75, alPopularity = 5000, muBayesian = 7.9, muVotes = 80, mdFollows = 900, chapters = 50), m)
        assertNull(mark("al:2"))
    }

    @Test fun syncUsesMangaUpdatesChapterWhenAniListHasNone() = runTest {
        db.library().upsert(entry("al:1", "TRIED"))
        val s = series(1, chapters = null).let { it.copy(stats = it.stats!!.copy(muLatestChapter = 64)) }
        TriedMarks(db) { 2_000L }.sync(mapOf(1 to s))
        assertEquals(64, mark("al:1")?.chapters)
    }

    @Test fun syncLeavesFilledBaseline() = runTest {
        db.library().upsert(entry("al:1", "TRIED"))
        TriedMarks(db) { 2_000L }.sync(mapOf(1 to series(1)))
        TriedMarks(db) { 3_000L }.sync(mapOf(1 to series(1, mu = 8.8, pop = 9000)))
        val m = assertNotNull(mark("al:1"))
        assertEquals(2_000L, m.baselineAt)
        assertEquals(7.9, m.muBayesian)
    }

    @Test fun removingASeriesForgetsItsMark() = runTest {
        // Otherwise: remove, allow back, re-add as Tried through import review -> a year-old date comes back.
        db.library().upsert(entry("al:1", "TRIED"))
        db.library().upsertTriedMark(TriedMarkEntity("al:1", triedAt = 5))
        editor.remove("al:1")
        assertNull(mark("al:1"))
    }

    @Test fun syncFillsNumbersMissingOnTheDayItWasMarked() = runTest {
        db.library().upsert(entry("al:1", "TRIED"))
        // MangaUpdates had no score that night; the rest was known.
        TriedMarks(db) { 2_000L }.sync(mapOf(1 to series(1, mu = null, votes = null, pop = 5000)))
        TriedMarks(db) { 3_000L }.sync(mapOf(1 to series(1, mu = 7.9, votes = 80, pop = 9000)))
        val m = assertNotNull(mark("al:1"))
        assertEquals(7.9, m.muBayesian)
        assertEquals(80, m.muVotes)
        assertEquals(5000, m.alPopularity) // known numbers are never replaced
        assertEquals(2_000L, m.baselineAt)
    }

    @Test fun restoreSkipsMarksOfSeriesNotInTheLibrary() = runTest {
        db.library().upsert(entry("al:1", "TRIED"))
        db.library().upsertTriedMark(TriedMarkEntity("al:1", 5))
        db.library().upsertTriedMark(TriedMarkEntity("al:2", 6)) // left over from a removed series
        val json = LibraryBackupService(db).export()
        val svc = LibraryBackupService(other)
        svc.restore(svc.parse(json))
        assertEquals(listOf("al:1"), other.library().triedMarks().map { it.seriesKey })
    }

    @Test fun syncWithoutTheSeriesInCatalogueKeepsBaselineEmpty() = runTest {
        db.library().upsert(entry("al:1", "TRIED", updated = 3))
        val marks = TriedMarks(db) { 2_000L }.sync(emptyMap())
        assertEquals(3L, marks["al:1"]?.triedAt)
        assertNull(marks["al:1"]?.baselineAt)
    }

    @Test fun backupRoundTripKeepsMarks() = runTest {
        db.library().upsert(entry("al:1", "TRIED"))
        val m = TriedMarkEntity("al:1", 5, 6, alMean = 70, alPopularity = 100, muBayesian = 7.5, muVotes = 20, mdFollows = 30, chapters = 40)
        db.library().upsertTriedMark(m)
        val json = LibraryBackupService(db).export()
        val svc = LibraryBackupService(other)
        svc.restore(svc.parse(json))
        assertEquals(listOf(m), other.library().triedMarks())
    }

    @Test fun restoreNeverReplacesAMarkThisDeviceHas() = runTest {
        db.library().upsert(entry("al:1", "TRIED"))
        db.library().upsertTriedMark(TriedMarkEntity("al:1", 5))
        val json = LibraryBackupService(db).export()
        other.library().upsert(entry("al:1", "TRIED"))
        other.library().upsertTriedMark(TriedMarkEntity("al:1", 99))
        val svc = LibraryBackupService(other)
        svc.restore(svc.parse(json))
        assertEquals(99L, other.library().triedMarks().single().triedAt)
    }

    @Test fun backupWithoutTriedFieldRestores() = runTest {
        val v21 = """{"app":"ManhwaRecommender","format":1,"exportedAt":5,"entries":[
            {"seriesKey":"al:1","anilistId":1,"status":"TRIED","chaptersRead":4,"addedAt":1,"updatedAt":2}]}"""
        val svc = LibraryBackupService(db)
        assertEquals(1, svc.restore(svc.parse(v21)).added)
        assertTrue(db.library().triedMarks().isEmpty())
    }

    /** A user.db written by version 2.1 (schema 1) opens in 2.2 with the library intact. */
    @Test fun migration1to2KeepsLibrary() = runTest {
        val file = newFile()
        val schema = Json.parseToJsonElement(File("schemas/com.manhwarec.db.UserDatabase/1.json").readText()).jsonObject["database"]!!.jsonObject
        BundledSQLiteDriver().open(file.absolutePath).let { c ->
            for (e in schema["entities"]!!.jsonArray) {
                val table = e.jsonObject["tableName"]!!.jsonPrimitive.content
                c.execSQL(e.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                e.jsonObject["indices"]?.jsonArray?.forEach { i ->
                    c.execSQL(i.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema["setupQueries"]!!.jsonArray.forEach { c.execSQL(it.jsonPrimitive.content) }
            c.execSQL("INSERT INTO library_entry VALUES ('al:1', 1, NULL, 'TRIED', 8, 7, 'user', 'import', 10, 20, NULL, NULL)")
            c.execSQL("PRAGMA user_version = 1")
            c.close()
        }
        val migrated = DatabaseFactory.user(file)
        try {
            val e = assertNotNull(migrated.library().get("al:1"))
            assertEquals("TRIED", e.status)
            assertEquals(7, e.rating)
            assertTrue(migrated.library().triedMarks().isEmpty())
        } finally { migrated.close() }
    }
}
