package com.manhwarec.library

import com.manhwarec.db.DatabaseFactory
import com.manhwarec.db.LibraryEntryEntity
import com.manhwarec.db.LibraryTombstoneEntity
import com.manhwarec.db.SeriesIdsEntity
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class LibraryBackupTest {
    private val files = mutableListOf<File>()
    private fun newDb() = DatabaseFactory.user(File.createTempFile("user", ".db").also { it.delete(); files += it })
    private val source = newDb()
    private val target = newDb()
    @AfterTest fun close() { source.close(); target.close(); files.forEach { it.delete() } }

    private fun entry(key: String, status: String, ch: Int, rating: Int? = null) =
        LibraryEntryEntity(key, key.drop(3).toInt(), null, status, ch, rating, "user", "user", 1, 2)

    @Test fun roundTripToAnEmptyPhoneKeepsEverything() = runTest {
        LibraryEditor(source).add(SeriesRecord(1, titles = SeriesTitles(english = "Alpha", romaji = "Arufa")), 5L, LibraryStatus.COMPLETED, 40)
        LibraryEditor(source).setRating("al:1", 8)
        source.library().addTombstone(LibraryTombstoneEntity("al:9", 3))

        val svc = LibraryBackupService(target)
        val report = svc.restore(svc.parse(LibraryBackupService(source).export()))
        assertEquals(1, report.added)
        val e = target.library().get("al:1")!!
        assertEquals(8, e.rating)
        assertEquals("COMPLETED", e.status)
        assertEquals(40, e.chaptersRead)
        assertEquals(listOf("al:9"), target.library().tombstones().map { it.seriesKey })
        assertEquals("Alpha", target.libraryRows().single().title)
        assertNotNull(target.library().ids("al:1"))
        assertEquals(setOf("Alpha", "Arufa"), target.library().allTitles().map { it.title }.toSet())
    }

    @Test fun restoreFollowsTheReimportRules() = runTest {
        source.library().upsert(entry("al:1", "COMPLETED", 100, rating = 3))
        source.library().upsert(entry("al:2", "READING", 5, rating = 9))
        source.library().upsert(entry("al:3", "READING", 5))
        target.library().upsert(entry("al:1", "DROPPED", 20, rating = 6))
        target.library().upsert(entry("al:2", "READING", 50))
        target.library().addTombstone(LibraryTombstoneEntity("al:3", 1))

        val svc = LibraryBackupService(target)
        val r = svc.restore(svc.parse(LibraryBackupService(source).export()))
        assertEquals(RestoreReport(added = 0, raised = 1, unchanged = 1, skippedRemoved = 1, invalid = 0), r)
        val one = target.library().get("al:1")!!
        assertEquals("DROPPED", one.status)
        assertEquals(6, one.rating)
        assertEquals(100, one.chaptersRead)
        val two = target.library().get("al:2")!!
        assertEquals(50, two.chaptersRead)
        assertEquals(null, two.rating)
        assertEquals(null, target.library().get("al:3"))
    }

    /** On this phone, MangaUpdates-only "mu:555" has since moved to its AniList entry "al:7" (see MuUpgrader). */
    private suspend fun movedToAniList() {
        target.library().upsertIds(SeriesIdsEntity("al:7", 7, null, 555L, null, null, "via_mangadex", 0.95))
        source.library().upsert(LibraryEntryEntity("mu:555", null, 555L, "COMPLETED", 30, 9, "user", "user", 1, 2))
    }

    @Test fun anOldBackupDoesNotBringBackASeriesRemovedAfterItMovedToAniList() = runTest {
        movedToAniList()
        target.library().addTombstone(LibraryTombstoneEntity("al:7", 5))

        val svc = LibraryBackupService(target)
        val r = svc.restore(svc.parse(LibraryBackupService(source).export()))
        assertEquals(1, r.skippedRemoved)
        assertEquals(emptyList(), target.library().all())
        assertEquals(emptySet(), MuUpgrader(target).pendingMuIds())
    }

    @Test fun anOldBackupOfASeriesThatMovedToAniListIsMergedIntoIt() = runTest {
        movedToAniList()
        target.library().upsert(LibraryEntryEntity("al:7", 7, 555L, "READING", 10, null, "user", "user", 3, 4))

        val svc = LibraryBackupService(target)
        val r = svc.restore(svc.parse(LibraryBackupService(source).export()))
        assertEquals(RestoreReport(added = 0, raised = 1, unchanged = 0, skippedRemoved = 0, invalid = 0), r)
        val e = target.library().all().single()
        assertEquals("al:7", e.seriesKey)
        assertEquals("READING", e.status)
        assertEquals(30, e.chaptersRead)
        assertEquals(null, e.rating)
    }

    @Test fun rejectsOtherFiles() {
        val svc = LibraryBackupService(target)
        assertFailsWith<BackupFormatException> { svc.parse("title,chapter\nA,1") }
        assertFailsWith<BackupFormatException> { svc.parse("""{"app":"Other","exportedAt":1,"entries":[]}""") }
        assertFailsWith<BackupFormatException> { svc.parse("""{"app":"ManhwaRecommender","format":99,"exportedAt":1,"entries":[]}""") }
    }
}
