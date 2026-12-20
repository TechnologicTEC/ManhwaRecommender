package com.manhwarec.rec

import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.db.TriedMarkEntity
import com.manhwarec.library.TriedMarks
import com.manhwarec.model.LibraryStatus
import com.manhwarec.rec.ComponentWeights.Companion.MOMENTUM
import com.manhwarec.rec.Recommender.Companion.compact
import com.manhwarec.rec.Recommender.Companion.fmt1
import kotlin.math.roundToInt

/** Why a Tried series is worth another go right now. */
enum class RetrySignal { RATED, TRENDING, CLOSE, NEW_CHAPTERS }

data class RetryPick(
    val series: CatalogSeries,
    val seriesKey: String,
    val score: Double,
    val triedAt: Long,
    val signals: Set<RetrySignal>,
    /** Something got better or bigger since you marked it Tried. */
    val changed: Boolean,
    val reasons: List<String>,
)

data class RetryResult(
    val items: List<RetryPick>,
    /** Tried series the catalogue knows (only those can be judged). */
    val triedInCatalogue: Int,
    /** Have a reason now, but nothing changed yet and they were tried too recently. */
    val coolingOff: Int,
    /** Left out because you said "Not now" (in the last 60 days) or "Don't suggest again". */
    val hidden: Int = 0,
)

/**
 * "Worth another try": your Tried series that have a reason for another go. The one place a library
 * series is ever suggested; For You and By Genre never show them.
 *
 * Scores the whole catalogue as usual, with your Tried series left out of the taste profile (so they don't
 * count against themselves) and let into the pool, then keeps only those. A series comes back when it has a
 * reason now ([RetrySignal]) and either something changed since you tried it, or you tried it at least
 * [RetryConfig.coolOffDays] ago. Your own chapter count is never used.
 */
class RetryFinder(private val rec: Recommender) {
    private val cfg = rec.config.retry

    fun find(
        library: List<LibraryItem>,
        marks: Map<String, TriedMarkEntity>,
        excluded: Set<Int>,
        snoozedAt: Map<Int, Long>,
        never: Set<Int>,
        now: Long,
        limit: Int,
    ): RetryResult {
        val tried = library.filter { it.status == LibraryStatus.TRIED && it.anilistId != null }
        val triedKeys = tried.associate { it.anilistId!! to it.seriesKey }
        val triedIds = triedKeys.keys
        val inCatalogue = triedIds.count { id -> rec.series(id)?.let(rec::isEligible) == true }
        if (inCatalogue == 0) return RetryResult(emptyList(), 0, 0, 0)

        val profile = library.filter { it.status != LibraryStatus.TRIED }
        val scored = rec.recommend(profile, excluded - triedIds, limit = Int.MAX_VALUE, explain = false, onlyIds = triedIds).items
        val favourites = profile.filter { it.record != null && isFavourite(it) }

        var coolingOff = 0
        var hidden = 0
        val picks = scored.mapNotNull { r ->
            val id = r.series.anilistId
            if (id in never || snoozedAt[id]?.let { now - it < cfg.snoozeDays * DAY } == true) { hidden++; return@mapNotNull null }
            val key = triedKeys.getValue(id)
            val mark = marks[key] ?: TriedMarkEntity(key, triedAt = now)
            val judged = judge(r.series, r.components, mark, favourites) ?: return@mapNotNull null
            if (!judged.changed && now - mark.triedAt < cfg.coolOffDays * DAY) { coolingOff++; return@mapNotNull null }
            RetryPick(r.series, key, r.score, mark.triedAt, judged.signals, judged.changed, judged.reasons)
        }
        return RetryResult(picks.take(limit), inCatalogue, coolingOff, hidden)
    }

    private class Judged(val signals: Set<RetrySignal>, val changed: Boolean, val reasons: List<String>)

