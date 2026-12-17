package com.manhwarec.library

import com.manhwarec.model.LibraryStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LibraryMergerTest {
    private fun add(chapters: Int, status: LibraryStatus = LibraryStatus.READING) =
        (LibraryMerger.merge(null, false, "al:1", 1, null, status, chapters, now = 10) as MergeOutcome.Added).entry

    @Test fun newSeriesIsAdded() {
        val e = add(12)
        assertEquals("READING", e.status)
        assertEquals(12, e.chaptersRead)
        assertEquals(null, e.rating)
    }

    @Test fun higherExportRaisesChaptersEvenAfterManualEdit() {
        val edited = add(10).copy(chaptersRead = 50, chaptersSource = LibraryMerger.SOURCE_USER)
        val r = LibraryMerger.merge(edited, false, "al:1", 1, null, LibraryStatus.READING, 60, now = 20)
        assertIs<MergeOutcome.Raised>(r)
        assertEquals(60, r.entry.chaptersRead)
        assertEquals(50, r.from)
    }

    @Test fun lowerExportNeverLowersChapters() {
        val e = add(60)
        assertEquals(MergeOutcome.Unchanged, LibraryMerger.merge(e, false, "al:1", 1, null, LibraryStatus.READING, 50, 20))
    }

    @Test fun statusAndRatingAreNeverTouched() {
        val mine = add(5).copy(status = "DROPPED", rating = 3, statusSource = LibraryMerger.SOURCE_USER)
        val r = LibraryMerger.merge(mine, false, "al:1", 1, null, LibraryStatus.COMPLETED, 80, 20)
        assertIs<MergeOutcome.Raised>(r)
        assertEquals("DROPPED", r.entry.status)
        assertEquals(3, r.entry.rating)
        assertEquals(LibraryMerger.SOURCE_USER, r.entry.statusSource)
    }

    @Test fun removedSeriesIsNotReAdded() {
        assertEquals(MergeOutcome.SkippedRemoved, LibraryMerger.merge(null, true, "al:1", 1, null, LibraryStatus.READING, 5, 20))
    }

    @Test fun sameExportTwiceChangesNothing() {
        val e = add(7)
        assertEquals(MergeOutcome.Unchanged, LibraryMerger.merge(e, false, "al:1", 1, null, LibraryStatus.READING, 7, 20))
        assertEquals(MergeOutcome.Unchanged, LibraryMerger.merge(add(0, LibraryStatus.COMPLETED), false, "al:1", 1, null, LibraryStatus.COMPLETED, 0, 20))
    }
}
