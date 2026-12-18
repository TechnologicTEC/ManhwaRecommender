package com.manhwarec.library

import com.manhwarec.db.DatabaseFactory
import com.manhwarec.db.LibraryEntryEntity
import com.manhwarec.model.LibraryStatus
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** The Tried status: re-import and restore never change it, backups carry it, and the sort-through flow's edits. */
class TriedStatusTest {
    private val files = mutableListOf<File>()
    private fun newDb() = DatabaseFactory.user(File.createTempFile("user", ".db").also { it.delete(); files += it })
    private val db = newDb()
    private val other = newDb()
    @AfterTest fun close() { db.close(); other.close(); files.forEach { it.delete() } }

    private var clock = 1_000L
    private fun entry(key: String, status: String, ch: Int = 5, rating: Int? = null, source: String = "import", updated: Long = 1) =
        LibraryEntryEntity(key, key.drop(3).toInt(), null, status, ch, rating, source, "import", 1, updated)

    @Test fun mangaFireHasNoTriedFolder() {
        assertNull(LibraryStatus.fromMangaFire("Tried"))
        assertEquals(LibraryStatus.ON_HOLD, LibraryStatus.fromMangaFire("On-Hold"))
        assertEquals(LibraryStatus.DROPPED, LibraryStatus.fromMangaFire("Dropped"))
    }

    @Test fun reimportNeverOverwritesTried() {
        val mine = entry("al:1", "TRIED", ch = 8, source = LibraryMerger.SOURCE_USER)
        // The export still says Dropped (or anything else): status stays Tried, chapters may only go up.
        val raised = LibraryMerger.merge(mine, false, "al:1", 1, null, LibraryStatus.DROPPED, 12, now = 20)
        assertIs<MergeOutcome.Raised>(raised)
        assertEquals("TRIED", raised.entry.status)
        assertEquals(LibraryMerger.SOURCE_USER, raised.entry.statusSource)
        assertEquals(MergeOutcome.Unchanged, LibraryMerger.merge(mine, false, "al:1", 1, null, LibraryStatus.ON_HOLD, 3, now = 20))
    }

    @Test fun backupRoundTripKeepsTried() = runTest {
        db.library().upsert(entry("al:1", "TRIED", ch = 7, source = "user"))
        db.library().upsert(entry("al:2", "DROPPED"))
        val json = LibraryBackupService(db).export()
        val svc = LibraryBackupService(other)
        val r = svc.restore(svc.parse(json))
        assertEquals(RestoreReport(added = 2, raised = 0, unchanged = 0, skippedRemoved = 0, invalid = 0), r)
        val e = other.library().get("al:1")!!
        assertEquals("TRIED", e.status)
        assertEquals("user", e.statusSource)
        assertEquals(LibraryStatus.TRIED, other.libraryRows().first { it.key == "al:1" }.status)
    }

    @Test fun restoringAnOlderBackupNeverOverwritesTried() = runTest {
        // Backed up when it was still Dropped; since then you marked it Tried on this phone.
        other.library().upsert(entry("al:1", "DROPPED", ch = 5))
        val old = LibraryBackupService(other).export()
        db.library().upsert(entry("al:1", "TRIED", ch = 3, source = "user"))
        val svc = LibraryBackupService(db)
        val r = svc.restore(svc.parse(old))
        assertEquals(1, r.raised)
        val e = db.library().get("al:1")!!
        assertEquals("TRIED", e.status)
        assertEquals(5, e.chaptersRead)
    }

    @Test fun aBackupFromBeforeTriedStillRestores() = runTest {
        // Written by version 2.0: format 1, no Tried anywhere.
        val v20 = """{"app":"ManhwaRecommender","format":1,"exportedAt":5,"entries":[
            {"seriesKey":"al:1","anilistId":1,"status":"DROPPED","chaptersRead":4,"statusSource":"import","chaptersSource":"import","addedAt":1,"updatedAt":2},
            {"seriesKey":"al:2","anilistId":2,"status":"ON_HOLD","chaptersRead":0,"addedAt":1,"updatedAt":2}]}"""
        val svc = LibraryBackupService(db)
        assertEquals(2, svc.restore(svc.parse(v20)).added)
        assertEquals(setOf("DROPPED", "ON_HOLD"), db.library().all().map { it.status }.toSet())
    }

    @Test fun aStatusTheAppDoesntKnowIsSkippedNotFatal() = runTest {
        // What version 2.0 does with a Tried series in a 2.1 backup; here with a made-up future status.
        val future = """{"app":"ManhwaRecommender","format":1,"exportedAt":5,"entries":[
            {"seriesKey":"al:1","status":"SOMEDAY","addedAt":1,"updatedAt":2},
            {"seriesKey":"al:2","status":"READING","addedAt":1,"updatedAt":2}]}"""
        val svc = LibraryBackupService(db)
        val r = svc.restore(svc.parse(future))
        assertEquals(1, r.added)
        assertEquals(1, r.invalid)
    }

    @Test fun sortThroughListsDroppedAndOnHoldIgnoringChapters() = runTest {
        db.library().upsert(entry("al:1", "DROPPED", ch = 0, updated = 10))
        db.library().upsert(entry("al:2", "ON_HOLD", ch = 900, updated = 30))
        db.library().upsert(entry("al:3", "TRIED", updated = 40))
        db.library().upsert(entry("al:4", "READING", updated = 50))
        db.library().upsert(entry("al:5", "DROPPED", ch = 3, updated = 20))
        assertEquals(listOf("al:2", "al:5", "al:1"), db.libraryRows().toSort().map { it.key })
    }

    @Test fun setStatusIsYourEditAndUndoPutsItBackExactly() = runTest {
        val editor = LibraryEditor(db) { clock }
        val before = entry("al:1", "DROPPED", ch = 6, rating = 4, updated = 7)
        db.library().upsert(before)
        clock = 5_000
        val previous = editor.setStatus("al:1", LibraryStatus.TRIED)
        assertEquals(before, previous)
        val now = db.library().get("al:1")!!
        assertEquals("TRIED", now.status)
        assertEquals(LibraryMerger.SOURCE_USER, now.statusSource)
        assertEquals(6, now.chaptersRead)
        assertEquals(4, now.rating)
        assertEquals(5_000, now.updatedAt)

        editor.putBack(previous!!)
        assertEquals(before, db.library().get("al:1"))
        assertNull(editor.setStatus("al:404", LibraryStatus.TRIED))
    }

    @Test fun undoDoesNotBringBackASeriesRemovedMeanwhile() = runTest {
        val editor = LibraryEditor(db) { clock }
        db.library().upsert(entry("al:1", "DROPPED"))
        val previous = editor.setStatus("al:1", LibraryStatus.TRIED)!!
        editor.remove("al:1")
        editor.putBack(previous)
        assertNull(db.library().get("al:1"))
    }
}
