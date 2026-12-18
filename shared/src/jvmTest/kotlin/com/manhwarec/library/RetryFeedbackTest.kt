package com.manhwarec.library

import com.manhwarec.db.DatabaseFactory
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Not now" and "Don't suggest again" on the Worth another try list. */
class RetryFeedbackTest {
    private val files = mutableListOf<File>()
    private fun newDb() = DatabaseFactory.user(File.createTempFile("user", ".db").also { it.delete(); files += it })
    private val db = newDb()
    private val other = newDb()
    @AfterTest fun close() { db.close(); other.close(); files.forEach { it.delete() } }

    private var clock = 1L
    private val fb = RecFeedback(db) { clock }

    @Test fun snoozeTwiceKeepsLatest() = runTest {
        fb.snoozeRetry(5)
        clock = 2
        fb.snoozeRetry(5)
        assertEquals(mapOf(5 to 2L), fb.retrySnoozedAt())
        assertEquals(1, db.library().feedback().count { it.kind == FeedbackKind.RETRY_SNOOZED.name })
    }

    @Test fun undoSnoozeClearsIt() = runTest {
        fb.snoozeRetry(5)
        fb.undoSnooze(5)
        assertTrue(fb.retrySnoozedAt().isEmpty())
    }

    @Test fun neverAndAllowAgain() = runTest {
        fb.neverRetry(5)
        clock = 3
        fb.neverRetry(6)
        fb.neverRetry(6)
        assertEquals(listOf(6, 5), fb.retryNeverIds())
        fb.allowRetryAgain(6)
        assertEquals(listOf(5), fb.retryNeverIds())
    }

    @Test fun retryKindsDontHideFromRecommendations() = runTest {
        fb.snoozeRetry(5)
        fb.neverRetry(6)
        assertTrue(db.excludedAnilistIds().isEmpty())
        assertTrue(fb.notInterestedIds().isEmpty())
    }

    @Test fun backupRoundTripKeepsRetryFeedback() = runTest {
        fb.snoozeRetry(5)
        fb.neverRetry(6)
        val json = LibraryBackupService(db).export()
        val svc = LibraryBackupService(other)
        svc.restore(svc.parse(json))
        val o = RecFeedback(other)
        assertEquals(mapOf(5 to 1L), o.retrySnoozedAt())
        assertEquals(listOf(6), o.retryNeverIds())
    }
}
