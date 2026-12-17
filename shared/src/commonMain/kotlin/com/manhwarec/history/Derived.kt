package com.manhwarec.history

import com.manhwarec.db.SnapshotEntity
import com.manhwarec.db.SnapshotPoint
import com.manhwarec.db.StatsDeltaEntity
import com.manhwarec.db.StatsTrendEntity

/** 7/30-day changes and 90-day chart values, computed from history for the catalogue. */
object Derived {
    const val TREND_DAYS = 90

    /** How far back history must be read to compute everything for [today]. */
    fun windowStart(today: Int): Int = minOf(today - TREND_DAYS + 1, today - 30 - Trends.defaultSlack(30))

    data class Result(val deltas: List<StatsDeltaEntity>, val trends: List<StatsTrendEntity>) {
        /** Series with a real 7- or 30-day change (not just MangaUpdates' own chart movement). */
        val withChanges: Int get() = deltas.count { it.hasChange }
    }

    /**
     * [points] is history (including today's rows); only real readings count: MangaDex and
     * MangaUpdates values on days they were carried forward are ignored. [todayRows] gives the
     * MangaUpdates chart movement, which MangaUpdates reports itself.
     */
    fun compute(points: List<SnapshotPoint>, today: Int, todayRows: List<SnapshotEntity>): Result {
        val byId = points.groupBy { it.anilistId }
        val todayById = todayRows.associateBy { it.anilistId }
        val deltas = mutableListOf<StatsDeltaEntity>()
        val trends = mutableListOf<StatsTrendEntity>()
        val trendStart = today - TREND_DAYS + 1

        for (id in (byId.keys + todayById.keys)) {
            val rows = byId[id].orEmpty().map { Day.parse(it.date) to it }
            val pop = rows.mapNotNull { (d, p) -> p.alPopularity?.let { Reading(d, it.toDouble()) } }
            val follows = rows.mapNotNull { (d, p) -> p.mdFollows?.takeIf { p.mdObserved == p.date }?.let { Reading(d, it.toDouble()) } }
            val muRank = rows.mapNotNull { (d, p) -> p.muRankMonth?.takeIf { p.muObserved == p.date }?.let { Reading(d, it.toDouble()) } }

            val p7 = Trends.change(pop, today, 7)
            val p30 = Trends.change(pop, today, 30)
            val f7 = Trends.change(follows, today, 7)
            val f30 = Trends.change(follows, today, 30)
            val t = todayById[id]
            val rankChange = if (t?.muRankMonth != null && t.muOldRankMonth != null) t.muOldRankMonth - t.muRankMonth else null
            val days = rows.count { it.first >= trendStart }
            if (listOf(p7, p30, f7, f30).any { it != null } || rankChange != null) {
                deltas += StatsDeltaEntity(
                    anilistId = id,
                    pop7d = p7?.absolute, pop7dPct = p7?.percent, pop30d = p30?.absolute, pop30dPct = p30?.percent,
                    follows7d = f7?.absolute, follows7dPct = f7?.percent, follows30d = f30?.absolute, follows30dPct = f30?.percent,
                    muRankMonthChange = rankChange, historyDays = days,
                )
            }
            for ((metric, readings) in listOf("popularity" to pop, "follows" to follows, "mu_rank_month" to muRank)) {
                trendRow(id, metric, readings, today)?.let { trends += it }
            }
        }
        return Result(deltas, trends)
    }

    /** A chart row, starting at the first real reading; none if there are fewer than two readings. */
    fun trendRow(anilistId: Int, metric: String, readings: List<Reading>, today: Int): StatsTrendEntity? {
        val values = Trends.dailySeries(readings, today, TREND_DAYS)
        if (values.count { it != null } < 2) return null
        val first = values.indexOfFirst { it != null }
        val kept = values.drop(first)
        val json = kept.joinToString(",", "[", "]") { v ->
            when {
                v == null -> "null"
                v == kotlin.math.floor(v) && kotlin.math.abs(v) < 1e15 -> v.toLong().toString()
                else -> v.toString()
            }
        }
        return StatsTrendEntity(anilistId, metric, Day.iso(today - TREND_DAYS + 1 + first), json)
    }
}