    /** The signals, whether anything changed since the mark, and the reason lines. Null without any signal. */
    private fun judge(s: CatalogSeries, comps: Map<String, Double>, m: TriedMarkEntity, favourites: List<LibraryItem>): Judged? {
        val signals = mutableSetOf<RetrySignal>()
        val changes = mutableListOf<String>() // reason lines for what changed: shown first
        val others = mutableListOf<String>()
        var changed = false
        val known = m.baselineAt != null
        val st = s.stats

        // Highly rated (and did it get better?).
        val muNow = st?.muBayesian?.takeIf { (st.muVotes ?: 0) >= cfg.muMinVotes }
        val alNow = s.record.meanScore
        val muRated = muNow != null && muNow >= cfg.muMin
        val alRated = alNow != null && alNow >= cfg.alMin
        val muBefore = m.muBayesian?.takeIf { (m.muVotes ?: 0) >= cfg.muMinVotes }
        val ratedBefore = (muBefore != null && muBefore >= cfg.muMin) || (m.alMean != null && m.alMean >= cfg.alMin)
        val muUp = known && m.muBayesian != null && st?.muBayesian != null && st.muBayesian - m.muBayesian >= cfg.muUp - 1e-9
        val alUp = known && m.alMean != null && alNow != null && alNow - m.alMean >= cfg.alUp
        // Newly over the bar, per source, and only when that source's number was known when you tried it:
        // a score that simply wasn't there then (MangaUpdates is fetched weekly for most series) isn't an improvement.
        val muNewly = known && muRated && m.muBayesian != null && m.muVotes != null && !(muBefore != null && muBefore >= cfg.muMin)
        val alNewly = known && alRated && m.alMean != null && m.alMean < cfg.alMin
        if (muRated || alRated) signals += RetrySignal.RATED
        if (muUp || alUp || ((muNewly || alNewly) && !ratedBefore)) changed = true
        val muUpLine = if (muUp) "Now rated ${fmt1(st!!.muBayesian!!)} on MangaUpdates (was ${fmt1(m.muBayesian!!)})" else null
        val alUpLine = if (alUp) "AniList score now $alNow% (was ${m.alMean}%)" else null
        // A rise leads only when the rating is itself a reason now; a smaller rise (6.0 -> 6.3) goes last.
        when {
            muUp && muRated -> changes += muUpLine!!
            alUp && alRated -> changes += alUpLine!!
            muRated -> others += "Rated ${fmt1(muNow!!)} on MangaUpdates (${compact(st!!.muVotes!!)} votes)"
            alRated -> others += "AniList score $alNow%"
        }
        val lesserRise = listOfNotNull(muUpLine, alUpLine).filter { it !in changes }.take(1)

        // New chapters, from the catalogue's totals only.
        val chaptersNow = TriedMarks.catalogueChapters(s)
        if (known && m.chapters != null && chaptersNow != null && chaptersNow - m.chapters >= cfg.newChapters) {
            signals += RetrySignal.NEW_CHAPTERS
            changed = true
            changes += "${chaptersNow - m.chapters} new chapters since you tried it"
        }

        // Grown since you tried it.
        fun grown(before: Int?, now: Int?, minBase: Int): Double? =
            if (known && before != null && now != null && before >= minBase) (now - before) * 100.0 / before else null
        val popPct = grown(m.alPopularity, s.record.popularity, cfg.growthMinMembers)?.takeIf { it >= cfg.growthPct }
        val followsPct = grown(m.mdFollows, st?.mdFollows, cfg.growthMinFollows)?.takeIf { it >= cfg.growthPct }
        if (popPct != null || followsPct != null) changed = true
        when {
            popPct != null && (followsPct == null || popPct >= followsPct) -> changes += "AniList popularity up ${popPct.roundToInt()}% since you tried it"
            followsPct != null -> changes += "MangaDex follows up ${followsPct.roundToInt()}% since you tried it"
        }

        // Rising now: our own growth or a MangaUpdates chart climb, in the top of the pool.
        if ((comps[MOMENTUM] ?: 0.0) >= cfg.momentumMin) {
            rec.risingLine(s)?.let { signals += RetrySignal.TRENDING; others += it }
        }

        // Very close to a favourite.
        favourites.mapNotNull { f -> rec.similarityTo(s.anilistId, f.record!!)?.let { f to it } }
            .filter { it.second >= cfg.closeSimilarity }
            .maxByOrNull { it.second }
            ?.let { (f, _) ->
                signals += RetrySignal.CLOSE
                others += "Very close to ${f.title} you ${if (f.rating != null) "rated ${f.rating}" else "finished"}"
            }

        if (signals.isEmpty()) return null
        return Judged(signals, changed, (changes + others + lesserRise).take(3))
    }

    private fun isFavourite(i: LibraryItem): Boolean =
        if (i.rating != null) i.rating >= cfg.favouriteRating else i.status == LibraryStatus.COMPLETED

    companion object {
        const val DAY = 86_400_000L

        /** "4 months ago": how long since a series was marked Tried, in words. */
        fun triedAgo(triedAt: Long, now: Long): String {
            val days = ((now - triedAt) / DAY).coerceAtLeast(0)
            return when {
                days == 0L -> "today"
                days == 1L -> "yesterday"
                days < 28 -> "$days days ago"
                days < 60 -> "${days / 7} weeks ago"
                days < 365 -> "${days / 30} months ago"
                else -> "over a year ago"
            }
        }
    }
}
