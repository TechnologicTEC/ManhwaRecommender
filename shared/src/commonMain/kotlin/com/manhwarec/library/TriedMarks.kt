package com.manhwarec.library

import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.currentTimeMillis
import com.manhwarec.db.TriedMarkEntity
import com.manhwarec.db.UserDatabase
import com.manhwarec.model.LibraryStatus

/**
 * When each Tried series became Tried, and its public numbers then. [LibraryEditor] starts a fresh mark
 * when you set a series to Tried; [sync] fills in the rest the next time a catalogue is at hand.
 */
class TriedMarks(private val db: UserDatabase, private val now: () -> Long = ::currentTimeMillis) {

    /**
     * Makes sure every Tried series has a mark and, when the catalogue has it, a baseline. A series marked
     * Tried before marks existed (version 2.1) gets the time its entry last changed: that is when it was set
     * to Tried, unless an import raised its chapters later. A baseline once filled is never replaced.
     * Returns the marks of the series that are Tried now, by key.
     */
    suspend fun sync(catalog: Map<Int, CatalogSeries>): Map<String, TriedMarkEntity> {
        val lib = db.library()
        val marks = lib.triedMarks().associateBy { it.seriesKey }
        val t = now()
        return lib.all().filter { it.status == LibraryStatus.TRIED.name }.associate { e ->
            var m = marks[e.seriesKey] ?: TriedMarkEntity(e.seriesKey, triedAt = e.updatedAt)
            val s = e.anilistId?.let { catalog[it] }
            if (m.baselineAt == null && s != null) m = baselineOf(s, m.triedAt, t).copy(seriesKey = e.seriesKey)
            else if (s != null) m = fillGaps(m, s)
            if (m != marks[e.seriesKey]) lib.upsertTriedMark(m)
            e.seriesKey to m
        }
    }

    /**
     * Numbers that weren't known when the baseline was taken (MangaUpdates is fetched weekly for most series)
     * are filled in the first time they're seen, so a later change in them can still be noticed. A known
     * number is never replaced.
     */
    private fun fillGaps(m: TriedMarkEntity, s: CatalogSeries): TriedMarkEntity {
        val st = s.stats
        val muMissing = m.muBayesian == null && st?.muBayesian != null
        return m.copy(
            alMean = m.alMean ?: s.record.meanScore,
            alPopularity = m.alPopularity ?: s.record.popularity,
            muBayesian = if (muMissing) st!!.muBayesian else m.muBayesian,
            muVotes = if (muMissing) st!!.muVotes else m.muVotes,
            mdFollows = m.mdFollows ?: st?.mdFollows,
            chapters = m.chapters ?: catalogueChapters(s),
        )
    }

    companion object {
        /** A mark holding the series' numbers as they are now. Chapters: AniList's total, else MangaUpdates' latest. */
        fun baselineOf(s: CatalogSeries, triedAt: Long, at: Long) = TriedMarkEntity(
            seriesKey = "al:${s.anilistId}", triedAt = triedAt, baselineAt = at,
            alMean = s.record.meanScore, alPopularity = s.record.popularity,
            muBayesian = s.stats?.muBayesian, muVotes = s.stats?.muVotes, mdFollows = s.stats?.mdFollows,
            chapters = catalogueChapters(s),
        )

        /** The catalogue's chapter total for a series (never your own count). */
        fun catalogueChapters(s: CatalogSeries): Int? = s.record.chapters ?: s.stats?.muLatestChapter
    }
}
