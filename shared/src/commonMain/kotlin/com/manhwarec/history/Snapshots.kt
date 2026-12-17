package com.manhwarec.history

import com.manhwarec.db.SnapshotEntity
import com.manhwarec.model.SeriesRecord
import com.manhwarec.sources.SourceStats

object Snapshots {
    /** Carried-forward numbers older than this are dropped rather than shown as current. */
    const val MAX_CARRY_DAYS = 21

    /**
     * Today's row for every series. AniList numbers are always fresh (AniList is required).
     * MangaUpdates / MangaDex numbers are fresh when that source returned them today; otherwise the
     * last good numbers from [previous] are carried forward (never zeroed), keeping the day they
     * were really seen, unless they are older than [maxCarryDays].
     */
    fun build(
        today: Int,
        records: Collection<SeriesRecord>,
        freshMu: Map<Int, SourceStats>,
        freshMd: Map<Int, SourceStats>,
        previous: Map<Int, SnapshotEntity>,
        maxCarryDays: Int = MAX_CARRY_DAYS,
    ): List<SnapshotEntity> {
        val date = Day.iso(today)
        fun usable(observed: String?) = observed != null && today - Day.parse(observed) <= maxCarryDays
        return records.map { r ->
            val prev = previous[r.anilistId]
            val mu = freshMu[r.anilistId]
            val md = freshMd[r.anilistId]
            val carryMu = mu == null && prev != null && usable(prev.muObserved)
            val carryMd = md == null && prev != null && usable(prev.mdObserved)
            val m = mu ?: prev?.takeIf { carryMu }?.toSourceStats()
            val d = md ?: prev?.takeIf { carryMd }?.toSourceStats()
            SnapshotEntity(
                date = date, anilistId = r.anilistId,
                alMeanScore = r.meanScore, alPopularity = r.popularity, alFavourites = r.favourites, alTrending = r.trending,
                muBayesian = m?.muBayesian, muVotes = m?.muVotes,
                muRankWeek = m?.muRankWeek, muRankMonth = m?.muRankMonth, muRankYear = m?.muRankYear,
                muOldRankWeek = m?.muOldRankWeek, muOldRankMonth = m?.muOldRankMonth, muOldRankYear = m?.muOldRankYear,
                muListReading = m?.muListReading, muLatestChapter = m?.muLatestChapter,
                mdFollows = d?.mdFollows, mdBayesian = d?.mdBayesian,
                muObserved = if (mu != null) date else prev?.muObserved.takeIf { carryMu },
                mdObserved = if (md != null) date else prev?.mdObserved.takeIf { carryMd },
            )
        }
    }
}

fun SnapshotEntity.toSourceStats() = SourceStats(
    muBayesian = muBayesian, muVotes = muVotes, muRankWeek = muRankWeek, muRankMonth = muRankMonth, muRankYear = muRankYear,
    muOldRankWeek = muOldRankWeek, muOldRankMonth = muOldRankMonth, muOldRankYear = muOldRankYear,
    muListReading = muListReading, mdFollows = mdFollows, mdBayesian = mdBayesian, muLatestChapter = muLatestChapter,
)
