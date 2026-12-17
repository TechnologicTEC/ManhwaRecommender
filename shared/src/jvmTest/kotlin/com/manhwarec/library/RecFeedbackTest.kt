package com.manhwarec.library

import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.catalog.LoadedCatalog
import com.manhwarec.catalog.MdIndex
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.model.Tag
import com.manhwarec.rec.RecFilter
import com.manhwarec.rec.RecSession
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RecFeedbackTest {
    private val file = File.createTempFile("user", ".db").also { it.delete() }
    private val db = DatabaseFactory.user(file)
    @AfterTest fun close() { db.close(); file.delete() }

    private var clock = 1_000L
    private val feedback = RecFeedback(db) { clock }

    private fun s(id: Int, title: String, genres: List<String>, tags: List<String>) = CatalogSeries(
        SeriesRecord(id, titles = SeriesTitles(english = title), country = "KR", format = "MANGA", status = "RELEASING",
            genres = genres, tags = tags.map { Tag(it, 90) }, popularity = 1000 + id, meanScore = 75),
        stats = null, muSeriesId = null,
    )
    private val catalog = listOf(
        s(1, "Murim A", listOf("Action"), listOf("Murim")),
        s(2, "Murim B", listOf("Action"), listOf("Murim")),
        s(3, "Murim C", listOf("Action"), listOf("Murim")),
        s(4, "Office", listOf("Romance"), listOf("Workplace")),
    )
    private val session = RecSession(LoadedCatalog(catalog.associateBy { it.anilistId }, emptyMap(), MdIndex(emptyList()), emptyMap()))
    private suspend fun ids(filter: RecFilter = RecFilter()) = session.recommend(db, filter).items.map { it.series.anilistId }

    @Test fun notInterestedHidesASeriesUntilAllowedAgain() = runTest {
        feedback.addFromRecommendation(catalog[0].record, null, LibraryStatus.READING)
        assertTrue(2 in ids())
        feedback.notInterested(2)
        feedback.notInterested(2)
        assertTrue(2 !in ids())
        assertEquals(listOf(2), feedback.notInterestedIds())
        assertEquals(1, db.library().feedback().count { it.kind == "NOT_INTERESTED" })
        feedback.allowAgain(2)
        assertTrue(2 in ids())
        assertEquals(emptyList(), feedback.notInterestedIds())
    }

    @Test fun addingFromARecommendationAddsWithYourStatusAndNotesWhereItCameFrom() = runTest {
        val outcome = feedback.addFromRecommendation(catalog[2].record, 55L, LibraryStatus.PLAN_TO_READ)
        assertIs<AddOutcome.Added>(outcome)
        val e = db.library().get("al:3")!!
        assertEquals("PLAN_TO_READ", e.status)
        assertEquals(55L, e.muSeriesId)
        assertEquals(listOf("al:3" to "ADDED_FROM_REC"), db.library().feedback().map { it.seriesKey to it.kind })
        assertTrue(3 !in ids(), "a library series is never recommended")
    }

    @Test fun addingTwiceRecordsNothingMore() = runTest {
        feedback.addFromRecommendation(catalog[2].record, null, LibraryStatus.READING)
        assertIs<AddOutcome.AlreadyInLibrary>(feedback.addFromRecommendation(catalog[2].record, null, LibraryStatus.COMPLETED))
        assertEquals("READING", db.library().get("al:3")!!.status)
        assertEquals(1, db.library().feedback().size)
    }

    @Test fun genreFilterAndOrderFollowYourLibrary() = runTest {
        feedback.addFromRecommendation(catalog[0].record, null, LibraryStatus.COMPLETED)
        assertEquals("Action", session.genreOrder(db).first().genre)
        assertEquals(listOf(4), ids(RecFilter(genres = setOf("Romance"))))
    }
}
