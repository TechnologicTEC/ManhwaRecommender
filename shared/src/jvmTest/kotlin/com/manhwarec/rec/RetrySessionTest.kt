package com.manhwarec.rec

import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.catalog.LoadedCatalog
import com.manhwarec.catalog.MdIndex
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.db.LibraryEntryEntity
import com.manhwarec.library.RecFeedback
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.sources.SourceStats
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The session wiring the app and `mr retry` use: marks are synced, feedback applied. */
class RetrySessionTest {
    private val file = File.createTempFile("user", ".db").also { it.delete() }
    private val db = DatabaseFactory.user(file)
    @AfterTest fun close() { db.close(); file.delete() }

    private val day = 86_400_000L
    private fun s(id: Int, mu: Double) = CatalogSeries(
        SeriesRecord(id, titles = SeriesTitles(english = "S$id"), country = "KR", format = "MANGA", genres = listOf("Action"), popularity = 2000),
        SourceStats(muBayesian = mu, muVotes = 100), muSeriesId = null,
    )
    private val catalog = LoadedCatalog((1..12).associateWith { s(it, if (it <= 2) 8.6 else 6.0) }, emptyMap(), MdIndex(emptyList()), emptyMap())

    @Test fun retryFillsMarksAndAppliesFeedback() = runTest {
        // Both Tried long ago (by when their entries last changed).
        for (id in 1..2) db.library().upsert(LibraryEntryEntity("al:$id", id, null, "TRIED", 0, null, "user", "import", 1, 1))
        val now = 500 * day
        RecFeedback(db) { now }.snoozeRetry(2)
        val r = RecSession(catalog).retry(db, now = now)
        assertEquals(listOf(1), r.items.map { it.series.anilistId })
        assertEquals(now, db.library().triedMarks().first { it.seriesKey == "al:1" }.baselineAt)
    }
}
